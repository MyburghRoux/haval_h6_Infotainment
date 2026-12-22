package com.haval.h6dash;

import java.util.ArrayList;
import java.util.List;

/**
 * A recorded track to drive again, either way round (driver's picks, 2026-12-22): finds where the car is on it and
 * what comes next. A turn is a bend sharper than TURN_DEG between the 30 m before a spot and the 30 m after it, so
 * GPS wander on a straight doesn't count. Sums only, no Android: RouteTest drives it.
 */
final class Route {
    static final double TURN_DEG = 40, U_DEG = 150, BASE_M = 30, OFF_M = 60, THERE_M = 30, THIN_M = 4, MIN_M = 100;
    private static final double STEP_M = 5, GROUP_GAP_M = 15, BACK_M = 80, AHEAD_M = 400, OPPOSITE_COST_M = 40;
    private static final double M_PER_DEG = Math.toRadians(1) * 6371000;

    static final class Turn { final double at; final int arrow; Turn(double at, int arrow) { this.at = at; this.arrow = arrow; } }
    /** What to show: an arrow, the metres to it, and a word short enough for the HUD. */
    static final class Cue {
        final int arrow; final double metres; final String text; final boolean done;
        Cue(int arrow, double metres, String text, boolean done) { this.arrow = arrow; this.metres = metres; this.text = text; this.done = done; }
    }

    private final double[] la, lo, cum;
    final double total;
    final List<Turn> turns = new ArrayList<Turn>();
    /** Metres along the track, and off it, at the last fix. */
    double s = -1, off = Double.NaN;
    private int wrongWay;

    private Route(double[] la, double[] lo, double[] cum) {
        this.la = la; this.lo = lo; this.cum = cum; total = cum[cum.length - 1];
        findTurns();
    }

    /** From {lat, lon} points in the order they were driven; null when there's too little to follow. */
    static Route of(List<double[]> pts, boolean backwards) {
        List<double[]> k = new ArrayList<double[]>();
        for (int i = 0; i < pts.size(); i++) {
            double[] p = pts.get(backwards ? pts.size() - 1 - i : i);
            double[] l = k.isEmpty() ? null : k.get(k.size() - 1);
            if (l == null || TrackRecorder.metres(l[0], l[1], p[0], p[1]) >= THIN_M) k.add(p);
        }
        if (k.size() < 2) return null;
        double[] la = new double[k.size()], lo = new double[k.size()], cum = new double[k.size()];
        for (int i = 0; i < la.length; i++) {
            la[i] = k.get(i)[0]; lo[i] = k.get(i)[1];
            if (i > 0) cum[i] = cum[i - 1] + TrackRecorder.metres(la[i - 1], lo[i - 1], la[i], lo[i]);
        }
        return cum[cum.length - 1] < MIN_M ? null : new Route(la, lo, cum);
    }

    /** The point this many metres along. */
    private double[] at(double m) {
        m = Math.max(0, Math.min(total, m));
        int i = java.util.Arrays.binarySearch(cum, m);
        if (i >= 0) return new double[]{la[i], lo[i]};
        i = -i - 2;   // the point before
        double f = (m - cum[i]) / (cum[i + 1] - cum[i]);
        return new double[]{la[i] + f * (la[i + 1] - la[i]), lo[i] + f * (lo[i + 1] - lo[i])};
    }
    private double dir(double from, double to) {
        double[] a = at(from), b = at(to);
        return TrackRecorder.bearing(a[0], a[1], b[0], b[1]);
    }

    private void findTurns() {
        double peak = 0, peakAt = 0, lastAt = -1;
        for (double m = BASE_M; m <= total - BASE_M; m += STEP_M) {
            double bend = RoadWatch.wrap(dir(m, m + BASE_M) - dir(m - BASE_M, m));
            if (Math.abs(bend) < TURN_DEG) continue;
            boolean same = lastAt >= 0 && m - lastAt <= GROUP_GAP_M && (bend < 0) == (peak < 0);
            if (!same) { add(peak, peakAt); peak = 0; }
            if (Math.abs(bend) > Math.abs(peak)) { peak = bend; peakAt = m; }
            lastAt = m;
        }
        add(peak, peakAt);
    }
    private void add(double bend, double m) {
        if (bend != 0) turns.add(new Turn(m, Math.abs(bend) >= U_DEG ? ClusterBridge.U_TURN : bend < 0 ? ClusterBridge.LEFT : ClusterBridge.RIGHT));
    }

    /** Where on the track the car is: near where it last was if it can, else anywhere. A track crosses and doubles back on itself. */
    private void locate(double lat, double lon, double heading) {
        double[] best = s < 0 ? null : nearest(lat, lon, heading, s - BACK_M, s + AHEAD_M);
        if (best == null || best[1] > OFF_M) best = nearest(lat, lon, heading, 0, total);
        s = best[0]; off = best[1];
    }
    private double[] nearest(double lat, double lon, double heading, double from, double to) {
        double k = Math.cos(Math.toRadians(lat)), cost = Double.MAX_VALUE;
        double[] out = null;
        for (int i = 0; i + 1 < la.length; i++) {
            if (cum[i + 1] < from || cum[i] > to) continue;
            double ax = (lo[i] - lon) * k * M_PER_DEG, ay = (la[i] - lat) * M_PER_DEG;
            double bx = (lo[i + 1] - lon) * k * M_PER_DEG, by = (la[i + 1] - lat) * M_PER_DEG;
            double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
            double f = len == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len));
            double d = Math.hypot(ax + f * dx, ay + f * dy), m = cum[i] + f * (cum[i + 1] - cum[i]);
            double c = d + (s < 0 ? 0 : 0.01 * Math.abs(m - s));
            if (!Double.isNaN(heading) && Math.abs(RoadWatch.wrap(Math.toDegrees(Math.atan2(dx, dy)) - heading)) > 100) c += OPPOSITE_COST_M;
            if (c < cost) { cost = c; out = new double[]{m, d}; }
        }
        return out;
    }

    /** Once a second. heading: where the car's nose points, NaN when not known; moving: that heading is fresh. */
    Cue cue(double lat, double lon, double heading, boolean moving) {
        locate(lat, lon, moving ? heading : Double.NaN);
        if (off > OFF_M) {
            double[] p = at(s);
            wrongWay = 0;
            int a = Double.isNaN(heading) ? ClusterBridge.STRAIGHT : ClusterBridge.arrowFor(TrackRecorder.bearing(lat, lon, p[0], p[1]) - heading);
            return new Cue(a, off, "Track", false);
        }
        double left = total - s;
        if (left < THERE_M) return new Cue(ClusterBridge.ARRIVE, left, "Arrived", true);
        boolean wrong = moving && !Double.isNaN(heading) && Math.abs(RoadWatch.wrap(dir(s - 10, s + 10) - heading)) > 120;
        wrongWay = wrong ? wrongWay + 1 : 0;
        if (wrongWay >= 4) return new Cue(ClusterBridge.U_TURN, 0, "Turn", false);
        for (Turn t : turns) if (t.at > s + 2) return new Cue(t.arrow, t.at - s, "Track", false);
        return new Cue(ClusterBridge.ARRIVE, left, "End", false);
    }
}
