package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;

/** "Trail": incline, tyres and driveline, terrain and diff locks. */
final class TrailPage extends Page {
    private final Car car;
    private final RectF zeroBtn = new RectF(), btnTmp = new RectF();
    private final float[] wheels = new float[8];
    private final Path p = new Path();
    private long zeroedAt;

    TrailPage(Car car) { super("Trail"); this.car = car; }

    @Override boolean tap(float x, float y) {
        // Only the button sets the level, so a stray tap on the card while parked on a slope can't.
        if (car.tiltSensor && !car.demo && zeroBtn.contains(x, y)) {
            car.zeroTilt();
            zeroedAt = System.currentTimeMillis();
            return true;
        }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = 80, bot = 624;
        boolean justZeroed = System.currentTimeMillis() - zeroedAt < 1500;
        // Right-hand drive: incline on the driver's side (right), the rest shifted left.
        c.save(); c.translate(1440, 0);
        d.card(c, 40, top, 400, bot - top, "INCLINE", car.demo ? "demo values" : car.tiltSensor ? (justZeroed ? "level set" : car.levelKnown() ? null : "set level on flat ground") : "no tilt sensor", 0);
        incline(c, d, 160, 222, car.pitch, car.maxPitch, true);
        incline(c, d, 160, 438, car.roll, car.maxRoll, false);
        if (car.tiltSensor && !car.demo) {
            d.button(c, 64, bot - 72, 352, 50, "Set level here", false, btnTmp);
            zeroBtn.set(1440 + 64, bot - 72, 1440 + 416, bot - 22);
        } else {
            zeroBtn.setEmpty();
        }
        c.restore();
        c.save(); c.translate(-416, 0);

        // tyres and driveline
        d.card(c, 456, top, 1008, bot - top, "TYRES & DRIVELINE", null, 0);
        double fsh = car.frontShare();
        boolean known = !Double.isNaN(fsh);
        float cx = 960, cy = 344;
        d.carTop(c, cx, cy, 470, 190, known ? fsh / 100 : Double.NaN, known ? 1 - fsh / 100 : Double.NaN, wheels);
        String[] k = {"FL", "FR", "RL", "RR"};
        float ww = 470 * 0.13f;
        for (int i = 0; i < 4; i++) {
            float wx = wheels[i * 2], wy = wheels[i * 2 + 1];
            boolean front = i < 2, up = (i % 2) == 0;
            float bx = wx + (front ? 110 : -290), by = up ? wy - 118 : wy + 18;
            dashed(c, d, wx + (front ? ww / 2 : -ww / 2), wy, bx + (front ? 0 : 180), by + 50);
            double pr = car.tyreBar[i];
            boolean warn = !Double.isNaN(pr) && (pr < 1.8 || pr > 3.2);
            d.rect(c, bx, by, 180, 100, 18, warn ? Pal.WARN_ROW : Pal.CARD2);
            d.rectS(c, bx, by, 180, 100, 18, 0, warn ? Pal.WARN : Pal.EDGE, 1);
            d.text(c, bx + 16, by + 30, k[i], 13, Pal.DIM, Draw.MED, Draw.L, 2);
            d.text(c, bx + 164, by + 30, Double.isNaN(car.tyreC[i]) ? "" : Math.round(car.tyreC[i]) + "°C", 14, Pal.DIM, Draw.MED, Draw.R);
            float w = d.text(c, bx + 16, by + 78, car.tyreText(i), 42, Double.isNaN(pr) ? (car.tyreRaw(i) ? Pal.DIM : Pal.FAINT) : warn ? Pal.WARN2 : Pal.TEXT, Draw.REG, Draw.L);
            d.text(c, bx + 22 + w, by + 78, car.tyreRaw(i) ? "raw" : "bar", 15, Pal.DIM, Draw.MED, Draw.L);
        }
        d.text(c, 480, 592, "REAR " + (known ? Math.round(100 - fsh) + "%" : Draw.DASH), 14, Pal.BLUE, Draw.MED, Draw.L, 2);
        d.text(c, 1440, 592, "FRONT " + (known ? Math.round(fsh) + "%" : Draw.DASH), 14, Pal.AMB, Draw.MED, Draw.R, 2);
        float bx = 600, bw = 720;
        d.rect(c, bx, 582, bw, 10, 5, Pal.TRACK);
        if (known) {
            float rw = (float) (bw * (100 - fsh) / 100);
            if (rw > 0) d.rect(c, bx, 582, Math.max(10, rw), 10, 5, Pal.BLUE);
            if (bw - rw - 3 > 0) d.rect(c, bx + rw + 3, 582, Math.max(10, bw - rw - 3), 10, 5, Pal.AMB);
        }

        // terrain
        d.card(c, 1480, top, 400, bot - top, "TERRAIN", car.gpsText(), 0);
        double alt = car.altM; String altU = Double.isNaN(alt) ? "m" : !car.gpsFresh() ? "m last fix" : car.altIsMsl ? "m" : "m GPS";
        if (Double.isNaN(alt)) { alt = Car.baroAltitude(car.baroKpa); if (!Double.isNaN(alt)) altU = "m est."; }
        String head = Double.isNaN(car.headingDeg) ? Draw.DASH : compass(car.headingDeg);
        String headU = Double.isNaN(car.headingDeg) ? "" : Math.round(car.headingDeg) + "°";
        String[][] rows = {
                {"Altitude", Draw.f0(alt), altU},
                {"Barometer", Draw.f1(car.baroKpa), "kPa"},
                {"Heading", head, headU},
                {"Speed", Draw.f0(car.speedOrGps()), "km/h"}};
        for (int i = 0; i < rows.length; i++) {
            float y = top + 100 + i * 70;
            d.text(c, 1504, y, rows[i][0], 18, Pal.DIM, Draw.MED, Draw.L);
            d.text(c, 1790, y + 4, rows[i][1], 36, Draw.DASH.equals(rows[i][1]) ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.R);
            d.text(c, 1798, y + 4, rows[i][2], 15, Pal.DIM, Draw.MED, Draw.L);
            if (i < 3) d.line(c, 1504, y + 28, 1856, y + 28, Pal.EDGE, 1);
        }
        Integer[] locks = {car.diffFront, car.diffMid, car.diffRear};
        String[] ln = {"Front", "Centre", "Rear"};
        int nLocked = 0, nKnown = 0;
        for (Integer l : locks) { if (l != null) { nKnown++; if (l != 0) nLocked++; } }
        d.text(c, 1504, top + 420, "DIFF LOCKS", 14, Pal.DIM, Draw.MED, Draw.L, 2.5f);
        d.text(c, 1856, top + 420, nKnown == 0 ? "not reported" : nLocked == 0 ? "all open" : nLocked + " locked",
                14, nLocked > 0 ? Pal.AMB2 : Pal.FAINT, Draw.MED, Draw.R);
        for (int i = 0; i < 3; i++) {
            float x = 1504 + i * 120;
            boolean on = locks[i] != null && locks[i] != 0;
            d.rect(c, x, top + 440, 108, 56, 14, on ? Pal.AMB_FILL : Pal.CARD2);
            d.rectS(c, x, top + 440, 108, 56, 14, 0, on ? Pal.AMB : Pal.EDGE, on ? 1.5f : 1f);
            d.text(c, x + 54, top + 474, ln[i], 16, on ? Pal.AMB2 : locks[i] == null ? Pal.FAINT : Pal.DIM, Draw.MED, Draw.C);
        }
        c.restore();
    }

