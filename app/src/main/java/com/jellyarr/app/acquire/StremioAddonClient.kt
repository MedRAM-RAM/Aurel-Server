package com.jellyarr.app.acquire

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Talks to Stremio addons over HTTP. Every call blocks: run it off the UI thread. */
object StremioAddonClient {
    private const val UA = "AurelServer/2.0"
    private const val MAX_BYTES = 6 * 1024 * 1024

    @JvmStatic
    fun fetch(url: String, timeoutMs: Int = 15000): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/json")
                instanceFollowRedirects = true
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { it.readNBytesCapped(MAX_BYTES) }?.toString(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCapped(cap: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > cap) return null
        }
        return out.toByteArray()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    @JvmStatic
    fun manifest(base: String): AddonManifest? = fetch("$base/manifest.json")?.let { StremioParsers.manifest(it) }

    @JvmStatic
    fun catalog(base: String, type: String, id: String, skip: Int = 0, genre: String? = null): List<MetaPreview> {
        val extra = buildList {
            if (genre != null) add("genre=${enc(genre)}")
            if (skip > 0) add("skip=$skip")
        }
        val path = if (extra.isEmpty()) "" else "/" + extra.joinToString("&")
        val body = fetch("$base/catalog/$type/${enc(id)}$path.json") ?: return emptyList()
        return StremioParsers.catalog(body, type)
    }

    @JvmStatic
    fun search(base: String, type: String, catalogId: String, query: String): List<MetaPreview> {
        val body = fetch("$base/catalog/$type/${enc(catalogId)}/search=${enc(query)}.json") ?: return emptyList()
        return StremioParsers.catalog(body, type)
    }

    @JvmStatic
    fun meta(base: String, type: String, id: String): Meta? =
        fetch("$base/meta/$type/${enc(id)}.json")?.let { StremioParsers.meta(it, type) }

    /** Video id Stremio addons expect: "tt123" for a movie, "tt123:1:2" for an episode. */
    @JvmStatic
    fun videoId(imdbId: String, episode: EpisodeKey?): String =
        if (episode == null) imdbId else "$imdbId:${episode.season}:${episode.episode}"

    @JvmStatic
    fun streams(base: String, type: String, videoId: String): List<TorrentStream> {
        val body = fetch("$base/stream/$type/${enc(videoId).replace("%3A", ":")}.json", 25000) ?: return emptyList()
        return StremioParsers.streams(body, AddonUrl.label(base))
    }

    @JvmStatic
    fun subtitles(base: String, type: String, videoId: String): List<SubtitleOffer> {
        val body = fetch("$base/subtitles/$type/${enc(videoId).replace("%3A", ":")}.json", 25000) ?: return emptyList()
        return StremioParsers.subtitles(body)
    }
}
