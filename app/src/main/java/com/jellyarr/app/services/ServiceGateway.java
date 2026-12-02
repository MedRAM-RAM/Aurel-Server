package com.jellyarr.app.services;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.jellyarr.app.NetworkUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * The one door Aurel (the phone / tablet / TV app) uses to reach this server on the home network.
 *
 * <pre>
 *   GET  /&lt;key&gt;/ping                 server info and which services run
 *   ANY  /&lt;key&gt;/radarr/...          Radarr's REST API (/api/v3/...) and its cover images (/MediaCover/...)
 *   ANY  /&lt;key&gt;/sonarr/...          the same for Sonarr
 *   ANY  /&lt;key&gt;/prowlarr/...        Prowlarr's API (/api/v1/...)
 *   POST /&lt;key&gt;/transmission        a Transmission RPC call: {"method":..,"arguments":{..}}
 * </pre>
 *
 * The services' own API keys and Transmission's login are added here and never leave the server. Everything sits
 * under a random key in the path (like the Stremio bridge); a wrong key gets a bare 404. Calls that would reveal a
 * service's API key are refused. The gateway is for the home network only: it never opens a public address.
 */
public final class ServiceGateway {

    private static final String TAG = "ServiceGateway";
    public static final int PORT = 7071;
    private static final String PREFS = "aurel_gateway";
    private static final int MAX_BODY = 4 * 1024 * 1024;

    /** Test hook: service id -> API key (null = ask MediaServiceManager). */
    static Function<String, String> keyLookup;
    /** Test hook: base URL of a service id (null = 127.0.0.1 and its port). */
    static Function<String, String> hostLookup;

    private static final ServiceGateway INSTANCE = new ServiceGateway();

    public static ServiceGateway getInstance() { return INSTANCE; }

    private volatile ServerSocket server;
    private volatile ExecutorService pool;
    private volatile Context app;
    private volatile String lastError;
    private volatile int port = PORT;

    private ServiceGateway() {}

    // ------------------------------------------------------------------ settings

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The secret in every address. Created on first use. */
    public static synchronized String getKey(Context c) {
        SharedPreferences p = prefs(c);
        String k = p.getString("key", null);
        if (k == null || k.length() < 16) {
            byte[] b = new byte[16];
            new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            k = sb.toString();
            p.edit().putString("key", k).apply();
        }
        return k;
    }

    /** New key: every paired Aurel app must pair again. */
    public static synchronized void regenerateKey(Context c) {
        prefs(c).edit().remove("key").apply();
        getKey(c);
    }

    /** On by default: the gateway is what makes the server useful. */
    public static boolean isEnabled(Context c) { return prefs(c).getBoolean("enabled", true); }

    public static void setEnabled(Context c, boolean on) { prefs(c).edit().putBoolean("enabled", on).apply(); }

    /** What Aurel scans or pastes to pair with this server (home network address). */
    public static String getPairingLink(Context c) {
        String ip = NetworkUtils.getRawLanIp();
        if (ip == null || ip.isEmpty()) ip = "127.0.0.1";
        return "aurel://pair?host=" + ip + "&port=" + PORT + "&key=" + getKey(c);
    }

    public String getLastError() { return lastError; }

    public boolean isRunning() {
        ServerSocket ss = server;
        return ss != null && !ss.isClosed();
    }

    // ------------------------------------------------------------------ lifecycle

    public void startIfEnabled(Context c) {
        if (c != null && isEnabled(c)) start(c, PORT);
    }