    private void dashed(Canvas c, Draw d, float x1, float y1, float x2, float y2) {
        float len = (float) Math.hypot(x2 - x1, y2 - y1);
        int n = (int) (len / 9);
        for (int i = 0; i < n; i++) {
            float a = i * 9f / len, b = Math.min(1, (i * 9f + 4) / len);
            d.line(c, x1 + (x2 - x1) * a, y1 + (y2 - y1) * a, x1 + (x2 - x1) * b, y1 + (y2 - y1) * b, Pal.FAINT, 1.5f);
        }
    }

    private void incline(Canvas c, Draw d, float cx, float cy, double ang, double peak, boolean side) {
        float R = 88;
        d.circle(c, cx, cy, R, Pal.INSET);
        d.ring(c, cx, cy, R, Pal.EDGE, 2);
        for (int a = -60; a <= 60; a += 15) {
            for (int base = -90; base <= 90; base += 180) {
                float aa = base + a;
                float r2 = R - (a % 30 == 0 ? 16 : 10);
                d.line(c, Draw.px(cx, R - 4, aa), Draw.py(cy, R - 4, aa), Draw.px(cx, r2, aa), Draw.py(cy, r2, aa), Pal.FAINT, 2);
            }
        }
        boolean known = !Double.isNaN(ang);
        float shown = known ? (float) Math.max(-45, Math.min(45, ang)) : 0;
        boolean steep = known && Math.abs(ang) >= (side ? 25 : 20);
        int lineC = steep ? Pal.RED : Pal.AMB, bodyC = steep ? Pal.RED : (known ? Pal.AMB2 : Pal.FAINT);
        c.save();
        // pitch: nose up drawn as the car rotating anticlockwise (nose is on the left in this view)
        c.rotate(side ? shown : -shown, cx, cy);
        d.line(c, cx - R + 8, cy + 10, cx + R - 8, cy + 10, lineC, 2.5f);
        p.reset();
        if (side) {
            p.moveTo(cx - 58, cy + 6); p.rLineTo(0, -18); p.rLineTo(22, -4); p.rLineTo(14, -20); p.rLineTo(46, 0);
            p.rLineTo(18, 20); p.rLineTo(16, 4); p.rLineTo(0, 18); p.close();
        } else {
            p.moveTo(cx - 40, cy + 6); p.rLineTo(0, -26); p.rLineTo(12, -18); p.rLineTo(56, 0); p.rLineTo(12, 18); p.rLineTo(0, 26); p.close();
        }
        d.fill.setShader(null); d.fill.setColor(Pal.BODY1); c.drawPath(p, d.fill);
        d.stroke.setShader(null); d.stroke.setColor(bodyC); d.stroke.setStrokeWidth(2); c.drawPath(p, d.stroke);
        if (side) {
            d.circle(c, cx - 34, cy + 6, 11, Pal.BG); d.ring(c, cx - 34, cy + 6, 11, bodyC, 2);
            d.circle(c, cx + 36, cy + 6, 11, Pal.BG); d.ring(c, cx + 36, cy + 6, 11, bodyC, 2);
        } else {
            d.rect(c, cx - 46, cy - 2, 12, 16, 3, Pal.BG); d.rectS(c, cx - 46, cy - 2, 12, 16, 3, 0, bodyC, 2);
            d.rect(c, cx + 34, cy - 2, 12, 16, 3, Pal.BG); d.rectS(c, cx + 34, cy - 2, 12, 16, 3, 0, bodyC, 2);
        }
        c.restore();
        String v = known ? String.format(java.util.Locale.US, "%.1f°", Math.abs(ang)) : Draw.DASH;
        d.text(c, cx + R + 28, cy - 2, v, 40, !known ? Pal.FAINT : steep ? Pal.RED : Pal.TEXT, Draw.REG, Draw.L);
        String lab;
        if (side) lab = !known || Math.abs(ang) < 0.5 ? "PITCH" : (ang > 0 ? "PITCH  NOSE UP" : "PITCH  NOSE DOWN");
        else lab = !known || Math.abs(ang) < 0.5 ? "ROLL" : (ang > 0 ? "ROLL  LEFT DOWN" : "ROLL  RIGHT DOWN");
        d.text(c, cx + R + 28, cy + 26, lab, 13, Pal.DIM, Draw.MED, Draw.L, 2);
        if (!Double.isNaN(peak)) d.text(c, cx + R + 28, cy + 52, String.format(java.util.Locale.US, "max %.1f°", peak), 14, Pal.DIM, Draw.MED, Draw.L);
    }

    static String compass(double deg) {
        String[] n = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int i = (int) Math.round(((deg % 360) + 360) % 360 / 45.0) % 8;
        return n[i];
    }
}
