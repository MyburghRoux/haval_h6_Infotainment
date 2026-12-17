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
 */
final class PopupGuard {
    static final String KEY = "home_widget_hvac_create";
    static final int WIDGET_SHOWING = 2;
    private static final String SAVED = "popup.saved";

    private final ContentResolver cr;
    private final SharedPreferences prefs;

    PopupGuard(Context ctx, SharedPreferences prefs) { this.cr = ctx.getContentResolver(); this.prefs = prefs; }

    /** H6 Dash came to the front. */
    void engage() {
        try {
            int now = Settings.System.getInt(cr, KEY, 0);
            if (!prefs.contains(SAVED)) prefs.edit().putInt(SAVED, now).commit();
            if (now != WIDGET_SHOWING) Settings.System.putInt(cr, KEY, WIDGET_SHOWING);
            Log.i(Pal.TAG, "popup guard on (was " + now + ")");
        } catch (Throwable t) { Log.w(Pal.TAG, "popup guard: " + t); }
    }

    /** H6 Dash left the front: the car's own value goes back. */
    void release() {
        try {
            if (!prefs.contains(SAVED)) return;
            int was = prefs.getInt(SAVED, 0);
            Settings.System.putInt(cr, KEY, was);
            prefs.edit().remove(SAVED).commit();
            Log.i(Pal.TAG, "popup guard off (back to " + was + ")");
        } catch (Throwable t) { Log.w(Pal.TAG, "popup guard: " + t); }
    }
}
