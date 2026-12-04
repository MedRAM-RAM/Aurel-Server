package com.aurel.server.stremio

import com.aurel.server.download.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamDownloadAdapterTest {
    private fun direct(url: String, title: String = "Movie", headers: Map<String, String> = emptyMap()) =
        StreamCandidate(title, StreamKind.DIRECT_HTTP, url = url, headers = headers)

    private fun job(c: StreamCandidate, name: String? = null) =
        (StreamDownloadAdapter.toJob(c, name, 1_000L) as StreamDownloadAdapter.Result.Job).job

    @Test fun directStreamBecomesQueuedJobWithHeaders() {
        val j = job(direct("https://cdn.example/a/My%20Film.mkv", headers = mapOf("Referer" to "https://r")))
        assertEquals("My Film.mkv", j.fileName)
        assertEquals(DownloadStatus.QUEUED, j.status)
        assertEquals(mapOf("Referer" to "https://r"), j.requestHeaders)
        assertEquals("https://cdn.example/a/My%20Film.mkv", j.sourceUrl)
        assertEquals(1_000L, j.createdAtEpochMs)
    }

    @Test fun explicitNameWinsAndIsSanitized() {
        assertEquals("a_b.mkv", job(direct("https://cdn/x.mkv"), "a/b.mkv").fileName)
    }

    @Test fun fallsBackToTitleWhenUrlHasNoName() {
        assertEquals("Movie", job(direct("https://cdn.example/", "Movie")).fileName)
    }

    @Test fun traversalNamesAreNeutralized() {
        assertEquals(null, StreamDownloadAdapter.sanitizeFileName(".."))
        assertEquals(null, StreamDownloadAdapter.sanitizeFileName("///"))
        assertEquals("a_b", StreamDownloadAdapter.sanitizeFileName("a\\b"))
        assertEquals(DownloadLimit, StreamDownloadAdapter.sanitizeFileName("x".repeat(500))!!.length)
    }

    @Test fun nonDownloadableKindsAreRejected() {
        listOf(
            StreamCandidate("t", StreamKind.TORRENT, infoHash = "a".repeat(40)),
            StreamCandidate("t", StreamKind.EXTERNAL_ONLY),
            StreamCandidate("t", StreamKind.UNSUPPORTED),
            StreamCandidate("t", StreamKind.DIRECT_HTTP, url = null),
        ).forEach {
            assertTrue(it.kind.name, StreamDownloadAdapter.toJob(it) is StreamDownloadAdapter.Result.Rejected)
        }
    }

    @Test fun queueValidationFailuresBecomeRejectionsNotExceptions() {
        val r = StreamDownloadAdapter.toJob(direct("https://cdn/x.mkv#frag"))
        assertTrue(r is StreamDownloadAdapter.Result.Rejected)
        assertNull((r as? StreamDownloadAdapter.Result.Job))
    }

    private companion object { const val DownloadLimit = 180 }
}
