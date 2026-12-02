package com.jellyarr.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.jellyarr.app.model.ManagedService;
import com.termux.R;
import com.jellyarr.app.permissions.AppPermissionManager;
import com.jellyarr.app.services.MediaServiceManager;
import com.jellyarr.app.services.ServiceGateway;
import com.jellyarr.app.services.StackPresets;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * First-launch setup of Aurel Server, shown full screen until it is finished. Every service is required.
 *
 * <ol>
 *   <li>Welcome (language)</li>
 *   <li>Permissions (storage is required; battery and notifications are strongly advised)</li>
 *   <li>One account for every service</li>
 *   <li>Download quality</li>
 *   <li>What will be installed</li>
 *   <li>Install and configure: Jellyfin runtime, each service, start, connect them, account, quality and indexers</li>
 *   <li>Done: the pairing link for the Aurel app</li>
 * </ol>
 *
 * Choices are saved as soon as they are made, and the page is remembered, so leaving the app (to grant a
 * permission) or a restart comes back to the same place.
 */
public final class SetupWizard {

    /** What the screen needs from the activity. */
    public interface Host {
        /** Downloads and installs one service (blocking, worker thread). */
        void installService(ManagedService svc, JellyarrActivity.OledProgressDialog progress) throws Exception;
        /** Starts Jellyfin and every installed companion service. */
        void startServer();
        /** Setup is over: remove the wizard and show the app. */
        void onSetupFinished();
    }

    private static final String PREFS = "aurel_setup";
    private static final String[] COMPANIONS = {"transmission", "prowlarr", "radarr", "sonarr", "torrserver"};

    private static final int P_WELCOME = 0, P_PERMS = 1, P_ACCOUNT = 2, P_QUALITY = 3, P_SERVICES = 4, P_INSTALL = 5, P_DONE = 6;
    private static final int PAGES = 7;

    public static boolean isDone(Context c) {
        return prefs(c).getBoolean("done", false);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** A server that is already set up (an update from an earlier build) skips the wizard. */
    public static void markDoneIfAlreadySetUp(Context c) {
        try {
            if (isDone(c) || !JellyfinBootstrapper.isInitialized(c) || !UnifiedAccount.isConfigured(c)) return;
            MediaServiceManager mgr = MediaServiceManager.getInstance(c);
            for (String id : COMPANIONS) {
                ManagedService s = mgr.getService(id);
                if (s == null || !s.isInstalled()) return;
            }
            prefs(c).edit().putBoolean("done", true).apply();
        } catch (Throwable ignored) {}
    }

    private final Activity act;
    private final Host host;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FrameLayout root;
    private final LinearLayout dots;
    private final ScrollView scroll;
    private final LinearLayout body;
    private final Button back;
    private final Button next;
    private int page;
    private boolean installing;

    // install page
    private final List<StepRow> steps = new ArrayList<>();
    private TextView installDetail;
    private ProgressBar installBar;
    private TextView installStats;
    private TextView installPct;

    // account page
    private EditText userField, passField, pass2Field;
    private TextView accountError;

    public SetupWizard(Activity activity, Host host) {
        this.act = activity;
        this.host = host;
        this.page = Math.max(0, Math.min(P_SERVICES, prefs(act).getInt("page", 0)));

        root = new FrameLayout(act);
        root.setBackgroundColor(AppTheme.bg());
        root.setClickable(true); // nothing behind it reacts to touches
        root.setFitsSystemWindows(true); // below the status bar, above the navigation bar

        LinearLayout column = UiKit.column(act);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));

