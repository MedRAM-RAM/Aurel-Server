package com.jellyarr.app.services;

import android.content.Context;
import android.util.Log;

import com.jellyarr.app.MediaStorageManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Part of the automatic stack sync: one set of folders shared by Transmission and Jellyfin.
 *
 * <ul>
 *   <li>Folders: Downloads/movies and Downloads/series (where Transmission saves), Movies and TV (the libraries).</li>
 *   <li>Jellyfin: the Movies / TV folders are libraries (added to an existing library of that type, or a new
 *       library is created).</li>
 *   <li>Finished downloads are moved into Movies / TV by {@link AutoImport}, and Jellyfin is asked to rescan.</li>
 * </ul>
 */
public final class StackFolderSync {

    private static final String TAG = "StackFolderSync";
    private static final int JELLYFIN = 8096;

    private StackFolderSync() {}

    /** Blocking. Safe to call often: every step checks first and only changes what is missing or wrong. */
    public static synchronized void syncFolders(Context ctx, StringBuilder log) {
        Context app = ctx.getApplicationContext();
        MediaStorageManager sm = MediaStorageManager.getInstance(app);
        if (sm == null) return;
        File movies = sm.getMoviesDir();
        File tv = sm.getTvDir();
        for (File f : new File[]{movies, tv, sm.getMovieDownloadsDir(), sm.getSeriesDownloadsDir()}) {
            try { if (!f.exists()) f.mkdirs(); } catch (Throwable ignored) {}
        }
        if (portOpen(JELLYFIN)) {
            boolean changed = false;
            changed |= ensureJellyfinLibrary(app, "Movies", "movies", movies.getAbsolutePath(), log);
            changed |= ensureJellyfinLibrary(app, "TV Shows", "tvshows", tv.getAbsolutePath(), log);
            if (changed) {
                try { JellyfinLibraryClient.refreshLibraries(app); } catch (Throwable ignored) {}
            }
        }
    }

    private static String norm(String p) {
        if (p == null) return "";
        String s = p.trim().replace('\\', '/');
        while (s.length() > 1 && s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** True when {@code folder} is {@code root} or inside it. */
    private static boolean covers(String root, String folder) {
        String r = norm(root), f = norm(folder);
        if (r.isEmpty() || f.isEmpty()) return false;
        return f.equalsIgnoreCase(r) || f.toLowerCase(Locale.ROOT).startsWith(r.toLowerCase(Locale.ROOT) + "/");
    }

    /** Asks Jellyfin to rescan its libraries after files were deleted or added outside it. */
    public static void rescanAfterDelete(Context ctx, boolean movies, boolean episodes) {
        if (!movies && !episodes) return;
        try {
            if (portOpen(JELLYFIN)) JellyfinLibraryClient.refreshLibraries(ctx.getApplicationContext());
        } catch (Throwable t) {
            Log.w(TAG, "Jellyfin rescan: " + t.getMessage());
        }
    }

    /** Returns true when a library was created or a folder added. */
    private static boolean ensureJellyfinLibrary(Context app, String name, String type, String path, StringBuilder log) {
        try {
            JSONArray libs = JellyfinLibraryClient.virtualFolders(app);
            JSONObject sameType = null;
            Set<String> names = new HashSet<>();
            for (int i = 0; i < libs.length(); i++) {
                JSONObject lib = libs.optJSONObject(i);
                if (lib == null) continue;
                names.add(lib.optString("Name", "").toLowerCase(Locale.ROOT));
                JSONArray locs = lib.optJSONArray("Locations");
                if (locs != null) {
                    for (int j = 0; j < locs.length(); j++) {
                        if (covers(locs.optString(j), path)) return false; // already shown by Jellyfin
                    }
                }
                if (sameType == null && type.equalsIgnoreCase(lib.optString("CollectionType", ""))) sameType = lib;
            }
            if (sameType != null) {
                JellyfinLibraryClient.addLibraryPath(app, sameType.optString("Name"), path);
                append(log, "[OK] Jellyfin library '" + sameType.optString("Name") + "' now includes " + path);
                return true;
            }
            String libName = names.contains(name.toLowerCase(Locale.ROOT)) ? name + " (Aurel)" : name;
            JellyfinLibraryClient.createLibrary(app, libName, type, path);
            append(log, "[OK] Jellyfin library '" + libName + "' created -> " + path);
            return true;
        } catch (Throwable t) {
            append(log, "[WARN] Jellyfin library " + name + ": " + t.getMessage());
            return false;
        }
    }

    private static void append(StringBuilder log, String line) {
        if (log != null) log.append(line).append('\n');
        Log.i(TAG, line);
    }

    private static boolean portOpen(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 700);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
