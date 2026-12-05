package com.jellyarr.app.acquire

/** A title as an addon catalog lists it. [type] is "movie" or "series". */
data class MetaPreview(
    val id: String,
    val type: String,
    val name: String,
    val year: Int,
    val poster: String?,
    val description: String?,
    val rating: String?,
)

/** One episode of a series as the addon's meta lists it. */
data class Video(val season: Int, val episode: Int, val title: String?, val released: String?)

data class Meta(val preview: MetaPreview, val genres: List<String>, val videos: List<Video>) {
    val seasons: List<Int> get() = videos.filter { it.season > 0 }.map { it.season }.distinct().sorted()
    fun episodesOf(season: Int): List<Video> = videos.filter { it.season == season }.sortedBy { it.episode }
}

/** One catalog an addon manifest declares. */
data class CatalogDef(val type: String, val id: String, val name: String, val searchable: Boolean, val needsExtra: Boolean)

data class AddonManifest(val name: String, val resources: Set<String>, val types: Set<String>, val catalogs: List<CatalogDef>)

/** A torrent source an addon offered for one title or episode. */
data class TorrentStream(
    val infoHash: String,
    val fileIdx: Int?,
    val magnet: String,
    val label: String,
    val resolution: Int,
    val seeders: Int,
    val sizeBytes: Long,
    val addon: String,
)

/** A subtitle file an addon offered. [lang] is the addon's own code (usually ISO 639-2, like "ara"). */
data class SubtitleOffer(val url: String, val lang: String, val id: String)

/** Season and episode of one wanted episode. */
data class EpisodeKey(val season: Int, val episode: Int) {
    fun tag(): String = "S%02dE%02d".format(season, episode)
}
