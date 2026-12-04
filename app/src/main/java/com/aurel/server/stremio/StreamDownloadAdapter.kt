package com.aurel.server.stremio

import com.aurel.server.download.DownloadJob
import java.net.URI
import java.net.URLDecoder

/**
 * Turns a classified stream into a queue-ready [DownloadJob]. Read-only use of the download
 * package: only DIRECT_HTTP candidates pass; torrent, external and unsupported streams are
 * rejected here so they can never reach the queue. Never throws, never logs URLs or headers.
 */
object StreamDownloadAdapter {
    sealed class Result {
        data class Job(val job: DownloadJob) : Result()
        data class Rejected(val reason: String) : Result()
    }

    fun toJob(
        candidate: StreamCandidate,
        fileName: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Result {
        if (!candidate.downloadable || candidate.url == null) {
            return Result.Rejected("Stream is not directly downloadable (${candidate.kind})")
        }
        val name = sanitizeFileName(fileName) ?: nameFromUrl(candidate.url) ?: sanitizeFileName(candidate.title)
            ?: return Result.Rejected("Could not derive a safe file name")
        return try {
            Result.Job(DownloadJob.create(candidate.url, name, candidate.headers, nowEpochMs))
        } catch (e: IllegalArgumentException) {
            Result.Rejected(e.message ?: "Rejected by the download queue")
        }
    }

    /** Single safe path segment, bounded length; null when nothing usable is left. */
    internal fun sanitizeFileName(raw: String?): String? {
        if (raw == null) return null
        val cleaned = raw.map { if (it == '/' || it == '\\' || it.isISOControl() || it == ':') '_' else it }
            .joinToString("").trim().trim('.', ' ')
        if (cleaned.isEmpty() || cleaned.all { it == '_' }) return null
        return cleaned.take(DownloadJob.MAX_FILE_NAME_LENGTH)
    }

    private fun nameFromUrl(url: String): String? = try {
        val seg = URI(url).rawPath.orEmpty().substringAfterLast('/')
        sanitizeFileName(URLDecoder.decode(seg.replace("+", "%2B"), "UTF-8"))
    } catch (e: Exception) { null }
}
