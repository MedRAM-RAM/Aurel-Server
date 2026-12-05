package com.jellyarr.app.services;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the title, year, season and episode in a release or file name, the way Radarr and Sonarr do.
 *
 * Java port of the title and season parsers of scttcper/video-filename-parser (MIT, Copyright (c) Scott Cooper), which
 * follows Radarr's and Sonarr's parsers. The regexes live in {@link ReleasePatterns} (generated from that project).
 * Left out: the German tracker heuristics, anime CRC-hash title patterns, and the episode-title "remainder".
 */
final class ReleaseTitleParser {

    private ReleaseTitleParser() {}

    /** What a season / episode pattern found. */
    static final class Season {
        String seriesName = "";
        final List<Integer> seasons = new ArrayList<>();
        final List<Integer> episodes = new ArrayList<>();
        boolean fullSeason;
        boolean multiSeason;
        boolean partial;
        boolean absolute;
        int airYear, airMonth, airDay;

        boolean hasAirDate() {
            return airYear > 0;
        }
    }

    // ---- cleanup ----

    private static Pattern ci(String re) {
        return Pattern.compile(re, Pattern.CASE_INSENSITIVE);
    }

    private static final String DOMAIN = "(?:www\\.)?[-a-z0-9-]{1,256}\\.(?<!Naruto-Kun\\.)(?:[a-z]{2,6}\\.[a-z]{2,6}|xn--[a-z0-9-]{4,59}|[a-z]{2,63})\\b";
    private static final Pattern SITE_PREFIX = ci("^(?:(?:\\[|\\()[ \\t]{0,32})?" + DOMAIN + "(?:[ \\t]{0,32}(?:\\]|\\))|[ -]{2,})[ -]{0,64}");
    private static final Pattern SITE_POSTFIX = ci("(?:\\[[ \\t]{0,32}" + DOMAIN + "[ \\t]{0,32}\\]|[ -]{2,}" + DOMAIN + ")$");
    private static final Pattern TORRENT_SUFFIX = ci("\\[(?:ettv|rartv|rarbg|cttv|publichd)\\]$");
    private static final Pattern TORRENT_PREFIX = ci("^\\[(?:REQ)\\]");
    private static final Pattern RES_CODEC = ci("\\s*(?:480[ip]|576[ip]|720[ip]|1080[ip]|2160[ip]|HVEC|[xh][\\W_]?26[45]|DD\\W?5\\W1|[<>?*:|]|848x480|1280x720|1920x1080)((8|10)b(it))?");
    private static final String COMMON_SOURCE = "\\b(Bluray|(dvdr?|BD)rip|HDTV|HDRip|TS|R5|SCR|(WEB|DVD).?SCREENER|DiVX|xvid|web-?dl)\\b";
    private static final Pattern COMMON_SOURCE_G = ci(COMMON_SOURCE);
    private static final Pattern WEBRIP = ci("\\bWEBRip\\b");
    private static final Pattern WEB_BEFORE_CODEC = Pattern.compile("\\bWEB(?=[-_. ](?:[xXhH][-_. ]?26[45]|HEVC|AVC)\\b)");
    private static final Pattern CAM_BEFORE_CODEC = ci("\\b(?:CAM|(?:(?:DVD|WEB)[-_. ]?)?SCREENER)(?=[-_. ](?:[xh][-_. ]?26[45]|HEVC|AVC|XviD|DivX|AAC|E?-?AC-?3|DDP?[-_. ]?\\d|DTS|MP3|FLAC)\\b)");
    private static final String CODEC = "h[-_. ]?264|h[-_. ]?265|x265|HEVC|x264|XvidHD|X-?vid|divx|WMV|DVDR\\b|\\bAV1\\b|\\bVP9\\b|\\bAVC\\b";
    private static final Pattern CODEC_G = ci(CODEC);

