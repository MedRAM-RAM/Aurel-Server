package com.jellyarr.app.services;

import java.util.Locale;

/**
 * How big a file of a given quality should be, in MB per minute of video.
 * Minimums are the TRaSH Guides quality definitions for Radarr (movies) and Sonarr (series), the values those
 * tools use to reject fakes and tiny files. TRaSH leaves the maximum unlimited, so the "large" ceilings here are
 * ours: a size above them is only flagged, never rejected. Sizes below 720p are not in TRaSH and are estimates.
 */
public final class QualitySizes {

    private QualitySizes() {}

    public enum Verdict { UNKNOWN, TOO_SMALL, OK, LARGE }

    /** Smallest sensible size in MB per minute, or 0 when the quality is not known. */
    public static double minMbPerMin(ReleaseQuality q, boolean series) {
        if (q == null || !q.known()) return 0;
        int r = q.resolution;
        ReleaseQuality.Source s = q.source;
        boolean remux = q.isRemux();
        if (r >= 2160) {
            if (remux) return 187.4;
            if (s == ReleaseQuality.Source.BLURAY) return series ? 94.6 : 102;
            if (s == ReleaseQuality.Source.TV) return series ? 25 : 85;
            return series ? 25 : 34.5;
        }
        if (r >= 1080) {
            if (remux) return series ? 69.1 : 102;
            if (s == ReleaseQuality.Source.BLURAY) return series ? 50.4 : 50.8;
            if (s == ReleaseQuality.Source.TV) return series ? 15 : 33.8;
            return series ? 15 : 12.5;
        }
        if (r >= 720) {
            if (s == ReleaseQuality.Source.BLURAY) return series ? 17.1 : 25.7;
            if (s == ReleaseQuality.Source.TV) return series ? 10 : 17.1;
            return series ? 10 : 12.5;
        }
        if (r >= 540) return 3;
        if (r > 0) return 2;
        return 0;
    }

    /** Above this many MB per minute a file is unusually large for its quality. */
    public static double largeMbPerMin(ReleaseQuality q) {
        if (q == null) return Double.MAX_VALUE;
        int r = q.resolution;
        if (q.isRemux()) return r >= 2160 ? 1000 : 450;
        if (q.modifier == ReleaseQuality.Modifier.BRDISK) return 1500;
        if (r >= 2160) return 400;
        if (r >= 1080) return 150;
        if (r >= 720) return 70;
        return 25;
    }

    public static double mbPerMin(long bytes, double runtimeMinutes) {
        if (bytes <= 0 || runtimeMinutes <= 0) return 0;
        return bytes / 1048576.0 / runtimeMinutes;
    }

    /** Judges a file. {@code runtimeMinutes} is the movie or episode length (about 45 for an unknown episode, 100 for a movie). */
    public static Verdict judge(ReleaseQuality q, long bytes, double runtimeMinutes, boolean series) {
        double min = minMbPerMin(q, series);
        // HEVC and AV1 keep the picture at about 60% of the size an H.264 file needs
        if (q != null && (q.videoCodec.equals("x265") || q.videoCodec.equals("h265") || q.videoCodec.equals("av1"))) min *= 0.6;
        double rate = mbPerMin(bytes, runtimeMinutes);
        if (min <= 0 || rate <= 0) return Verdict.UNKNOWN;
        if (rate < min) return Verdict.TOO_SMALL;
        if (rate > largeMbPerMin(q)) return Verdict.LARGE;
        return Verdict.OK;
    }

    /** "1.4 GB" / "850 MB". */
    public static String human(long bytes) {
        if (bytes >= 1L << 30) return String.format(Locale.ROOT, "%.1f GB", bytes / 1073741824.0);
        return String.format(Locale.ROOT, "%d MB", Math.max(0, bytes / 1048576));
    }
}
