package com.jellyarr.app.acquire

import android.content.Context
import android.util.Log
import com.jellyarr.app.MediaStorageManager
import com.jellyarr.app.services.AutoImport
import com.jellyarr.app.services.AutomationPrefs
import com.jellyarr.app.services.JellyfinLibraryClient
import com.jellyarr.app.services.MediaNameParser
import com.jellyarr.app.services.OrganizeExecutor
import com.jellyarr.app.services.OrganizeJournal
import com.jellyarr.app.services.OrganizePlanner
import com.jellyarr.app.services.TransmissionApi
import com.jellyarr.app.services.TransmissionHistoryTracker
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Takes a request from "the user chose a title" to "it is in the Jellyfin library with subtitles":
 * find sources in the user's stream addons, hand them to Transmission, keep only the wanted files, wait for the
 * download, put the files in the Movies / TV folders, remove the download the way Settings says, subtitle the files and
 * ask Jellyfin to scan. One [tick] advances every open request by as much as it can; the caller repeats it.
 */
object AcquisitionPipeline {
    private const val TAG = "Acquire"
    private const val MAX_ATTEMPTS = 3
    private const val RETRY_MS = 5 * 60_000L

    private val lock = Any()
    @Volatile private var store: RequestStore? = null
    @Volatile private var follows: FollowStore? = null
    private const val FOLLOW_CHECK_MS = 6 * 60 * 60_000L

    @JvmStatic
    fun store(c: Context): RequestStore {
        store?.let { return it }
        synchronized(lock) {
            return store ?: RequestStore(File(c.applicationContext.filesDir, "requests.json")).also { store = it }
        }
    }

    @JvmStatic
    fun follows(c: Context): FollowStore {
        follows?.let { return it }
        synchronized(lock) {
            return follows ?: FollowStore(File(c.applicationContext.filesDir, "follows.json")).also { follows = it }
        }
    }

    /**
     * Follows a series: from now on each newly released episode is requested by itself. Episodes released before
     * today count as known (the user picks those by hand), so following never starts a big download on its own.
     */
    @JvmStatic
    fun follow(c: Context, meta: Meta) {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val known = FollowStore.newlyReleased(meta.videos, emptySet(), today).map { FollowStore.key(it) }.toMutableSet()
        val p = meta.preview
        follows(c).follow(Followed(p.id, p.name, p.year, p.poster, known, System.currentTimeMillis()))
    }

    @JvmStatic
    fun unfollow(c: Context, imdbId: String) = follows(c).unfollow(imdbId)

    /**
     * A request with a release the user picked (the manual search): it skips the source search and starts the
     * download at once. An open request for exactly the same movie or episodes is replaced. If the picked release fails, Try again falls
     * back to the automatic search.
     */
    @JvmStatic
    fun requestRelease(c: Context, meta: MetaPreview, wanted: List<EpisodeKey>, magnet: String, infoHash: String, fileIdx: Int?): MediaRequest {
        val s = store(c)
        val eps = if (meta.type == "movie") emptyList() else wanted
        // replace only a request for exactly the same thing; one that also covers other episodes keeps running
        s.existing(meta.id, eps)?.let { old ->
            if (old.status != RequestStatus.DONE && old.wanted.toSet() == eps.toSet()) cancel(c, old.id)
        }
        val r = s.add(meta.id, meta.type, meta.name, meta.year, meta.poster, eps)
        r.jobs = mutableListOf(Job(infoHash.lowercase(), magnet, eps, listOfNotNull(fileIdx)))
        r.status = RequestStatus.DOWNLOADING
        s.save(r)
        return r
    }

    /** What the user can ask for: a movie, or episodes of a series. */
    @JvmStatic
    fun request(c: Context, meta: MetaPreview, wanted: List<EpisodeKey>): MediaRequest {
        val s = store(c)
        s.existing(meta.id, wanted)?.let { return it }
        return s.add(meta.id, meta.type, meta.name, meta.year, meta.poster, if (meta.type == "movie") emptyList() else wanted)
    }

    @JvmStatic
    fun retry(c: Context, id: String) {
        val s = store(c)
        val r = s.get(id) ?: return
        r.status = RequestStatus.SEARCHING
        r.message = ""
        r.attempts = 0
        r.nextAttemptAt = 0
        r.jobs.removeAll { it.state == JobState.FAILED }
        s.save(r)
    }