    static String simplifyTitle(String t) {
        t = WEBRIP.matcher(t).replaceFirst("");
        t = WEB_BEFORE_CODEC.matcher(t).replaceFirst("");
        t = CAM_BEFORE_CODEC.matcher(t).replaceFirst("");
        t = RES_CODEC.matcher(t).replaceFirst("");
        t = SITE_PREFIX.matcher(t).replaceFirst("");
        t = SITE_POSTFIX.matcher(t).replaceFirst("");
        t = TORRENT_PREFIX.matcher(t).replaceFirst("");
        t = TORRENT_SUFFIX.matcher(t).replaceFirst("");
        t = COMMON_SOURCE_G.matcher(t).replaceAll("");
        t = ReleaseQuality.WEBDL.matcher(t).replaceFirst("");
        t = CODEC_G.matcher(t).replaceAll("");
        return t.trim();
    }

    private static final String[] LANGUAGES = {
            "English", "French", "German", "Italian", "Spanish", "Russian", "Japanese", "Korean", "Chinese", "Hindi", "Polish",
            "Dutch", "Swedish", "Danish", "Norwegian", "Finnish", "Portuguese", "Turkish", "Hungarian", "Czech", "Greek",
            "Ukrainian", "Arabic", "Hebrew", "Thai", "Vietnamese", "Romanian", "Bulgarian", "Flemish", "Latvian", "Lithuanian",
            "Estonian", "Icelandic", "Persian", "Tamil", "Telugu", "Bengali", "Malay", "Indonesian", "Catalan", "Croatian",
            "Serbian", "Slovak", "Slovenian", "Mandarin", "Cantonese"};

    private static String languageAlternation(boolean upper) {
        StringBuilder sb = new StringBuilder();
        for (String l : LANGUAGES) {
            if (sb.length() > 0) sb.append('|');
            sb.append(upper ? l.toUpperCase(Locale.ROOT) : l);
        }
        return sb.toString();
    }

    private static final String EDITION_MARKER = "(?:(?:(?:Recut|Extended|Ultimate)[-_. ']*)?(?:(?:Director|Collector)[-_. ']*s?[-_. ']*(?:Cut|Edition|Version)|Theatrical|The[-_. ']*Uncut|DC|Ultimate|(?:Final|Rouge|Assembly|Imperial|Diamond|Signature|Hunter|Rekall|Special|Anniversary)(?=[-_. ']*(?:Cut|Edition|Version))|Extended|Despecialized|unrated|\\d{2,3}(?:th)?[-_. ']*Anniversary)(?:[-_. ']*(?:Cut|Edition|Version))?(?:[-_. ']*(?:Extended|Uncensored|Remastered|Unrated|Uncut|IMAX|Fan[-_. ']*Edit))?|(?:Uncensored|Remastered|Unrated|Uncut|Open[-_. ']?Matte|IMAX|Fan[-_. ']*Edit|Edition|Restored|[234]in1)){1,3}";
    private static final String TRAILING_LANG = "(?:" + languageAlternation(false) + "|TRUE.?FRENCH|videomann|SUBFRENCH|PLDUB|MULTI)";
    private static final Pattern EDITION_SUFFIX = ci("(?:^|(?<![-_. '(\\[])[-_. '(\\[]+)" + EDITION_MARKER + "(?:[-_. ']+" + TRAILING_LANG + ")*[-_. ')\\]]*$");
    private static final Pattern REQUEST_SUFFIX = ci("(?:^|(?<![-_. '])[-_. ']+)\\[[^\\[\\]\\r\\n]+\\][-_. ']*$");
    private static final Pattern LANG_MARKER_SUFFIX = ci("\\b(TRUE.?FRENCH|videomann|SUBFRENCH|PLDUB|MULTI)\\b[-_. ']*$");
    private static final Pattern LANG_NAME_SUFFIX = Pattern.compile("(?:^|(?<![-_. '])[-_. ']+)(?:" + languageAlternation(true) + ")[-_. ']*$");
    static final Pattern SCENE_FLAG_SUFFIX = ci("(?:^|(?<![-_. '])[-_. ']+)(?:PROPER|REPACK|RERIP|READ.NFO|INTERNAL|DIRFIX|NFOFIX|SUBBED)(?:[-_. ']+(?:PROPER|REPACK|RERIP|READ.NFO|INTERNAL|DIRFIX|NFOFIX|SUBBED))*[-_. ']*$");
    private static final Pattern[] TRAILING_META = {REQUEST_SUFFIX, LANG_MARKER_SUFFIX, LANG_NAME_SUFFIX, SCENE_FLAG_SUFFIX, EDITION_SUFFIX};
    private static final Pattern CONTENT = ci("[a-z0-9]");
    static final Pattern ARTICLE_ONLY = ci("^[-_. ']*(?:the|an?)[-_. ']*$");
    private static final Pattern LOWER = Pattern.compile("\\p{Ll}");

