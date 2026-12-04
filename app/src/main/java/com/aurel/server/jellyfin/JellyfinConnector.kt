package com.aurel.server.jellyfin

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

/**
 * Talks to an independent Jellyfin server over its HTTP API. Aurel-Server never
 * touches Jellyfin internals: scanning, playback and transcoding stay in Jellyfin.
 * The API key is only sent as a header and never appears in URLs, messages or logs.
 */
class JellyfinConnector(
    baseUrl: String,
    private val apiKey: String,
    private val transport: HttpTransport = UrlConnectionTransport(),
) {
    private val base: String? = normalize(baseUrl)

    private fun headers() = mapOf(
        "Accept" to "application/json",
        "Authorization" to "MediaBrowser Token=\"$apiKey\"",
    )

    /** Public info; also proves the address is a Jellyfin server. No key needed. */
    fun serverInfo(): JellyfinResult<JellyfinServerInfo> =
        call("GET", "/System/Info/Public", authenticated = false) { body ->
            val o = JSONObject(body)
            JellyfinServerInfo(
                id = o.optString("Id"),
                name = o.optString("ServerName"),
                version = o.optString("Version"),
            ).takeIf { it.id.isNotEmpty() } ?: throw JSONException("not a Jellyfin server")
        }

    /** Reachable AND the API key is accepted (admin endpoint). */
    fun validateConnection(): JellyfinResult<JellyfinServerInfo> {
        val info = serverInfo()
        if (info !is JellyfinResult.Ok) return info
        return when (val auth = call("GET", "/System/Info", authenticated = true) { it }) {
            is JellyfinResult.Ok -> info
            is JellyfinResult.Failure -> auth
        }
    }

    fun libraries(): JellyfinResult<List<JellyfinLibrary>> =
        call("GET", "/Library/VirtualFolders", authenticated = true) { body ->
            val arr = JSONArray(body)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val locs = o.optJSONArray("Locations")
                JellyfinLibrary(
                    id = o.optString("ItemId"),
                    name = o.optString("Name"),
                    type = o.optString("CollectionType").ifEmpty { null },
                    locations = (0 until (locs?.length() ?: 0)).map { locs!!.getString(it) },
                )
            }
        }

    /** Asks Jellyfin to rescan; [libraryId] null refreshes every library. */
    fun refresh(libraryId: String? = null): JellyfinResult<Unit> {
        if (libraryId == null) {
            return call("POST", "/Library/Refresh", authenticated = true) { }
        }
        val id = URLEncoder.encode(libraryId, "UTF-8")
        return call("POST", "/Items/$id/Refresh?Recursive=true", authenticated = true) { }
    }

    private fun <T> call(
        method: String,
        path: String,
        authenticated: Boolean,
        parse: (String) -> T,
    ): JellyfinResult<T> {
        val root = base ?: return JellyfinResult.Failure(JellyfinError.INVALID_URL, "Invalid Jellyfin address")
        if (authenticated && apiKey.isBlank()) {
            return JellyfinResult.Failure(JellyfinError.UNAUTHORIZED, "API key is missing")
        }
        val reply = try {
            transport.request(method, root + path, if (authenticated) headers() else mapOf("Accept" to "application/json"))
        } catch (e: ResponseTooLargeException) {
            return JellyfinResult.Failure(JellyfinError.BAD_RESPONSE, "Jellyfin response is too large")
        } catch (e: IOException) {
            return JellyfinResult.Failure(JellyfinError.UNREACHABLE, "Jellyfin is unreachable")
        }
        return when (reply.status) {
            in 200..299 -> try {
                JellyfinResult.Ok(parse(reply.body))
            } catch (e: JSONException) {
                JellyfinResult.Failure(JellyfinError.BAD_RESPONSE, "Unexpected response from Jellyfin")
            }
            401, 403 -> JellyfinResult.Failure(JellyfinError.UNAUTHORIZED, "Jellyfin rejected the API key")
            404 -> JellyfinResult.Failure(JellyfinError.NOT_FOUND, "Jellyfin endpoint or item not found")
            else -> JellyfinResult.Failure(JellyfinError.SERVER_ERROR, "Jellyfin returned HTTP ${reply.status}")
        }
    }

    companion object {
        /** Accepts http(s) URLs only, strips credentials, query and trailing slash. */
        internal fun normalize(raw: String): String? {
            val text = raw.trim().let { if ("://" in it) it else "http://$it" }
            val uri = try { URI(text) } catch (e: Exception) { return null }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host ?: return null
            if (uri.userInfo != null) return null
            val port = if (uri.port >= 0) ":${uri.port}" else ""
            return "$scheme://$host$port${uri.path.orEmpty().trimEnd('/')}"
        }
    }
}