    /** Stops a request and removes its torrents (with their files unless already in the library). */
    @JvmStatic
    fun cancel(c: Context, id: String) {
        val s = store(c)
        val r = s.get(id) ?: return
        val ids = r.jobs.filter { it.torrentId >= 0 && it.state != JobState.IMPORTED }.map { it.torrentId }.toIntArray()
        if (ids.isNotEmpty()) runCatching { TransmissionApi.get(c).torrentRemove(ids, true) }
        s.remove(id)
    }

    /** Download folders of requests still in flight: the folder importer must leave them to the pipeline. */
    @JvmStatic
    fun claimedPaths(c: Context): List<String> =
        store(c).active().flatMap { r -> r.jobs.filter { it.torrentName.isNotEmpty() && it.state != JobState.IMPORTED }
            .map { File(it.downloadDir, it.torrentName).absolutePath } }

    @JvmStatic
    fun hasWork(c: Context): Boolean =
        store(c).active().isNotEmpty() || follows(c).due(System.currentTimeMillis(), FOLLOW_CHECK_MS)

    /** Requests the episodes of followed series released since the last look. At most every six hours per series. */
    private fun checkFollows(c: Context) {
        val f = follows(c)
        val now = System.currentTimeMillis()
        if (!f.due(now, FOLLOW_CHECK_MS)) return
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val catalogs = AddonStore.list(c, AddonRole.CATALOG)
        for (s in f.all().filter { now - it.checkedAt >= FOLLOW_CHECK_MS }) {
            val meta = catalogs.firstNotNullOfOrNull { StremioAddonClient.meta(it, "series", s.imdbId) }
            s.checkedAt = now
            if (meta == null) continue
            val fresh = FollowStore.newlyReleased(meta.videos, s.known, today)
            if (fresh.isNotEmpty()) {
                request(c, MetaPreview(s.imdbId, "series", s.title, s.year, s.poster, null, null), fresh)
                fresh.forEach { s.known.add(FollowStore.key(it)) }
            }
        }
        f.save()
    }

    @JvmStatic
    fun tick(c: Context) {
        val app = c.applicationContext
        synchronized(lock) {
            runCatching { checkFollows(app) }.onFailure { Log.w(TAG, "follow check: ${it.message}") }
            val s = store(app)
            for (r in s.active()) {
                try {
                    advance(app, s, r)
                } catch (t: Throwable) {
                    if (TransmissionApi.isNotRunning(t)) return
                    Log.w(TAG, "${r.title}: ${t.message}")
                    r.message = t.message ?: t.javaClass.simpleName
                    s.save(r)
                }
            }
        }
    }

    private fun advance(c: Context, s: RequestStore, r: MediaRequest) {
        val now = System.currentTimeMillis()
        if (r.status == RequestStatus.SEARCHING) {
            if (now < r.nextAttemptAt) return
            resolve(c, s, r)
            if (r.status != RequestStatus.DOWNLOADING) return
        }
        if (r.status == RequestStatus.DOWNLOADING) downloads(c, s, r)
        if (r.status == RequestStatus.IMPORTING) finish(c, s, r)
    }

    // ---- 1. sources -------------------------------------------------------------------------------------------------

    private fun resolve(c: Context, s: RequestStore, r: MediaRequest) {
        val addons = AddonStore.list(c, AddonRole.STREAM)
        if (addons.isEmpty()) {
            fail(s, r, "No stream addon yet. Add one in Settings > Addons.")
            return
        }
        val pref = AddonStore.preference(c)
        val pool = Executors.newFixedThreadPool(4)
        val grabs: List<Grab>
        try {
            val keys: List<EpisodeKey?> = if (r.isMovie) listOf(null) else r.wanted
            val found = keys.map { k ->
                pool.submit(Callable {
                    val vid = StremioAddonClient.videoId(r.imdbId, k)
                    k to addons.flatMap { StremioAddonClient.streams(it, r.type, vid) }.filter { it.infoHash !in r.triedHashes }
                })
            }.map { it.get() }
            grabs = if (r.isMovie) {
                StreamPicker.best(found.first().second, pref)?.let { listOf(Grab(it.infoHash, it.magnet, emptyList(), listOfNotNull(it.fileIdx))) }
                    ?: emptyList()
            } else {
                StreamPicker.group(StreamPicker.pickForEpisodes(found.filter { it.first != null }.associate { it.first!! to it.second }, pref))
            }
        } finally {
            pool.shutdown()
        }
        if (grabs.isEmpty()) {
            r.attempts++
            if (r.attempts >= MAX_ATTEMPTS) fail(s, r, "No source found for this title.")
            else {
                r.nextAttemptAt = System.currentTimeMillis() + RETRY_MS
                r.message = "No source yet, trying again."
                s.save(r)
            }
            return
        }
        r.jobs = grabs.map { Job(it.infoHash, it.magnet, it.episodes, it.fileIdx) }.toMutableList()
        val covered = grabs.flatMap { it.episodes }.toSet()
        val missing = r.wanted.count { it !in covered }
        r.message = if (!r.isMovie && missing > 0) "$missing episode(s) had no source." else ""
        r.status = RequestStatus.DOWNLOADING
        s.save(r)
    }

