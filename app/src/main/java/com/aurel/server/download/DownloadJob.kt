package com.aurel.server.download

import java.net.URI
import java.util.UUID

enum class DownloadStatus(val wireValue: String) {
    QUEUED("queued"),
    DOWNLOADING("downloading"),
    PAUSED("paused"),
    COMPLETED("completed"),
    FAILED("failed");

    companion object {
        fun fromWireValue(value: String): DownloadStatus? =
            entries.firstOrNull { it.wireValue == value }
    }
}

data class DownloadJob(
    val id: String,
    val sourceUrl: String,
    val fileName: String,
    val status: DownloadStatus,
    val bytesDownloaded: Long,
    val totalBytes: Long?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val errorCode: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
) {
    val progressPercent: Int?
        get() = totalBytes?.takeIf { it > 0 }?.let {
            ((bytesDownloaded.coerceAtMost(it).toDouble() / it.toDouble()) * 100.0).toInt()
        }

    companion object {
        const val MAX_FILE_NAME_LENGTH = 180
        const val MAX_HEADER_COUNT = 24
        const val MAX_HEADER_VALUE_LENGTH = 4096

        fun create(
            sourceUrl: String,
            fileName: String,
            requestHeaders: Map<String, String> = emptyMap(),
            nowEpochMs: Long = System.currentTimeMillis(),
        ): DownloadJob {
            val uri = try { URI(sourceUrl.trim()) } catch (error: Exception) {
                throw IllegalArgumentException("Invalid source URL", error)
            }
            require(uri.scheme.equals("http", ignoreCase = true) ||
                uri.scheme.equals("https", ignoreCase = true)) { "Only HTTP(S) sources are supported" }
            require(!uri.host.isNullOrBlank() && uri.rawUserInfo == null) {
                "Source URL must have a host and must not contain credentials"
            }
            require(uri.fragment == null) { "Source URL must not contain a fragment" }

            val safeName = fileName.trim()
            require(safeName.isNotEmpty() && safeName.length <= MAX_FILE_NAME_LENGTH) {
                "File name is empty or too long"
            }
            require(safeName != "." && safeName != ".." &&
                safeName.none { it == '/' || it == '\\' || it.isISOControl() }) {
                "File name must be a single safe path segment"
            }

            require(requestHeaders.size <= MAX_HEADER_COUNT) { "Too many request headers" }
            requestHeaders.forEach { (name, value) ->
                require(name.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+"))) { "Invalid HTTP header name" }
                require(value.length <= MAX_HEADER_VALUE_LENGTH &&
                    value.none { it == '\r' || it == '\n' || it.isISOControl() }) {
                    "Invalid HTTP header value"
                }
                require(!name.equals("Host", ignoreCase = true) &&
                    !name.equals("Content-Length", ignoreCase = true) &&
                    !name.equals("Transfer-Encoding", ignoreCase = true) &&
                    !name.equals("Connection", ignoreCase = true)) {
                    "Unsafe hop-by-hop or routing header"
                }
            }

            return DownloadJob(
                id = UUID.randomUUID().toString(),
                sourceUrl = uri.toASCIIString(),
                fileName = safeName,
                status = DownloadStatus.QUEUED,
                bytesDownloaded = 0,
                totalBytes = null,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
                requestHeaders = requestHeaders.toMap(),
            )
        }
    }
}

object DownloadTransitions {
    fun start(job: DownloadJob, now: Long = System.currentTimeMillis()): DownloadJob {
        require(job.status == DownloadStatus.QUEUED || job.status == DownloadStatus.PAUSED) {
            "Only queued or paused downloads can start"
        }
        return job.copy(status = DownloadStatus.DOWNLOADING, updatedAtEpochMs = now, errorCode = null)
    }

    fun pause(job: DownloadJob, now: Long = System.currentTimeMillis()): DownloadJob {
        require(job.status == DownloadStatus.DOWNLOADING) { "Only active downloads can pause" }
        return job.copy(status = DownloadStatus.PAUSED, updatedAtEpochMs = now)
    }

    fun updateProgress(
        job: DownloadJob,
        bytesDownloaded: Long,
        totalBytes: Long?,
        now: Long = System.currentTimeMillis(),
    ): DownloadJob {
        require(job.status == DownloadStatus.DOWNLOADING) { "Progress requires an active download" }
        require(bytesDownloaded >= job.bytesDownloaded) { "Download progress cannot move backwards" }
        require(totalBytes == null || totalBytes >= 0L) { "Total size cannot be negative" }
        require(totalBytes == null || bytesDownloaded <= totalBytes) { "Downloaded bytes exceed total size" }
        return job.copy(
            bytesDownloaded = bytesDownloaded,
            totalBytes = totalBytes,
            updatedAtEpochMs = now,
        )
    }

    fun complete(job: DownloadJob, now: Long = System.currentTimeMillis()): DownloadJob {
        require(job.status == DownloadStatus.DOWNLOADING) { "Only active downloads can complete" }
        require(job.totalBytes == null || job.bytesDownloaded == job.totalBytes) {
            "Download is incomplete"
        }
        return job.copy(status = DownloadStatus.COMPLETED, updatedAtEpochMs = now, errorCode = null)
    }

    fun fail(job: DownloadJob, errorCode: String, now: Long = System.currentTimeMillis()): DownloadJob {
        require(job.status == DownloadStatus.DOWNLOADING || job.status == DownloadStatus.QUEUED) {
            "Only queued or active downloads can fail"
        }
        require(errorCode.isNotBlank() && errorCode.length <= 80)
        return job.copy(status = DownloadStatus.FAILED, errorCode = errorCode, updatedAtEpochMs = now)
    }

    fun retry(job: DownloadJob, now: Long = System.currentTimeMillis()): DownloadJob {
        require(job.status == DownloadStatus.FAILED) { "Only failed downloads can retry" }
        return job.copy(
            status = DownloadStatus.QUEUED,
            bytesDownloaded = 0,
            totalBytes = null,
            errorCode = null,
            updatedAtEpochMs = now,
        )
    }

    /** A process restart cannot leave a job falsely marked as actively downloading. */
    fun recover(job: DownloadJob, now: Long = System.currentTimeMillis()): DownloadJob =
        if (job.status == DownloadStatus.DOWNLOADING) {
            job.copy(status = DownloadStatus.PAUSED, updatedAtEpochMs = now, errorCode = "interrupted")
        } else job
}
