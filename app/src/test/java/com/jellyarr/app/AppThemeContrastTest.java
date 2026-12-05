package com.jellyarr.app;

import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.junit.Test;

/** WCAG AA (4.5:1) for body text, status colours and accents on every surface, in every built-in theme. */
public class AppThemeContrastTest {

    private static void load(int mode, int accent) throws Exception {
        set("mode", mode);
        set("accentIndex", accent);
        set("dark", mode != AppTheme.MODE_LIGHT);
        set("initialized", true);
        Method build = AppTheme.class.getDeclaredMethod("build", android.content.Context.class);
        build.setAccessible(true);
        build.invoke(null, (Object) null);
    }

    private static void set(String name, Object value) throws Exception {
        Field f = AppTheme.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(null, value);
    }

    private static void check(String what, int fg, int bg) {
        float c = AppTheme.contrast(fg, bg);
        assertTrue(what + " contrast " + c + " < 4.5", c >= 4.5f);
    }

    @Test
    public void everyThemeMeetsAA() throws Exception {
        int[] modes = {AppTheme.MODE_LIGHT, AppTheme.MODE_DARK, AppTheme.MODE_AMOLED};
        for (int mode : modes) {
            for (int accent = 0; accent < AppTheme.ACCENT_NAMES.length; accent++) {
                load(mode, accent);
                String id = "mode " + mode + " accent " + AppTheme.ACCENT_NAMES[accent] + ": ";
                int[] surfaces = {AppTheme.bg(), AppTheme.card(), AppTheme.inner()};
                for (int s : surfaces) {
                    check(id + "text", AppTheme.text(), s);
                    check(id + "textSecondary", AppTheme.textSecondary(), s);
                    check(id + "textMuted", AppTheme.textMuted(), s);
                    check(id + "success", AppTheme.success(), s);
                    check(id + "warning", AppTheme.warning(), s);
                    check(id + "danger", AppTheme.danger(), s);
                    check(id + "accent", AppTheme.accent(), s);
                }
                check(id + "onAccent", AppTheme.onAccent(), AppTheme.accent());
                check(id + "onAccentContainer", AppTheme.onAccentContainer(), AppTheme.accentContainer());
            }
        }
    }
}
