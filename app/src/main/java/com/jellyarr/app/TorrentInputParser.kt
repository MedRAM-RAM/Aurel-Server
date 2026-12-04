package com.jellyarr.app

import java.net.URI
import java.util.LinkedHashMap
import java.util.Locale

/**
 * Pure input validation for the local Transmission acquisition flow.
 * Accepts magnet URIs, HTTP(S) torrent URLs, and BitTorrent v1 info hashes.
 */
object TorrentInputParser {
    private val hexInfoHash = Regex("(?i)^[0-9a-f]{40}$")
    private val base32InfoHash = Regex("(?i)^[a-z2-7]{32}$")
    private val btihMagnet = Regex("(?i)(?:^|&)xt=urn:btih:([0-9a-f]{40}|[a-z2-7]{32})(?:&|$)")
    private val btmhMagnet = Regex("(?i)(?:^|&)xt=urn:btmh:1220([0-9a-f]{64})(?:&|$)")

    @JvmStatic
    fun parseLines(input: String?): List<String> {
        val unique = LinkedHashMap<String, String>()
        (input ?: "").split(Regex("[\\r\\n]+")).forEach { raw ->
            var item = raw.trim()
            if (item.isEmpty()) return@forEach

            if (hexInfoHash.matches(item) || base32InfoHash.matches(item)) {
                item = "magnet:?xt=urn:btih:$item"
            } else {
                item = validateUri(item)
            }

            val key = deduplicationKey(item)
            if (!unique.containsKey(key)) unique[key] = item
        }

        if (unique.isEmpty()) {
            throw IllegalArgumentException("Paste at least one link or info hash.")
        }
        return unique.values.toList()
    }

    private fun validateUri(value: String): String {
        val uri = try {
            URI(value)
        } catch (_: Exception) {
            throw invalidInput()
        }

        return when (uri.scheme?.toLowerCase(Locale.ROOT)) {
            "magnet" -> {
                val query = uri.rawQuery ?: throw invalidInput()
                if (!btihMagnet.containsMatchIn(query) && !btmhMagnet.containsMatchIn(query)) {
                    throw invalidInput()
                }
                value
            }
            "http", "https" -> {
                if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) throw invalidInput()
                value
            }
            else -> throw invalidInput()
        }
    }

    private fun deduplicationKey(value: String): String {
        val uri = URI(value)
        if (uri.scheme.equals("magnet", ignoreCase = true)) {
            val query = uri.rawQuery.orEmpty()
            val btih = btihMagnet.find(query)?.groupValues?.get(1)
            if (btih != null) return "btih:" + btih.toLowerCase(Locale.ROOT)
            val btmh = btmhMagnet.find(query)?.groupValues?.get(1)
            if (btmh != null) return "btmh:" + btmh.toLowerCase(Locale.ROOT)
        }

        // DNS names and schemes are case-insensitive; URL paths and query values are not.
        return listOf(
            uri.scheme.toLowerCase(Locale.ROOT),
            uri.host.toLowerCase(Locale.ROOT),
            uri.port.toString(),
            uri.rawPath.orEmpty(),
            uri.rawQuery.orEmpty(),
            uri.rawFragment.orEmpty()
        ).joinToString("|")
    }

    private fun invalidInput() =
        IllegalArgumentException("Use a valid magnet URI, HTTP(S) torrent URL or info hash.")
}