    static final Pattern SCENE_TAG = Pattern.compile("[-_. ](?:MULTi|MULTI|DUAL|HDR|HDR10|HDR10Plus|DV|HLG|COMPLETE|PROPER|REAL|REPACK|RERIP|READ[-_. ]NFO|iNTERNAL|INTERNAL|DiRFiX|DIRFIX|NFOFiX|NFOFIX|SUBBED|ANiME|ANIME|D\\d{2,3})(?=[-_. ]|$)");
    private static final Pattern RELEASE_TAG = Pattern.compile("[._ ](?:DUBBED|WS|FS|UNCUT|UNRATED|STV|LD|XXX|DOC|DOCU|DOKU|READNFO|[A-Za-z]{2,7}SUB(?:S|BED)?)(?=[-_. ]|$)");
    private static final Pattern LIMITED_TAG = Pattern.compile("[._ ]LIMITED(?=[-_. ]|$)");
    private static final String SOURCE_TAG_RE = "[._ ](?:PDTV|[SH]D[._ ]?TV|HDTVRip|DSR|DSRip|TVRip|SATRip|DVBRip|DVB|DTVRip|DTV|DVTV|VHSRip|DVDRip|DVDR|DVD[59]|DVDSCR|(?:(?:DVD|WEB)[._ ]?)?SCREENER|SVCD|VCD|BDRip|BRRip|HDRip|CAM(?=[-._ ](?:XviD|DivX|[xh][._ ]?26[45]|HEVC|AVC|AAC|E?-?AC-?3|DDP?[._ ]?\\d|DTS|MP3|FLAC)(?:[-_. ]|$)))(?=[-_. ]|$)";
    private static final Pattern SOURCE_TAG = ci(SOURCE_TAG_RE);
    static final Pattern UPPER_SOURCE_TAG = Pattern.compile("[._ ](?:PAL|NTSC|SECAM|TS|TC|CAM|R5|SCREENER)(?=[-_. ]|$)");
    private static final Pattern TECHNICAL_SOURCE_TAG = ci("^(?![._ ](?:SCREENER|CAM)(?:[-_. ]|$))" + SOURCE_TAG_RE);
    private static final Pattern RELEASE_BOUNDARY = ci("[-_. ']+(?:" + COMMON_SOURCE + "|" + ReleaseQuality.WEBDL.pattern() + "|" + CODEC + ")");

    private static int search(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? m.start() : -1;
    }

    private static String removeSuffix(String title, Pattern suffix) {
        String cleaned = suffix.matcher(title).replaceFirst("");
        return CONTENT.matcher(cleaned).find() && !ARTICLE_ONLY.matcher(cleaned).matches() ? cleaned : title;
    }

    private static String trimTrailingMetadata(String title) {
        String t = title.trim();
        boolean removed = true;
        while (removed) {
            removed = false;
            for (Pattern p : TRAILING_META) {
                String c = removeSuffix(t, p).trim();
                if (!c.equals(t)) {
                    t = c;
                    removed = true;
                    break;
                }
            }
        }
        return t;
    }

    private static String truncateAtMetadata(String title) {
        int sceneTag = search(SCENE_TAG, title);
        int a = search(RELEASE_BOUNDARY, title);
        int b = LOWER.matcher(title.substring(0, Math.max(sceneTag, 0))).find() ? sceneTag : -1;
        int pos = -1;
        if (a > 0) pos = a;
        if (b > 0 && (pos < 0 || b < pos)) pos = b;
        return pos > 0 ? title.substring(0, pos) : title;
    }

