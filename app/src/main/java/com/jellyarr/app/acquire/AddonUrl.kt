package com.jellyarr.app.acquire

/** Turns what a user pastes (a manifest link, a stremio:// link) into the addon's base URL. */
object AddonUrl {
    /** Returns the normalized base URL, or null when [raw] is not an http(s) / stremio address. */
    @JvmStatic
    fun normalize(raw: String?): String? {
        var s = (raw ?: "").trim()
        if (s.isEmpty()) return null
        if (s.startsWith("stremio://", ignoreCase = true)) s = "https://" + s.substring("stremio://".length)
        if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) return null
        s = s.substringBefore('#').substringBefore('?')
        s = s.trimEnd('/')
        if (s.endsWith("/manifest.json", ignoreCase = true)) s = s.dropLast("/manifest.json".length).trimEnd('/')
        s = s.replace("|", "%7C").replace(" ", "%20")
        val host = s.substringAfter("://").substringBefore('/')
        if (host.isEmpty() || host.contains(' ')) return null
        return s
    }

    /** A short name for lists: the host without "www.". */
    @JvmStatic
    fun label(base: String): String = base.substringAfter("://").substringBefore('/').removePrefix("www.")
}
