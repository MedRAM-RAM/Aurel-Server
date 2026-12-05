package com.jellyarr.app.acquire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AcquireTest {
    private val h1 = "a".repeat(40)
    private val h2 = "b".repeat(40)

    private fun stream(hash: String, res: Int, seeders: Int, idx: Int? = null, size: Long = 0) =
        TorrentStream(hash, idx, "magnet:?xt=urn:btih:$hash", "x", res, seeders, size, "t")

    @Test fun addonUrlStripsManifestAndStremioScheme() {
        assertEquals("https://torrentio.strem.fun/sort=qualitysize%7Cqualityfilter=480p",
            AddonUrl.normalize("stremio://torrentio.strem.fun/sort=qualitysize|qualityfilter=480p/manifest.json"))
        assertEquals("https://v3-cinemeta.strem.io", AddonUrl.normalize(" https://v3-cinemeta.strem.io/manifest.json "))
        assertNull(AddonUrl.normalize("not a url"))
        assertNull(AddonUrl.normalize("ftp://x.y"))
        assertNull(AddonUrl.normalize(""))
    }

    @Test fun parsesCatalogAndDropsUnknownTypes() {
        val json = """{"metas":[{"id":"tt1","type":"movie","name":"Dune","releaseInfo":"2021","poster":"p","imdbRating":"8.0"},
            {"id":"tt2","type":"series","name":"Show","releaseInfo":"2019–2022"},{"id":"x","type":"channel","name":"TV"}]}"""
        val m = StremioParsers.catalog(json, "movie")
        assertEquals(2, m.size)
        assertEquals(2021, m[0].year)
        assertEquals(2019, m[1].year)
        assertEquals("8.0", m[0].rating)
    }

    @Test fun parsesTorrentioStyleStream() {
        val json = """{"streams":[{"name":"Torrentio\n4k","title":"Dune.2021.2160p.WEB\n👤 125 💾 12.5 GB ⚙️ TPB","infoHash":"$h1","fileIdx":3,
            "sources":["tracker:udp://a:1","dht:$h1"]},{"name":"x","url":"https://stream.example/video.mp4"}]}"""
        val s = StremioParsers.streams(json, "t")
        assertEquals(1, s.size)
        assertEquals(2160, s[0].resolution)
        assertEquals(125, s[0].seeders)
        assertEquals(3, s[0].fileIdx)
        assertEquals((12.5 * (1L shl 30)).toLong(), s[0].sizeBytes)
        assertTrue(s[0].magnet.startsWith("magnet:?xt=urn:btih:$h1"))
        assertTrue(s[0].magnet.contains("tr=udp"))
    }

    @Test fun parsesMagnetUrlStream() {
        val json = """{"streams":[{"title":"A 720p","url":"magnet:?xt=urn:btih:$h2&dn=A"}]}"""
        assertEquals(h2, StremioParsers.streams(json, "t").single().infoHash)
    }

    @Test fun parsesSeriesMetaEpisodes() {
        val json = """{"meta":{"id":"tt2","type":"series","name":"Show","videos":[{"season":0,"episode":1},{"season":1,"episode":2},{"season":1,"episode":1},{"season":2,"episode":1}]}}"""
        val m = StremioParsers.meta(json, "series")!!
        assertEquals(listOf(0, 1, 2), m.videos.map { it.season }.distinct().sorted())
        assertEquals(listOf(1, 2), m.seasons)
        assertEquals(listOf(1, 2), m.episodesOf(1).map { it.episode })
    }

    @Test fun parsesManifestSearchCatalogs() {
        val json = """{"name":"Cinemeta","resources":["catalog",{"name":"meta"}],"types":["movie","series"],
            "catalogs":[{"type":"movie","id":"top","extra":[{"name":"genre"},{"name":"search"}]},{"type":"movie","id":"imdbRating","extra":[{"name":"genre","isRequired":true}]}]}"""
        val m = StremioParsers.manifest(json)!!
        assertTrue("meta" in m.resources)
        assertTrue(m.catalogs[0].searchable)
        assertFalse(m.catalogs[0].needsExtra)
        assertFalse(m.catalogs[1].searchable)
    }

    @Test fun pickerPrefersResolutionWithinLimitThenSeeders() {
        val pref = SourcePreference(maxResolution = 1080)
        val best = StreamPicker.best(listOf(stream(h1, 2160, 500), stream(h2, 1080, 20), stream("c".repeat(40), 1080, 90), stream("d".repeat(40), 720, 900)), pref)!!
        assertEquals("c".repeat(40), best.infoHash)
    }

    @Test fun pickerFallsBackWhenNobodySeeds() {
        val best = StreamPicker.best(listOf(stream(h1, 1080, 0), stream(h2, 720, 0)), SourcePreference())!!
        assertEquals(h1, best.infoHash)
    }

    @Test fun pickerIgnoresDuplicates() {
        assertEquals(1, StreamPicker.rank(listOf(stream(h1, 1080, 5), stream(h1, 1080, 5)), SourcePreference()).size)
    }

    @Test fun seasonPackBeatsSingleDownloads() {
        val e1 = EpisodeKey(1, 1)
        val e2 = EpisodeKey(1, 2)
        val picks = StreamPicker.pickForEpisodes(
            mapOf(
                e1 to listOf(stream(h1, 1080, 50, 0), stream(h2, 1080, 90, 5)),
                e2 to listOf(stream("c".repeat(40), 1080, 90), stream(h1, 1080, 50, 1)),
            ),
            SourcePreference(),
        )
        val grabs = StreamPicker.group(picks)
        assertEquals(1, grabs.size)
        assertEquals(h1, grabs[0].infoHash)
        assertEquals(listOf(e1, e2), grabs[0].episodes)
        assertEquals(listOf(0, 1), grabs[0].fileIdx)
    }

    @Test fun selectsLargestVideoForMovie() {
        val files = listOf(TorrentFile(0, "Dune/Dune.2021.mkv", 4_000_000_000), TorrentFile(1, "Dune/Sample/sample.mkv", 30_000_000),
            TorrentFile(2, "Dune/info.nfo", 10), TorrentFile(3, "Dune/extras.mkv", 500_000_000))
        assertEquals(listOf(0), FileSelector.select(files, true, emptyList(), emptyList()).indexes)
    }

    @Test fun selectsWantedEpisodesFromPack() {
        val files = (1..4).map { TorrentFile(it - 1, "Show.S01.1080p/Show.S01E0$it.1080p.mkv", 1_000_000_000) } +
            TorrentFile(4, "Show.S01.1080p/Show.S01E01.srt", 100)
        val sel = FileSelector.select(files, false, listOf(EpisodeKey(1, 2), EpisodeKey(1, 4)), emptyList())
        assertEquals(listOf(1, 3), sel.indexes)
        assertEquals(EpisodeKey(1, 2), sel.episodeOf[1])
    }

    @Test fun usesAddonFileIndexWhenNamesDoNotParse() {
        val files = listOf(TorrentFile(0, "a.mkv", 900_000_000), TorrentFile(1, "b.mkv", 900_000_000))
        val sel = FileSelector.select(files, false, listOf(EpisodeKey(1, 3)), listOf(1))
        assertEquals(listOf(1), sel.indexes)
    }

    @Test fun requestStoreRoundTripsAndDeduplicates() {
        val f = File.createTempFile("req", ".json")
        f.delete()
        val a = RequestStore(f)
        val r = a.add("tt2", "series", "Show", 2019, null, listOf(EpisodeKey(1, 1), EpisodeKey(1, 2)))
        r.jobs.add(Job(h1, "magnet:?x", listOf(EpisodeKey(1, 1)), listOf(0)).apply { torrentId = 7; state = JobState.ADDED })
        r.imported.add("/x.mkv|1|1")
        r.triedHashes.add(h2)
        a.save(r)
        val b = RequestStore(f)
        val back = b.get(r.id)!!
        assertEquals(7, back.jobs.single().torrentId)
        assertEquals(JobState.ADDED, back.jobs.single().state)
        assertEquals(listOf("/x.mkv|1|1"), back.imported)
        assertTrue(h2 in back.triedHashes)
        assertEquals(back.id, b.existing("tt2", listOf(EpisodeKey(1, 2)))!!.id)
        assertNull(b.existing("tt2", listOf(EpisodeKey(2, 1))))
        f.delete()
    }

    @Test fun subtitleHelpers() {
        assertTrue(SubtitleFetcher.sameLanguage("ara", "ara"))
        assertTrue(SubtitleFetcher.sameLanguage("ar", "ara"))
        assertFalse(SubtitleFetcher.sameLanguage("eng", "ara"))
        val ar = "مرحبا".toByteArray(charset("windows-1256"))
        assertEquals("مرحبا", SubtitleFetcher.decode(ar, "ara"))
        assertNull(SubtitleFetcher.decode(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4), "eng"))
        val vtt = "WEBVTT\n\n00:00:01.000 --> 00:00:02.500\nHi\n\n"
        assertTrue(SubtitleFetcher.vttToSrt(vtt).contains("00:00:01,000 --> 00:00:02,500"))
    }
}

class RequestTextTest {
    @Test fun summarizesRanges() {
        val eps = listOf(1, 2, 3, 5).map { EpisodeKey(1, it) } + EpisodeKey(2, 1)
        assertEquals("S01E01–E03, S01E05, S02E01", RequestText.summarize(eps))
        assertEquals("", RequestText.summarize(emptyList()))
    }

    @Test fun futureEpisodes() {
        assertTrue(RequestText.isFuture("2030-01-01T00:00:00.000Z", "2026-12-05"))
        assertFalse(RequestText.isFuture("2020-01-01T00:00:00.000Z", "2026-12-05"))
        assertFalse(RequestText.isFuture(null, "2026-12-05"))
    }
}