    private fun fail(s: RequestStore, r: MediaRequest, why: String) {
        r.status = RequestStatus.FAILED
        r.message = why
        s.save(r)
    }

    // ---- 2. Transmission ------------------------------------------------------------------------------------------

    private fun downloads(c: Context, s: RequestStore, r: MediaRequest) {
        val api = TransmissionApi.get(c)
        val sm = MediaStorageManager.getInstance(c)
        val dir = (if (r.isMovie) sm.movieDownloadsDir else sm.seriesDownloadsDir).absolutePath
        for (job in r.jobs.filter { it.state == JobState.PENDING }) {
            val res = api.torrentAdd(job.magnet, null, dir, false)
            val t: JSONObject = res.optJSONObject("torrent-added") ?: res.optJSONObject("torrent-duplicate")
                ?: throw IllegalStateException("Transmission did not accept the torrent.")
            job.torrentId = t.optInt("id", -1)
            job.state = JobState.ADDED
        }
        s.save(r)

        val ids = r.jobs.filter { it.state == JobState.ADDED }.map { it.torrentId }.toIntArray()
        if (ids.isNotEmpty()) {
            val list = api.torrentGet(arrayOf("id", "name", "downloadDir", "percentDone", "leftUntilDone", "files",
                "metadataPercentComplete", "error", "errorString"), ids)
            val byId = HashMap<Int, JSONObject>()
            for (i in 0 until list.length()) list.optJSONObject(i)?.let { byId[it.optInt("id")] = it }
            for (job in r.jobs.filter { it.state == JobState.ADDED }) {
                val t = byId[job.torrentId]
                if (t == null) {
                    // removed by hand in Transmission
                    job.state = JobState.FAILED
                    job.error = "The download was removed."
                    r.triedHashes.add(job.infoHash)
                    continue
                }
                job.torrentName = t.optString("name")
                job.downloadDir = t.optString("downloadDir", dir)
                job.progress = t.optDouble("percentDone", 0.0)
                val files = filesOf(t)
                if (!job.selectionApplied && files.isNotEmpty()) applySelection(api, r, job, files)
                if (job.state == JobState.ADDED && job.selectionApplied && t.optLong("leftUntilDone", 1) == 0L) {
                    importJob(c, api, r, job, files)
                }
            }
        }
        r.jobs.filter { it.state == JobState.FAILED }.forEach { r.triedHashes.add(it.infoHash) }
        val open = r.jobs.any { it.state == JobState.PENDING || it.state == JobState.ADDED }
        if (!open) {
            val done = r.jobs.any { it.state == JobState.IMPORTED }
            if (done) {
                r.status = RequestStatus.IMPORTING
            } else {
                fail(s, r, r.jobs.firstOrNull { it.error.isNotEmpty() }?.error ?: "The download failed.")
                return
            }
        }
        s.save(r)
    }

