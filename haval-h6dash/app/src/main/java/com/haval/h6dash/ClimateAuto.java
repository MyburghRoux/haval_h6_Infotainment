package com.haval.h6dash;

import android.content.SharedPreferences;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Comfort › Auto climate (driver's picks 101, 108, 109, 112 on 2026-12-18; each has its own switch):
 *  - Arrive cool: a hot start gets A/C on, 16 °C and fan 6 for two minutes, then the driver's own
 *    temperature and fan come back. Anything the driver changes in between is left as it is.
 *  - Recirculate in tunnels: the GPS dropping out while driving (a tunnel) switches to recirculate until
 *    it's back; spots the driver saved (smoke, a dump, a factory) do the same within 300 m.
 *  - Recirculate on dust: while Road watch reads a rough (gravel) surface; fresh air after a minute of tar.
 *  - Sunshade: sun high and hot outside closes the sunshade once a drive; reopened, it stays open.
 * Climate writes go through Controls' allow-list and read-back as automation sends. Recirculation is
 * shared: switched back only if this class switched it on, and the driver switching it off wins until
 * the reasons have passed.
 */
final class ClimateAuto {
    private ClimateAuto() {}

    /** Kept across engine off and restarts: recirculation was switched on here and is still to be switched back. */
    static final String K_OWN = "clim.own";
    static final String K_COOL = "clim.cool", K_TUNNEL = "clim.tunnel", K_DUST = "clim.dust", K_SHADE = "clim.shade", K_SPOTS = "clim.spots";
    static boolean on(SharedPreferences p, String k) { return p.getBoolean(k, false); }   // off until chosen (Auto.defaults)

    // Arrive cool
    static final double COOL_C = 28;
    static final int COOL_TENTHS = 160, COOL_FAN = 6;
    static final long COOL_MS = 120000, WAIT_MS = 90000;
    /** With a park file: cool when the cabin is estimated this hot, for longer the hotter it got (1 to 5 min). */
    static final double CABIN_HOT_C = 30;
    static final long COOL_MIN_MS = 60000, COOL_MAX_MS = 300000;
    static final String K_COOL_MS = "clim.coolMs";
    private static volatile long coolMs = COOL_MS;
    // Tunnels and saved spots
    static final double TUNNEL_KMH = 30;
    static final long TUNNEL_LOST_MS = 4000, TUNNEL_BACK_MS = 5000, TUNNEL_MAX_MS = 10 * 60000, FIX_RECENT_MS = 30000;
    static final double SPOT_M = 300;
    static final int SPOTS_MAX = 30;
    // Dust
    static final long DUST_CLEAR_MS = 60000;
    static final double DUST_KMH = 10;
    // Sunshade
    static final double SHADE_C = 28, SHADE_SUN_DEG = 50;
    static final long SHADE_AFTER_MS = 60000;

    static final int R_TUNNEL = 1, R_SPOT = 2, R_DUST = 4;

    private static boolean cycleOn, coolDone, shadeDone;
    private static long onAt; private static volatile long coolAt;
    private static int coolWasTenths = -1, coolWasFan = -1;
    /** The passenger's own temperature with dual zone on (-1: follows the driver's), and whether AUTO was on (2026-12-22). */
    private static int coolWasPass = -1;
    private static boolean coolWasAuto;
    private static volatile int reasons;
    private static volatile boolean ownRecirc; private static boolean overridden;
    private static long recircAt, lostAt, backAt, tunnelAt; private static volatile long smoothAt;
    /** What each did last, for the page. */
    static volatile String lastCool = "", lastRecirc = "", lastShade = "";

    /** From the car's poll loop, about once a second (only the Car that owns the automations). */
    static final String K_COOL_AT = "clim.coolAt", K_COOL_T = "clim.coolT", K_COOL_F = "clim.coolF",
            K_COOL_P = "clim.coolP", K_COOL_AUTO = "clim.coolAuto";
    /** The driver's own temperature and fan from the drive so far (never the cool-down's), and a hand-back left undone at engine off. */
    static final String K_OWN_T = "clim.ownT", K_OWN_F = "clim.ownF", K_LEFT_T = "clim.leftT", K_LEFT_F = "clim.leftF",
            K_LEFT_P = "clim.leftP", K_LEFT_AUTO = "clim.leftAuto";
    private static SharedPreferences.Editor forgetCool(SharedPreferences p) {
        return p.edit().remove(K_COOL_AT).remove(K_COOL_T).remove(K_COOL_F).remove(K_COOL_MS).remove(K_COOL_P).remove(K_COOL_AUTO);
    }
    private static boolean tempOk(int tenths) { return tenths >= Controls.TEMP_MIN && tenths <= Controls.TEMP_MAX; }
    static final long OWN_SETTLE_MS = 20000, BACK_CHECK_MS = 15000;
    private static long backCheckAt;
    private static int backTries;

    static synchronized void tick(Car c) {
        if (c.demo) return;
        long now = System.currentTimeMillis();
        // a cool-down from before a restart still hands the driver's settings back (safeguard, 2026-12-19)
        if (coolAt == 0 && c.prefs.contains(K_COOL_AT)) {
            coolAt = Math.max(1, c.prefs.getLong(K_COOL_AT, now));
            coolWasTenths = c.prefs.getInt(K_COOL_T, -1); coolWasFan = c.prefs.getInt(K_COOL_F, -1);
            coolWasPass = c.prefs.getInt(K_COOL_P, -1); coolWasAuto = c.prefs.getBoolean(K_COOL_AUTO, false);
            coolMs = c.prefs.getLong(K_COOL_MS, COOL_MS);
            L.i("climate auto: cool-down from before a restart, handing back on time");
        }
        if (!Auto.running(c)) {
            if (!Auto.knownOff(c)) return;   // can't tell: change nothing
            if (coolAt > 0) {
                // The climate may not take the fan presses as the engine stops (driver, 2026-12-21: the fan still at 6
                // next time): keep what to hand back, for the next start.
                c.prefs.edit().putInt(K_LEFT_T, coolWasTenths).putInt(K_LEFT_F, coolWasFan).putInt(K_LEFT_P, coolWasPass).putBoolean(K_LEFT_AUTO, coolWasAuto).apply();
                coolBack(c, "engine off");
            }
            backCheckAt = 0;
            if (ownRecirc && c.recirc != null && c.recirc == 1) {
                c.controls.toggle("Engine off: fresh air", Car.H_RECIRC, false, true);
                lastRecirc = "Engine off: back to fresh air";
            }
            cycleOn = false; coolDone = shadeDone = false; reasons = 0; ownRecirc = overridden = false; lostAt = backAt = tunnelAt = smoothAt = 0;
            return;
        }
        if (!cycleOn) {
            cycleOn = true; onAt = now;
            boolean moving = !Double.isNaN(c.speedKmh) && c.speedKmh > 3;
            coolDone = moving || Auto.continuing || !Auto.away;   // opened mid-drive, restarted during it, or never left the car: no cool-down
            if (!Auto.away && !Auto.continuing) lastCool = "Not needed: you didn't leave the car";
            shadeDone = Auto.continuing;
        }
        SharedPreferences p = c.prefs;
        cool(c, p, now);
        rememberOwn(c, p, now);
        int want = 0;
        if (on(p, K_TUNNEL)) want |= tunnel(c, now) | spot(c);
        if (on(p, K_DUST)) want |= dust(c, now);
        recirc(c, want, now);
        shade(c, p, now);
    }

    // ------------------------------------------------------------------ arrive cool
    /**
     * The driver takes over (2026-12-19: "if I change them manually, stop them immediately"). Once the car
     * has shown the cool-down's own 16 °C and fan, any other temperature or fan, the A/C off or the climate
     * off means the driver changed it: Arrive cool stops there and hands nothing back.
     */
    private static boolean coolSeen;
    /** When the readings first stopped matching the cool-down (0: they match). One odd reading isn't the driver. */
    private static long coolOffAt;
    static final long COOL_TAKEOVER_MS = 8000, COOL_BACK_WAIT_MS = 60000;
    private static boolean coolOurs(Car c) {
        return Math.abs(c.tDriver - COOL_TENTHS / 10.0) < 0.3 && Math.abs(c.fan - COOL_FAN) < 0.5
                && (c.ac == null || c.ac == 1) && (c.hvacPower == null || c.hvacPower == 1);
    }

    static int tenthsOf(double t) { return (int) Math.round(t * 2) * 5; }
    static boolean coolLook(int tenths, int fan) { return tenths == COOL_TENTHS && fan == COOL_FAN; }

    /** The driver's own settings, once the climate has settled after the start, outside a cool-down. */
    private static void rememberOwn(Car c, SharedPreferences p, long now) {
        if (coolAt > 0 || backCheckAt > 0 || now - onAt < OWN_SETTLE_MS) return;
        if (Double.isNaN(c.tDriver) || Double.isNaN(c.fan) || c.fan < 1 || (c.hvacPower != null && c.hvacPower == 0)) return;
        int t = tenthsOf(c.tDriver), f = (int) Math.round(c.fan);
        if (t < Controls.TEMP_MIN || t > Controls.TEMP_MAX || coolLook(t, f)) return;
        if (p.getInt(K_OWN_T, -1) != t || p.getInt(K_OWN_F, -1) != f) p.edit().putInt(K_OWN_T, t).putInt(K_OWN_F, f).apply();
    }

    /** After a hand-back: if the car still shows the cool-down's fan, the presses didn't take; send them again (twice at most). */
    private static void checkBack(Car c, long now) {
        if (backCheckAt == 0 || now < backCheckAt) return;
        if (Double.isNaN(c.fan) || Double.isNaN(c.tDriver)) { backCheckAt = now + 2000; c.climateNow(); return; }
        int f = (int) Math.round(c.fan), t = tenthsOf(c.tDriver);
        // AUTO was on: it goes back on and runs the fan itself; the fan speed only if AUTO won't come back
        boolean autoLeft = coolWasAuto && c.auto != null && c.auto == 0 && f == COOL_FAN;
        if (autoLeft && backTries >= 2) { autoLeft = false; coolWasAuto = false; backTries = 1; }
        boolean fanLeft = !coolWasAuto && f == COOL_FAN && coolWasFan >= 1 && coolWasFan != COOL_FAN;
        boolean tempLeft = t == COOL_TENTHS && coolWasTenths >= Controls.TEMP_MIN && coolWasTenths <= Controls.TEMP_MAX && coolWasTenths != COOL_TENTHS;
        boolean passLeft = dualCold(c) && passBack() != COOL_TENTHS;
        if ((!fanLeft && !tempLeft && !autoLeft && !passLeft) || backTries >= 2) {
            if (fanLeft || tempLeft || autoLeft || passLeft) { lastCool = "Cooled down, but the car didn't take your settings back: set them by hand"; L.w("climate auto: " + lastCool); }
            backCheckAt = 0;
            return;
        }
        backTries++;
        L.i("climate auto: hand-back didn't take (fan " + f + ", " + t / 10.0 + " °C), sending again");
        if (tempLeft) c.controls.temp("Arrive cool: back to " + coolWasTenths / 10.0 + " °C", Car.H_T_DRIVER, coolWasTenths, true);
        if (passLeft) c.controls.temp("Arrive cool: passenger back", Car.H_T_PASS, passBack(), true);
        if (autoLeft) c.controls.toggle("Arrive cool: AUTO back", Car.H_AUTO, true, true);
        if (fanLeft) c.controls.fan("Arrive cool: fan back to " + coolWasFan, coolWasFan, true);
        backCheckAt = now + BACK_CHECK_MS;
    }

    /** Dual zone with the passenger's side still at the cool-down's 16 °C. */
    private static boolean dualCold(Car c) { return c.dual != null && c.dual == 1 && Math.abs(c.tPass - COOL_TENTHS / 10.0) < 0.3; }
    /** What the passenger's side goes back to: their own temperature, else the driver's. */
    private static int passBack() { return tempOk(coolWasPass) ? coolWasPass : tempOk(coolWasTenths) ? coolWasTenths : COOL_TENTHS; }

    private static void cool(Car c, SharedPreferences p, long now) {
        checkBack(c, now);
        if (coolAt > 0) {
            boolean unread = Double.isNaN(c.tDriver) || Double.isNaN(c.fan);
            if (unread) c.climateNow();   // just restarted: read the climate now, not in 5 s
            else if (coolOurs(c)) { coolSeen = true; coolOffAt = 0; }
            else if (coolSeen && coolOffAt == 0) { coolOffAt = now; c.climateNow(); }   // check again before calling it the driver
            else if (coolSeen && now - coolOffAt >= COOL_TAKEOVER_MS) {
                coolAt = 0; coolSeen = false; coolOffAt = 0;
                forgetCool(p).apply();
                lastCool = "You changed the climate: Arrive cool stopped, left as you set it";
                L.i("climate auto: " + lastCool);
                return;
            }
            if (now - coolAt >= coolMs) {
                // Hand back only on real readings (driver, 2026-12-21: fan stayed at 6 after the app restarted
                // mid cool-down; the hand-back ran before the climate was read and sent nothing).
                if (unread && now - coolAt < coolMs + COOL_BACK_WAIT_MS) return;
                coolBack(c, "after " + ParkState.span(coolMs));
            }
            return;
        }
        if (coolDone) return;
        if (!on(p, K_COOL)) { coolDone = true; return; }
        double out = c.outsideC, t = c.tDriver, f = c.fan;
        if (Double.isNaN(out) || Double.isNaN(t) || Double.isNaN(f)) { if (now - onAt > WAIT_MS) coolDone = true; return; }
        coolDone = true;
        // What the driver had: the readings, unless they are the start-up zero or a cool-down left over from
        // engine off; then the settings saved from the last drive (driver, 2026-12-21: the fan stayed at 6).
        int nowT = tenthsOf(t), nowF = (int) Math.round(f);
        int leftT = p.getInt(K_LEFT_T, -1), leftF = p.getInt(K_LEFT_F, -1);
        int leftP = p.getInt(K_LEFT_P, -1); boolean leftAuto = p.getBoolean(K_LEFT_AUTO, false);
        p.edit().remove(K_LEFT_T).remove(K_LEFT_F).remove(K_LEFT_P).remove(K_LEFT_AUTO).apply();
        boolean leftover = coolLook(nowT, nowF);
        int wasT = nowT, wasF = nowF;
        if (leftover || nowF < 1 || nowT < Controls.TEMP_MIN || nowT > Controls.TEMP_MAX) {
            int ownT = leftover && leftT > 0 ? leftT : p.getInt(K_OWN_T, -1), ownF = leftover && leftF > 0 ? leftF : p.getInt(K_OWN_F, -1);
            if (ownT >= Controls.TEMP_MIN && ownT <= Controls.TEMP_MAX) wasT = ownT;
            if (ownF >= 1 && ownF <= Controls.FAN_MAX) wasF = ownF;
        }
        int nowP = Double.isNaN(c.tPass) ? -1 : tenthsOf(c.tPass);
        int wasP = leftover && nowP == COOL_TENTHS && tempOk(leftP) ? leftP : c.dual != null && c.dual == 1 && tempOk(nowP) ? nowP : -1;
        boolean wasAuto = c.auto != null && c.auto == 1 || leftover && leftAuto;
        // The cabin estimated from the last park (time parked, the outside air then and now, the sun), or the
        // outside air alone before there's a park file.
        // ... it only adds reasons: hot outside still cools as before (2026-12-19)
        double est = Auto.startCabin;
        if (out < COOL_C && (Double.isNaN(est) || est < CABIN_HOT_C)) {
            if (!Double.isNaN(est)) { lastCool = "Not needed: " + Auto.startNote; L.i("climate auto: " + lastCool); }
            if (leftover && (wasT != nowT || wasF != nowF)) {   // the last hand-back didn't take at engine off: do it now
                coolWasTenths = wasT; coolWasFan = wasF; coolWasPass = wasP; coolWasAuto = wasAuto;
                if (wasT != nowT) c.controls.temp("Arrive cool: back to " + wasT / 10.0 + " °C", Car.H_T_DRIVER, wasT, true);
                if (dualCold(c) && passBack() != COOL_TENTHS) c.controls.temp("Arrive cool: passenger back", Car.H_T_PASS, passBack(), true);
                if (wasAuto) { if (c.auto == null || c.auto == 0) c.controls.toggle("Arrive cool: AUTO back", Car.H_AUTO, true, true); }
                else if (wasF != nowF) c.controls.fan("Arrive cool: fan back to " + wasF, wasF, true);
                backCheckAt = now + BACK_CHECK_MS; backTries = 0;
                lastCool = "Your settings back from the last cool-down";
                L.i("climate auto: " + lastCool);
            }
            return;
        }
        double hot = Double.isNaN(est) ? out + 4 : Math.max(est, out + 4);   // a closed car is a few degrees over the air at least
        coolMs = Math.max(COOL_MIN_MS, Math.min(COOL_MAX_MS, COOL_MIN_MS + Math.round((hot - CABIN_HOT_C) * 15000)));
        coolWasTenths = wasT;
        coolWasFan = wasF;
        coolWasPass = wasP; coolWasAuto = wasAuto;
        if (c.hvacPower != null && c.hvacPower == 0) c.controls.toggle("Arrive cool: climate", Car.H_POWER, true, true);
        if (c.ac == null || c.ac == 0) c.controls.toggle("Arrive cool: A/C", Car.H_AC, true, true);
        c.controls.temp("Arrive cool: 16 °C", Car.H_T_DRIVER, COOL_TENTHS, true);
        if (c.dual != null && c.dual == 1 && !Double.isNaN(c.tPass)) c.controls.temp("Arrive cool: passenger 16 °C", Car.H_T_PASS, COOL_TENTHS, true);
        c.controls.fan("Arrive cool: fan " + COOL_FAN, COOL_FAN, true);
        coolAt = now;
        p.edit().putLong(K_COOL_AT, now).putInt(K_COOL_T, coolWasTenths).putInt(K_COOL_F, coolWasFan).putLong(K_COOL_MS, coolMs)
                .putInt(K_COOL_P, coolWasPass).putBoolean(K_COOL_AUTO, coolWasAuto).apply();
        lastCool = String.format(Locale.US, "%s: A/C at 16 °C, fan %d for %s", Double.isNaN(est) ? String.format(Locale.US, "%.0f °C outside", out) : Auto.startNote, COOL_FAN, ParkState.span(coolMs));
        L.i("climate auto: " + lastCool);
    }

    private static void coolBack(Car c, String why) {
        coolAt = 0; coolSeen = false; coolOffAt = 0;
        forgetCool(c.prefs).apply();
        // Only what still reads as the cool-down goes back: a change by the driver stays.
        boolean tempOurs = Math.abs(c.tDriver - COOL_TENTHS / 10.0) < 0.3, fanOurs = Math.abs(c.fan - COOL_FAN) < 0.5;
        if (tempOurs && coolWasTenths >= Controls.TEMP_MIN && coolWasTenths <= Controls.TEMP_MAX && coolWasTenths != COOL_TENTHS) {
            c.controls.temp("Arrive cool: back to " + coolWasTenths / 10.0 + " °C", Car.H_T_DRIVER, coolWasTenths, true);
        }
        if (tempOurs && dualCold(c) && passBack() != COOL_TENTHS) c.controls.temp("Arrive cool: passenger back", Car.H_T_PASS, passBack(), true);
        // Setting the fan switched AUTO off (seen in the drive log, 2026-12-17): if it was on, it goes back on and runs the fan.
        if (fanOurs && coolWasAuto) { if (c.auto == null || c.auto == 0) c.controls.toggle("Arrive cool: AUTO back", Car.H_AUTO, true, true); }
        else if (fanOurs && coolWasFan >= 1 && coolWasFan <= Controls.FAN_MAX && coolWasFan != COOL_FAN)
            c.controls.fan("Arrive cool: fan back to " + coolWasFan, coolWasFan, true);
        if (tempOurs || fanOurs) { backCheckAt = System.currentTimeMillis() + BACK_CHECK_MS; backTries = 0; }
        lastCool = "Cooled down, then your settings came back (" + why + ")" + (tempOurs && fanOurs ? "" : "; what you changed stayed");
        L.i("climate auto: " + lastCool);
    }

    // ------------------------------------------------------------------ recirculation reasons
    /** A tunnel: the GPS had a fix moments ago and lost it while driving. */
    private static int tunnel(Car c, long now) {
        boolean fresh = c.gpsFresh();
        double v = c.speedKmh;
        boolean held = (reasons & R_TUNNEL) != 0;
        if (held) {
            if (fresh) { if (backAt == 0) backAt = now; if (now - backAt >= TUNNEL_BACK_MS) { lostAt = 0; return 0; } }
            else backAt = 0;
            if (now - tunnelAt > TUNNEL_MAX_MS) { lostAt = 0; return 0; }   // not a tunnel after all (parked in a garage)
            return R_TUNNEL;
        }
        backAt = 0;
        boolean recentFix = c.lastFixMs > 0 && now - c.lastFixMs < FIX_RECENT_MS;
        if (fresh || !recentFix || Double.isNaN(v) || v < TUNNEL_KMH) { lostAt = 0; return 0; }
        if (lostAt == 0) lostAt = now;
        if (now - lostAt < TUNNEL_LOST_MS) return 0;
        tunnelAt = now;
        return R_TUNNEL;
    }

    private static int spot(Car c) {
        if (Double.isNaN(c.lat) || !c.gpsFresh()) return 0;
        for (double[] s : spots(c.prefs)) if (TrackRecorder.metres(c.lat, c.lon, s[0], s[1]) < SPOT_M) return R_SPOT;
        return 0;
    }

    private static int dust(Car c, long now) {
        boolean rough = RoadWatch.get(c.context()).rough && !Double.isNaN(c.speedKmh) && c.speedKmh > DUST_KMH;
        if (rough) { smoothAt = 0; return R_DUST; }
        if ((reasons & R_DUST) == 0) return 0;
        if (smoothAt == 0) smoothAt = now;
        return now - smoothAt < DUST_CLEAR_MS ? R_DUST : 0;
    }

    private static void own(Car c, boolean on) {
        ownRecirc = on;
        if (c.prefs.getBoolean(K_OWN, false) != on) c.prefs.edit().putBoolean(K_OWN, on).apply();
    }

    private static void recirc(Car c, int want, long now) {
        Integer r = c.recirc;   // 1: recirculating
        // The engine went off while this held recirculation (or the app was closed): sort it out now.
        if (reasons == 0 && !ownRecirc && c.prefs.getBoolean(K_OWN, false) && r != null) {
            if (r == 1 && want != 0) { own(c, true); reasons = want; recircAt = now; lastRecirc = why(want) + ": still recirculating"; return; }
            if (r == 1) { c.controls.toggle("Recirculation from the last drive: fresh air", Car.H_RECIRC, false, true); lastRecirc = "Back to fresh air after the last drive"; }
            own(c, false);
            L.i("climate auto: recirculation from the last drive " + (r == 1 ? "switched back" : "already off"));
        }
        if (want != 0 && reasons == 0) {
            overridden = false;
            if (r != null && r == 1) { own(c, false); lastRecirc = why(want) + ": already recirculating"; }
            else {
                c.controls.toggle(why(want) + ": recirculate", Car.H_RECIRC, true, true);
                own(c, true); recircAt = now;
                lastRecirc = why(want) + ": switched to recirculate";
            }
            L.i("climate auto: " + lastRecirc);
        } else if (want != 0 && ownRecirc && !overridden && now - recircAt > 15000 && r != null && r == 0) {
            overridden = true;   // the driver went back to fresh air: leave it
            own(c, false);
            lastRecirc = "You switched to fresh air: left as you set it";
            L.i("climate auto: driver chose fresh air");
        } else if (want == 0 && reasons != 0) {
            if (ownRecirc && r != null && r == 1) {
                c.controls.toggle(why(reasons) + " passed: fresh air", Car.H_RECIRC, false, true);
                lastRecirc = why(reasons) + " passed: back to fresh air";
            } else lastRecirc = why(reasons) + " passed";
            own(c, false); overridden = false;
            L.i("climate auto: " + lastRecirc);
        }
        reasons = want;
    }

    static String why(int r) {
        return (r & R_TUNNEL) != 0 ? "Tunnel" : (r & R_SPOT) != 0 ? "Saved spot" : (r & R_DUST) != 0 ? "Dust road" : "";
    }
    static synchronized int reasons() { return reasons; }

    // ------------------------------------------------------------------ sunshade
    private static void shade(Car c, SharedPreferences p, long now) {
        if (shadeDone) return;
        if (!on(p, K_SHADE) || !c.shadeFitted) { shadeDone = true; return; }
        if (now - onAt < SHADE_AFTER_MS) return;
        double out = c.outsideC, el = sunNow(c, now);
        if (Double.isNaN(out) || Double.isNaN(el) || c.shade == null) return;
        if (out < SHADE_C || el < SHADE_SUN_DEG) return;   // checked again until it's hot and high
        shadeDone = true;
        if (c.shade == Car.ROOF_CLOSE) return;
        c.controls.autoCloseShade("Sunshade closed: sun overhead");
        lastShade = String.format(Locale.US, "Sun %.0f° up, %.0f °C: sunshade closed", el, out);
        L.i("climate auto: " + lastShade);
    }

    static double sunNow(Car c, long now) {
        double lat = c.demo ? TrailLogPage.DEMO_LAT : c.lat, lon = c.demo ? TrailLogPage.DEMO_LON : c.lon;
        return TrailLog.sunElevation(now, lat, lon);
    }

    // ------------------------------------------------------------------ saved spots
    static List<double[]> spots(SharedPreferences p) {
        List<double[]> out = new ArrayList<double[]>();
        String s = p.getString(K_SPOTS, "");
        for (String one : s.split(";")) {
            String[] ll = one.split(",");
            if (ll.length != 2) continue;
            try { out.add(new double[]{Double.parseDouble(ll[0]), Double.parseDouble(ll[1])}); } catch (NumberFormatException ignore) {}
        }
        return out;
    }

    /** Save where the car is now (returns false without a GPS fix). */
    static boolean saveSpot(Car c) {
        if (Double.isNaN(c.lat) || !c.gpsFresh()) return false;
        List<double[]> l = spots(c.prefs);
        for (double[] s : l) if (TrackRecorder.metres(c.lat, c.lon, s[0], s[1]) < SPOT_M) return true;   // already covered
        l.add(new double[]{c.lat, c.lon});
        while (l.size() > SPOTS_MAX) l.remove(0);
        StringBuilder b = new StringBuilder();
        for (double[] s : l) b.append(b.length() > 0 ? ";" : "").append(String.format(Locale.US, "%.5f,%.5f", s[0], s[1]));
        c.prefs.edit().putString(K_SPOTS, b.toString()).apply();
        return true;
    }

    static void forgetSpots(SharedPreferences p) { p.edit().remove(K_SPOTS).apply(); }

    /** What is going on now, for the alerts card on Home (no lock, as Auto.atWork). */
    static void atWork(List<Alerts.Item> l, long now) {
        long at = coolAt, ms = coolMs; int r = reasons;
        if (at > 0) l.add(new Alerts.Item(Alerts.INFO, "Arrive cool: 16 °C, fan " + COOL_FAN, "Then your own settings come back").timer(at + ms, ms));
        if (r != 0 && ownRecirc) {
            long s = smoothAt;
            Alerts.Item i = new Alerts.Item(Alerts.INFO, why(r) + ": recirculating", "Fresh air comes back after it");
            l.add(r == R_DUST && s > 0 ? i.timer(s + DUST_CLEAR_MS, DUST_CLEAR_MS) : i);
        }
    }

    /** For tests. */
    static synchronized void reset() {
        cycleOn = coolDone = shadeDone = coolSeen = false; coolAt = coolOffAt = backCheckAt = 0; backTries = 0; coolWasPass = -1; coolWasAuto = false; reasons = 0; ownRecirc = overridden = false;
        lostAt = backAt = tunnelAt = smoothAt = 0; lastCool = lastRecirc = lastShade = "";
    }
}
