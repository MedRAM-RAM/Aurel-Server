package com.aurel.server.runtime

import com.aurel.server.jellyfin.UrlConnectionTransport
import java.io.File
import java.io.IOException

/** What the supervisor needs to know about one native service. */
interface ManagedService {
    val id: String
    val name: String
    val port: Int
    fun installed(): Boolean
    /** Downloads and prepares the runtime; [progress] reports bytes done/total. */
    fun install(progress: ProgressListener)
    /** Creates directories/config and returns the process to launch. */
    fun prepare(): LaunchSpec
    fun healthy(): Boolean
    val startupTimeoutMs: Long
}

internal fun requireArm64(supported: () -> Boolean) {
    if (!supported()) throw IOException("This device is not arm64: Jellyfin and Transmission need a 64-bit ARM phone or tablet")
}

private fun httpStatus(url: String): Int? = try {
    UrlConnectionTransport(connectTimeoutMs = 1500, readTimeoutMs = 3000, maxResponseBytes = 64 * 1024)
        .request("GET", url, emptyMap()).status
} catch (e: IOException) { null }

class JellyfinService(
    private val layout: RuntimeLayout,
    private val installer: RuntimeInstaller,
    private val keepLibs: () -> Set<String>,
    private val abiSupported: () -> Boolean = { true },
) : ManagedService {
    override val id = ServiceIds.JELLYFIN
    override val name = "Jellyfin"
    override val port = LaunchSpecs.JELLYFIN_PORT
    // First start runs database migrations on a phone: be generous.
    override val startupTimeoutMs = 240_000L

    override fun installed() = layout.jellyfinInstalled()

    override fun install(progress: ProgressListener) {
        requireArm64(abiSupported)
        installer.installJellyfin(JellyfinRuntimeSource.PARTS, keepLibs(), JellyfinRuntimeSource.LABEL, progress)
    }

    override fun prepare(): LaunchSpec {
        listOf(layout.jellyfinData, layout.jellyfinConfig, layout.jellyfinCache, layout.jellyfinLog,
            File(layout.home, "tmp"), layout.downloads, layout.incomplete).forEach { it.mkdirs() }
        return LaunchSpecs.jellyfin(layout)
    }

    override fun healthy() = httpStatus("http://127.0.0.1:$port/System/Info/Public") == 200
}

class TransmissionService(
    private val layout: RuntimeLayout,
    private val termux: TermuxInstaller,
    private val abiSupported: () -> Boolean = { true },
) : ManagedService {
    override val id = ServiceIds.TRANSMISSION
    override val name = "Transmission"
    override val port = LaunchSpecs.TRANSMISSION_RPC_PORT
    override val startupTimeoutMs = 60_000L

    override fun installed() = layout.transmissionInstalled()

    override fun install(progress: ProgressListener) {
        requireArm64(abiSupported)
        termux.install("transmission", layout.txPrefix, progress)
        layout.markTransmissionInstalled("termux-main transmission")
    }

    override fun prepare(): LaunchSpec {
        listOf(layout.transmissionConfig, File(layout.home, "tmp"), layout.downloads, layout.incomplete)
            .forEach { it.mkdirs() }
        val settings = File(layout.transmissionConfig, "settings.json")
        settings.writeText(LaunchSpecs.transmissionSettings(settings.takeIf { it.isFile }?.readText(), layout))
        return LaunchSpecs.transmission(layout)
    }

    // The RPC endpoint answers 409 with a session id header when it is up.
    override fun healthy() = httpStatus("http://127.0.0.1:$port/transmission/rpc/") in listOf(200, 409)
}

/** Pinned location of the Jellyfin runtime (a public archive in the Jellyarr repository). */
object JellyfinRuntimeSource {
    private const val COMMIT = "942e2a16254317dcf6773f6e1e862173e6534b73"
    private const val BASE = "https://raw.githubusercontent.com/MedRAM-RAM/Jellyarr/$COMMIT/app/src/main/assets/"
    const val LABEL = "jellyarr@$COMMIT"
    val PARTS = listOf(
        RuntimePart(BASE + "jellyfin-bootstrap.tar.xz.part_aa", 52_428_800, "6f02950dc97014295141f8979c271dfe28d497ee295edce054d5be402ec3091f"),
        RuntimePart(BASE + "jellyfin-bootstrap.tar.xz.part_ab", 52_428_800, "95b06b947b20cc689432e8052fcca0cd67b8f7fce2cd3cf74e99467852229a3a"),
        RuntimePart(BASE + "jellyfin-bootstrap.tar.xz.part_ac", 32_161_836, "53199e0e686a2863a261d97a306326b3ce4271cb6528c910c14d7ef0a4d3ffd8"),
    )
}
