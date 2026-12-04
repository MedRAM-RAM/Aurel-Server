package com.aurel.server.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.ServerSocket

class HttpDownloadWorkerTest {
    @Rule @JvmField val temporary = TemporaryFolder()

    @Test fun downloadsToStagingThenAtomicallyFinalizes() {
        val payload = ByteArray(128 * 1024) { (it % 251).toByte() }
        withServer({ FakeResponse(200, body = payload) }) { url ->
            val job = activeJob(url)
            val result = worker().transfer(job)
            assertEquals(payload.size.toLong(), result.bytesDownloaded)
            assertArrayEquals(payload, result.file.readBytes())
            assertFalse(java.io.File(temporary.root, "staging/${job.id}.part").exists())
        }
    }

    @Test fun resumesOnlyWhenServerConfirmsTheRequestedRange() {
        val payload = "abcdefghij".toByteArray()
        withServer({ request ->
            if (!request.contains("Range: bytes=4-", ignoreCase = true)) {
                FakeResponse(500)
            } else {
                FakeResponse(206, mapOf("Content-Range" to "bytes 4-9/10"), payload.copyOfRange(4, 10))
            }
        }) { url ->
            val job = activeJob(url)
            val staging = java.io.File(temporary.root, "staging").apply { mkdirs() }
            java.io.File(staging, "${job.id}.part").writeBytes(payload.copyOfRange(0, 4))
            val result = worker().transfer(job)
            assertArrayEquals(payload, result.file.readBytes())
        }
    }

    @Test fun restartsCleanlyWhenServerIgnoresRange() {
        val payload = "abcdefghij".toByteArray()
        withServer({ request ->
            assertTrue(request.contains("Range: bytes=4-", ignoreCase = true))
            FakeResponse(200, body = payload)
        }) { url ->
            val job = activeJob(url)
            val staging = java.io.File(temporary.root, "staging").apply { mkdirs() }
            java.io.File(staging, "${job.id}.part").writeBytes(payload.copyOfRange(0, 4))
            val result = worker().transfer(job)
            assertArrayEquals(payload, result.file.readBytes())
            assertEquals(payload.size.toLong(), result.bytesDownloaded)
        }
    }

    @Test fun rejectsRedirectsWithoutFollowingThem() {
        withServer({ FakeResponse(302, mapOf("Location" to "/internal")) }) { url ->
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
        withServer({ FakeResponse(200, body = payload) }) { url ->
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
        withServer({ FakeResponse(200, body = payload) }) { url ->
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

    private data class FakeResponse(
        val status: Int,
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray = ByteArray(0),
    )

    /** Tiny raw HTTP server: avoids relying on JDK-only com.sun.net.httpserver in Android tests. */
    private fun withServer(handler: (String) -> FakeResponse, block: (String) -> Unit) {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val thread = Thread {
            try {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val request = StringBuilder()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        request.append(line).append("\r\n")
                    }
                    val response = handler(request.toString())
                    val reason = when (response.status) {
                        200 -> "OK"
                        206 -> "Partial Content"
                        302 -> "Found"
                        else -> "Error"
                    }
                    val headers = LinkedHashMap(response.headers)
                    headers["Content-Length"] = response.body.size.toString()
                    headers["Connection"] = "close"
                    val output = socket.getOutputStream()
                    output.write("HTTP/1.1 ${response.status} $reason\r\n".toByteArray(Charsets.ISO_8859_1))
                    headers.forEach { (name, value) ->
                        output.write("$name: $value\r\n".toByteArray(Charsets.ISO_8859_1))
                    }
                    output.write("\r\n".toByteArray(Charsets.ISO_8859_1))
                    output.write(response.body)
                    output.flush()
                }
            } catch (_: Exception) {
                // Client-side assertions report the resulting protocol failure.
            } finally {
                runCatching { server.close() }
            }
        }.apply { isDaemon = true }
        thread.start()
        try {
            block("http://127.0.0.1:${server.localPort}/file")
        } finally {
            server.close()
            thread.join(1_000)
        }
    }
}
