package com.aurel.server.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.Rule

class DownloadJobTest {
    @Rule @JvmField val temporary = TemporaryFolder()

    @Test fun onlyHttpSourcesAndSafeLeafNamesAreAccepted() {
        assertEquals(DownloadStatus.QUEUED,
            DownloadJob.create("https://cdn.example/file.mkv", "file.mkv").status)
        listOf("file:///etc/passwd", "ftp://cdn.example/file", "https://user:pass@cdn.example/a")
            .forEach { url ->
                try { DownloadJob.create(url, "file.mkv"); throw AssertionError("accepted $url") }
                catch (_: IllegalArgumentException) { }
            }
        listOf("../escape.mkv", "folder/file.mkv", "folder\\file.mkv", "..", ".")
            .forEach { name ->
                try { DownloadJob.create("https://cdn.example/a", name); throw AssertionError("accepted $name") }
                catch (_: IllegalArgumentException) { }
            }
    }

    @Test fun unsafeHeadersAreRejected() {
        try {
            DownloadJob.create("https://cdn.example/a", "a.mkv", mapOf("Host" to "attacker"))
            throw AssertionError("Host override accepted")
        } catch (_: IllegalArgumentException) { }
        try {
            DownloadJob.create("https://cdn.example/a", "a.mkv", mapOf("X-Test" to "ok\r\nInjected: yes"))
            throw AssertionError("header injection accepted")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun stateMachineEnforcesTransitionsAndProgress() {
        val queued = DownloadJob.create("https://cdn.example/a", "a.mkv", nowEpochMs = 1)
        val active = DownloadTransitions.start(queued, 2)
        val progress = DownloadTransitions.updateProgress(active, 50, 100, 3)
        assertEquals(50, progress.progressPercent)
        val complete = DownloadTransitions.complete(
            DownloadTransitions.updateProgress(progress, 100, 100, 4), 5)
        assertEquals(DownloadStatus.COMPLETED, complete.status)
        try { DownloadTransitions.pause(complete); throw AssertionError("completed job paused") }
        catch (_: IllegalArgumentException) { }
        try { DownloadTransitions.complete(progress.copy(bytesDownloaded = 50)); throw AssertionError("partial job completed") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun retryAndCrashRecoveryAreExplicit() {
        val queued = DownloadJob.create("https://cdn.example/a", "a.mkv", nowEpochMs = 1)
        val failed = DownloadTransitions.fail(DownloadTransitions.start(queued, 2), "network", 3)
        val retry = DownloadTransitions.retry(failed, 4)
        assertEquals(DownloadStatus.QUEUED, retry.status)
        assertEquals(0, retry.bytesDownloaded)
        val interrupted = DownloadTransitions.recover(
            DownloadTransitions.start(retry, 5).copy(bytesDownloaded = 10), 6)
        assertEquals(DownloadStatus.PAUSED, interrupted.status)
        assertEquals("interrupted", interrupted.errorCode)
    }

    @Test fun progressIsUnknownWhenServerDoesNotSendLength() {
        val job = DownloadTransitions.updateProgress(
            DownloadTransitions.start(DownloadJob.create("https://cdn.example/a", "a.mkv")),
            1024, null)
        assertNull(job.progressPercent)
    }

    @Test fun queuePersistsAcrossStoreInstancesAndRejectsCorruption() {
        val dir = temporary.newFolder()
        val first = AtomicJsonDownloadStore(dir)
        val job = DownloadJob.create("https://cdn.example/a?sig=private", "a.mkv",
            mapOf("Referer" to "https://origin.example"), nowEpochMs = 10)
        first.insert(job)

        val reopened = AtomicJsonDownloadStore(dir)
        assertEquals(job, reopened.get(job.id))
        assertTrue(reopened.remove(job.id))
        assertFalse(reopened.remove(job.id))
        assertTrue(reopened.list().isEmpty())
    }

    @Test fun reopeningQueueRecoversActiveJobsAsPaused() {
        val dir = temporary.newFolder()
        val first = AtomicJsonDownloadStore(dir)
        val active = DownloadTransitions.start(DownloadJob.create("https://cdn.example/a", "a.mkv"), 2)
        first.insert(active)

        val recovered = AtomicJsonDownloadStore(dir).get(active.id)!!
        assertEquals(DownloadStatus.PAUSED, recovered.status)
        assertEquals("interrupted", recovered.errorCode)
        assertEquals(0L, recovered.bytesDownloaded)
    }

    @Test fun malformedSourceUrlIsRejectedAsAnArgumentError() {
        try { DownloadJob.create("https://bad host/%zz", "a.mkv"); throw AssertionError("malformed URL accepted") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun storeRefusesUnknownSchemaInsteadOfSilentlyDroppingJobs() {
        val dir = temporary.newFolder()
        java.io.File(dir, "downloads-v1.json").writeText("""{"schemaVersion":99,"jobs":[]}""")
        try { AtomicJsonDownloadStore(dir).list(); throw AssertionError("unknown schema accepted") }
        catch (_: IllegalStateException) { }
    }
}
