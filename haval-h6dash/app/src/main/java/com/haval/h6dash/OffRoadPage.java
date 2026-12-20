package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.List;
import java.util.Locale;

/**
 * "Off-road" (2026-12-17): air-down helper, track recorder with the way back, tilt-alarm limits and
 * the slow-puncture watch.
 */
final class OffRoadPage extends Page {
    static final String[] PRESETS = {"Road", "Gravel", "Sand", "Rocks"};
    static final double[] PRESET_DEF = {2.4, 1.6, 1.0, 1.3};
    static final double AT_TARGET = 0.05, LO = 0.6, HI = 3.0;

    private final Context ctx;
    private final Car car;
    private final RectF[] presetBtn = {new RectF(), new RectF(), new RectF(), new RectF()};
    private final RectF tMinus = new RectF(), tPlus = new RectF(), setBtn = new RectF(), recBtn = new RectF(),
            alarmBtn = new RectF(), pathBtn = new RectF(), soundBtn = new RectF(), pMinus = new RectF(), pPlus = new RectF(),
            rMinus = new RectF(), rPlus = new RectF(),
            levelBtn = new RectF(), invPitchBtn = new RectF(), invRollBtn = new RectF(), swapBtn = new RectF();
    private String sensorNote = "";
    private long sensorNoteAt;
    private final double[] seen = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    private long changedAt;
    private String note = "";

    OffRoadPage(Context ctx, Car car) { super("Off-road"); this.ctx = ctx; this.car = car; }

    SharedPreferences prefs() { return car.prefs; }
    int preset() { return Math.max(0, Math.min(3, prefs().getInt("air.preset", 1))); }
    double target(int p) { return prefs().getFloat("air.t" + p, (float) PRESET_DEF[p]); }

    static final String K_BY_PATH = "track.back.path";

    @Override boolean tap(float x, float y) {
        if (pathBtn.contains(x, y)) { android.content.SharedPreferences p = ctx.getSharedPreferences("h6dash", 0); p.edit().putBoolean(K_BY_PATH, !p.getBoolean(K_BY_PATH, true)).apply(); return true; }
        SharedPreferences.Editor e = prefs().edit();
        for (int i = 0; i < 4; i++) if (presetBtn[i].contains(x, y)) { e.putInt("air.preset", i).apply(); return true; }
        int p = preset();
        if (tMinus.contains(x, y) || tPlus.contains(x, y)) {
            double t = Math.round((target(p) + (tPlus.contains(x, y) ? 0.1 : -0.1)) * 10) / 10.0;
            e.putFloat("air.t" + p, (float) Math.max(0.8, Math.min(3.0, t))).apply();
            return true;
        }
        if (levelBtn.contains(x, y)) {
            if (car.tiltSensor && !car.demo) { car.zeroTilt(); sensorNote = "Level set: this is flat now."; }
            else sensorNote = car.demo ? "Not in demo mode." : "No tilt sensor.";
            sensorNoteAt = System.currentTimeMillis(); return true;
        }
        if (invPitchBtn.contains(x, y)) { car.flipForward(); sensorNote = "Pitch turned round: nose-up and nose-down swap."; sensorNoteAt = System.currentTimeMillis(); return true; }
        if (invRollBtn.contains(x, y)) { e.putBoolean("invert.roll", !prefs().getBoolean("invert.roll", false)).apply(); return true; }
        if (swapBtn.contains(x, y)) { e.putBoolean("swap.tilt", !prefs().getBoolean("swap.tilt", false)).apply(); return true; }
        if (setBtn.contains(x, y)) {
            TyreWatch.get(ctx).tyresSet(System.currentTimeMillis());
            note = "Tyres set: the puncture watch compares from now on.";
            return true;
        }
        if (recBtn.contains(x, y)) { TrackRecorder t = TrackRecorder.get(ctx); t.setOn(!t.on()); return true; }
        if (alarmBtn.contains(x, y)) { e.putBoolean(Car.K_TILT_ALARM, !car.tiltAlarmOn()).apply(); return true; }
        if (soundBtn.contains(x, y)) { e.putBoolean(Car.K_TILT_SOUND, !prefs().getBoolean(Car.K_TILT_SOUND, true)).apply(); return true; }
        if (pMinus.contains(x, y) || pPlus.contains(x, y)) {
            e.putInt(Car.K_PITCH_LIMIT, Math.max(10, Math.min(45, car.pitchLimit() + (pPlus.contains(x, y) ? 1 : -1)))).apply(); return true;
        }
        if (rMinus.contains(x, y) || rPlus.contains(x, y)) {
            e.putInt(Car.K_ROLL_LIMIT, Math.max(10, Math.min(45, car.rollLimit() + (rPlus.contains(x, y) ? 1 : -1)))).apply(); return true;
        }
        return false;
    }

