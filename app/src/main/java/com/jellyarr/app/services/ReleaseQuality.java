package com.jellyarr.app.services;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the quality of a release or file from its name: source, resolution, remux/disc, video and audio codec,
 * channels, HDR and revision (PROPER / REPACK). Same decisions as Radarr's and Sonarr's QualityParser.
 *
 * Java port of scttcper/video-filename-parser (MIT, Copyright (c) Scott Cooper), itself a port of the Radarr/Sonarr
 * parser. The German-release heuristics and the "common scene" shortcut were left out; the result is the same for them.
 * Only reads names, never touches files.
 */
public final class ReleaseQuality {

    public enum Source { UNKNOWN, BLURAY, WEBDL, WEBRIP, DVD, CAM, SCREENER, PPV, TELESYNC, TELECINE, WORKPRINT, TV }

    public enum Modifier { NONE, REMUX, BRDISK, RAWHD }

    public final Source source;
    /** 2160, 1080, 720, 576, 540, 480, 360 or 0 when unknown. */
    public final int resolution;
    public final Modifier modifier;
    /** "x265", "x264", "h264", "h265", "xvid", "av1", "vp9", "wmv" or "". */
    public final String videoCodec;
    /** "Dolby Digital", "Dolby Digital Plus", "DTS-HD", "Dolby TrueHD", "AAC"... or "". */
    public final String audioCodec;
    /** "7.1", "5.1", "stereo", "mono" or "". */
    public final String channels;
    /** "Dolby Vision", "HDR10+", "HDR10", "HDR", "HLG" or "" (may combine: "Dolby Vision HDR10"). */
    public final String hdr;
    /** 1 for the first release, 2 for PROPER / REPACK, and so on. */
    public final int version;
    public final boolean repack;

    private ReleaseQuality(Source source, int resolution, Modifier modifier, String videoCodec, String audioCodec,
                           String channels, String hdr, int version, boolean repack) {
        this.source = source;
        this.resolution = resolution;
        this.modifier = modifier;
        this.videoCodec = videoCodec;
        this.audioCodec = audioCodec;
        this.channels = channels;
        this.hdr = hdr;
        this.version = version;
        this.repack = repack;
    }

    public boolean known() {
        return resolution > 0 || source != Source.UNKNOWN;
    }

    public boolean isRemux() {
        return modifier == Modifier.REMUX;
    }

    /** Radarr's quality name: "WEBDL-1080p", "Bluray-2160p", "Remux-1080p", "HDTV-720p", "DVD", "CAM"... */
    public String label() {
        String res = resolution > 0 ? resolution + "p" : "";
        if (modifier == Modifier.REMUX) return "Remux" + (res.isEmpty() ? "" : "-" + res);
        if (modifier == Modifier.BRDISK) return "BR-DISK";
        if (modifier == Modifier.RAWHD) return "Raw-HD";
        String s;
        switch (source) {
            case BLURAY: s = "Bluray"; break;
            case WEBDL: s = "WEBDL"; break;
            case WEBRIP: s = "WEBRip"; break;
            case TV: s = "HDTV"; if (resolution > 0 && resolution < 720) s = "SDTV"; break;
            case DVD: return resolution > 480 ? "DVD-" + res : "DVD";
            case CAM: return "CAM";
            case SCREENER: return "DVDSCR";
            case TELESYNC: return "Telesync";
            case TELECINE: return "Telecine";
            case WORKPRINT: return "Workprint";
            case PPV: return "PPV";
            default: return res;
        }
        if (s.equals("SDTV")) return "SDTV";
        return res.isEmpty() ? s : s + "-" + res;
    }

    /** Short badge text: "WEBDL-1080p · x265 · DDP 5.1 · HDR". */
    public String summary() {
        StringBuilder sb = new StringBuilder(label());
        if (!videoCodec.isEmpty()) sb.append(" · ").append(videoCodec);
        if (!audioCodec.isEmpty()) sb.append(" · ").append(audioCodec).append(channels.isEmpty() ? "" : " " + channels);
        if (!hdr.isEmpty()) sb.append(" · ").append(hdr);
        return sb.toString();
    }

