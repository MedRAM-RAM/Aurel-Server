package com.aurel.server.transmission

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Base64

data class TransmissionHttpReply(val status: Int, val body: String, val sessionId: String? = null)

interface TransmissionHttpTransport {
    fun post(url: String, body: String, headers: Map<String, String>): TransmissionHttpReply
}

class UrlConnectionTransmissionTransport(
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 15_000,
    private val maxResponseBytes: Int = 1024 * 1024,
) : TransmissionHttpTransport {
    override fun post(url: String, body: String, headers: Map<String, String>): TransmissionHttpReply {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            val bytes = body.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxResponseBytes) throw IOException("Transmission response too large")
                    out.write(buffer, 0, count)
                }
                out.toString(Charsets.UTF_8.name())
            }.orEmpty()
            return TransmissionHttpReply(status, response, connection.getHeaderField("X-Transmission-Session-Id"))
        } finally {
            connection.disconnect()
        }
    }
}

data class TransmissionSession(
    val version: String,
    val rpcVersion: Int,
    val downloadDirectory: String,
)

data class TransmissionTorrent(
    val id: Int,
    val name: String,
    val status: Int,
    val percentDone: Double,
    val rateDownload: Long,
    val rateUpload: Long,
    val totalSize: Long,
    val downloadDirectory: String,
)

sealed class TransmissionResult<out T> {
    data class Ok<T>(val value: T) : TransmissionResult<T>()
    data class Failure(val reason: TransmissionError, val message: String) : TransmissionResult<Nothing>()
}

enum class TransmissionError { INVALID_URL, UNREACHABLE, UNAUTHORIZED, BAD_RESPONSE, SERVER_ERROR }

