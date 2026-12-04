package com.aurel.server.runtime

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths

/** Extracts tar entries beneath a directory, never outside it. */
object ArchiveExtractor {
    /**
     * [map] turns an archive path into a path relative to [dest], or null to skip the entry.
     * [rewriteLink] may rewrite symlink targets (e.g. Termux absolute prefixes).
     * Returns the number of regular files written.
     */
    fun extract(
        input: InputStream,
        dest: File,
        rewriteLink: (String) -> String = { it },
        map: (String) -> String?,
    ): Int {
        val root = dest.canonicalFile
        root.mkdirs()
        var files = 0
        TarReader(input).forEach { entry, data ->
            val rel = map(normalize(entry.name)) ?: return@forEach
            val target = File(root, rel)
            // Canonicalize the parent only: an existing symlink as the last part must not be followed.
            val canonical = (target.parentFile ?: root).canonicalFile.resolve(target.name)
            if (canonical.path != root.path && !canonical.path.startsWith(root.path + File.separator)) {
                throw IOException("Archive entry escapes the target directory")
            }
            when (entry.type) {
                '5' -> canonical.mkdirs()
                '2' -> {
                    canonical.parentFile?.mkdirs()
                    Files.deleteIfExists(canonical.toPath())
                    Files.createSymbolicLink(canonical.toPath(), Paths.get(rewriteLink(entry.linkName)))
                }
                '1' -> {
                    val src = File(root, normalize(entry.linkName))
                    canonical.parentFile?.mkdirs()
                    if (src.isFile) src.copyTo(canonical, overwrite = true)
                }
                '0', '7' -> {
                    canonical.parentFile?.mkdirs()
                    Files.deleteIfExists(canonical.toPath())
                    canonical.outputStream().buffered(64 * 1024).use { out -> data.copyTo(out, 64 * 1024) }
                    canonical.setReadable(true, false)
                    if (entry.mode and 0b001_001_001 != 0) canonical.setExecutable(true, false)
                    files++
                }
                else -> Unit
            }
        }
        return files
    }

    /** Strips "./" and leading slashes; rejects ".." segments. */
    fun normalize(name: String): String {
        val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) throw IOException("Unsafe archive path")
        return parts.joinToString("/")
    }
}
