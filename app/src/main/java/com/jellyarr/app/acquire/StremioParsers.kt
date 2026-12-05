package com.jellyarr.app.acquire

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** Reads the JSON the Stremio addon protocol returns. Pure: no network, no Android. */
object StremioParsers {

    private val yearRe = Regex("(19|20)\\d\\d")
    private val hashRe = Regex("(?i)^[0-9a-f]{40}$")
    private val magnetHashRe = Regex("(?i)btih:([0-9a-f]{40}|[a-z2-7]{32})")
    private val seedersRe = Regex("(?:👤|seeders?:?)\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val sizeRe = Regex("(?:💾|size:?)?\\s*(\\d+(?:[.,]\\d+)?)\\s*(TB|GB|MB|KB)\\b", RegexOption.IGNORE_CASE)

    @JvmStatic
    fun manifest(json: String): AddonManifest? = try {
        val o = JSONObject(json)
        val res = HashSet<String>()
        o.optJSONArray("resources")?.let { a ->
            for (i in 0 until a.length()) {
                val r = a.opt(i)
                if (r is String) res.add(r) else if (r is JSONObject) res.add(r.optString("name"))
            }
        }
        val types = HashSet<String>()
        o.optJSONArray("types")?.let { a -> for (i in 0 until a.length()) types.add(a.optString(i)) }
        val cats = ArrayList<CatalogDef>()
        o.optJSONArray("catalogs")?.let { a ->
            for (i in 0 until a.length()) {
                val c = a.optJSONObject(i) ?: continue
                var searchable = false
                var required = false
                var genreRequired = false
                val genres = ArrayList<String>()
                c.optJSONArray("genres")?.let { g -> genres.addAll(strings(g)) }
                c.optJSONArray("extra")?.let { ex ->
                    for (j in 0 until ex.length()) {
                        val e = ex.optJSONObject(j) ?: continue
                        if (e.optString("name") == "search") {
                            searchable = true
                            if (e.optBoolean("isRequired")) required = true
                        } else if (e.optString("name") == "genre") {
                            if (genres.isEmpty()) genres.addAll(strings(e.optJSONArray("options")))
                            if (e.optBoolean("isRequired")) genreRequired = true
                        } else if (e.optBoolean("isRequired")) required = true
                    }
                }
                c.optJSONArray("extraRequired")?.let { er ->
                    for (j in 0 until er.length()) if (er.optString(j) == "search") required = true
                }
                c.optJSONArray("extraSupported")?.let { es ->
                    for (j in 0 until es.length()) if (es.optString(j) == "search") searchable = true
                }
                cats.add(CatalogDef(c.optString("type"), c.optString("id"), c.optString("name", c.optString("id")), searchable, required,
                    genres, genreRequired && genres.isNotEmpty()))
            }
        }
        AddonManifest(o.optString("name", ""), res, types, cats)
    } catch (_: Exception) {
        null
    }

    @JvmStatic
    fun catalog(json: String, fallbackType: String): List<MetaPreview> = try {
        previews(JSONObject(json).optJSONArray("metas"), fallbackType)
    } catch (_: Exception) {
        emptyList()
    }

    private fun previews(a: JSONArray?, fallbackType: String): List<MetaPreview> {
        val out = ArrayList<MetaPreview>()
        if (a == null) return out
        for (i in 0 until a.length()) {
            val m = a.optJSONObject(i) ?: continue
            val id = m.optString("id")
            val name = m.optString("name")
            if (id.isEmpty() || name.isEmpty()) continue
            val type = m.optString("type", fallbackType).ifEmpty { fallbackType }
            if (type != "movie" && type != "series") continue
            out.add(preview(m, id, name, type))
        }
        return out
    }

    private fun preview(m: JSONObject, id: String, name: String, type: String): MetaPreview {
        val year = yearRe.find(m.optString("releaseInfo", m.optString("year", "")))?.value?.toInt() ?: 0
        val rating = m.optString("imdbRating", "").takeIf { it.isNotEmpty() && it != "0" }
        return MetaPreview(
            id, type, name, year,
            m.optString("poster", "").takeIf { it.isNotEmpty() },
            m.optString("description", "").takeIf { it.isNotEmpty() },
            rating,
            m.optString("background", "").takeIf { it.isNotEmpty() },
            strings(m.optJSONArray("genres")),
        )
    }

    @JvmStatic
    fun meta(json: String, type: String): Meta? = try {
        parseMeta(JSONObject(json).optJSONObject("meta"), type)
    } catch (_: Exception) {
        null
    }

    private fun parseMeta(m: JSONObject?, type: String): Meta? {
        if (m == null) return null
        val id = m.optString("id")
        val name = m.optString("name")
        if (id.isEmpty() || name.isEmpty()) return null
        val genres = ArrayList<String>()
        m.optJSONArray("genres")?.let { g -> for (i in 0 until g.length()) genres.add(g.optString(i)) }
        val vids = ArrayList<Video>()
        m.optJSONArray("videos")?.let { v ->
            for (i in 0 until v.length()) {
                val e = v.optJSONObject(i) ?: continue
                val s = e.optInt("season", -1)
                val n = e.optInt("episode", e.optInt("number", -1))
                if (s < 0 || n < 0) continue
                vids.add(Video(s, n, e.optString("title", e.optString("name", "")).takeIf { it.isNotEmpty() },
                    e.optString("released", e.optString("firstAired", "")).takeIf { it.isNotEmpty() },
                    e.optString("overview", e.optString("description", "")).takeIf { it.isNotEmpty() },
                    e.optString("thumbnail", "").takeIf { it.isNotEmpty() }))
            }
        }
        return Meta(preview(m, id, name, m.optString("type", type).ifEmpty { type }), genres, vids, details(m))
    }

    private fun strings(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
    }

    /** People from a plain list, or from Cinemeta's "links" (category Cast / Directors / Writers) when the list is absent. */
    private fun people(m: JSONObject, key: String, category: String): List<String> {
        strings(m.optJSONArray(key)).takeIf { it.isNotEmpty() }?.let { return it }
        val links = m.optJSONArray("links") ?: return emptyList()
        return (0 until links.length()).mapNotNull { links.optJSONObject(it) }
            .filter { it.optString("category").equals(category, ignoreCase = true) }
            .map { it.optString("name") }.filter { it.isNotEmpty() }
    }

    private fun details(m: JSONObject): MetaDetails {
        fun str(k: String) = m.optString(k, "").trim().takeIf { it.isNotEmpty() && it != "null" }
        var trailer: String? = null
        m.optJSONArray("trailerStreams")?.let { a ->
            for (i in 0 until a.length()) { trailer = a.optJSONObject(i)?.optString("ytId")?.takeIf { it.isNotEmpty() }; if (trailer != null) break }
        }
        if (trailer == null) m.optJSONArray("trailers")?.let { a ->
            for (i in 0 until a.length()) { trailer = a.optJSONObject(i)?.optString("source")?.takeIf { it.isNotEmpty() }; if (trailer != null) break }
        }
        return MetaDetails(
            runtime = str("runtime"),
            releaseInfo = str("releaseInfo"),
            status = str("status"),
            country = str("country"),
            language = str("language"),
            awards = str("awards"),
            director = people(m, "director", "Directors"),
            writer = people(m, "writer", "Writers"),
            cast = people(m, "cast", "Cast"),
            trailer = trailer,
            logo = str("logo"),
        )
    }

    /** Only the streams that are torrents (an info hash, or a magnet link). */
    @JvmStatic
    fun streams(json: String, addon: String): List<TorrentStream> {
        val out = ArrayList<TorrentStream>()
        try {
            val a = JSONObject(json).optJSONArray("streams") ?: return out
            for (i in 0 until a.length()) {
                val s = a.optJSONObject(i) ?: continue
                parseStream(s, addon)?.let { out.add(it) }
            }
        } catch (_: Exception) {
            // an addon that answers garbage offers nothing
        }
        return out
    }

    private fun parseStream(s: JSONObject, addon: String): TorrentStream? {
        var hash = s.optString("infoHash", "").lowercase(Locale.ROOT)
        val url = s.optString("url", "")
        if (!hashRe.matches(hash)) {
            hash = if (url.startsWith("magnet:", true)) magnetHashRe.find(url)?.groupValues?.get(1)?.lowercase(Locale.ROOT) ?: "" else ""
            if (!hashRe.matches(hash)) return null
        }
        val title = s.optString("title", "")
        val name = s.optString("name", "")
        val hints = s.optJSONObject("behaviorHints")
        val text = "$name\n$title\n" + (hints?.optString("filename", "") ?: "")
        val label = (hints?.optString("filename", "")?.takeIf { it.isNotEmpty() } ?: title.lineSequence().firstOrNull() ?: name).trim()
        val trackers = ArrayList<String>()
        s.optJSONArray("sources")?.let { src ->
            for (i in 0 until src.length()) {
                val v = src.optString(i)
                if (v.startsWith("tracker:")) trackers.add(v.removePrefix("tracker:"))
            }
        }
        val fileIdx = if (s.has("fileIdx")) s.optInt("fileIdx", -1).takeIf { it >= 0 } else null
        val seeders = s.optInt("seeders", seedersRe.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0)
        var size = hints?.optLong("videoSize", 0L) ?: 0L
        if (size <= 0L) size = sizeBytes(text)
        return TorrentStream(hash, fileIdx, magnet(hash, label, trackers), label, resolution(text), seeders, size, addon)
    }

    @JvmStatic
    fun magnet(hash: String, name: String, trackers: List<String>): String {
        val sb = StringBuilder("magnet:?xt=urn:btih:").append(hash)
        if (name.isNotEmpty()) sb.append("&dn=").append(URLEncoder.encode(name, "UTF-8"))
        for (t in trackers.distinct().take(12)) sb.append("&tr=").append(URLEncoder.encode(t, "UTF-8"))
        return sb.toString()
    }

    @JvmStatic
    fun resolution(text: String): Int {
        val t = text.lowercase(Locale.ROOT)
        return when {
            Regex("2160p|\\b4k\\b|\\buhd\\b").containsMatchIn(t) -> 2160
            Regex("1080p|\\bfhd\\b").containsMatchIn(t) -> 1080
            Regex("720p").containsMatchIn(t) -> 720
            Regex("480p|\\bsd\\b").containsMatchIn(t) -> 480
            else -> 0
        }
    }

    @JvmStatic
    fun sizeBytes(text: String): Long {
        val m = sizeRe.find(text) ?: return 0L
        val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
        val mult = when (m.groupValues[2].uppercase(Locale.ROOT)) {
            "TB" -> 1L shl 40
            "GB" -> 1L shl 30
            "MB" -> 1L shl 20
            else -> 1L shl 10
        }
        return (v * mult).toLong()
    }

    @JvmStatic
    fun subtitles(json: String): List<SubtitleOffer> {
        val out = ArrayList<SubtitleOffer>()
        try {
            val a = JSONObject(json).optJSONArray("subtitles") ?: return out
            for (i in 0 until a.length()) {
                val s = a.optJSONObject(i) ?: continue
                val url = s.optString("url")
                if (!url.startsWith("http")) continue
                out.add(SubtitleOffer(url, s.optString("lang", "").lowercase(Locale.ROOT), s.optString("id", url)))
            }
        } catch (_: Exception) {
            // nothing offered
        }
        return out
    }
}
