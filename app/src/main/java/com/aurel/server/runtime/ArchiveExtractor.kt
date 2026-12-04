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
        /** Absolute symlink targets are accepted only beneath this directory (default: [dest]). */
        allowedAbsoluteRoot: File = dest,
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
                    val linkTarget = rewriteLink(entry.linkName)
                    if (!linkStaysInside(canonical.parentFile ?: root, linkTarget, root, allowedAbsoluteRoot.canonicalFile)) {
                        throw IOException("Archive symlink points outside the runtime")
                    }
                    Files.createSymbolicLink(canonical.toPath(), Paths.get(linkTarget))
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

    /** Relative targets must resolve inside [root]; absolute ones inside [allowedAbsoluteRoot]. */
    internal fun linkStaysInside(linkDir: File, target: String, root: File, allowedAbsoluteRoot: File): Boolean {
        if (target.isEmpty()) return false
        val base = if (target.startsWith("/")) allowedAbsoluteRoot else root
        val resolved = if (target.startsWith("/")) File(target).toPath().normalize() else linkDir.toPath().resolve(target).normalize()
        return resolved.startsWith(base.toPath())
    }

    /** Strips "./" and leading slashes; rejects ".." segments. */
    fun normalize(name: String): String {
        val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) throw IOException("Unsafe archive path")
        return parts.joinToString("/")
    }
}
