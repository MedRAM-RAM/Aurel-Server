package com.jellyarr.app.acquire

import org.json.JSONArray
import java.io.File
import java.util.UUID

/** The user's requests, kept in one JSON file. Thread-safe; every change is written to disk before it returns. */
class RequestStore(private val file: File) {
    private val items = ArrayList<MediaRequest>()
    private var loaded = false

    @Synchronized
    private fun load() {
        if (loaded) return
        loaded = true
        try {
            if (!file.isFile) return
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { items.add(MediaRequest.fromJson(it)) }
        } catch (_: Exception) {
            // an unreadable file starts a clean list; the broken one is overwritten on the next change
        }
    }

    @Synchronized
    fun all(): List<MediaRequest> {
        load()
        return items.sortedByDescending { it.createdAt }
    }

    @Synchronized
    fun get(id: String): MediaRequest? {
        load()
        return items.firstOrNull { it.id == id }
    }

    /** The open request for the same title (and, for a series, the same episodes), if the user already asked for it. */
    @Synchronized
    fun existing(imdbId: String, wanted: List<EpisodeKey>): MediaRequest? {
        load()
        return items.firstOrNull { r ->
            r.imdbId == imdbId && r.status != RequestStatus.FAILED &&
                (wanted.isEmpty() || r.wanted.toSet().containsAll(wanted))
        }
    }

    @Synchronized
    fun add(imdbId: String, type: String, title: String, year: Int, poster: String?, wanted: List<EpisodeKey>): MediaRequest {
        load()
        val r = MediaRequest(UUID.randomUUID().toString(), imdbId, type, title, year, poster, wanted)
        items.add(r)
        persist()
        return r
    }

    /** Call after changing a request. */
    @Synchronized
    fun save(r: MediaRequest) {
        load()
        r.updatedAt = System.currentTimeMillis()
        persist()
    }

    @Synchronized
    fun remove(id: String) {
        load()
        if (items.removeAll { it.id == id }) persist()
    }

    @Synchronized
    fun active(): List<MediaRequest> {
        load()
        return items.filter { it.isActive }
    }

    private fun persist() {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(JSONArray(items.map { it.toJson() }).toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
