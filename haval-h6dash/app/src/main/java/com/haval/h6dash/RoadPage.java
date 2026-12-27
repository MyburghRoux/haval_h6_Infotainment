package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Drive › "Road watch" (driver's asks, 2026-12-18): pothole memory and the hard-brake / jolt snapshots. On the right
 * the saved potholes, each with its own Remove (driver, 2026-12-26), or the snapshots.
 */
final class RoadPage extends Page {
    private final Context ctx;
    private final Car car;
    private final RectF warnSw = new RectF(), soundSw = new RectF(), dashOnly = new RectF(), hudToo = new RectF(), clearBtn = new RectF();
    private long clearArmed;
    // the pothole list: nearest first when the page opens; it keeps its order after that, so a row never moves under a finger
    static final int ROWS = 5;
    static final long UNDO_MS = 10000;
    private final RectF swapBtn = new RectF(), prevBtn = new RectF(), nextBtn = new RectF(), undoBtn = new RectF();
    private final RectF[] removeBtn = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    private final List<RoadWatch.Pothole> list = new ArrayList<RoadWatch.Pothole>();
    private int listSeen = -1, first;
    private boolean snaps, sorted;
    private RoadWatch.Pothole gone;
    private int goneAt;
    private long goneTime;

    RoadPage(Context ctx, Car car) { super("Road"); this.ctx = ctx; this.car = car; }

    @Override boolean tap(float x, float y) {
        RoadWatch rw = RoadWatch.get(ctx);
        android.content.SharedPreferences p = rw.prefs();
        if (warnSw.contains(x, y)) { p.edit().putBoolean(RoadWatch.K_WARN, !rw.warnOn()).apply(); return true; }
        if (soundSw.contains(x, y)) { p.edit().putBoolean(RoadWatch.K_SOUND, !rw.soundOn()).apply(); return true; }
        if (dashOnly.contains(x, y) || hudToo.contains(x, y)) { ClusterGuide.setHoles(car.prefs, hudToo.contains(x, y)); return true; }
        if (clearBtn.contains(x, y)) {
            long now = System.currentTimeMillis();
            if (now - clearArmed < 4000) { rw.clearPotholes(); clearArmed = 0; } else clearArmed = now;
            return true;
        }
        if (swapBtn.contains(x, y)) { snaps = !snaps; return true; }
        if (prevBtn.contains(x, y)) { first = Math.max(0, first - ROWS); return true; }
        if (nextBtn.contains(x, y)) { first += ROWS; return true; }
        if (undoBtn.contains(x, y) && gone != null) {
            list.add(Math.min(goneAt, list.size()), gone);
            if (!car.demo) rw.restore(gone);
            gone = null;
            return true;
        }
        for (int i = 0; i < ROWS; i++) if (removeBtn[i].contains(x, y) && first + i < list.size()) {
            goneAt = first + i; gone = list.remove(goneAt); goneTime = System.currentTimeMillis();
            if (!car.demo) rw.forget(gone);
            return true;
        }
        return false;
    }

    @Override void onShow() { sorted = false; first = 0; gone = null; }
    @Override boolean animating() { return gone != null; }

    @Override void draw(Canvas c, Draw d, Car car) {
        potholes(c, d, 40, 80, 600, 532);
        for (RectF r : new RectF[]{prevBtn, nextBtn, undoBtn}) r.setEmpty();
        for (RectF r : removeBtn) r.setEmpty();
        if (snaps) snapshots(c, d, 656, 80, 1224, 532); else saved(c, d, 656, 80, 1224, 532);
        TrailPage.flatButton(c, d, 656 + 1224 - 24 - 220, 80 + 12, 220, 58, snaps ? "Potholes" : "Snapshots", false, swapBtn);
    }

    // ---------------------------------------------------------------- potholes
    private void potholes(Canvas c, Draw d, float x, float y, float w, float h) {
        RoadWatch rw = RoadWatch.get(ctx);
        int n, most = 0, bumps = 0; synchronized (rw.potholes) { n = rw.potholes.size(); for (RoadWatch.Pothole q : rw.potholes) if (q.bump) bumps++; else most = Math.max(most, q.hits); }
        d.card(c, x, y, w, h, "POTHOLES & SPEED BUMPS", null, 0);
        float bw = d.text(c, x + 24, y + 124, String.valueOf(n), 64, Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 24 + bw + 12, y + 124, "saved" + (bumps > 0 ? " · " + bumps + (bumps == 1 ? " speed bump" : " speed bumps") : "") + (most > 1 ? " · worst hit " + most + " times" : ""), 19, Pal.SILVER, Draw.MED, Draw.L);
        double ah = rw.aheadM;
        if (!Double.isNaN(ah)) d.text(c, x + 24, y + 168, "One ahead: " + Math.round(ah) + " m", 22, Pal.AMB2, Draw.MED, Draw.L);
        d.text(c, x + 24, y + 216, "Warn me ahead", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 208, rw.warnOn(), warnSw);
        d.text(c, x + 24, y + 280, "Beep", 22, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 272, rw.soundOn(), soundSw);
        // where the warning shows: the H6 Dash screen always, the HUD and cluster if wanted (driver, 2026-12-27)
        boolean hud = ClusterGuide.holesOn(car.prefs);
        float hw = (w - 48 - 12) / 2;
        TrailPage.flatButton(c, d, x + 24, y + 306, hw, 58, "H6 Dash only", !hud, dashOnly);
        TrailPage.flatButton(c, d, x + 36 + hw, y + 306, hw, 58, "HUD & cluster too", hud, hudToo);
        d.textFit(c, x + 24, y + 424, "Using CarPlay directions? Pick H6 Dash only.", 18, w - 48, Pal.SILVER, Draw.MED, Draw.L);
        // one line of explanation (docs/UX.md)
        d.textFit(c, x + 24, y + 394, "Warns " + Math.round(RoadWatch.WARN_AHEAD_M) + " m before one you saved. Speed bumps only over " + Math.round(RoadWatch.BUMP_KMH) + " km/h.", 18, w - 48, Pal.SILVER, Draw.MED, Draw.L);
        boolean armed = System.currentTimeMillis() - clearArmed < 4000;
        TrailPage.flatButton(c, d, x + 24, y + h - 78, w - 48, 62, armed ? "Tap again to forget them all" : "Forget them all", armed, clearBtn);
    }

    // ---------------------------------------------------------------- the list
    private void refresh(RoadWatch rw, final double lat, final double lon) {
        if (car.demo) { if (!sorted) { list.clear(); list.addAll(demoPotholes()); sorted = true; } return; }
        if (sorted && rw.changes == listSeen) return;
        listSeen = rw.changes;
        List<RoadWatch.Pothole> all; synchronized (rw.potholes) { all = new ArrayList<RoadWatch.Pothole>(rw.potholes); }
        if (sorted) {   // keep the order: drop the removed, new ones at the end
            list.retainAll(new HashSet<RoadWatch.Pothole>(all));
            all.removeAll(new HashSet<RoadWatch.Pothole>(list));
            list.addAll(all);
            return;
        }
        final boolean here = !Double.isNaN(lat);
        final java.util.Map<RoadWatch.Pothole, Double> key = new java.util.IdentityHashMap<RoadWatch.Pothole, Double>();
        for (RoadWatch.Pothole q : all) key.put(q, here ? TrackRecorder.metres(lat, lon, q.lat, q.lon) : -(double) q.at);
        Collections.sort(all, new Comparator<RoadWatch.Pothole>() {
            public int compare(RoadWatch.Pothole a, RoadWatch.Pothole b) { return Double.compare(key.get(a), key.get(b)); }
        });
        list.clear(); list.addAll(all);
        sorted = true;
    }

    private void saved(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SAVED", null, 0);
        double lat = car.demo ? TrailLogPage.DEMO_LAT : car.lat, lon = car.demo ? TrailLogPage.DEMO_LON : car.lon;
        boolean here = !Double.isNaN(lat);
        refresh(RoadWatch.get(ctx), lat, lon);
        if (gone != null && System.currentTimeMillis() - goneTime > UNDO_MS) gone = null;
        while (first > 0 && first >= list.size()) first -= ROWS;
        int n = list.size();
        if (n == 0) d.wrap(c, x + 24, y + 124, w - 48, "None saved. When you feel one, say what it was on Home and it shows here.", 20, Pal.SILVER, Draw.MED, 28);
        float[] col = {x + 24, x + 210, x + 390, x + 570, x + 700};
        String[] head = {here ? "FROM HERE" : "WHERE", "WHAT", "DRIVING", "HIT", "LAST HIT"};
        if (n > 0) for (int i = 0; i < head.length; i++) d.text(c, col[i], y + 88, head[i], 13, Pal.DIM, Draw.MED, Draw.L, 2);
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM  HH:mm", Locale.US);
        for (int i = 0; i < ROWS && first + i < n; i++) {
            RoadWatch.Pothole q = list.get(first + i);
            float ry = y + 98 + i * 70;
            if (i > 0) d.line(c, x + 24, ry, x + w - 24, ry, Pal.EDGE, 1);
            String where = here ? away(TrackRecorder.metres(lat, lon, q.lat, q.lon)) + " " + OffRoadPage.compass(TrackRecorder.bearing(lat, lon, q.lat, q.lon))
                    : String.format(Locale.US, "%.4f, %.4f", q.lat, q.lon);
            d.textFit(c, col[0], ry + 44, where, 24, col[1] - col[0] - 16, Pal.TEXT, Draw.MED, Draw.L);
            d.text(c, col[1], ry + 44, q.name(), 20, Pal.TEXT, Draw.MED, Draw.L);
            d.text(c, col[2], ry + 44, "towards " + OffRoadPage.compass(q.heading), 20, Pal.SILVER, Draw.MED, Draw.L);
            d.text(c, col[3], ry + 44, q.hits > 1 ? q.hits + " times" : q.hits == 1 ? "once" : "not yet", 20, Pal.TEXT, Draw.MED, Draw.L);
            d.text(c, col[4], ry + 44, (q.hits == 0 ? "added " : "") + f.format(new Date(q.at)), 20, Pal.SILVER, Draw.MED, Draw.L);
            TrailPage.flatButton(c, d, x + w - 24 - 170, ry + 6, 170, 58, "Remove", false, removeBtn[i]);
        }
        float by = y + h - 72;
        if (gone != null) {
            d.text(c, x + 24, by + 38, gone.name() + " removed", 20, Pal.SILVER, Draw.MED, Draw.L);
            TrailPage.flatButton(c, d, x + 270, by, 150, 58, "Undo", true, undoBtn);
        }
        if (n > ROWS) {
            d.text(c, x + w - 24 - 150 * 2 - 36, by + 38, (first + 1) + " to " + Math.min(n, first + ROWS) + " of " + n, 20, Pal.SILVER, Draw.MED, Draw.R);
            if (first > 0) TrailPage.flatButton(c, d, x + w - 24 - 150 * 2 - 12, by, 150, 58, "Previous", false, prevBtn);
            if (first + ROWS < n) TrailPage.flatButton(c, d, x + w - 24 - 150, by, 150, 58, "Next", false, nextBtn);
        }
    }

    private static String away(double m) { return m < 1000 ? Math.round(m / 10) * 10 + " m" : String.format(Locale.US, m < 100000 ? "%.1f km" : "%.0f km", m / 1000); }

    // demo mode: a filled list
    private static List<RoadWatch.Pothole> demoPotholes() {
        List<RoadWatch.Pothole> l = new ArrayList<RoadWatch.Pothole>();
        for (int i = 0; i < 7; i++) {
            RoadWatch.Pothole q = new RoadWatch.Pothole();
            q.lat = TrailLogPage.DEMO_LAT + 0.004 * (i + 1); q.lon = TrailLogPage.DEMO_LON + 0.003 * i * (i % 2 == 0 ? 1 : -1);
            q.heading = i * 50; q.hits = 1 + i * 2 % 5; q.bump = i % 3 == 1; q.at = System.currentTimeMillis() - (i + 1) * 31 * 3600000L;
            l.add(q);
        }
        return l;
    }

    private void snapshots(Canvas c, Draw d, float x, float y, float w, float h) {
        RoadWatch rw = RoadWatch.get(ctx);
        d.card(c, x, y, w, h, "HARD BRAKE & JOLT SNAPSHOTS", null, 0);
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
        d.textFit(c, x + 24, y + h - 22, "Each one keeps 30 s before and 10 s after: speed, g, steering, revs, gear and place.",
                16, w - 48, Pal.DIM, Draw.MED, Draw.L);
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
