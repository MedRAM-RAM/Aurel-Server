package com.aurel.server.runtime

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Opt-in (AUREL_ONLINE=1): exercises the real mirrors/archives. Needs ~400 MB and a few minutes. */
class RealDownloadsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val online = System.getenv("AUREL_ONLINE") == "1"

    @Test fun realTransmissionInstall() {
        assumeTrue(online)
        val prefix = File(tmp.newFolder("r"), "usr-transmission")
        TermuxInstaller().install("transmission", prefix) { _, _ -> }
        val d = File(prefix, "bin/transmission-daemon")
        assertTrue("daemon missing", d.isFile && d.canExecute())
        assertTrue(File(prefix, "lib").listFiles()!!.any { it.name.startsWith("libevent") })
        println("TX files: " + prefix.walkTopDown().count { it.isFile } + " size MB: " + prefix.walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_000_000)
    }

    @Test fun realJellyfinRuntimeInstall() {
        assumeTrue(online)
        val keep = File("src/main/assets/jellyfin-runtime-libs.txt").readLines().filter { it.isNotBlank() }.toSet()
        val layout = RuntimeLayout(tmp.newFolder("r"))
        var last = -1
        RuntimeInstaller(layout).installJellyfin(JellyfinRuntimeSource.PARTS, keep, JellyfinRuntimeSource.LABEL) { d, t ->
            val pct = (d * 100 / t).toInt(); if (pct / 10 != last / 10) { println("progress $pct%"); last = pct }
        }
        assertTrue(layout.jellyfinInstalled())
        val files = layout.prefix.walkTopDown().filter { it.isFile }
        println("Jellyfin files: " + files.count() + " size MB: " + files.sumOf { it.length() } / 1_000_000)
        assertTrue(File(layout.prefix, "etc/tls/cert.pem").isFile)
        assertTrue(File(layout.prefix, "lib/libicudata.so.78.3").isFile)
        assertTrue("clang must not be installed", !File(layout.prefix, "bin").exists())
        val spec = LaunchSpecs.jellyfin(layout)
        assertTrue(File(spec.command[0]).canExecute())
    }
}