    private static String cut(String s, String gap) {
        int i = s.indexOf(gap);
        return i < 0 ? s : s.substring(0, i);
    }

    /** The cleaned title, or null when there is nothing to clean. */
    static String releaseTitleCleaner(String title) {
        if (title == null || title.isEmpty() || title.equals("(")) return null;
        String t = title.replace('_', ' ');
        t = truncateAtMetadata(t).trim();
        t = cut(t, "  ");
        t = cut(t, "..");
        t = trimTrailingMetadata(t).trim();
        return formatDottedSegments(t);
    }

    private static boolean isDigitStr(String s) {
        return s.length() > 0 && s.charAt(0) >= '0' && s.charAt(0) <= '9';
    }

    /** Radarr's rule: single letters keep their dot (S.H.I.E.L.D.), the rest of the dots become spaces. */
    private static String formatDottedSegments(String title) {
        String[] seg = title.split("\\.", -1);
        StringBuilder out = new StringBuilder();
        boolean prevAcronym = false;
        for (int i = 0; i < seg.length; i++) {
            String s = seg[i];
            String next = i + 1 < seg.length ? seg[i + 1] : "";
            boolean isLetter = s.length() == 1 && !isDigitStr(s);
            boolean isArticle = s.equalsIgnoreCase("a");
            boolean isWord = s.equals("I") || !s.equals(s.toUpperCase(Locale.ROOT));
            boolean nextIsLetter = next.length() == 1 && !isDigitStr(next);
            if (isLetter && !isArticle && (!isWord || prevAcronym || nextIsLetter) && (prevAcronym || i < seg.length - 1)
                    && (prevAcronym || next.length() != 1 || !isDigitStr(next))) {
                out.append(s).append('.');
                prevAcronym = true;
                continue;
            }
            if ((isArticle && (prevAcronym || next.length() == 1)) || s.equalsIgnoreCase("dr")) {
                out.append(s).append('.');
                prevAcronym = true;
                continue;
            }
            if (prevAcronym) {
                out.append(' ');
                prevAcronym = false;
            }
            out.append(s).append(' ');
        }
        return out.toString().replaceAll(" {2,}", " ").trim();
    }

    // ---- title boundaries ----

    private static final Pattern CAPITALIZED = Pattern.compile("^\\p{Lu}\\p{Ll}+$");
    private static final Pattern TRAILING_LANGUAGE = ci("[-_. ](?:TRUE[-_. ]?)?(" + languageAlternation(false) + ")[-_. ]*$");
    private static final Set<String> LANGUAGE_SET = new HashSet<>();
    static {
        for (String l : LANGUAGES) LANGUAGE_SET.add(l.toLowerCase(Locale.ROOT));
    }

    private static int firstResolution(String t) {
        int best = -1;
        Pattern[] ps = {ReleaseQuality.R2160, ReleaseQuality.R1080, ReleaseQuality.R720, ReleaseQuality.R576, ReleaseQuality.R540,
                ReleaseQuality.R480, ReleaseQuality.R360, ReleaseQuality.FHD, ReleaseQuality.UHD4K};
        for (Pattern p : ps) {
            Matcher m = p.matcher(t);
            if (m.find() && (best < 0 || m.start() < best)) best = m.start();
        }
        return best;
    }

    private static int firstOf(Pattern[] list, String t) {
        for (Pattern p : list) {
            Matcher m = p.matcher(t);
            if (m.find()) return m.start();
        }
        return -1;
    }

    private static int searchAfterLowerCase(String title, Pattern p) {
        Matcher m = p.matcher(title);
        while (m.find()) {
            if (LOWER.matcher(title.substring(0, m.start())).find()) return m.start();
        }
        return -1;
    }

