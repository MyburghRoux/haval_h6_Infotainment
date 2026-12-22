package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Off-road › Guide (2026-12-22): follow a recorded track, find the way out along this one, and saved places, with the
 * arrows on the instrument cluster and head-up display.
 */
final class GuidePage extends Page {
    private static final int ROWS = 5, SPOT_ROWS = 4;
    private final Context ctx;
    private final Car car;
    private final RectF stopBtn = new RectF(), autoSw = new RectF(), testBtn = new RectF(), holeBtn = new RectF(), outBtn = new RectF(), recBtn = new RectF(), olderBtn = new RectF(), newerBtn = new RectF();
    private final RectF[] fwd = rects(ROWS), back = rects(ROWS), save = rects(Spots.NAMES.length), go = rects(SPOT_ROWS), del = rects(SPOT_ROWS);
    private final Guide.Track[] rowTrack = new Guide.Track[ROWS];
    private final Spots.Spot[] rowSpot = new Spots.Spot[SPOT_ROWS];
    private int page, testNo;
    private boolean holeTried;
    private Spots.Spot delArmed; private long delAt;
    private String spotNote = ""; private long spotNoteAt;

    GuidePage(Context ctx, Car car) { super("Guide"); this.ctx = ctx; this.car = car; }
    private static RectF[] rects(int n) { RectF[] r = new RectF[n]; for (int i = 0; i < n; i++) r[i] = new RectF(); return r; }

    @Override void onShow() { holeTried = false; if (!car.demo) Guide.refresh(TrackRecorder.get(ctx)); }
    @Override boolean animating() { return !car.demo && Guide.on(); }

    private boolean fix() { return !Double.isNaN(car.lat) && System.currentTimeMillis() - car.fixAt < Guide.FIX_MS; }
    private void say(String s) { spotNote = s; spotNoteAt = System.currentTimeMillis(); }

    @Override boolean tap(float x, float y) {
        TrackRecorder tr = TrackRecorder.get(ctx);
        if (stopBtn.contains(x, y)) { Guide.stop(); return true; }
        if (autoSw.contains(x, y)) { car.prefs.edit().putBoolean(ClusterGuide.K_ARROWS, !ClusterGuide.arrowsOn(car.prefs)).apply(); return true; }
        if (testBtn.contains(x, y)) { car.controls.clusterTest(testNo++ % 5); return true; }
        if (holeBtn.contains(x, y)) {
            // the first tap shows the way in use, each one after it the next way, and that one is then used on the road
            int way = Controls.potholeWay(car.prefs);
            if (holeTried) car.prefs.edit().putInt(Controls.K_POTHOLE_WAY, way = (way + 1) % Controls.HOLE_APPS.length).apply();
            holeTried = true;
            car.controls.clusterTest(5 + way);
            return true;
        }
        if (car.demo) return false;
        if (outBtn.contains(x, y)) { Guide.wayOut(tr); return true; }
        if (recBtn.contains(x, y)) { tr.setOn(!tr.on()); Guide.refresh(tr); return true; }
        if (olderBtn.contains(x, y)) { page++; return true; }
        if (newerBtn.contains(x, y)) { page--; return true; }
        for (int i = 0; i < ROWS; i++) {
            if (fwd[i].contains(x, y)) { Guide.follow(rowTrack[i].file, false, when(rowTrack[i])); return true; }
            if (back[i].contains(x, y)) { Guide.follow(rowTrack[i].file, true, when(rowTrack[i])); return true; }
        }
        for (int i = 0; i < save.length; i++) if (save[i].contains(x, y)) {
            if (!fix()) say("No GPS fix yet: nothing saved.");
            else { Spots.get(ctx).add(i, car.lat, car.lon, car.headingDeg, System.currentTimeMillis()); say(Spots.NAMES[i] + " saved here."); }
            return true;
        }
        for (int i = 0; i < SPOT_ROWS; i++) {
            if (go[i].contains(x, y)) { Guide.to(rowSpot[i]); return true; }
            if (del[i].contains(x, y)) {
                if (delArmed == rowSpot[i] && System.currentTimeMillis() - delAt < 4000) { Spots.get(ctx).remove(rowSpot[i]); delArmed = null; }
                else { delArmed = rowSpot[i]; delAt = System.currentTimeMillis(); }
                return true;
            }
        }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        status(c, d, 40, 80, 500, 532);
        tracks(c, d, 556, 80, 660, 532);
        spots(c, d, 1232, 80, Pal.CX1 - 1232, 532);
    }

    static String dist(double m) { return m < 1000 ? Math.round(m / 10) * 10 + " m" : String.format(Locale.US, "%.1f km", m / 1000); }

