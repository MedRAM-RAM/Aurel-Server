package com.aurel.server.stremio

import com.aurel.server.jellyfin.HttpReply
import com.aurel.server.jellyfin.HttpTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class Fake(val replies: Map<String, HttpReply>, val fail: Boolean = false) : HttpTransport {
    val urls = mutableListOf<String>()
    override fun request(method: String, url: String, headers: Map<String, String>): HttpReply {
        urls += url
        if (fail) throw IOException("down")
        return replies[url.substringAfter("://").substringAfter('/')] ?: HttpReply(404, "")
    }
}

class StremioAddonClientTest {
    private val manifest = """{"id":"org.x","name":"X","version":"1.0","types":["movie","series"],
      "resources":["catalog",{"name":"stream","types":["movie"],"idPrefixes":["tt"]},"meta"],
      "catalogs":[{"type":"movie","id":"top","name":"Top"}]}"""

    private fun client(extra: Map<String, String> = emptyMap(), fail: Boolean = false): Pair<StremioAddonClient, Fake> {
        val t = Fake(mapOf("a/manifest.json" to HttpReply(200, manifest)) + extra.mapValues { HttpReply(200, it.value) }, fail)
        return StremioAddonClient("stremio://host/a/manifest.json", t) to t
    }

    @Test fun normalizeUrls() {
        assertEquals("https://h/a", StremioAddonClient.normalize("stremio://h/a/manifest.json"))
        assertEquals("http://h:7000", StremioAddonClient.normalize("http://h:7000/"))
        assertNull(StremioAddonClient.normalize("file:///x"))
        assertNull(StremioAddonClient.normalize("https://u:p@h"))
    }

    @Test fun parsesManifestAndSupport() {
        val m = (client().first.manifest() as StremioResult.Ok).value
        assertEquals("org.x", m.id)
        assertTrue(m.supports("stream", "movie", "tt123"))
        assertFalse(m.supports("stream", "series", "tt123"))
        assertFalse(m.supports("stream", "movie", "kitsu:1"))
        assertTrue(m.supports("meta", "series", "anything"))
    }

    @Test fun catalogAndMeta() {
        val (c, t) = client(mapOf(
            "a/catalog/movie/top.json" to """{"metas":[{"id":"tt1","name":"A","releaseInfo":"2020"}]}""",
            "a/catalog/movie/top/search=a%20b.json" to """{"metas":[]}""",
            "a/meta/movie/tt1.json" to """{"meta":{"id":"tt1","name":"A","description":"d"}}""",
        ))
        assertEquals("A", (c.catalog("movie", "top") as StremioResult.Ok).value[0].name)
        assertTrue((c.catalog("movie", "top", "a b") as StremioResult.Ok).value.isEmpty())
        assertEquals("d", (c.meta("movie", "tt1") as StremioResult.Ok).value.description)
        assertEquals(1, t.urls.count { it.endsWith("manifest.json") })
    }

    @Test fun streamsAreClassified() {
        val body = """{"streams":[
          {"title":"d","url":"https://cdn/x.mkv","behaviorHints":{"videoSize":1000,"proxyHeaders":{"request":{"Referer":"r"}}}},
          {"title":"t","infoHash":"AABBCCDDEEFF00112233445566778899AABBCCDD","fileIdx":2},
          {"title":"bad","infoHash":"zz"},
          {"title":"y","ytId":"abc"},
          {"title":"e","externalUrl":"https://site"},
          {"title":"m","url":"magnet:?xt=urn:btih:x"}]}"""
        val s = (client(mapOf("a/stream/movie/tt1.json" to body)).first.streams("movie", "tt1") as StremioResult.Ok).value
        assertEquals(listOf(StreamKind.DIRECT_HTTP, StreamKind.TORRENT, StreamKind.UNSUPPORTED,
            StreamKind.EXTERNAL_ONLY, StreamKind.EXTERNAL_ONLY, StreamKind.UNSUPPORTED), s.map { it.kind })
        assertEquals(1000L, s[0].sizeBytes)
        assertEquals("r", s[0].headers["Referer"])
        assertEquals("aabbccddeeff00112233445566778899aabbccdd", s[1].infoHash)
        assertEquals(2, s[1].fileIdx)
        assertEquals(listOf(true, false, false, false, false, false), s.map { it.downloadable })
    }

    @Test fun unsupportedAndErrors() {
        val (c, _) = client()
        assertEquals(StremioError.UNSUPPORTED_RESOURCE, (c.streams("series", "tt1") as StremioResult.Failure).reason)
        assertEquals(StremioError.UNREACHABLE, (client(fail = true).first.manifest() as StremioResult.Failure).reason)
        assertEquals(StremioError.NOT_FOUND, (c.meta("movie", "missing") as StremioResult.Failure).reason)
        assertEquals(StremioError.INVALID_URL,
            (StremioAddonClient("ftp://x", Fake(emptyMap())).manifest() as StremioResult.Failure).reason)
        val bad = StremioAddonClient("http://h", Fake(mapOf("manifest.json" to HttpReply(200, "<html>"))))
        assertEquals(StremioError.BAD_RESPONSE, (bad.manifest() as StremioResult.Failure).reason)
    }

    @Test fun unsafeUrlsAreUnsupported() {
        for (u in listOf("https://user:pw@cdn/x.mkv", "http:///x.mkv", "HTTP://", "https://cdn/a b.mkv", "https://cdn/\u0000x", "ftp://cdn/x")) {
            val k = StremioAddonClient.classify(org.json.JSONObject().put("title", "t").put("url", u)).kind
            assertEquals(u, StreamKind.UNSUPPORTED, k)
        }
        assertEquals(StreamKind.DIRECT_HTTP,
            StremioAddonClient.classify(org.json.JSONObject().put("url", "HTTPS://cdn.example/x.mkv")).kind)
    }

    @Test fun unsafeHeadersAreDropped() {
        val h = org.json.JSONObject()
            .put("Referer", "https://r").put("user-agent", "UA")
            .put("Authorization", "Bearer x").put("Host", "evil").put("Cookie", "a=b")
            .put("Transfer-Encoding", "chunked").put("Connection", "close")
            .put("Origin", "bad\r\nX-Injected: 1").put("Accept", "")
            .put("Accept-Language", "x".repeat(2000))
        val hints = org.json.JSONObject().put("proxyHeaders", org.json.JSONObject().put("request", h))
        val c = StremioAddonClient.classify(
            org.json.JSONObject().put("url", "https://cdn/x.mkv").put("behaviorHints", hints))
        assertEquals(StreamKind.DIRECT_HTTP, c.kind)
        assertEquals(setOf("Referer", "user-agent"), c.headers.keys)
    }

    @Test fun oversizedAddonResponseIsBadResponse() {
        val t = object : HttpTransport {
            override fun request(method: String, url: String, headers: Map<String, String>): HttpReply =
                throw com.aurel.server.jellyfin.ResponseTooLargeException(1)
        }
        assertEquals(StremioError.BAD_RESPONSE, (StremioAddonClient("http://h", t).manifest() as StremioResult.Failure).reason)
    }
}
