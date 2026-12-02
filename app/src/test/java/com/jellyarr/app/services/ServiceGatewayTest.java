package com.jellyarr.app.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** The gateway over real HTTP against a fake Radarr: key check, API key injection, blocked paths. */
public class ServiceGatewayTest {

    /** A Context with in-memory preferences (the SDK stubs return defaults, so nothing else is needed). */
    private static final class FakeContext extends ContextWrapper {
        private final Map<String, Object> values = new HashMap<>();
        private final SharedPreferences prefs = new SharedPreferences() {
            @Override public Map<String, ?> getAll() { return new HashMap<>(values); }
            @Override public String getString(String k, String d) { Object v = values.get(k); return v instanceof String ? (String) v : d; }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return d; }
            @Override public int getInt(String k, int d) { Object v = values.get(k); if (v != null && !(v instanceof Integer)) throw new ClassCastException(); return v == null ? d : (Integer) v; }
            @Override public long getLong(String k, long d) { Object v = values.get(k); return v instanceof Long ? (Long) v : d; }
            @Override public float getFloat(String k, float d) { return d; }
            @Override public boolean getBoolean(String k, boolean d) { Object v = values.get(k); return v instanceof Boolean ? (Boolean) v : d; }
            @Override public boolean contains(String k) { return values.containsKey(k); }
            @Override public Editor edit() {
                return new Editor() {
                    private final Map<String, Object> pending = new HashMap<>();
                    @Override public Editor putString(String k, String v) { pending.put(k, v); return this; }
                    @Override public Editor putStringSet(String k, Set<String> v) { return this; }
                    @Override public Editor putInt(String k, int v) { pending.put(k, v); return this; }
                    @Override public Editor putLong(String k, long v) { pending.put(k, v); return this; }
                    @Override public Editor putFloat(String k, float v) { return this; }
                    @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); return this; }
                    @Override public Editor remove(String k) { pending.put(k, null); return this; }
                    @Override public Editor clear() { values.clear(); return this; }
                    @Override public boolean commit() { apply(); return true; }
                    @Override public void apply() {
                        for (Map.Entry<String, Object> e : pending.entrySet()) {
                            if (e.getValue() == null) values.remove(e.getKey()); else values.put(e.getKey(), e.getValue());
                        }
                    }
                };
            }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        };

        FakeContext() { super(null); }
        @Override public Context getApplicationContext() { return this; }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) { return prefs; }
    }


    private ServerSocket upstream;
    private final CopyOnWriteArrayList<String> seen = new CopyOnWriteArrayList<>();
    private Context ctx;
    private String key;
    private int port;

    @Before
    public void setUp() throws Exception {
        upstream = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            while (!upstream.isClosed()) {
                try {
                    final Socket s = upstream.accept();
                    new Thread(() -> {
                        try (Socket sock = s) {
                            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(sock.getInputStream()));
                            String line = r.readLine();
                            StringBuilder hdr = new StringBuilder();
                            String h;
                            int len = 0;
                            while ((h = r.readLine()) != null && !h.isEmpty()) {
                                hdr.append(h.toLowerCase()).append('|');
                                if (h.toLowerCase().startsWith("content-length:")) len = Integer.parseInt(h.substring(15).trim());
                            }
                            char[] b = new char[len];
                            int off = 0;
                            while (off < len) { int n = r.read(b, off, len - off); if (n < 0) break; off += n; }
                            seen.add(line + " " + hdr + " body=" + new String(b));
                            byte[] out = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                            OutputStream o = sock.getOutputStream();
                            o.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + out.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                            o.write(out);
                            o.flush();
                        } catch (Throwable ignored) { }
                    }).start();
                } catch (Throwable e) { return; }
            }
        });
        t.setDaemon(true);
        t.start();
        ServiceGateway.keyLookup = id -> "radarr".equals(id) ? "SECRET-RADARR-KEY" : null;
        ServiceGateway.hostLookup = id -> "http://127.0.0.1:" + upstream.getLocalPort();
        ctx = new FakeContext();
        key = ServiceGateway.getKey(ctx);
        ServiceGateway.getInstance().start(ctx, 0);
        port = ServiceGateway.getInstance().getPort();
    }

    @After
    public void tearDown() throws Exception {
        ServiceGateway.getInstance().stop();
        upstream.close();
        ServiceGateway.keyLookup = null;
        ServiceGateway.hostLookup = null;
    }

    private int status(String method, String path, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(3000);
        c.setReadTimeout(10000);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = c.getOutputStream()) { os.write(body.getBytes(StandardCharsets.UTF_8)); }
        }
        return c.getResponseCode();
    }

    @Test
    public void wrongKeyGetsNotFoundAndNothingReachesTheService() throws Exception {
        assertEquals(404, status("GET", "/wrongkey/radarr/movie", null));
        assertEquals(404, status("GET", "/" + key + "x/radarr/movie", null));
        assertTrue(seen.isEmpty());
    }

    @Test
    public void apiKeyIsAddedHereAndPrefixIsOptional() throws Exception {
        assertEquals(200, status("GET", "/" + key + "/radarr/movie?x=1", null));
        assertEquals(200, status("GET", "/" + key + "/radarr/api/v3/movie/lookup?term=a", null));
        assertEquals(2, seen.size());
        assertTrue(seen.get(0), seen.get(0).startsWith("GET /api/v3/movie?x=1 "));
        assertTrue(seen.get(0), seen.get(0).contains("x-api-key: secret-radarr-key"));
        assertTrue(seen.get(1), seen.get(1).startsWith("GET /api/v3/movie/lookup?term=a "));
    }

    @Test
    public void bodyIsForwardedOnPost() throws Exception {
        assertEquals(200, status("POST", "/" + key + "/radarr/movie", "{\"tmdbId\":603}"));
        assertTrue(seen.get(0), seen.get(0).contains("body={\"tmdbId\":603}"));
    }

    @Test
    public void callsThatRevealTheApiKeyAreRefused() throws Exception {
        assertEquals(403, status("GET", "/" + key + "/radarr/config/host", null));
        assertEquals(403, status("GET", "/" + key + "/radarr/api/v3/config/host", null));
        assertEquals(403, status("GET", "/" + key + "/radarr/initialize.json", null));
        assertTrue(seen.isEmpty());
    }

    @Test
    public void serviceWithoutKeyIsNotReady() throws Exception {
        assertEquals(503, status("GET", "/" + key + "/sonarr/series", null));
    }

    @Test
    public void pingNeedsNoServiceAndTraversalIsRefused() throws Exception {
        assertEquals(200, status("GET", "/" + key + "/ping", null));
        assertEquals(404, status("GET", "/" + key + "/radarr/../../etc/passwd", null));
    }
}
