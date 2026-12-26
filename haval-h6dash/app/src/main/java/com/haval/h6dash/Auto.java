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

    /**
     * Automations that move or change something in the car start switched off on a new install (2026-12-22: other H6
     * owners try this on cars it was never tested on). Where H6 Dash was already in use they were on unless switched
     * off, and stay as they were. Written once, before anything reads them.
     */
    static final String K_DEFAULTS = "auto.defaults";
    static final String[] OPT_IN = {"auto.leave", "auto.hot", "clim.cool", "clim.tunnel", "clim.dust", "clim.shade"};
    static synchronized void defaults(SharedPreferences p) {
        if (p.contains(K_DEFAULTS)) return;
        boolean inUse = p.contains("trip.drive.started") || p.contains("tab");
        SharedPreferences.Editor e = p.edit().putInt(K_DEFAULTS, 1);
        for (String k : OPT_IN) if (!p.contains(k)) e.putBoolean(k, inUse);
        e.commit();
        L.i("auto: automations " + (inUse ? "kept as they were" : "off until switched on"));
    }

    static final String K_MODE = "auto.mode", K_MODE_SAVED = "auto.mode.saved";
    /**
     * Drive mode at start (driver, 2026-12-20: "remember" didn't hold; "set it between eco and normal at start of
     * car, and always change it to it"): Off, Normal or Eco, set at every start, parked. The car can put its own
     * mode back a few seconds into the start, so it is set again (up to MODE_TRIES times) until the car has
     * held it for MODE_HOLD_MS.
     *
     * Only once the engine has been started (driver, 2026-12-22: not in Eco although the car said so): with just
     * the power on, which is also how the car comes back about 2 s after switching off, the mode was sent and even
     * read back, and then never again after the real start.
     */
    static final String K_START_MODE = "auto.startMode";
    static final int[] START_MODES = {-1, 0, 6};   // off, Normal, Eco (Car.MODES)
    static final int MODE_TRIES = 4;
    static long modeHoldMs = 20000, modeRetryMs = 6000;   // shorter in tests
    /** Hot-day air dump (driver's yes, 2026-12-18): sunroof tilted for a minute at a hot start, then closed. */
    static final String K_HOT = "auto.hot";
    // Close all when leaving (driver, 2026-12-19: "add a automatic close all when i leave the car"): engine off
    // with a window, the sunroof or (2026-12-20) the sunshade open -> a short countdown in the header (tap to keep them open), then Close
    // all; locking the car while the screen is still on closes them straight away.
    static final String K_LEAVE = "auto.leave";
    static final long LEAVE_MS = 3000;
    static boolean leaveOn(SharedPreferences p) { return p.getBoolean(K_LEAVE, false); }
    /** When the countdown ends (0: none). */
    static volatile long leaveAt;
    private static boolean leaveWasRunning;
    private static Integer leaveLockWas;
    static void leaveCancel() { if (leaveAt > 0) { leaveAt = 0; Car c = owner; if (c != null) leaveNote(c, "you tapped to keep them open"); L.i("auto: leave close cancelled"); } }

    /** Some window, the sunroof or the sunshade can't be read right now. */
    static boolean anyUnread(Car c) {
        if (c.winFitted) for (Integer p : c.winPos) if (p == null) return true;
        return (c.shadeFitted && c.shade == null) || (c.roofFitted && c.roof == null);
    }

    static boolean anyOpen(Car c) {
        if (c.winFitted) for (Integer p : c.winPos) if (p != null && p != Car.POS_UP) return true;
        if (c.shadeFitted && c.shade != null && !"Closed".equals(Car.roofText(c.shade, true))) return true;
        return c.roofFitted && c.roof != null && !"Closed".equals(Car.roofText(c.roof, false));
    }

    /**
     * Whether anything reads open, or null when nothing can be read. At engine off the body readings can drop
     * out (driver, 2026-12-21: switched off with a window open, no countdown): unread counted as closed, so
     * nothing was closed. The last reading from while the engine ran stands in for them.
     */
    static Boolean openNow(Car c) {
        boolean any = false, read = false;
        if (c.winFitted) for (Integer p : c.winPos) if (p != null) { read = true; if (p != Car.POS_UP) any = true; }
        if (c.shadeFitted && c.shade != null) { read = true; if (!"Closed".equals(Car.roofText(c.shade, true))) any = true; }
        if (c.roofFitted && c.roof != null) { read = true; if (!"Closed".equals(Car.roofText(c.roof, false))) any = true; }
        return read ? any : null;
    }
    private static boolean openWhileOn;
    /**
     * Just after switching off the positions are read afresh every second, not taken from up to 5 s before
     * (driver, 2026-12-21: no countdown and the windows stayed open), and an open window found in these
     * seconds still starts the countdown, once. Anything opened later is the driver's choice and stays.
     */
    static final long LEAVE_WATCH_MS = 6000;
    private static long leaveOffAt;
    private static boolean leaveDone;
    /** What happened at the last switch-off, for Settings (kept without Diagnostic logging: one line). */
    static final String K_LEAVE_NOTE = "auto.leaveNote";
    private static String leaveTime = "";
    private static void leaveNote(Car c, String s) {
        String n = "Last switch-off " + leaveTime + ": " + s;
        if (!n.equals(c.prefs.getString(K_LEAVE_NOTE, ""))) { c.prefs.edit().putString(K_LEAVE_NOTE, n).apply(); L.i("auto: " + n); }
    }

    private static void leaveStep(Car c, long now) {
        Integer lk = c.doorsLocked;
        if (running(c)) {
            leaveAt = leaveOffAt = 0; leaveDone = false; leaveWasRunning = true; leaveLockWas = lk;
            Boolean o = openNow(c);
            if (o != null) openWhileOn = o;
            return;
        }
        boolean justOff = leaveWasRunning && knownOff(c);
        if (justOff) { leaveOffAt = now; leaveTime = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date(now)); }
        boolean watching = leaveOffAt > 0 && now - leaveOffAt <= LEAVE_WATCH_MS;
        if (watching || leaveAt > 0) { try { c.readCabin(); lk = c.doorsLocked; } catch (Throwable t) { L.w("auto: cabin at switch-off: " + t); } }
        Boolean o = openNow(c);
        boolean on = leaveOn(c.prefs), open = o != null ? o || (openWhileOn && anyUnread(c)) : openWhileOn;
        if (justOff) {
            leaveWasRunning = false;
            ParkState.save(c, now, true);   // where and how the car was left, for the next start
            L.i("auto: switched off (power mode " + c.powerMode + ")" + (open ? ", a window or the sunroof is open" : ""));
        }
        if (watching && !leaveDone) {
            boolean parked = Double.isNaN(c.speedKmh) || c.speedKmh < 3;
            if (on && open && parked) {
                leaveDone = true; leaveAt = now + LEAVE_MS;
                L.i("auto: engine off with windows open, closing in 3 s");
                leaveNote(c, "something was open, counting down");
            } else leaveNote(c, !on ? "close all is off" : !open ? "everything read closed" : "the car read as still moving");
        }
        // Locked from outside: the doors going from unlocked to locked with the engine off. Doors that were
        // already locked from driving don't count (driver, 2026-12-20: off and straight on again, never left
        // the seat, and Arrive cool ran because the doors were still locked from the drive).
        boolean lockedNow = lk != null && lk == 1 && leaveLockWas != null && leaveLockWas == 0;
        if (on && open && lockedNow) { leaveAt = 0; leaveDone = true; c.controls.autoCloseAll("Car locked: close all"); openWhileOn = false; }
        if (lockedNow && !c.prefs.getBoolean(K_PARK_LOCKED, false)) { c.prefs.edit().putBoolean(K_PARK_LOCKED, true).apply(); L.i("auto: locked while parked"); }
        leaveLockWas = lk;
        if (leaveAt > 0 && now >= leaveAt) { leaveAt = 0; if (open) c.controls.autoCloseAll("Engine off: close all"); openWhileOn = false; }
        String r = c.controls.lastClose;
        if (leaveOffAt > 0 && c.controls.lastCloseAt >= leaveOffAt)
            leaveNote(c, r.substring(r.indexOf(": close all: ") + 2));
    }
    static final double HOT_C = 30;
    static final long HOT_OPEN_MS = 60000;
    static final double HOT_CLOSE_KMH = 30;
    static boolean hotOn(SharedPreferences p) { return p.getBoolean(K_HOT, false); }
    private static boolean hotDone;
    private static volatile long hotOpenedAt;
    /**
     * The sunshade goes back too (driver, 2026-12-21: "if sunshade was closed, close it again after the auto
     * climate when getting in"): tilting the sunroof opens the sunshade with it. If the shade was closed before
     * the tilt, it is closed again once the sunroof reads closed (given up after 30 s). Kept across restarts.
     */
    static final String K_HOT_SHADE = "auto.hotShade";
    static final long SHADE_BACK_MS = 30000;
    private static volatile long shadeBackFrom;
    static final String K_HEAT = "auto.heat", K_HEAT_BELOW = "auto.heat.below", K_HEAT_STEP = "auto.heat.step";
    static final int HEAT_BELOW_DEF = 10, HEAT_START = 3, HEAT_STEP_DEF = 5, HEAT_STEP_MAX = 15, BELOW_MIN = -10, BELOW_MAX = 25;
    /** How long after the start to wait for the drive mode / outside temperature before giving up on this drive. */
    static final long WAIT_MS = 90000;
    /** Shorter in tests. */

    private static volatile boolean cycleOn, modeDone, heatDone;
    private static volatile long onAt, engineAt, modeHeldAt, modeSentAt;
    private static int modeTries;
    /** After the engine starts: a moment for the car to settle, and how long a car driven off at once is waited for. */
    static final long ENGINE_SETTLE_MS = 2000, MODE_STANDSTILL_MS = 300000;
    /** Last thing done, for the settings card. */
    static volatile String last = "";

    /** The mode set at each start (-1: off). Was "remember": on carries over as Normal. */
    static int startMode(SharedPreferences p) {
        int m = p.getInt(K_START_MODE, p.getBoolean(K_MODE, false) ? 0 : -1);
        return m == 0 || m == 6 ? m : -1;
    }
    static boolean heatOn(SharedPreferences p) { return p.getBoolean(K_HEAT, false); }
    static int below(SharedPreferences p) { return p.getInt(K_HEAT_BELOW, HEAT_BELOW_DEF); }
    /** Minutes at each seat heat level. */
    static int heatStep(SharedPreferences p) { return Math.max(1, Math.min(HEAT_STEP_MAX, p.getInt(K_HEAT_STEP, HEAT_STEP_DEF))); }

    /** Engine on: ignition ON/START, or (no ignition signal) the engine turning. */
    /**
     * Safeguards (driver, 2026-12-19: a reinstall mid-drive re-ran the start-of-drive automations, and the
     * sunroof they tilted didn't close):
     *  - "on" and "off" come from the car's power mode; a value that can't be read keeps the last state,
     *    so a missed reading never counts as switching off.
     *  - While the car is on, the time is saved every 10 s; an app start within 3 min of it is the same
     *    drive carrying on, so nothing that runs once at the start of a drive runs again.
     *  - What an automation opened or changed is saved too, so a restart still closes or hands it back.
     */
    static final String K_ALIVE = "auto.aliveAt", K_HOT_OPEN = "auto.hotOpenAt";
    static final long ALIVE_EVERY_MS = 10000, CONTINUE_MS = 180000;
    /** This drive was already going when the app started (no start-of-drive automations). */
    static volatile boolean continuing;
    /**
     * The driver was out of the car since the last drive (driver, 2026-12-19: "the A/C keeps going to fan 6;
     * only if I was physically out of the car"): it was locked while parked, or it stood 15 min or more.
     * Arrive cool and the hot-day tilt need it; a quick off and on with the driver still inside doesn't count.
     */
    static volatile boolean away = true;
    static final String K_PARK_LOCKED = "park.locked";
    static final long AWAY_MS = 15 * 60000L;
    /** The cabin at this start, estimated from the last park (ParkState), ≈ °C (NaN: no park file yet). */
    static volatile double startCabin = Double.NaN;
    static volatile String startNote = "";
    /** A cabin this hot at the start gets the hot-day sunroof tilt. */
    static final double HOT_CABIN_C = 38;
    private static volatile boolean lastRunning;
    private static long aliveSavedAt;

    /** The car said it is off (not just "can't tell"). */
    static boolean knownOff(Car c) {
        if (c.powerMode >= 0) return c.powerMode != 2 && c.powerMode != 3;
        return c.ignition >= 0 && c.ignition < 4;
    }

    static boolean running(Car c) {
        if (c.powerMode >= 0) return lastRunning = c.powerMode == 2 || c.powerMode == 3;   // the car's own power mode (2026-12-19)
        if (c.ignition < 0 && Double.isNaN(c.rpm)) return lastRunning;   // nothing readable: as before
        return lastRunning = c.ignition >= 4 || (c.ignition < 0 && !Double.isNaN(c.rpm) && c.rpm > 300);
    }

    static boolean validMode(int m) { for (int x : Car.MODES) if (x == m) return true; return false; }

    /** From the car's poll loop, about once a second. */
    static synchronized void tick(Car c) {
        if (c.demo) return;
        // Only the newest Car runs the automations: while the screen and the background service hand over,
        // a second one that can't see the ignition yet would read "engine off" and start the drive again.
        if (owner != null && owner != c) return;
        long now = System.currentTimeMillis();
        SharedPreferences p = c.prefs;
        // a sunroof tilt from before a restart still gets closed
        if (hotOpenedAt == 0 && p.contains(K_HOT_OPEN)) { hotOpenedAt = Math.max(1, p.getLong(K_HOT_OPEN, now)); L.i("auto: sunroof tilt from before a restart, closing it on time"); }
        if (shadeBackFrom == 0 && hotOpenedAt == 0 && p.getBoolean(K_HOT_SHADE, false)) shadeBackFrom = now;   // the sunroof closed before a restart
        shadeBack(c, p, now);
        leaveStep(c, now);
        if (!running(c)) {
            if (hotOpenedAt > 0 && knownOff(c)) hotClose(c, "engine off");
            if (knownOff(c)) { p.edit().remove(K_ALIVE).apply(); aliveSavedAt = 0; }
            seatLvl = -1;   // the saved level stays, for the next start
            coldSince = 0; cycleOn = false; modeDone = heatDone = hotDone = false; return;
        }
        if (!cycleOn) {
            cycleOn = true; onAt = now; engineAt = 0; modeHeldAt = modeSentAt = 0; modeTries = 0;
            boolean moving = !Double.isNaN(c.speedKmh) && c.speedKmh > 3;
            long alive = p.getLong(K_ALIVE, 0);
            continuing = moving || (alive > 0 && now - alive < CONTINUE_MS);
            // the last park, from the file on the head unit: how hot or cold the cabin got while standing
            ParkState ps = ParkState.load(c);
            startCabin = ps == null ? Double.NaN : ps.cabinNow(c.outsideC, now);
            startNote = Double.isNaN(startCabin) ? "" : ps.describe(startCabin, now);
            if (!startNote.isEmpty()) L.i("auto: last park: " + startNote);
            boolean locked = p.getBoolean(K_PARK_LOCKED, false);
            long parked = ps == null ? -1 : ps.parkedMs(now);
            away = ps == null || locked || parked >= AWAY_MS;
            p.edit().remove(K_PARK_LOCKED).apply();
            L.i("auto: " + (away ? "driver was away (" + (locked ? "locked" : ps == null ? "no park file" : "parked " + ParkState.span(parked)) + ")"
                    : "quick stop, " + ParkState.span(parked) + " unlocked: no Arrive cool or sunroof tilt"));
            // Opened mid-drive, or the app restarted during this drive: leave this drive as it is.
            modeDone = heatDone = continuing;
            hotDone = continuing || !away;
            L.i("auto: engine on" + (moving ? " (already moving: nothing this drive)" : continuing ? " (app restarted during this drive: nothing again)" : ""));
        }
        ParkState.save(c, now, false);
        if (now - aliveSavedAt >= ALIVE_EVERY_MS) { aliveSavedAt = now; p.edit().putLong(K_ALIVE, now).apply(); }
        if (Boolean.FALSE.equals(c.engineStarted)) {
            // power on, engine not started (yet, or any more): the drive mode and the seat heat wait for the real start
            if (engineAt != 0) L.i("auto: engine not running, waiting for the next start");
            engineAt = coldSince = 0; modeDone = heatDone = false; modeHeldAt = modeSentAt = 0; modeTries = 0;
        } else {
            if (engineAt == 0) { engineAt = now; if (c.engineStarted != null) L.i("auto: engine started"); }
            if (c.engineStarted == null || now - engineAt >= ENGINE_SETTLE_MS) { mode(c, p, now); heat(c, p, now); }
        }
        seatStep(c, p, now);
        hot(c, p, now);
    }

    /**
     * The driver takes over (2026-12-19): once the tilted sunroof has settled (the same reading twice, 8 s
     * after the tilt), any other position means the driver moved it. The minute's close is called off and
     * the sunroof stays as they set it.
     */
    private static Integer hotRoofPrev, hotRoofSettled;
    static final long HOT_SETTLE_MS = 8000;

    private static void hot(Car c, SharedPreferences p, long now) {
        if (hotOpenedAt > 0) {
            Integer r = c.roof;
            if (r != null && now - hotOpenedAt >= HOT_SETTLE_MS) {
                if (hotRoofSettled == null) { if (r.equals(hotRoofPrev)) hotRoofSettled = r; }
                else if (!r.equals(hotRoofSettled)) {
                    hotOpenedAt = 0; hotRoofPrev = hotRoofSettled = null;
                    p.edit().remove(K_HOT_OPEN).remove(K_HOT_SHADE).apply();
                    last = "Hot day: you moved the sunroof, left as you set it";
                    L.i("auto: " + last);
                    return;
                }
            }
            hotRoofPrev = r;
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
        // the estimated cabin from the last park when there is one; the outside air alone otherwise
        // The park estimate only adds reasons, never takes away the outside-air one (driver, 2026-12-19:
        // 31 °C outside in the evening, the estimate said 32 °C cabin and the tilt didn't happen).
        double est = startCabin;
        if (out < HOT_C && (Double.isNaN(est) || est < HOT_CABIN_C)) {
            if (!Double.isNaN(est)) last = "Hot day: not needed (" + startNote + ")";
            return;
        }
        if (c.roof != Car.ROOF_CLOSE) { last = "Hot day: sunroof was already open"; return; }
        if (!c.controls.parked()) { last = "Hot day: already moving"; return; }
        boolean shadeClosed = c.shadeFitted && c.shade != null && "Closed".equals(Car.roofText(c.shade, true));
        c.controls.auto("Hot day: sunroof tilted to let the heat out", Car.F_ROOF, Car.ROOF_TILT);
        hotOpenedAt = now;
        p.edit().putLong(K_HOT_OPEN, now).putBoolean(K_HOT_SHADE, shadeClosed).apply();
        last = String.format(java.util.Locale.US, "Hot day (%.0f °C): sunroof tilted for a minute", out);
    }

    private static void hotClose(Car c, String why) {
        hotOpenedAt = 0; hotRoofPrev = hotRoofSettled = null;
        c.prefs.edit().remove(K_HOT_OPEN).apply();
        c.controls.autoCloseRoof("Hot day: sunroof closed (" + why + ")");
        last = "Hot day: sunroof aired for a minute, closed";
        if (c.prefs.getBoolean(K_HOT_SHADE, false)) shadeBackFrom = System.currentTimeMillis();
    }

    /** After the hot-day tilt: the sunshade that was closed goes closed again once the sunroof is. */
    private static void shadeBack(Car c, SharedPreferences p, long now) {
        if (shadeBackFrom == 0) return;
        Integer sh = c.shade, r = c.roof;
        if (!c.shadeFitted || (sh != null && "Closed".equals(Car.roofText(sh, true)))) { shadeBackDone(p); return; }
        if (now - shadeBackFrom > SHADE_BACK_MS) { shadeBackDone(p); last = "Hot day: sunroof closed; the sunshade stayed open (the sunroof didn't read closed)"; return; }
        if (r == null || !"Closed".equals(Car.roofText(r, false)) || sh == null) return;   // wait for the sunroof
        c.controls.autoCloseShade("Hot day: sunshade closed again");
        shadeBackDone(p);
        last = "Hot day: sunroof aired for a minute, closed; sunshade closed again";
    }
    private static void shadeBackDone(SharedPreferences p) { shadeBackFrom = 0; p.edit().remove(K_HOT_SHADE).apply(); }

    private static void mode(Car c, SharedPreferences p, long now) {
        if (modeDone) return;
        int want = startMode(p);
        if (want < 0) { modeDone = true; return; }
        int cur = c.driveMode;
        if (cur < 0) {
            modeHeldAt = 0;
            if (now - engineAt > WAIT_MS) { modeDone = true; last = "Drive mode: the car didn't report it"; }
            return;
        }
        // Reading the wanted mode counts once it was sent with the engine running: before that it can be left from earlier.
        if (cur == want && (modeTries > 0 || c.engineStarted == null)) {
            // held long enough: the car won't put its own back now
            if (modeHeldAt == 0) modeHeldAt = now;
            else if (now - modeHeldAt >= modeHoldMs) {
                modeDone = true;
                if (modeTries > 0) last = "Drive mode set to " + c.modeName(want);
                L.i("auto: drive mode " + c.modeName(want) + " held");
            }
            return;
        }
        modeHeldAt = 0;
        if (modeSentAt != 0 && now - modeSentAt < modeRetryMs) return;   // give the car time to answer
        if (modeTries >= MODE_TRIES) { modeDone = true; last = "Drive mode: the car kept " + c.modeName(cur); return; }
        if (!c.controls.parked()) {
            // Driven off already: at the next standstill. The car's own reset is Standard; anything else the driver picked.
            if (cur != 0 && cur != want) { modeDone = true; last = "Drive mode: you picked " + c.modeName(cur); }
            else if (now - engineAt > MODE_STANDSTILL_MS) { modeDone = true; last = "Drive mode not set: already moving"; }
            return;
        }
        modeTries++; modeSentAt = now;
        last = "Drive mode: setting " + c.modeName(want);
        c.controls.auto("Drive mode at start: " + c.modeName(want) + (modeTries > 1 ? " (again)" : ""), Car.F_DRIVE_MODE, want);
    }

    /**
     * Cold is what the air outside says (driver, 2026-12-23: the seat heat came on at 30 °C). The cabin estimate can
     * only call it off: after a short stop with the A/C at 16 it says 16 °C on any hot day. The warmest sensor counts,
     * and it must read cold for heatSureMs, because the first readings after a restart can be empty.
     */
    static long heatSureMs = 5000;   // shorter in tests
    private static long coldSince;

    private static void heat(Car c, SharedPreferences p, long now) {
        if (heatDone) { coldSince = 0; return; }
        if (!heatOn(p)) { heatDone = true; seatEnd(p); return; }
        double out = c.outsideWarmest();
        if (Double.isNaN(out) || c.seatHeatD == null) { coldSince = 0; if (now - engineAt > WAIT_MS) heatDone = true; return; }
        // a sunny park warms the cabin; never more than 8 degrees' worth counts against a cold day
        boolean cold = out <= below(p) && (Double.isNaN(startCabin) || Math.min(startCabin, out + 8) <= below(p));
        if (cold) {
            if (coldSince == 0) coldSince = now;
            if (now - coldSince < heatSureMs) return;
        }
        heatDone = true; coldSince = 0;
        // steps cut short by switching off, with the car still at that level: ours, not the driver's
        int left = p.getInt(K_SEAT_LVL, -1);
        seatEnd(p);
        if (!cold) {
            if (left > 0 && c.seatHeatD == left) { c.controls.autoSeatLower("Seat heat off (left from the last start)", 0); seatSet(p, 0, now); return; }
            L.i("auto: " + out + " °C outside" + (startNote.isEmpty() ? "" : ", " + startNote) + ", no heating");
            return;
        }
        if (!c.controls.parked()) { last = "Heating not started: already moving"; return; }
        if (c.seatHeatD != 0 && c.seatHeatD != left) { last = "Cold start: seat heat was already on"; return; }
        c.controls.auto("Cold start: seat heat " + HEAT_START, Car.F_SEAT_HEAT_D, HEAT_START);
        seatSet(p, HEAT_START, now);
        last = String.format(java.util.Locale.US, "Cold start (%.0f °C): seat heat %d, stepping down to off", out, HEAT_START);
    }

    /**
     * Seat heat starts at 3 and steps down 2, 1, off (driver, 2026-12-22), heatStep minutes at each, also while
     * driving (lowering only). Any other level once ours has shown is the driver's: the steps stop there.
     * The level and its time are saved, so a restart carries on and heat is never left on by the automation.
     */
    static final String K_SEAT_LVL = "auto.heat.lvl", K_SEAT_AT = "auto.heat.lvlAt";
    static final long SEAT_RETRY_MS = 15000;
    static final int SEAT_TRIES = 3;
    static long heatStepMs = 60000;   // a minute; shorter in tests
    private static volatile int seatLvl = -1; private static int seatTries;   // -1: no steps running
    private static volatile long seatAt; private static long seatSentAt;
    private static boolean seatSeen;

    private static void seatSet(SharedPreferences p, int lvl, long now) {
        seatLvl = lvl; seatAt = seatSentAt = now; seatTries = 1; seatSeen = false;
        p.edit().putInt(K_SEAT_LVL, lvl).putLong(K_SEAT_AT, now).apply();
    }
    private static void seatEnd(SharedPreferences p) { seatLvl = -1; p.edit().remove(K_SEAT_LVL).remove(K_SEAT_AT).apply(); }

    private static void seatStep(Car c, SharedPreferences p, long now) {
        if (seatLvl < 0) {
            if (!continuing || !p.contains(K_SEAT_LVL)) return;
            seatLvl = p.getInt(K_SEAT_LVL, 0); seatAt = p.getLong(K_SEAT_AT, now); seatSentAt = now; seatTries = 1; seatSeen = false;   // the app restarted during the steps
        }
        Integer cur = c.seatHeatD;
        if (cur == null) return;
        if (cur == seatLvl) {
            seatSeen = true;
            if (seatLvl == 0) { seatEnd(p); last = "Cold start: seat heat stepped down to off"; return; }
        } else if (seatSeen) {
            seatEnd(p); last = "Cold start: you changed the seat heat, left as you set it"; L.i("auto: " + last);
            return;
        } else if (now - seatSentAt >= SEAT_RETRY_MS) {
            if (seatTries >= SEAT_TRIES) { seatEnd(p); last = "Cold start: the car didn't take seat heat " + seatLvl + ", set it by hand"; return; }
            // going up only while parked; going down at any speed
            if (cur > seatLvl) c.controls.autoSeatLower("Seat heat " + seatLvl + " (again)", seatLvl);
            else c.controls.auto("Cold start: seat heat " + seatLvl + " (again)", Car.F_SEAT_HEAT_D, seatLvl);
            seatTries++; seatSentAt = now;
            return;
        }
        if (seatSeen && seatLvl > 0 && now - seatAt >= heatStep(p) * heatStepMs) {
            int next = seatLvl - 1;
            c.controls.autoSeatLower(next == 0 ? "Seat heat off" : "Seat heat down to " + next, next);
            seatSet(p, next, now);
            if (next > 0) last = "Cold start: seat heat down to " + next;
        }
    }

    /** What is going on now, for the alerts card on Home. No lock: the car loop can hold it while it reads the car. */
    static void atWork(java.util.List<Alerts.Item> l, Car c, long now) {
        long hot = hotOpenedAt; int seat = seatLvl;
        if (hot > 0) l.add(new Alerts.Item(Alerts.INFO, "Hot day: sunroof tilted", "Closes by itself").timer(hot + HOT_OPEN_MS, HOT_OPEN_MS));
        else if (shadeBackFrom > 0) l.add(new Alerts.Item(Alerts.INFO, "Hot day: sunshade closes next", "Once the sunroof is closed"));
        if (seat > 0) {
            long step = heatStep(c.prefs) * heatStepMs;
            l.add(new Alerts.Item(Alerts.INFO, "Cold start: seat heat " + seat, seat == 1 ? "Then off" : "Then down to " + (seat - 1)).timer(seatAt + step, step));
        }
        int want = startMode(c.prefs);
        if (cycleOn && !modeDone && modeSentAt > 0 && want >= 0) {
            long held = modeHeldAt;
            Alerts.Item i = new Alerts.Item(Alerts.INFO, "Drive mode at start: " + c.modeName(want), held > 0 ? "Checking that the car keeps it" : "Asking the car");
            l.add(held > 0 ? i.timer(held + modeHoldMs, modeHoldMs) : i);
        }
    }

    /** For tests: forget the current drive. */
    private static Car owner;
    /** Whether c runs the automations now (none claimed yet counts too). */
    static synchronized boolean owns(Car c) { return !c.demo && (owner == null || owner == c); }
    /** The Car that just started takes over the automations (the drive's state carries on). */
    static synchronized void claim(Car c) {
        if (c.demo) return;
        if (owner != null && owner != c) owner.saveTripsNow();   // the trips carry on from there
        owner = c;
    }
    /** A stopped Car lets go, so the next one to tick takes over. */
    static synchronized void release(Car c) { if (owner == c) owner = null; }

    static synchronized void reset() {
        ClimateAuto.reset(); Car.resetDriveClock(); cycleOn = modeDone = heatDone = hotDone = false; leaveAt = leaveOffAt = 0; leaveDone = leaveWasRunning = openWhileOn = false; leaveLockWas = null; hotOpenedAt = shadeBackFrom = 0; hotRoofPrev = hotRoofSettled = null; onAt = engineAt = modeHeldAt = modeSentAt = 0; modeTries = 0; seatLvl = -1; last = ""; }
}
