package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * What H6 Dash shows on the instrument cluster and HUD (driver's picks 51 and 52, 2026-12-22): the car's tilt, and an
 * arrow to a saved pothole ahead or back to the tar. Both are off until the driver has seen the parked tests work.
 * Only sends when something changed, or often enough that the car doesn't call it stale.
 */
final class ClusterGuide {
    static final String K_TILT = "cluster.tilt", K_ARROWS = "cluster.arrows";
    static final long TILT_EVERY_MS = 5000, ARROW_EVERY_MS = 2000, FIX_MS = 5000;
    static final double THERE_M = 50;

    /** The driver asked for the way back to tar (Trail log). Ends by itself at the tar. */
    static volatile boolean back;

    private long tiltAt, arrowAt;
    private int pitchWas = 999, rollWas = 999, arrowWas = -1, metresWas;
    private String nameWas = "";
    private boolean navigating, tilting;

    static boolean tiltOn(SharedPreferences p) { return p.getBoolean(K_TILT, false); }
    static boolean arrowsOn(SharedPreferences p) { return p.getBoolean(K_ARROWS, false); }

    /** Once a second from the car's loop. */
    void step(Car c, long now) {
        if (c.demo) return;
        tilt(c, now);
        arrows(c, now);
    }

    private void tilt(Car c, long now) {
        boolean on = tiltOn(c.prefs) && Auto.running(c) && !Double.isNaN(c.pitch) && !Double.isNaN(c.roll);
        if (!on) {
            if (tilting) { tilting = false; pitchWas = rollWas = 999; c.controls.clusterTilt(Double.NaN, Double.NaN); }
            return;
        }
        int p = (int) Math.round(c.pitch), r = (int) Math.round(c.roll);
        if (p == pitchWas && r == rollWas && now - tiltAt < TILT_EVERY_MS) return;
        pitchWas = p; rollWas = r; tiltAt = now; tilting = true;
        c.controls.clusterTilt(c.pitch, c.roll);
    }

    private void arrows(Car c, long now) {
        int arrow = -1; double m = Double.NaN; String name = "";
        if (arrowsOn(c.prefs) && Auto.running(c)) {
            RoadWatch rw = RoadWatch.get(c.context());
            RoadWatch.Pothole hole = rw.ahead;
            boolean fix = !Double.isNaN(c.lat) && now - c.fixAt < FIX_MS;
            if (hole != null && !Double.isNaN(rw.aheadM)) { arrow = ClusterBridge.STRAIGHT; m = rw.aheadM; name = "Pothole"; }
            else if (back && fix && !Double.isNaN(rw.tarLat)) {
                m = TrackRecorder.metres(c.lat, c.lon, rw.tarLat, rw.tarLon);
                name = "Tar road";
                if (m < THERE_M) { back = false; arrow = ClusterBridge.ARRIVE; }
                else if (!Double.isNaN(c.headingDeg)) arrow = ClusterBridge.arrowFor(TrackRecorder.bearing(c.lat, c.lon, rw.tarLat, rw.tarLon) - c.headingDeg);
            }
        }
        if (Double.isNaN(m)) back &= !Double.isNaN(RoadWatch.get(c.context()).tarLat);   // back on tar: nothing to go back to
        if (arrow < 0) {
            if (navigating) { navigating = false; arrowWas = -1; c.controls.clusterNavigating(false); }
            return;
        }
        int mr = (int) Math.round(m / 10) * 10;
        if (arrow == arrowWas && mr == metresWas && name.equals(nameWas) && now - arrowAt < ARROW_EVERY_MS) return;
        if (!navigating) { navigating = true; c.controls.clusterNavigating(true); }
        arrowWas = arrow; metresWas = mr; nameWas = name; arrowAt = now;
        c.controls.clusterArrow(arrow, name, mr);
    }
}
