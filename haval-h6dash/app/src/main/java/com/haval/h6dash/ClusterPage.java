package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/** Off-road › Cluster (2026-12-22): arrows on the instrument cluster and head-up display, with parked tests. */
final class ClusterPage extends Page {
    private final Car car;
    private final RectF arrowSw = new RectF();
    private final RectF[] testR = new RectF[6];
    static final String[] TESTS = {"Arrow left", "Arrow right", "Straight on", "U-turn", "Arrived", "Clear"};

    ClusterPage(Car car) { super("Cluster"); this.car = car; for (int i = 0; i < testR.length; i++) testR[i] = new RectF(); }

    @Override boolean tap(float x, float y) {
        if (arrowSw.contains(x, y)) { car.prefs.edit().putBoolean(ClusterGuide.K_ARROWS, !ClusterGuide.arrowsOn(car.prefs)).apply(); return true; }
        for (int i = 0; i < testR.length; i++) if (testR[i].contains(x, y)) { car.controls.clusterTest(i); return true; }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = 80, h = 532, x = 40, w = (Pal.CX1 - 40 - 16) / 2;
        d.card(c, x, top, w, h, "ARROWS ON THE CLUSTER AND HUD", null, 0);
        d.text(c, x + 24, top + 88, "Arrows", 22, Pal.TEXT, Draw.MED, Draw.L);
        d.textFit(c, x + 24, top + 118, "To a saved pothole ahead, or back to the tar.", 17, w - 144, Pal.DIM, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, top + 88, ClusterGuide.arrowsOn(car.prefs), arrowSw);
        d.line(c, x + 24, top + 156, x + w - 24, top + 156, Pal.EDGE, 1);
        d.wrap(c, x + 24, top + 196, w - 48, "For the way back to the tar, tap Guide me on Trail log.", 18, Pal.SILVER, Draw.MED, 26);
        d.wrap(c, x + 24, top + 246, w - 48, "Leave Arrows off while CarPlay gives directions. Both use the same place, and ours can clear CarPlay's arrow.", 18, Pal.DIM, Draw.MED, 26);

        x += w + 16;
        d.card(c, x, top, w, h, "TRY IT, PARKED", null, 0);
        float bw = (w - 48 - 14) / 2;
        for (int i = 0; i < testR.length; i++)
            TrailPage.flatButton(c, d, x + 24 + (i % 2) * (bw + 14), top + 62 + (i / 2) * 78, bw, 64, TESTS[i], false, testR[i]);
        d.wrap(c, x + 24, top + 330, w - 48, "Tap one, then look at the cluster and the head-up display. Each test clears itself after 10 seconds.", 18, Pal.SILVER, Draw.MED, 26);
        Controls k = car.controls;
        boolean recent = k.lastAt != 0 && System.currentTimeMillis() - k.lastAt < 12000 && k.last.startsWith("Cluster");
        d.wrap(c, x + 24, top + 430, w - 48, recent ? k.last : "Cluster link: " + car.cluster.note, 18, recent ? (k.lastOk < 0 ? Pal.RED : Pal.GREEN) : Pal.DIM, Draw.MED, 26);
    }
}
