package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * What H6 Dash shows on the instrument cluster and HUD (driver's picks, 2026-12-22): what Guide is following, the way
 * back to the tar, and, each with its own switch, a saved pothole or place coming up. Sends when something changed, and again
 * every 2 s.
 */
final class ClusterGuide {
    static final String K_ARROWS = "cluster.arrows";
    static final long ARROW_EVERY_MS = 2000, FIX_MS = 5000;
    static final double THERE_M = 50;

    /** The driver asked for the way back to tar (Trail log). Ends by itself at the tar. */
    static volatile boolean back;

    private long arrowAt;
    private int arrowWas = -1, metresWas;
    private String nameWas = "";
    private boolean navigating;

    /** Saved places coming up (Guide). */
    static boolean arrowsOn(SharedPreferences p) { return p.getBoolean(K_ARROWS, false); }
    /** Potholes and speed bumps coming up (Road watch). One switch did both until 1.36: until this one is touched it's as that was. */
    static final String K_HOLES = "cluster.potholes";
    static boolean holesOn(SharedPreferences p) { return p.getBoolean(K_HOLES, arrowsOn(p)); }
    static void setHoles(SharedPreferences p, boolean on) { p.edit().putBoolean(K_HOLES, on).apply(); }
    static void setArrows(SharedPreferences p, boolean on) { p.edit().putBoolean(K_HOLES, holesOn(p)).putBoolean(K_ARROWS, on).apply(); }

    /** Once a second from the car's loop. */
    void step(Car c, long now) {
        if (!c.demo) arrows(c, now);
    }

    private void arrows(Car c, long now) {
        Route.Cue q = null, near = null;
        boolean running = Auto.running(c), fix = !Double.isNaN(c.lat) && now - c.fixAt < FIX_MS;
        RoadWatch rw = RoadWatch.get(c.context());
        if (running) {
            // what the driver asked for: a track, a place, or back to the tar
            q = Guide.step(c, now);
            if (q == null && back && !Guide.on() && fix && !Double.isNaN(rw.tarLat)) {
                double m = TrackRecorder.metres(c.lat, c.lon, rw.tarLat, rw.tarLon);
                if (m < THERE_M) { back = false; q = new Route.Cue(ClusterBridge.ARRIVE, m, "Tar", true); }
                else if (!Double.isNaN(c.headingDeg)) q = new Route.Cue(ClusterBridge.arrowFor(TrackRecorder.bearing(c.lat, c.lon, rw.tarLat, rw.tarLon) - c.headingDeg), m, "Tar", false);
            }
            // by themselves, each with its switch on: a saved pothole or place coming up. Whichever comes first is shown.
            boolean holes = holesOn(c.prefs), places = arrowsOn(c.prefs);
            if (holes || places) {
                RoadWatch.Pothole ph = rw.ahead;
                if (holes && ph != null && !Double.isNaN(rw.aheadM)) near = new Route.Cue(ClusterBridge.NONE, rw.aheadM, ph.name(), false);   // words only: an arrow looked like a direction
                Spots.Spot s = places && fix ? Spots.get(c.context()).ahead(c.lat, c.lon, c.headingDeg, c.speedKmh) : null;
                if (s != null) {
                    double m = TrackRecorder.metres(c.lat, c.lon, s.lat, s.lon);
                    if (near == null || m < near.metres) near = new Route.Cue(s.arrow(c.headingDeg), m, s.hud(), false);
                }
                if (near != null && (q == null || near.metres < q.metres)) q = near;
            }
        }
        if (back && Double.isNaN(rw.tarLat)) back = false;   // back on tar: nothing to go back to
        if (q == null) {
            if (navigating) { navigating = false; arrowWas = -1; c.controls.clusterNavigating(false); }
            return;
        }
        int mr = (int) Math.round(q.metres / 10) * 10;
        if (q.arrow == arrowWas && mr == metresWas && q.text.equals(nameWas) && now - arrowAt < ARROW_EVERY_MS) return;
        if (!navigating) { navigating = true; c.controls.clusterNavigating(true); }
        arrowWas = q.arrow; metresWas = mr; nameWas = q.text; arrowAt = now;
        c.controls.clusterArrow(q.arrow, q.text, mr);
    }
}
