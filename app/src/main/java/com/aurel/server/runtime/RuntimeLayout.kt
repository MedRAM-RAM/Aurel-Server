package com.aurel.server.runtime

import java.io.File

/** Where the managed services live. Everything is private to the app. */
class RuntimeLayout(val root: File) {
    /** Unix-style prefix holding bin/, lib/, opt/, etc/ of the downloaded runtimes. */
    val prefix = File(root, "usr")
    val home = File(root, "home")
    val dotnet = File(prefix, "lib/dotnet/dotnet")
    val jellyfinDll = File(prefix, "lib/jellyfin/jellyfin.dll")
    val ffmpeg = File(prefix, "opt/jellyfin/bin/ffmpeg")
    /** Transmission and its libraries live in their own prefix so they never clobber Jellyfin's. */
    val txPrefix = File(root, "usr-transmission")
    val transmissionDaemon = File(txPrefix, "bin/transmission-daemon")

    val jellyfinData = File(home, "jellyfin/data")
    val jellyfinConfig = File(home, "jellyfin/config")
    val jellyfinCache = File(home, "jellyfin/cache")
    val jellyfinLog = File(home, "jellyfin/log")
    val transmissionConfig = File(home, "transmission")

    /** Where finished and in-progress downloads go; media libraries are created later. */
    val media = File(root, "media")
    val downloads = File(media, "downloads")
    val incomplete = File(media, "incomplete")

    private val jellyfinMarker = File(prefix, ".jellyfin-runtime-installed")
    private val transmissionMarker = File(txPrefix, ".transmission-installed")

    fun jellyfinInstalled() = jellyfinMarker.isFile && dotnet.isFile && jellyfinDll.isFile && ffmpeg.isFile
    fun transmissionInstalled() = transmissionMarker.isFile && transmissionDaemon.isFile

    fun markJellyfinInstalled(source: String) = jellyfinMarker.writeText(source)
    fun markTransmissionInstalled(source: String) = transmissionMarker.writeText(source)
}