    /** Where the title ends and the release tags start, or -1 when it cannot tell. */
    static int firstTitleBoundary(String title) {
        Pattern[] chans = {ReleaseQuality.CH71, ReleaseQuality.CH51, ReleaseQuality.CH20, ReleaseQuality.CH10};
        int[] positions = {firstResolution(title), firstOf(ReleaseQuality.AUDIO, title), firstOf(chans, title), firstOf(ReleaseQuality.VIDEO, title)};
        int[] wordTags = {search(SCENE_TAG, title), search(RELEASE_TAG, title), search(SOURCE_TAG, title), search(UPPER_SOURCE_TAG, title),
                searchAfterLowerCase(title, LIMITED_TAG)};
        int first = Integer.MAX_VALUE;
        for (int p : positions) if (p > 0 && p < first) first = p;
        for (int p : wordTags) if (p > 0 && p < first) first = p;
        if (first == Integer.MAX_VALUE) return -1;

        boolean isWordTag = false, isHard = false;
        for (int p : wordTags) if (p == first) isWordTag = true;
        for (int p : positions) if (p == first) isHard = true;
        if (isWordTag && !isHard && !TECHNICAL_SOURCE_TAG.matcher(title.substring(first)).find()
                && ARTICLE_ONLY.matcher(title.substring(0, first)).matches()) {
            // a tag that is also a word never leaves a lone article as the title: The.Screener.Gets.Away.PDTV
            int wordStart = first + 1;
            int end = wordStart;
            while (end < title.length() && "-_. ".indexOf(title.charAt(end)) < 0) end++;
            if (end <= wordStart) return -1;
            StringBuilder sb = new StringBuilder(title);
            for (int i = wordStart; i < end; i++) sb.setCharAt(i, 'x');
            return firstTitleBoundary(sb.toString());
        }

        int pos = first;
        // a scene-spelled language right before the first tag is the release language: Movie.iTALiAN.MULTi.2160p
        for (int stripped = 0; stripped < 4; stripped++) {
            Matcher m = TRAILING_LANGUAGE.matcher(title.substring(0, pos));
            if (!m.find() || m.start() == 0) break;
            String word = m.group(1);
            if (!LANGUAGE_SET.contains(word.toLowerCase(Locale.ROOT)) || CAPITALIZED.matcher(word).matches()) break;
            pos = m.start();
        }
        return pos;
    }

    // ---- movie title and year ----

    private static final Set<String> EXT = new HashSet<>(Arrays.asList(
            "mkv", "mp4", "avi", "mov", "m4v", "webm", "wmv", "flv", "mpg", "mpeg", "ts", "m2ts", "mk3d", "iso", "vob", "img", "ogv",
            "3gp", "divx", "xvid", "srt", "ass", "sub"));

    static String removeFileExtension(String t) {
        int dot = t.lastIndexOf('.');
        if (dot > 0 && t.length() - dot <= 6 && EXT.contains(t.substring(dot + 1).toLowerCase(Locale.ROOT))) return t.substring(0, dot);
        return t;
    }

    private static final Pattern REQUEST_PREFIX = Pattern.compile("^(?:\\[[^\\]\\r\\n]+\\][-_. ]*)+");
    private static final Pattern AKA = ci(" +A\\.K\\.A\\. +");
    private static final Pattern EMPTY_BRACKETS = Pattern.compile("[-_. ]*(?:\\[[-_. ]*\\]|\\([-_. ]*\\))");
    private static final Pattern LETTER = Pattern.compile("\\p{L}");
    private static final Pattern UNCLOSED_BRACKET = Pattern.compile("[-_. ]*[\\[(][^\\])]*$");
    private static final Pattern FIRST_TAG = Pattern.compile("(?<=[^\\s\\[\\]])[-_. ]*\\[");
    private static final Pattern GROUP_SUFFIX = ci("-([a-z0-9]+)$");
    private static final NamedRegex YEAR_FIRST = NamedRegex.compile("^[(\\[](?<year>(?:19|20)\\d{2})[)\\]][-_. ]+(?<title>[^\\r\\n]+)$");
    private static final NamedRegex COMMON_RELEASE = NamedRegex.compile("^(?<title>(?![(\\[])[^\\r\\n]+?)[-_. ](?<year>(?:1[89]|20)\\d{2})(?=[-_. ](?:2160p|1080p|720p|576p|540p|480p|UHD|Blu-?Ray|Bluray|WEB[-_. ]?DL|WEBRip|HDRip|HDTV|DVDRip|BDRip|BRRip)\\b)");