        dots = UiKit.row(act);
        dots.setGravity(Gravity.CENTER);
        dots.setPadding(0, dp(18), 0, dp(6));
        column.addView(dots, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(act);
        scroll.setFillViewport(true);
        body = UiKit.column(act);
        body.setPadding(dp(24), dp(12), dp(24), dp(24));
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bar = UiKit.row(act);
        bar.setPadding(dp(20), dp(10), dp(20), dp(18));
        back = UiKit.outline(act, I18n.tr("Back"), v -> back());
        next = UiKit.primary(act, I18n.tr("Next"), v -> next());
        bar.addView(back, new LinearLayout.LayoutParams(0, dp(52), 1f));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, dp(52), 2f);
        nlp.setMarginStart(dp(12));
        bar.addView(next, nlp);
        column.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        render();
    }

    public View getView() { return root; }

    /** Back gesture: one page back. Returns false when the wizard has nothing to go back to. */
    public boolean onBack() {
        if (installing || page == P_DONE) return true;
        if (page == P_WELCOME) return false;
        back();
        return true;
    }

    /** Coming back to the app (for example after granting a permission). */
    public void onResume() {
        if (page == P_PERMS) render();
    }

    private void back() {
        if (installing || page == P_WELCOME) return;
        go(page - 1);
    }

    private void next() {
        switch (page) {
            case P_PERMS:
                if (!AppPermissionManager.INSTANCE.isStorageGranted(act)) {
                    AppPermissionManager.INSTANCE.requestStorage(act);
                    return;
                }
                break;
            case P_ACCOUNT:
                if (!saveAccount()) return;
                break;
            case P_SERVICES:
                go(P_INSTALL);
                startInstall();
                return;
            case P_INSTALL:
                if (installing) return;
                startInstall(); // "Try again" after a failure
                return;
            case P_DONE:
                prefs(act).edit().putBoolean("done", true).apply();
                host.onSetupFinished();
                return;
            default:
                break;
        }
        go(page + 1);
    }

    private void go(int p) {
        page = p;
        if (p <= P_SERVICES) prefs(act).edit().putInt("page", p).apply();
        render();
        scroll.scrollTo(0, 0);
    }

    // ------------------------------------------------------------------ rendering

    private void render() {
        body.removeAllViews();
        renderDots();
        back.setVisibility(page == P_WELCOME || page >= P_INSTALL ? View.GONE : View.VISIBLE);
        next.setEnabled(true);
        switch (page) {
            case P_WELCOME: renderWelcome(); break;
            case P_PERMS: renderPermissions(); break;
            case P_ACCOUNT: renderAccount(); break;
            case P_QUALITY: renderQuality(); break;
            case P_SERVICES: renderServices(); break;
            case P_INSTALL: renderInstall(); break;
            default: renderDone(); break;
        }
        I18n.attach(root);
    }

    private void renderDots() {
        dots.removeAllViews();
        for (int i = 0; i < PAGES; i++) {
            View d = new View(act);
            boolean on = i == page;
            d.setBackground(UiKit.shape(act, i <= page ? AppTheme.accent() : AppTheme.outline(), 0, 4));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(on ? 22 : 8), dp(8));
            lp.setMargins(dp(3), 0, dp(3), 0);
            dots.addView(d, lp);
        }
        dots.setContentDescription(I18n.tr("Step") + " " + (page + 1) + " / " + PAGES);
    }

    private void heading(String title, String sub) {
        TextView t = UiKit.display(act, I18n.tr(title));
        body.addView(t);
        if (sub != null) {
            TextView s = UiKit.body(act, I18n.tr(sub));
            s.setTextColor(AppTheme.textSecondary());
            s.setPadding(0, dp(8), 0, dp(20));
            body.addView(s);
        }
    }

    private void renderWelcome() {
        ImageView logo = new ImageView(act);
        logo.setImageResource(R.mipmap.ic_launcher_foreground);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(160), dp(160));
        llp.gravity = Gravity.CENTER_HORIZONTAL;
        llp.topMargin = dp(24);
        body.addView(logo, llp);
        TextView name = UiKit.display(act, "Aurel Server");
        name.setGravity(Gravity.CENTER);
        body.addView(name, new LinearLayout.LayoutParams(-1, -2));
        TextView sub = UiKit.body(act, I18n.tr("Your media server: Jellyfin, Radarr, Sonarr, Prowlarr, Transmission and TorrServer on this phone, ready for the Aurel app. Setup takes a few minutes."));
        sub.setGravity(Gravity.CENTER);
        sub.setTextColor(AppTheme.textSecondary());
        sub.setPadding(0, dp(10), 0, dp(28));
        body.addView(sub);

        body.addView(UiKit.overline(act, I18n.tr("Language")));
        LinearLayout langs = UiKit.row(act);
        langs.setPadding(0, dp(8), 0, 0);
        boolean ar = I18n.isArabic();
        TextView en = UiKit.chip(act, "English", !ar);
        TextView arc = UiKit.chip(act, "العربية", ar);
        en.setOnClickListener(v -> setLanguage("en"));
        arc.setOnClickListener(v -> setLanguage("ar"));
        langs.addView(en, UiKit.chipLp(act));
        langs.addView(arc, UiKit.chipLp(act));
        body.addView(langs);
        next.setText(I18n.tr("Start setup"));
    }

    private void setLanguage(String lang) {
        if (lang.equals(I18n.isArabic() ? "ar" : "en")) return;
        I18n.setLanguage(act, lang);
        act.recreate(); // the page is remembered; the wizard comes back in the new language
    }

    private void renderPermissions() {
        heading("Permissions", "The server keeps running in the background and stores media in a shared folder. Grant these so it is not stopped by the system.");
        boolean storage = AppPermissionManager.INSTANCE.isStorageGranted(act);
        boolean battery = AppPermissionManager.INSTANCE.isBatteryOptimizationExempted(act);
        boolean notif = AppPermissionManager.INSTANCE.isNotificationGranted(act);
        body.addView(permRow("All files access", "Required: the media library and downloads live in a shared folder.", storage, true,
                v -> AppPermissionManager.INSTANCE.requestStorage(act)));
        body.addView(permRow("Unrestricted battery", "Keeps the services running with the screen off.", battery, false,
                v -> AppPermissionManager.INSTANCE.requestBatteryOptimizationExemption(act)));
        body.addView(permRow("Notifications", "Shows that the server is running and protects it from being closed.", notif, false,
                v -> AppPermissionManager.INSTANCE.requestNotification(act)));
        body.addView(permRow("Background on this phone", "Some phones (Xiaomi, Vivo, Samsung…) also need the app allowed to auto-start.", false, false,
                v -> AppPermissionManager.INSTANCE.openOemBackgroundSettings(act)));
        next.setText(I18n.tr(storage ? "Next" : "Grant storage access"));
    }

    private View permRow(String title, String desc, boolean granted, boolean required, View.OnClickListener onClick) {
        LinearLayout card = UiKit.card(act);
        LinearLayout row = UiKit.row(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout text = UiKit.column(act);
        TextView t = UiKit.title(act, I18n.tr(title));
        t.setTextSize(16);
        text.addView(t);
        TextView d = UiKit.caption(act, I18n.tr(desc));
        d.setPadding(0, dp(2), 0, 0);
        text.addView(d);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        View action;
        if (granted) {
            action = UiKit.badge(act, I18n.tr("Granted"), AppTheme.success());
        } else {
            Button b = required ? UiKit.primary(act, I18n.tr("Grant"), onClick) : UiKit.tonal(act, I18n.tr(title.startsWith("Background") ? "Open" : "Grant"), onClick);
            action = b;
        }
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, granted ? -2 : dp(40));
        alp.setMarginStart(dp(12));
        row.addView(action, alp);
        card.addView(row);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = dp(10);
        card.setLayoutParams(clp);
        return card;
    }

    private void renderAccount() {
        heading("Your account", "One username and password for Jellyfin, Radarr, Sonarr, Prowlarr and Transmission.");
        userField = field("Username", false);
        passField = field("Password", true);
        pass2Field = field("Repeat the password", true);
        if (UnifiedAccount.isConfigured(act)) {
            userField.setText(UnifiedAccount.getUsername(act));
            passField.setText(UnifiedAccount.getPassword(act));
            pass2Field.setText(UnifiedAccount.getPassword(act));
        }
        body.addView(userField);
        body.addView(passField);
        body.addView(pass2Field);
        accountError = UiKit.caption(act, "");
        accountError.setTextColor(AppTheme.danger());
        accountError.setPadding(0, dp(10), 0, 0);
        body.addView(accountError);
        next.setText(I18n.tr("Next"));
    }

    private EditText field(String hint, boolean password) {
        EditText e = UiKit.input(act, I18n.tr(hint));
        e.setInputType(password ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        e.setTypeface(Typeface.DEFAULT);
        e.setContentDescription(I18n.tr(hint));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        e.setLayoutParams(lp);
        return e;
    }

    private boolean saveAccount() {
        String u = userField.getText().toString().trim(), p = passField.getText().toString(), p2 = pass2Field.getText().toString();
        String err = UnifiedAccount.validate(u, p);
        if (err == null && !p.equals(p2)) err = "The two passwords are not the same.";
        if (err != null) {
            accountError.setText(I18n.tr(err));
            return false;
        }
        UnifiedAccount.save(act, u, p);
        UnifiedAccount.setFirstRunDone(act);
        return true;
    }

    private void renderQuality() {
        heading("Download quality", "What Radarr and Sonarr look for. You can change it later in the settings.");
        String chosen = prefs(act).getString("quality", "balanced");
        String[][] options = {
                {"saver", "Saver · 720p", "Small files, good on phones and slow connections."},
                {"balanced", "Balanced · 1080p", "Full HD. The best fit for most TVs. Recommended."},
                {"high", "High · 4K", "2160p when available, else 1080p. Large files."},
        };
        for (String[] o : options) {
            boolean on = o[0].equals(chosen);
            LinearLayout card = UiKit.card(act);
            card.setBackground(UiKit.pressable(act, on ? AppTheme.accentContainer() : AppTheme.card(), on ? AppTheme.accent() : AppTheme.outline(), 16));
            TextView t = UiKit.title(act, I18n.tr(o[1]));
            t.setTextSize(16);
            card.addView(t);
            TextView d = UiKit.caption(act, I18n.tr(o[2]));
            d.setPadding(0, dp(2), 0, 0);
            card.addView(d);
            card.setClickable(true);
            card.setFocusable(true);
            card.setContentDescription(I18n.tr(o[1]));
            card.setOnClickListener(v -> { prefs(act).edit().putString("quality", o[0]).apply(); render(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(10);
            body.addView(card, lp);
        }
        TextView note = UiKit.caption(act, I18n.tr("Torrent indexers and filters that block fake and camera releases are set up for you."));
        note.setPadding(0, dp(8), 0, 0);
        body.addView(note);
        next.setText(I18n.tr("Next"));
    }

    private void renderServices() {
        heading("Ready to install", "Everything below is installed and connected. Keep the phone on Wi-Fi and plugged in; it downloads about 700 MB.");
        String[][] items = {
                {"Jellyfin", "Your library and player", "jellyfin"},
                {"Radarr", "Movies: finds and downloads them", "radarr"},
                {"Sonarr", "Series: follows new episodes", "sonarr"},
                {"Prowlarr", "Torrent indexers for Radarr and Sonarr", "prowlarr"},
                {"Transmission", "The torrent downloader", "transmission"},
                {"TorrServer", "Streams torrents while they download", "torrserver"},
        };
        for (String[] it : items) {
            LinearLayout row = UiKit.row(act);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(10), 0, dp(10));
            ImageView icon = new ImageView(act);
            icon.setImageResource(logoFor(it[2]));
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
            LinearLayout text = UiKit.column(act);
            text.setPadding(dp(14), 0, dp(14), 0);
            TextView n = UiKit.title(act, it[0]);
            n.setTextSize(16);
            text.addView(n);
            text.addView(UiKit.caption(act, I18n.tr(it[1])));
            row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            body.addView(row);
        }
        File root = MediaStorageManager.getInstance(act).getMediaRoot();
        TextView where = UiKit.caption(act, I18n.tr("Media folder:") + " " + root.getAbsolutePath() + " · " + freeSpace(root) + " " + I18n.tr("free"));
        where.setPadding(0, dp(14), 0, 0);
        body.addView(where);
        next.setText(I18n.tr("Install everything"));
    }

    private int logoFor(String id) {
        switch (id) {
            case "jellyfin": return R.drawable.logo_jellyfin;
            case "radarr": return R.drawable.logo_radarr;
            case "sonarr": return R.drawable.logo_sonarr;
            case "prowlarr": return R.drawable.logo_prowlarr;
            case "transmission": return R.drawable.logo_transmission;
            default: return R.drawable.ic_downloads;
        }
    }

    private static String freeSpace(File f) {
        try {
            File probe = f;
            while (probe != null && !probe.exists()) probe = probe.getParentFile();
            if (probe == null) return "?";
            StatFs s = new StatFs(probe.getAbsolutePath());
            double gb = s.getAvailableBytes() / 1e9;
            return String.format(java.util.Locale.US, "%.1f GB", gb);
        } catch (Throwable t) {
            return "?";
        }
    }

    // ------------------------------------------------------------------ install

    private static final class StepRow {
        final String key;
        final TextView status;
        final TextView label;
        StepRow(String key, TextView status, TextView label) { this.key = key; this.status = status; this.label = label; }
    }

    private void renderInstall() {
        heading("Setting up", "Leave the app open. This takes a few minutes the first time.");
        steps.clear();
        addStep("runtime", "Jellyfin runtime");
        for (String id : COMPANIONS) addStep(id, displayName(id));
        addStep("start", "Starting the services");
        addStep("wire", "Connecting them together");
        addStep("account", "Applying your account");
        addStep("quality", "Quality and indexers");

        LinearLayout box = UiKit.card(act);
        installDetail = UiKit.body(act, "");
        box.addView(installDetail);
        installBar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
        installBar.setMax(100);
        installBar.setIndeterminate(true);
        installBar.setProgressTintList(ColorStateList.valueOf(AppTheme.accent()));
        installBar.setIndeterminateTintList(ColorStateList.valueOf(AppTheme.accent()));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(8));
        blp.topMargin = dp(10);
        box.addView(installBar, blp);
        LinearLayout stats = UiKit.row(act);
        installStats = UiKit.caption(act, "");
        installPct = UiKit.caption(act, "");
        stats.addView(installStats, new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(installPct);
        stats.setPadding(0, dp(6), 0, 0);
        box.addView(stats);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(16);
        body.addView(box, lp);
        next.setText(I18n.tr("Installing…"));
        next.setEnabled(false);
    }

    private void addStep(String key, String label) {
        LinearLayout row = UiKit.row(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));
        TextView st = UiKit.text(act, "○", 18, AppTheme.textMuted(), UiKit.BOLD);
        st.setGravity(Gravity.CENTER);
        row.addView(st, new LinearLayout.LayoutParams(dp(28), -2));
        TextView l = UiKit.body(act, I18n.tr(label));
        l.setTextColor(AppTheme.textSecondary());
        l.setPadding(dp(10), 0, dp(10), 0);
        row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        body.addView(row);
        steps.add(new StepRow(key, st, l));
    }

    private void mark(String key, int state) { // 0 pending, 1 running, 2 done, 3 failed
        ui.post(() -> {
            for (StepRow r : steps) {
                if (!r.key.equals(key)) continue;
                r.status.setText(state == 2 ? "✓" : state == 3 ? "✕" : state == 1 ? "●" : "○");
                r.status.setTextColor(state == 2 ? AppTheme.success() : state == 3 ? AppTheme.danger() : state == 1 ? AppTheme.accent() : AppTheme.textMuted());
                r.label.setTextColor(state == 1 ? AppTheme.text() : AppTheme.textSecondary());
                r.label.setTypeface(state == 1 ? UiKit.BOLD : Typeface.DEFAULT);
            }
        });
    }

    private void detail(String msg) {
        ui.post(() -> {
            if (installDetail != null) installDetail.setText(I18n.tr(msg));
            if (installBar != null) installBar.setIndeterminate(true);
            if (installStats != null) installStats.setText("");
            if (installPct != null) installPct.setText("");
        });
    }

    private static String displayName(String id) {
        switch (id) {
            case "transmission": return "Transmission";
            case "prowlarr": return "Prowlarr";
            case "radarr": return "Radarr";
            case "sonarr": return "Sonarr";
            case "torrserver": return "TorrServer";
            default: return id;
        }
    }

    private void startInstall() {
        if (installing) return;
        installing = true;
        if (page != P_INSTALL) go(P_INSTALL);
        else render();
        final Context app = act.getApplicationContext();
        new Thread(() -> {
            String failed = null;
            try {
                failed = runSteps(app);
            } catch (Throwable t) {
                failed = String.valueOf(t.getMessage());
            }
            final String f = failed;
            ui.post(() -> {
                installing = false;
                if (f == null) {
                    go(P_DONE);
                } else {
                    if (installDetail != null) {
                        installDetail.setText(I18n.tr("Something went wrong:") + " " + f);
                        installDetail.setTextColor(AppTheme.danger());
                    }
                    next.setText(I18n.tr("Try again"));
                    next.setEnabled(true);
                }
            });
        }, "aurel-setup").start();
    }

    /** Runs every step in order; already finished parts are skipped. Returns null, or what failed. */
    private String runSteps(Context app) throws Exception {
        MediaServiceManager mgr = MediaServiceManager.getInstance(app);

        // 1. Jellyfin runtime (unpacked from the app)
        mark("runtime", 1);
        detail("Unpacking the Jellyfin runtime…");
        if (!JellyfinBootstrapper.isInitialized(app)) {
            boolean ok = JellyfinBootstrapper.initializeIfNeeded(app, (msg, pct) -> ui.post(() -> {
                if (installDetail != null) installDetail.setText(I18n.tr(msg));
                if (installBar != null && pct >= 0) { installBar.setIndeterminate(false); installBar.setProgress(pct); }
                if (installPct != null && pct >= 0) installPct.setText(pct + "%");
            }));
            if (!ok) { mark("runtime", 3); return "Jellyfin runtime: " + JellyfinBootstrapper.getLastError(); }
        }
        mark("runtime", 2);

        // 2. Each companion service (downloaded)
        for (String id : COMPANIONS) {
            ManagedService svc = mgr.getService(id);
            if (svc == null) continue;
            mark(id, 1);
            if (!svc.isInstalled()) {
                detail("Downloading " + displayName(id) + "…");
                final CountDownLatch made = new CountDownLatch(1);
                final JellyarrActivity.OledProgressDialog[] holder = new JellyarrActivity.OledProgressDialog[1];
                ui.post(() -> {
                    holder[0] = new JellyarrActivity.OledProgressDialog(null, null, installDetail, installBar, installStats, installPct, null);
                    made.countDown();
                });
                made.await(5, TimeUnit.SECONDS);
                try {
                    host.installService(svc, holder[0]);
                } catch (Throwable t) {
                    mark(id, 3);
                    return displayName(id) + ": " + t.getMessage();
                }
                svc.reconcileInstalledState();
                if (!svc.isInstalled()) { mark(id, 3); return displayName(id) + ": " + I18n.tr("not installed"); }
            }
            mark(id, 2);
        }

        // 3. Start everything and wait until each one answers
        mark("start", 1);
        detail("Starting Jellyfin and the services…");
        ui.post(host::startServer);
        long until = System.currentTimeMillis() + 6 * 60_000L;
        while (System.currentTimeMillis() < until && JellyfinController.getInstance().getState() != JellyfinController.State.RUNNING) {
            Thread.sleep(1500);
        }
        if (JellyfinController.getInstance().getState() != JellyfinController.State.RUNNING) {
            mark("start", 3);
            return "Jellyfin did not start.";
        }
        for (String id : new String[]{"transmission", "prowlarr", "radarr", "sonarr"}) {
            detail("Waiting for " + displayName(id) + "…");
            if (!mgr.waitUntilServiceReady(id, 4 * 60_000L)) { mark("start", 3); return displayName(id) + " did not start."; }
        }
        mark("start", 2);

        // 4. Connect them (Prowlarr -> Radarr/Sonarr, download client, Jellyfin)
        mark("wire", 1);
        detail("Connecting the services…");
        final CountDownLatch wired = new CountDownLatch(1);
        final boolean[] wireOk = {false};
        final String[] wireMsg = {""};
        mgr.autoWireStack((success, msg) -> { wireOk[0] = success; wireMsg[0] = msg; wired.countDown(); }, line -> detail(line));
        wired.await(5, TimeUnit.MINUTES);
        if (!wireOk[0]) { mark("wire", 3); return I18n.tr("Connecting the services:") + " " + wireMsg[0]; }
        mark("wire", 2);

        // 5. One account everywhere
        mark("account", 1);
        detail("Applying your account to every service…");
        UnifiedAccount.applyAll(app, true, (sid, status, message) -> detail(displayName(sid) + ": " + (message != null ? message : status)));
        mark("account", 2);

        // 6. Quality profile, filters and indexers
        mark("quality", 1);
        detail("Setting up quality profiles and indexers…");
        try {
            StackPresets presets = StackPresets.load(app);
            StackPresets.Selection sel = new StackPresets.Selection();
            sel.profileIds.add(prefs(app).getString("quality", "balanced"));
            for (StackPresets.Indexer ix : presets.indexers) if (ix.recommended) sel.indexerIds.add(ix.id);
            for (StackPresets.Format fm : presets.formats) if (fm.defaultOn) sel.filterKeys.add(fm.key);
            presets.apply(app, sel, line -> detail(line));
        } catch (Throwable t) {
            // not fatal: the user can apply presets later from the settings
            detail("Quality presets: " + t.getMessage());
        }
        mark("quality", 2);
        ServiceGateway.getInstance().startIfEnabled(app);
        return null;
    }

    // ------------------------------------------------------------------ done

    private void renderDone() {
        heading("All set", "Your server is running. Install Aurel on your phone, tablet or TV and paste this link in Aurel > Server.");
        TextView link = UiKit.mono(act, ServiceGateway.getPairingLink(act));
        link.setTextIsSelectable(true);
        link.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout box = UiKit.inset(act);
        box.addView(link);
        body.addView(box);
        Button copy = UiKit.tonal(act, I18n.tr("Copy link"), v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("Aurel pairing link", ServiceGateway.getPairingLink(act)));
            android.widget.Toast.makeText(act, I18n.tr("Link copied. Paste it in Aurel > Server."), android.widget.Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(48));
        clp.topMargin = dp(12);
        body.addView(copy, clp);
        TextView later = UiKit.caption(act, I18n.tr("You can find this link later in Settings > Aurel app."));
        later.setPadding(0, dp(12), 0, 0);
        body.addView(later);
        next.setText(I18n.tr("Open Aurel Server"));
    }

    private int dp(int v) { return UiKit.dp(act, v); }
}
