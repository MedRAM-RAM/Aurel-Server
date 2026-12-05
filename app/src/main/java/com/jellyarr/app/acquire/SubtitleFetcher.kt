package com.jellyarr.app.acquire

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.net.HttpURLConnection
import java.net.URL

/** Finds subtitles through the user's subtitle addons and saves them next to the video, where Jellyfin reads them. */
object SubtitleFetcher {

    /** Saves at most one subtitle per wanted language. Returns how many files were written. */
    @JvmStatic
    fun fetchFor(addons: List<String>, languages: List<String>, type: String, imdbId: String, episode: EpisodeKey?, video: File): Int {
        if (addons.isEmpty() || languages.isEmpty()) return 0
        val videoId = StremioAddonClient.videoId(imdbId, episode)
        val offers = ArrayList<SubtitleOffer>()
        for (a in addons) offers.addAll(StremioAddonClient.subtitles(a, type, videoId))
        var written = 0
        val base = video.name.substringBeforeLast('.')
        for (lang in languages) {
            val target = File(video.parentFile, "$base.$lang.srt")
            if (target.exists()) continue
            for (o in offers.filter { sameLanguage(it.lang, lang) }.take(3)) {
                val bytes = download(o.url) ?: continue
                val text = decode(bytes, lang) ?: continue
                if (!looksLikeSubtitle(text)) continue
                target.writeText(if (o.url.substringBefore('?').endsWith(".vtt", true) || text.startsWith("WEBVTT")) vttToSrt(text) else text)
                written++
                break
            }
        }
        return written
    }

    @JvmStatic
    fun sameLanguage(offered: String, wanted: String): Boolean {
        val a = offered.lowercase().take(3)
        val b = wanted.lowercase()
        if (a == b) return true
        val two = mapOf("ara" to "ar", "eng" to "en", "fre" to "fr", "fra" to "fr", "spa" to "es", "ger" to "de", "deu" to "de",
            "tur" to "tr", "por" to "pt", "ita" to "it", "rus" to "ru", "per" to "fa", "fas" to "fa", "heb" to "he")
        val two2 = offered.lowercase().take(2)
        return two[b] == two2 || two[b] == offered.lowercase()
    }

    private fun download(url: String): ByteArray? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("User-Agent", "AurelServer/2.0")
                instanceFollowRedirects = true
            }
            if (c.responseCode !in 200..299) return null
            val bytes = c.inputStream.use { it.readBytes() }
            if (bytes.size < 200 || bytes.size > 3 * 1024 * 1024) null else bytes
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    /** UTF-8 when it is valid UTF-8, else the legacy code page of the language. */
    @JvmStatic
    fun decode(bytes: ByteArray, lang: String): String? {
        if (bytes.size > 1 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return null
        val start = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
        } catch (_: CharacterCodingException) {
            val cs = when (lang) {
                "ara" -> "windows-1256"
                "rus" -> "windows-1251"
                "tur" -> "windows-1254"
                "heb" -> "windows-1255"
                "per", "fas" -> "windows-1256"
                else -> "windows-1252"
            }
            String(bytes, Charset.forName(cs))
        }
    }

    @JvmStatic
    fun looksLikeSubtitle(text: String): Boolean = text.contains("-->") && text.count { it == '\n' } >= 20

    @JvmStatic
    fun vttToSrt(vtt: String): String {
        val out = StringBuilder()
        var n = 1
        val lines = vtt.replace("\r\n", "\n").lines()
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (l.contains("-->")) {
                out.append(n++).append('\n').append(l.replace('.', ',').substringBefore(" align").substringBefore(" line")).append('\n')
                i++
                while (i < lines.size && lines[i].isNotBlank()) out.append(lines[i++]).append('\n')
                out.append('\n')
            } else i++
        }
        return out.toString()
    }
}