    /** A ranking for comparing two versions of the same title: higher is better. Remux and disc are the best. */
    public int rank() {
        int res = resolution > 0 ? resolution : 480;
        int r = res >= 2160 ? 40 : res >= 1080 ? 30 : res >= 720 ? 20 : 10;
        switch (source) {
            case BLURAY: r += 6; break;
            case WEBDL: r += 5; break;
            case WEBRIP: r += 4; break;
            case TV: r += 3; break;
            case DVD: r += 2; break;
            case UNKNOWN: break;
            default: r -= 8; // CAM, telesync, screener...: never an upgrade
        }
        if (modifier == Modifier.REMUX) r += 3;
        if (modifier == Modifier.BRDISK) r += 2;
        return r * 10 + Math.min(version, 9);
    }

    /** True when {@code candidate} is clearly better than {@code current} (a higher quality or a PROPER of the same). */
    public static boolean isUpgrade(ReleaseQuality current, ReleaseQuality candidate) {
        return candidate.rank() > current.rank();
    }

    // ---- patterns ----

    private static Pattern ci(String re) {
        return Pattern.compile(re, Pattern.CASE_INSENSITIVE);
    }

    private static final Pattern BLURAY = ci("\\b(M?Blu[-_. ]?Ray|HD[-_. ]?DVD|BD(?!$)|UHD2?BD|BDISO|BDMux|BD25|BD50|BD[-_. ]?(?:50|66|100)|BR[-_. ]?DISK|Bluray(2160|1080|720)p?|BD(2160|1080|720)p?)\\b");
    private static final Pattern WEBDL = ci("\\b(WEB[-_. ]DL(?:mux)?|HDRIP|WEBDL|NF|DP|APTV|NETFLIX|NetflixU?HD|DSNY|DSNP|DisneyHD|HMAX|HBOMaxHD|AMZN|AmazonHD|AmazonSD|iTunesHD|MaxdomeHD|WebHD\\b|[. ]WEB[. ](?:[xh][ .]?26[456]|AVC|HEVC|EAC3|DDP?[ .]?5[. ]1)|(?:480|576|720|\\d{3,4}0)p[-. ](?:Hybrid[-_. ]?)?WEB[-. ]|[-. ]WEB[-. ](?:480|576|720|\\d{3,4}0)p|\\b\\s/\\sWEB\\s/\\s\\b|(?:AMZN|ATVP|NF|DP)[. -]WEB[. -](?!Rip))\\b");
    private static final Pattern WEBRIP = ci("\\b(WebRip|Web-Rip|WEBCap|WEBMux)\\b");
    private static final Pattern HDTV = ci("\\b(HDTV|HD[-_. ]TV)\\b");
    private static final Pattern BDRIP = ci("\\b(BDRip|BDLight|UHDBDRip|HD[-_. ]?DVDRip)\\b");
    private static final Pattern BRRIP = ci("\\b(BRRip)\\b");
    private static final Pattern SCR = ci("\\b(SCR|SCREENER|DVDSCR|(DVD|WEB).?SCREENER)\\b");
    private static final Pattern DVDR = ci("\\b(\\d?x?M?DVD-?[R59])\\b");
    private static final Pattern DVD = ci("\\b(DVD9?|DVDRip|DVTV|NTSC|PAL|xvidvd|DvDivX)\\b");
    private static final Pattern DSR = ci("\\b(WS[-_. ]DSR|DSR)\\b");
    private static final Pattern PPV = ci("\\b(PPV)\\b");
    private static final Pattern TS = ci("\\b(TS[-_. ]|TELESYNCH?|HD-TS|HDTS|PDVD|TSRip|HDTSRip)\\b");
    private static final Pattern TC = ci("\\b(TC|TELECINE|HD-TC|HDTC)\\b");
    private static final Pattern CAM = ci("\\b(CAMRIP|(?:NEW)?CAM|HD-?CAM(?:Rip)?|HQCAM)\\b");
    private static final Pattern WORKPRINT = ci("\\b(WORKPRINT|WP)\\b");
    private static final Pattern PDTV = ci("\\b(PDTV)\\b");
    private static final Pattern SDTV = ci("\\b(SDTV|SD[-_. ]TV)\\b");
    private static final String TV_TAGS = "(?:SATRip|DVBRip|DVB|DTVRip|DTV|DSRip|HDTVRip)";
    private static final String NAME_END = "(?:\\.[a-z0-9]{2,4})?$";
    private static final Pattern TVCAPTURE = ci("\\b" + TV_TAGS + "\\b(?!" + NAME_END + ")|(?<!-)\\b" + TV_TAGS + "(?=" + NAME_END + ")");
    private static final Pattern TVRIP = ci("\\b(TVRip)\\b");