    private static final List<NamedRegex[]> MOVIE_PATTERNS = new ArrayList<>(); // {guard-or-null, regex}
    private static final List<String> MOVIE_NAMES = new ArrayList<>();
    private static final List<NamedRegex> SEASON_PATTERNS = new ArrayList<>();
    private static final List<String[]> SEASON_META = new ArrayList<>();
    static {
        for (String[] row : ReleasePatterns.MOVIE) {
            NamedRegex rx = NamedRegex.compile(row[2]);
            if (rx == null) continue;
            MOVIE_PATTERNS.add(new NamedRegex[]{row[1].isEmpty() ? null : NamedRegex.compile(row[1]), rx});
            MOVIE_NAMES.add(row[0]);
        }
        for (String[] row : ReleasePatterns.SEASON) {
            NamedRegex rx = NamedRegex.compile(row[2]);
            if (rx == null) continue;
            SEASON_PATTERNS.add(rx);
            SEASON_META.add(row);
        }
    }

    private static String removeRequestInfo(String title) {
        String without = REQUEST_PREFIX.matcher(title).replaceFirst("");
        return LETTER.matcher(without).find() ? without : title;
    }

    private static String cleanMovieTitle(String title) {
        String t = removeRequestInfo(title);
        t = EMPTY_BRACKETS.matcher(t).replaceAll(" ").trim();
        t = AKA.matcher(t).replaceAll(" AKA ");
        return releaseTitleCleaner(t);
    }

    /** {title, year}; year is "" when the name has none. Never null. */
    static String[] parseTitleAndYear(String title) {
        if (COMMON_RELEASE != null && !SITE_PREFIX.matcher(title).find()) {
            Matcher m = COMMON_RELEASE.matcher(title);
            if (m.find()) {
                String clean = cleanMovieTitle(COMMON_RELEASE.get(m, "title") == null ? "" : COMMON_RELEASE.get(m, "title"));
                if (clean != null) return new String[]{clean, COMMON_RELEASE.get(m, "year") == null ? "" : COMMON_RELEASE.get(m, "year")};
            }
        }
        String simple = simplifyTitle(title);
        String groupless = GROUP_SUFFIX.matcher(simple).replaceFirst("");
        for (int i = 0; i < MOVIE_PATTERNS.size(); i++) {
            NamedRegex guard = MOVIE_PATTERNS.get(i)[0];
            NamedRegex rx = MOVIE_PATTERNS.get(i)[1];
            if (guard != null && !guard.matcher(groupless).find()) continue;
            Matcher m = rx.matcher(groupless);
            if (!m.find()) continue;
            String t = rx.get(m, "title");
            if (MOVIE_NAMES.get(i).equals("edition-before-year") && ARTICLE_ONLY.matcher(t == null ? "" : t).matches()) continue;
            String clean = cleanMovieTitle(t == null ? "" : t);
            if (clean == null || (rx.get(m, "subgroup") != null && !LETTER.matcher(clean).find())) continue;
            String y = rx.get(m, "year");
            return new String[]{clean, y != null && y.matches("\\d{4}") ? y : ""};
        }
        if (YEAR_FIRST != null) {
            Matcher m = YEAR_FIRST.matcher(removeFileExtension(simple));
            if (m.find()) {
                String clean = cleanMovieTitle(YEAR_FIRST.get(m, "title") == null ? "" : YEAR_FIRST.get(m, "title"));
                if (clean != null && !clean.isEmpty()) return new String[]{clean, YEAR_FIRST.get(m, "year") == null ? "" : YEAR_FIRST.get(m, "year")};
            }
        }
        int pos = firstTitleBoundary(title);
        if (pos > 0) {
            String clean = cleanMovieTitle(UNCLOSED_BRACKET.matcher(title.substring(0, pos)).replaceFirst(""));
            return new String[]{clean == null ? "" : clean, ""};
        }
        String bare = removeRequestInfo(removeFileExtension(title.trim()).trim());
        int tag = search(FIRST_TAG, bare);
        String untagged = tag > 0 ? bare.substring(0, tag) : bare;
        String clean = cleanMovieTitle(untagged);
        return new String[]{clean == null || clean.isEmpty() ? bare : clean, ""};
    }

