package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * Acceleration timer for the Perf tab, worked out in the app from the car's own speed (read four
 * times a second). Three runs:
 *
 *  - 0–60 and 0–100 km/h: from a standstill. The clock starts when the speed passes 1 km/h and
 *    stops when it passes 60 and 100. Times are interpolated between readings, so they are good
 *    to about a tenth of a second, not the thousandths a timing box gives.
 *  - 80–120 km/h: rolling. Armed whenever the car is below 80; starts on the way up through 80.
 *
 * A run is dropped if the speed falls 5 km/h below its best so far (you lifted off), if it stops
 * climbing for 3 s (you settled at a cruise, say after merging through 80), if it takes longer
 * than 30 s, or if readings stop for more than 2 s. Nothing here is sent to the car.
 */
final class Sprint {
    static final int E_0_60 = 0, E_0_100 = 1, E_80_120 = 2;
    static final String[] NAMES = {"0–60 km/h", "0–100 km/h", "80–120 km/h"};
    /** Faster than this is a glitch in the speed signal, not a run. */
    private static final double[] MIN_S = {1.5, 3.0, 1.5};
    static final long MAX_MS = 30000, GAP_MS = 2000, STALL_MS = 3000;
    static final double STILL = 1.0, LIFT = 5.0;

    final double[] last = {Double.NaN, Double.NaN, Double.NaN};
    final double[] best = {Double.NaN, Double.NaN, Double.NaN};
    /** When each event last finished (wall clock), and whether that run was a new best. */
    final long[] lastAt = new long[3];
    final boolean[] lastWasBest = new boolean[3];

    private long prevT = -1;
    private double prevV = Double.NaN;
    private boolean stopped, standing, rolling, armed, hit60;
    private long standT0, rollT0;
    private double standPeak, rollPeak;
    /** When each run last gained a whole km/h on its best so far. */
    private long standGain, rollGain;

    /** One speed reading (km/h) at time t (ms). NaN or nonsense drops any run in progress. */
    synchronized void step(long t, double v) {
        if (Double.isNaN(v) || v < 0 || v > 300) { prevT = -1; prevV = Double.NaN; standing = rolling = false; return; }
        if (prevT < 0 || t <= prevT || t - prevT > GAP_MS) {
            standing = rolling = false;
            prevT = t; prevV = v;
            if (v <= STILL) stopped = true;
            if (v < 80) armed = true;
            return;
        }
        // ---- from a standstill
        if (v <= STILL) { stopped = true; standing = false; }
        else if (stopped && !standing) {
            standing = true; stopped = false; hit60 = false;
            standT0 = cross(prevT, prevV, t, v, STILL);
            standPeak = v; standGain = t;
        }
        if (standing) {
            if (v >= standPeak + 1) { standPeak = v; standGain = t; }
            if (standPeak - v > LIFT || t - standT0 > MAX_MS || t - standGain > STALL_MS) standing = false;
            else {
                if (!hit60 && prevV < 60 && v >= 60) { hit60 = true; record(E_0_60, cross(prevT, prevV, t, v, 60) - standT0, t); }
                if (prevV < 100 && v >= 100) { record(E_0_100, cross(prevT, prevV, t, v, 100) - standT0, t); standing = false; }
            }
        }
        // ---- rolling 80 to 120
        if (v < 80 && !rolling) armed = true;
        if (armed && !rolling && prevV < 80 && v >= 80) {
            rolling = true; armed = false;
            rollT0 = cross(prevT, prevV, t, v, 80);
            rollPeak = v; rollGain = t;
        }
        if (rolling) {
            if (v >= rollPeak + 1) { rollPeak = v; rollGain = t; }
            if (rollPeak - v > LIFT || t - rollT0 > MAX_MS || t - rollGain > STALL_MS) rolling = false;
            else if (prevV < 120 && v >= 120) { record(E_80_120, cross(prevT, prevV, t, v, 120) - rollT0, t); rolling = false; }
        }
        prevT = t; prevV = v;
    }

    /** When the speed passed `at`, between two readings (straight line between them). */
    static long cross(long t0, double v0, long t1, double v1, double at) {
        if (v1 <= v0) return t1;
        double f = (at - v0) / (v1 - v0);
        f = Math.max(0, Math.min(1, f));
        return t0 + Math.round((t1 - t0) * f);
    }

    private void record(int e, long ms, long now) {
        double s = ms / 1000.0;
        if (s < MIN_S[e]) return;
        last[e] = s;
        lastAt[e] = now;
        lastWasBest[e] = Double.isNaN(best[e]) || s < best[e];
        if (lastWasBest[e]) best[e] = s;
        dirty = true;
    }

    /** Seconds on the clock for an event while its run is going, else NaN. */
    synchronized double running(int e, long now) {
        if ((e == E_0_60 && standing && !hit60) || (e == E_0_100 && standing)) return (now - standT0) / 1000.0;
        if (e == E_80_120 && rolling) return (now - rollT0) / 1000.0;
        return Double.NaN;
    }

    /** What the driver has to do next for this kind of run, in a few words. */
    synchronized String status(int e) {
        if (e == E_80_120) return rolling ? "timing" : armed ? "ready: speed up through 80" : "slow below 80 to arm";
        return standing ? "timing" : stopped ? "ready: go when you like" : "stop fully to start";
    }

    synchronized void resetBest() {
        for (int i = 0; i < 3; i++) { best[i] = Double.NaN; last[i] = Double.NaN; lastAt[i] = 0; lastWasBest[i] = false; }
        dirty = true;
    }

    // ---- kept across restarts (bests and last runs)
    boolean dirty;

    synchronized void save(SharedPreferences.Editor e) {
        for (int i = 0; i < 3; i++) {
            e.putFloat("sprint." + i + ".best", (float) best[i]).putFloat("sprint." + i + ".last", (float) last[i]).putLong("sprint." + i + ".at", lastAt[i]);
        }
        dirty = false;
    }

    synchronized void load(SharedPreferences p) {
        for (int i = 0; i < 3; i++) {
            best[i] = p.getFloat("sprint." + i + ".best", Float.NaN);
            last[i] = p.getFloat("sprint." + i + ".last", Float.NaN);
            lastAt[i] = p.getLong("sprint." + i + ".at", 0);
        }
    }

    static String secs(double s) { return Double.isNaN(s) ? Draw.DASH : String.format(java.util.Locale.US, "%.1f s", s); }

    /**
     * Highest readings since the driver last reset them: top speed, rpm, boost and the hottest
     * coolant, oil and intake air. Fed from the same snapshot the other tabs show.
     */
    static final class Peaks {
        static final String[] NAMES = {"Top speed", "Highest rpm", "Most boost", "Hottest coolant", "Hottest oil", "Hottest intake air"};
        static final String[] UNITS = {"km/h", "rpm", "bar", "°C", "°C", "°C"};
        final double[] max = {Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN};
        long since;

        synchronized void note(double speed, double rpm, double boost, double coolant, double oil, double intake) {
            double[] v = {speed, rpm, boost, coolant, oil, intake};
            for (int i = 0; i < v.length; i++) if (!Double.isNaN(v[i]) && (Double.isNaN(max[i]) || v[i] > max[i])) max[i] = v[i];
        }

        synchronized void reset(long now) { for (int i = 0; i < max.length; i++) max[i] = Double.NaN; since = now; }

        String text(int i) {
            double v = max[i];
            if (Double.isNaN(v)) return Draw.DASH;
            if (i == 1) return String.valueOf(Math.round(v / 10.0) * 10);
            if (i == 2) return Draw.f2(v);
            return String.valueOf(Math.round(v));
        }
    }
}
