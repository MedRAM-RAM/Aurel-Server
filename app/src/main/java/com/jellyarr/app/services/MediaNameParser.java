package com.jellyarr.app.services;

import java.text.Normalizer;
import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guesses what a video file is from its name: a movie (title, year) or an episode (series title, season, episode).
 * Reads names the way Radarr and Sonarr do, through {@link ReleaseTitleParser}; it never touches files.
 * Used to organize downloaded files into the library.
 */
public final class MediaNameParser {

    private MediaNameParser() {}

    public static final class Parsed {
        public final boolean episode;
        public final String title;
        public final int year;        // 0 when unknown
        public final int season;      // -1 for movies
        public final int episodeNum;  // -1 for movies
        public final int endEpisode;  // -1 unless a multi-episode file (S01E01-E02)

        /** A match chosen by hand (title, year, and season / episode for a series). */
        public static Parsed of(boolean episode, String title, int year, int season, int episodeNum) {
            return new Parsed(episode, title == null ? "" : title.trim(), year, episode ? season : -1, episode ? episodeNum : -1, -1);
        }

        Parsed(boolean episode, String title, int year, int season, int episodeNum, int endEpisode) {
            this.episode = episode;
            this.title = title;
            this.year = year;
            this.season = season;
            this.episodeNum = episodeNum;
            this.endEpisode = endEpisode;
        }

        /** "Title (2014)" or "Title S01E05". */
        public String label() {
            if (episode) {
                if (episodeNum < 0) return title + String.format(Locale.ROOT, " S%02d", Math.max(season, 0));
                return title + String.format(Locale.ROOT, " S%02dE%02d", Math.max(season, 0), episodeNum)
                        + (endEpisode > episodeNum ? String.format(Locale.ROOT, "-E%02d", endEpisode) : "");
            }
            return year > 0 ? title + " (" + year + ")" : title;
        }

        public boolean hasTitle() {
            return !title.isEmpty();
        }
    }

    private static final Pattern PIXELS = Pattern.compile("(?i)(?<![0-9])\\d{3,4}x\\d{3,4}(?![0-9])");
    private static final Pattern TRAILING_YEAR = Pattern.compile("[\\s(\\[]*((?:19|20)\\d{2})[\\s)\\]]*$");
    /** A bare "E05" or "Episode 5" (the series and the season come from the folder). */
    private static final Pattern EPISODE_ONLY = Pattern.compile("(?i)^(?:ep|episode|e)[ ._-]*(\\d{1,3})(?:[^a-z0-9]|$)");
    private static final Pattern WEBSITE = Pattern.compile(
            "(?i)^(?:https?://)?(?:www\\.)[a-z0-9_-]+\\.[a-z]{2,6}\\s*[-_.]*\\s*"
                    + "|^[a-z0-9_-]+\\.(?:solar|wf|nl|org|com|net|vip|cc|biz|info|site|live|xyz|link|to|mx|lol)\\s*[-_]+\\s*");
    private static final Pattern TRACK_PREFIX = Pattern.compile("(?i)^(?:track|cd|disc|disk|part|pt)[.\\s_-]*\\d{1,3}[.\\s_-]+");
    private static final Pattern ZERO_INDEX = Pattern.compile("^0\\d{1,3}(?:[.\\s_#-]+)");

    /** Strips site names and track numbers from the front. Release-group brackets stay: anime patterns need them. */
    static String cleanPrefixes(String text) {
        String s = text == null ? "" : text.trim();
        String prev;
        do {
            prev = s;
            s = WEBSITE.matcher(s).replaceFirst("");
            s = TRACK_PREFIX.matcher(s).replaceFirst("");
            s = ZERO_INDEX.matcher(s).replaceFirst("");
            s = s.trim();
        } while (!s.equals(prev) && !s.isEmpty());
        return s;
    }

    /** Parses a file name (with or without its extension). */
    public static Parsed parse(String rawName) {
        return parse(rawName, false);
    }