    // ---- season / episode ----

    private static final Pattern SEASON_SIMPLE = ci("(?:(?:480|540|576|720|1080|1440|2160)[ip]|(?<![a-z\\d])[248]k(?![a-z\\d])|(?<![a-f\\d])(?:8|10)[ -]?(?:b(?![a-z\\d])|bits?))\\s*?");
    private static final Pattern[] REJECTED = {
            ci("^[0-9a-zA-Z]{32}"), ci("^[a-z0-9]{24}$"), Pattern.compile("^[A-Z]{11}\\d{3}$"), Pattern.compile("^[a-z]{12}\\d{3}$"),
            ci("^Backup_\\d{5,}S\\d{2}-\\d{2}$"), ci("^123$"), ci("^abc$"), ci("^abc[-_. ]xyz"), ci("^b00bs$"), Pattern.compile("^\\d{6}_\\d{2}$")};
    private static final NamedRegex SIX_DIGIT_DATE = NamedRegex.compile("(?<=[_.-])(?<airdate>(?<!\\d)(?<airyear>[1-9]\\d{1})(?<airmonth>[0-1][0-9])(?<airday>[0-3][0-9]))(?=[_.-])");
    private static final Pattern REQUEST_INFO = Pattern.compile("^(?:\\[[^\\]\\r\\n]+\\])+");
    private static final Pattern EDGE_SEP = Pattern.compile("^[\\s-]+|[\\s-]+$");
    private static final String[] NUMBER_WORDS = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"};

    private static String normalizeSixDigitDate(String title, String simple) {
        if (SIX_DIGIT_DATE == null) return simple;
        Matcher m = SIX_DIGIT_DATE.matcher(title);
        if (!m.find()) return simple;
        String month = SIX_DIGIT_DATE.get(m, "airmonth"), day = SIX_DIGIT_DATE.get(m, "airday");
        if ("00".equals(month) && "00".equals(day)) return simple;
        String fixed = "20" + SIX_DIGIT_DATE.get(m, "airyear") + "." + month + "." + day;
        return simple.replace(SIX_DIGIT_DATE.get(m, "airdate"), fixed);
    }

    /**
     * Reads season and episode numbers. {@code allowLoose} lets in the patterns that also fire on ordinary text
     * (a bare "101", an anime "- 05"); use it only when something else says this is a series.
     */
    static Season parseSeason(String title, boolean allowLoose) {
        for (Pattern p : REJECTED) if (p.matcher(title).find()) return null;
        String simple = normalizeSixDigitDate(title, SEASON_SIMPLE.matcher(simplifyTitle(title)).replaceAll(""));
        for (int i = 0; i < SEASON_PATTERNS.size(); i++) {
            String[] meta = SEASON_META.get(i);
            if (!allowLoose && "1".equals(meta[3])) continue;
            NamedRegex rx = SEASON_PATTERNS.get(i);
            Matcher m = rx.matcher(simple);
            if (!m.find()) continue;
            Season s = build(meta[0], rx, m);
            if (s == null) {
                if (meta[0].equals("air")) return null;
                continue;
            }
            return s;
        }
        return null;
    }

    private static Season build(String kind, NamedRegex rx, Matcher m) {
        Season s = new Season();
        String t = rx.get(m, "title");
        if (t != null) {
            // S.W.A.T. keeps its dots, other dotted names get spaces
            boolean acronym = t.indexOf('_') < 0 && t.matches(".*\\b[A-Za-z]\\.[A-Za-z]\\..*");
            String spaced = acronym ? formatDottedSegments(t) : t.replace('.', ' ');
            s.seriesName = EDGE_SEP.matcher(REQUEST_INFO.matcher(spaced.replace('_', ' ')).replaceFirst("")).replaceAll("");
        }
        switch (kind) {
            case "air": return air(s, rx, m);
            case "pack": return pack(s, rx, m);
            case "part": return part(s, rx, m);
            case "abs": return abs(s, rx, m);
            default: return seasonEpisode(s, rx, m);
        }
    }

