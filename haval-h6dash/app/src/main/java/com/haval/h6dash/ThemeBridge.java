package com.haval.h6dash;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The car's theme service (aptiv.thememanager.AptivThemeManager in aptiv.core), used the way the
 * car's own Settings app uses it (DisplayFragment, decoded 2026-12-17): connect, list the local
 * themes, and to switch set the theme's command to "set_theme" and hand it back. The service then
 * switches the head unit and the instrument cluster together. Only Controls calls switchTo().
 */
final class ThemeBridge {
    static final class Theme {
        final int id; final String name, pkg; final Object raw;
        Theme(int id, String name, String pkg, Object raw) { this.id = id; this.name = name; this.pkg = pkg; this.raw = raw; }
    }

    private final Context ctx;
    private volatile Object mgr;
    private volatile String status = "theme service not started";

    ThemeBridge(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    String status() { return status; }

    /** Starts the connection; the service answers a moment later. */
    void connect() {
        if (mgr != null) return;
        // The manager makes its own Handler, so build it on the main thread.
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() { public void run() { connect(); } });
            return;
        }
        try {
            Class<?> c = Class.forName("aptiv.thememanager.AptivThemeManager");
            ServiceConnection sc = new ServiceConnection() {
                public void onServiceConnected(ComponentName n, IBinder b) { status = "theme service connected"; }
                public void onServiceDisconnected(ComponentName n) { status = "theme service disconnected"; }
            };
            Object m = c.getMethod("createThemeManager", Context.class, ServiceConnection.class).invoke(null, ctx, sc);
            if (m == null) { status = "theme service not available"; return; }
            m.getClass().getMethod("connect").invoke(m);
            mgr = m;
            status = "theme service connecting";
        } catch (ClassNotFoundException e) {
            status = "no theme service on this unit";
        } catch (Throwable t) {
            status = "theme service failed: " + CarBridge.why(t);
        }
    }

    boolean ready() {
        Object m = mgr;
        if (m == null) return false;
        try { return Boolean.TRUE.equals(m.getClass().getMethod("isConnected").invoke(m)); } catch (Throwable t) { return false; }
    }

    /** The themes installed on the unit, sorted by id; empty when the service isn't there. */
    List<Theme> themes() {
        List<Theme> out = new ArrayList<Theme>();
        Object m = mgr;
        if (m == null || !ready()) return out;
        try {
            Object map = m.getClass().getMethod("getLocalThemeList").invoke(m);
            if (map instanceof Map) for (Object t : ((Map<?, ?>) map).values()) { Theme x = wrap(t); if (x != null) out.add(x); }
        } catch (Throwable t) { Log.w(Pal.TAG, "themes: " + t); }
        java.util.Collections.sort(out, new java.util.Comparator<Theme>() { public int compare(Theme a, Theme b) { return a.id - b.id; } });
        return out;
    }

    /** The current theme's id, or -1. */
    int current() {
        Object m = mgr;
        if (m == null || !ready()) return -1;
        try { Theme t = wrap(m.getClass().getMethod("getCurrentTheme").invoke(m)); return t == null ? -1 : t.id; }
        catch (Throwable t) { return -1; }
    }

    /** Switch theme. Returns null when the service took the request, else why not. */
    String switchTo(Theme t) {
        Object m = mgr;
        if (m == null || !ready()) return "theme service not connected";
        try {
            Field cmd = t.raw.getClass().getField("mCommand");
            cmd.set(t.raw, "set_theme");
            Method set = m.getClass().getMethod("setTheme", t.raw.getClass());
            return Boolean.TRUE.equals(set.invoke(m, t.raw)) ? null : "the theme service refused it";
        } catch (Throwable e) {
            return CarBridge.why(e);
        }
    }

    private static Theme wrap(Object t) {
        if (t == null) return null;
        try {
            Class<?> c = t.getClass();
            int id = c.getField("mThemeID").getInt(t);
            Object name = c.getField("mThemeName").get(t), pkg = c.getField("mAPKPackageName").get(t);
            return new Theme(id, name == null ? "Theme " + id : String.valueOf(name), pkg == null ? null : String.valueOf(pkg), t);
        } catch (Throwable e) { return null; }
    }

    /** A friendlier name from the package (theme0201 etc.), keeping the car's own name when it has one. */
    static String label(Theme t) {
        String p = t.pkg == null ? "" : t.pkg;
        if (p.endsWith("theme0201")) return "Orange";
        if (p.endsWith("theme0301")) return "Sand";
        if (p.endsWith("theme0302")) return "Blue";
        if (p.endsWith("theme0401")) return "Black & cyan";
        return t.name;
    }
}
