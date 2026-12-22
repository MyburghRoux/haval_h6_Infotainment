package com.haval.h6dash;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Places the driver saves on the way (2026-12-22): a gate, a camp, a bump, a turn-off. Coming up to one again shows the
 * distance on the cluster and HUD. Kept in the app's own files.
 */
final class Spots {
    static final int GATE = 0, CAMP = 1, BUMP = 2, SPOT = 3, LEFT = 4, RIGHT = 5;
    static final String[] NAMES = {"Gate", "Camp", "Bump", "Spot", "Turn left", "Turn right"};
    static final double AHEAD_M = 400, PASSED_M = 15, SIDE_M = 30, MIN_KMH = 5;
    static final int MAX = 300;

    static final class Spot {
        final int type; final double lat, lon, heading; final long at;
        Spot(int type, double lat, double lon, double heading, long at) { this.type = type; this.lat = lat; this.lon = lon; this.heading = heading; this.at = at; }
        String name() { return NAMES[type]; }
        /** For the HUD, which has room for about seven letters. */
        String hud() { return type >= LEFT ? "Turn" : NAMES[type]; }
        /** The arrow when driving up to it: a turn-off is on the other side from the other direction. */
        int arrow(double hd) {
            if (type < LEFT) return ClusterBridge.STRAIGHT;
            boolean left = type == LEFT;
            if (!Double.isNaN(heading) && !Double.isNaN(hd) && Math.abs(RoadWatch.wrap(heading - hd)) > 90) left = !left;
            return left ? ClusterBridge.LEFT : ClusterBridge.RIGHT;
        }
    }

    private static Spots instance;
    static synchronized Spots get(Context c) { if (instance == null) instance = new Spots(new File(c.getApplicationContext().getFilesDir(), "spots.txt")); return instance; }

    private final File file;
    private final List<Spot> all = new ArrayList<Spot>();

    Spots(File f) {
        file = f;
        try {
            if (f.exists()) for (String s : new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").split("\n")) {
                String[] a = s.split(",");
                if (a.length < 5) continue;
                int t = Integer.parseInt(a[0]);
                if (t >= 0 && t < NAMES.length) all.add(new Spot(t, Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]), Long.parseLong(a[4])));
            }
        } catch (Throwable t) { L.w("spots: load " + t); }
    }

    synchronized int size() { return all.size(); }
    synchronized void add(int type, double lat, double lon, double heading, long now) {
        if (all.size() >= MAX) all.remove(0);
        all.add(new Spot(type, lat, lon, heading, now));
        save();
    }
    synchronized void remove(Spot s) { all.remove(s); save(); }

    /** Nearest first; newest first without a position. */
    synchronized List<Spot> near(final double lat, final double lon) {
        List<Spot> l = new ArrayList<Spot>(all);
        java.util.Collections.sort(l, new java.util.Comparator<Spot>() { public int compare(Spot a, Spot b) {
            return Double.isNaN(lat) ? Long.compare(b.at, a.at)
                    : Double.compare(TrackRecorder.metres(lat, lon, a.lat, a.lon), TrackRecorder.metres(lat, lon, b.lat, b.lon));
        }});
        return l;
    }

    /** The one coming up on this road, or null. */
    synchronized Spot ahead(double lat, double lon, double heading, double kmh) {
        if (Double.isNaN(heading) || Double.isNaN(kmh) || kmh < MIN_KMH) return null;
        Spot best = null; double bd = AHEAD_M;
        for (Spot s : all) {
            double d = TrackRecorder.metres(lat, lon, s.lat, s.lon);
            if (d > bd || d < PASSED_M) continue;
            double off = RoadWatch.wrap(TrackRecorder.bearing(lat, lon, s.lat, s.lon) - heading);
            if (Math.abs(off) > 45 || d * Math.sin(Math.toRadians(Math.abs(off))) > SIDE_M) continue;
            best = s; bd = d;
        }
        return best;
    }

    private void save() {
        StringBuilder b = new StringBuilder();
        for (Spot s : all) b.append(String.format(Locale.US, "%d,%.6f,%.6f,%.0f,%d\n", s.type, s.lat, s.lon, s.heading, s.at));
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file), "UTF-8")) { w.write(b.toString()); }
        catch (Throwable t) { L.w("spots: save " + t); }
    }
}
