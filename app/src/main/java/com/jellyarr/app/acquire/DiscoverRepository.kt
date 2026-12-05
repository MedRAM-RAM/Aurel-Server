package com.jellyarr.app.acquire

import android.content.Context
import com.jellyarr.app.services.JellyfinLibraryClient
import com.jellyarr.app.services.ReleaseQuality
import com.jellyarr.app.services.TorrentSearch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** One catalog of one addon: a row on the Discover home. */
data class Shelf(val base: String, val def: CatalogDef, val genre: String? = null) {
    val key: String get() = "$base|${def.type}|${def.id}|${genre ?: ""}"
}

/** Where a title stands for this phone: nothing yet, asked for, on its way, or in the Jellyfin library. */
enum class TitleState { NONE, REQUESTED, DOWNLOADING, FAILED, IN_LIBRARY }

/** A downloadable release of a title, from a stream addon or a public index. */
data class Release(
    val name: String,
    val infoHash: String,
    val magnet: String,
    val fileIdx: Int?,
    val sizeBytes: Long,
    val seeders: Int,
    val source: String,
    val resolution: Int,
    val quality: String,
    /** Sort key for "best": quality rank, then seeders. */
    val rank: Int,
    val fromAddon: Boolean,
)

/**
 * Everything the Discover screens read. Catalog rows are kept in memory and on disk, so the screen opens full and
 * refreshes in the background; title pages and the library state are cached for a few minutes. Every call blocks:
 * run it off the UI thread.
 */
class DiscoverRepository(ctx: Context) {
    private val app = ctx.applicationContext
    private val diskDir = File(app.cacheDir, "discover")
    private val rows = ConcurrentHashMap<String, Pair<Long, List<MetaPreview>>>()
    private val manifests = ConcurrentHashMap<String, Pair<Long, AddonManifest>>()
    private val metas = ConcurrentHashMap<String, Meta>()
    @Volatile private var library: Pair<Long, Set<String>>? = null

    // ---- catalogs ----------------------------------------------------------------------------------------------------

    fun manifest(base: String): AddonManifest? {
        val now = System.currentTimeMillis()
        manifests[base]?.let { if (now - it.first < MANIFEST_MS) return it.second }
        val fresh = StremioAddonClient.manifest(base)
        if (fresh != null) {
            manifests[base] = now to fresh
            return fresh
        }
        return manifests[base]?.second
    }

    /** The rows of the home screen for [type], in the order the addons list their catalogs. */
    fun shelves(type: String): List<Shelf> {
        val out = ArrayList<Shelf>()
        for (base in AddonStore.list(app, AddonRole.CATALOG)) {
            val m = manifest(base) ?: continue
            for (c in m.catalogs.filter { it.type == type && !it.needsExtra }) {
                out.add(Shelf(base, c, if (c.genreRequired) c.genres.firstOrNull() else null))
            }
        }
        return out
    }

    /** Genre rows for [type], from the first catalog that lists genres (Cinemeta's "Popular"). */
    fun genres(type: String): Pair<Shelf, List<String>>? {
        for (base in AddonStore.list(app, AddonRole.CATALOG)) {
            val m = manifest(base) ?: continue
            val c = m.catalogs.firstOrNull { it.type == type && !it.needsExtra && !it.genreRequired && it.genres.isNotEmpty() } ?: continue
            return Shelf(base, c) to c.genres
        }
        return null
    }

    /** The last copy of a row, however old (memory, then disk), or null. */
    fun cachedRow(s: Shelf): List<MetaPreview>? {
        rows[s.key]?.let { return it.second }
        val f = diskFile(s.key)
        if (!f.isFile) return null
        return try {
            val list = fromJson(JSONArray(f.readText()))
            rows[s.key] = f.lastModified() to list
            list
        } catch (_: Exception) {
            null
        }
    }

    fun isFresh(s: Shelf): Boolean = rows[s.key]?.let { System.currentTimeMillis() - it.first < ROW_MS } ?: false

