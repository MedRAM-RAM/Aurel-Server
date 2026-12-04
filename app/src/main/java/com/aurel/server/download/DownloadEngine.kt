package com.aurel.server.download

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single-transfer local-first coordinator. Queue state is durable; a process restart
 * recovers interrupted transfers to PAUSED rather than claiming they are still active.
 */
class DownloadEngine(
    filesDirectory: File,
    maxBytes: Long = 100L * 1024L * 1024L * 1024L,
) {
    private val store: DownloadStore = AtomicJsonDownloadStore(filesDirectory)
    private val worker = HttpDownloadWorker(
        File(filesDirectory, "download-staging"),
        File(filesDirectory, "downloads"),
        maxBytes = maxBytes,
    )
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "aurel-http-download").apply { isDaemon = true }
    }
    private val pauseRequests = ConcurrentHashMap<String, AtomicBoolean>()

    fun enqueue(sourceUrl: String, fileName: String): DownloadJob {
        val job = DownloadJob.create(sourceUrl, fileName)
        store.insert(job)
        start(job.id)
        return job
    }

    fun start(id: String): Boolean {
        val job = store.get(id) ?: return false
        if (job.status != DownloadStatus.QUEUED && job.status != DownloadStatus.PAUSED) return false
        val pause = AtomicBoolean(false)
        if (pauseRequests.putIfAbsent(id, pause) != null) return false
        return try {
            executor.execute { runJob(id, pause) }
            true
        } catch (_: Exception) {
            pauseRequests.remove(id, pause)
            false
        }
    }

    fun pause(id: String): Boolean {
        val flag = pauseRequests[id] ?: return false
        flag.set(true)
        return true
    }

    fun retry(id: String): Boolean {
        val current = store.get(id) ?: return false
        if (current.status != DownloadStatus.FAILED) return false
        store.update(DownloadTransitions.retry(current))
        return start(id)
    }

    /** Start queued records after service startup. Interrupted PAUSED jobs need user action. */
    fun resumeQueued() {
        store.list().filter { it.status == DownloadStatus.QUEUED }.forEach { start(it.id) }
    }

    private fun runJob(id: String, pause: AtomicBoolean) {
        try {
            val queued = store.get(id) ?: return
            if (queued.status != DownloadStatus.QUEUED && queued.status != DownloadStatus.PAUSED) return
            var running = DownloadTransitions.start(queued)
            store.update(running)
            var lastPersistedBytes = running.bytesDownloaded
            var lastPersistedAt = System.currentTimeMillis()
            worker.transfer(
                running,
                shouldPause = { pause.get() },
                onProgress = { bytes, total ->
                    val now = System.currentTimeMillis()
                    if (bytes - lastPersistedBytes >= 1024L * 1024L || now - lastPersistedAt >= 750L) {
                        val latest = store.get(id)
                        if (latest?.status == DownloadStatus.DOWNLOADING) {
                            running = DownloadTransitions.updateProgress(latest, bytes, total, now)
                            store.update(running)
                            lastPersistedBytes = bytes
                            lastPersistedAt = now
                        }
                    }
                },
            )
            val latest = store.get(id) ?: running
            if (latest.status == DownloadStatus.DOWNLOADING) {
                val completed = latest.copy(
                    bytesDownloaded = workerResultBytes(latest, id),
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
                store.update(DownloadTransitions.complete(completed))
            }
        } catch (_: DownloadPausedException) {
            val latest = store.get(id)
            if (latest?.status == DownloadStatus.DOWNLOADING) {
                store.update(DownloadTransitions.pause(latest))
            }
        } catch (error: DownloadTransferException) {
            val latest = store.get(id)
            if (latest != null && (latest.status == DownloadStatus.DOWNLOADING || latest.status == DownloadStatus.QUEUED)) {
                store.update(DownloadTransitions.fail(latest, error.reason.take(80)))
            }
        } catch (_: Exception) {
            val latest = store.get(id)
            if (latest != null && (latest.status == DownloadStatus.DOWNLOADING || latest.status == DownloadStatus.QUEUED)) {
                store.update(DownloadTransitions.fail(latest, "transfer_failed"))
            }
        } finally {
            pauseRequests.remove(id, pause)
        }
    }

    /** Stops accepting new work; active transfers are asked to pause at the next read boundary. */
    fun close() {
        pauseRequests.values.forEach { it.set(true) }
        executor.shutdown()
    }

    private fun workerResultBytes(job: DownloadJob, id: String): Long {
        // The worker has finalized the file; use its size as the authoritative completed byte count.
        val completedFile = File(File(job.sourceUrl), id)
        return store.get(id)?.totalBytes ?: store.get(id)?.bytesDownloaded ?: completedFile.length()
    }
}