    /** True while a tyre is off target, so the page keeps redrawing to flash it. */
    private boolean blinking;
    @Override boolean animating() { return blinking; }

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = 80, bot = Pal.CY1;
        // Right-hand drive: air down (the hands-on part) on the driver's side.
        airDown(c, d, 1020, top, 860, bot - top);
        track(c, d, 524, top, 480, bot - top);
        tilt(c, d, 40, top, 468, 300);
        sensor(c, d, 40, top + 316, 468, bot - top - 316);
    }

    // ------------------------------------------------------------------ air down / pump up
    /** What a tyre needs: 0 at target, +1 let air out, -1 pump up; NaN pressure gives 0 with known false. */
    static int need(double bar, double target) {
        if (Double.isNaN(bar)) return 0;
        double diff = bar - target;
        return Math.abs(diff) <= AT_TARGET ? 0 : diff > 0 ? 1 : -1;
    }

    private void airDown(Canvas c, Draw d, float x, float top, float w, float h) {
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (int i = 0; i < 4; i++) {
            double v = car.tyreBar[i];
            if (!(Double.isNaN(v) && Double.isNaN(seen[i])) && (Double.isNaN(seen[i]) || Double.isNaN(v) || Math.abs(v - seen[i]) > 0.004)) changed = true;
            seen[i] = v;
        }
        if (changed) changedAt = now;
        int p = preset();
        double t = target(p);
        d.card(c, x, top, w, h, "AIR DOWN / PUMP UP", changedAt == 0 ? "waiting for the tyre sensors"
                : "pressures updated " + ago(now - changedAt), Pal.AMB);
        float bw = (w - 48 - 3 * 12) / 4f;
        for (int i = 0; i < 4; i++) {
            float bx = x + 24 + i * (bw + 12);
            d.button(c, bx, top + 60, bw, 56, PRESETS[i] + String.format(Locale.US, "  %.1f", target(i)), i == p, presetBtn[i]);
        }
        // target stepper
        float ty = top + 132;
        d.text(c, x + 24, ty + 34, "Target", 18, Pal.DIM, Draw.MED, Draw.L);
        d.button(c, x + 140, ty, 64, 48, "−", false, tMinus);
        d.text(c, x + 290, ty + 36, String.format(Locale.US, "%.1f bar", t), 30, Pal.TEXT, Draw.REG, Draw.C);
        d.button(c, x + 376, ty, 64, 48, "+", false, tPlus);
        int at = 0, known = 0, out = 0, in = 0;
        for (int i = 0; i < 4; i++) {
            if (Double.isNaN(car.tyreBar[i])) continue;
            known++;
            int n = need(car.tyreBar[i], t);
            if (n == 0) at++; else if (n > 0) out++; else in++;
        }
        String sum = known < 4 ? "Tyre pressures not read yet" : at == 4 ? "All four at target" : out > 0 && in == 0 ? "Let air out" : in > 0 && out == 0 ? "Pump up" : "Adjust";
        d.text(c, x + w - 24, ty + 34, sum, 20, at == 4 && known == 4 ? Pal.GREEN : Pal.AMB2, Draw.MED, Draw.R);
        // per tyre bars, in the car's layout
        blinking = false;
        String[] nm = {"FRONT LEFT", "FRONT RIGHT", "REAR LEFT", "REAR RIGHT"};
        for (int i = 0; i < 4; i++) {
            float cx = x + 24 + (i % 2) * ((w - 48) / 2f + 8), cy = top + 200 + (i / 2) * 128, cw = (w - 48) / 2f - 8;
            double v = car.tyreBar[i];
            int n = need(v, t);
            boolean ok = !Double.isNaN(v) && n == 0;
            // Off target: red. While standing (when you air down or pump up) it flashes; driving, it
            // stays steady so the page isn't flashing on every drive. On target: solid green.
            boolean off = !Double.isNaN(v) && n != 0;
            boolean standing = Double.isNaN(car.speedKmh) || car.speedKmh < 3;
            boolean flash = off && standing && (System.currentTimeMillis() / 500) % 2 == 0;
            blinking |= off && standing;
            d.rect(c, cx, cy, cw, 120, 14, ok ? Pal.OK_FILL : flash ? Pal.HOT_ROW : Pal.CARD2);
            d.rectS(c, cx, cy, cw, 120, 14, 0, ok ? Pal.GREEN : off ? (flash ? Pal.AMB : Pal.AMB_LO) : Pal.EDGE, ok || off ? 2.5f : 1);
            d.text(c, cx + 16, cy + 28, nm[i], 13, Pal.DIM, Draw.MED, Draw.L, 2);
            // tyre temperature beside the name, as on the cluster's tyre page (warm tyres read high)
            if (!Double.isNaN(car.tyreC[i])) d.text(c, cx + cw - 16, cy + 28, Math.round(car.tyreC[i]) + " °C", 15, Pal.SILVER, Draw.MED, Draw.R);
            d.text(c, cx + 16, cy + 74, Double.isNaN(v) ? Draw.DASH : String.format(Locale.US, "%.2f", v), 36, ok ? Pal.GREEN : Pal.TEXT, Draw.REG, Draw.L);
            String what = Double.isNaN(v) ? "" : n == 0 ? "at target" : String.format(Locale.US, n > 0 ? "let out %.2f" : "pump %.2f", Math.abs(v - t));
            d.text(c, cx + cw - 16, cy + 74, what, 18, ok ? Pal.GREEN : Pal.AMB2, Draw.MED, Draw.R);
            // track from LO to HI bar, filled to the pressure, tick at the target
            float tx = cx + 16, tw = cw - 32, tyy = cy + 96;
            d.rect(c, tx, tyy, tw, 8, 4, Pal.TRACK);
            if (!Double.isNaN(v)) d.rect(c, tx, tyy, (float) (tw * frac(v)), 8, 4, ok ? Pal.GREEN : Pal.AMB_LO);
            float mx = tx + (float) (tw * frac(t));
            d.line(c, mx, tyy - 6, mx, tyy + 14, Pal.TEXT, 2);
        }
        float by = top + h - 72;
        d.button(c, x + 24, by, 300, 52, "Done: tyres set", at == 4 && known == 4, setBtn);
        d.text(c, x + 344, by + 22, note.isEmpty() ? "Tell the puncture watch the change was on purpose." : note, 14, Pal.FAINT, Draw.MED, Draw.L);
        d.text(c, x + 344, by + 44, "Parked, the sensors report slowly: wait for \"updated\".", 14, Pal.FAINT, Draw.MED, Draw.L);
    }

    static double frac(double v) { return Math.max(0, Math.min(1, (v - LO) / (HI - LO))); }

    static String ago(long ms) {
        long s = ms / 1000;
        return s < 5 ? "just now" : s < 120 ? s + " s ago" : (s / 60) + " min ago";
    }

    // ------------------------------------------------------------------ track and the way back
    private void track(Canvas c, Draw d, float x, float top, float w, float h) {
        TrackRecorder tr = TrackRecorder.get(ctx);
        boolean on = tr.on();
        long now = System.currentTimeMillis();
        boolean fix = Logbook.fixFresh(car, now);
        d.card(c, x, top, w, h, "TRACK", !fix ? "no GPS fix" : on ? "recording" : "not recording", on ? Pal.AMB : 0);
        float bw = (w - 48) * 0.56f;
        d.button(c, x + 24, top + 60, bw, 56, on ? "Stop recording" : "Record track", !on, recBtn);
        boolean byPath = ctx.getSharedPreferences("h6dash", 0).getBoolean(K_BY_PATH, true);
        TrailPage.flatButton(c, d, x + 36 + bw, top + 60, w - 60 - bw, 56, byPath ? "Back: my path" : "Back: straight", false, pathBtn);
        TrackRecorder.Pt s = tr.start();
        float cx = x + w / 2, cy = top + 228, R = 84;
        d.ring(c, cx, cy, R, Pal.EDGE, 2);
        if (on && s != null && fix) {
            double dist = TrackRecorder.metres(car.lat, car.lon, s.lat, s.lon);
            double brg = TrackRecorder.bearing(car.lat, car.lon, s.lat, s.lon);
            double[] along = new double[1];
            TrackRecorder.Pt tgt = byPath ? tr.backTarget(car.lat, car.lon, along) : null;
            if (tgt != null && dist >= 30) { brg = TrackRecorder.bearing(car.lat, car.lon, tgt.lat, tgt.lon); dist = along[0]; }
            boolean moving = now - car.gpsSpeedAt < 3000 && car.gpsSpeedKmh > 3 && !Double.isNaN(car.headingDeg);
            double ang = moving ? brg - car.headingDeg : brg;   // moving: relative to the car's nose; still: from north
            arrow(c, d, cx, cy, R - 14, (float) ang, dist < 30 ? Pal.GREEN : Pal.AMB);
            d.text(c, cx, cy + R + 40, dist < 30 ? "Back at the start" : (dist < 1000 ? Math.round(dist) + " m" : String.format(Locale.US, "%.1f km", dist / 1000)) + (tgt != null ? " back along your path" : " back to the start"),
                    20, Pal.TEXT, Draw.MED, Draw.C);
            d.text(c, cx, cy + R + 64, moving ? "arrow: from the car's nose" : String.format(Locale.US, "arrow: from north (%s %.0f°)", compass(brg), brg), 14, Pal.DIM, Draw.MED, Draw.C);
        } else {
            d.text(c, cx, cy + 8, on ? (fix ? "first point…" : "waiting for GPS") : "off", 18, Pal.FAINT, Draw.MED, Draw.C);
            d.text(c, cx, cy + R + 40, "Record to get the way back", 16, Pal.FAINT, Draw.MED, Draw.C);
        }
        // the route so far
        float my = top + 400, mh = h - 400 - 24, mx = x + 24, mw = w - 48;
        d.rect(c, mx, my, mw, mh, 10, Pal.INSET);
        List<TrackRecorder.Pt> pts = tr.snapshot();
        if (pts.size() >= 2) {
            double la0 = 90, la1 = -90, lo0 = 180, lo1 = -180;
            for (TrackRecorder.Pt q : pts) { la0 = Math.min(la0, q.lat); la1 = Math.max(la1, q.lat); lo0 = Math.min(lo0, q.lon); lo1 = Math.max(lo1, q.lon); }
            double k = Math.cos(Math.toRadians((la0 + la1) / 2));
            double sx = (lo1 - lo0) * k, sy = la1 - la0, sc = Math.min((mw - 24) / Math.max(sx, 1e-6), (mh - 24) / Math.max(sy, 1e-6));
            Path path = new Path();
            for (int i = 0; i < pts.size(); i++) {
                float px = (float) (mx + 12 + (pts.get(i).lon - lo0) * k * sc), py = (float) (my + mh - 12 - (pts.get(i).lat - la0) * sc);
                if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            d.stroke.setColor(Pal.AMB); d.stroke.setStrokeWidth(3);
            c.drawPath(path, d.stroke);
            TrackRecorder.Pt a = pts.get(0), b = pts.get(pts.size() - 1);
            d.circle(c, (float) (mx + 12 + (a.lon - lo0) * k * sc), (float) (my + mh - 12 - (a.lat - la0) * sc), 6, Pal.GREEN);
            d.circle(c, (float) (mx + 12 + (b.lon - lo0) * k * sc), (float) (my + mh - 12 - (b.lat - la0) * sc), 6, Pal.TEXT);
        }
        d.text(c, mx + 10, my + 20, String.format(Locale.US, "%.1f km · %d points%s", tr.km, pts.size(),
                Double.isNaN(car.altM) ? "" : String.format(Locale.US, " · %.0f m up", car.altM)), 13, Pal.DIM, Draw.MED, Draw.L);
    }

    static String compass(double b) {
        String[] n = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return n[(int) Math.round(((b % 360) + 360) % 360 / 45) % 8];
    }

    static void arrow(Canvas c, Draw d, float cx, float cy, float r, float deg, int col) {
        c.save();
        c.rotate(deg, cx, cy);
        Path p = new Path();
        p.moveTo(cx, cy - r);
        p.lineTo(cx + r * 0.45f, cy + r * 0.55f);
        p.lineTo(cx, cy + r * 0.3f);
        p.lineTo(cx - r * 0.45f, cy + r * 0.55f);
        p.close();
        d.fill.setColor(col);
        c.drawPath(p, d.fill);
        c.restore();
    }

    // ------------------------------------------------------------------ tilt alarm
    private void tilt(Canvas c, Draw d, float x, float top, float w, float h) {
        boolean on = car.tiltAlarmOn();
        d.card(c, x, top, w, h, "TILT ALARM", !car.tiltSensor ? "no tilt sensor" : !car.levelKnown() ? "needs level (Trail)" : "below 40 km/h", car.tiltAlarm == 2 ? Pal.RED : 0);
        float bw = (w - 60) / 2;
        d.button(c, x + 24, top + 60, bw, 56, on ? "Alarm on" : "Alarm off", on, alarmBtn);
        boolean snd = prefs().getBoolean(Car.K_TILT_SOUND, true);
        d.button(c, x + 36 + bw, top + 60, bw, 56, snd ? "Beep on" : "Beep off", snd, soundBtn);
        stepper(c, d, x + 24, top + 136, w - 48, "Pitch limit", car.pitchLimit(), car.pitch, pMinus, pPlus);
        stepper(c, d, x + 24, top + 206, w - 48, "Roll limit", car.rollLimit(), car.roll, rMinus, rPlus);
    }

    private static void stepper(Canvas c, Draw d, float x, float y, float w, String label, int lim, double now, RectF minus, RectF plus) {
        d.text(c, x, y + 22, label, 17, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x, y + 44, Double.isNaN(now) ? "now " + Draw.DASH : String.format(Locale.US, "now %.0f°", Math.abs(now)), 13, Pal.DIM, Draw.MED, Draw.L);
        d.button(c, x + w - 200, y - 2, 60, 56, "−", false, minus);
        d.text(c, x + w - 100, y + 36, lim + "°", 28, Pal.TEXT, Draw.REG, Draw.C);
        d.button(c, x + w - 60, y - 2, 60, 56, "+", false, plus);
    }

    // ------------------------------------------------------------------ slow puncture watch
    /** Tilt sensor setup (moved from Data, 2026-12-18): level, and which way the head unit is mounted. */
    private void sensor(Canvas c, Draw d, float x, float top, float w, float h) {
        d.card(c, x, top, w, h, "TILT SENSOR", !car.tiltSensor ? "none in this head unit" : car.levelKnown() ? "level set" : "level not set", 0);
        float bw = (w - 48 - 12) / 2;
        boolean roll = prefs().getBoolean("invert.roll", false), swap = prefs().getBoolean("swap.tilt", false);
        TrailPage.flatButton(c, d, x + 24, top + 62, bw, 54, "Set level here", false, levelBtn);
        TrailPage.flatButton(c, d, x + 36 + bw, top + 62, bw, 54, "Invert pitch", false, invPitchBtn);
        TrailPage.flatButton(c, d, x + 24, top + 126, bw, 54, roll ? "Roll inverted" : "Invert roll", roll, invRollBtn);
        TrailPage.flatButton(c, d, x + 36 + bw, top + 126, bw, 54, swap ? "Pitch/roll swapped" : "Swap pitch/roll", swap, swapBtn);
        boolean just = System.currentTimeMillis() - sensorNoteAt < 5000;
        d.textFit(c, x + 24, top + h - 22, just ? sensorNote : "Set level parked on flat ground. Invert if nose-up shows as nose-down.", 14, w - 48,
                just ? Pal.GREEN : Pal.DIM, Draw.MED, Draw.L);
    }
}
