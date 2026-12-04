package com.aurel.server.runtime

import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** One downloadable archive part with its pinned size and SHA-256. */
data class RuntimePart(val url: String, val sizeBytes: Long, val sha256: String)

fun interface ProgressListener {
    fun onProgress(done: Long, total: Long)
}

/**
 * Downloads the Jellyfin runtime and extracts only what Jellyfin needs, streaming (the
 * archive is never stored). The result replaces the old runtime atomically via a staging
 * directory; any failure leaves the previous state untouched.
 */
class RuntimeInstaller(
    private val layout: RuntimeLayout,
    private val open: (String) -> InputStream = ::openUrl,
    private val minFreeBytes: Long = MIN_FREE_BYTES,
) {
    /** [keepLibs] lists top-level lib/ files (and symlinks) to keep besides the directory rules. */
    fun installJellyfin(
        parts: List<RuntimePart>,
        keepLibs: Set<String>,
        sourceLabel: String,
        progress: ProgressListener,
    ) {
        layout.root.mkdirs()
        if (layout.root.usableSpace < minFreeBytes) {
            throw IOException("Not enough free space: need ${minFreeBytes / 1_000_000} MB")
        }
        val staging = File(layout.root, "usr.staging")
        staging.deleteRecursively()
        val total = parts.sumOf { it.sizeBytes }
        var done = 0L
        try {
            val joined = PartsStream(parts, open) { n ->
                done += n
                progress.onProgress(done, total)
            }
            try {
                val xz = XZInputStream(BufferedInputStream(joined, 256 * 1024))
                ArchiveExtractor.extract(xz, staging) { name -> mapJellyfin(name, keepLibs) }
                // Drain what the xz decoder left unread so every part's checksum is verified.
                joined.verifyAll()
            } finally {
                joined.close()
            }
            val finalPrefix = layout.prefix
            val backup = File(layout.root, "usr.old")
            backup.deleteRecursively()
            if (finalPrefix.exists()) finalPrefix.renameTo(backup)
            if (!staging.renameTo(finalPrefix)) throw IOException("Could not activate the runtime")
            backup.deleteRecursively()
            layout.markJellyfinInstalled(sourceLabel)
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw e
        }
    }

    internal fun mapJellyfin(name: String, keepLibs: Set<String>): String? {
        if (name.isEmpty()) return null
        for (p in JELLYFIN_DIRS) if (name == p.trimEnd('/') || name.startsWith(p)) return name
        return if (name in keepLibs) name else null
    }

    /** Concatenates parts, verifying each part's length and SHA-256 as it ends. */
    private class PartsStream(
        private val parts: List<RuntimePart>,
        private val open: (String) -> InputStream,
        private val onBytes: (Int) -> Unit,
    ) : InputStream() {
        private var index = -1
        private var current: InputStream? = null
        private var digest = MessageDigest.getInstance("SHA-256")
        private var count = 0L
        private var verified = 0

        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            while (true) {
                val cur = current ?: run {
                    if (++index >= parts.size) return -1
                    digest = MessageDigest.getInstance("SHA-256")
                    count = 0
                    open(parts[index].url).also { current = it }
                }
                val n = cur.read(b, off, len)
                if (n > 0) {
                    digest.update(b, off, n)
                    count += n
                    onBytes(n)
                    return n
                }
                if (n < 0) {
                    finishPart()
                    cur.close()
                    current = null
                }
            }
        }

        private fun finishPart() {
            val p = parts[index]
            if (count != p.sizeBytes) throw IOException("Downloaded part ${index + 1} has the wrong size")
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            if (!hex.equals(p.sha256, ignoreCase = true)) throw IOException("Checksum mismatch in part ${index + 1}")
            verified++
        }

        fun verifyAll() {
            // The xz stream ends before the last part's EOF is observed: drain remaining bytes.
            val buf = ByteArray(8192)
            while (read(buf, 0, buf.size) >= 0) { /* drain */ }
            if (verified != parts.size) throw IOException("Runtime download incomplete")
        }

        override fun close() { current?.close() }
    }

    companion object {
        const val MIN_FREE_BYTES = 700L * 1024 * 1024
        private val JELLYFIN_DIRS = listOf(
            "lib/dotnet/", "lib/jellyfin/", "opt/jellyfin/", "etc/tls/", "etc/fonts/", "share/fonts/",
        )

        fun openUrl(url: String): InputStream {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = true
            if (c.responseCode !in 200..299) {
                c.disconnect()
                throw IOException("Download failed with HTTP ${c.responseCode}")
            }
            return object : FilterInputStream(c.inputStream) {
                override fun close() { super.close(); c.disconnect() }
            }
        }
    }
}
