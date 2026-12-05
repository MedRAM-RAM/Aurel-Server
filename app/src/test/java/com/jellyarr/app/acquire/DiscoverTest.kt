package com.jellyarr.app.acquire

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DiscoverTest {

    @Test fun manifestKeepsGenreOptionsAndRequiredGenre() {
        val json = """{"name":"Cinemeta","resources":["catalog","meta"],"types":["movie"],"catalogs":[
            {"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":["Action","Drama"]},{"name":"search"},{"name":"skip"}]},
            {"type":"movie","id":"year","name":"New","extra":[{"name":"genre","options":["2026","2025"],"isRequired":true}]},
            {"type":"movie","id":"x","name":"Needs key","extra":[{"name":"token","isRequired":true}]}]}"""
        val m = StremioParsers.manifest(json)!!
        val top = m.catalogs[0]
        assertEquals(listOf("Action", "Drama"), top.genres)
        assertTrue(top.searchable)
        assertFalse(top.genreRequired)
        val year = m.catalogs[1]
        assertTrue(year.genreRequired)
        assertFalse(year.needsExtra)
        assertEquals("2026", year.genres.first())
        assertTrue(m.catalogs[2].needsExtra)
    }

    @Test fun metaReadsCastTrailerRuntimeAndEpisodeDetails() {
        val json = """{"meta":{"id":"tt9","type":"series","name":"Show","releaseInfo":"2019–","runtime":"50 min",
            "background":"https://images.metahub.space/background/medium/tt9/img","genres":["Drama"],
            "cast":["A","B"],"director":[],"links":[{"name":"D1","category":"Directors","url":"x"}],
            "trailerStreams":[{"title":"T","ytId":"abc123"}],"status":"Continuing",
            "videos":[{"season":1,"episode":1,"title":"Pilot","released":"2019-01-01T00:00:00.000Z","overview":"Start","thumbnail":"t"}]}}"""
        val m = StremioParsers.meta(json, "series")!!
        assertEquals("50 min", m.details.runtime)
        assertEquals(listOf("A", "B"), m.details.cast)
        assertEquals(listOf("D1"), m.details.director)
        assertEquals("abc123", m.details.trailer)
        assertEquals("Continuing", m.details.status)
        assertEquals("Start", m.videos[0].overview)
        assertEquals("https://images.metahub.space/background/small/tt9/img", m.preview.backgroundSmall)
        assertEquals(listOf("Drama"), m.preview.genres)
    }

    @Test fun zeroRatingIsDropped() {
        val m = StremioParsers.catalog("""{"metas":[{"id":"tt1","type":"movie","name":"X","imdbRating":"0"}]}""", "movie")
        assertNull(m[0].rating)
    }

    @Test fun previewsSurviveTheDiskCopy() {
        val list = listOf(MetaPreview("tt1", "movie", "Dune", 2021, "p", "d", "8.0", "b", listOf("Sci-Fi")))
        val back = DiscoverRepository.fromJson(JSONArray(DiscoverRepository.toJson(list).toString()))
        assertEquals(list, back)
    }

    private fun v(s: Int, e: Int, date: String?) = Video(s, e, null, date)

    @Test fun newlyReleasedSkipsKnownFutureAndSpecials() {
        val vids = listOf(
            v(1, 1, "2024-01-01T00:00:00Z"), v(1, 2, "2024-01-08T00:00:00Z"),
            v(1, 3, "2030-01-01T00:00:00Z"), v(0, 1, "2023-01-01T00:00:00Z"), v(1, 4, null),
        )
        val fresh = FollowStore.newlyReleased(vids, setOf("1:1"), "2024-06-01")
        assertEquals(listOf(EpisodeKey(1, 2)), fresh)
        assertTrue(FollowStore.newlyReleased(vids, setOf("1:1", "1:2"), "2024-06-01").isEmpty())
    }

    @Test fun followStoreRoundTripsAndKnowsWhenDue() {
        val dir = createTempDir()
        try {
            val f = File(dir, "follows.json")
            val s = FollowStore(f)
            s.follow(Followed("tt1", "Show", 2020, null, mutableSetOf("1:1"), 1000L))
            assertTrue(s.due(1000L + 10, 5))
            assertFalse(s.due(1000L + 2, 5))
            val again = FollowStore(f)
            assertTrue(again.isFollowed("tt1"))
            assertEquals(setOf("1:1"), again.get("tt1")!!.known)
            again.unfollow("tt1")
            assertFalse(FollowStore(f).isFollowed("tt1"))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun rel(name: String, res: Int, seeders: Int, size: Long, rank: Int) =
        Release(name, name.padEnd(40, '0'), "m", null, size, seeders, "s", res, "", rank, true)

    @Test fun releaseSortAndFilter() {
        val a = rel("a", 2160, 0, 30, 46)
        val b = rel("b", 1080, 50, 10, 35)
        val c = rel("c", 720, 5, 5, 25)
        val d = rel("d", 480, 9, 2, 15)
        val all = listOf(a, b, c, d)
        // unseeded sinks below everything else, whatever its quality
        assertEquals(listOf(b, c, d, a), ReleaseSort.sort(all, ReleaseSort.BEST))
        assertEquals(listOf(b, d, c, a), ReleaseSort.sort(all, ReleaseSort.SEEDERS))
        assertEquals(listOf(d, c, b, a), ReleaseSort.sort(all, ReleaseSort.SIZE_SMALL))
        assertEquals(listOf(b), ReleaseSort.filter(all, 1080))
        assertEquals(listOf(d), ReleaseSort.filter(all, 480))
        assertEquals(all, ReleaseSort.filter(all, 0))
    }
}
