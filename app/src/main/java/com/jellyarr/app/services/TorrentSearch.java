package com.jellyarr.app.services;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Searches public torrent indexes (The Pirate Bay's JSON API for movies and series, Nyaa for anime), reads each
 * result's quality from its name with {@link ReleaseQuality}, checks its size with {@link QualitySizes}, and ranks
 * what is worth downloading first. Blocking: call it off the UI thread. Adding a result is the caller's job
 * (a magnet link for the local Transmission).
 */
public final class TorrentSearch {

    private TorrentSearch() {}

    public enum Kind { MOVIE, SERIES, ANIME }

    public static final class Result {
        public final String name;
        public final String infoHash;
        public final long size;
        public final int seeders;
        public final int leechers;
        public final String source;
        public final ReleaseQuality quality;
        public final MediaNameParser.Parsed parsed;
        public final QualitySizes.Verdict sizeVerdict;
        /** Higher is better; below zero means "probably not what you want". */
        public final int score;

        Result(String name, String infoHash, long size, int seeders, int leechers, String source, String queryTitle, int queryYear, Kind kind) {
            this.name = name;
            this.infoHash = infoHash.toLowerCase(Locale.ROOT);
            this.size = size;
            this.seeders = seeders;
            this.leechers = leechers;
            this.source = source;
            this.quality = ReleaseQuality.parse(name);
            this.parsed = MediaNameParser.parse(name);
            boolean series = kind != Kind.MOVIE;
            // a season pack has many episodes in it: its size per minute cannot be judged from the total
            boolean pack = parsed.episode && parsed.episodeNum < 0;
            this.sizeVerdict = pack ? QualitySizes.Verdict.UNKNOWN : QualitySizes.judge(quality, size, series ? 45 : 100, series);
            this.score = TorrentSearch.score(this, queryTitle, queryYear, kind);
        }

        public String magnet() {
            return TorrentSearch.magnet(infoHash, name);
        }
    }

    private static final String[] TRACKERS = {
            "udp://tracker.opentrackr.org:1337/announce", "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce", "udp://exodus.desync.com:6969/announce",
            "udp://tracker.openbittorrent.com:6969/announce"};

    public static String magnet(String infoHash, String name) {
        StringBuilder sb = new StringBuilder("magnet:?xt=urn:btih:").append(infoHash.toLowerCase(Locale.ROOT));
        try {
            sb.append("&dn=").append(URLEncoder.encode(name == null ? "" : name, "UTF-8"));
            for (String t : TRACKERS) sb.append("&tr=").append(URLEncoder.encode(t, "UTF-8"));
        } catch (java.io.UnsupportedEncodingException ignored) {
            // UTF-8 is always there
        }
        return sb.toString();
    }

    /** Searches for {@code query} ("Dune Part Two 2024", "Severance S02E01"). Results come best first. */
    public static List<Result> search(String query, Kind kind) throws Exception {
        String q = query == null ? "" : query.trim();
        if (q.length() < 2) return new ArrayList<>();
        MediaNameParser.Parsed want = MediaNameParser.parse(q);
        String title = want.hasTitle() ? want.title : q;
        List<Result> out = new ArrayList<>();
        Exception failure = null;
        try {
            if (kind == Kind.ANIME) {
                out.addAll(parseNyaa(get("https://nyaa.si/?page=rss&c=1_0&f=0&q=" + URLEncoder.encode(q, "UTF-8")), title, want.year, kind));
            } else {
                out.addAll(parseApibay(get("https://apibay.org/q.php?cat=0&q=" + URLEncoder.encode(q, "UTF-8")), title, want.year, kind));
            }
        } catch (Exception e) {
            failure = e;
        }
        if (out.isEmpty() && failure != null) throw failure;
        return rank(out);
    }

    /** Best first; results that score below zero are dropped; the same release from two places keeps the one with more seeders. */
    static List<Result> rank(List<Result> in) {
        Map<String, Result> unique = new LinkedHashMap<>();
        for (Result r : in) {
            if (r.score < 0) continue;
            Result prev = unique.get(r.infoHash);
            if (prev == null || prev.seeders < r.seeders) unique.put(r.infoHash, r);
        }
        List<Result> list = new ArrayList<>(unique.values());
        Collections.sort(list, new Comparator<Result>() {
            @Override public int compare(Result a, Result b) {
                return b.score != a.score ? Integer.compare(b.score, a.score) : Integer.compare(b.seeders, a.seeders);
            }
        });
        return list;
    }

    static int score(Result r, String queryTitle, int queryYear, Kind kind) {
        if (r.seeders <= 0) return -1;
        String want = MediaNameParser.normalize(queryTitle);
        String got = MediaNameParser.normalize(r.parsed.title);
        if (!want.isEmpty() && !got.equals(want) && !got.startsWith(want + " ") && !want.startsWith(got + " ")) return -1; // another title
        if (kind == Kind.MOVIE && r.parsed.episode) return -1;
        if (kind != Kind.MOVIE && !r.parsed.episode && kind == Kind.SERIES) return -1;
        int s = qualityScore(r.quality, PREFERRED_RESOLUTION);
        if (queryYear > 0 && r.parsed.year > 0 && r.parsed.year != queryYear) s -= 500; // a remake or another film
        if (r.sizeVerdict == QualitySizes.Verdict.TOO_SMALL) s -= 250;
        // a phone has little room: the heavier a file is for its resolution, the further down it goes
        boolean pack = r.parsed.episode && r.parsed.episodeNum < 0;
        if (!pack) {
            double rate = QualitySizes.mbPerMin(r.size, kind == Kind.MOVIE ? 100 : 45);
            double ideal = idealMbPerMin(r.quality.resolution);
            if (rate > ideal) s -= (int) Math.min(150, 60 * (rate - ideal) / ideal);
        }
        return Math.max(s, 0);
    }

    /** The resolution people usually want on a phone-run server. */
    static final int PREFERRED_RESOLUTION = 1080;

    /** Source and resolution together: the preferred resolution first, Remux and discs no better than a good encode. */
    static int qualityScore(ReleaseQuality q, int preferred) {
        int res = q.resolution > 0 ? q.resolution : 480;
        int r = res == preferred ? 40 : res > preferred ? 34 : res >= 720 ? 28 : 10;
        switch (q.source) {
            case BLURAY: r += 6; break;
            case WEBDL: r += 5; break;
            case WEBRIP: r += 4; break;
            case TV: r += 3; break;
            case DVD: r += 2; break;
            case UNKNOWN: break;
            default: r -= 8; // CAM, telesync, screener
        }
        if (q.modifier != ReleaseQuality.Modifier.NONE) r -= 4; // Remux, full disc, raw HD: huge files
        return r * 10 + Math.min(q.version, 9);
    }

    /** A comfortable size per minute for a good encode at this resolution (MB/min). */
    static double idealMbPerMin(int resolution) {
        if (resolution >= 2160) return 150;
        if (resolution >= 1080) return 60;
        if (resolution >= 720) return 30;
        return 12;
    }

    // ---- sources ----

    static List<Result> parseApibay(String json, String title, int year, Kind kind) throws Exception {
        List<Result> out = new ArrayList<>();
        JSONArray a = new JSONArray(json);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            String hash = o.optString("info_hash", "");
            int cat = o.optInt("category", 0);
            if (hash.length() != 40 || hash.matches("0+") || cat < 200 || cat > 299) continue; // video only
            out.add(new Result(o.optString("name", ""), hash, o.optLong("size", 0), o.optInt("seeders", 0),
                    o.optInt("leechers", 0), "TPB", title, year, kind));
        }
        return out;
    }

    private static final Pattern ITEM = Pattern.compile("(?s)<item>(.*?)</item>");

    private static String tag(String item, String name) {
        Matcher m = Pattern.compile("(?s)<" + Pattern.quote(name) + ">(.*?)</" + Pattern.quote(name) + ">").matcher(item);
        return m.find() ? unescape(m.group(1).trim()) : "";
    }

    private static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#34;", "\"").replace("&#39;", "'")
                .replace("&apos;", "'").replace("&amp;", "&");
    }

    /** "1.4 GiB" / "850.2 MiB" to bytes. */
    static long parseSize(String text) {
        Matcher m = Pattern.compile("(?i)([0-9.]+)\\s*([kmgt])i?b").matcher(text == null ? "" : text);
        if (!m.find()) return 0;
        double v = Double.parseDouble(m.group(1));
        int p = "kmgt".indexOf(Character.toLowerCase(m.group(2).charAt(0))) + 1;
        return (long) (v * Math.pow(1024, p));
    }

    static List<Result> parseNyaa(String xml, String title, int year, Kind kind) {
        List<Result> out = new ArrayList<>();
        Matcher m = ITEM.matcher(xml);
        while (m.find()) {
            String item = m.group(1);
            String hash = tag(item, "nyaa:infoHash");
            if (hash.length() != 40) continue;
            out.add(new Result(tag(item, "title"), hash, parseSize(tag(item, "nyaa:size")), parseInt(tag(item, "nyaa:seeders")),
                    parseInt(tag(item, "nyaa:leechers")), "Nyaa", title, year, kind));
        }
        return out;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) AurelServer");
        try {
            if (c.getResponseCode() / 100 != 2) throw new java.io.IOException("HTTP " + c.getResponseCode());
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if ((total += n) > 8L * 1024 * 1024) break;
            }
            return bos.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
