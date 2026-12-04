package com.aurel.server.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean

class DownloadEngineTest {
    @Rule @JvmField val temporary = TemporaryFolder()

    @Test fun enqueuesExecutesAndPersistsCompletedHttpDownload() {
        val payload = "Aurel local-first download".toByteArray()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val serverThread = Thread {
            try {
                server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val output = socket.getOutputStream()
                    output.write("HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    output.write(payload)
                    output.flush()
                }
            } finally {
                runCatching { server.close() }
            }
        }.apply { isDaemon = true; start() }

        val idle = AtomicBoolean(false)
        val engine = DownloadEngine(temporary.root, onIdle = { idle.set(true) })
        try {
            val job = engine.enqueue("http://127.0.0.1:${server.localPort}/file", "sample.bin")
            val store = AtomicJsonDownloadStore(temporary.root)
            var saved: DownloadJob? = null
            val deadline = System.currentTimeMillis() + 8_000
            while (System.currentTimeMillis() < deadline) {
                saved = store.get(job.id)
                if (saved?.status == DownloadStatus.COMPLETED || saved?.status == DownloadStatus.FAILED) break
                Thread.sleep(50)
            }
            val idleDeadline = System.currentTimeMillis() + 2_000
            while (!idle.get() && System.currentTimeMillis() < idleDeadline) Thread.sleep(20)
            assertTrue(idle.get())
            assertEquals(DownloadStatus.COMPLETED, saved?.status)
            assertEquals(payload.size.toLong(), saved?.bytesDownloaded)
            assertArrayEquals(payload, java.io.File(temporary.root, "downloads/sample.bin").readBytes())
        } finally {
            engine.close()
            server.close()
            serverThread.join(1_000)
        }
    }

    @Test fun rejectsInvalidSourceBeforeCreatingQueueRecord() {
        val engine = DownloadEngine(temporary.root)
        try {
            try {
                engine.enqueue("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567", "torrent")
                throw AssertionError("magnet must not enter the HTTP queue")
            } catch (_: IllegalArgumentException) { }
            assertEquals(0, AtomicJsonDownloadStore(temporary.root).list().size)
        } finally {
            engine.close()
        }
    }
}