    private fun filesOf(t: JSONObject): List<TorrentFile> {
        val a = t.optJSONArray("files") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { TorrentFile(i, it.optString("name"), it.optLong("length")) }
        }
    }

    /** Keeps only the wanted files of the torrent, as soon as its file list is known. */
    private fun applySelection(api: TransmissionApi, r: MediaRequest, job: Job, files: List<TorrentFile>) {
        val sel = FileSelector.select(files, r.isMovie, job.episodes, job.fileIdx)
        if (sel.indexes.isEmpty()) {
            job.state = JobState.FAILED
            job.error = "The torrent has no matching video file."
            runCatching { api.torrentRemove(intArrayOf(job.torrentId), true) }
            return
        }
        val unwanted = files.map { it.index }.filter { it !in sel.indexes }
        if (unwanted.isNotEmpty()) api.setFilesWanted(job.torrentId, unwanted.toIntArray(), false)
        api.setFilesWanted(job.torrentId, sel.indexes.toIntArray(), true)
        job.selectionApplied = true
    }

    // ---- 3. library -----------------------------------------------------------------------------------------------

    private fun importJob(c: Context, api: TransmissionApi, r: MediaRequest, job: Job, files: List<TorrentFile>) {
        val sm = MediaStorageManager.getInstance(c)
        val sel = FileSelector.select(files, r.isMovie, job.episodes, job.fileIdx)
        val inputs = sel.indexes.mapNotNull { idx ->
            val f = files.first { it.index == idx }
            val ep = sel.episodeOf[idx]
            val parsed = if (ep == null) MediaNameParser.Parsed.of(false, r.title, r.year, -1, -1)
            else MediaNameParser.Parsed.of(true, r.title, r.year, ep.season, ep.episode)
            File(job.downloadDir, f.name).takeIf { it.isFile }?.let { OrganizePlanner.Input(it, null, parsed) }
        }
        if (inputs.isEmpty()) {
            job.state = JobState.FAILED
            job.error = "The downloaded file is missing."
            return
        }
        val removeNow = AutomationPrefs.getAfterImport(c) == AutomationPrefs.AFTER_IMPORT_NOW
        val plans = OrganizePlanner.plan(inputs, sm.moviesDir, sm.tvDir)
        val todo = plans.filter { !(it.exists || it.sameFile) }
        val journal = OrganizeJournal(File(c.filesDir, "organize_journal.json"))
        val results = if (todo.isEmpty()) emptyList()
        else OrganizeExecutor.run(todo, removeNow, OrganizeExecutor.Conflict.SKIP, journal, null, null)
        val bad = results.firstOrNull { !it.ok() && it.status != "skipped" }
        if (bad != null) {
            job.state = JobState.FAILED
            job.error = bad.message ?: "Could not copy the file into the library."
            return
        }
        for (p in plans) {
            val ep = if (p.episode) EpisodeKey(p.season, p.episodeNum) else null
            val dest = results.firstOrNull { it.plan === p }?.finalDestination ?: p.destination
            r.imported.add("${dest.absolutePath}|${ep?.season ?: -1}|${ep?.episode ?: -1}")
            AutoImport.recordImported(c, p.source.absolutePath)
        }
        job.state = JobState.IMPORTED
        job.progress = 1.0
        if (removeNow) {
            TransmissionHistoryTracker.noteRemoval(job.torrentId, true, "added from discover")
            runCatching { api.torrentRemove(intArrayOf(job.torrentId), true) }
        }
    }

    // ---- 4. subtitles and Jellyfin ----------------------------------------------------------------------------------

    private fun finish(c: Context, s: RequestStore, r: MediaRequest) {
        if (!r.subtitlesDone) {
            val addons = AddonStore.list(c, AddonRole.SUBTITLE)
            val langs = AddonStore.subtitleLanguages(c)
            var n = 0
            for (line in r.imported) {
                val p = line.split('|')
                if (p.size != 3) continue
                val file = File(p[0])
                if (!file.isFile) continue
                val ep = if (p[1].toInt() >= 0) EpisodeKey(p[1].toInt(), p[2].toInt()) else null
                n += runCatching { SubtitleFetcher.fetchFor(addons, langs, r.type, r.imdbId, ep, file) }.getOrDefault(0)
            }
            r.subtitleCount = n
            r.subtitlesDone = true
            s.save(r)
        }
        if (!r.jellyfinRefreshed) {
            try {
                JellyfinLibraryClient.refreshLibraries(c)
                r.jellyfinRefreshed = true
            } catch (t: Throwable) {
                r.message = "Waiting for Jellyfin."
                s.save(r)
                return
            }
        }
        r.status = RequestStatus.DONE
        r.message = r.message.takeIf { it.contains("had no source") } ?: ""
        s.save(r)
    }
}
