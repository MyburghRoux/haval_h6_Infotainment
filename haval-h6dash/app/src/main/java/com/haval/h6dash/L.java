package com.haval.h6dash;

import android.content.SharedPreferences;
import android.util.Log;

/**
 * H6 Dash's log (driver, 2026-12-19: "no logging unless requested"). Silent unless Diagnostic logging is
 * switched on (Vehicle › Test), so the head unit's log and storage stay quiet in normal use. The per-second
 * drive file follows the same switch. Real errors (Log.e) are always kept.
 */
final class L {
    static final String K_ON = "debug.log";
    static volatile boolean on = Boolean.getBoolean("h6dash.log");   // the desktop tests switch it on

    static void load(SharedPreferences p) { on = on || p.getBoolean(K_ON, false); }
    static void set(SharedPreferences p, boolean v) { on = v; p.edit().putBoolean(K_ON, v).apply(); Log.i(Pal.TAG, "diagnostic logging " + (v ? "on" : "off")); }

    static void i(String m) { if (on) Log.i(Pal.TAG, m); }
    static void w(String m) { if (on) Log.w(Pal.TAG, m); }
    static void w(String m, Throwable t) { if (on) Log.w(Pal.TAG, m, t); }
}
