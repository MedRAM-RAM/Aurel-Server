package com.jellyarr.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.jellyarr.app.services.JellyfinLibraryClient;
import com.jellyarr.app.services.MediaServiceManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * One username / password for every service: Jellyfin (user) and Transmission (RPC authentication). The account is stored locally and pushed to each service
 * when it is running; services that are offline stay "pending" until the next apply.
 */
public final class UnifiedAccount {

    public static final String PREFS = "fishbowl_unified_account";
    private static final String K_USER = "username";
    private static final String K_PASS = "password";
    private static final String K_SETUP_DONE = "first_run_done";

    public static final String[] SERVICES = {"jellyfin", "transmission"};

    public interface Progress {
        void onStatus(String serviceId, String status, String message);
    }

    private UnifiedAccount() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ storage

    public static boolean isConfigured(Context c) {
        String u = getUsername(c);
        String p = getPassword(c);
        return u != null && !u.isEmpty() && p != null && !p.isEmpty();
    }

    public static String getUsername(Context c) {
        return sp(c).getString(K_USER, "");
    }

    public static String getPassword(Context c) {
        return sp(c).getString(K_PASS, "");
    }

    public static boolean isFirstRunDone(Context c) {
        return sp(c).getBoolean(K_SETUP_DONE, false);
    }

    public static void setFirstRunDone(Context c) {
        sp(c).edit().putBoolean(K_SETUP_DONE, true).apply();
    }

    public static void save(Context c, String user, String pass) {
        SharedPreferences.Editor e = sp(c).edit().putString(K_USER, user).putString(K_PASS, pass);
        for (String s : SERVICES) e.putString("status_" + s, "pending").remove("msg_" + s).remove("sig_" + s);
        e.apply();
    }

    static final String RESTORE_MARKER = "unified_account_recheck";

    /** Called at start-up: a restore leaves a marker, then all services go back to "pending" and are re-checked. */
    public static void afterRestoreIfNeeded(Context c) {
        java.io.File marker = new java.io.File(c.getFilesDir(), RESTORE_MARKER);
        if (!marker.exists()) return;
        SharedPreferences.Editor e = sp(c).edit();
        for (String s : SERVICES) e.putString("status_" + s, "pending").remove("msg_" + s).remove("sig_" + s);
        e.commit();
        marker.delete();
    }

    /** Forgets the stored account (services keep whatever login they already have). */
    public static void clear(Context c) {
        SharedPreferences.Editor e = sp(c).edit().remove(K_USER).remove(K_PASS);
        for (String s : SERVICES) e.remove("status_" + s).remove("msg_" + s).remove("sig_" + s);
        e.apply();
    }

    /** ok / pending / failed / none */
    public static String getStatus(Context c, String id) {
        return sp(c).getString("status_" + id, isConfigured(c) ? "pending" : "none");
    }

    public static String getMessage(Context c, String id) {
        return sp(c).getString("msg_" + id, "");
    }

    public static boolean hasPending(Context c) {
        if (!isConfigured(c)) return false;
        for (String s : SERVICES) {
            if (!"ok".equals(getStatus(c, s))) return true;
        }
        return false;
    }

    private static void setStatus(Context c, String id, String status, String msg, Progress cb) {
        sp(c).edit().putString("status_" + id, status).putString("msg_" + id, msg == null ? "" : msg)
                .putLong("time_" + id, System.currentTimeMillis()).apply();
        if (cb != null) cb.onStatus(id, status, msg);
    }

    /** Returns null when the password is acceptable. */
    public static String validate(String user, String pass) {
        if (user == null || user.trim().length() < 3) return "Username must be at least 3 characters";
        if (!user.trim().matches("[A-Za-z0-9._-]+")) return "Username may use letters, digits, . _ - only";
        if (pass == null || pass.length() < 6) return "Password must be at least 6 characters";
        if (pass.startsWith("{")) return "Password must not start with {";
        return null;
    }

    // ------------------------------------------------------------------ Transmission helper

