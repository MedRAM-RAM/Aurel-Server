package com.aurel.server.download

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.UUID

data class DownloadTransferResult(
    val file: File,
    val bytesDownloaded: Long,
    val totalBytes: Long?,
)

class DownloadPausedException : Exception("Download paused")

class DownloadTransferException(
    val reason: String,
    val httpStatus: Int? = null,
    cause: Throwable? = null,
) : Exception(reason, cause)

/**
 * Bounded-memory HTTP(S) transfer worker.
 *
 * Redirects are deliberately rejected: following an untrusted redirect can turn a
 * public media URL into an internal-network request. Partial data stays in the
 * private staging directory until a complete response is verified and atomically
 * moved to the destination.
 */
class HttpDownloadWorker(
    private val stagingDirectory: File,
    private val destinationDirectory: File,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val bufferSize: Int = DEFAULT_BUFFER_SIZE,
) {
    init {
        require(connectTimeoutMs > 0 && readTimeoutMs > 0)
        require(maxBytes > 0)
        require(bufferSize in 4 * 1024..256 * 1024)
    }

    fun transfer(
        job: DownloadJob,
        shouldPause: () -> Boolean = { false },
        onProgress: (downloaded: Long, total: Long?) -> Unit = { _, _ -> },
    ): DownloadTransferResult {
        require(job.status == DownloadStatus.DOWNLOADING) { "Job must be active before transfer" }
        require(isUuid(job.id)) { "Invalid download ID" }
        require(isSafeFileName(job.fileName)) { "Invalid output file name" }
        require(job.requestHeaders.keys.none { it.equals("Range", true) || it.equals("Accept-Encoding", true) }) {
            "Download worker controls Range and Accept-Encoding headers"
        }

        val stagingRoot = ensureDirectory(stagingDirectory)
        val destinationRoot = ensureDirectory(destinationDirectory)
        val rawPartial = File(stagingRoot, "${job.id}.part")
        if (Files.isSymbolicLink(rawPartial.toPath())) {
            throw DownloadTransferException("unsafe_staging_path")
        }
        val partial = rawPartial.canonicalFile
        val rawDestination = File(destinationRoot, job.fileName)
        if (Files.isSymbolicLink(rawDestination.toPath())) throw DownloadTransferException("unsafe_destination_path")
        val destination = rawDestination.canonicalFile
        require(partial.parentFile == stagingRoot.canonicalFile) { "Invalid staging path" }
        require(destination.parentFile == destinationRoot.canonicalFile) { "Invalid destination path" }
        if (destination.exists()) throw DownloadTransferException("destination_exists")

        var connection: HttpURLConnection? = null
        try {
            val uri = URL(job.sourceUrl)
            require(uri.protocol.equals("http", true) || uri.protocol.equals("https", true))
            val offset = if (partial.isFile) partial.length() else 0L
            if (offset > maxBytes) throw DownloadTransferException("size_limit_exceeded")

            connection = (uri.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                job.requestHeaders.forEach { (name, value) -> setRequestProperty(name, value) }
            }

            val status = connection.responseCode
            if (status in 300..399) throw DownloadTransferException("redirect_rejected", status)
            if (status !in listOf(HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL)) {
                throw DownloadTransferException("http_error", status)
            }

            val append: Boolean
            val totalBytes: Long?
            val expectedResponseBytes: Long?
            if (status == HttpURLConnection.HTTP_PARTIAL) {
                val range = parseContentRange(connection.getHeaderField("Content-Range"))
                    ?: throw DownloadTransferException("invalid_content_range", status)
                if (range.first != offset) throw DownloadTransferException("range_offset_mismatch", status)
                val total = range.third
                    ?: throw DownloadTransferException("unknown_content_range_total", status)
                if (range.second != total - 1L) {
                    throw DownloadTransferException("incomplete_content_range", status)
                }
                append = offset > 0L
                totalBytes = total
                expectedResponseBytes = range.second - range.first + 1L
                if (total > maxBytes) throw DownloadTransferException("size_limit_exceeded", status)
            } else {
                // A server that ignores Range gets a clean restart, never an append.
                append = false
                totalBytes = connection.getHeaderFieldLong("Content-Length", -1L)
                    .takeIf { it >= 0L }
                expectedResponseBytes = totalBytes
                if (totalBytes != null && totalBytes > maxBytes) {
                    throw DownloadTransferException("size_limit_exceeded", status)
                }
            }

            var downloaded = if (append) offset else 0L
            connection.inputStream.use { input ->
                FileOutputStream(partial, append).use { output ->
                    val buffer = ByteArray(bufferSize)
                    while (true) {
                        if (shouldPause()) throw DownloadPausedException()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        if (downloaded > maxBytes - count) {
                            throw DownloadTransferException("size_limit_exceeded")
                        }
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(downloaded, totalBytes)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }

            if (expectedResponseBytes != null && downloaded - (if (append) offset else 0L) != expectedResponseBytes) {
                throw DownloadTransferException("incomplete_response")
            }
            if (totalBytes != null && downloaded != totalBytes) {
                throw DownloadTransferException("incomplete_response")
            }
            if (!partial.isFile || partial.length() != downloaded) {
                throw DownloadTransferException("staging_file_mismatch")
            }
            if (destination.exists()) throw DownloadTransferException("destination_exists")
            try {
                java.nio.file.Files.move(
                    partial.toPath(), destination.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (unsupported: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(partial.toPath(), destination.toPath())
            }
            return DownloadTransferResult(destination, downloaded, totalBytes)
        } catch (error: DownloadPausedException) {
            throw error
        } catch (error: DownloadTransferException) {
            throw error
        } catch (error: Exception) {
            throw DownloadTransferException("transfer_failed", cause = error)
        } finally {
            connection?.disconnect()
        }
    }

    private fun ensureDirectory(directory: File): File {
        if (!directory.exists() && !directory.mkdirs()) {
            throw DownloadTransferException("storage_unavailable")
        }
        if (!directory.isDirectory) throw DownloadTransferException("storage_unavailable")
        return directory.canonicalFile
    }

    private fun parseContentRange(value: String?): Triple<Long, Long, Long?>? {
        if (value == null) return null
        val match = CONTENT_RANGE.matchEntire(value.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].takeUnless { it == "*" }?.toLongOrNull()
        if (end < start || (total != null && (total <= end))) return null
        return Triple(start, end, total)
    }

    private fun isUuid(value: String): Boolean = try {
        UUID.fromString(value).toString() == value
    } catch (_: IllegalArgumentException) { false }

    private fun isSafeFileName(value: String): Boolean =
        value.isNotBlank() && value.length <= DownloadJob.MAX_FILE_NAME_LENGTH &&
            value != "." && value != ".." &&
            value.none { it == '/' || it == '\\' || it.isISOControl() }

    private companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
        const val DEFAULT_READ_TIMEOUT_MS = 15_000
        const val DEFAULT_MAX_BYTES = 100L * 1024L * 1024L * 1024L
        const val DEFAULT_BUFFER_SIZE = 64 * 1024
        val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+|\\*)", RegexOption.IGNORE_CASE)
    }
}
