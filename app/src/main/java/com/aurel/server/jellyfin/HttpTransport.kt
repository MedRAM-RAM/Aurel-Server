package com.aurel.server.jellyfin

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

data class HttpReply(val status: Int, val body: String)

/** Minimal seam so the connector can be tested without a network. */
interface HttpTransport {
    /** Throws java.io.IOException when the server cannot be reached. */
    fun request(method: String, url: String, headers: Map<String, String>): HttpReply
}

/** Thrown when a response body is larger than the configured limit. */
class ResponseTooLargeException(limit: Long) : IOException("Response exceeds $limit bytes")

/** Reads at most [limit] bytes; throws [ResponseTooLargeException] instead of buffering more. */
internal fun InputStream.readLimited(limit: Long): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8 * 1024)
    var total = 0L
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        if (total > limit) throw ResponseTooLargeException(limit)
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/** Dependency-free transport on HttpURLConnection (no extra libraries, low memory). */
class UrlConnectionTransport(
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 15_000,
    /** Hard cap on a response body (default 4 MiB) so a rogue endpoint cannot exhaust memory. */
    private val maxResponseBytes: Long = 4L * 1024 * 1024,
) : HttpTransport {
    override fun request(method: String, url: String, headers: Map<String, String>): HttpReply {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.instanceFollowRedirects = false
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (method == "POST") {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(0)
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            if (conn.contentLengthLong > maxResponseBytes) throw ResponseTooLargeException(maxResponseBytes)
            val body = stream?.use { it.readLimited(maxResponseBytes).toString(Charsets.UTF_8) }.orEmpty()
            return HttpReply(status, body)
        } finally {
            conn.disconnect()
        }
    }
}