    private static final Pattern REMUX = ci("(?:[_. \\[(]|\\d{4}p-|\\bHybrid-)(?:(?:BD|UHD)[-_. ]?)?Remux\\b|(?:(?:BD|UHD)[-_. ]?)?Remux[_. ]\\d{4}p");
    private static final Pattern BDISK = ci("\\b(COMPLETE|ISO|BDISO|BDMux|BDMV|BD25|BD50|BD66|BD100|BD[-_. ]?(?:25|50|66|100)|BR[-_. ]?DISK|Full[-_. ]?Blu[-_. ]?ray|3D[-_. ]?BD)\\b");
    private static final Pattern DISC_CODEC = ci("\\b(AVC|HEVC|VC[-_. ]?1|MVC|MPEG[-_. ]?2)\\b");
    private static final Pattern BRDISK_EXCL = ci("\\b((?<!HD[._ -]|HD)DVD|BDRip|720p|MKV|XviD|WMV|d3g|(BD)?REMUX|[xh][-_. ]?26[45])\\b");
    private static final Pattern BRDISK_HARD_EXCL = ci("\\b((?<!HD[._ -]|HD)DVD|BDRip|720p|MKV|XviD|WMV|d3g|(BD)?REMUX)\\b");
    private static final Pattern BR_SOURCE = ci("(?:blu[-_. ]?ray|hd[-_. ]?dvd)");
    private static final Pattern RAWHD = ci("\\b(RawHD|Raw[-_. ]HD|MPEG[-_. ]?2)\\b");
    private static final Pattern HIGHDEF_PDTV = ci("hr[-_. ]ws");
    private static final Pattern ANIME_WEB = ci("\\[WEB\\]|[\\[(]WEB[ .]");
    private static final Pattern TRAILING_WEB = Pattern.compile("[. ]WEB$");
    private static final Pattern BARE_X264 = Pattern.compile("\\bx264\\b");
    private static final Pattern XVID_HD = Pattern.compile("\\bxvidhd\\b");
    private static final Pattern HDTV_TOKEN = Pattern.compile("\\bhdtv\\b");
    private static final Pattern VHSRIP = Pattern.compile("\\bvhs-?rip\\b");
    private static final Pattern SVCD = Pattern.compile("\\bsvcd\\b");
    private static final Pattern VCD = Pattern.compile("\\bvcd\\b");
    private static final Pattern EXT = ci("\\.([a-z0-9-]+)$");

    private static final Pattern PROPER = ci("\\b(proper)\\b");
    private static final Pattern REAL = Pattern.compile("\\bREAL\\b");
    private static final Pattern REPACK = ci("\\b(repack\\d?|rerip\\d?)\\b");
    private static final Pattern VERSION = ci("\\d[-._ ]?v(\\d)[-._ ]|\\bv(\\d)\\b(?!.*\\b(?:19|20)\\d{2}\\b)|\\[v(\\d)\\]|repack(\\d)|rerip(\\d)");

    private static final Pattern R2160 = ci("2160p|3840x2160|4096x2160|4k[-_. ](?:UHD|HEVC|BD|H\\.?265)|(?:UHD|HEVC|BD|H\\.?265)[-_. ]4k|COMPLETE.UHD|UHD.COMPLETE");
    private static final Pattern R1080 = ci("(1080(i|p)|1920x1080|1440p|4kto1080p)(10bit)?");
    private static final Pattern R720 = ci("(720(i|p)|1280x720|960p)(10bit)?");
    private static final Pattern R576 = ci("576(i|p)");
    private static final Pattern R540 = ci("540(i|p)");
    private static final Pattern R480 = ci("480(i|p)|640x480|848x480");
    private static final Pattern R360 = ci("360p");
    private static final Pattern FHD = ci("\\bFHD\\b");
    private static final Pattern UHD4K = ci("\\b4k\\b");

    private static final Pattern[] VIDEO = {
            ci("h[-_. ]?264"), ci("h[-_. ]?265"), ci("x265|HEVC"), ci("x264"), ci("XvidHD|X-?vid|divx"), ci("WMV"),
            ci("\\bAV1\\b"), ci("\\bVP9\\b"), ci("\\bAVC\\b")};
    private static final String[] VIDEO_NAME = {"h264", "h265", "x265", "x264", "xvid", "wmv", "av1", "vp9", "h264"};

