package com.jellyarr.app.acquire

import org.json.JSONArray
import org.json.JSONObject

enum class RequestStatus { SEARCHING, DOWNLOADING, IMPORTING, DONE, FAILED }

enum class JobState { PENDING, ADDED, IMPORTED, FAILED }

/** One torrent a request needs. */
class Job(
    val infoHash: String,
    val magnet: String,
    val episodes: List<EpisodeKey>,
    val fileIdx: List<Int>,
) {
    var torrentId: Int = -1
    var state: JobState = JobState.PENDING
    var selectionApplied: Boolean = false
    var torrentName: String = ""
    var downloadDir: String = ""
    var progress: Double = 0.0
    var error: String = ""

    fun toJson(): JSONObject = JSONObject()
        .put("hash", infoHash).put("magnet", magnet)
        .put("episodes", JSONArray(episodes.map { "${it.season}:${it.episode}" }))
        .put("fileIdx", JSONArray(fileIdx))
        .put("torrentId", torrentId).put("state", state.name).put("selected", selectionApplied)
        .put("name", torrentName).put("dir", downloadDir).put("progress", progress).put("error", error)

    companion object {
        fun fromJson(o: JSONObject): Job {
            val eps = ArrayList<EpisodeKey>()
            o.optJSONArray("episodes")?.let { a ->
                for (i in 0 until a.length()) {
                    val p = a.optString(i).split(':')
                    if (p.size == 2) eps.add(EpisodeKey(p[0].toIntOrNull() ?: continue, p[1].toIntOrNull() ?: continue))
                }
            }
            val idx = ArrayList<Int>()
            o.optJSONArray("fileIdx")?.let { a -> for (i in 0 until a.length()) idx.add(a.optInt(i)) }
            return Job(o.optString("hash"), o.optString("magnet"), eps, idx).apply {
                torrentId = o.optInt("torrentId", -1)
                state = runCatching { JobState.valueOf(o.optString("state")) }.getOrDefault(JobState.PENDING)
                selectionApplied = o.optBoolean("selected")
                torrentName = o.optString("name")
                downloadDir = o.optString("dir")
                progress = o.optDouble("progress", 0.0)
                error = o.optString("error")
            }
        }
    }
}

/** A title (a movie, or chosen episodes of a series) the user asked for, and where it is on the way to the library. */
class MediaRequest(
    val id: String,
    val imdbId: String,
    val type: String,
    val title: String,
    val year: Int,
    val poster: String?,
    val wanted: List<EpisodeKey>,
) {
    var status: RequestStatus = RequestStatus.SEARCHING
    var message: String = ""
    var jobs: MutableList<Job> = ArrayList()
    /** Library files this request produced, as "path|season|episode" (season -1 for a movie). */
    var imported: MutableList<String> = ArrayList()
    var jellyfinRefreshed: Boolean = false
    var subtitlesDone: Boolean = false
    var subtitleCount: Int = 0
    var createdAt: Long = System.currentTimeMillis()
    var updatedAt: Long = createdAt
    var nextAttemptAt: Long = 0L
    var attempts: Int = 0
    /** Info hashes already tried and failed, so a retry picks another source. */
    var triedHashes: MutableSet<String> = HashSet()

    val isMovie: Boolean get() = type == "movie"
    val isActive: Boolean get() = status != RequestStatus.DONE && status != RequestStatus.FAILED

    /** 0..1 over the torrents, counting an imported one as complete. */
    fun progress(): Double {
        if (jobs.isEmpty()) return 0.0
        return jobs.sumOf { if (it.state == JobState.IMPORTED) 1.0 else it.progress } / jobs.size
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("imdb", imdbId).put("type", type).put("title", title).put("year", year)
        .put("poster", poster ?: "")
        .put("wanted", JSONArray(wanted.map { "${it.season}:${it.episode}" }))
        .put("status", status.name).put("message", message)
        .put("jobs", JSONArray(jobs.map { it.toJson() }))
        .put("imported", JSONArray(imported))
        .put("refreshed", jellyfinRefreshed).put("subsDone", subtitlesDone).put("subCount", subtitleCount)
        .put("created", createdAt).put("updated", updatedAt).put("next", nextAttemptAt)
        .put("attempts", attempts).put("tried", JSONArray(triedHashes.toList()))

    companion object {
        fun fromJson(o: JSONObject): MediaRequest {
            val wanted = ArrayList<EpisodeKey>()
            o.optJSONArray("wanted")?.let { a ->
                for (i in 0 until a.length()) {
                    val p = a.optString(i).split(':')
                    if (p.size == 2) wanted.add(EpisodeKey(p[0].toIntOrNull() ?: continue, p[1].toIntOrNull() ?: continue))
                }
            }
            return MediaRequest(
                o.optString("id"), o.optString("imdb"), o.optString("type"), o.optString("title"),
                o.optInt("year"), o.optString("poster").takeIf { it.isNotEmpty() }, wanted,
            ).apply {
                status = runCatching { RequestStatus.valueOf(o.optString("status")) }.getOrDefault(RequestStatus.SEARCHING)
                message = o.optString("message")
                o.optJSONArray("jobs")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { jobs.add(Job.fromJson(it)) } }
                o.optJSONArray("imported")?.let { a -> for (i in 0 until a.length()) imported.add(a.optString(i)) }
                jellyfinRefreshed = o.optBoolean("refreshed")
                subtitlesDone = o.optBoolean("subsDone")
                subtitleCount = o.optInt("subCount")
                createdAt = o.optLong("created")
                updatedAt = o.optLong("updated")
                nextAttemptAt = o.optLong("next")
                attempts = o.optInt("attempts")
                o.optJSONArray("tried")?.let { a -> for (i in 0 until a.length()) triedHashes.add(a.optString(i)) }
            }
        }
    }
}
