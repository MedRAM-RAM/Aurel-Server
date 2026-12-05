package com.jellyarr.app.acquire

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A series the user follows: new episodes are requested as soon as they are released. */
class Followed(
    val imdbId: String,
    val title: String,
    val year: Int,
    val poster: String?,
    /** Episodes already seen as released ("season:episode"); only episodes outside this set are new. */
    val known: MutableSet<String>,
    var checkedAt: Long,
) {
    fun toJson(): JSONObject = JSONObject().put("imdb", imdbId).put("title", title).put("year", year)
        .put("poster", poster ?: "").put("known", JSONArray(known.toList())).put("checked", checkedAt)

    companion object {
        fun fromJson(o: JSONObject): Followed {
            val k = HashSet<String>()
            o.optJSONArray("known")?.let { a -> for (i in 0 until a.length()) k.add(a.optString(i)) }
            return Followed(o.optString("imdb"), o.optString("title"), o.optInt("year"),
                o.optString("poster").takeIf { it.isNotEmpty() }, k, o.optLong("checked"))
        }
    }
}

/** Followed series, in one JSON file next to the requests. Thread-safe. */
class FollowStore(private val file: File) {
    private val items = LinkedHashMap<String, Followed>()
    private var loaded = false

    @Synchronized
    private fun load() {
        if (loaded) return
        loaded = true
        try {
            if (!file.isFile) return
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { Followed.fromJson(it) }?.let { items[it.imdbId] = it }
        } catch (_: Exception) {
            // unreadable: start clean
        }
    }

    @Synchronized fun all(): List<Followed> { load(); return items.values.toList() }
    @Synchronized fun get(imdbId: String): Followed? { load(); return items[imdbId] }
    @Synchronized fun isFollowed(imdbId: String): Boolean { load(); return items.containsKey(imdbId) }

    @Synchronized
    fun follow(f: Followed) {
        load()
        items[f.imdbId] = f
        persist()
    }

    @Synchronized
    fun unfollow(imdbId: String) {
        load()
        if (items.remove(imdbId) != null) persist()
    }

    @Synchronized
    fun save() { load(); persist() }

    /** True when some followed series was not checked in the last [everyMs]. Cheap: no disk read after the first. */
    @Synchronized
    fun due(now: Long, everyMs: Long): Boolean { load(); return items.values.any { now - it.checkedAt >= everyMs } }

    private fun persist() {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(JSONArray(items.values.map { it.toJson() }).toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    companion object {
        fun key(e: EpisodeKey) = "${e.season}:${e.episode}"

        /** Released episodes (aired on or before [today]) that are not in [known], in order. Pure. */
        @JvmStatic
        fun newlyReleased(videos: List<Video>, known: Set<String>, today: String): List<EpisodeKey> =
            videos.asSequence()
                .filter { it.season > 0 && it.released != null && !RequestText.isFuture(it.released, today) }
                .map { EpisodeKey(it.season, it.episode) }
                .filter { key(it) !in known }
                .distinct()
                .sortedWith(compareBy({ it.season }, { it.episode }))
                .toList()
    }
}
