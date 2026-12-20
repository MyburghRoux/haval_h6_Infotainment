package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.Locale;

/**
 * "Trail", laid out as the concept board (2026-12-17): air down, the way back and daylight (was the puncture
 * watch | driveline and terrain | incline on the driver's side. With the camera on, the camera takes
 * the right (where the car's 360 picture shows through) and incline and terrain move left.
 */
final class TrailPage extends Page {
    private final Car car;
    private final Context ctx;
    private final RectF zeroBtn = new RectF(), alarmBtn = new RectF(), recBtn = new RectF(), watchBtn = new RectF(), camBtn = new RectF();
    private final RectF[] presetR = { new RectF(), new RectF(), new RectF(), new RectF() };
    /** SNOW, SAND, OFFROAD (Car.MODES 3..5), shown in place of diff locks on a car that has none. */
    private final RectF[] terrainR = { new RectF(), new RectF(), new RectF() };
    private final Path p = new Path();
    private long zeroedAt;

    TrailPage(Car car) { this(null, car); }
    TrailPage(Context ctx, Car car) { super("Trail"); this.car = car; this.ctx = ctx != null ? ctx : car.context(); }
    private static final android.graphics.Paint CLEAR = new android.graphics.Paint();
    static { CLEAR.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)); }
    /** Set by MainActivity. */
    TrailCamera cam;

    @Override String headerButton() { return cam == null ? null : cam.on() ? "Camera on" : "Camera"; }
    @Override boolean headerLit() { return cam != null && cam.on(); }
    @Override void headerTap() { if (cam != null) cam.toggle(); }

    @Override boolean tap(float x, float y) {
        // Only the button sets the level, so a stray tap on the card while parked on a slope can't.
        if (car.tiltSensor && !car.demo && zeroBtn.contains(x, y)) {
            car.zeroTilt();
            zeroedAt = System.currentTimeMillis();
            return true;
        }
        if (cam != null && cam.on() && x >= videoRect.left && x <= videoRect.right && y >= 80 && y <= Pal.CY1) {
            cam.pick(x < videoRect.centerX() ? TrailCamera.LEFT : TrailCamera.RIGHT);
            return true;
        }
        if (camBtn.contains(x, y) && cam != null) { cam.toggle(); return true; }
        if (alarmBtn.contains(x, y)) { car.prefs.edit().putBoolean(Car.K_TILT_ALARM, !car.tiltAlarmOn()).apply(); return true; }
        for (int i = 0; i < 4; i++) if (presetR[i].contains(x, y)) { car.prefs.edit().putInt("air.preset", i).apply(); return true; }
        if (recBtn.contains(x, y)) { TrackRecorder t = TrackRecorder.get(ctx); t.setOn(!t.on()); return true; }
        for (int i = 0; i < 3; i++) {
            if (terrainR[i].contains(x, y)) {
                int k = DrivePage.ROAD_MODES + i;
                car.controls.setting("Drive mode " + Car.MODE_NAMES[k], Car.F_DRIVE_MODE, Car.MODES[k]);
                return true;
            }
        }
        return false;
    }

    private static void clear(RectF... rs) { for (RectF r : rs) r.setEmpty(); }

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = 80, bot = Pal.CY1;
        clear(zeroBtn, alarmBtn, recBtn, watchBtn, camBtn);
        clear(presetR); clear(terrainR);
        boolean camOn = cam != null && cam.on();
        if (camOn) {
            // camera: incline and terrain on the left, the car's picture on the right (no bottom bar then)
            float cb = 700;
            incline(c, d, 32, top, 360, cb - top, true);
            terrain(c, d, 408, top, 360, cb - top, false);
            camera(c, d, top, cb);
            return;
        }
        // Concept B board (2026-12-17)
        airDown(c, d, 32, 80, 698, 230);
        wayBack(c, d, 32, 330, 338, 282);
        daylight(c, d, 390, 330, 340, 282);
        driveline(c, d, 750, 80, 558, 236);
        terrain(c, d, 750, 336, 558, 276, true);
        incline(c, d, 1328, 80, 560, 532, false);
    }

    static float pill(Canvas c, Draw d, float x, float y, float w, float h, String label, boolean lit, RectF out) {
        // unselected ones are filled too, so every choice looks tappable (docs/UX.md)
        d.rect(c, x, y, w, h, h / 2, lit ? Pal.AMB_FILL : Pal.CARD2);
        if (lit) d.rectS(c, x, y, w, h, h / 2, 0, Pal.AMB, 1.5f);
        d.textFit(c, x + w / 2, y + h / 2 + 8, label, 20, w - 12, Pal.TEXT, Draw.MED, Draw.C);
        if (out != null) out.set(x - 4, y - 4, x + w + 4, y + h + 4);
        return w;
    }

    /** A flat button as on the boards: filled, no outline, lit ones red-edged. */
    static void flatButton(Canvas c, Draw d, float x, float y, float w, float h, String label, boolean lit, RectF out) {
        d.rect(c, x, y, w, h, h / 2, lit ? Pal.AMB_FILL : Pal.CARD2);
        if (lit) d.rectS(c, x, y, w, h, h / 2, 0, Pal.AMB, 1.5f);
        d.pressed(c, x, y, w, h, h / 2);
        float ts = Math.min(22, Math.max(18, h * 0.36f));   // 22 px on a 64 px button (docs/UX.md)
        d.textFit(c, x + w / 2, y + h / 2 + ts * 0.36f, label, ts, w - 20, Pal.TEXT, Draw.MED, Draw.C);
        if (out != null) out.set(x - 4, y - 4, x + w + 4, y + h + 4);   // a little slop, never into a neighbour 12 px away
    }

    private void airDown(Canvas c, Draw d, float x, float y, float w, float h) {
        int pr = Math.max(0, Math.min(3, car.prefs.getInt("air.preset", 1)));
        d.card(c, x, y, w, h, "AIR DOWN", null, 0);
        double[] tg = new double[4];
        for (int i = 0; i < 4; i++) tg[i] = car.prefs.getFloat("air.t" + i, (float) OffRoadPage.PRESET_DEF[i]);
        DrivePage.caps(c, d, x + w - 24, y + 38, String.format(Locale.US, "TARGET %.1f BAR", tg[pr]), Pal.DIM);
        float px = x + 24;
        for (int i = 0; i < 4; i++) {
            String lab = OffRoadPage.PRESETS[i] + String.format(Locale.US, " %.1f", tg[i]);
            float pw = d.width(lab, 18, Draw.MED) + 40;
            pill(c, d, px, y + 54, pw, 52, lab, i == pr, presetR[i]);
            px += pw + 8;
        }
        String[] k = {"FL", "FR", "RL", "RR"};
        double[] spin = car.wheelSpin();
        float tw = (w - 48 - 3 * 10) / 4, ty = y + 120, th = h - 120 - 16;
        for (int i = 0; i < 4; i++) {
            float tx = x + 24 + i * (tw + 10);
            double v = car.tyreBar[i];
            int n = OffRoadPage.need(v, tg[pr]);
            boolean known = !Double.isNaN(v), at = known && n == 0, spinning = spin[i] > 0;
            d.rect(c, tx, ty, tw, th, 14, at ? Pal.OK_FILL : spinning ? Pal.AMB_FILL : Pal.CARD2);
            if (at || spinning) d.rectS(c, tx, ty, tw, th, 14, 0, at ? Pal.GREEN : Pal.AMB, 1.5f);
            d.text(c, tx + 14, ty + 28, k[i], 13, Pal.DIM, Draw.MED, Draw.L, 2);
            d.text(c, tx + tw - 14, ty + 28, Double.isNaN(car.tyreC[i]) ? "" : Math.round(car.tyreC[i]) + "°C", 15, Pal.SILVER, Draw.MED, Draw.R);
            d.text(c, tx + 14, ty + 62, car.tyreText(i), 36, !known ? Pal.FAINT : at ? Pal.GREEN : Pal.TEXT, Draw.COND, Draw.L);
            String what = spinning ? "spin +" + Math.round(spin[i]) + " km/h" : !known ? "" : at ? "at target"
                    : String.format(Locale.US, n > 0 ? "let out %.2f" : "pump %.2f", Math.abs(v - tg[pr]));
            d.text(c, tx + 14, ty + th - 10, what, 15, at ? Pal.GREEN : Pal.RED, Draw.MED, Draw.L);
        }
    }

    private void wayBack(Canvas c, Draw d, float x, float y, float w, float h) {
        TrackRecorder tr = TrackRecorder.get(ctx);
        boolean on = tr.on();
        long now = System.currentTimeMillis();
        boolean fix = Logbook.fixFresh(car, now);
        d.card(c, x, y, w, h, "WAY BACK", null, 0);
        DrivePage.caps(c, d, x + w - 24, y + 38, on ? "● REC" : "OFF", on ? Pal.AMB : Pal.FAINT);
        float cx = x + w / 2, cy = y + 98, R = 38;
        d.circle(c, cx, cy, R, Pal.CARD);
        d.ring(c, cx, cy, R, Pal.EDGE, 2);
        TrackRecorder.Pt s = tr.start();
        if (on && s != null && fix) {
            double dist = TrackRecorder.metres(car.lat, car.lon, s.lat, s.lon);
            double brg = TrackRecorder.bearing(car.lat, car.lon, s.lat, s.lon);
            boolean moving = now - car.gpsSpeedAt < 3000 && car.gpsSpeedKmh > 3 && !Double.isNaN(car.headingDeg);
            OffRoadPage.arrow(c, d, cx, cy, R - 12, (float) (moving ? brg - car.headingDeg : brg), dist < 30 ? Pal.GREEN : Pal.AMB);
            String ds = dist < 30 ? "here" : dist < 1000 ? Math.round(dist) + " m" : String.format(Locale.US, "%.1f km", dist / 1000);
            d.text(c, cx, cy + R + 36, ds, 30, Pal.TEXT, Draw.COND, Draw.C);
            d.text(c, cx, cy + R + 58, String.format(Locale.US, "%.1f km recorded%s", tr.km, moving ? "" : " · from north"), 15, Pal.SILVER, Draw.MED, Draw.C);
        } else {
            d.text(c, cx, cy + 6, on ? (fix ? "…" : "GPS") : "off", 16, Pal.FAINT, Draw.MED, Draw.C);
            d.text(c, cx, cy + R + 34, on ? "waiting for the first point" : "record to get the way back", 15, Pal.FAINT, Draw.MED, Draw.C);
        }
        flatButton(c, d, x + 24, y + h - 60, w - 48, 44, on ? "Stop recording" : "Record track", false, recBtn);
    }

    /** Daylight left (2026-12-18, in place of the puncture watch, now on Vehicle › Service). */
    private void daylight(Canvas c, Draw d, float x, float y, float w, float h) {
        double lat = car.demo ? TrailLogPage.DEMO_LAT : car.lat, lon = car.demo ? TrailLogPage.DEMO_LON : car.lon;
        d.card(c, x, y, w, h, "DAYLIGHT", null, 0);
        if (Double.isNaN(lat)) { d.text(c, x + 24, y + 110, "needs a GPS fix", 18, Pal.FAINT, Draw.MED, Draw.L); return; }
        long now = System.currentTimeMillis();
        double[] sun = TrailLog.sun(now, lat, lon, -0.833), civ = TrailLog.sun(now, lat, lon, -6);
        if (Double.isNaN(sun[0])) { d.text(c, x + 24, y + 110, "no sunset today", 18, Pal.TEXT, Draw.MED, Draw.L); return; }
        java.text.SimpleDateFormat hm = new java.text.SimpleDateFormat("HH:mm", Locale.getDefault());
        String big, what, line; int col = Pal.TEXT;
        if (now < sun[0]) { big = TrailLogPage.span(sun[0] - now); what = "until sunrise"; line = "Sunrise " + hm.format(new java.util.Date((long) sun[0])); col = Pal.BLUE; }
        else if (now < sun[1]) { big = TrailLogPage.span(sun[1] - now); what = "of sunlight left"; line = "Sunset " + hm.format(new java.util.Date((long) sun[1])) + " · dark " + hm.format(new java.util.Date((long) civ[1])); if (sun[1] - now < 3600000) col = Pal.WARN2; }
        else if (now < civ[1]) { big = TrailLogPage.span(civ[1] - now); what = "of twilight left"; line = "Dark at " + hm.format(new java.util.Date((long) civ[1])); col = Pal.RED; }
        else {
            double[] next = TrailLog.sun(now + 12 * 3600000L, lat, lon, -0.833);
            big = "Dark"; what = "sun set " + hm.format(new java.util.Date((long) sun[1])); col = Pal.BLUE;
            line = Double.isNaN(next[0]) ? "" : "Sunrise " + hm.format(new java.util.Date((long) next[0]));
        }
        d.textFit(c, x + 24, y + 120, big, 48, w - 48, col, Draw.COND, Draw.L);
        d.text(c, x + 24, y + 150, what, 17, Pal.SILVER, Draw.MED, Draw.L);
        d.textFit(c, x + 24, y + h - 60, line, 17, w - 48, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + 24, y + h - 26, "worked out on the car", 13, Pal.DIM, Draw.MED, Draw.L);
    }

    private void driveline(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "DRIVELINE", null, 0);
        Integer[] locks = {car.diffFront, car.diffMid, car.diffRear};
        int nKnown = 0;
        for (Integer l : locks) if (l != null) nKnown++;
        float tw = (w - 48 - 20) / 3, ty = y + 54, th = 70;
        int cur = Car.modeIndex(car.driveMode);
        if (nKnown > 0) {
            String[] ln = {"Front", "Centre", "Rear"};
            for (int i = 0; i < 3; i++) {
                float tx = x + 24 + i * (tw + 10);
                boolean on = locks[i] != null && locks[i] != 0;
                d.rect(c, tx, ty, tw, th, 14, on ? Pal.AMB_FILL : Pal.CARD);
                d.rectS(c, tx, ty, tw, th, 14, 0, on ? Pal.AMB : Pal.EDGE, on ? 1.5f : 1.2f);
                d.text(c, tx + tw / 2, ty + 26, ln[i], 17, Pal.SILVER, Draw.MED, Draw.C);
                d.text(c, tx + tw / 2, ty + 58, locks[i] == null ? Draw.DASH : on ? "locked" : "open", 28, on ? Pal.TEXT : Pal.SILVER, Draw.COND, Draw.C);
            }
        } else {
            // no diff locks on this car: the terrain modes instead, sent through Controls
            for (int i = 0; i < 3; i++) {
                int k = DrivePage.ROAD_MODES + i;
                float tx = x + 24 + i * (tw + 10);
                boolean on = cur == k;
                d.rect(c, tx, ty, tw, th, 14, on ? Pal.AMB_FILL : Pal.CARD);
                d.rectS(c, tx, ty, tw, th, 14, 0, on ? Pal.AMB : Pal.EDGE, on ? 1.5f : 1.2f);
                d.text(c, tx + tw / 2, ty + 26, "Terrain", 15, Pal.SILVER, Draw.MED, Draw.C);
                d.text(c, tx + tw / 2, ty + 58, cap(Car.MODE_NAMES[k]), 28, on ? Pal.TEXT : Pal.SILVER, Draw.COND, Draw.C);
                terrainR[i].set(tx, ty, tx + tw, ty + th);
            }
            Controls k = car.controls;
            boolean recent = System.currentTimeMillis() - k.lastAt < 15000 && k.last.startsWith("Drive mode");
            if (recent) DrivePage.caps(c, d, x + w - 24, y + 38, k.lastOk > 0 ? "CAR CONFIRMED" : k.lastOk == 0 ? "SENDING" : "NOT SENT", k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB2 : Pal.RED);
            else if (!k.enabled()) DrivePage.caps(c, d, x + w - 24, y + 38, "CONTROLS OFF", Pal.FAINT);
        }
        double fsh = car.frontShare(), cp = car.coupling;
        String split = !Double.isNaN(fsh) ? Math.round(fsh) + " / " + Math.round(100 - fsh)
                : !Double.isNaN(cp) ? "rear " + Math.round(cp) + "%" : Draw.DASH;
        double[] spin = car.wheelSpin();
        String[] wn = {"FL", "FR", "RL", "RR"};
        int worst = -1;
        for (int i = 0; i < 4; i++) if (spin[i] > 0 && (worst < 0 || spin[i] > spin[worst])) worst = i;
        // traction control taking power away (2026-12-18: the engine asks for more torque than it gives while a wheel spins)
        if (car.tcCut > 0) DrivePage.caps(c, d, x + w - 24, y + 38, "TRACTION CONTROL −" + Math.round(car.tcCut * 100) + "% POWER", Pal.RED);
        else if (worst >= 0) DrivePage.caps(c, d, x + w - 24, y + 38, wn[worst] + " SPINNING +" + Math.round(spin[worst]), Pal.AMB);
        String[][] rows = {
                {"Terrain mode", cur >= 0 ? cap(Car.MODE_NAMES[cur]) : car.driveMode >= 0 ? car.modeName(car.driveMode) : Draw.DASH},
                {!Double.isNaN(fsh) ? "Split front / rear" : "All-wheel drive", split}};
        for (int i = 0; i < 2; i++) {
            float ry = ty + th + 40 + i * 38;
            d.text(c, x + 24, ry, rows[i][0], 18, Pal.SILVER, Draw.MED, Draw.L);
            d.text(c, x + w - 24, ry + 3, rows[i][1], 30, Draw.DASH.equals(rows[i][1]) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        }
    }

    static String cap(String s) { return s.isEmpty() ? s : s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT).replace("road", "-road").replace("off--", "off-"); }

    private void terrain(Canvas c, Draw d, float x, float y, float w, float h, boolean grid) {
        d.card(c, x, y, w, h, "TERRAIN", null, 0);
        DrivePage.caps(c, d, x + w - 24, y + 38, car.gpsText(), Pal.DIM);
        double alt = car.altM; String altU = Double.isNaN(alt) ? "m" : !car.gpsFresh() ? "m last fix" : car.altIsMsl ? "m" : "m GPS";
        if (Double.isNaN(alt)) { alt = Car.baroAltitude(car.baroKpa); if (!Double.isNaN(alt)) altU = "m est."; }
        String head = Double.isNaN(car.headingDeg) ? Draw.DASH : compass(car.headingDeg) + " " + Math.round(car.headingDeg) + "°";
        String[][] rows = {
                {"Altitude", Draw.f0(alt), altU},
                {"Barometer", Draw.f1(car.baroKpa), "kPa"},
                {"Heading", head, ""},
                {"Steering", steerText(car.steerDeg), ""}};
        for (int i = 0; i < 4; i++) {
            float cx = grid ? x + 24 + (i % 2) * (w - 48) / 2 : x + 24;
            float cy = grid ? y + 76 + (i / 2) * 70 : y + 88 + i * 86;
            d.text(c, cx, cy, rows[i][0], 18, Pal.SILVER, Draw.MED, Draw.L);
            boolean none = Draw.DASH.equals(rows[i][1]);
            float vw = d.text(c, cx, cy + 38, rows[i][1], 38, none ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
            if (!none && !rows[i][2].isEmpty()) d.text(c, cx + vw + 6, cy + 38, rows[i][2], 18, Pal.SILVER, Draw.COND, Draw.L);
            if (i == 3 && !Double.isNaN(car.steerDeg)) wheel(c, d, cx + vw + 40, cy + 24, 22, car.steerDeg);
        }
        if (grid && cam != null) {
            String note = cam.note();
            flatButton(c, d, x + 24, y + h - 64, w - 48, 52, note.isEmpty() ? "Side cameras (left / right)" : "Side cameras · " + note, false, camBtn);
        }
    }

    /** Steering wheel angle as words: "straight", "45° left". Front wheels turn about 1/15 of it. */
    static String steerText(double deg) {
        if (Double.isNaN(deg)) return Draw.DASH;
        if (Math.abs(deg) < 5) return "straight";
        return Math.round(Math.abs(deg)) + "° " + (deg > 0 ? "right" : "left");
    }

    /** A small steering wheel turned as the real one is (red when the wheels are well off straight). */
    static void wheel(Canvas c, Draw d, float cx, float cy, float r, double deg) {
        int col = Math.abs(deg) < 5 ? Pal.GREEN : Math.abs(deg) > 90 ? Pal.AMB : Pal.SILVER;
        c.save();
        c.rotate((float) deg, cx, cy);
        d.ring(c, cx, cy, r, col, 3);
        d.circle(c, cx, cy, r * 0.28f, col);
        d.line(c, cx - r, cy, cx + r, cy, col, 3);           // the spokes
        d.line(c, cx, cy, cx, cy + r, col, 3);
        d.circle(c, cx, cy - r, 3.5f, col);                    // the top mark: where straight-ahead is
        c.restore();
    }

    /** Camera on: the camera card on the right, see-through at VIDEO so the car's 360 picture shows. */
    private final android.graphics.RectF videoRect = TrailCamera.videoInPage();

    private void camera(Canvas c, Draw d, float top, float bot) {
        boolean left = cam.view == TrailCamera.LEFT;
        d.card(c, 784, top, videoRect.right + 40 - 784, bot - top, left ? "LEFT CAMERA" : "RIGHT CAMERA", "tap the " + (left ? "right" : "left") + " half for the " + (left ? "right" : "left") + " camera", Pal.AMB);
        // clear to transparent: the camera window shows its video through here
        c.drawRect(videoRect, CLEAR);
    }

    private void incline(Canvas c, Draw d, float x, float y, float w, float h, boolean stacked) {
        boolean justZeroed = System.currentTimeMillis() - zeroedAt < 1500;
        d.card(c, x, y, w, h, "INCLINE", null, 0);
        String sub = car.demo ? "DEMO VALUES" : !car.tiltSensor ? "NO TILT SENSOR" : justZeroed ? "LEVEL SET"
                : !car.levelKnown() ? "SET LEVEL ON FLAT GROUND"
                : car.tiltAlarmOn() ? "ALARM " + car.pitchLimit() + "° / " + car.rollLimit() + "°" : "ALARM OFF";
        DrivePage.caps(c, d, x + w - 24, y + 38, sub, Pal.DIM);
        boolean buttons = car.tiltSensor && !car.demo;
        float py = y + 56, pb = y + h - (buttons || !stacked ? 86 : 20);
        float pw = stacked ? w - 48 : (w - 48 - 14) / 2, ph = stacked ? (pb - py - 14) / 2 : pb - py;
        for (int i = 0; i < 2; i++) {
            float px = stacked ? x + 24 : x + 24 + i * (pw + 14), pyy = stacked ? py + i * (ph + 14) : py;
            panel(c, d, px, pyy, pw, ph, i == 0, i == 0 ? car.pitch : car.roll, i == 0 ? car.maxPitch : car.maxRoll, stacked);
        }
        if (buttons) {
            float bw = (w - 48 - 14) / 2;
            flatButton(c, d, x + 24, y + h - 70, bw, 48, "Set level here", false, zeroBtn);
            flatButton(c, d, x + 24 + bw + 14, y + h - 70, bw, 48, car.tiltAlarmOn() ? "Tilt alarm on" : "Tilt alarm off", car.tiltAlarmOn(), alarmBtn);
        } else if (!stacked) {
            float bw = w - 48;
            flatButton(c, d, x + 24, y + h - 70, bw, 48, car.tiltAlarmOn() ? "Tilt alarm on" : "Tilt alarm off", car.tiltAlarmOn(), alarmBtn);
        }
    }

    /** One incline panel: the car's outline tilted, the angle big, which way, and the most so far. */
    private void panel(Canvas c, Draw d, float x, float y, float w, float h, boolean pitch, double ang, double peak, boolean compact) {
        d.rect(c, x, y, w, h, 14, Pal.CARD2);
        boolean known = !Double.isNaN(ang);
        float shown = known ? (float) Math.max(-45, Math.min(45, ang)) : 0;
        int limit = pitch ? car.pitchLimit() : car.rollLimit();
        boolean steep = known && Math.abs(ang) >= limit - 5;
        int col = steep ? Pal.RED : Pal.BLUE;
        float cx = compact ? x + w * 0.3f : x + w / 2, cy = compact ? y + h / 2 : y + h * 0.3f;
        float k = compact ? 0.8f : 1.15f;
        // ground line
        for (float gx = cx - 92 * k; gx < cx + 92 * k; gx += 12) d.line(c, gx, cy + 34 * k, gx + 6, cy + 34 * k, Pal.FAINT, 1.5f);
        c.save();
        c.rotate(pitch ? shown : -shown, cx, cy + 34 * k);   // nose (left) up; left side down
        p.reset();
        d.stroke.setShader(null); d.stroke.setColor(col); d.stroke.setStrokeWidth(2.5f);
        if (pitch) {
            // side view, nose left
            p.moveTo(cx - 74 * k, cy + 18 * k); p.lineTo(cx - 74 * k, cy - 2 * k); p.lineTo(cx - 44 * k, cy - 8 * k);
            p.lineTo(cx - 24 * k, cy - 30 * k); p.lineTo(cx + 46 * k, cy - 30 * k); p.lineTo(cx + 74 * k, cy - 6 * k);
            p.lineTo(cx + 74 * k, cy + 18 * k); p.close();
            c.drawPath(p, d.stroke);
            for (float wx : new float[]{cx - 42 * k, cx + 44 * k}) { d.circle(c, wx, cy + 20 * k, 13 * k, Pal.CARD2); d.ring(c, wx, cy + 20 * k, 13 * k, col, 2.5f); }
        } else {
            // from behind
            p.moveTo(cx - 48 * k, cy + 26 * k); p.lineTo(cx - 48 * k, cy - 14 * k); p.lineTo(cx - 34 * k, cy - 40 * k);
            p.lineTo(cx + 34 * k, cy - 40 * k); p.lineTo(cx + 48 * k, cy - 14 * k); p.lineTo(cx + 48 * k, cy + 26 * k); p.close();
            c.drawPath(p, d.stroke);
            d.rect(c, cx - 52 * k, cy + 22 * k, 18 * k, 14 * k, 3, col);
            d.rect(c, cx + 34 * k, cy + 22 * k, 18 * k, 14 * k, 3, col);
        }
        c.restore();
        String dir = !known || Math.abs(ang) < 0.5 ? "level" : pitch ? (ang > 0 ? "nose up" : "nose down") : (ang > 0 ? "left side down" : "right side down");
        String mx = Double.isNaN(peak) ? "" : String.format(Locale.US, " · max %.0f°", peak);
        String v = known ? String.format(Locale.US, "%.0f°", Math.abs(ang)) : Draw.DASH;
        float tx = compact ? x + w * 0.62f : x + w / 2, ty = compact ? y + h / 2 - 34 : y + h * 0.6f;
        d.text(c, tx, ty, pitch ? "PITCH" : "ROLL", 14, Pal.DIM, Draw.MED, Draw.C, 2.5f);
        d.text(c, tx, ty + (compact ? 58 : 84), v, compact ? 60 : 92, !known ? Pal.FAINT : steep ? Pal.RED : Pal.TEXT, Draw.COND, Draw.C);
        d.textFit(c, tx, ty + (compact ? 88 : 124), dir + mx, 17, compact ? w * 0.36f : w - 20, steep ? Pal.RED : Pal.SILVER, Draw.MED, Draw.C);
    }

    static String compass(double deg) {
        String[] n = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int i = (int) Math.round(((deg % 360) + 360) % 360 / 45.0) % 8;
        return n[i];
    }
}
