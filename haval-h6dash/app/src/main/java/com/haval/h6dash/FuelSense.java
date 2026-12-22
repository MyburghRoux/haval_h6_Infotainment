package com.haval.h6dash;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * The tank's two raw level sensors (0x21701817 main, 0x21701818 second; a 4x4's tank is a saddle over the prop
 * shaft). Driver's pick 55, 2026-12-22. What the recordings show:
 *  - main falls as the tank fills (about 2620 at 12 L, 1740 at 17 L) and swings with every pull-away: slosh;
 *  - second stood still (3510-3530) at 11 to 17 L, so that side was most likely empty. What it does on a fuller tank is not known.
 *  - the car's own figure moves in whole litres and jumps back and forth (11, 12, 11) on the road.
 *
 * So: average the main sensor while the car is steady, learn against the car's own litres what it means, and show the
 * tenths in between, never more than a litre from what the car says. And a fill-up only counts when a sensor moved.
 */
final class FuelSense {
    static final String K = "fuel.sense";
    static final int WINDOW = 12, MIN_STEADY = 6, KEEP = 60;
    /** Second sensor readings this close count as the same level of that side. */
    static final double SAME_SECOND = 60;
    /** A real fill-up moves a sensor by more than this (about 150 to 200 counts a litre). */
    static final double MOVED = 250;

    private final double[] main = new double[WINDOW], second = new double[WINDOW];
    private int n;
    /** Learned: {main, second, litres}. */
    final List<double[]> pairs = new ArrayList<double[]>();
    volatile double steadyMain = Double.NaN, steadySecond = Double.NaN, lastMain = Double.NaN, lastSecond = Double.NaN;

    static double raw(byte[] b) {
        long v = Car.le(b, 2);
        return b == null || b.length < 2 || v <= 0 || v >= 0xFFFF ? Double.NaN : v;
    }

    /** Every 5 s. steady: standing, or rolling without speeding up or braking. */
    synchronized void add(double m, double s, double litres, boolean steady) {
        lastMain = m; lastSecond = s;
        if (Double.isNaN(m) || Double.isNaN(s) || !steady) return;
        main[n % WINDOW] = m; second[n % WINDOW] = s; n++;
        if (n < MIN_STEADY) return;
        steadyMain = median(main); steadySecond = median(second);
        if (n >= WINDOW && n % WINDOW == 0 && !Double.isNaN(litres)) learn(steadyMain, steadySecond, litres);
    }

    private double median(double[] a) {
        double[] c = java.util.Arrays.copyOf(a, Math.min(n, WINDOW));
        java.util.Arrays.sort(c);
        return c.length % 2 == 1 ? c[c.length / 2] : (c[c.length / 2 - 1] + c[c.length / 2]) / 2;
    }

    private void learn(double m, double s, double litres) {
        pairs.add(new double[]{m, s, litres});
        while (pairs.size() > KEEP) pairs.remove(0);
    }

    /** Litres with tenths, or NaN until enough different levels have been seen. */
    synchronized double litres(double car) {
        if (Double.isNaN(car) || Double.isNaN(steadyMain)) return Double.NaN;
        double sx = 0, sy = 0, sxx = 0, sxy = 0, lo = 1e9, hi = -1e9; int k = 0;
        for (double[] p : pairs) {
            if (Math.abs(p[1] - steadySecond) > SAME_SECOND) continue;
            sx += p[0]; sy += p[2]; sxx += p[0] * p[0]; sxy += p[0] * p[2]; k++;
            lo = Math.min(lo, p[2]); hi = Math.max(hi, p[2]);
        }
        if (k < 4 || hi - lo < 3) return Double.NaN;
        double den = k * sxx - sx * sx;
        if (den <= 0) return Double.NaN;
        double slope = (k * sxy - sx * sy) / den;
        if (slope >= 0) return Double.NaN;   // the sensor falls as the tank fills; anything else isn't learned right
        double l = (sy - slope * sx) / k + slope * steadyMain;
        return Math.max(0, Math.max(car - 1, Math.min(car + 1, l)));
    }

    /** Whether a sensor moved enough for fuel to have gone in since {main, second}; true when it can't be told. */
    synchronized boolean movedSince(double[] from) {
        if (from == null || Double.isNaN(from[0]) || Double.isNaN(from[1]) || Double.isNaN(lastMain) || Double.isNaN(lastSecond)) return true;
        return Math.abs(lastMain - from[0]) >= MOVED || Math.abs(lastSecond - from[1]) >= MOVED;
    }
    double[] now() { return new double[]{lastMain, lastSecond}; }

    /** The second side: "empty" while it reads as it did at every low level seen, else its number. */
    String secondText() { return Double.isNaN(lastSecond) ? null : lastSecond >= 3400 ? "looks empty" : "reads " + Math.round(lastSecond); }

    synchronized void save(SharedPreferences p) {
        StringBuilder b = new StringBuilder();
        for (double[] q : pairs) b.append(Math.round(q[0])).append(',').append(Math.round(q[1])).append(',').append(q[2]).append(';');
        if (!b.toString().equals(p.getString(K, ""))) p.edit().putString(K, b.toString()).apply();
    }
    synchronized void load(SharedPreferences p) {
        pairs.clear();
        for (String s : p.getString(K, "").split(";")) {
            String[] a = s.split(",");
            try { if (a.length == 3) pairs.add(new double[]{Double.parseDouble(a[0]), Double.parseDouble(a[1]), Double.parseDouble(a[2])}); } catch (NumberFormatException ignore) {}
        }
    }
}