/** Transmission RPC client. RPC session IDs are negotiated and retried once after HTTP 409. */
class TransmissionRpcClient(
    endpoint: String,
    private val username: String = "",
    private val password: String = "",
    private val transport: TransmissionHttpTransport = UrlConnectionTransmissionTransport(),
) {
    private val rpcUrl = normalize(endpoint)
    private var sessionId: String? = null

    fun sessionGet(): TransmissionResult<TransmissionSession> = call("session-get") { args ->
        TransmissionSession(
            version = args.optString("version"),
            rpcVersion = args.optInt("rpc-version"),
            downloadDirectory = args.optString("download-dir"),
        )
    }

    fun torrents(): TransmissionResult<List<TransmissionTorrent>> = call(
        "torrent-get",
        JSONObject().put("fields", JSONArray(listOf(
            "id", "name", "status", "percentDone", "rateDownload",
            "rateUpload", "totalSize", "downloadDir",
        ))),
    ) { args ->
        val rows = args.optJSONArray("torrents") ?: JSONArray()
        (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            TransmissionTorrent(
                id = row.optInt("id"),
                name = row.optString("name"),
                status = row.optInt("status"),
                percentDone = row.optDouble("percentDone"),
                rateDownload = row.optLong("rateDownload"),
                rateUpload = row.optLong("rateUpload"),
                totalSize = row.optLong("totalSize"),
                downloadDirectory = row.optString("downloadDir"),
            )
        }
    }

    /** Only magnet URIs with a BitTorrent info-hash are accepted here. */
    fun addMagnet(magnetUri: String): TransmissionResult<Int> {
        if (!isSupportedMagnet(magnetUri)) {
            return TransmissionResult.Failure(TransmissionError.BAD_RESPONSE, "Only valid magnet links with an info-hash can be sent to Transmission")
        }
        return call("torrent-add", JSONObject().put("filename", magnetUri)) { args ->
            val added = args.optJSONObject("torrent-added") ?: args.optJSONObject("torrent-duplicate")
                ?: throw JSONException("missing torrent result")
            added.optInt("id")
        }
    }

    fun start(ids: List<Int>): TransmissionResult<Unit> = torrentAction("torrent-start", ids)
    fun stop(ids: List<Int>): TransmissionResult<Unit> = torrentAction("torrent-stop", ids)

    private fun torrentAction(method: String, ids: List<Int>): TransmissionResult<Unit> {
        if (ids.isEmpty() || ids.any { it <= 0 }) {
            return TransmissionResult.Failure(TransmissionError.BAD_RESPONSE, "At least one valid torrent ID is required")
        }
        return call(method, JSONObject().put("ids", JSONArray(ids))) { }
    }

    private fun <T> call(
        method: String,
        extra: JSONObject = JSONObject(),
        parse: (JSONObject) -> T,
    ): TransmissionResult<T> {
        val root = rpcUrl ?: return TransmissionResult.Failure(TransmissionError.INVALID_URL, "Invalid Transmission RPC address")
        val request = JSONObject().put("method", method).put("arguments", extra).toString()
        val headers = buildMap {
            if (username.isNotEmpty() || password.isNotEmpty()) {
                val raw = "$username:$password"
                put("Authorization", "Basic " + Base64.getEncoder().encodeToString(raw.toByteArray(Charsets.UTF_8)))
            }
            sessionId?.let { put("X-Transmission-Session-Id", it) }
        }
        val first = try {
            transport.post(root, request, headers)
        } catch (_: IOException) {
            return TransmissionResult.Failure(TransmissionError.UNREACHABLE, "Transmission RPC is unreachable")
        } catch (_: Exception) {
            return TransmissionResult.Failure(TransmissionError.UNREACHABLE, "Transmission RPC request failed")
        }
        val reply = if (first.status == 409) {
            val challenge = first.sessionId
                ?: return TransmissionResult.Failure(TransmissionError.BAD_RESPONSE, "Transmission omitted its RPC session ID")
            sessionId = challenge
            try {
                transport.post(root, request, headers + ("X-Transmission-Session-Id" to challenge))
            } catch (_: Exception) {
                return TransmissionResult.Failure(TransmissionError.UNREACHABLE, "Transmission RPC retry failed")
            }
        } else first
        return when (reply.status) {
            401, 403 -> TransmissionResult.Failure(TransmissionError.UNAUTHORIZED, "Transmission rejected the credentials")
            in 200..299 -> try {
                val json = JSONObject(reply.body)
                if (json.optString("result") != "success") {
                    TransmissionResult.Failure(TransmissionError.SERVER_ERROR, "Transmission RPC returned an error")
                } else {
                    TransmissionResult.Ok(parse(json.optJSONObject("arguments") ?: JSONObject()))
                }
            } catch (_: JSONException) {
                TransmissionResult.Failure(TransmissionError.BAD_RESPONSE, "Unexpected response from Transmission RPC")
            }
            else -> TransmissionResult.Failure(TransmissionError.SERVER_ERROR, "Transmission returned HTTP " + reply.status)
        }
    }

    companion object {
        internal fun normalize(raw: String): String? {
            val text = raw.trim().let { if ("://" in it) it else "http://" + it }
            val uri = try { URI(text) } catch (_: Exception) { return null }
            val scheme = uri.scheme?.lowercase()
            val host = uri.host ?: return null
            if ((scheme != "http" && scheme != "https") || uri.userInfo != null) return null
            val path = uri.path.orEmpty().trimEnd('/').let {
                if (it.isEmpty() || it == "/") "/transmission/rpc" else it
            }
            return scheme + "://" + host + (if (uri.port >= 0) ":" + uri.port else "") + path
        }

        internal fun isSupportedMagnet(raw: String): Boolean {
            if (!raw.startsWith("magnet:?", ignoreCase = true)) return false
            return Regex("(?:^|&)xt=urn:btih:(?:[A-Fa-f0-9]{40}|[A-Z2-7a-z2-7]{32})(?:&|$)")
                .containsMatchIn(raw.substringAfter('?'))
        }
    }
}
