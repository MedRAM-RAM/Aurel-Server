package com.aurel.server.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Builds tar archives in memory for tests. */
class TarBuilder {
    private val out = ByteArrayOutputStream()

    fun file(name: String, data: ByteArray, mode: Int = 420) = apply { header(name, data.size.toLong(), '0', mode, ""); out.write(data); pad(data.size) }
    fun dir(name: String) = apply { header(name, 0, '5', 493, "") }
    fun symlink(name: String, target: String) = apply { header(name, 0, '2', 511, target) }

    private fun pad(n: Int) { out.write(ByteArray((512 - n % 512) % 512)) }

    private fun header(name: String, size: Long, type: Char, mode: Int, link: String) {
        val h = ByteArray(512)
        fun put(off: Int, s: String) = s.toByteArray().copyInto(h, off)
        if (name.length > 100) {
            val long = (name + "\u0000").toByteArray()
            header("././@LongLink", long.size.toLong(), 'L', 0, "")
            out.write(long); pad(long.size)
        }
        put(0, name.take(100)); put(100, "%07o".format(mode)); put(108, "0000000"); put(116, "0000000")
        put(124, "%011o".format(size)); put(136, "00000000000"); h[156] = type.code.toByte(); put(157, link)
        put(257, "ustar"); put(263, "00")
        for (i in 148 until 156) h[i] = ' '.code.toByte()
        put(148, "%06o".format(h.sumOf { it.toInt() and 0xff }) + "\u0000 ")
        out.write(h)
    }

    fun bytes(): ByteArray { out.write(ByteArray(1024)); return out.toByteArray() }
    fun xz(): ByteArray = ByteArrayOutputStream().also { b -> XZOutputStream(b, LZMA2Options(1)).use { it.write(bytes()) } }.toByteArray()
}

class ExtractionTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun extractsFilesDirsSymlinksAndModes() {
        val tar = TarBuilder().dir("./lib/").file("./lib/a.so.1", "A".toByteArray())
            .symlink("./lib/a.so", "a.so.1").file("./bin/run", "x".toByteArray(), 493).bytes()
        val dest = tmp.newFolder("d")
        val n = ArchiveExtractor.extract(tar.inputStream(), dest) { it }
        assertEquals(2, n)
        assertEquals("A", File(dest, "lib/a.so").readText())
        assertTrue(java.nio.file.Files.isSymbolicLink(File(dest, "lib/a.so").toPath()))
        assertTrue(File(dest, "bin/run").canExecute())
        assertFalse(File(dest, "lib/a.so.1").canExecute())
    }

    @Test fun longNamesWork() {
        val name = "lib/" + "d".repeat(60) + "/" + "f".repeat(80)
        val tar = TarBuilder().file(name, "z".toByteArray()).bytes()
        val dest = tmp.newFolder("d")
        ArchiveExtractor.extract(tar.inputStream(), dest) { it }
        assertEquals("z", File(dest, name).readText())
    }

    @Test fun filterSkipsEntries() {
        val tar = TarBuilder().file("keep/a", "1".toByteArray()).file("drop/b", "2".toByteArray()).bytes()
        val dest = tmp.newFolder("d")
        ArchiveExtractor.extract(tar.inputStream(), dest) { if (it.startsWith("keep/")) it else null }
        assertTrue(File(dest, "keep/a").exists()); assertFalse(File(dest, "drop/b").exists())
    }

    @Test(expected = IOException::class) fun pathTraversalIsRejected() {
        val tar = TarBuilder().file("../evil", "x".toByteArray()).bytes()
        ArchiveExtractor.extract(tar.inputStream(), tmp.newFolder("d")) { it }
    }

    @Test(expected = IOException::class) fun symlinkToAbsoluteOutsidePathIsRejected() {
        ArchiveExtractor.extract(TarBuilder().symlink("lib/x", "/system/bin/sh").bytes().inputStream(), tmp.newFolder("d")) { it }
    }

    @Test(expected = IOException::class) fun symlinkEscapingWithDotDotIsRejected() {
        ArchiveExtractor.extract(TarBuilder().symlink("lib/x", "../../etc/passwd").bytes().inputStream(), tmp.newFolder("d")) { it }
    }

    @Test fun relativeSymlinkInsideIsAccepted() {
        val dest = tmp.newFolder("d")
        ArchiveExtractor.extract(TarBuilder().file("lib/a.so.1", "A".toByteArray()).symlink("lib/sub/a.so", "../a.so.1").bytes().inputStream(), dest) { it }
        assertTrue(java.nio.file.Files.isSymbolicLink(File(dest, "lib/sub/a.so").toPath()))
    }

    @Test(expected = IOException::class) fun writeThroughSymlinkIsRejected() {
        val tar = TarBuilder().symlink("link", "/tmp").file("link/evil", "x".toByteArray()).bytes()
        ArchiveExtractor.extract(tar.inputStream(), tmp.newFolder("d")) { it }
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun installerFor(parts: Map<String, ByteArray>) =
        RuntimeInstaller(RuntimeLayout(tmp.newFolder("rt")), { url -> parts.getValue(url).inputStream() }, minFreeBytes = 1)

    @Test fun installsOnlyAllowlistedFilesFromSplitXzParts() {
        val tar = TarBuilder()
            .file("./lib/dotnet/dotnet", "d".toByteArray(), 493).file("./lib/jellyfin/jellyfin.dll", "j".toByteArray())
            .file("./opt/jellyfin/bin/ffmpeg", "f".toByteArray(), 493).file("./lib/libz.so.1", "z".toByteArray())
            .file("./lib/libclang.so", "c".toByteArray()).file("./bin/bash", "b".toByteArray(), 493).xz()
        val cut = tar.size / 2
        val p1 = tar.copyOfRange(0, cut); val p2 = tar.copyOfRange(cut, tar.size)
        val layout = RuntimeLayout(tmp.newFolder("r"))
        val inst = RuntimeInstaller(layout, { u -> (if (u == "u1") p1 else p2).inputStream() }, minFreeBytes = 1)
        var last = 0L
        inst.installJellyfin(
            listOf(RuntimePart("u1", p1.size.toLong(), sha(p1)), RuntimePart("u2", p2.size.toLong(), sha(p2))),
            setOf("lib/libz.so.1"), "test",
        ) { done, total -> last = done; assertEquals(tar.size.toLong(), total) }
        assertEquals(tar.size.toLong(), last)
        assertTrue(layout.jellyfinInstalled())
        assertTrue(File(layout.prefix, "lib/libz.so.1").exists())
        assertFalse(File(layout.prefix, "lib/libclang.so").exists())
        assertFalse(File(layout.prefix, "bin/bash").exists())
        assertFalse(File(layout.root, "usr.staging").exists())
    }

    @Test fun badChecksumLeavesNothingInstalled() {
        val tar = TarBuilder().file("./lib/dotnet/dotnet", "d".toByteArray()).xz()
        val layout = RuntimeLayout(tmp.newFolder("r"))
        val inst = RuntimeInstaller(layout, { tar.inputStream() }, minFreeBytes = 1)
        try {
            inst.installJellyfin(listOf(RuntimePart("u", tar.size.toLong(), "0".repeat(64))), emptySet(), "t") { _, _ -> }
            org.junit.Assert.fail("expected checksum failure")
        } catch (e: IOException) { assertTrue(e.message!!.contains("Checksum")) }
        assertFalse(layout.prefix.exists()); assertFalse(File(layout.root, "usr.staging").exists())
    }

    @Test fun notEnoughSpaceFailsEarly() {
        val layout = RuntimeLayout(tmp.newFolder("r"))
        try {
            RuntimeInstaller(layout, { error("must not download") }, minFreeBytes = Long.MAX_VALUE)
                .installJellyfin(emptyList(), emptySet(), "t") { _, _ -> }
            org.junit.Assert.fail()
        } catch (e: IOException) { assertTrue(e.message!!.contains("free space")) }
    }

    @Test fun arReaderFindsDebMembers() {
        val inner = TarBuilder().file("./data/data/com.termux/files/usr/bin/x", "e".toByteArray(), 493).bytes()
        val ar = ByteArrayOutputStream().apply {
            write("!<arch>\n".toByteArray())
            fun member(n: String, d: ByteArray) {
                write(("%-16s%-12s%-6s%-6s%-8s%-10d`\n".format(n, "0", "0", "0", "100644", d.size)).toByteArray())
                write(d); if (d.size % 2 == 1) write('\n'.code)
            }
            member("debian-binary", "2.0\n".toByteArray()); member("data.tar", inner)
        }.toByteArray()
        var found: String? = null
        ArReader.forEach(ar.inputStream()) { name, _, data -> if (name == "data.tar") { found = String(data.readBytes()).length.toString() } }
        assertEquals(inner.size.toString(), found)
    }
}
