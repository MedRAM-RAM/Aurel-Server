package com.jellyarr.app.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Quality names and size judgement. Cases are taken from the Radarr / Sonarr parser tests (via video-filename-parser). */
public class ReleaseQualityTest {

    private static String l(String name) {
        return ReleaseQuality.parse(name).label();
    }

    @Test
    public void webAndBluray() {
        assertEquals("WEBDL-1080p", l("Movie.Title.2020.1080p.WEB-DL.DDP5.1.H.264-GRP.mkv"));
        assertEquals("WEBDL-2160p", l("The.Man.In.The.High.Castle.S01E01.2160p.AMZN.WEBDL.DD2.0.Hi10p.X264-TrollUHD"));
        assertEquals("WEBRip-720p", l("Orange.Is.the.New.Black.s02e06.real.proper.720p.webrip.x264-2hd"));
        assertEquals("Bluray-1080p", l("Revolution.S01E02.Chained.Heat.[Bluray1080p].mkv"));
        assertEquals("Bluray-720p", l("Heart.Live.In.Atlantic.City.2019.720p.MBLURAY.x264-MBLURAYFANS.mkv"));
        assertEquals("Bluray-2160p", l("Movie.S01E02.Chained.Heat.[Bluray2160p].mkv"));
    }

    @Test
    public void remuxAndDisc() {
        assertEquals("Remux-1080p", l("Contract.to.Kill.2016.REMUX.1080p.BluRay.AVC.DTS-HD.MA.5.1-iFT"));
        assertEquals("Remux-2160p", l("27.Dresses.2008.REMUX.2160p.Bluray.AVC.DTS-HR.MA.5.1-LEGi0N"));
        assertTrue(ReleaseQuality.parse("Wildling.2018.1080p.BluRay.REMUX.MPEG-2.DTS-HD.MA.5.1-EPSiLON").isRemux());
        assertEquals("BR-DISK", l("The Dark Knight Rises (2012) Bluray ISO [USENET-TURK]"));
        assertEquals("BR-DISK", l("Star.Wars.Episode.III.Revenge.Of.The.Sith.2005.MULTi.COMPLETE.BLURAY-VLS"));
    }

    @Test
    public void tvAndOldSources() {
        assertEquals("HDTV-720p", l("Two.and.a.Half.Men.S08E05.720p.HDTV.X264-DIMENSION"));
        assertEquals("HDTV-1080p", l("Show.S01E01.1080p.HDTV.x264-GRP"));
        assertEquals("SDTV", l("Chuck.S04E05.HDTV.XviD-LOL"));
        assertEquals("CAM", l("Movie.2024.HDCAM.x264-GRP"));
        assertEquals("Telesync", l("Movie.2024.TELESYNC.x264-GRP"));
        assertEquals("DVD", l("Movie.2005.DVDRip.XviD-GRP"));
        assertEquals("Bluray-480p", l("Movie.2005.BDRip.XviD-GRP"));
    }

    @Test
    public void fallbackFromExtensionAndResolutionOnly() {
        assertEquals("WEBDL-720p", l("Some Movie.mkv"));
        assertEquals("WEBDL-1080p", l("Some.Movie.2019.1080p.mkv"));
        assertEquals("WEBDL-2160p", l("Some.Movie.2019.4K.mkv"));
    }

    @Test
    public void codecsAudioChannelsHdr() {
        ReleaseQuality q = ReleaseQuality.parse("Movie.2023.2160p.WEB-DL.DV.HDR10+.DDP5.1.Atmos.H.265-GRP");
        assertEquals("h265", q.videoCodec);
        assertEquals("Dolby Digital Plus Atmos", q.audioCodec);
        assertEquals("5.1", q.channels);
        assertEquals("Dolby Vision HDR10+", q.hdr);
        assertEquals("x265", ReleaseQuality.parse("Movie.2020.1080p.BluRay.x265.10bit-GRP").videoCodec);
        assertEquals("DTS-HD", ReleaseQuality.parse("Movie.1080p.BluRay.DTS-HD.MA.7.1.x264").audioCodec);
        assertEquals("7.1", ReleaseQuality.parse("Movie.1080p.BluRay.DTS-HD.MA.7.1.x264").channels);
        assertEquals("", ReleaseQuality.parse("Movie.1080p.WEB-DL.x264").hdr);
    }

    @Test
    public void revisions() {
        assertEquals(2, ReleaseQuality.parse("Movie.Title.2018.PROPER.720p.HDTV.x264-aAF").version);
        ReleaseQuality r = ReleaseQuality.parse("Movie.Title.2018.REPACK2.720p.HDTV.x264-aAF");
        assertEquals(3, r.version);
        assertTrue(r.repack);
        assertEquals(1, ReleaseQuality.parse("Movie.V2.2021.1080p.WEB-DL.x264-GRP").version);
    }

    @Test
    public void upgradeRanking() {
        ReleaseQuality web1080 = ReleaseQuality.parse("M.2020.1080p.WEB-DL.x264");
        ReleaseQuality bd1080 = ReleaseQuality.parse("M.2020.1080p.BluRay.x264");
        ReleaseQuality uhd = ReleaseQuality.parse("M.2020.2160p.WEB-DL.x265");
        ReleaseQuality cam = ReleaseQuality.parse("M.2020.HDCAM.x264");
        assertTrue(ReleaseQuality.isUpgrade(web1080, bd1080));
        assertTrue(ReleaseQuality.isUpgrade(bd1080, uhd));
        assertFalse(ReleaseQuality.isUpgrade(bd1080, cam));
        assertTrue(ReleaseQuality.isUpgrade(ReleaseQuality.parse("S.S01E01.720p.HDTV.x264"), ReleaseQuality.parse("S.S01E01.PROPER.720p.HDTV.x264")));
    }

    @Test
    public void sizesPerMinute() {
        ReleaseQuality web = ReleaseQuality.parse("Movie.2020.1080p.WEB-DL.x264");
        long mb = 1048576L;
        // A 100 minute movie: TRaSH minimum for WEBDL-1080p is 12.5 MB/min = 1250 MB.
        assertEquals(QualitySizes.Verdict.TOO_SMALL, QualitySizes.judge(web, 700 * mb, 100, false));
        assertEquals(QualitySizes.Verdict.OK, QualitySizes.judge(web, 4000 * mb, 100, false));
        assertEquals(QualitySizes.Verdict.LARGE, QualitySizes.judge(web, 30000 * mb, 100, false));
        ReleaseQuality remux = ReleaseQuality.parse("Movie.2020.REMUX.1080p.BluRay.AVC");
        assertEquals(102.0, QualitySizes.minMbPerMin(remux, false), 0.001);
        assertEquals(69.1, QualitySizes.minMbPerMin(remux, true), 0.001);
        assertEquals(QualitySizes.Verdict.UNKNOWN, QualitySizes.judge(ReleaseQuality.parse("foo"), 5000 * mb, 100, false));
    }

    @Test
    public void efficientCodecsNeedLessSpace() {
        long mb = 1048576L;
        ReleaseQuality h264 = ReleaseQuality.parse("Movie.2020.1080p.WEB-DL.x264");
        ReleaseQuality hevc = ReleaseQuality.parse("Movie.2020.1080p.WEB-DL.x265");
        // 100 minutes at 9 MB/min: too small for H.264 (min 12.5), fine for HEVC (min 7.5)
        assertEquals(QualitySizes.Verdict.TOO_SMALL, QualitySizes.judge(h264, 900 * mb, 100, false));
        assertEquals(QualitySizes.Verdict.OK, QualitySizes.judge(hevc, 900 * mb, 100, false));
    }
}
