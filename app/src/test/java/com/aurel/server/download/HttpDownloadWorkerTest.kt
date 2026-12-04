package com.aurel.server.download

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress

class HttpDownloadWorkerTest {
    @Rule @JvmField val temporary = TemporaryFolder()

    @Test fun downloadsToStagingThenAtomicallyFinalizes() {
        val payload = ByteArray(128 * 1024) { (it % 251).toByte() }
        withServer({ exchange ->
            exchange.responseHeaders.add("Content-Length", payload.size.toString())
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }) { url ->
            val job = activeJob(url)
            val result = worker().transfer(job)
            assertEquals(payload.size.toLong(), result.bytesDownloaded)
            assertArrayEquals(payload, result.file.readBytes())
            assertFalse(java.io.File(temporary.root, "staging/${job.id}.part").exists())
        }
    }

    @Test fun resumesOnlyWhenServerConfirmsTheRequestedRange() {
        val payload = "abcdefghij".toByteArray()
        withServer({ exchange ->
            assertEquals("bytes=4-", exchange.requestHeaders.getFirst("Range"))
            exchange.responseHeaders.add("Content-Range", "bytes 4-9/10")
            exchange.responseHeaders.add("Content-Length", "6")
            exchange.sendResponseHeaders(206, 6)
            exchange.responseBody.use { it.write(payload.copyOfRange(4, 10)) }
        }) { url ->
            val job = activeJob(url)
            val staging = java.io.File(temporary.root, "staging").apply { mkdirs() }
            java.io.File(staging, "${job.id}.part").writeBytes(payload.copyOfRange(0, 4))
            val result = worker().transfer(job)
            assertArrayEquals(payload, result.file.readBytes())
        }
    }

    @Test fun rejectsRedirectsWithoutFollowingThem() {
        withServer({ exchange ->
            exchange.responseHeaders.add("Location", "/internal")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }) { url ->
            try {
                worker().transfer(activeJob(url))
                throw AssertionError("redirect accepted")
            } catch (error: DownloadTransferException) {
                assertEquals("redirect_rejected", error.reason)
            }
        }
    }

    @Test fun pausesAndKeepsPartialFileForResume() {
        val payload = ByteArray(32 * 1024) { 7 }
        withServer({ exchange ->
            exchange.responseHeaders.add("Content-Length", payload.size.toString())
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }) { url ->
            val job = activeJob(url)
            try {
                worker().transfer(job, shouldPause = { true })
                throw AssertionError("pause ignored")
            } catch (_: DownloadPausedException) { }
            assertTrue(java.io.File(temporary.root, "staging/${job.id}.part").exists())
        }
    }

    @Test fun enforcesConfiguredMaximumSize() {
        val payload = ByteArray(2048)
        withServer({ exchange ->
            exchange.responseHeaders.add("Content-Length", payload.size.toString())
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }) { url ->
            try {
                HttpDownloadWorker(
                    java.io.File(temporary.root, "staging"),
                    java.io.File(temporary.root, "media"),
                    maxBytes = 1024
                ).transfer(activeJob(url))
                throw AssertionError("oversized response accepted")
            } catch (error: DownloadTransferException) {
                assertEquals("size_limit_exceeded", error.reason)
            }
        }
    }

    private fun worker() = HttpDownloadWorker(
        java.io.File(temporary.root, "staging"),
        java.io.File(temporary.root, "media")
    )

    private fun activeJob(url: String): DownloadJob =
        DownloadTransitions.start(DownloadJob.create(url, "sample.bin"))

    private fun withServer(handler: (com.sun.net.httpserver.HttpExchange) -> Unit, block: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> handler(exchange) }
        server.start()
        try { block("http://127.0.0.1:${server.address.port}/file") }
        finally { server.stop(0) }
    }
}
