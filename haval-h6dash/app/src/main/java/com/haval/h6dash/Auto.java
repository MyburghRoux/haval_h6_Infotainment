package com.haval.h6dash;

import android.content.SharedPreferences;
import android.util.Log;

/**
 * Automations the driver switches on (2026-12-17), once per drive:
 *  - Remember drive mode: the mode last chosen comes back at the next start (the car starts in Standard).
 *  - Automatic heating: below a set outside temperature, the driver's seat heat comes on at the start.
 *    (This H6 has no steering wheel heat: coding SteeringHeating 0, the driver confirmed.) Each is done once a drive; whatever the driver changes after that stays.
 * Writes go through Controls.auto (same allow-list, no Controls switch needed: these toggles are the
 * driver's yes), only while parked. State is per process, so the screen and the background service
 * never both act on one drive.
 */
final class Auto {
    private Auto() {}

    static final String K_MODE = "auto.mode", K_MODE_SAVED = "auto.mode.saved";
    /** Hot-day air dump (driver's yes, 2026-12-18): sunroof tilted for a minute at a hot start, then closed. */
    static final String K_HOT = "auto.hot";
    static final double HOT_C = 30;
    static final long HOT_OPEN_MS = 60000;
    static final double HOT_CLOSE_KMH = 30;
    static boolean hotOn(SharedPreferences p) { return p.getBoolean(K_HOT, true); }
    private static boolean hotDone;
    private static long hotOpenedAt;
    static final String K_HEAT = "auto.heat", K_HEAT_BELOW = "auto.heat.below", K_HEAT_SEAT = "auto.heat.seat";
    static final int HEAT_BELOW_DEF = 10, HEAT_SEAT_DEF = 2, BELOW_MIN = -10, BELOW_MAX = 25;
    /** How long after the start to wait for the drive mode / outside temperature before giving up on this drive. */
    static final long WAIT_MS = 90000;
    /** Shorter in tests. */
    static long saveAfterMs = 15000;

    private static boolean cycleOn, modeDone, heatDone;
    private static long onAt, modeDoneAt;
    /** Last thing done, for the settings card. */
    static volatile String last = "";

    static boolean modeOn(SharedPreferences p) { return p.getBoolean(K_MODE, false); }
    static boolean heatOn(SharedPreferences p) { return p.getBoolean(K_HEAT, false); }
    static int savedMode(SharedPreferences p) { return p.getInt(K_MODE_SAVED, -1); }
    static int below(SharedPreferences p) { return p.getInt(K_HEAT_BELOW, HEAT_BELOW_DEF); }
    static int seatLevel(SharedPreferences p) { return p.getInt(K_HEAT_SEAT, HEAT_SEAT_DEF); }

    /** Engine on: ignition ON/START, or (no ignition signal) the engine turning. */
    static boolean running(Car c) {
        return c.ignition >= 4 || (c.ignition < 0 && !Double.isNaN(c.rpm) && c.rpm > 300);
    }

    static boolean validMode(int m) { for (int x : Car.MODES) if (x == m) return true; return false; }

    /** From the car's poll loop, about once a second. */
    static synchronized void tick(Car c) {
        if (c.demo) return;
        // Only the newest Car runs the automations: while the screen and the background service hand over,
        // a second one that can't see the ignition yet would read "engine off" and start the drive again.
        if (owner != null && owner != c) return;
        long now = System.currentTimeMillis();
        if (!running(c)) {
            if (hotOpenedAt > 0) hotClose(c, "engine off");
            cycleOn = false; modeDone = heatDone = hotDone = false; return;
        }
        if (!cycleOn) {
            cycleOn = true; onAt = now; modeDoneAt = 0;
            boolean moving = !Double.isNaN(c.speedKmh) && c.speedKmh > 3;
            // Opened mid-drive: leave this drive as it is.
            modeDone = heatDone = hotDone = moving;
            if (moving) modeDoneAt = now;
            Log.i(Pal.TAG, "auto: engine on" + (moving ? " (already moving: nothing this drive)" : ""));
        }
        SharedPreferences p = c.prefs;
        mode(c, p, now);
        heat(c, p, now);
        hot(c, p, now);
    }

