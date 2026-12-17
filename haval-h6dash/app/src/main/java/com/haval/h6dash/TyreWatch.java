package com.haval.h6dash;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Slow puncture watch (driver's ask, 2026-12-17).
 *
 * Pressure goes up and down with temperature and with how hard the car is driven, so each reading is
 * first brought to 20 °C (absolute pressure scales with absolute temperature; the tyre sensors give
 * both) and then compared with the other three tyres. All four moving together is weather or a pump;
 * one tyre falling behind the others is a leak.
 *  - Slow: once a drive, a cold reading (first minutes after the start, before the tyres warm). When a
 *    tyre's lead over the others has dropped by 0.12 bar or more against its own readings from two or
 *    more days earlier, it says so.
 *  - Fast: during a drive, a tyre that falls 0.2 bar behind the others within 30 minutes.
 * Airing down or pumping up changes the pattern on purpose: "Tyres set" (Tools tab, also done by the
 * air-down helper) starts the comparison again from that point.
 */
final class TyreWatch {
    static final String[] NAMES = {"Front left", "Front right", "Rear left", "Rear right"};
    static final double SLOW_BAR = 0.12, FAST_BAR = 0.20, ATM_BAR = 1.013;
    static final long DAY = 24 * 3600 * 1000L, COLD_MS = 3 * 60 * 1000L, FAST_WINDOW_MS = 30 * 60 * 1000L;
    static final int MAX_SAMPLES = 120;

    static final class Sample { long at; final double[] bar = new double[4]; }

    private static TyreWatch instance;
    static synchronized TyreWatch get(Context c) {
        if (instance == null) instance = new TyreWatch(c.getApplicationContext().getFilesDir());
        return instance;
    }
    static synchronized TyreWatch fresh(File dir) { instance = new TyreWatch(dir); return instance; }

    private final File file;
    final List<Sample> samples = new ArrayList<Sample>();
    long resetAt;
    /** Current alert text per tyre (null: fine), and whether it is the fast kind. */
    final String[] alert = new String[4];
    final boolean[] fast = new boolean[4];
    private boolean sampledThisDrive, wasOn;
    private long onAt, lastStep;
    private final List<Sample> drive = new ArrayList<Sample>();

    private TyreWatch(File dir) { file = new File(dir, "tyres.json"); load(); }

    /** Pressure in bar brought to 20 °C; temperature unknown: as read. */
    static double at20(double bar, double tempC) {
        if (Double.isNaN(bar)) return Double.NaN;
        if (Double.isNaN(tempC) || tempC < -40 || tempC > 150) return bar;
        return (bar + ATM_BAR) * (293.15 / (tempC + 273.15)) - ATM_BAR;
    }

    /** Each tyre's pressure minus the average of the other three (NaN if any is missing). */
    static double[] lead(double[] p) {
        double[] out = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
        for (double v : p) if (Double.isNaN(v)) return out;
        double sum = p[0] + p[1] + p[2] + p[3];
        for (int i = 0; i < 4; i++) out[i] = p[i] - (sum - p[i]) / 3;
        return out;
    }

    synchronized void step(Car c, long now) {
        if (c.demo || now - lastStep < 4000) return;
        lastStep = now;
        boolean on = Auto.running(c);
        if (on && !wasOn) { onAt = now; sampledThisDrive = false; drive.clear(); }
        wasOn = on;
        if (!on) return;
        double[] p = new double[4];
        for (int i = 0; i < 4; i++) p[i] = at20(c.tyreBar[i], c.tyreC[i]);
        if (Double.isNaN(lead(p)[0])) return;
        Sample s = new Sample(); s.at = now; System.arraycopy(p, 0, s.bar, 0, 4);
        if (!sampledThisDrive && now - onAt < COLD_MS) {
            sampledThisDrive = true;
            samples.add(s);
            while (samples.size() > MAX_SAMPLES) samples.remove(0);
            save();
        }
        drive.add(s);
        while (!drive.isEmpty() && now - drive.get(0).at > FAST_WINDOW_MS) drive.remove(0);
        check(now);
    }

    /** Work out the alerts from the stored cold readings and this drive's readings. */
    synchronized void check(long now) {
        for (int i = 0; i < 4; i++) { alert[i] = null; fast[i] = false; }
        // slow: recent cold lead vs. the lead two or more days before
        List<Sample> use = new ArrayList<Sample>();
        for (Sample s : samples) if (s.at >= resetAt) use.add(s);
        if (use.size() >= 3) {
            Sample last = use.get(use.size() - 1);
            List<Sample> old = new ArrayList<Sample>();
            for (Sample s : use) if (last.at - s.at >= 2 * DAY) old.add(s);
            if (!old.isEmpty()) {
                double[] now3 = medianLead(use.subList(Math.max(0, use.size() - 3), use.size()));
                double[] base = medianLead(old.subList(0, Math.min(3, old.size())));
                double days = (last.at - old.get(0).at) / (double) DAY;
                for (int i = 0; i < 4; i++) {
                    double drop = base[i] - now3[i];
                    if (drop >= SLOW_BAR) alert[i] = String.format(Locale.US, "%s losing air: %.2f bar behind the others over %.0f days", NAMES[i], drop, days);
                }
            }
        }
        // fast: during this drive
        if (drive.size() >= 2) {
            double[] first = lead(drive.get(0).bar), cur = lead(drive.get(drive.size() - 1).bar);
            for (int i = 0; i < 4; i++) {
                double drop = first[i] - cur[i];
                if (drop >= FAST_BAR && drive.get(0).at >= resetAt) {
                    alert[i] = String.format(Locale.US, "%s dropping fast: %.2f bar in %d min. Stop and check", NAMES[i], drop,
                            (drive.get(drive.size() - 1).at - drive.get(0).at) / 60000);
                    fast[i] = true;
                }
            }
        }
    }

    private static double[] medianLead(List<Sample> ss) {
        double[] out = new double[4];
        for (int i = 0; i < 4; i++) {
            double[] v = new double[ss.size()];
            for (int k = 0; k < ss.size(); k++) v[k] = lead(ss.get(k).bar)[i];
            java.util.Arrays.sort(v);
            out[i] = v.length % 2 == 1 ? v[v.length / 2] : (v[v.length / 2 - 1] + v[v.length / 2]) / 2;
        }
        return out;
    }

    /** The most urgent alert, or null. */
    synchronized String worst() {
        for (int i = 0; i < 4; i++) if (fast[i]) return alert[i];
        for (int i = 0; i < 4; i++) if (alert[i] != null) return alert[i];
        return null;
    }
    synchronized boolean anyFast() { for (boolean f : fast) if (f) return true; return false; }

    /** Tyres pumped up or aired down on purpose: compare from now on. */
    synchronized void tyresSet(long now) {
        resetAt = now; drive.clear();
        for (int i = 0; i < 4; i++) { alert[i] = null; fast[i] = false; }
        Log.i(Pal.TAG, "tyres: set, watching from now");
        save();
    }

    synchronized int samplesSinceSet() { int n = 0; for (Sample s : samples) if (s.at >= resetAt) n++; return n; }

    /** For tests: add a cold reading as if taken at time t. */
    synchronized void addCold(long t, double... bar) {
        Sample s = new Sample(); s.at = t; System.arraycopy(bar, 0, s.bar, 0, 4); samples.add(s);
    }

    private void load() {
        try {
            if (!file.exists()) return;
            byte[] b = java.nio.file.Files.readAllBytes(file.toPath());
            JSONObject o = new JSONObject(new String(b, "UTF-8"));
            resetAt = o.optLong("reset");
            JSONArray a = o.optJSONArray("cold");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONArray x = a.getJSONArray(i);
                Sample s = new Sample(); s.at = x.getLong(0);
                for (int k = 0; k < 4; k++) s.bar[k] = x.getDouble(k + 1);
                samples.add(s);
            }
        } catch (Throwable t) { Log.w(Pal.TAG, "tyres: load " + t); }
    }

    private void save() {
        try {
            JSONArray a = new JSONArray();
            for (Sample s : samples) {
                JSONArray x = new JSONArray().put(s.at);
                for (double v : s.bar) x.put(Math.round(v * 1000) / 1000.0);
                a.put(x);
            }
            FileOutputStream out = new FileOutputStream(file);
            try { out.write(new JSONObject().put("reset", resetAt).put("cold", a).toString().getBytes("UTF-8")); } finally { out.close(); }
        } catch (Throwable t) { Log.w(Pal.TAG, "tyres: save " + t); }
    }
}
