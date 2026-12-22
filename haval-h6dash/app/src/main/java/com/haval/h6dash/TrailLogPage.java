package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Off-road › "Trail log" (driver's asks, 2026-12-18): this run (distance, climb, altitude, steepest pitch
 * and roll, wheel spin), daylight left, the way back to tar, and the surface with the mode advice.
 */
final class TrailLogPage extends Page {
    private final Context ctx;
    private final Car car;
    private final RectF offBtn = new RectF(), guideBtn = new RectF();

    TrailLogPage(Context ctx, Car car) { super("Run"); this.ctx = ctx; this.car = car; }

    @Override boolean tap(float x, float y) {
        if (guideBtn.contains(x, y)) { ClusterGuide.back = !ClusterGuide.back; return true; }
        if (offBtn.contains(x, y) && !TrailLog.offRoadMode(car.driveMode)) { car.controls.setting("Drive mode OFFROAD", Car.F_DRIVE_MODE, 10); return true; }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        run(c, d, 40, 80, 600, 532);
        daylight(c, d, 656, 80, 560, 250);
        tar(c, d, 656, 346, 560, 266);
        surface(c, d, 1232, 80, 648, 532);
    }

    // ---------------------------------------------------------------- this run
    private void run(Canvas c, Draw d, float x, float y, float w, float h) {
        TrailLog tl = TrailLog.get(ctx);
        TrailLog.Run r = car.demo ? demoRun() : tl.run;
        boolean live = r != null;
        if (!live && !tl.past.isEmpty()) r = tl.past.get(0);
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US), day = new SimpleDateFormat("d MMM", Locale.US);
        d.card(c, x, y, w, h, live ? "THIS RUN" : "LAST RUN", live ? "on since " + hm.format(new Date(r.start))
                : r != null ? day.format(new Date(r.start)) + ", " + hm.format(new Date(r.start)) : "starts with a track or an off-road mode", live ? Pal.AMB : 0);
        if (r == null) {
            d.wrap(c, x + 24, y + 96, w - 48, "A run starts when you record a track (Air & track) or pick SNOW, SAND or OFFROAD, and ends five minutes after both stop.",
                    18, Pal.SILVER, Draw.MED, 26);
            return;
        }
        String[][] cells = {
                {"Distance", String.format(Locale.US, "%.1f km", r.km)}, {"Time", r.minutes() + " min"},
                {"Climbed", Math.round(r.climb) + " m"}, {"Descended", Math.round(r.descent) + " m"},
                {"Highest", Double.isNaN(r.maxAlt) ? Draw.DASH : Draw.grouped(r.maxAlt) + " m"}, {"Lowest", Double.isNaN(r.minAlt) ? Draw.DASH : Draw.grouped(r.minAlt) + " m"},
                {"Steepest pitch", Math.round(r.maxPitch) + "°"}, {"Steepest roll", Math.round(r.maxRoll) + "°"},
                {"Wheel-spin moments", String.valueOf(r.spins)}, {"Rear axle, most", Math.round(r.maxCoupling) + " %"},
        };
        float cw = (w - 48) / 2;
        for (int i = 0; i < cells.length; i++) {
            float cx = x + 24 + (i % 2) * cw, cy = y + 66 + (i / 2) * 78;
            d.text(c, cx, cy + 16, cells[i][0], 15, Pal.SILVER, Draw.MED, Draw.L);
            d.text(c, cx, cy + 54, cells[i][1], 34, Pal.TEXT, Draw.COND, Draw.L);
        }
        // earlier runs, one line
        List<TrailLog.Run> past = car.demo ? java.util.Collections.<TrailLog.Run>emptyList() : tl.past;
        StringBuilder b = new StringBuilder();
        for (int i = live ? 0 : 1, k = 0; i < past.size() && k < 3; i++, k++) {
            TrailLog.Run q = past.get(i);
            if (b.length() > 0) b.append("   ·   ");
            b.append(day.format(new Date(q.start))).append(String.format(Locale.US, " %.1f km, %d m up", q.km, Math.round(q.climb)));
        }
        if (b.length() > 0) d.textFit(c, x + 24, y + h - 22, "Earlier: " + b, 15, w - 48, Pal.DIM, Draw.MED, Draw.L);
    }

    // ---------------------------------------------------------------- daylight left
    private void daylight(Canvas c, Draw d, float x, float y, float w, float h) {
        double lat = car.demo ? DEMO_LAT : car.lat, lon = car.demo ? DEMO_LON : car.lon;
        d.card(c, x, y, w, h, "DAYLIGHT", Double.isNaN(lat) ? "needs a GPS fix" : "where the car is", 0);
        if (Double.isNaN(lat)) return;
        long now = System.currentTimeMillis();
        double[] sun = TrailLog.sun(now, lat, lon, -0.833), civ = TrailLog.sun(now, lat, lon, -6);
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.getDefault());
        if (Double.isNaN(sun[0])) { d.text(c, x + 24, y + 110, "No sunrise or sunset today here", 22, Pal.TEXT, Draw.MED, Draw.L); return; }
        String big, what, line;
        int col = Pal.TEXT;
        if (now < sun[0]) {
            big = span(sun[0] - now); what = "until sunrise";
            line = "First light " + hm.format(new Date((long) civ[0])) + " · sunrise " + hm.format(new Date((long) sun[0]));
            col = Pal.BLUE;
        } else if (now < sun[1]) {
            big = span(sun[1] - now); what = "of sunlight left";
            line = "Sunset " + hm.format(new Date((long) sun[1])) + " · dark at " + hm.format(new Date((long) civ[1]));
            if (sun[1] - now < 3600000) col = Pal.WARN2;
        } else if (now < civ[1]) {
            big = span(civ[1] - now); what = "of twilight left";
            line = "Sun set at " + hm.format(new Date((long) sun[1])) + " · dark at " + hm.format(new Date((long) civ[1]));
            col = Pal.RED;
        } else {
            double[] next = TrailLog.sun(now + 12 * 3600000L, lat, lon, -0.833);
            big = "Dark"; what = Double.isNaN(next[0]) ? "" : "sunrise " + hm.format(new Date((long) next[0]));
            line = "Sun set at " + hm.format(new Date((long) sun[1]));
            col = Pal.BLUE;
        }
        float bw = d.text(c, x + 24, y + 120, big, 56, col, Draw.COND, Draw.L);
        d.text(c, x + 24 + bw + 12, y + 120, what, 20, Pal.SILVER, Draw.MED, Draw.L);
        double frac = (now - sun[0]) / (sun[1] - sun[0]);
        d.bar(c, x + 24, y + 150, w - 48, 8, Math.max(0, Math.min(1, frac)), col == Pal.TEXT ? Pal.AMB : col);
        d.text(c, x + 24, y + 196, line, 18, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + 24, y + h - 20, "Worked out on the car, no internet needed.", 14, Pal.DIM, Draw.MED, Draw.L);
    }

    static String span(double ms) {
        long min = Math.max(0, Math.round(ms / 60000));
        return min < 60 ? min + " min" : (min / 60) + " h " + (min % 60) + " min";
    }

    // ---------------------------------------------------------------- the way back to tar
    private void tar(Canvas c, Draw d, float x, float y, float w, float h) {
        RoadWatch rw = RoadWatch.get(ctx);
        long now = System.currentTimeMillis();
        boolean fix = car.demo || (!Double.isNaN(car.lat) && now - car.fixAt < 5000);
        double cLat = car.demo ? DEMO_LAT : car.lat, cLon = car.demo ? DEMO_LON : car.lon;
        double tLat = car.demo ? DEMO_LAT + 0.02 : rw.tarLat, tLon = car.demo ? DEMO_LON + 0.025 : rw.tarLon;
        boolean rough = car.demo || rw.rough;
        guideBtn.setEmpty();
        d.card(c, x, y, w, h, "WAY BACK TO TAR", car.demo ? "on a rough road" : Double.isNaN(rw.rms) ? "no motion sensor reading" : rw.rough ? "on a rough road" : "on a smooth road", rough ? Pal.AMB : 0);
        if (Double.isNaN(tLat)) {
            d.wrap(c, x + 24, y + 88, w - 48, "When the road turns rough for a while, the last smooth spot is kept here, with the distance and direction back to it.",
                    17, Pal.SILVER, Draw.MED, 24);
        } else if (!fix) {
            d.text(c, x + 24, y + 110, "Tar point saved: waiting for GPS", 20, Pal.TEXT, Draw.MED, Draw.L);
        } else {
            double dist = TrackRecorder.metres(cLat, cLon, tLat, tLon);
            double brg = TrackRecorder.bearing(cLat, cLon, tLat, tLon);
            boolean moving = now - car.gpsSpeedAt < 3000 && car.gpsSpeedKmh > 3 && !Double.isNaN(car.headingDeg);
            float cx = x + 100, cy = y + 140, R = 58;
            d.ring(c, cx, cy, R, Pal.EDGE, 2);
            OffRoadPage.arrow(c, d, cx, cy, R - 10, (float) (moving ? brg - car.headingDeg : brg), dist < 50 ? Pal.GREEN : Pal.AMB);
            d.text(c, x + 190, y + 130, dist < 50 ? "Back on the tar" : dist < 1000 ? Math.round(dist) + " m" : String.format(Locale.US, "%.1f km", dist / 1000), 44, Pal.TEXT, Draw.COND, Draw.L);
            d.text(c, x + 190, y + 162, "to where you left the tar, " + OffRoadPage.compass(brg), 17, Pal.SILVER, Draw.MED, Draw.L);
            if (!car.demo && ClusterGuide.arrowsOn(car.prefs) && dist >= ClusterGuide.THERE_M)   // the arrow on the cluster too (2026-12-22)
                TrailPage.flatButton(c, d, x + w - 24 - 160, y + 62, 160, 56, ClusterGuide.back ? "Guiding" : "Guide me", ClusterGuide.back, guideBtn);
            d.text(c, x + 190, y + 186, moving ? "arrow: from the car's nose" : "arrow: from north", 14, Pal.DIM, Draw.MED, Draw.L);
        }
        String a = rw.alert;
        String foot = a != null && rw.alertTapSwitches ? a.replace(": tap for", ": try") : Double.isNaN(rw.rms) ? "" : String.format(Locale.US, "Road shake %.2f (rough above %.2f)", rw.rms, RoadWatch.ROUGH_RMS);
        d.textFit(c, x + 24, y + h - 22, foot, 15, w - 48, a != null ? Pal.AMB2 : Pal.DIM, Draw.MED, Draw.L);
    }

    // ---------------------------------------------------------------- surface and mode advice
    private void surface(Canvas c, Draw d, float x, float y, float w, float h) {
        RoadWatch rw = RoadWatch.get(ctx);
        boolean demo = car.demo;
        double shake = demo ? 1.42 : rw.rms;
        boolean rough = demo || rw.rough;
        int spins = demo ? 2 : rw.spinsLastMinute();
        int mode = car.driveMode;
        d.card(c, x, y, w, h, "SURFACE", Double.isNaN(shake) ? "no motion sensor reading" : rough ? "rough, loose" : "smooth", rough ? Pal.AMB : 0);
        float bw = d.text(c, x + 24, y + 120, Double.isNaN(shake) ? Draw.DASH : rough ? "Rough" : "Smooth", 56, rough ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.L);
        if (!Double.isNaN(shake)) d.text(c, x + 24 + bw + 14, y + 120, String.format(Locale.US, "shake %.2f · rough above %.2f", shake, RoadWatch.ROUGH_RMS), 17, Pal.SILVER, Draw.MED, Draw.L);
        d.bar(c, x + 24, y + 150, w - 48, 8, Double.isNaN(shake) ? Double.NaN : Math.min(1, shake / (RoadWatch.ROUGH_RMS * 2)), rough ? Pal.AMB : Pal.GREEN);
        d.text(c, x + 24, y + 200, "Wheel-spin moments, last minute", 18, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 202, String.valueOf(spins), 28, spins >= 3 ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.R);
        d.text(c, x + 24, y + 246, "Drive mode", 18, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 248, mode < 0 ? Draw.DASH : car.modeName(mode), 24, Pal.TEXT, Draw.COND, Draw.R);
        boolean suggest = (rough || spins >= 3) && RoadWatch.roadMode(mode);
        d.wrap(c, x + 24, y + 300, w - 48, suggest ? "Loose surface in " + car.modeName(mode) + ": OFFROAD mode gives more grip. The header suggests it too; a tap there switches."
                : TrailLog.offRoadMode(mode) ? "In an off-road mode: good for loose surfaces. Switch back on the tar."
                : "After 20 s of rough road, or wheels slipping in NORMAL, ECO or SPORT, the header suggests OFFROAD.", 17, suggest ? Pal.AMB2 : Pal.SILVER, Draw.MED, 24);
        TrailPage.flatButton(c, d, x + 24, y + h - 66, w - 48, 46, TrailLog.offRoadMode(mode) ? "OFFROAD mode is on" : "Switch to OFFROAD", suggest, offBtn);
    }

    // ---------------------------------------------------------------- demo mode: what the cards look like in use
    static final double DEMO_LAT = -25.75, DEMO_LON = 28.19;
    private static TrailLog.Run demoRun() {
        TrailLog.Run r = new TrailLog.Run();
        r.start = System.currentTimeMillis() - 47 * 60000; r.km = 18.4; r.climb = 412; r.descent = 388;
        r.maxAlt = 1873; r.minAlt = 1461; r.maxPitch = 21; r.maxRoll = 14; r.spins = 6; r.maxCoupling = 88;
        return r;
    }
}
