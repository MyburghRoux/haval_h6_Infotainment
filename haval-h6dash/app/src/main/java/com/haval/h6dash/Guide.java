package com.haval.h6dash;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the driver asked to be guided along or to (2026-12-22): a recorded track, the way out along this one, or a saved
 * place. One at a time, until it's reached or stopped. ClusterGuide puts it on the cluster and HUD. Shared by the
 * screen's car and the background one, so it carries on while CarPlay is showing.
 */
final class Guide {
    static final long DONE_MS = 8000, FIX_MS = 5000;

    private static volatile Route route;
    private static volatile Spots.Spot target;
    /** What it's following, for the page; "" when nothing. And why something didn't start. */
    static volatile String title = "", note = "";
    /** The last thing shown (null: nothing to say, or no GPS). */
    static volatile Route.Cue cue;
    private static volatile int seq;
    private static long doneAt;

    static boolean on() { return route != null || target != null; }

    static synchronized void stop() { seq++; route = null; target = null; cue = null; title = ""; note = ""; doneAt = 0; ClusterGuide.back = false; }

    /** Follow a saved track, the way it was driven or backwards. */
    static void follow(final File f, final boolean backwards, final String name) {
        stop();
        final int my = seq;
        note = "Opening the track…";
        new Thread(new Runnable() { public void run() { begin(my, read(f), backwards, (backwards ? "Back along " : "Along ") + name); } }, "h6dash-track").start();
    }

    /** Back along what's been recorded so far. */
    static void wayOut(final TrackRecorder tr) {
        stop();
        final int my = seq;
        new Thread(new Runnable() { public void run() {
            List<double[]> p = new ArrayList<double[]>();
            for (TrackRecorder.Pt q : tr.snapshot()) p.add(new double[]{q.lat, q.lon});
            begin(my, p, true, "Way out, along your track");
        }}, "h6dash-track").start();
    }

    private static void begin(int my, List<double[]> pts, boolean backwards, String name) {
        Route r = null;
        try { r = Route.of(pts, backwards); } catch (Throwable t) { L.w("guide: " + t); }
        synchronized (Guide.class) {
            if (my != seq) return;   // something else was picked meanwhile
            if (r == null) { note = "That track is too short to follow."; return; }
            route = r; title = name; note = "";
            L.i("guide: " + Math.round(r.total) + " m, " + r.turns.size() + " turns");
        }
    }

    static synchronized void to(Spots.Spot s) { stop(); target = s; title = "To: " + s.name(); }

    /** Once a second from the car's loop. */
    static synchronized Route.Cue step(Car c, long now) {
        Route r = route; Spots.Spot t = target;
        if (r == null && t == null) return cue = null;
        if (Double.isNaN(c.lat) || now - c.fixAt > FIX_MS) return cue = null;
        Route.Cue q;
        if (r != null) q = r.cue(c.lat, c.lon, c.headingDeg, now - c.gpsSpeedAt < 3000 && c.gpsSpeedKmh > 5);
        else {
            double d = TrackRecorder.metres(c.lat, c.lon, t.lat, t.lon);
            q = d < Route.THERE_M ? new Route.Cue(ClusterBridge.ARRIVE, d, t.hud(), true)
                    : new Route.Cue(Double.isNaN(c.headingDeg) ? ClusterBridge.STRAIGHT : ClusterBridge.arrowFor(TrackRecorder.bearing(c.lat, c.lon, t.lat, t.lon) - c.headingDeg), d, t.hud(), false);
        }
        if (q.done) {
            if (doneAt == 0) { doneAt = now; L.i("guide: there"); }
            if (now - doneAt > DONE_MS) { stop(); note = "You're there."; return null; }
        } else doneAt = 0;
        return cue = q;
    }

    // ---------------------------------------------------------------- saved tracks
    static final class Track { final File file; final double km; Track(File f, double km) { file = f; this.km = km; } }
    static volatile List<Track> tracks = new ArrayList<Track>();
    private static final Map<String, Double> KM = new ConcurrentHashMap<String, Double>();
    private static volatile boolean listing;

    /** Reads the list again, away from the screen's thread. Tracks under 100 m and the one being recorded are left out. */
    static void refresh(final TrackRecorder tr) {
        if (listing) return;
        listing = true;
        new Thread(new Runnable() { public void run() {
            try {
                List<Track> l = new ArrayList<Track>();
                File now = tr.recording();
                for (File f : tr.files()) {
                    if (!f.getName().endsWith(".gpx") || f.equals(now)) continue;
                    String k = f.getName() + f.length();
                    Double km = KM.get(k);
                    if (km == null) {
                        double m = 0; double[] was = null;
                        for (double[] p : read(f)) { if (was != null) m += TrackRecorder.metres(was[0], was[1], p[0], p[1]); was = p; }
                        KM.put(k, km = m / 1000);
                    }
                    if (km * 1000 >= Route.MIN_M) l.add(new Track(f, km));
                }
                tracks = l;
            } catch (Throwable t) { L.w("guide: tracks " + t); }
            finally { listing = false; }
        }}, "h6dash-tracks").start();
    }

    /** The {lat, lon} points of a GPX file. Read line by line, so one cut off by the engine stopping still works. */
    static List<double[]> read(File f) {
        List<double[]> l = new ArrayList<double[]>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            for (String s; (s = r.readLine()) != null; ) {
                int i = s.indexOf("<trkpt");
                if (i < 0) continue;
                try { l.add(new double[]{num(s, " lat=\"", i), num(s, " lon=\"", i)}); } catch (RuntimeException cutOff) { /* half a line */ }
            }
        } catch (Throwable t) { L.w("guide: read " + t); }
        return l;
    }
    private static double num(String s, String key, int from) {
        int a = s.indexOf(key, from) + key.length();
        if (a < key.length()) throw new IllegalArgumentException(key);
        return Double.parseDouble(s.substring(a, s.indexOf('"', a)));
    }
}
