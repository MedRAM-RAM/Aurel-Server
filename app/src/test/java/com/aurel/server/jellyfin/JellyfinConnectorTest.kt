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
