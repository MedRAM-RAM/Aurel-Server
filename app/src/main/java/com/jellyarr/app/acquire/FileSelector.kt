package com.jellyarr.app.acquire

import com.jellyarr.app.services.MediaNameParser
import java.util.Locale

/** One file inside a torrent as Transmission lists it. */
data class TorrentFile(val index: Int, val name: String, val length: Long)

/** The files to keep from a torrent; [episodeOf] says which episode each one is (null for a movie). */
data class Selection(val indexes: List<Int>, val episodeOf: Map<Int, EpisodeKey?>)

/** Picks, among the files of a torrent, the ones that are the movie or the requested episodes. */
object FileSelector {
    private val video = Regex("(?i).+\\.(mkv|mp4|avi|mov|webm|m4v|ts|m2ts|wmv|mpg|mpeg)$")
    private val sample = Regex("(?i)(?:.*[^a-z])?sample(?:[^a-z].*)?")

    @JvmStatic
    fun isVideo(name: String): Boolean {
        val base = name.substringAfterLast('/')
        return video.matches(base) && !sample.matches(base)
    }

    @JvmStatic
    fun select(files: List<TorrentFile>, movie: Boolean, wanted: List<EpisodeKey>, hints: List<Int>): Selection {
        val videos = files.filter { isVideo(it.name) }
        if (movie) {
            val big = videos.maxByOrNull { it.length } ?: return Selection(emptyList(), emptyMap())
            return Selection(listOf(big.index), mapOf(big.index to null))
        }
        val want = wanted.toSet()
        val picked = LinkedHashMap<Int, EpisodeKey?>()
        val seen = HashSet<EpisodeKey>()
        for (f in videos) {
            val p = MediaNameParser.parse(f.name.substringAfterLast('/'), f.name.substringBeforeLast('/', "").substringAfterLast('/').ifEmpty { null })
            if (!p.episode || p.episodeNum < 0) continue
            val last = if (p.endEpisode > p.episodeNum) p.endEpisode else p.episodeNum
            for (e in p.episodeNum..last) {
                val key = EpisodeKey(if (p.season > 0) p.season else 1, e)
                if (key in want && seen.add(key)) {
                    picked[f.index] = key
                    break
                }
            }
        }
        if (picked.isEmpty() && want.size == 1) {
            // No name matched: trust the file the addon pointed at.
            for (h in hints) {
                val f = videos.firstOrNull { it.index == h } ?: continue
                picked[f.index] = want.first()
            }
        }
        return Selection(picked.keys.toList(), picked)
    }

    @JvmStatic
    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
}
