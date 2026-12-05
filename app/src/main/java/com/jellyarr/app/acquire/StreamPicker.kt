package com.jellyarr.app.acquire

/** What the user prefers when several sources are offered. */
data class SourcePreference(val maxResolution: Int = 1080, val minSeeders: Int = 1)

/**
 * Chooses among the torrent sources the addons offered: the best resolution that does not pass the preferred one,
 * then the most seeders. A source nobody seeds is only used when nothing else exists.
 */
object StreamPicker {

    @JvmStatic
    fun rank(streams: List<TorrentStream>, pref: SourcePreference): List<TorrentStream> {
        val unique = streams.distinctBy { it.infoHash + "/" + (it.fileIdx ?: -1) }
        val alive = unique.filter { it.seeders >= pref.minSeeders }
        val pool = if (alive.isNotEmpty()) alive else unique
        return pool.sortedWith(
            compareByDescending<TorrentStream> { fits(it.resolution, pref.maxResolution) }
                .thenByDescending { if (fits(it.resolution, pref.maxResolution)) it.resolution else -it.resolution }
                .thenByDescending { it.seeders }
                .thenBy { if (it.sizeBytes > 0) it.sizeBytes else Long.MAX_VALUE },
        )
    }

    /** Unknown resolution counts as within the limit. */
    private fun fits(res: Int, max: Int) = res == 0 || res <= max

    @JvmStatic
    fun best(streams: List<TorrentStream>, pref: SourcePreference): TorrentStream? = rank(streams, pref).firstOrNull()

    /**
     * The source for each wanted episode. Among an episode's equally good sources the one that also serves the most
     * other episodes wins, so a season pack replaces many single downloads.
     */
    @JvmStatic
    fun pickForEpisodes(candidates: Map<EpisodeKey, List<TorrentStream>>, pref: SourcePreference): Map<EpisodeKey, TorrentStream> {
        val ranked = candidates.mapValues { rank(it.value, pref) }.filterValues { it.isNotEmpty() }
        val reach = HashMap<String, Int>()
        for (list in ranked.values) for (h in list.map { it.infoHash }.distinct()) reach[h] = (reach[h] ?: 0) + 1
        val out = LinkedHashMap<EpisodeKey, TorrentStream>()
        for ((ep, list) in ranked) {
            val head = list.first()
            val tier = list.filter { it.resolution == head.resolution }
            out[ep] = tier.withIndex().maxWithOrNull(
                compareBy<IndexedValue<TorrentStream>> { reach[it.value.infoHash] ?: 0 }.thenBy { -it.index },
            )!!.value
        }
        return out
    }

    /**
     * Groups the best source of each wanted episode by torrent, so a season pack that serves several episodes becomes
     * one download that wants several files.
     */
    @JvmStatic
    fun group(picks: Map<EpisodeKey, TorrentStream>): List<Grab> {
        val byHash = LinkedHashMap<String, MutableList<Pair<EpisodeKey, TorrentStream>>>()
        for ((ep, s) in picks.entries.sortedWith(compareBy({ it.key.season }, { it.key.episode }))) {
            byHash.getOrPut(s.infoHash) { ArrayList() }.add(ep to s)
        }
        return byHash.map { (hash, list) ->
            Grab(hash, list.first().second.magnet, list.map { it.first }, list.mapNotNull { it.second.fileIdx })
        }
    }
}

/** One torrent to start, with the episodes it must yield (empty for a movie) and the file indexes the addon named. */
data class Grab(val infoHash: String, val magnet: String, val episodes: List<EpisodeKey>, val fileIdx: List<Int>)