    /** Adds the Basic header to a Transmission RPC connection when an account exists. */
    public static void authorize(HttpURLConnection conn, Context c) {
        try {
            if (conn == null || c == null || !isConfigured(c)) return;
            String raw = getUsername(c) + ":" + getPassword(c);
            conn.setRequestProperty("Authorization",
                    "Basic " + Base64.encodeToString(raw.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ apply

    /** Blocking: call from a background thread. */
    public static void applyAll(Context ctx, boolean force, Progress cb) {
        final Context c = ctx.getApplicationContext();
        if (!isConfigured(c)) return;
        // One pass at a time (the screen, SYNC STACK and service starts can all ask). An automatic pass simply skips
        // when another is running; a forced one (new password, APPLY NOW) waits for it and then runs.
        if (force) APPLY_LOCK.lock();
        else if (!APPLY_LOCK.tryLock()) return;
        try {
            applyAllLocked(c, force, cb);
        } finally {
            APPLY_LOCK.unlock();
        }
    }

    private static final java.util.concurrent.locks.ReentrantLock APPLY_LOCK = new java.util.concurrent.locks.ReentrantLock();

    private static void applyAllLocked(Context c, boolean force, Progress cb) {
        final String user = getUsername(c).trim();
        final String pass = getPassword(c);

        if (force || due(c, "jellyfin")) applyJellyfin(c, user, pass, cb);
        if (force || due(c, "transmission")) applyTransmission(c, cb);
        // Same automatic sync: one set of folders for Transmission and Jellyfin. (SYNC STACK runs it itself; here only on APPLY NOW.)
        if (force) try {
            com.jellyarr.app.services.StackFolderSync.syncFolders(c, null);
        } catch (Throwable t) {
            android.util.Log.w("UnifiedAccount", "folder sync: " + t.getMessage());
        }
    }

    /** Automatic passes retry "pending" services; a "failed" one is retried at most every 6 hours. */
    private static boolean due(Context c, String id) {
        String st = getStatus(c, id);
        if ("ok".equals(st)) return false;
        if (!"failed".equals(st)) return true;
        return System.currentTimeMillis() - sp(c).getLong("time_" + id, 0) > 6L * 3600 * 1000;
    }

    /** True when an automatic pass would do something (pending, or a failure old enough to retry). */
    public static boolean hasDue(Context c) {
        if (!isConfigured(c)) return false;
        for (String s : SERVICES) if (due(c, s)) return true;
        return false;
    }








    /** Non-reversible fingerprint of the account, used to tell whether a service already got this exact account. */
    private static String signature(String user, String pass) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((user.toLowerCase(Locale.US) + "\n" + pass).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) sb.append(String.format(Locale.US, "%02x", d[i]));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }




    // ---- Transmission

    private static void applyTransmission(Context c, Progress cb) {
        try {
            MediaServiceManager mgr = MediaServiceManager.getInstance(c);
            com.jellyarr.app.model.ManagedService svc = mgr.getService("transmission");
            if (svc == null || !svc.isInstalled()) {
                setStatus(c, "transmission", "pending", "Not installed", cb);
                return;
            }
            if (!portOpen(9091)) {
                // Not running: the credentials are written into settings.json the next time it starts.
                setStatus(c, "transmission", "pending", "Will apply at next start", cb);
                return;
            }
            // Already protected by this account (anonymous call refused, authenticated call accepted)? Keep it running.
            int anon = rpcProbe(c, false);
            int authed = rpcProbe(c, true);
            if (anon == 401 && (authed == 200 || authed == 409)) {
                setStatus(c, "transmission", "ok", "", cb);
                return;
            }
            // Transmission only reads rpc-username / rpc-password from settings.json at start-up.
            mgr.stopService("transmission");
            long end = System.currentTimeMillis() + 20000;
            while (portOpen(9091) && System.currentTimeMillis() < end) Thread.sleep(500);
            Thread.sleep(800);
            mgr.startService("transmission");
            end = System.currentTimeMillis() + 40000;
            while (!portOpen(9091) && System.currentTimeMillis() < end) Thread.sleep(800);
            if (!portOpen(9091)) {
                setStatus(c, "transmission", "failed", "Did not come back after restart", cb);
                return;
            }
            // Verify: an authenticated call must be accepted (200 or the 409 session challenge).
            int code = rpcProbe(c, true);
            if (code == 200 || code == 409) setStatus(c, "transmission", "ok", "", cb);
            else setStatus(c, "transmission", "failed", "RPC answered HTTP " + code, cb);
        } catch (Throwable t) {
            setStatus(c, "transmission", "failed", String.valueOf(t.getMessage()), cb);
        }
    }

    private static int rpcProbe(Context c, boolean withAccount) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL("http://127.0.0.1:9091/transmission/rpc").openConnection();
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(5000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            if (withAccount) authorize(conn, c);
            OutputStream os = conn.getOutputStream();
            os.write("{\"method\":\"session-get\"}".getBytes(StandardCharsets.UTF_8));
            os.close();
            return conn.getResponseCode();
        } catch (Throwable t) {
            return -1;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ---- Jellyfin

    private static void applyJellyfin(Context c, String user, String pass, Progress cb) {
        try {
            if (!portOpen(8096)) {
                setStatus(c, "jellyfin", "pending", "Not running", cb);
                return;
            }
            String pub = http("GET", "http://127.0.0.1:8096/System/Info/Public", null, null, null);
            boolean wizardDone = new JSONObject(pub).optBoolean("StartupWizardCompleted", true);
            if (!wizardDone) {
                // Brand new server: finish the first-run wizard with this account.
                http("POST", "http://127.0.0.1:8096/Startup/Configuration", null,
                        "{\"UICulture\":\"en-US\",\"MetadataCountryCode\":\"US\",\"PreferredMetadataLanguage\":\"en\"}", null);
                try { http("GET", "http://127.0.0.1:8096/Startup/User", null, null, null); } catch (Throwable ignored) {}
                http("POST", "http://127.0.0.1:8096/Startup/User", null,
                        new JSONObject().put("Name", user).put("Password", pass).toString(), null);
                http("POST", "http://127.0.0.1:8096/Startup/Complete", null, "", null);
                JellyfinAccountManager.storeKnownPassword(c, user, pass);
                setStatus(c, "jellyfin", "ok", "", cb);
                return;
            }

            // Existing server: reuse the user if it exists, otherwise create an administrator.
            boolean exists = false;
            for (JellyfinAccountManager.JellyfinUser u : JellyfinAccountManager.getRegisteredUsers(c)) {
                if (u.username != null && u.username.equalsIgnoreCase(user)) {
                    exists = true;
                    user = u.username;
                    break;
                }
            }
            if (exists) {
                if (jellyfinLoginWorks(user, pass)) {
                    JellyfinAccountManager.storeKnownPassword(c, user, pass);
                    setStatus(c, "jellyfin", "ok", "", cb);
                    return;
                }
                boolean changed = false;
                try {
                    String tok = JellyfinLibraryClient.getToken(c);
                    if (tok != null) {
                        JSONArray users = new JSONArray(http("GET", "http://127.0.0.1:8096/Users", null, null, tok));
                        for (int i = 0; i < users.length(); i++) {
                            JSONObject u = users.optJSONObject(i);
                            if (u == null || !user.equalsIgnoreCase(u.optString("Name"))) continue;
                            JSONObject body = new JSONObject().put("CurrentPw", "").put("NewPw", pass).put("ResetPassword", false);
                            http("POST", "http://127.0.0.1:8096/Users/" + u.optString("Id") + "/Password", null, body.toString(), tok);
                            changed = true;
                            break;
                        }
                    }
                } catch (Throwable ignored) {}
                if (!changed) changed = JellyfinAccountManager.setPassword(c, user, pass);
                if (!changed) {
                    setStatus(c, "jellyfin", "failed", "Could not update the existing user's password", cb);
                    return;
                }
                JellyfinAccountManager.storeKnownPassword(c, user, pass);
                if (!jellyfinLoginWorks(user, pass)) {
                    setStatus(c, "jellyfin", "failed", "Password saved, but Jellyfin still refuses it (restart Jellyfin)", cb);
                    return;
                }
                setStatus(c, "jellyfin", "ok", "", cb);
                return;
            }
            String token = JellyfinLibraryClient.getToken(c);
            if (token == null) {
                setStatus(c, "jellyfin", "failed", "No administrator login available", cb);
                return;
            }
            String created = http("POST", "http://127.0.0.1:8096/Users/New", null,
                    new JSONObject().put("Name", user).put("Password", pass).toString(), token);
            String uid = new JSONObject(created).optString("Id", "");
            if (!uid.isEmpty()) {
                try {
                    JSONObject u = new JSONObject(http("GET", "http://127.0.0.1:8096/Users/" + uid, null, null, token));
                    JSONObject pol = u.optJSONObject("Policy");
                    if (pol != null) {
                        pol.put("IsAdministrator", true);
                        http("POST", "http://127.0.0.1:8096/Users/" + uid + "/Policy", null, pol.toString(), token);
                    }
                } catch (Throwable ignored) {}
            }
            JellyfinAccountManager.storeKnownPassword(c, user, pass);
            setStatus(c, "jellyfin", "ok", "", cb);
        } catch (Throwable t) {
            setStatus(c, "jellyfin", "failed", String.valueOf(t.getMessage()), cb);
        }
    }

    private static boolean jellyfinLoginWorks(String user, String pass) {
        try {
            String auth = "MediaBrowser Client=\"Jellyarr\", Device=\"Android\", DeviceId=\"jellyarr-account\", Version=\"1.0\"";
            HttpURLConnection conn = (HttpURLConnection) new URL("http://127.0.0.1:8096/Users/AuthenticateByName").openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("X-Emby-Authorization", auth);
            conn.setRequestProperty("Authorization", auth);
            OutputStream os = conn.getOutputStream();
            os.write(new JSONObject().put("Username", user).put("Pw", pass).toString().getBytes(StandardCharsets.UTF_8));
            os.close();
            int code = conn.getResponseCode();
            conn.disconnect();
            return code == 200;
        } catch (Throwable t) {
            return false;
        }
    }

    /** True when the entered credentials belong to an existing Jellyfin user (used by "Sign in"). */
    public static boolean verifyAgainstJellyfin(Context c, String user, String pass) {
        try {
            for (JellyfinAccountManager.JellyfinUser u : JellyfinAccountManager.getRegisteredUsers(c)) {
                if (u.username != null && u.username.equalsIgnoreCase(user.trim())) {
                    return u.hasPassword && JellyfinAccountManager.verifyPasswordHash(pass, u.passwordHash);
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean jellyfinHasUser(Context c, String user) {
        try {
            for (JellyfinAccountManager.JellyfinUser u : JellyfinAccountManager.getRegisteredUsers(c)) {
                if (u.username != null && u.username.equalsIgnoreCase(user.trim())) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    // ------------------------------------------------------------------ http

    /** Turns an *arr validation array or a JSON error object into one short line. */
    private static String readableError(String body) {
        try {
            String t = body == null ? "" : body.trim();
            if (t.startsWith("[")) {
                JSONArray a = new JSONArray(t);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < a.length() && i < 3; i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    if (sb.length() > 0) sb.append("; ");
                    String prop = o.optString("propertyName", "");
                    if (!prop.isEmpty()) sb.append(prop).append(": ");
                    sb.append(o.optString("errorMessage", ""));
                }
                return sb.toString();
            }
            if (t.startsWith("{")) {
                JSONObject o = new JSONObject(t);
                String m = o.optString("message", o.optString("errorMessage", o.optString("title", "")));
                // ASP.NET problem details: {"title": "...validation errors...", "errors": {"$.field": ["..."]}}
                JSONObject errs = o.optJSONObject("errors");
                if (errs != null && errs.length() > 0) {
                    StringBuilder sb = new StringBuilder(m);
                    java.util.Iterator<String> it = errs.keys();
                    int n = 0;
                    while (it.hasNext() && n++ < 3) {
                        String k = it.next();
                        JSONArray v = errs.optJSONArray(k);
                        sb.append(sb.length() > 0 ? " " : "").append(k.replace("$.", ""));
                        if (v != null && v.length() > 0) sb.append(": ").append(v.optString(0));
                    }
                    return sb.toString();
                }
                return m;
            }
            return t.length() > 160 ? t.substring(0, 160) : t;
        } catch (Throwable e) {
            return "";
        }
    }

    private static boolean portOpen(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 700);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static final java.util.Set<String> AUTH_FIELDS = new java.util.HashSet<>(java.util.Arrays.asList(
            "authenticationmethod", "authenticationrequired", "username", "password", "passwordconfirmation", "id"));



    /** HTTP failure with its status and raw body, so callers can react to specific answers. */
    static final class HttpError extends Exception {
        final int code;
        final String body;

        HttpError(String msg, int code, String body) {
            super(msg);
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    private static String http(String method, String url, String apiKey, String body, String jellyfinToken) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod(method);
            if (apiKey != null) conn.setRequestProperty("X-Api-Key", apiKey);
            if (jellyfinToken != null) {
                conn.setRequestProperty("X-Emby-Token", jellyfinToken);
                conn.setRequestProperty("Authorization", "MediaBrowser Token=\"" + jellyfinToken + "\"");
            }
            if (body != null) {
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                OutputStream os = conn.getOutputStream();
                os.write(body.getBytes(StandardCharsets.UTF_8));
                os.close();
            }
            int code = conn.getResponseCode();
            InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
            }
            if (code >= 400) {
                String detail = readableError(sb.toString());
                String where = url.replaceAll("\\?.*", "").replaceAll("^http://127\\.0\\.0\\.1:\\d+", "");
                throw new HttpError(detail.isEmpty()
                        ? String.format(Locale.US, "HTTP %d at %s", code, where)
                        : String.format(Locale.US, "HTTP %d: %s", code, detail), code, sb.toString());
            }
            return sb.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
