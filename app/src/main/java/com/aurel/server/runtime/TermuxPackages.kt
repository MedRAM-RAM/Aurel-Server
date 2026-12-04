package com.aurel.server.runtime

import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

data class TermuxPackage(
    val name: String,
    val version: String,
    val depends: List<List<String>>,
    val filename: String,
    val sha256: String,
    val size: Long,
)

/** Reads a Termux/Debian `Packages` index and resolves a dependency closure from it. */
object TermuxIndex {
    fun parse(text: String): Map<String, TermuxPackage> {
        val out = LinkedHashMap<String, TermuxPackage>()
        for (stanza in text.split("\n\n")) {
            val f = HashMap<String, String>()
            for (line in stanza.lines()) {
                if (line.startsWith(" ") || line.startsWith("\t")) continue
                val i = line.indexOf(": ")
                if (i > 0) f[line.substring(0, i)] = line.substring(i + 2).trim()
            }
            val name = f["Package"] ?: continue
            val file = f["Filename"] ?: continue
            out[name] = TermuxPackage(
                name, f["Version"].orEmpty(), parseDepends(f["Depends"].orEmpty()), file,
                f["SHA256"].orEmpty(), f["Size"]?.toLongOrNull() ?: 0,
            )
        }
        return out
    }

    private fun parseDepends(raw: String): List<List<String>> =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { group ->
            group.split('|').map { it.replace(Regex("\\(.*?\\)"), "").substringBefore(':').trim() }
                .filter { it.isNotEmpty() }
        }

    /** Dependencies first, [root] last. Takes the first available alternative of each group. */
    fun resolve(index: Map<String, TermuxPackage>, root: String): List<TermuxPackage> {
        val order = ArrayList<TermuxPackage>()
        val seen = HashSet<String>()
        fun visit(name: String) {
            if (!seen.add(name)) return
            val pkg = index[name] ?: throw IOException("Package not found in index: $name")
            for (group in pkg.depends) {
                val pick = group.firstOrNull { it in index } ?: continue
                visit(pick)
            }
            order += pkg
        }
        visit(root)
        return order
    }
}

/**
 * Installs a Termux package and its dependencies into [prefix] (the path component
 * `data/data/com.termux/files/usr/` is stripped). Integrity: HTTPS plus the SHA-256 listed in
 * the index; the index itself is not signature-checked (apt keyring verification is not done).
 */
class TermuxInstaller(
    private val open: (String) -> InputStream = RuntimeInstaller::openUrl,
    private val mirrors: List<String> = MIRRORS,
) {
    fun install(rootPackage: String, prefix: File, progress: ProgressListener) {
        val (mirror, index) = loadIndex()
        val plan = TermuxIndex.resolve(index, rootPackage)
        val total = plan.sumOf { it.size }
        var done = 0L
        val staging = File(prefix.parentFile, prefix.name + ".staging")
        staging.deleteRecursively()
        try {
            for (pkg in plan) {
                val bytes = download(mirror + pkg.filename, pkg)
                extractDeb(bytes, staging, prefix)
                done += pkg.size
                progress.onProgress(done, total)
            }
            val backup = File(prefix.parentFile, prefix.name + ".old")
            backup.deleteRecursively()
            if (prefix.exists()) prefix.renameTo(backup)
            if (!staging.renameTo(prefix)) throw IOException("Could not activate ${prefix.name}")
            backup.deleteRecursively()
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw e
        }
    }

    private fun loadIndex(): Pair<String, Map<String, TermuxPackage>> {
        var last: Exception? = null
        for (m in mirrors) {
            try {
                val text = open(m + INDEX_PATH).use { String(it.readBytes(), Charsets.UTF_8) }
                return m to TermuxIndex.parse(text)
            } catch (e: Exception) { last = e }
        }
        throw IOException("Could not reach any package mirror", last)
    }

    private fun download(url: String, pkg: TermuxPackage): ByteArray {
        val bytes = open(url).use { it.readBytes() }
        val hex = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (pkg.sha256.isNotEmpty() && !hex.equals(pkg.sha256, ignoreCase = true)) {
            throw IOException("Checksum mismatch for ${pkg.name}")
        }
        return bytes
    }

    private fun extractDeb(deb: ByteArray, dest: File, prefix: File) {
        var handled = false
        ArReader.forEach(deb.inputStream()) { name, _, data ->
            if (!name.startsWith("data.tar")) return@forEach
            val tar: InputStream = when {
                name.endsWith(".xz") -> XZInputStream(BufferedInputStream(data))
                name.endsWith(".gz") -> GZIPInputStream(BufferedInputStream(data))
                name == "data.tar" -> data
                else -> throw IOException("Unsupported package compression: $name")
            }
            ArchiveExtractor.extract(tar, dest, allowedAbsoluteRoot = prefix,
                rewriteLink = { t -> if (t.startsWith(TERMUX_PREFIX)) prefix.path + "/" + t.removePrefix(TERMUX_PREFIX) else t },
            ) { n -> n.takeIf { it.startsWith(TERMUX_REL) }?.removePrefix(TERMUX_REL)?.takeIf { it.isNotEmpty() } }
            handled = true
        }
        if (!handled) throw IOException("Package has no data archive")
    }

    companion object {
        private const val TERMUX_PREFIX = "/data/data/com.termux/files/usr/"
        private const val TERMUX_REL = "data/data/com.termux/files/usr/"
        private const val INDEX_PATH = "dists/stable/main/binary-aarch64/Packages"
        val MIRRORS = listOf(
            "https://packages-cf.termux.dev/apt/termux-main/",
            "https://packages.termux.dev/apt/termux-main/",
            "https://grimler.se/termux/termux-main/",
        )
    }
}