    /**
     * {@code seriesHint}: something else (the folder) says this is a series, so the patterns that also fire on
     * ordinary text (a bare "101", an anime "- 05") are allowed.
     */
    static Parsed parse(String rawName, boolean seriesHint) {
        String name = cleanPrefixes(rawName == null ? "" : rawName.trim());
        name = ReleaseTitleParser.removeFileExtension(name);
        name = PIXELS.matcher(name).replaceAll(" ");

        ReleaseTitleParser.Season s = ReleaseTitleParser.parseSeason(name, seriesHint);
        if (s != null && (!s.seasons.isEmpty() || !s.episodes.isEmpty() || s.hasAirDate())) {
            String title = s.seriesName;
            int year = 0;
            Matcher y = TRAILING_YEAR.matcher(title);
            if (y.find() && y.start() > 0) {
                year = Integer.parseInt(y.group(1));
                title = title.substring(0, y.start());
            }
            int season = !s.seasons.isEmpty() ? s.seasons.get(0) : s.hasAirDate() ? s.airYear : 1;
            int ep = s.episodes.isEmpty() ? -1 : s.episodes.get(0);
            int end = s.episodes.size() > 1 ? s.episodes.get(s.episodes.size() - 1) : -1;
            return new Parsed(true, fixCase(title.trim()), year, season, ep, end);
        }

        String[] ty = ReleaseTitleParser.parseTitleAndYear(name);
        int year = 0;
        if (!ty[1].isEmpty()) {
            int v = Integer.parseInt(ty[1]);
            if (v >= 1888 && v <= Calendar.getInstance().get(Calendar.YEAR) + 2) year = v;
        }
        return new Parsed(false, fixCase(ty[0].trim()), year, -1, -1, -1);
    }

    /** Titles in all capitals or all lower case get capitals on each word; mixed case is left as it was written. */
    private static String fixCase(String s) {
        if (s.isEmpty() || s.indexOf('.') >= 0 || !(s.equals(s.toUpperCase(Locale.ROOT)) || s.equals(s.toLowerCase(Locale.ROOT)))) return s;
        StringBuilder sb = new StringBuilder();
        for (String w : s.split("\\s+")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    /**
     * Parses the file name, and fills what it lacks from the folder it is in (a release folder often has the
     * year or the series title when the file inside is just "E05.mkv").
     */
    public static Parsed parse(String fileName, String parentFolderName) {
        if (parentFolderName == null || parentFolderName.trim().isEmpty()) return parse(fileName);
        Parsed d = parse(parentFolderName);
        Parsed f = parse(fileName, d.episode);
        String stem = ReleaseTitleParser.removeFileExtension(fileName == null ? "" : fileName.trim());
        Matcher eo = EPISODE_ONLY.matcher(stem);
        if (d.hasTitle()) {
            boolean bareEpisode = d.episode && !f.episode && eo.find();
            boolean weakTitle = !f.hasTitle() || f.title.length() <= 2 || GENERIC.matcher(f.title).matches() || bareEpisode
                    || (f.episode && EPISODE_ONLY.matcher(stem).find());
            int season = f.season > 0 ? f.season : d.season;
            if (bareEpisode) {
                return new Parsed(true, d.title, d.year, season > 0 ? season : 1, Integer.parseInt(eo.group(1)), -1);
            }
            if (f.episode) {
                String title = weakTitle ? d.title : f.title;
                int year = f.year > 0 ? f.year : (normalize(d.title).equals(normalize(title)) ? d.year : 0);
                return new Parsed(true, title, year, season > 0 ? season : 1, f.episodeNum, f.endEpisode);
            }
            if (d.episode) {
                // a file in a season folder whose own name has no episode number
                return new Parsed(true, d.title, d.year, d.season, d.episodeNum, d.endEpisode);
            }
            if (weakTitle || (f.year == 0 && d.year > 0)) {
                // "movie.mkv" in "The.Matrix.1999.1080p", or a file name without the year its release folder has
                String title = weakTitle ? d.title : f.title;
                return new Parsed(false, title, d.year > 0 && normalize(title).equals(normalize(d.title)) ? d.year : f.year, -1, -1, -1);
            }
        }
        return f;
    }

    /** File names that say nothing about the content. */
    private static final Pattern GENERIC = Pattern.compile("(?i)(movie|film|video|sample|main|feature|title ?\\d*|vts \\d+ \\d+|\\d{1,3})");

    /** Lower case, accents and punctuation removed, "&" as "and", a leading "the" dropped: for comparing titles. */
    public static String normalize(String title) {
        if (title == null) return "";
        String s = Normalizer.normalize(title, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        s = s.toLowerCase(Locale.ROOT).replace("&", " and ");
        s = s.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        if (s.startsWith("the ")) s = s.substring(4);
        return s.replaceAll("\\s+", " ");
    }
}
