package com.aurel.server.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class TermuxPackagesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val index = """
Package: app
Version: 1
Depends: libx (>= 2), liby | libz, missing-ok | libw
Filename: pool/app.deb
SHA256: aa
Size: 10

Package: libx
Version: 2
Depends: libw
Filename: pool/libx.deb
Size: 5

Package: liby
Version: 1
Filename: pool/liby.deb
Size: 5

Package: libw
Version: 1
Filename: pool/libw.deb
Size: 5
"""

    @Test fun parsesAndResolvesDependenciesFirst() {
        val idx = TermuxIndex.parse(index)
        assertEquals(listOf("libw", "libx", "liby", "app"), TermuxIndex.resolve(idx, "app").map { it.name })
        assertEquals(10L, idx.getValue("app").size)
    }

    @Test(expected = IOException::class) fun unknownRootFails() { TermuxIndex.resolve(TermuxIndex.parse(index), "nope") }

    private fun deb(files: Map<String, String>, link: Pair<String, String>? = null): ByteArray {
        val tb = TarBuilder()
        files.forEach { (n, c) -> tb.file(n, c.toByteArray(), 493) }
        link?.let { tb.symlink(it.first, it.second) }
        val data = tb.xz()
        return ByteArrayOutputStream().apply {
            write("!<arch>\n".toByteArray())
            fun member(n: String, d: ByteArray) {
                write(("%-16s%-12s%-6s%-6s%-8s%-10d`\n".format(n, "0", "0", "0", "100644", d.size)).toByteArray())
                write(d); if (d.size % 2 == 1) write('\n'.code)
            }
            member("debian-binary", "2.0\n".toByteArray()); member("data.tar.xz", data)
        }.toByteArray()
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun installsStripsTermuxPrefixAndRewritesLinks() {
        val p = "./data/data/com.termux/files/usr/"
        val lib = deb(mapOf(p + "lib/libw.so.1" to "W"), p + "lib/libw.so" to "/data/data/com.termux/files/usr/lib/libw.so.1")
        val app = deb(mapOf(p + "bin/transmission-daemon" to "T"))
        val idx = """
Package: transmission
Version: 1
Depends: libw
Filename: pool/t.deb
SHA256: ${sha(app)}
Size: ${app.size}

Package: libw
Version: 1
Filename: pool/w.deb
SHA256: ${sha(lib)}
Size: ${lib.size}
"""
        val files = mapOf("m/dists/stable/main/binary-aarch64/Packages" to idx.toByteArray(), "m/pool/t.deb" to app, "m/pool/w.deb" to lib)
        val inst = TermuxInstaller({ u -> files.getValue(u.removePrefix("https://")).inputStream() }, listOf("https://m/"))
        val prefix = File(tmp.newFolder("r"), "usr-tx")
        var done = 0L
        inst.install("transmission", prefix) { d, t -> done = d; assertEquals((app.size + lib.size).toLong(), t) }
        assertEquals((app.size + lib.size).toLong(), done)
        assertEquals("T", File(prefix, "bin/transmission-daemon").readText())
        assertTrue(File(prefix, "bin/transmission-daemon").canExecute())
        assertEquals("W", File(prefix, "lib/libw.so").readText())
        assertEquals(prefix.path + "/lib/libw.so.1", java.nio.file.Files.readSymbolicLink(File(prefix, "lib/libw.so").toPath()).toString())
    }

    @Test fun badDebChecksumIsRejectedAndCleaned() {
        val app = deb(mapOf("./data/data/com.termux/files/usr/bin/x" to "x"))
        val idx = "Package: transmission\nVersion: 1\nFilename: pool/t.deb\nSHA256: ${"0".repeat(64)}\nSize: ${app.size}\n"
        val files = mapOf("m/dists/stable/main/binary-aarch64/Packages" to idx.toByteArray(), "m/pool/t.deb" to app)
        val root = tmp.newFolder("r"); val prefix = File(root, "usr-tx")
        try {
            TermuxInstaller({ u -> files.getValue(u.removePrefix("https://")).inputStream() }, listOf("https://m/")).install("transmission", prefix) { _, _ -> }
            org.junit.Assert.fail()
        } catch (e: IOException) { assertTrue(e.message!!.contains("Checksum")) }
        assertTrue(!prefix.exists() && !File(root, "usr-tx.staging").exists())
    }

    @Test fun fallsBackToNextMirror() {
        val idx = "Package: p\nVersion: 1\nFilename: p.deb\nSize: 1\n"
        val inst = TermuxInstaller({ u ->
            if (u.startsWith("https://bad")) throw IOException("down")
            if (u.endsWith("Packages")) idx.toByteArray().inputStream() else deb(mapOf("./data/data/com.termux/files/usr/a" to "1")).inputStream()
        }, listOf("https://bad/", "https://good/"))
        inst.install("p", File(tmp.newFolder("r"), "u")) { _, _ -> }
    }
}