    // ---------------------------------------------------------------- what it's showing now
    private void status(Canvas c, Draw d, float x, float y, float w, float h) {
        Route.Cue q = car.demo ? new Route.Cue(ClusterBridge.LEFT, 180, "Track", false) : Guide.cue;
        boolean on = car.demo || Guide.on();
        d.card(c, x, y, w, h, "GUIDE", null, on ? Pal.AMB : 0);
        float cx = x + 104, cy = y + 146, R = 72;
        d.ring(c, cx, cy, R, Pal.EDGE, 2);
        if (q != null) {
            float deg = q.arrow == ClusterBridge.LEFT ? -90 : q.arrow == ClusterBridge.RIGHT ? 90 : q.arrow == ClusterBridge.U_TURN ? 180 : 0;
            OffRoadPage.arrow(c, d, cx, cy, R - 12, deg, q.arrow == ClusterBridge.ARRIVE ? Pal.GREEN : Pal.AMB);
            d.text(c, x + 200, y + 146, q.done ? "There" : dist(q.metres), 48, Pal.TEXT, Draw.COND, Draw.L);
            String what = q.arrow == ClusterBridge.LEFT ? "then left" : q.arrow == ClusterBridge.RIGHT ? "then right" : q.arrow == ClusterBridge.U_TURN ? "turn round" : q.arrow == ClusterBridge.ARRIVE ? q.done ? "" : "to the end" : "straight on";
            d.text(c, x + 200, y + 180, what, 20, Pal.SILVER, Draw.MED, Draw.L);
        } else d.text(c, x + 200, y + 152, on ? "Waiting for GPS" : "Off", 30, Pal.DIM, Draw.COND, Draw.L);
        String t = car.demo ? "Along 14 Dec, 09:20" : on ? Guide.title : Guide.note.isEmpty() ? "Pick a track or a place." : Guide.note;
        d.textFit(c, x + 24, y + 256, t, 20, w - 48, Pal.TEXT, Draw.MED, Draw.L);
        stopBtn.setEmpty();
        if (on) TrailPage.flatButton(c, d, x + 24, y + 278, w - 48, 60, "Stop guiding", false, car.demo ? null : stopBtn);
        d.line(c, x + 24, y + 358, x + w - 24, y + 358, Pal.EDGE, 1);
        d.text(c, x + 24, y + 398, "Potholes and places ahead", 20, Pal.TEXT, Draw.MED, Draw.L);
        d.textFit(c, x + 24, y + 426, "Off while CarPlay gives directions.", 16, w - 144, Pal.DIM, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, y + 398, ClusterGuide.arrowsOn(car.prefs), autoSw);
        Controls k = car.controls;
        boolean recent = k.lastAt != 0 && System.currentTimeMillis() - k.lastAt < 9000 && k.last.startsWith("HUD test");
        float bw = (w - 60) / 2;
        TrailPage.flatButton(c, d, x + 24, y + 442, bw, 54, "Test arrows", false, testBtn);
        TrailPage.flatButton(c, d, x + 36 + bw, y + 442, bw, 54, "Pothole: way " + (Controls.potholeWay(car.prefs) + 1), false, holeBtn);
        d.textFit(c, x + 24, y + 519, recent ? k.last : "Tests: parked. The last pothole way is used.", 15, w - 48, recent && k.lastOk < 0 ? Pal.RED : Pal.DIM, Draw.MED, Draw.L);
    }

    // ---------------------------------------------------------------- recorded tracks
    private static String when(Guide.Track t) {
        try {
            Date w = new SimpleDateFormat("'track-'yyyyMMdd-HHmmss'.gpx'", Locale.US).parse(t.file.getName());
            return new SimpleDateFormat("d MMM, HH:mm", Locale.US).format(w);
        } catch (Exception e) { return t.file.getName().replace(".gpx", ""); }
    }

    private void tracks(Canvas c, Draw d, float x, float y, float w, float h) {
        TrackRecorder tr = TrackRecorder.get(ctx);
        boolean rec = car.demo || tr.on();
        double km = car.demo ? 6.4 : tr.km;
        d.card(c, x, y, w, h, "TRACKS", rec ? String.format(Locale.US, "recording, %.1f km", km) : "not recording", rec ? Pal.AMB : 0);
        float bw = (w - 60) / 2;
        boolean out = rec && km * 1000 >= Route.MIN_M;
        outBtn.setEmpty();
        TrailPage.flatButton(c, d, x + 24, y + 60, bw, 60, out ? "Way out" : rec ? "Way out: after 100 m" : "Way out: record first", out, out && !car.demo ? outBtn : null);
        TrailPage.flatButton(c, d, x + 36 + bw, y + 60, bw, 60, rec ? "Stop recording" : "Record track", false, car.demo ? null : recBtn);
        List<Guide.Track> l = car.demo ? demoTracks() : Guide.tracks;
        int pages = Math.max(1, (l.size() + ROWS - 1) / ROWS);
        page = Math.max(0, Math.min(pages - 1, page));
        for (int i = 0; i < ROWS; i++) {
            fwd[i].setEmpty(); back[i].setEmpty();
            int n = page * ROWS + i;
            if (n >= l.size()) continue;
            Guide.Track t = rowTrack[i] = l.get(n);
            float ry = y + 138 + i * 66;
            if (i > 0) d.line(c, x + 24, ry - 1, x + w - 24, ry - 1, Pal.EDGE, 1);
            d.textFit(c, x + 24, ry + 40, when(t), 20, 190, Pal.TEXT, Draw.MED, Draw.L);
            d.text(c, x + 316, ry + 41, String.format(Locale.US, "%.1f km", t.km), 22, Pal.SILVER, Draw.COND, Draw.R);
            TrailPage.flatButton(c, d, x + w - 24 - 292, ry + 7, 140, 52, "Follow", false, car.demo ? null : fwd[i]);
            TrailPage.flatButton(c, d, x + w - 24 - 140, ry + 7, 140, 52, "Backwards", false, car.demo ? null : back[i]);
        }
        if (l.isEmpty()) d.wrap(c, x + 24, y + 176, w - 48, "No saved tracks yet. Record one, then drive it again here, either way round, with the turns on the cluster and head-up display.", 18, Pal.SILVER, Draw.MED, 26);
        olderBtn.setEmpty(); newerBtn.setEmpty();
        if (pages > 1) {
            d.text(c, x + 24, y + h - 28, (page + 1) + " of " + pages, 17, Pal.DIM, Draw.MED, Draw.L);
            if (page > 0) TrailPage.flatButton(c, d, x + w - 24 - 292, y + h - 58, 140, 46, "Newer", false, newerBtn);
            if (page < pages - 1) TrailPage.flatButton(c, d, x + w - 24 - 140, y + h - 58, 140, 46, "Older", false, olderBtn);
        }
    }