    private static final Pattern[] AUDIO = {
            ci("\\bAtmos\\b"), ci("\\b(?:E-?AC-?3|DDP(?:\\d(?:[.\\s-]?\\d)?)?|DD\\+)\\b"), ci("\\bTrue-?HD\\b"),
            ci("\\b(?:Dolby-?Digital|Dolby|DD(?:\\d(?:[.\\s-]?\\d)?)?|AC-?3D?)\\b"), ci("\\b(?:DTS-?HD|DTS-?MA|DTS[-.: ]?X)\\b"),
            ci("\\bDTS\\b"), ci("\\bAAC(?=(?:\\d(?:[.\\s]?\\d)?)?(?:ch)?\\b)"), ci("\\bFLAC\\b"),
            ci("\\b(?:LAME(?:\\d)+-?(?:\\d)+|mp3)\\b"), ci("\\bmp2\\b"), ci("\\bLPCM\\b"), ci("\\bPCM\\b"), ci("\\bOpus\\b"), ci("\\bVorbis\\b")};
    private static final String[] AUDIO_NAME = {"Dolby Digital Plus", "Dolby Digital Plus", "Dolby TrueHD", "Dolby Digital", "DTS-HD",
            "DTS", "AAC", "FLAC", "MP3", "MP2", "LPCM", "PCM", "Opus", "Vorbis"};

    private static final Pattern CH71 = ci("(?<!\\d)7[\\W_][01]\\b");
    private static final Pattern CH51 = ci("(?<!\\d)((6[\\W]0(?:ch)?)(?=[^\\d]|$)|(5[\\W][01](?:ch)?)(?=[^\\d]|$)|5ch|6ch)\\b");
    private static final Pattern CH20 = ci("(?<!\\d)(2[\\W]0(?:ch)?)(?=[^\\d]|$)|\\bstereo\\b");
    private static final Pattern CH10 = ci("(?<!\\d)(1[\\W]0(?:ch)?)(?=[^\\d]|$)|\\b(?:mono|1ch)\\b");

    private static final Pattern HDR_DV = ci("\\b(DV|DoVi|Dolby[-_. ]?Vision)\\b");
    private static final Pattern HDR_PLUS = ci("\\bHDR10(?:\\+|Plus)");
    private static final Pattern HDR_10 = ci("\\bHDR10\\b");
    private static final Pattern HDR_ANY = ci("\\bHDR\\b");
    private static final Pattern HLG = ci("\\bHLG\\b");

    private static final Set<String> SD_EXT = new java.util.HashSet<>(java.util.Arrays.asList(
            "m4v", "3gp", "nsv", "ty", "strm", "rm", "rmvb", "m3u", "ifo", "mov", "qt", "divx", "xvid", "bivx", "nrg", "pva",
            "wmv", "asf", "asx", "ogm", "ogv", "m2v", "avi", "bin", "dat", "dvr-ms", "mpg", "mpeg", "mp4", "avc", "vp3",
            "svq3", "nuv", "viv", "dv", "fli", "flv", "wpl", "ts", "wtv"));

    // ---- parsing ----

