package com.jellyarr.app.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Release names -> title / year / season / episode, and the "same title and year" rule used before adding. */
public class MediaNameParserTest {

    private static MediaNameParser.Parsed p(String name) {
        return MediaNameParser.parse(name);
    }

    @Test
    public void moviesWithYearAndTags() {
        MediaNameParser.Parsed m = p("Interstellar.2014.1080p.BluRay.x265.mkv");
        assertFalse(m.episode);
        assertEquals("Interstellar", m.title);
        assertEquals(2014, m.year);

        m = p("[YTS.MX] Dune Part Two (2024) [1080p] [WEBRip] [5.1].mp4");
        assertEquals("Dune Part Two", m.title);
        assertEquals(2024, m.year);

        m = p("Spider-Man (2002) [1080p].mp4");
        assertEquals("Spider-Man", m.title);
        assertEquals(2002, m.year);

        m = p("www.TamilBlasters.vip - Jailer 2 (2026) Tamil HQ HDRip - 1080p.mkv");
        assertEquals("Jailer 2", m.title);
        assertEquals(2026, m.year);
    }

    @Test
    public void titlesThatStartWithANumber() {
        MediaNameParser.Parsed m = p("1917.2019.1080p.mkv");
        assertEquals("1917", m.title);
        assertEquals(2019, m.year);

        m = p("2001.A.Space.Odyssey.1968.720p.BluRay.x264.mkv");
        assertEquals("2001 A Space Odyssey", m.title);
        assertEquals(1968, m.year);

        m = p("Blade.Runner.2049.2017.2160p.mkv");
        assertEquals("Blade Runner 2049", m.title);
        assertEquals(2017, m.year);

        m = p("1917.1080p.mkv");
        assertEquals("1917", m.title);
        assertEquals(0, m.year);
    }

    @Test
    public void resolutionIsNotAYear() {
        MediaNameParser.Parsed m = p("Oppenheimer 2023 1920x1080 WEB.mkv");
        assertFalse(m.episode);
        assertEquals("Oppenheimer", m.title);
        assertEquals(2023, m.year);
    }

    @Test
    public void episodes() {
        MediaNameParser.Parsed e = p("Stranger.Things.2016.S01E01-E02.1080p.WEB-DL.mkv");
        assertTrue(e.episode);
        assertEquals("Stranger Things", e.title);
        assertEquals(2016, e.year);
        assertEquals(1, e.season);
        assertEquals(1, e.episodeNum);
        assertEquals(2, e.endEpisode);

        e = p("Game.of.Thrones.3x07.720p.mkv");
        assertTrue(e.episode);
        assertEquals("Game of Thrones", e.title);
        assertEquals(3, e.season);
        assertEquals(7, e.episodeNum);

        e = p("The.Office.US.S02.COMPLETE.720p");
        assertTrue(e.episode);
        assertEquals("The Office US", e.title);
        assertEquals(2, e.season);
        assertEquals(-1, e.episodeNum);
    }

    @Test
    public void folderFillsWhatTheFileLacks() {
        MediaNameParser.Parsed e = MediaNameParser.parse("E05.mkv", "Breaking.Bad.S02.1080p.BluRay");
        assertTrue(e.episode);
        assertEquals("Breaking Bad", e.title);
        assertEquals(2, e.season);
        assertEquals(5, e.episodeNum);

        MediaNameParser.Parsed m = MediaNameParser.parse("movie.mkv", "The.Matrix.1999.1080p");
        assertFalse(m.episode);
        assertEquals("The Matrix", m.title);
        assertEquals(1999, m.year);

        m = MediaNameParser.parse("Inception.1080p.mkv", "Inception.2010.1080p.BluRay");
        assertEquals("Inception", m.title);
        assertEquals(2010, m.year);
    }

    @Test
    public void normalizeForComparing() {
        assertEquals("matrix", MediaNameParser.normalize("The Matrix"));
        assertEquals("amelie", MediaNameParser.normalize("Amélie"));
        assertEquals("fast and furious", MediaNameParser.normalize("Fast & Furious"));
        assertEquals(MediaNameParser.normalize("Spider-Man"), MediaNameParser.normalize("Spider Man"));
    }

    @Test
    public void sonarrStyleSeasonAndEpisodePatterns() {
        MediaNameParser.Parsed e = p("Love.Death.and.Robots.S03E01.Three.Robots.1080p.NF.WEB-DL.DDP5.1.x264-NTb.mkv");
        assertTrue(e.episode);
        assertEquals("Love Death and Robots", e.title);
        assertEquals(3, e.season);
        assertEquals(1, e.episodeNum);

        e = p("Friends.S01-S10.COMPLETE.1080p.BluRay");
        assertTrue(e.episode);
        assertEquals("Friends", e.title);
        assertEquals(-1, e.episodeNum);

        e = p("S.W.A.T.2017.S05E01.720p.HDTV.x264-SYNCOPY");
        assertEquals("S.W.A.T.", e.title);
        assertEquals(2017, e.year);
        assertEquals(5, e.season);

        e = p("[SubsPlease] Frieren - Beyond Journey's End - 12 (1080p) [A1B2C3D4].mkv");
        assertTrue(e.episode);
        assertEquals("Frieren - Beyond Journey's End", e.title);
        assertEquals(12, e.episodeNum);

        e = p("The.Daily.Show.2024.03.14.Guest.1080p.WEB.h264-EDITH.mkv");
        assertTrue(e.episode);
        assertEquals("The Daily Show", e.title);
    }

    @Test
    public void moviesAreNotReadAsEpisodes() {
        String[] movies = {"Joker.2019.720p.HDRip.XviD.AC3-EVO", "Se7en.1995.REMASTERED.1080p.BluRay.x264.mkv",
                "Blade.Runner.2049.2017.2160p.UHD.BluRay", "Dune.Part.Two.2024.IMAX.1080p.WEBRip.x265-RARBG",
                "Oppenheimer.2023.IMAX.2160p.WEB-DL.DDP5.1.Atmos.DV.HDR.H.265-FLUX", "Mission.Impossible.Dead.Reckoning.Part.One.2023.2160p.UHD.BluRay.x265"};
        for (String n : movies) assertFalse(n, p(n).episode);
        assertEquals("Dune Part Two", p(movies[3]).title);
        assertEquals("Oppenheimer", p(movies[4]).title);
        assertEquals(2023, p(movies[5]).year);
    }

    @Test
    public void looseEpisodeNumbersNeedASeriesFolder() {
        assertFalse(p("Show - 101 - Pilot.mkv").episode);
        MediaNameParser.Parsed e = MediaNameParser.parse("Show - 101 - Pilot.mkv", "Show.S01.1080p.WEB-DL");
        assertTrue(e.episode);
        assertEquals(1, e.season);
    }
}