    public synchronized void start(Context c, int listenPort) {
        if (c != null) app = c.getApplicationContext();
        if (server != null && !server.isClosed()) return;
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(listenPort), 32);
            server = ss;
            port = ss.getLocalPort();
            pool = Executors.newFixedThreadPool(24, r -> {
                Thread t = new Thread(r, "Aurel-Gateway");
                t.setDaemon(true);
                return t;
            });
            Thread acceptor = new Thread(() -> acceptLoop(ss), "Aurel-Gateway-Accept");
            acceptor.setDaemon(true);
            acceptor.start();
            lastError = null;
            Log.i(TAG, "Gateway listening on :" + port);
        } catch (Throwable t) {
            lastError = t.getMessage();
            Log.e(TAG, "Gateway failed to start: " + t.getMessage());
            server = null;
        }
    }

    public int getPort() { return port; }

    public synchronized void stop() {
        ServerSocket ss = server;
        server = null;
        if (ss != null) try { ss.close(); } catch (Throwable ignored) {}
        ExecutorService p = pool;
        pool = null;
        if (p != null) p.shutdownNow();
    }

    private void acceptLoop(ServerSocket ss) {
        while (!ss.isClosed()) {
            try {
                Socket s = ss.accept();
                ExecutorService p = pool;
                if (p == null) { s.close(); break; }
                p.execute(() -> handle(s));
            } catch (Throwable t) {
                if (!ss.isClosed()) Log.w(TAG, "accept: " + t.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ HTTP

    private void handle(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(30000);
            InputStream in = new java.io.BufferedInputStream(sock.getInputStream());
            String line = readLine(in);
            if (line == null || line.isEmpty()) return;
            String[] parts = line.split(" ");
            if (parts.length < 2) { write(sock, 400, "text/plain", "bad request".getBytes(StandardCharsets.UTF_8)); return; }
            String method = parts[0].toUpperCase(Locale.ROOT), target = parts[1];
            String contentType = "application/json";
            int length = 0;
            String h;
            while ((h = readLine(in)) != null && !h.isEmpty()) {
                int c = h.indexOf(':');
                if (c < 0) continue;
                String name = h.substring(0, c).trim().toLowerCase(Locale.ROOT), val = h.substring(c + 1).trim();
                if (name.equals("content-length")) { try { length = Integer.parseInt(val); } catch (Throwable ignored) {} }
                else if (name.equals("content-type")) contentType = val;
            }
            if (length < 0 || length > MAX_BODY) { write(sock, 413, "text/plain", "too large".getBytes(StandardCharsets.UTF_8)); return; }
            byte[] body = new byte[length];
            int off = 0;
            while (off < length) {
                int n = in.read(body, off, length - off);
                if (n < 0) break;
                off += n;
            }
            route(sock, method, target, contentType, body);
        } catch (Throwable t) {
            // client went away
        }
    }

    private void route(Socket sock, String method, String target, String contentType, byte[] body) throws Exception {
        String path = target, query = "";
        int q = target.indexOf('?');
        if (q >= 0) { path = target.substring(0, q); query = target.substring(q); }
        Context c = app;
        if (c == null || !path.startsWith("/")) { notFound(sock); return; }
        String[] seg = path.substring(1).split("/", 3);
        if (seg.length < 2 || !constantTimeEquals(seg[0], getKey(c))) { notFound(sock); return; }
        String service = seg[1];
        String rest = seg.length > 2 ? "/" + seg[2] : "";
        if (path.contains("..") || path.contains("\\")) { notFound(sock); return; }

        switch (service) {
            case "ping": write(sock, 200, "application/json", ping(c).toString().getBytes(StandardCharsets.UTF_8)); return;
            case "radarr": proxy(sock, c, "radarr", 7878, "/api/v3", rest, query, method, contentType, body); return;
            case "sonarr": proxy(sock, c, "sonarr", 8989, "/api/v3", rest, query, method, contentType, body); return;
            case "prowlarr": proxy(sock, c, "prowlarr", 9696, "/api/v1", rest, query, method, contentType, body); return;
            case "transmission": transmission(sock, c, method, body); return;
            default: notFound(sock);
        }
    }

    private JSONObject ping(Context c) throws Exception {
        JSONObject o = new JSONObject();
        o.put("app", "aurel-server");
        o.put("api", 1);
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            o.put("version", pi.versionName);
        } catch (Throwable ignored) {}
        JSONArray running = new JSONArray();
        for (String[] svc : new String[][] {{"radarr", "7878"}, {"sonarr", "8989"}, {"prowlarr", "9696"}, {"transmission", "9091"}, {"jellyfin", "8096"}}) {
            if (portOpen(svc[1])) running.put(svc[0]);
        }
        o.put("services", running);
        return o;
    }

    private static boolean portOpen(String port) {
        if (hostLookup != null) return false;
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress("127.0.0.1", Integer.parseInt(port)), 300);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    /** Paths that would hand out a service's API key or change its security. */
    static boolean blocked(String rest) {
        String r = rest.toLowerCase(Locale.ROOT);
        return r.startsWith("/config/host") || r.startsWith("/config/security") || r.startsWith("/system/backup/restore")
                || r.contains("initialize.json") || r.startsWith("/system/shutdown") || r.startsWith("/system/restart");
    }

    private void proxy(Socket sock, Context c, String id, int svcPort, String apiBase, String rest, String query,
                       String method, String contentType, byte[] body) throws Exception {
        boolean cover = rest.startsWith("/MediaCover/");
        if (!cover && !rest.startsWith("/api/")) rest = apiBase + rest; // clients may leave out the /api/v3 prefix
        if (!cover && blocked(rest.replaceFirst("^/api/v\\d+", ""))) {
            write(sock, 403, "text/plain", "refused".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String key = keyLookup != null ? keyLookup.apply(id) : lookupKey(c, id);
        if (key == null || key.isEmpty()) {
            write(sock, 503, "application/json", "{\"error\":\"service not ready\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String base = hostLookup != null ? hostLookup.apply(id) : "http://127.0.0.1:" + svcPort;
        HttpURLConnection u = null;
        try {
            u = (HttpURLConnection) new URL(base + rest + query).openConnection();
            u.setConnectTimeout(4000);
            u.setReadTimeout(120000);
            u.setInstanceFollowRedirects(false);
            u.setRequestMethod(method);
            u.setRequestProperty("X-Api-Key", key);
            u.setRequestProperty("Accept", "application/json, image/*");
            if (body.length > 0 || method.equals("POST") || method.equals("PUT")) {
                u.setDoOutput(true);
                u.setRequestProperty("Content-Type", contentType);
                try (OutputStream os = u.getOutputStream()) { os.write(body); }
            }
            int code;
            try { code = u.getResponseCode(); } catch (java.net.ConnectException e) {
                write(sock, 502, "application/json", "{\"error\":\"service is not running\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            InputStream is = code >= 400 ? u.getErrorStream() : u.getInputStream();
            byte[] data = is == null ? new byte[0] : readAll(is, 64 * 1024 * 1024);
            String type = u.getContentType();
            write(sock, code, type == null ? "application/json" : type, data);
        } finally {
            if (u != null) u.disconnect();
        }
    }

    private void transmission(Socket sock, Context c, String method, byte[] body) throws Exception {
        if (!"POST".equals(method)) { write(sock, 405, "text/plain", "POST only".getBytes(StandardCharsets.UTF_8)); return; }
        JSONObject req = new JSONObject(new String(body, StandardCharsets.UTF_8));
        String m = req.optString("method");
        if (m.isEmpty()) { write(sock, 400, "text/plain", "method missing".getBytes(StandardCharsets.UTF_8)); return; }
        try {
            JSONObject res = TransmissionApi.get(c).rpc(m, req.optJSONObject("arguments"));
            write(sock, 200, "application/json", new JSONObject().put("result", "success").put("arguments", res).toString().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            write(sock, 502, "application/json", new JSONObject().put("result", String.valueOf(t.getMessage())).toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String lookupKey(Context c, String id) {
        try {
            return MediaServiceManager.getInstance(c).getServiceApiKey(id);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ small helpers

    private static void notFound(Socket sock) throws Exception { write(sock, 404, "text/plain", "not found".getBytes(StandardCharsets.UTF_8)); }

    private static void write(Socket sock, int status, String type, byte[] body) throws Exception {
        OutputStream o = sock.getOutputStream();
        String head = "HTTP/1.1 " + status + " " + reason(status) + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        o.write(head.getBytes(StandardCharsets.UTF_8));
        o.write(body);
        o.flush();
    }

    private static String reason(int s) {
        switch (s) {
            case 200: return "OK";
            case 201: return "Created";
            case 202: return "Accepted";
            case 204: return "No Content";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 409: return "Conflict";
            case 413: return "Payload Too Large";
            case 502: return "Bad Gateway";
            case 503: return "Service Unavailable";
            default: return "Status";
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int ch;
        while ((ch = in.read()) >= 0) {
            if (ch == '\n') break;
            if (ch != '\r') b.write(ch);
            if (b.size() > 16 * 1024) throw new IllegalStateException("line too long");
        }
        return ch < 0 && b.size() == 0 ? null : b.toString("UTF-8");
    }

    private static byte[] readAll(InputStream in, int max) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > max) throw new IllegalStateException("response too large");
        }
        return out.toByteArray();
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) return false;
        int r = 0;
        for (int i = 0; i < a.length(); i++) r |= a.charAt(i) ^ b.charAt(i);
        return r == 0;
    }
}
