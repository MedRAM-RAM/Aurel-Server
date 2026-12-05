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
    /** Wide backdrop image, when the catalog gives one. */
    val background: String? = null,
    val genres: List<String> = emptyList(),
) {
    /** Cinemeta's small backdrop (about 25 KB) for rows and the hero; the full one is for the title page. */
    val backgroundSmall: String?
        get() = background?.replace("/background/medium/", "/background/small/")?.replace("/background/large/", "/background/small/")
}

/** One episode of a series as the addon's meta lists it. */
data class Video(
    val season: Int,
    val episode: Int,
    val title: String?,
    val released: String?,
    val overview: String? = null,
    val thumbnail: String? = null,
)

/** Extra facts a meta page gives beyond the catalog preview. Every field is optional. */
data class MetaDetails(
    val runtime: String? = null,
    val releaseInfo: String? = null,
    val status: String? = null,
    val country: String? = null,
    val language: String? = null,
    val awards: String? = null,
    val director: List<String> = emptyList(),
    val writer: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    /** YouTube video id of the first trailer. */
    val trailer: String? = null,
    val logo: String? = null,
)

data class Meta(
    val preview: MetaPreview,
    val genres: List<String>,
    val videos: List<Video>,
    val details: MetaDetails = MetaDetails(),
) {
    val seasons: List<Int> get() = videos.filter { it.season > 0 }.map { it.season }.distinct().sorted()
    fun episodesOf(season: Int): List<Video> = videos.filter { it.season == season }.sortedBy { it.episode }
}

/** One catalog an addon manifest declares. */
data class CatalogDef(
    val type: String,
    val id: String,
    val name: String,
    val searchable: Boolean,
    val needsExtra: Boolean,
    /** Genre values the catalog accepts (Cinemeta lists them; others may not). */
    val genres: List<String> = emptyList(),
    /** The catalog only answers with a genre (Cinemeta's "New" by year): the first option is used by default. */
    val genreRequired: Boolean = false,
)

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
