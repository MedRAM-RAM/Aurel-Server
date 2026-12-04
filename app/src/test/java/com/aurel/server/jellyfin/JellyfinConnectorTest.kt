package com.aurel.server.jellyfin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class Fake(val replies: Map<String, HttpReply>, val fail: Boolean = false) : HttpTransport {
    val calls = mutableListOf<Triple<String, String, Map<String, String>>>()
    override fun request(method: String, url: String, headers: Map<String, String>): HttpReply {
        calls += Triple(method, url, headers)
        if (fail) throw IOException("down")
        return replies["$method ${url.substringAfter("://").substringAfter('/')}"]
            ?: HttpReply(404, "")
    }
}

class JellyfinConnectorTest {
    private val pub = """{"ServerName":"Home","Version":"10.10.3","Id":"abc"}"""

    @Test fun normalizeCleansAddress() {
        assertEquals("http://192.168.1.5:8096", JellyfinConnector.normalize("192.168.1.5:8096/"))
        assertEquals("https://j.example/jf", JellyfinConnector.normalize("https://j.example/jf/?x=1"))
        assertNull(JellyfinConnector.normalize("ftp://x"))
        assertNull(JellyfinConnector.normalize("http://user:pw@host"))
    }

    @Test fun serverInfoNeedsNoKey() {
        val t = Fake(mapOf("GET System/Info/Public" to HttpReply(200, pub)))
        val r = JellyfinConnector("host:8096", "", t).serverInfo()
        assertEquals(JellyfinServerInfo("abc", "Home", "10.10.3"), (r as JellyfinResult.Ok).value)
        assertTrue(t.calls[0].third["Authorization"] == null)
    }

    @Test fun validateRejectsBadKeyAndNeverLeaksIt() {
        val t = Fake(mapOf(
            "GET System/Info/Public" to HttpReply(200, pub),
            "GET System/Info" to HttpReply(401, ""),
        ))
        val r = JellyfinConnector("host", "SECRET", t).validateConnection()
        val f = r as JellyfinResult.Failure
        assertEquals(JellyfinError.UNAUTHORIZED, f.reason)
        assertTrue("SECRET" !in f.message)
        assertTrue(t.calls.none { "SECRET" in it.second })
        assertEquals("MediaBrowser Token=\"SECRET\"", t.calls[1].third["Authorization"])
    }

    @Test fun parsesLibraries() {
        val body = """[{"Name":"Movies","ItemId":"1","CollectionType":"movies","Locations":["/m"]},
            {"Name":"Mixed","ItemId":"2","Locations":[]}]"""
        val t = Fake(mapOf("GET Library/VirtualFolders" to HttpReply(200, body)))
        val libs = (JellyfinConnector("host", "k", t).libraries() as JellyfinResult.Ok).value
        assertEquals(listOf("Movies", "Mixed"), libs.map { it.name })
        assertEquals("movies", libs[0].type)
        assertNull(libs[1].type)
        assertEquals(listOf("/m"), libs[0].locations)
    }

    @Test fun refreshAllAndOne() {
        val t = Fake(mapOf(
            "POST Library/Refresh" to HttpReply(204, ""),
            "POST Items/a%2Fb/Refresh?Recursive=true" to HttpReply(204, ""),
        ))
        val c = JellyfinConnector("host", "k", t)
        assertTrue(c.refresh() is JellyfinResult.Ok)
        assertTrue(c.refresh("a/b") is JellyfinResult.Ok)
    }

    @Test fun errorMapping() {
        assertEquals(JellyfinError.UNREACHABLE,
            (JellyfinConnector("host", "k", Fake(emptyMap(), fail = true)).serverInfo() as JellyfinResult.Failure).reason)
        assertEquals(JellyfinError.BAD_RESPONSE,
            (JellyfinConnector("host", "k", Fake(mapOf("GET System/Info/Public" to HttpReply(200, "<html>")))).serverInfo() as JellyfinResult.Failure).reason)
        assertEquals(JellyfinError.INVALID_URL,
            (JellyfinConnector("ftp://x", "k", Fake(emptyMap())).serverInfo() as JellyfinResult.Failure).reason)
        assertEquals(JellyfinError.UNAUTHORIZED,
            (JellyfinConnector("host", "", Fake(emptyMap())).libraries() as JellyfinResult.Failure).reason)
        assertEquals(JellyfinError.SERVER_ERROR,
            (JellyfinConnector("host", "k", Fake(mapOf("GET Library/VirtualFolders" to HttpReply(500, "")))).libraries() as JellyfinResult.Failure).reason)
    }
}

class ResponseLimitTest {
    @Test fun readLimitedAcceptsUpToLimit() {
        assertEquals(10, ByteArray(10).inputStream().readLimited(10).size)
    }

    @Test(expected = ResponseTooLargeException::class)
    fun readLimitedRejectsOverLimit() {
        ByteArray(11).inputStream().readLimited(10)
    }

    /** Tiny raw-socket HTTP server: one response per connection. */
    private class TestServer(body: ByteArray, declareLength: Boolean) {
        private val socket = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${socket.localPort}/x"
        private val thread = Thread {
            try {
                while (true) {
                    socket.accept().use { c ->
                        val r = c.getInputStream().bufferedReader()
                        while (r.readLine().let { it != null && it.isNotEmpty() }) { /* skip request headers */ }
                        val head = "HTTP/1.1 200 OK\r\n" +
                            (if (declareLength) "Content-Length: ${body.size}\r\n" else "") +
                            "Connection: close\r\n\r\n"
                        try {
                            c.getOutputStream().apply { write(head.toByteArray()); write(body); flush() }
                        } catch (e: java.io.IOException) { /* client gave up early */ }
                    }
                }
            } catch (e: java.io.IOException) { /* closed */ }
        }.apply { isDaemon = true; start() }
        fun stop() = socket.close()
    }

    private fun serve(body: ByteArray, declareLength: Boolean): Pair<TestServer, String> =
        TestServer(body, declareLength).let { it to it.url }

    @Test fun transportRejectsOversizedBodyWithAndWithoutContentLength() {
        for (declared in listOf(true, false)) {
            val (server, url) = serve(ByteArray(2_000), declared)
            try {
                val t = UrlConnectionTransport(maxResponseBytes = 1_000)
                try { t.request("GET", url, emptyMap()); org.junit.Assert.fail("expected limit") }
                catch (e: ResponseTooLargeException) { /* expected */ }
            } finally { server.stop() }
        }
    }

    @Test fun transportReadsBodyWithinLimit() {
        val (server, url) = serve("""{"ok":1}""".toByteArray(), true)
        try {
            assertEquals("""{"ok":1}""", UrlConnectionTransport(maxResponseBytes = 1_000).request("GET", url, emptyMap()).body)
        } finally { server.stop() }
    }

    @Test fun connectorMapsOversizedToBadResponse() {
        val t = object : HttpTransport {
            override fun request(method: String, url: String, headers: Map<String, String>): HttpReply =
                throw ResponseTooLargeException(1)
        }
        assertEquals(JellyfinError.BAD_RESPONSE, (JellyfinConnector("host", "k", t).serverInfo() as JellyfinResult.Failure).reason)
    }
}
