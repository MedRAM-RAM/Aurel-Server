package com.aurel.server.download

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

interface DownloadStore {
    fun list(): List<DownloadJob>
    fun get(id: String): DownloadJob?
    fun insert(job: DownloadJob)
    fun update(job: DownloadJob)
    fun remove(id: String): Boolean
}

/**
 * A small JSON queue persisted in app-private storage. Writes are flushed to a
 * sibling temporary file and atomically renamed over the database.
 */
class AtomicJsonDownloadStore(private val directory: File) : DownloadStore {
    private val lock = Any()
    private val file = File(directory, "downloads-v1.json")
    private val temp = File(directory, "downloads-v1.json.tmp")

    init {
        synchronized(lock) {
            if (file.exists()) {
                val rows = readAll()
                var recovered = false
                rows.entries.toList().forEach { entry ->
                    val safe = DownloadTransitions.recover(entry.value)
                    if (safe != entry.value) {
                        rows[entry.key] = safe
                        recovered = true
                    }
                }
                if (recovered) writeAll(rows)
            }
        }
    }

    override fun list(): List<DownloadJob> = synchronized(lock) { readAll().values.toList() }

    override fun get(id: String): DownloadJob? = synchronized(lock) { readAll()[id] }

    override fun insert(job: DownloadJob) = synchronized(lock) {
        val rows = readAll()
        require(!rows.containsKey(job.id)) { "Download already exists" }
        rows[job.id] = job
        writeAll(rows)
    }

    override fun update(job: DownloadJob) = synchronized(lock) {
        val rows = readAll()
        require(rows.containsKey(job.id)) { "Download does not exist" }
        rows[job.id] = job
        writeAll(rows)
    }

    override fun remove(id: String): Boolean = synchronized(lock) {
        val rows = readAll()
        if (rows.remove(id) == null) return@synchronized false
        writeAll(rows)
        true
    }

    private fun readAll(): LinkedHashMap<String, DownloadJob> {
        if (!file.exists()) return linkedMapOf()
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            require(root.getInt("schemaVersion") == SCHEMA_VERSION) {
                "Unsupported download queue schema"
            }
            val rows = root.getJSONArray("jobs")
            LinkedHashMap<String, DownloadJob>(rows.length()).apply {
                for (i in 0 until rows.length()) {
                    val job = decode(rows.getJSONObject(i))
                    require(!containsKey(job.id)) { "Duplicate download ID in store" }
                    put(job.id, job)
                }
            }
        } catch (error: Exception) {
            throw IllegalStateException("Unable to read download queue", error)
        }
    }

    private fun writeAll(rows: Map<String, DownloadJob>) {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Unable to create download queue directory")
        }
        val jobs = JSONArray()
        rows.values.forEach { jobs.put(encode(it)) }
        val payload = JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("jobs", jobs)
            .toString()
            .toByteArray(Charsets.UTF_8)

        try {
            FileOutputStream(temp).use { output ->
                output.write(payload)
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(temp.toPath(), file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (unsupported: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            runCatching { FileChannel.open(directory.toPath()).use { it.force(true) } }
        } catch (error: Exception) {
            temp.delete()
            throw IllegalStateException("Unable to persist download queue", error)
        }
    }

    private fun encode(job: DownloadJob) = JSONObject()
        .put("id", job.id)
        .put("sourceUrl", job.sourceUrl)
        .put("fileName", job.fileName)
        .put("status", job.status.wireValue)
        .put("bytesDownloaded", job.bytesDownloaded)
        .put("totalBytes", job.totalBytes ?: JSONObject.NULL)
        .put("createdAtEpochMs", job.createdAtEpochMs)
        .put("updatedAtEpochMs", job.updatedAtEpochMs)
        .put("errorCode", job.errorCode ?: JSONObject.NULL)
        .put("requestHeaders", JSONObject(job.requestHeaders))

    private fun decode(row: JSONObject): DownloadJob {
        val status = DownloadStatus.fromWireValue(row.getString("status"))
            ?: throw JSONException("Unknown download status")
        val headersObject = row.optJSONObject("requestHeaders") ?: JSONObject()
        val headers = linkedMapOf<String, String>()
        val keys = headersObject.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            headers[key] = headersObject.getString(key)
        }
        val bytes = row.getLong("bytesDownloaded")
        val total = if (row.isNull("totalBytes")) null else row.getLong("totalBytes")
        require(bytes >= 0L && (total == null || total >= bytes)) { "Invalid byte counters in download queue" }
        return DownloadJob(
            id = row.getString("id"),
            sourceUrl = row.getString("sourceUrl"),
            fileName = row.getString("fileName"),
            status = status,
            bytesDownloaded = bytes,
            totalBytes = total,
            createdAtEpochMs = row.getLong("createdAtEpochMs"),
            updatedAtEpochMs = row.getLong("updatedAtEpochMs"),
            errorCode = if (row.isNull("errorCode")) null else row.getString("errorCode"),
            requestHeaders = headers,
        )
    }

    private companion object {
        const val SCHEMA_VERSION = 1
    }
}