    /** A page of a row. Page 0 is cached; later pages ("see all") are not. */
    fun row(s: Shelf, skip: Int = 0): List<MetaPreview> {
        if (skip == 0) rows[s.key]?.let { if (System.currentTimeMillis() - it.first < ROW_MS) return it.second }
        val list = StremioAddonClient.catalog(s.base, s.def.type, s.def.id, skip, s.genre)
        if (skip > 0) return list
        if (list.isEmpty()) return rows[s.key]?.second ?: emptyList()
        rows[s.key] = System.currentTimeMillis() to list
        try {
            diskDir.mkdirs()
            val f = diskFile(s.key)
            val tmp = File(f.path + ".tmp")
            tmp.writeText(toJson(list).toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (_: Exception) {
            // the disk copy is only a head start for the next launch
        }
        return list
    }

    fun search(type: String, query: String): List<MetaPreview> {
        val found = LinkedHashMap<String, MetaPreview>()
        for (base in AddonStore.list(app, AddonRole.CATALOG)) {
            val m = manifest(base) ?: continue
            for (c in m.catalogs.filter { it.type == type && it.searchable }.take(2)) {
                StremioAddonClient.search(base, type, c.id, query).forEach { found.putIfAbsent(it.id, it) }
            }
            if (found.size >= 40) break
        }
        return found.values.toList()
    }

    /** The full page of a title: the first catalog addon that knows it. Cached for the session. */
    fun meta(type: String, id: String): Meta? {
        metas["$type/$id"]?.let { return it }
        for (base in AddonStore.list(app, AddonRole.CATALOG)) {
            val m = StremioAddonClient.meta(base, type, id) ?: continue
            metas["$type/$id"] = m
            return m
        }
        return null
    }

    fun cachedMeta(type: String, id: String): Meta? = metas["$type/$id"]

    fun clearCache() {
        rows.clear()
        manifests.clear()
        metas.clear()
        library = null
        diskDir.listFiles()?.forEach { it.delete() }
    }

    // ---- state ---------------------------------------------------------------------------------------------------------

    /** IMDb ids in the Jellyfin library (empty when Jellyfin cannot be read). Cached for two minutes. */
    fun libraryIds(force: Boolean = false): Set<String> {
        val now = System.currentTimeMillis()
        library?.let { if (!force && now - it.first < LIBRARY_MS) return it.second }
        val ids = try { JellyfinLibraryClient.imdbIds(app) } catch (_: Throwable) { library?.second ?: emptySet() }
        library = now to ids
        return ids
    }

    fun knownLibraryIds(): Set<String> = library?.second ?: emptySet()

    /** The state of a title from the requests and the last library read (no network). */
    fun stateOf(id: String, libraryIds: Set<String> = knownLibraryIds()): TitleState {
        if (id.lowercase() in libraryIds) return TitleState.IN_LIBRARY
        val reqs = AcquisitionPipeline.store(app).all().filter { it.imdbId == id }
        if (reqs.isEmpty()) return TitleState.NONE
        return when {
            reqs.any { it.status == RequestStatus.DOWNLOADING || it.status == RequestStatus.IMPORTING } -> TitleState.DOWNLOADING
            reqs.any { it.status == RequestStatus.SEARCHING } -> TitleState.REQUESTED
            reqs.any { it.status == RequestStatus.DONE } -> TitleState.IN_LIBRARY
            else -> TitleState.FAILED
        }
    }

    // ---- releases (manual pick) ----------------------------------------------------------------------------------

    /**
     * Every release on offer for a movie, one episode, or a whole season ([episode] with episode number 0), from the
     * user's stream addons and, when allowed in Discover settings, the public indexes. Best first.
     */
    fun releases(meta: MetaPreview, episode: EpisodeKey?, publicIndexes: Boolean): List<Release> {
        val out = ArrayList<Release>()
        val season = episode != null && episode.episode == 0
        val addons = AddonStore.list(app, AddonRole.STREAM)
        if (!season) {
            val vid = StremioAddonClient.videoId(meta.id, episode)
            for (base in addons) {
                for (s in StremioAddonClient.streams(base, meta.type, vid)) {
                    val q = ReleaseQuality.parse(s.label)
                    val res = if (s.resolution > 0) s.resolution else q.resolution
                    out.add(Release(s.label, s.infoHash, s.magnet, s.fileIdx, s.sizeBytes, s.seeders, s.addon, res,
                        q.summary(), q.rank(), true))
                }
            }
        }
        if (publicIndexes) {
            val query = when {
                episode == null -> if (meta.year > 0) "${meta.name} ${meta.year}" else meta.name
                season -> "%s S%02d".format(meta.name, episode.season)
                else -> "%s S%02dE%02d".format(meta.name, episode.season, episode.episode)
            }
            val kind = if (meta.type == "movie") TorrentSearch.Kind.MOVIE else TorrentSearch.Kind.SERIES
            val found = try { TorrentSearch.search(query, kind) } catch (_: Exception) { emptyList() }
            for (r in found) {
                if (season && (r.parsed.episodeNum >= 0 || r.parsed.season != episode!!.season)) continue
                out.add(Release(r.name, r.infoHash, r.magnet(), null, r.size, r.seeders, r.source, r.quality.resolution,
                    r.quality.summary(), r.quality.rank(), false))
            }
        }
        return ReleaseSort.sort(out.distinctBy { it.infoHash + "/" + (it.fileIdx ?: -1) }, ReleaseSort.BEST)
    }

    private fun diskFile(key: String): File {
        val h = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(diskDir, "$h.json")
    }

    companion object {
        private const val ROW_MS = 30 * 60_000L
        private const val MANIFEST_MS = 6 * 60 * 60_000L
        private const val LIBRARY_MS = 2 * 60_000L

        fun toJson(list: List<MetaPreview>): JSONArray = JSONArray(list.map { m ->
            JSONObject().put("id", m.id).put("type", m.type).put("name", m.name).put("year", m.year)
                .put("poster", m.poster ?: "").put("description", m.description ?: "").put("rating", m.rating ?: "")
                .put("background", m.background ?: "").put("genres", JSONArray(m.genres))
        })

        fun fromJson(a: JSONArray): List<MetaPreview> = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            fun opt(k: String) = o.optString(k).takeIf { it.isNotEmpty() }
            val g = o.optJSONArray("genres")
            MetaPreview(o.optString("id"), o.optString("type"), o.optString("name"), o.optInt("year"),
                opt("poster"), opt("description"), opt("rating"), opt("background"),
                g?.let { (0 until it.length()).map { j -> it.optString(j) } } ?: emptyList())
        }.filter { it.id.isNotEmpty() && it.name.isNotEmpty() }
    }
}

/** Orders for the release list. Pure, so it can be tested. */
object ReleaseSort {
    const val BEST = 0
    const val SEEDERS = 1
    const val SIZE_SMALL = 2
    const val SIZE_LARGE = 3

    @JvmStatic
    fun sort(list: List<Release>, order: Int): List<Release> = when (order) {
        SEEDERS -> list.sortedByDescending { it.seeders }
        SIZE_SMALL -> list.sortedBy { if (it.sizeBytes > 0) it.sizeBytes else Long.MAX_VALUE }
        SIZE_LARGE -> list.sortedByDescending { it.sizeBytes }
        // a release nobody seeds sinks to the bottom whatever its quality
        else -> list.sortedWith(compareByDescending<Release> { it.seeders > 0 }.thenByDescending { it.rank }.thenByDescending { it.seeders })
    }

    /** Keeps the releases at [resolution] (0 = all; 480 means "SD and below"). */
    @JvmStatic
    fun filter(list: List<Release>, resolution: Int): List<Release> = when (resolution) {
        0 -> list
        480 -> list.filter { it.resolution in 1..576 }
        else -> list.filter { it.resolution == resolution }
    }
}
