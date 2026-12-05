package com.jellyarr.app.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

/** Search results are read, filtered and ranked by quality, size and seeders. */
public class TorrentSearchTest {

    private static final String APIBAY = "[{\"id\":\"1\",\"name\":\"Interstellar (2014) (2014) 1080p BrRip x264 - YIFY\",\"info_hash\":\"89599BF4DC369A3A8ECA26411C5CCF922D78B486\","
            + "\"leechers\":\"121\",\"seeders\":\"1135\",\"size\":\"2431905867\",\"category\":\"207\"},"
            + "{\"id\":\"2\",\"name\":\"Interstellar.2014.2160p.PROPER.IMAX.REMUX.DV.HDR10+.TrueHD.7.1.Atmos-jenna\",\"info_hash\":\"D8D05EBEC7303F05A7243986E8C7D0E201B0AC0D\","
            + "\"leechers\":\"187\",\"seeders\":\"278\",\"size\":\"105066230847\",\"category\":\"211\"},"
            + "{\"id\":\"3\",\"name\":\"Interstellar.2014.1080p.WEB-DL.x264.SAMPLE\",\"info_hash\":\"1111111111111111111111111111111111111111\","
            + "\"leechers\":\"1\",\"seeders\":\"40\",\"size\":\"90000000\",\"category\":\"207\"},"
            + "{\"id\":\"4\",\"name\":\"Interstellar.2014.HDCAM.x264\",\"info_hash\":\"2222222222222222222222222222222222222222\","
            + "\"leechers\":\"1\",\"seeders\":\"900\",\"size\":\"1500000000\",\"category\":\"201\"},"
            + "{\"id\":\"5\",\"name\":\"Interstellar Soundtrack FLAC\",\"info_hash\":\"3333333333333333333333333333333333333333\","
            + "\"leechers\":\"1\",\"seeders\":\"90\",\"size\":\"500000000\",\"category\":\"104\"},"
            + "{\"id\":\"6\",\"name\":\"Interstellar.2014.1080p.BluRay.x264\",\"info_hash\":\"4444444444444444444444444444444444444444\","
            + "\"leechers\":\"0\",\"seeders\":\"0\",\"size\":\"9000000000\",\"category\":\"207\"},"
            + "{\"id\":\"7\",\"name\":\"Gravity.2013.1080p.BluRay.x264\",\"info_hash\":\"5555555555555555555555555555555555555555\","
            + "\"leechers\":\"0\",\"seeders\":\"500\",\"size\":\"9000000000\",\"category\":\"207\"}]";

    @Test
    public void ranksBestFirstAndDropsJunk() throws Exception {
        List<TorrentSearch.Result> all = TorrentSearch.parseApibay(APIBAY, "Interstellar", 2014, TorrentSearch.Kind.MOVIE);
        assertEquals(6, all.size()); // the soundtrack is not video
        List<TorrentSearch.Result> ranked = TorrentSearch.rank(all);
        // no seeders, another title: gone. The CAM scores below zero-ish but stays behind everything else.
        assertTrue(ranked.get(0).quality.isRemux());
        assertEquals("Bluray-1080p", ranked.get(1).quality.label());
        for (TorrentSearch.Result r : ranked) assertTrue(r.seeders > 0);
    }

    @Test
    public void tinyFileIsFlaggedAndPushedDown() throws Exception {
        List<TorrentSearch.Result> ranked = TorrentSearch.rank(
                TorrentSearch.parseApibay(APIBAY, "Interstellar", 2014, TorrentSearch.Kind.MOVIE));
        TorrentSearch.Result sample = null;
        for (TorrentSearch.Result r : ranked) if (r.name.endsWith("SAMPLE")) sample = r;
        assertEquals(QualitySizes.Verdict.TOO_SMALL, sample.sizeVerdict);
        assertTrue(ranked.indexOf(sample) > 1);
    }

    @Test
    public void nyaaFeedIsRead() {
        String xml = "<rss><channel><item><title>[SubsPlease] Frieren - 12 (1080p) [A1B2C3D4].mkv</title>"
                + "<nyaa:seeders>321</nyaa:seeders><nyaa:leechers>4</nyaa:leechers><nyaa:infoHash>0123456789abcdef0123456789abcdef01234567</nyaa:infoHash>"
                + "<nyaa:size>1.4 GiB</nyaa:size></item></channel></rss>";
        List<TorrentSearch.Result> r = TorrentSearch.parseNyaa(xml, "Frieren", 0, TorrentSearch.Kind.ANIME);
        assertEquals(1, r.size());
        assertEquals(321, r.get(0).seeders);
        assertEquals(1503238553L, r.get(0).size);
        assertEquals("WEBDL-1080p", r.get(0).quality.label());
        assertTrue(r.get(0).score > 0);
    }

    @Test
    public void magnetCarriesTheHashAndName() {
        String m = TorrentSearch.magnet("ABCDEF0123456789ABCDEF0123456789ABCDEF01", "Dune Part Two");
        assertTrue(m.startsWith("magnet:?xt=urn:btih:abcdef0123456789abcdef0123456789abcdef01&dn=Dune+Part+Two&tr="));
    }
}
