package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Drive › "Road watch" (driver's asks, 2026-12-18): pothole memory and the hard-brake / jolt snapshots. */
final class RoadPage extends Page {
    private final Context ctx;
    private final Car car;
    private final RectF warnSw = new RectF(), soundSw = new RectF(), clearBtn = new RectF();
    private long clearArmed;

    RoadPage(Context ctx, Car car) { super("Road"); this.ctx = ctx; this.car = car; }

    @Override boolean tap(float x, float y) {
        RoadWatch rw = RoadWatch.get(ctx);
        android.content.SharedPreferences p = rw.prefs();
        if (warnSw.contains(x, y)) { p.edit().putBoolean(RoadWatch.K_WARN, !rw.warnOn()).apply(); return true; }
        if (soundSw.contains(x, y)) { p.edit().putBoolean(RoadWatch.K_SOUND, !rw.soundOn()).apply(); return true; }
        if (clearBtn.contains(x, y)) {
            long now = System.currentTimeMillis();
            if (now - clearArmed < 4000) { rw.clearPotholes(); clearArmed = 0; } else clearArmed = now;
            return true;
        }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        potholes(c, d, 40, 80, 600, 532);
        snapshots(c, d, 656, 80, 1224, 532);
    }

    // ---------------------------------------------------------------- potholes
    private void potholes(Canvas c, Draw d, float x, float y, float w, float h) {
        RoadWatch rw = RoadWatch.get(ctx);
        int n, most = 0; synchronized (rw.potholes) { n = rw.potholes.size(); for (RoadWatch.Pothole q : rw.potholes) most = Math.max(most, q.hits); }
        d.card(c, x, y, w, h, "POTHOLE MEMORY", "warns you on the way to a known one", 0);
        float bw = d.text(c, x + 24, y + 124, String.valueOf(n), 64, Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 24 + bw + 12, y + 124, n == 1 ? "pothole saved" : "potholes saved" + (most > 1 ? " · worst hit " + most + " times" : ""), 19, Pal.SILVER, Draw.MED, Draw.L);
        double ah = rw.aheadM;
        if (!Double.isNaN(ah)) d.text(c, x + 24, y + 168, "One ahead: " + Math.round(ah) + " m", 22, Pal.AMB2, Draw.MED, Draw.L);
        d.text(c, x + 24, y + 222, "Warn me ahead", 19, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 216, rw.warnOn(), warnSw);
        d.text(c, x + 24, y + 270, "Beep", 19, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 264, rw.soundOn(), soundSw);
        d.wrap(c, x + 24, y + 320, w - 48, "A sharp jolt on an otherwise smooth road is saved with the spot and the direction you were driving. "
                + "On the way to it, about " + Math.round(RoadWatch.WARN_AHEAD_M) + " m before, the header says \"Pothole ahead\". Passed three times without a jolt, it's forgotten (fixed).",
                16, Pal.SILVER, Draw.MED, 23);
        boolean armed = System.currentTimeMillis() - clearArmed < 4000;
        TrailPage.flatButton(c, d, x + 24, y + h - 66, w - 48, 46, armed ? "Tap again to forget them all" : "Forget all potholes", armed, clearBtn);
    }

    private void snapshots(Canvas c, Draw d, float x, float y, float w, float h) {
        RoadWatch rw = RoadWatch.get(ctx);
        d.card(c, x, y, w, h, "HARD BRAKE & JOLT SNAPSHOTS", "30 s before, 10 s after", 0);
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM  HH:mm", Locale.US);
        List<RoadWatch.Event> evs = car.demo ? demoEvents() : rw.events;
        float[] col = {x + 24, x + 250, x + 470, x + 640, x + 800};
        String[] head = {"WHEN", "WHAT", "FORCE", "SPEED", "WHERE"};
        for (int i = 0; i < head.length; i++) d.text(c, col[i], y + 80, head[i], 13, Pal.DIM, Draw.MED, Draw.L, 2);
        int k = 0;
        synchronized (rw.events) {
            for (RoadWatch.Event e : evs) {
                if (k == 10) break;
                float ry = y + 120 + k * 36;
                d.text(c, col[0], ry, f.format(new Date(e.t)), 17, Pal.SILVER, Draw.MED, Draw.L);
                d.text(c, col[1], ry, e.kind, 18, e.kind.startsWith("Hard") ? Pal.TEXT : Pal.WARN2, Draw.MED, Draw.L);
                d.text(c, col[2], ry, String.format(Locale.US, "%.2f g", e.peak), 18, Pal.TEXT, Draw.MED, Draw.L);
                d.text(c, col[3], ry, Double.isNaN(e.kmh) ? Draw.DASH : Math.round(e.kmh) + " km/h", 18, Pal.TEXT, Draw.MED, Draw.L);
                d.textFit(c, col[4], ry, Double.isNaN(e.lat) ? "no GPS" : String.format(Locale.US, "%.5f, %.5f", e.lat, e.lon), 16, x + w - 24 - col[4], Pal.SILVER, Draw.MED, Draw.L);
                k++;
            }
        }
        if (k == 0) d.wrap(c, x + 24, y + 124, w - 48, "None yet. A hard brake (over " + RoadWatch.HARD_BRAKE_G + " g) or a big jolt saves what the car did in the 30 s before and 10 s after: speed, g, steering, revs, gear, drive mode and place.",
                17, Pal.SILVER, Draw.MED, 24);
        d.textFit(c, x + 24, y + h - 22, "Saved as CSV files in events/ (tools/car.sh pull copies them). This unit's 360 cameras can't be photographed, so the snapshot is the car's data.",
                14, w - 48, Pal.DIM, Draw.MED, Draw.L);
    }

    // demo mode: what the snapshot list looks like in use
    private static List<RoadWatch.Event> demoEvents() {
        List<RoadWatch.Event> l = new java.util.ArrayList<RoadWatch.Event>();
        long now = System.currentTimeMillis();
        RoadWatch.Event a = new RoadWatch.Event(); a.t = now - 3 * 3600000L; a.kind = "Hard brake"; a.peak = 0.71; a.kmh = 82; l.add(a);
        RoadWatch.Event b = new RoadWatch.Event(); b.t = now - 2 * 86400000L; b.kind = "Big jolt"; b.peak = 1.12; b.kmh = 64; l.add(b);
        return l;
    }
}
