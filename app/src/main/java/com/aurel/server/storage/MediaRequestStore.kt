package com.aurel.server.storage

import android.util.AtomicFile
import com.aurel.server.media.MediaRequest
import com.aurel.server.media.MediaRequestStatus
import com.aurel.server.media.MediaType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

interface MediaRequestStore {
    fun list(): List<MediaRequest>
    fun create(title: String, type: MediaType): MediaRequest
}

/**
 * Small local-first JSON store. AtomicFile prevents a process interruption from
 * leaving a partially-written request database.
 */
class AtomicMediaRequestStore(filesDir: File) : MediaRequestStore {
    private val lock = Any()
    private val atomicFile = AtomicFile(File(filesDir, "media-requests-v1.json"))

    override fun list(): List<MediaRequest> = synchronized(lock) {
        readAll()
    }

    override fun create(title: String, type: MediaType): MediaRequest = synchronized(lock) {
        val request = MediaRequest.create(title, type)
        val updated = readAll() + request
        writeAll(updated)
        request
    }

    private fun readAll(): List<MediaRequest> {
        if (!atomicFile.baseFile.exists() && !atomicFile.baseFile.exists()) return emptyList()
        return try {
            FileInputStream(atomicFile.baseFile).use { input ->
                val text = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONObject(text)
                require(root.optInt("schemaVersion", -1) == SCHEMA_VERSION) {
                    "Unsupported media request store schema"
                }
                val rows = root.getJSONArray("requests")
                buildList(rows.length()) {
                    for (index in 0 until rows.length()) {
                        val row = rows.getJSONObject(index)
                        val type = MediaType.fromWireValue(row.getString("type"))
                            ?: throw IllegalStateException("Unknown media type in local store")
                        add(
                            MediaRequest(
                                id = row.getString("id"),
                                title = row.getString("title"),
                                type = type,
                                status = MediaRequestStatus.REQUESTED,
                                createdAtEpochMs = row.getLong("createdAt"),
                                updatedAtEpochMs = row.getLong("updatedAt")
                            )
                        )
                    }
                }
            }
        } catch (error: Exception) {
            throw IllegalStateException("Unable to read local media request store", error)
        }
    }

    private fun writeAll(requests: List<MediaRequest>) {
        var output: FileOutputStream? = null
        try {
            output = atomicFile.startWrite()
            val rows = JSONArray()
            requests.forEach { request ->
                rows.put(
                    JSONObject()
                        .put("id", request.id)
                        .put("title", request.title)
                        .put("type", request.type.wireValue)
                        .put("status", request.status.wireValue)
                        .put("createdAt", request.createdAtEpochMs)
                        .put("updatedAt", request.updatedAtEpochMs)
                )
            }
            val payload = JSONObject()
                .put("schemaVersion", SCHEMA_VERSION)
                .put("requests", rows)
                .toString()
            output.write(payload.toByteArray(Charsets.UTF_8))
            atomicFile.finishWrite(output)
        } catch (error: Exception) {
            output?.let(atomicFile::failWrite)
            throw IllegalStateException("Unable to persist media request", error)
        }
    }

    private companion object {
        const val SCHEMA_VERSION = 1
    }
}
