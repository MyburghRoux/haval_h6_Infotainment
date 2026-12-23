package com.haval.h6dash;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

/**
 * Keeps the car's climate screen from popping up over H6 Dash (driver's yes, 2026-12-17).
 *
 * The car's system UI opens its climate screen when the climate module asks for it (HVAC function
 * 1 = 2), except while Settings.System "home_widget_hvac_create" is 2: the GWM launcher sets that when
 * its climate widget is on screen, since the widget already shows the climate settings (systemui
 * com.gwmv3.vehicle.Vehicle; confirmed in the car's log 2026-12-16). H6 Dash sets it to 2 while it is
 * in front and puts the old value back when it leaves. The old value is kept in prefs too, so a crash
 * is mended the next time H6 Dash comes and goes. Nothing is disabled; the car's climate button still
 * opens the climate screen.
 *
 * The car's volume popup the same way (driver, 2026-12-19: it still popped up with the steering wheel
 * buttons): Settings.System "def_audio_focused_hmi" = 1 while H6 Dash is in front, as the car's own audio
 * settings screen does while it is open; the header's VOL shows the level instead. That screen puts it back to 0 when
 * it closes, which can be just after H6 Dash came to the front (driver, 2026-12-23: the popup was back), so both
 * values are watched and set again while H6 Dash is in front.
 */
final class PopupGuard {
    static final String KEY = "home_widget_hvac_create";
    static final int WIDGET_SHOWING = 2;
    private static final String SAVED = "popup.saved", VOL_SAVED = "popup.volSaved";

    private final ContentResolver cr;
    private final SharedPreferences prefs;

    PopupGuard(Context ctx, SharedPreferences prefs) { this.cr = ctx.getContentResolver(); this.prefs = prefs; }

    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable again = new Runnable() { public void run() { hold(); } };
    private android.database.ContentObserver watch;
    private void hold() {
        if (watch == null) return;
        try {
            if (Settings.System.getInt(cr, KEY, 0) != WIDGET_SHOWING) Settings.System.putInt(cr, KEY, WIDGET_SHOWING);
            if (Settings.System.getInt(cr, Controls.AUDIO_HMI, 0) != 1) Settings.System.putInt(cr, Controls.AUDIO_HMI, 1);
        } catch (Throwable t) { L.w("popup guard: " + t); }
    }
    private void watch(boolean on) {
        try {
            h.removeCallbacks(again);
            if (watch != null) { cr.unregisterContentObserver(watch); watch = null; }
            if (!on) return;
            watch = new android.database.ContentObserver(h) {
                @Override public void onChange(boolean self) { h.removeCallbacks(again); h.postDelayed(again, 150); }
            };
            cr.registerContentObserver(Settings.System.getUriFor(KEY), false, watch);
            cr.registerContentObserver(Settings.System.getUriFor(Controls.AUDIO_HMI), false, watch);
        } catch (Throwable t) { L.w("popup guard: " + t); }
    }

    /** H6 Dash came to the front. */
    void engage() {
        try {
            int now = Settings.System.getInt(cr, KEY, 0);
            if (!prefs.contains(SAVED)) prefs.edit().putInt(SAVED, now).commit();
            if (now != WIDGET_SHOWING) Settings.System.putInt(cr, KEY, WIDGET_SHOWING);
            L.i("popup guard on (was " + now + ")");
        } catch (Throwable t) { L.w("popup guard: " + t); }
        try {
            // goes back to 0, the car's normal: a 1 found here is the car's own sound screen, just closing
            prefs.edit().putInt(VOL_SAVED, 0).commit();
            Settings.System.putInt(cr, Controls.AUDIO_HMI, 1);
        } catch (Throwable t) { L.w("volume popup guard: " + t); }
        watch(true);
    }

    /** H6 Dash left the front: the car's own value goes back. */
    void release() {
        watch(false);
        try {
            if (prefs.contains(VOL_SAVED)) {
                Settings.System.putInt(cr, Controls.AUDIO_HMI, prefs.getInt(VOL_SAVED, 0));
                prefs.edit().remove(VOL_SAVED).commit();
            }
        } catch (Throwable t) { L.w("volume popup guard: " + t); }
        try {
            if (!prefs.contains(SAVED)) return;
            int was = prefs.getInt(SAVED, 0);
            Settings.System.putInt(cr, KEY, was);
            prefs.edit().remove(SAVED).commit();
            L.i("popup guard off (back to " + was + ")");
        } catch (Throwable t) { L.w("popup guard: " + t); }
    }
}
