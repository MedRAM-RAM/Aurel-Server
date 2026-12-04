package com.aurel.server.stremio

import com.aurel.server.jellyfin.HttpTransport
import com.aurel.server.jellyfin.ResponseTooLargeException
import com.aurel.server.jellyfin.UrlConnectionTransport
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

/**
 * Client for one Stremio add-on (manifest, catalog, meta, stream resources).
 * Add-ons are metadata/stream providers: nothing here searches indexers, and every
 * stream is classified so the download engine only receives what is really downloadable.
 */
class StremioAddonClient(
    addonUrl: String,
    private val transport: HttpTransport = UrlConnectionTransport(),
) {
    private val base: String? = normalize(addonUrl)
    private var manifest: AddonManifest? = null

    fun manifest(): StremioResult<AddonManifest> {
        manifest?.let { return StremioResult.Ok(it) }
        return get("/manifest.json") { body ->
            val o = JSONObject(body)
            val types = strings(o.optJSONArray("types"))
            val resources = o.optJSONArray("resources")
            AddonManifest(
                id = o.getString("id"),
                name = o.optString("name"),
                version = o.optString("version"),
                types = types,
                resources = (0 until (resources?.length() ?: 0)).map { i ->
                    when (val r = resources!!.get(i)) {
                        is String -> AddonResource(r, emptyList(), emptyList())
                        is JSONObject -> AddonResource(
                            r.getString("name"), strings(r.optJSONArray("types")), strings(r.optJSONArray("idPrefixes")),
                        )
                        else -> throw JSONException("bad resource")
                    }
                },
                catalogs = (0 until (o.optJSONArray("catalogs")?.length() ?: 0)).map { i ->
                    val c = o.getJSONArray("catalogs").getJSONObject(i)
                    AddonCatalog(c.getString("type"), c.getString("id"), c.optString("name"))
                },
            )
        }.also { if (it is StremioResult.Ok) manifest = it.value }
    }

    fun catalog(type: String, catalogId: String, search: String? = null): StremioResult<List<MetaPreview>> {
        val extra = search?.let { "/search=" + enc(it) }.orEmpty()
        return resource("catalog", type, catalogId, "/catalog/${enc(type)}/${enc(catalogId)}$extra.json", checkId = false) { body ->
            val arr = JSONObject(body).getJSONArray("metas")
            (0 until arr.length()).map { i ->
                val m = arr.getJSONObject(i)
                MetaPreview(m.getString("id"), m.optString("type", type), m.optString("name"),
                    m.optString("releaseInfo").ifEmpty { null }, m.optString("poster").ifEmpty { null })
            }
        }
    }

    fun meta(type: String, id: String): StremioResult<Meta> =
        resource("meta", type, id, "/meta/${enc(type)}/${enc(id)}.json") { body ->
            val m = JSONObject(body).getJSONObject("meta")
            Meta(m.getString("id"), m.optString("type", type), m.optString("name"),
                m.optString("description").ifEmpty { null }, m.optString("releaseInfo").ifEmpty { null })
        }

    fun streams(type: String, id: String): StremioResult<List<StreamCandidate>> =
        resource("stream", type, id, "/stream/${enc(type)}/${enc(id)}.json") { body ->
            val arr = JSONObject(body).getJSONArray("streams")
            (0 until arr.length()).map { classify(arr.getJSONObject(it)) }
        }

    private fun <T> resource(
        name: String, type: String, id: String, path: String, checkId: Boolean = true, parse: (String) -> T,
    ): StremioResult<T> {
        val m = when (val r = manifest()) {
            is StremioResult.Ok -> r.value
            is StremioResult.Failure -> return r
        }
        val ok = if (checkId) m.supports(name, type, id) else m.resources.any { it.name == name }
        if (!ok) return StremioResult.Failure(StremioError.UNSUPPORTED_RESOURCE, "Add-on does not provide $name for $type")
        return get(path, parse)
    }

    private fun <T> get(path: String, parse: (String) -> T): StremioResult<T> {
        val root = base ?: return StremioResult.Failure(StremioError.INVALID_URL, "Invalid add-on address")
        val reply = try {
            transport.request("GET", root + path, mapOf("Accept" to "application/json"))
        } catch (e: ResponseTooLargeException) {
            return StremioResult.Failure(StremioError.BAD_RESPONSE, "Add-on response is too large")
        } catch (e: IOException) {
            return StremioResult.Failure(StremioError.UNREACHABLE, "Add-on is unreachable")
        }
        return when (reply.status) {
            in 200..299 -> try {
                StremioResult.Ok(parse(reply.body))
            } catch (e: JSONException) {
                StremioResult.Failure(StremioError.BAD_RESPONSE, "Unexpected response from add-on")
            }
            404 -> StremioResult.Failure(StremioError.NOT_FOUND, "Add-on resource not found")
            else -> StremioResult.Failure(StremioError.SERVER_ERROR, "Add-on returned HTTP ${reply.status}")
        }
    }

    companion object {
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        private fun strings(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }

        /** Accepts https/http/stremio://, drops "/manifest.json", query, fragment and credentials. */
        internal fun normalize(raw: String): String? {
            var text = raw.trim()
            if (text.startsWith("stremio://", ignoreCase = true)) text = "https://" + text.substring(10)
            val uri = try { URI(text) } catch (e: Exception) { return null }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host ?: return null
            if (uri.userInfo != null) return null
            val port = if (uri.port >= 0) ":${uri.port}" else ""
            val path = uri.rawPath.orEmpty().removeSuffix("/manifest.json").trimEnd('/')
            return "$scheme://$host$port$path"
        }

        /** Only request headers a CDN legitimately needs; everything else is dropped. */
        private val HEADER_ALLOWLIST = setOf("user-agent", "referer", "origin", "accept", "accept-language")
        private const val MAX_HEADERS = 8
        private const val MAX_HEADER_VALUE = 1024
        private val TOKEN = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")

        /** http(s) with a host and no user-info; anything malformed is rejected. */
        internal fun isSafeHttpUrl(raw: String): Boolean {
            if (raw.any { it.code < 0x21 || it.code == 0x7f }) return false
            val uri = try { URI(raw) } catch (e: Exception) { return false }
            val scheme = uri.scheme?.lowercase()
            return (scheme == "http" || scheme == "https") && !uri.host.isNullOrEmpty() && uri.userInfo == null
        }

        /** Strict allowlist: valid name, no control characters, bounded size and count. */
        internal fun safeHeaders(h: JSONObject?): Map<String, String> {
            if (h == null) return emptyMap()
            val out = LinkedHashMap<String, String>()
            for (name in h.keys()) {
                if (out.size >= MAX_HEADERS) break
                if (name.lowercase() !in HEADER_ALLOWLIST || !TOKEN.matches(name)) continue
                val value = h.optString(name)
                if (value.isEmpty() || value.length > MAX_HEADER_VALUE || value.any { it.code < 0x20 && it != '\t' || it.code == 0x7f }) continue
                out[name] = value
            }
            return out
        }

        /** Decides what the download engine may do with a stream. */
        internal fun classify(s: JSONObject): StreamCandidate {
            val title = s.optString("title").ifEmpty { s.optString("name") }
            val hints = s.optJSONObject("behaviorHints")
            val size = hints?.optLong("videoSize", -1L)?.takeIf { it > 0 }
            val url = s.optString("url").ifEmpty { null }
            val hash = s.optString("infoHash").lowercase().ifEmpty { null }
            return when {
                url != null && isSafeHttpUrl(url) -> {
                    val h = hints?.optJSONObject("proxyHeaders")?.optJSONObject("request")
                    StreamCandidate(title, StreamKind.DIRECT_HTTP, url = url, sizeBytes = size, headers = safeHeaders(h))
                }
                hash != null && Regex("[0-9a-f]{40}").matches(hash) ->
                    StreamCandidate(title, StreamKind.TORRENT, infoHash = hash,
                        fileIdx = s.optInt("fileIdx", -1).takeIf { it >= 0 }, sizeBytes = size)
                s.optString("externalUrl").isNotEmpty() || s.optString("ytId").isNotEmpty() ->
                    StreamCandidate(title, StreamKind.EXTERNAL_ONLY)
                else -> StreamCandidate(title, StreamKind.UNSUPPORTED)
            }
        }
    }
}
