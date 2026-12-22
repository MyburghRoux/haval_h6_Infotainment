package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * Off-road › Cluster (2026-12-22): tilt and arrows on the instrument cluster, with parked tests to see
 * whether this cluster and HUD draw them, and the 360 camera's see-through ground and guide lines.
 */
final class ClusterPage extends Page {
    private final Car car;
    private final RectF tiltSw = new RectF(), arrowSw = new RectF(), groundSw = new RectF(), linesSw = new RectF(), openBtn = new RectF();
    private final RectF[] testR = new RectF[6];
    static final String[] TESTS = {"Arrow left", "Arrow right", "Straight on", "Nose up 15°", "Left side down 15°", "Clear"};
    /** Set by MainActivity. */
    TrailCamera cam;
    Runnable openTrail;

    ClusterPage(Car car) { super("Cluster"); this.car = car; for (int i = 0; i < testR.length; i++) testR[i] = new RectF(); }

    private void flip(String key, boolean now) { car.prefs.edit().putBoolean(key, !now).apply(); }

    @Override boolean tap(float x, float y) {
        Controls k = car.controls;
        if (tiltSw.contains(x, y)) { flip(ClusterGuide.K_TILT, ClusterGuide.tiltOn(car.prefs)); return true; }
        if (arrowSw.contains(x, y)) { flip(ClusterGuide.K_ARROWS, ClusterGuide.arrowsOn(car.prefs)); return true; }
        if (groundSw.contains(x, y)) { flip(TrailCamera.K_GROUND, TrailCamera.groundOn(car.prefs)); if (cam != null) cam.extras(); return true; }
        if (linesSw.contains(x, y)) { flip(TrailCamera.K_LINES, TrailCamera.linesOn(car.prefs)); if (cam != null) cam.extras(); return true; }
        if (openBtn.contains(x, y)) {
            // the off-road preset: see-through ground, guide lines and the side camera together
            car.prefs.edit().putBoolean(TrailCamera.K_GROUND, true).putBoolean(TrailCamera.K_LINES, true).apply();
            if (openTrail != null) openTrail.run();
            if (cam != null) { if (cam.on()) cam.extras(); else cam.open(); }
            return true;
        }
        for (int i = 0; i < testR.length; i++) if (testR[i].contains(x, y)) { k.clusterTest(i); return true; }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        android.content.SharedPreferences p = car.prefs;
        float top = 80, h = 532;
        float x = 40, w = 600;
        d.card(c, x, top, w, h, "ON THE CLUSTER", null, 0);
        sw(c, d, x, top + 88, w, "The car's tilt", "Slope and roll for the cluster's off-road page.", ClusterGuide.tiltOn(p), tiltSw);
        sw(c, d, x, top + 188, w, "Arrows", "To a saved pothole ahead, or back to the tar.", ClusterGuide.arrowsOn(p), arrowSw);
        d.line(c, x + 24, top + 256, x + w - 24, top + 256, Pal.EDGE, 1);
        d.wrap(c, x + 24, top + 296, w - 48, "Try the tests first: nobody has seen yet whether this cluster and head-up display draw these. "
                + "For the tar arrow, tap Guide me on Trail log.", 18, Pal.SILVER, Draw.MED, 26);
        d.wrap(c, x + 24, top + 410, w - 48, "While CarPlay is giving directions, leave Arrows off: both use the same place.", 18, Pal.DIM, Draw.MED, 26);

        x = 656; w = 600;
        d.card(c, x, top, w, h, "TRY IT, PARKED", null, 0);
        float bw = (w - 48 - 14) / 2;
        for (int i = 0; i < testR.length; i++)
            TrailPage.flatButton(c, d, x + 24 + (i % 2) * (bw + 14), top + 62 + (i / 2) * 78, bw, 64, TESTS[i], false, testR[i]);
        d.wrap(c, x + 24, top + 330, w - 48, "Tap one, then look at the cluster and the head-up display. Each test clears itself after 10 seconds.", 18, Pal.SILVER, Draw.MED, 26);
        Controls k = car.controls;
        boolean recent = k.lastAt != 0 && System.currentTimeMillis() - k.lastAt < 12000 && k.last.startsWith("Cluster");
        d.wrap(c, x + 24, top + 430, w - 48, recent ? k.last : "Cluster link: " + car.cluster.note, 18, recent ? (k.lastOk < 0 ? Pal.RED : Pal.GREEN) : Pal.DIM, Draw.MED, 26);

        x = 1272; w = Pal.CX1 - 1272;
        d.card(c, x, top, w, h, "360 CAMERA", null, 0);
        sw(c, d, x, top + 88, w, "See-through ground", "The ground under the car, if this camera has it.", TrailCamera.groundOn(p), groundSw);
        sw(c, d, x, top + 188, w, "Guide lines", "Where the wheels are heading.", TrailCamera.linesOn(p), linesSw);
        d.line(c, x + 24, top + 256, x + w - 24, top + 256, Pal.EDGE, 1);
        TrailPage.flatButton(c, d, x + 24, top + 280, w - 48, 64, "Off-road camera", false, openBtn);
        d.wrap(c, x + 24, top + 384, w - 48, "Opens the side camera on Trail with both switched on. The camera's own settings come back when it closes.", 18, Pal.SILVER, Draw.MED, 26);
        String n = cam == null ? "" : cam.extrasNote;
        if (!n.isEmpty()) d.wrap(c, x + 24, top + 480, w - 48, n, 16, Pal.DIM, Draw.MED, 22);
    }

    private static void sw(Canvas c, Draw d, float x, float y, float w, String name, String what, boolean on, RectF out) {
        d.text(c, x + 24, y, name, 22, Pal.TEXT, Draw.MED, Draw.L);
        d.textFit(c, x + 24, y + 30, what, 17, w - 144, Pal.DIM, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y, on, out);
    }
}