    /** Reads a release name or file name. Never returns null; fields are empty / UNKNOWN / 0 when nothing is found. */
    public static ReleaseQuality parse(String name) {
        String title = name == null ? "" : name.trim();
        String norm = title.replace('_', ' ').replace('[', ' ').replace(']', ' ').trim().toLowerCase(Locale.ROOT);

        int version = 1;
        boolean repack = false;
        if (PROPER.matcher(norm).find()) version = 2;
        Matcher vm = VERSION.matcher(norm);
        int explicit = -1;
        if (vm.find()) {
            for (int i = 1; i <= vm.groupCount(); i++) {
                if (vm.group(i) != null) { explicit = Integer.parseInt(vm.group(i)); break; }
            }
            if (explicit > 0) version = explicit;
        }
        if (PROPER.matcher(norm).find() || REPACK.matcher(norm).find()) {
            version = explicit > 0 ? explicit + 1 : 2;
            repack = REPACK.matcher(norm).find();
        }

        int parsedRes = resolutionFromTitle(norm);
        String codec = videoCodec(title);
        Set<String> g = sourceGroups(norm);
        if (TRAILING_WEB.matcher(title).find()) g.add("webdl");
        if (g.isEmpty() && ANIME_WEB.matcher(title).find()) g.add("webdl");
        Modifier mod = modifier(norm, g);

        Source src = null;
        int res = parsedRes;
        boolean xvid = "xvid".equals(codec);
        if (g.contains("bluray")) {
            src = Source.BLURAY;
            res = xvid ? 480 : blurayResolution(mod, parsedRes);
        } else if (g.contains("webdl") || g.contains("webrip")) {
            src = g.contains("webrip") ? Source.WEBRIP : Source.WEBDL;
            res = parsedRes > 0 ? parsedRes : (title.contains("[WEBDL]") || ANIME_WEB.matcher(title).find() ? 720 : 480);
        } else if (g.contains("hdtv")) {
            src = Source.TV;
            res = parsedRes > 0 ? parsedRes : (title.contains("[HDTV]") || !HDTV_TOKEN.matcher(norm).find() ? 720 : 480);
        } else if (g.contains("pdtv") || g.contains("sdtv") || g.contains("dsr") || g.contains("tvrip") || tvCaptureOnly(g)) {
            src = Source.TV;
            res = parsedRes > 0 ? parsedRes : (HIGHDEF_PDTV.matcher(norm).find() ? 720 : 480);
        } else if (g.contains("bdrip") || g.contains("brrip")) {
            src = Source.BLURAY;
            res = xvid ? 480 : (parsedRes > 0 ? parsedRes : 480);
        } else if (g.contains("workprint")) {
            src = Source.WORKPRINT;
        } else if (g.contains("cam")) {
            src = Source.CAM;
        } else if (g.contains("ts")) {
            src = Source.TELESYNC;
        } else if (g.contains("tc")) {
            src = Source.TELECINE;
        } else if (mod == Modifier.NONE && (parsedRes == 2160 || parsedRes == 1080 || parsedRes == 720)) {
            src = Source.WEBDL;
        } else if (mod == Modifier.NONE && defaultSource(g) == Source.UNKNOWN && BARE_X264.matcher(norm).find()) {
            src = Source.TV;
            res = parsedRes > 0 ? parsedRes : 480;
        }

        if (src == null) src = defaultSource(g, mod, title);
        if (res == 0) res = defaultResolution(norm, title, g, mod, codec);
        if (mod == Modifier.REMUX && parsedRes > 0 && parsedRes != 1080 && parsedRes != 2160) mod = Modifier.NONE;
        if (mod == Modifier.REMUX || mod == Modifier.BRDISK) src = Source.BLURAY;
        if (mod == Modifier.RAWHD) src = Source.TV;

        return new ReleaseQuality(src, res, mod, codec, audio(title), channels(title), hdr(title), version, repack);
    }

    private static int resolutionFromTitle(String t) {
        if (R2160.matcher(t).find()) return 2160;
        if (R1080.matcher(t).find()) return 1080;
        if (R720.matcher(t).find()) return 720;
        if (R576.matcher(t).find()) return 576;
        if (R540.matcher(t).find()) return 540;
        if (R480.matcher(t).find()) return 480;
        if (R360.matcher(t).find()) return 360;
        if (FHD.matcher(t).find()) return 1080;
        if (UHD4K.matcher(t).find()) return 2160;
        return 0;
    }

    private static String videoCodec(String t) {
        for (int i = 0; i < VIDEO.length; i++) if (VIDEO[i].matcher(t).find()) return VIDEO_NAME[i];
        return "";
    }

    private static String audio(String t) {
        boolean atmos = AUDIO[0].matcher(t).find();
        for (int i = 1; i < AUDIO.length; i++) {
            if (AUDIO[i].matcher(t).find()) return AUDIO_NAME[i] + (atmos ? " Atmos" : "");
        }
        return atmos ? "Dolby Atmos" : "";
    }

    private static String channels(String t) {
        if (CH71.matcher(t).find()) return "7.1";
        if (CH51.matcher(t).find()) return "5.1";
        if (CH20.matcher(t).find()) return "stereo";
        if (CH10.matcher(t).find()) return "mono";
        return "";
    }

    private static String hdr(String t) {
        StringBuilder sb = new StringBuilder();
        if (HDR_DV.matcher(t).find()) sb.append("Dolby Vision");
        String h = HDR_PLUS.matcher(t).find() ? "HDR10+" : HDR_10.matcher(t).find() ? "HDR10" : HDR_ANY.matcher(t).find() ? "HDR" : HLG.matcher(t).find() ? "HLG" : "";
        if (!h.isEmpty()) sb.append(sb.length() > 0 ? " " : "").append(h);
        return sb.toString();
    }

