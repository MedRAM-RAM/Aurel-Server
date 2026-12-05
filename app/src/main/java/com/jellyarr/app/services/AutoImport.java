package com.jellyarr.app.services;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.jellyarr.app.MediaStorageManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Makes sure finished downloads end up in the Jellyfin library.
 *
 * <p>A pass (every 10 minutes while Jellyfin runs):
 * <ol>
 *   <li>The download folders are scanned for video files that are not part of an unfinished torrent in Transmission.</li>
 *   <li>Each file is identified from its name ({@link MediaNameParser}) and planned with {@link OrganizePlanner}
 *       ("Movie (Year)/Movie (Year).ext", "Series/Season 02/...").</li>
 *   <li>The file is copied into the Movies / TV folder (the download stays for seeding; the downloads cleanup removes it
 *       later), the copy is verified and the operation is journaled so it can be undone from the organizer.</li>
 *   <li>Jellyfin is asked to rescan its libraries.</li>
 * </ol>
 */
public final class AutoImport {

    private static final String TAG = "AutoImport";
    private static final String PREFS = "jellyarr_auto_import";
    private static final String K_ENABLED = "enabled";
    private static final String K_LAST_RUN = "last_run";
    private static final String K_LAST_SUMMARY = "last_summary";
    private static final String K_IMPORTED = "imported";

    /** A file written to in the last minute (being copied in by hand) is left for the next pass. */
    private static final long QUIET_MS = 60_000L;
    private static final long MIN_VIDEO_BYTES = 20L * 1024 * 1024;
    private static final String VIDEO = "(?i).+\\.(mkv|mp4|avi|mov|webm|m4v|ts|m2ts|wmv|mpg|mpeg)$";

    private static final Object LOCK = new Object();
    private static volatile String status = "";

    private AutoImport() {}

    /** What a running pass is doing ("Copying Dune (2021)..."), empty when idle. */
    public static String status() {
        return status;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(K_ENABLED, true);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(K_ENABLED, on).apply();
    }

    public static long lastRun(Context c) {
        return prefs(c).getLong(K_LAST_RUN, 0L);
    }

    public static String lastSummary(Context c) {
        return prefs(c).getString(K_LAST_SUMMARY, "");
    }