    // ---------------------------------------------------------------- saved places
    private void spots(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SAVE THIS PLACE", null, 0);
        float bw = (w - 48 - 20) / 3;
        for (int i = 0; i < save.length; i++)
            TrailPage.flatButton(c, d, x + 24 + (i % 3) * (bw + 10), y + 60 + (i / 3) * 70, bw, 60, Spots.NAMES[i], false, car.demo ? null : save[i]);
        boolean fix = car.demo || fix();
        double la = car.demo ? TrailLogPage.DEMO_LAT : fix ? car.lat : Double.NaN, lo = car.demo ? TrailLogPage.DEMO_LON : car.lon;
        List<Spots.Spot> l = car.demo ? demoSpots() : Spots.get(ctx).near(la, lo);
        for (int i = 0; i < SPOT_ROWS; i++) {
            go[i].setEmpty(); del[i].setEmpty();
            if (i >= l.size()) continue;
            Spots.Spot s = rowSpot[i] = l.get(i);
            float ry = y + 206 + i * 66;
            d.line(c, x + 24, ry - 1, x + w - 24, ry - 1, Pal.EDGE, 1);
            d.text(c, x + 24, ry + 40, s.name(), 20, Pal.TEXT, Draw.MED, Draw.L);
            if (fix) d.text(c, x + 330, ry + 41, dist(TrackRecorder.metres(la, lo, s.lat, s.lon)) + " " + OffRoadPage.compass(TrackRecorder.bearing(la, lo, s.lat, s.lon)), 22, Pal.SILVER, Draw.COND, Draw.R);
            boolean a = delArmed == s && System.currentTimeMillis() - delAt < 4000;
            TrailPage.flatButton(c, d, x + w - 24 - 252, ry + 7, 110, 52, "Go to", false, car.demo ? null : go[i]);
            TrailPage.flatButton(c, d, x + w - 24 - 130, ry + 7, 130, 52, a ? "Sure?" : "Delete", a, car.demo ? null : del[i]);
        }
        if (l.isEmpty()) d.wrap(c, x + 24, y + 244, w - 48, "Tap one of these at a gate, a camp or a turn-off. Next time you come up to it, the distance counts down on the cluster and head-up display.", 18, Pal.SILVER, Draw.MED, 26);
        boolean said = System.currentTimeMillis() - spotNoteAt < 6000;
        d.textFit(c, x + 24, y + h - 26, said ? spotNote : l.size() > SPOT_ROWS ? "The nearest " + SPOT_ROWS + " of " + l.size() + "." : l.isEmpty() ? "" : "Go to points straight at it, not along a road.", 16, w - 48, said ? Pal.AMB2 : Pal.DIM, Draw.MED, Draw.L);
    }

    // ---------------------------------------------------------------- demo mode: what it looks like in use
    private static List<Guide.Track> demoTracks() {
        List<Guide.Track> l = new java.util.ArrayList<Guide.Track>();
        l.add(new Guide.Track(new java.io.File("track-20261214-092000.gpx"), 18.4));
        l.add(new Guide.Track(new java.io.File("track-20261206-143500.gpx"), 42.7));
        l.add(new Guide.Track(new java.io.File("track-20261129-081000.gpx"), 7.9));
        return l;
    }
    private static List<Spots.Spot> demoSpots() {
        List<Spots.Spot> l = new java.util.ArrayList<Spots.Spot>();
        double la = TrailLogPage.DEMO_LAT, lo = TrailLogPage.DEMO_LON;
        l.add(new Spots.Spot(Spots.GATE, la + 0.0032, lo + 0.001, 0, 0));
        l.add(new Spots.Spot(Spots.LEFT, la + 0.011, lo + 0.004, 0, 0));
        l.add(new Spots.Spot(Spots.CAMP, la + 0.03, lo - 0.022, 0, 0));
        return l;
    }
}