    private static Set<String> sourceGroups(String n) {
        Set<String> g = new java.util.LinkedHashSet<>();
        if (BLURAY.matcher(n).find()) g.add("bluray");
        if (WEBDL.matcher(n).find()) g.add("webdl");
        if (WEBRIP.matcher(n).find()) g.add("webrip");
        if (HDTV.matcher(n).find()) g.add("hdtv");
        if (BDRIP.matcher(n).find()) g.add("bdrip");
        if (BRRIP.matcher(n).find()) g.add("brrip");
        if (SCR.matcher(n).find()) g.add("scr");
        if (DVDR.matcher(n).find()) g.add("dvdr");
        if (DVD.matcher(n).find()) g.add("dvd");
        if (DSR.matcher(n).find()) g.add("dsr");
        if (PPV.matcher(n).find()) g.add("ppv");
        if (TS.matcher(n).find()) g.add("ts");
        if (TC.matcher(n).find()) g.add("tc");
        if (CAM.matcher(n).find()) g.add("cam");
        if (WORKPRINT.matcher(n).find()) g.add("workprint");
        if (PDTV.matcher(n).find()) g.add("pdtv");
        if (SDTV.matcher(n).find()) g.add("sdtv");
        if (TVCAPTURE.matcher(n).find()) g.add("tvcapture");
        if (TVRIP.matcher(n).find()) g.add("tvrip");
        return g;
    }

    /** DTV / DVB tags count as TV only when nothing names a disc or web source. */
    private static boolean tvCaptureOnly(Set<String> g) {
        return g.contains("tvcapture") && !g.contains("bluray") && !g.contains("bdrip") && !g.contains("brrip")
                && !g.contains("webdl") && !g.contains("webrip") && !g.contains("dvd") && !g.contains("dvdr");
    }

    private static Modifier modifier(String n, Set<String> g) {
        if (isBrDisk(n, g)) return Modifier.BRDISK;
        if (n.contains("remux") && REMUX.matcher(n).find() && !g.contains("webdl") && !g.contains("hdtv")) return Modifier.REMUX;
        if (RAWHD.matcher(n).find()) return Modifier.RAWHD;
        return Modifier.NONE;
    }

    private static boolean isBrDisk(String n, Set<String> g) {
        if (!g.contains("bluray") || BRDISK_HARD_EXCL.matcher(n).find()) return false;
        if (BDISK.matcher(n).find()) return true;
        if (BRDISK_EXCL.matcher(n).find()) return false;
        return BR_SOURCE.matcher(n).find() && DISC_CODEC.matcher(n).find();
    }

    private static int blurayResolution(Modifier mod, int parsed) {
        if (mod == Modifier.BRDISK) return 1080;
        if (parsed > 0) return parsed;
        return mod == Modifier.REMUX ? 2160 : 720;
    }

    private static Source defaultSource(Set<String> g) {
        if (g.contains("dvdr") || (g.contains("dvd") && !g.contains("scr"))) return Source.DVD;
        if (g.contains("ppv")) return Source.PPV;
        if (g.contains("scr")) return Source.SCREENER;
        return Source.UNKNOWN;
    }

    /** No source in the name: DVD / screener / PPV, else a guess from the file extension (.mkv is WEB-DL like Radarr). */
    private static Source defaultSource(Set<String> g, Modifier mod, String title) {
        Source s = defaultSource(g);
        if (s != Source.UNKNOWN) return s;
        Matcher m = EXT.matcher(title);
        String ext = m.find() ? m.group(1).toLowerCase(Locale.ROOT) : "";
        switch (ext) {
            case "mkv": case "mk3d": return Source.WEBDL;
            case "m2ts": return Source.BLURAY;
            case "img": case "iso": case "vob": return Source.DVD;
            default: return SD_EXT.contains(ext) ? Source.TV : Source.UNKNOWN;
        }
    }

    private static int defaultResolution(String norm, String title, Set<String> g, Modifier mod, String codec) {
        if (mod == Modifier.RAWHD) return 1080;
        if (SVCD.matcher(norm).find()) return 480;
        if (VCD.matcher(norm).find()) return 360;
        Matcher m = EXT.matcher(title);
        String ext = m.find() ? m.group(1).toLowerCase(Locale.ROOT) : "";
        if (ext.equals("mkv") || ext.equals("mk3d") || ext.equals("m2ts")) return 720;
        if (SD_EXT.contains(ext)) return 480;
        if (g.contains("dvd") || g.contains("dvdr") || g.contains("scr") || VHSRIP.matcher(norm).find()) return 480;
        return "xvid".equals(codec) && !XVID_HD.matcher(norm).find() ? 480 : 0;
    }
}