    /** Runs one pass (blocking). */
    public static void run(Context ctx) {
        Context c = ctx.getApplicationContext();
        synchronized (LOCK) {
            int done = 0, failed = 0, skipped = 0;
            try {
                status = "Checking downloads…";
                MediaStorageManager sm = MediaStorageManager.getInstance(c);
                List<String> busy = unfinishedPaths(c);
                busy.addAll(com.jellyarr.app.acquire.AcquisitionPipeline.claimedPaths(c));
                Map<String, Long> imported = importedPaths(c);
                List<File> roots = new ArrayList<>();
                roots.add(sm.getMovieDownloadsDir());
                roots.add(sm.getSeriesDownloadsDir());
                roots.add(new File(sm.getDownloadsDir(), "torrents"));
                List<OrganizePlanner.Input> inputs = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (File r : roots) collect(r, r, 0, busy, imported, seen, inputs);
                if (!inputs.isEmpty()) {
                    List<OrganizePlanner.Plan> plans = OrganizePlanner.plan(inputs, sm.getMoviesDir(), sm.getTvDir());
                    List<OrganizePlanner.Plan> todo = new ArrayList<>();
                    for (OrganizePlanner.Plan p : plans) {
                        if (p.exists || p.sameFile) {
                            skipped++;
                            recordImported(c, p.source.getAbsolutePath());
                        } else {
                            todo.add(p);
                        }
                    }
                    if (!todo.isEmpty()) {
                        OrganizeJournal journal = new OrganizeJournal(new File(c.getFilesDir(), "organize_journal.json"));
                        List<OrganizeExecutor.Result> results = OrganizeExecutor.run(todo, false,
                                OrganizeExecutor.Conflict.SKIP, journal,
                                (i, total, src) -> status = "Copying " + src.getName() + " (" + (i + 1) + "/" + total + ")…", null);
                        for (OrganizeExecutor.Result r : results) {
                            if (r.ok()) {
                                done++;
                                recordImported(c, r.plan.source.getAbsolutePath());
                            } else if ("skipped".equals(r.status)) {
                                skipped++;
                                recordImported(c, r.plan.source.getAbsolutePath());
                            } else {
                                failed++;
                                Log.w(TAG, "Not imported: " + r.plan.source.getName() + " — " + r.message);
                            }
                        }
                    }
                }
                if (done > 0) {
                    status = "Updating the Jellyfin library…";
                    try {
                        JellyfinLibraryClient.refreshLibraries(c);
                    } catch (Throwable t) {
                        Log.w(TAG, "Jellyfin refresh: " + t.getMessage());
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "pass failed: " + t);
            } finally {
                status = "";
            }
            String summary = done + " imported, " + skipped + " already there, " + failed + " failed";
            prefs(c).edit()
                    .putLong(K_LAST_RUN, System.currentTimeMillis())
                    .putString(K_LAST_SUMMARY, summary)
                    .apply();
            if (done + failed > 0) Log.i(TAG, summary);
        }
    }

    private static void collect(File root, File dir, int depth, List<String> busy, Map<String, Long> imported,
                                Set<String> seen, List<OrganizePlanner.Input> out) {
        File[] files = dir.listFiles();
        if (files == null || depth > 4) return;
        long now = System.currentTimeMillis();
        for (File f : files) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) {
                collect(root, f, depth + 1, busy, imported, seen, out);
                continue;
            }
            String path = f.getAbsolutePath();
            if (!f.getName().matches(VIDEO) || f.length() < MIN_VIDEO_BYTES) continue;
            if (f.getName().toLowerCase(Locale.ROOT).matches("(?:.*[^a-z])?sample(?:[^a-z].*)?")) continue;
            if (imported.containsKey(path) || !seen.add(path)) continue;
            if (now - f.lastModified() < QUIET_MS) continue;
            boolean downloading = false;
            for (String b : busy) {
                if (path.equals(b) || path.startsWith(b + "/")) downloading = true;
            }
            if (downloading) continue;
            File parent = f.getParentFile();
            out.add(new OrganizePlanner.Input(f, parent != null && !parent.equals(root) ? parent.getName() : null));
        }
    }

    /** Files already placed in the library by an import. Path -> time of the import (ms). */
    public static Map<String, Long> importedPaths(Context ctx) {
        Context c = ctx.getApplicationContext();
        Map<String, Long> out = new HashMap<>();
        JSONObject own = readObject(c, K_IMPORTED);
        for (Iterator<String> it = own.keys(); it.hasNext(); ) {
            String k = it.next();
            out.put(k, own.optLong(k));
        }
        return out;
    }

    /** Records a file as placed in the library (also used by the organizer). */
    public static void recordImported(Context c, String path) {
        try {
            JSONObject o = readObject(c, K_IMPORTED);
            o.put(path, System.currentTimeMillis());
            for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                if (!new File(it.next()).exists()) it.remove();
            }
            prefs(c).edit().putString(K_IMPORTED, o.toString()).apply();
        } catch (Throwable ignored) {
            // only used to clean up later
        }
    }

    /** Paths (file or folder) of torrents Transmission has not finished. */
    public static List<String> unfinishedPaths(Context ctx) {
        Context c = ctx.getApplicationContext();
        List<String> out = new ArrayList<>();
        try {
            if (!isPortOpen(9091)) return out;
            JSONArray ts = TransmissionApi.get(c).torrentGet(new String[]{"name", "downloadDir", "percentDone", "leftUntilDone"}, null);
            for (int i = 0; i < ts.length(); i++) {
                JSONObject t = ts.optJSONObject(i);
                if (t == null) continue;
                if (t.optLong("leftUntilDone", 0) > 0 || t.optDouble("percentDone", 1.0) < 1.0) {
                    out.add(new File(t.optString("downloadDir"), t.optString("name")).getAbsolutePath());
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "torrent list: " + t.getMessage());
        }
        return out;
    }

    private static boolean isPortOpen(int port) {
        java.net.Socket s = new java.net.Socket();
        try {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 700);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                s.close();
            } catch (Throwable ignored) {
                // closed
            }
        }
    }

    private static JSONObject readObject(Context c, String k) {
        try {
            return new JSONObject(prefs(c).getString(k, "{}"));
        } catch (Throwable t) {
            return new JSONObject();
        }
    }
}
