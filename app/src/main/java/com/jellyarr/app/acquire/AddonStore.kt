package com.jellyarr.app.acquire

import android.content.Context
import org.json.JSONArray

/** What an addon is used for. */
enum class AddonRole(val key: String) { CATALOG("catalog"), STREAM("stream"), SUBTITLE("subtitle") }

/**
 * The addons the user chose. Discovery starts with Cinemeta, which can be removed or joined by any other catalog addon;
 * stream and subtitle addons start empty and are always the user's own.
 */
object AddonStore {
    const val CINEMETA = "https://v3-cinemeta.strem.io"
    private const val PREFS = "aurel_addons"
    private const val K_RES = "max_resolution"
    private const val K_SUB_LANGS = "subtitle_langs"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun list(c: Context, role: AddonRole): List<String> {
        val p = prefs(c)
        val raw = p.getString(role.key, null)
        if (raw == null) return if (role == AddonRole.CATALOG) listOf(CINEMETA) else emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Adds an addon from what the user pasted. Returns the stored base URL, or null when the address is not valid. */
    @JvmStatic
    fun add(c: Context, role: AddonRole, pasted: String): String? {
        val base = AddonUrl.normalize(pasted) ?: return null
        val now = list(c, role)
        if (now.any { it.equals(base, ignoreCase = true) }) return base
        save(c, role, now + base)
        return base
    }

    @JvmStatic
    fun remove(c: Context, role: AddonRole, base: String) {
        save(c, role, list(c, role).filterNot { it.equals(base, ignoreCase = true) })
    }

    private fun save(c: Context, role: AddonRole, items: List<String>) {
        prefs(c).edit().putString(role.key, JSONArray(items).toString()).apply()
    }

    @JvmStatic
    fun preference(c: Context): SourcePreference = SourcePreference(maxResolution = prefs(c).getInt(K_RES, 1080))

    @JvmStatic
    fun setMaxResolution(c: Context, res: Int) {
        prefs(c).edit().putInt(K_RES, res).apply()
    }

    /** ISO 639-2 codes of the subtitle languages wanted, in order. */
    @JvmStatic
    fun subtitleLanguages(c: Context): List<String> {
        val raw = prefs(c).getString(K_SUB_LANGS, null) ?: return listOf("ara", "eng")
        return raw.split(',').map { it.trim().lowercase() }.filter { it.length == 3 }
    }

    @JvmStatic
    fun setSubtitleLanguages(c: Context, codes: List<String>) {
        prefs(c).edit().putString(K_SUB_LANGS, codes.joinToString(",")).apply()
    }
}
