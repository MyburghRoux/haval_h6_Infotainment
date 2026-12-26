package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * Sound that follows the drive (driver, 2026-12-23: "remove and add other features"), each off until switched on in
 * Comfort › Sound › Position:
 *  - quieter in reverse: the music goes down to 40 % in R and comes back after it
 *  - louder with a window or the sunroof open: three steps, taken back once everything is closed
 *  - Motorway sound at speed: that preset's equaliser from 90 km/h, the driver's own again below 75
 * Volume only through Controls.autoVolume; an open window never takes it above MAX, and reverse only gives back what it
 * took. The driver has the last word: a volume changed by hand
 * meanwhile stays.
 */
final class SoundAuto {
    private SoundAuto() {}
    static final String K_REVERSE = "sauto.reverse", K_WINDOW = "sauto.window", K_ROAD = "sauto.road";
    /** The loudest an open window may make it (of 39). */
    static final int MAX = 20;
    static final int WINDOW_STEPS = 3, REVERSE = 2;   // 2: R, Car.gearText
    static final double FAST_KMH = 90, SLOW_KMH = 75;

    /** The Motorway equaliser is playing instead of the driver's own. */
    static volatile boolean motorway;
    private static volatile int dipFrom = -1; private static int dipTo = -1;     // reverse: the volume before, and the one set
    private static volatile int boostTo = -1; private static int boostBy;        // window: the volume set, and by how much
    private static int openFor, shutFor;             // seconds in a row

    static synchronized void forget() { motorway = false; dipFrom = dipTo = boostTo = -1; boostBy = openFor = shutFor = 0; }   // tests

    /** What is going on now, for the alerts card on Home. */
    static void atWork(java.util.List<Alerts.Item> l) {
        if (dipFrom >= 0) l.add(new Alerts.Item(Alerts.INFO, "In reverse: music turned down", "Comes back after it"));
        if (boostTo >= 0) l.add(new Alerts.Item(Alerts.INFO, "Window open: music turned up", "Back down once everything is closed"));
        if (motorway) l.add(new Alerts.Item(Alerts.INFO, "Motorway sound", "Your own again below " + Math.round(SLOW_KMH) + " km/h"));
    }

    static boolean on(SharedPreferences p, String k) { return p.getBoolean(k, false); }

    /** From the car loop, about once a second. */
    static synchronized void tick(Car c) {
        SharedPreferences p = c.prefs;
        road(c, on(p, K_ROAD) && CarSound.on(p));
        Integer vol = c.mediaVol;
        if (vol == null || !Auto.running(c)) { dipFrom = dipTo = boostTo = -1; openFor = shutFor = 0; return; }
        if (reverse(c, vol, on(p, K_REVERSE))) return;   // one hand on the volume at a time
        window(c, vol, on(p, K_WINDOW));
    }

    private static void road(Car c, boolean on) {
        boolean want = on && (motorway ? !(c.speedKmh < SLOW_KMH) : c.speedKmh >= FAST_KMH);   // unread keeps it as it is
        if (want == motorway) return;
        motorway = want;
        if (CarSound.on(c.prefs)) c.controls.roadSound(want);
    }

    /** True while the music is held down, or was just put back. */
    private static boolean reverse(Car c, int vol, boolean on) {
        boolean r = on && c.gearSel == REVERSE;
        if (dipFrom < 0) {
            int to = Math.max(1, Math.round(vol * 0.4f));
            if (!r || vol < 3) return false;
            dipFrom = vol; dipTo = to;
            c.controls.autoVolume("Reverse: music down to " + to, to);
            return true;
        }
        if (r) return true;
        int back = dipFrom;
        boolean ours = vol == dipTo;
        dipFrom = dipTo = -1;
        if (ours && back > vol) c.controls.autoVolume("Out of reverse: music back to " + back, back);
        return true;
    }

    private static void window(Car c, int vol, boolean on) {
        boolean known = false, open = false;
        if (c.winFitted) for (Integer w : c.winPos) if (w != null) { known = true; if (w == Car.POS_DOWN || w == Car.POS_PART) open = true; }
        if (c.roofFitted && c.roof != null) { known = true; if (!"Closed".equals(Car.roofText(c.roof, false))) open = true; }
        if (!known) return;
        openFor = open ? openFor + 1 : 0; shutFor = open ? 0 : shutFor + 1;
        if (boostTo < 0) {
            if (!on || openFor < 2 || vol < 1 || openFor > 3) return;   // only as it opens, not later when the music starts
            int to = Math.min(MAX, vol + WINDOW_STEPS);
            if (to <= vol) return;
            boostTo = to; boostBy = to - vol;
            c.controls.autoVolume("Window open: music up to " + to, to);
        } else if (shutFor >= 2 || !on) {
            int to = vol - boostBy;
            boolean less = vol < boostTo;   // turned down by hand: leave it
            boostTo = -1;
            if (!less && to >= 1) c.controls.autoVolume("Windows closed: music back to " + to, to);
        }
    }
}