    private static int num(String v) {
        for (int i = 0; i < NUMBER_WORDS.length; i++) if (NUMBER_WORDS[i].equalsIgnoreCase(v)) return i;
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void seasonNumbers(Season s, NamedRegex rx, Matcher m) {
        String a = rx.get(m, "season"), b = rx.get(m, "season1");
        if (a != null) s.seasons.add(num(a));
        if (b != null) s.seasons.add(num(b));
        if (s.seasons.size() > 1) {
            int first = s.seasons.get(0), last = s.seasons.get(s.seasons.size() - 1);
            if (last >= first && last - first < 200) {
                s.seasons.clear();
                for (int i = first; i <= last; i++) s.seasons.add(i);
            }
            s.multiSeason = s.seasons.size() > 1;
        }
    }

    private static boolean episodeNumbers(Season s, NamedRegex rx, Matcher m) {
        String a = rx.get(m, "episode"), b = rx.get(m, "episode1");
        if (a == null && b == null) return true;
        int first = num(a != null ? a : b), last = num(b != null ? b : a);
        if (first < 0 || last < first || last - first > 500) return false;
        for (int i = first; i <= last; i++) s.episodes.add(i);
        return true;
    }

    private static Season seasonEpisode(Season s, NamedRegex rx, Matcher m) {
        String s1 = rx.get(m, "season1"), s0 = rx.get(m, "season");
        if (s1 != null && s0 != null && num(s1) != num(s0)) return null;
        seasonNumbers(s, rx, m);
        return episodeNumbers(s, rx, m) ? s : null;
    }

    private static Season pack(Season s, NamedRegex rx, Matcher m) {
        String s1 = rx.get(m, "season1"), s0 = rx.get(m, "season");
        if (s1 != null && s0 != null && num(s1) < num(s0)) return null;
        seasonNumbers(s, rx, m);
        s.fullSeason = true;
        return s;
    }

    private static Season part(Season s, NamedRegex rx, Matcher m) {
        seasonNumbers(s, rx, m);
        if (rx.get(m, "seasonpart") != null) s.partial = true;
        else s.fullSeason = true;
        return s;
    }

    private static Season abs(Season s, NamedRegex rx, Matcher m) {
        seasonNumbers(s, rx, m);
        if (!episodeNumbers(s, rx, m)) return null;
        String a = rx.get(m, "absoluteepisode"), b = rx.get(m, "absoluteepisode1");
        if (a == null && b == null) return s;
        try {
            double first = Double.parseDouble(a != null ? a : b), last = Double.parseDouble(b != null ? b : a);
            if (first > last) return null;
            s.episodes.clear();
            s.absolute = true;
            if (first % 1 != 0 || last % 1 != 0) {
                if (a != null && b != null) return null;
                s.episodes.add((int) first);
                return s;
            }
            if (last - first > 3000) return null;
            for (int i = (int) first; i <= (int) last; i++) s.episodes.add(i);
        } catch (NumberFormatException e) {
            return null;
        }
        return s;
    }

    private static Season air(Season s, NamedRegex rx, Matcher m) {
        String ys = rx.get(m, "airyear"), ms = rx.get(m, "airmonth"), ds = rx.get(m, "airday");
        if (ys == null || ms == null || ds == null) return null;
        int y = num(ys), mo = num(ms), d = num(ds);
        if (mo > 12) {
            int tmp = d;
            d = mo;
            mo = tmp;
        }
        if (y < 1970 || mo < 1 || mo > 12 || d < 1) return null;
        Calendar c = Calendar.getInstance();
        c.setLenient(false);
        try {
            c.clear();
            c.set(y, mo - 1, d);
            c.getTimeInMillis();
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (c.getTimeInMillis() > System.currentTimeMillis()) return null;
        s.airYear = y;
        s.airMonth = mo;
        s.airDay = d;
        return s;
    }
}
