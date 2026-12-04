package com.aurel.server.transmission

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class FakeTransmissionTransport(
    private val replies: MutableList<TransmissionHttpReply>,
) : TransmissionHttpTransport {
    val calls = mutableListOf<Triple<String, String, Map<String, String>>>()
    override fun post(url: String, body: String, headers: Map<String, String>): TransmissionHttpReply {
        calls += Triple(url, body, headers)
        return replies.removeAt(0)
    }
}

class TransmissionRpcClientTest {
    @Test fun normalizesEndpointAndRejectsUnsafeUrls() {
        assertEquals("http://192.168.1.8:9091/transmission/rpc", TransmissionRpcClient.normalize("192.168.1.8:9091"))
        assertEquals("https://seed.example/rpc", TransmissionRpcClient.normalize("https://seed.example/rpc/"))
        assertEquals(null, TransmissionRpcClient.normalize("ftp://seed.example"))
        assertEquals(null, TransmissionRpcClient.normalize("http://user:pass@seed.example"))
    }

    @Test fun negotiatesSessionIdAndParsesSession() {
        val transport = FakeTransmissionTransport(mutableListOf(
            TransmissionHttpReply(409, "", "csrf-123"),
            TransmissionHttpReply(200, """{"result":"success","arguments":{"version":"4.0.6","rpc-version":17,"download-dir":"/downloads"}}"""),
        ))
        val result = TransmissionRpcClient("host:9091", "alice", "secret", transport).sessionGet()
        val session = (result as TransmissionResult.Ok).value
        assertEquals("4.0.6", session.version)
        assertEquals(17, session.rpcVersion)
        assertEquals("/downloads", session.downloadDirectory)
        assertEquals(2, transport.calls.size)
        assertEquals(null, transport.calls[0].third["X-Transmission-Session-Id"])
        assertEquals("csrf-123", transport.calls[1].third["X-Transmission-Session-Id"])
        assertEquals("Basic YWxpY2U6c2VjcmV0", transport.calls[1].third["Authorization"])
        assertFalse("secret" in transport.calls[1].second)
    }

    @Test fun parsesTorrentListAndRequestsOnlyRequiredFields() {
        val transport = FakeTransmissionTransport(mutableListOf(
            TransmissionHttpReply(200, """{"result":"success","arguments":{"torrents":[{"id":4,"name":"Film","status":4,"percentDone":0.5,"rateDownload":1200,"rateUpload":50,"totalSize":9000,"downloadDir":"/media"}]}}"""),
        ))
        val torrents = (TransmissionRpcClient("host", transport = transport).torrents() as TransmissionResult.Ok).value
        assertEquals(1, torrents.size)
        assertEquals("Film", torrents[0].name)
        assertEquals(0.5, torrents[0].percentDone, 0.0)
        assertTrue(transport.calls.single().second.contains("downloadDir"))
    }

    @Test fun rejectsNonMagnetAndAcceptsInfoHashMagnet() {
        val transport = FakeTransmissionTransport(mutableListOf(
            TransmissionHttpReply(200, """{"result":"success","arguments":{"torrent-added":{"id":12,"name":"Film"}}}"""),
        ))
        val client = TransmissionRpcClient("host", transport = transport)
        assertTrue(client.addMagnet("https://example.com/file.mp4") is TransmissionResult.Failure)
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Film"
        assertEquals(12, (client.addMagnet(magnet) as TransmissionResult.Ok).value)
        assertTrue(transport.calls.single().second.contains(magnet))
    }

    @Test fun mapsUnauthorizedAndMissingSessionChallenge() {
        val unauthorized = TransmissionRpcClient(
            "host",
            transport = FakeTransmissionTransport(mutableListOf(TransmissionHttpReply(401, ""))),
        ).sessionGet() as TransmissionResult.Failure
        assertEquals(TransmissionError.UNAUTHORIZED, unauthorized.reason)

        val missing = TransmissionRpcClient(
            "host",
            transport = FakeTransmissionTransport(mutableListOf(TransmissionHttpReply(409, ""))),
        ).sessionGet() as TransmissionResult.Failure
        assertEquals(TransmissionError.BAD_RESPONSE, missing.reason)
    }

    @Test fun validatesTorrentIdsBeforeAction() {
        val transport = FakeTransmissionTransport(mutableListOf())
        val result = TransmissionRpcClient("host", transport = transport).start(listOf(0))
        assertEquals(TransmissionError.BAD_RESPONSE, (result as TransmissionResult.Failure).reason)
        assertTrue(transport.calls.isEmpty())
    }

    @Test fun mapsTransportFailureWithoutLeakingCredentials() {
        val transport = object : TransmissionHttpTransport {
            override fun post(url: String, body: String, headers: Map<String, String>): TransmissionHttpReply {
                throw IOException("down")
            }
        }
        val failure = TransmissionRpcClient("host", "admin", "very-secret", transport).sessionGet() as TransmissionResult.Failure
        assertEquals(TransmissionError.UNREACHABLE, failure.reason)
        assertFalse("very-secret" in failure.message)
    }
}