    private static void hot(Car c, SharedPreferences p, long now) {
        if (hotOpenedAt > 0) {
            double v = c.speedKmh;
            if (now - hotOpenedAt > HOT_OPEN_MS) hotClose(c, "after a minute");
            else if (!Double.isNaN(v) && v > HOT_CLOSE_KMH) hotClose(c, "driving off");
            return;
        }
        if (hotDone) return;
        if (!hotOn(p) || !c.roofFitted) { hotDone = true; return; }
        double out = c.outsideC;
        if (Double.isNaN(out) || c.roof == null) { if (now - onAt > WAIT_MS) hotDone = true; return; }
        hotDone = true;
        if (out < HOT_C) return;
        if (c.roof != Car.ROOF_CLOSE) { last = "Hot day: sunroof was already open"; return; }
        if (!c.controls.parked()) { last = "Hot day: already moving"; return; }
        c.controls.auto("Hot day: sunroof tilted to let the heat out", Car.F_ROOF, Car.ROOF_TILT);
        hotOpenedAt = now;
        last = String.format(java.util.Locale.US, "Hot day (%.0f °C): sunroof tilted for a minute", out);
    }

    private static void hotClose(Car c, String why) {
        hotOpenedAt = 0;
        c.controls.autoCloseRoof("Hot day: sunroof closed (" + why + ")");
        last = "Hot day: sunroof aired for a minute, closed";
    }

    private static void mode(Car c, SharedPreferences p, long now) {
        if (!modeOn(p)) { modeDone = true; if (modeDoneAt == 0) modeDoneAt = now; return; }
        int cur = c.driveMode;
        if (!modeDone) {
            if (cur < 0 && now - onAt < WAIT_MS) return;
            modeDone = true; modeDoneAt = now;
            int want = savedMode(p);
            if (cur >= 0 && validMode(want) && cur != want) {
                if (!c.controls.parked()) { last = "Drive mode not restored: already moving"; return; }
                last = "Drive mode back to " + c.modeName(want);
                c.controls.auto("Remembered drive mode " + c.modeName(want), Car.F_DRIVE_MODE, want);
            }
            return;
        }
        // After the restore has had time to show, keep whatever the driver picks.
        if (now - modeDoneAt > saveAfterMs && validMode(cur) && cur != savedMode(p)) {
            p.edit().putInt(K_MODE_SAVED, cur).apply();
            Log.i(Pal.TAG, "auto: drive mode " + cur + " remembered");
        }
    }

    private static void heat(Car c, SharedPreferences p, long now) {
        if (heatDone) return;
        if (!heatOn(p)) { heatDone = true; return; }
        double out = c.outsideC;
        if (Double.isNaN(out) || c.seatHeatD == null) { if (now - onAt > WAIT_MS) heatDone = true; return; }
        heatDone = true;
        if (out > below(p)) { Log.i(Pal.TAG, "auto: " + out + " °C outside, no heating"); return; }
        if (!c.controls.parked()) { last = "Heating not started: already moving"; return; }
        int lvl = Math.max(1, Math.min(3, seatLevel(p)));
        if (c.seatHeatD != 0) { last = "Cold start: seat heat was already on"; return; }
        c.controls.auto("Cold start: seat heat " + lvl, Car.F_SEAT_HEAT_D, lvl);
        last = String.format(java.util.Locale.US, "Cold start (%.0f °C): seat heat %d on", out, lvl);
    }

    /** For tests: forget the current drive. */
    private static Car owner;
    /** Whether c runs the automations now (none claimed yet counts too). */
    static synchronized boolean owns(Car c) { return !c.demo && (owner == null || owner == c); }
    /** The Car that just started takes over the automations (the drive's state carries on). */
    static synchronized void claim(Car c) { if (!c.demo) owner = c; }
    /** A stopped Car lets go, so the next one to tick takes over. */
    static synchronized void release(Car c) { if (owner == c) owner = null; }

    static synchronized void reset() {
        ClimateAuto.reset(); cycleOn = modeDone = heatDone = hotDone = false; hotOpenedAt = 0; onAt = modeDoneAt = 0; last = ""; }
}
