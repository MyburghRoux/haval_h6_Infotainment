package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * "Perf": acceleration times (0–60, 0–100, 80–120 km/h) worked out from the car's speed, the
 * highest readings since the last reset, and engine load, throttle and fuel flow from the OBD
 * dongle. Right-hand drive: the timers, which matter at a glance, sit on the driver's side.
 */
final class PerfPage extends Page {
    private final Car car;
    private final Runnable askResetBest;
    private final RectF bestBtn = new RectF(), peaksBtn = new RectF();

    PerfPage(Car car, Runnable askResetBest) { super("Perf"); this.car = car; this.askResetBest = askResetBest; }

    @Override boolean tap(float x, float y) {
        if (bestBtn.contains(x, y) && askResetBest != null) { askResetBest.run(); return true; }
        if (peaksBtn.contains(x, y)) { car.resetPeaks(); return true; }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = 80, bot = Pal.CY1;
        long now = System.currentTimeMillis();
        timers(c, d, 1516, top, 364, bot - top, now);
        peaks(c, d, 1128, top, 372, bot - top);
        gmeter(c, d, 732, top, 380, bot - top);
        engine(c, d, 316, top, 400, bot - top);
        pedals(c, d, 40, top, 260, bot - top);
    }

    /**
     * Pedals and torque (2026-12-18, decoded from the car's own engine messages): brake, accelerator and the
     * engine's torque as three upright bars, power (needs the dongle's rpm) and the front brakes' heat estimate.
     */
    private void pedals(Canvas c, Draw d, float x, float top, float w, float h) {
        d.card(c, x, top, w, h, "PEDALS", car.demo ? "demo" : null, 0);
        float by = top + 74, bh = 250, bw = 44, gap = (w - 48 - 3 * bw) / 2;
        boolean brake = car.brakeOn == 1;
        double tq = car.torqueNm;
        String[] lab = {"BRAKE", "PEDAL", "TORQUE"};
        double[] frac = {car.brakeOn < 0 ? Double.NaN : brake ? 1 : 0, car.pedalPct / 100, Double.isNaN(tq) ? Double.NaN : Math.max(0, tq) / 385};
        int[] col = {Pal.RED, Pal.AMB, Pal.BLUE};
        String[] val = {car.brakeOn < 0 ? Draw.DASH : brake ? "ON" : "off", Double.isNaN(car.pedalPct) ? Draw.DASH : String.valueOf(Math.round(car.pedalPct)),
                Double.isNaN(tq) ? Draw.DASH : String.valueOf(Math.round(tq))};
        String[] unit = {"", "%", "≈Nm"};
        for (int i = 0; i < 3; i++) {
            float bx = x + 24 + i * (bw + gap);
            d.rect(c, bx, by, bw, bh, 12, Pal.TRACK);
            if (!Double.isNaN(frac[i])) {
                float f = (float) Math.max(0, Math.min(1, frac[i]));
                // the brake is on or off: drawn straight, no glide (it showed ON without filling on the car, 2026-12-19)
                float fh = (i == 0 ? f : d.glide(9000 + i, f, 0.002f)) * bh;
                if (fh > 2) d.rect(c, bx, by + bh - fh, bw, fh, 12, col[i]);
            }
            float cx = bx + bw / 2;
            d.text(c, cx, by + bh + 34, val[i], 26, Draw.DASH.equals(val[i]) ? Pal.FAINT : i == 0 && brake ? Pal.RED : Pal.TEXT, Draw.COND, Draw.C);
            if (!unit[i].isEmpty()) d.text(c, cx, by + bh + 54, unit[i], 12, Pal.DIM, Draw.MED, Draw.C, 1.5f);
            d.text(c, cx, by - 12, lab[i], 12, Pal.DIM, Draw.MED, Draw.C, 1.5f);
        }
        float ly = by + bh + 92;
        double kw = car.powerKw(), bc = car.brakeC;
        d.text(c, x + 24, ly, "Power", 16, Pal.SILVER, Draw.MED, Draw.L);
        d.text(c, x + w - 24, ly + 2, Double.isNaN(kw) ? Draw.DASH : "≈" + Math.round(Math.max(0, kw)) + " kW", 22, Double.isNaN(kw) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        d.line(c, x + 24, ly + 16, x + w - 24, ly + 16, Pal.EDGE, 1);
        d.text(c, x + 24, ly + 48, "Front brakes", 16, Pal.SILVER, Draw.MED, Draw.L);
        d.text(c, x + w - 24, ly + 50, Double.isNaN(bc) ? Draw.DASH : "≈" + Math.round(bc / 5) * 5 + " °C", 22,
                Double.isNaN(bc) ? Pal.FAINT : bc >= Car.BRAKES_VERY_HOT_C ? Pal.RED : bc >= Car.BRAKES_HOT_C ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.R);
        if (car.tcCut > 0) DrivePage.caps(c, d, x + w - 24, top + 38, "TC −" + Math.round(car.tcCut * 100) + "%", Pal.RED);
    }

    /**
     * G-meter (2026-12-17): the push you feel. Braking moves the dot up (forward), speeding up down,
     * a right turn pushes it left. Rings at 0.25, 0.5 and 0.75 g; peaks since Reset peaks.
     */
    private void gmeter(Canvas c, Draw d, float x, float top, float w, float h) {
        d.card(c, x, top, w, h, "G-METER", car.demo ? "demo values" : car.gFromWheels() ? "car speed and wheel speeds" : "speed and GPS heading", 0);
        float cx = x + w / 2, cy = top + 236, R = 160;
        for (int i = 1; i <= 3; i++) d.ring(c, cx, cy, R * i / 3f, Pal.EDGE, i == 3 ? 2 : 1);
        d.line(c, cx - R, cy, cx + R, cy, Pal.EDGE, 1);
        d.line(c, cx, cy - R, cx, cy + R, Pal.EDGE, 1);
        d.text(c, cx + R * 2 / 3f + 4, cy - 6, "0.5", 12, Pal.FAINT, Draw.MED, Draw.L);
        d.text(c, cx, cy - R - 8, "BRAKE", 12, Pal.DIM, Draw.MED, Draw.C, 2);
        d.text(c, cx, cy + R + 20, "ACCEL", 12, Pal.DIM, Draw.MED, Draw.C, 2);
        double lon = car.gLon, lat = car.gLat;
        boolean known = !Double.isNaN(lon);
        if (known) {
            double la = Double.isNaN(lat) ? 0 : lat;
            float px = (float) (cx - clampG(la) / 0.75 * R), py = (float) (cy + clampG(lon) / 0.75 * R);
            d.circle(c, px, py, 16, Pal.AMB_FILL);
            d.circle(c, px, py, 10, Pal.AMB);
        }
        double total = known ? Math.hypot(lon, Double.isNaN(lat) ? 0 : lat) : Double.NaN;
        d.text(c, x + 24, top + 470, Double.isNaN(total) ? Draw.DASH : String.format(java.util.Locale.US, "%.2f g", total), 34,
                known ? Pal.TEXT : Pal.FAINT, Draw.REG, Draw.L);
        d.text(c, x + 24, top + 500, "now", 13, Pal.FAINT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, top + 412, "PEAK, G", 12, Pal.FAINT, Draw.MED, Draw.R, 2);
        String[] lab = {"brake", "accel", "left", "right"};
        for (int i = 0; i < 4; i++) {
            float tx = x + w - 24, ty = top + 438 + i * 24;
            d.text(c, tx - 70, ty, lab[i], 14, Pal.DIM, Draw.MED, Draw.R);
            d.text(c, tx, ty, car.gPeak[i] <= 0 ? Draw.DASH : String.format(java.util.Locale.US, "%.2f", car.gPeak[i]), 16, Pal.TEXT, Draw.MED, Draw.R);
        }
    }

    private static double clampG(double g) { return Math.max(-0.75, Math.min(0.75, g)); }

    private void timers(Canvas c, Draw d, float x, float top, float w, float h, long now) {
        Sprint s = car.sprint();
        d.card(c, x, top, w, h, "ACCELERATION", car.demo ? "demo values" : "from the car's speed", Pal.AMB);
        for (int e = 0; e < 3; e++) {
            float y = top + 64 + e * 128;
            double live = car.demo ? Double.NaN : s.running(e, now);
            boolean timing = !Double.isNaN(live);
            boolean fresh = s.lastAt[e] > 0 && now - s.lastAt[e] < 10 * 60000L;
            if (timing) d.rect(c, x + 14, y - 6, w - 28, 118, 16, Pal.AMB_ROW);
            d.text(c, x + 24, y + 36, Sprint.NAMES[e], 22, Pal.TEXT, Draw.MED, Draw.L);
            d.text(c, x + 24, y + 66, car.demo ? "demo" : s.status(e), 15, timing ? Pal.AMB2 : Pal.DIM, Draw.MED, Draw.L);
            double big = timing ? live : s.last[e];
            d.text(c, x + w - 24, y + 62, Sprint.secs(big), 56, Double.isNaN(big) ? Pal.FAINT : timing ? Pal.AMB2 : Pal.TEXT, Draw.LIGHT, Draw.R);
            String sub = "best " + Sprint.secs(s.best[e]);
            if (!timing && fresh && s.lastWasBest[e]) sub = "new best";
            else if (!timing && !Double.isNaN(s.last[e])) sub = "last run · " + sub;
            d.text(c, x + w - 24, y + 94, sub, 15, "new best".equals(sub) ? Pal.GREEN : Pal.DIM, Draw.MED, Draw.R);
            if (e < 2) d.line(c, x + 24, y + 116, x + w - 24, y + 116, Pal.EDGE, 1);
        }
        d.button(c, x + 24, top + h - 80, w - 48, 56, "Reset best times", false, bestBtn);
    }

    private void peaks(Canvas c, Draw d, float x, float top, float w, float h) {
        Sprint.Peaks p = car.peaks();
        d.card(c, x, top, w, h, "PEAKS", p.since == 0 ? null : "since " + since(p.since), 0);
        for (int i = 0; i < Sprint.Peaks.NAMES.length; i++) {
            float y = top + 64 + i * 62;
            String v = p.text(i);
            d.text(c, x + 24, y + 30, Sprint.Peaks.NAMES[i], 18, Pal.DIM, Draw.MED, Draw.L);
            float uw = d.width(Sprint.Peaks.UNITS[i], 15, Draw.MED);
            d.text(c, x + w - 24, y + 30, Sprint.Peaks.UNITS[i], 15, Pal.DIM, Draw.MED, Draw.R);
            d.text(c, x + w - 32 - uw, y + 32, v, 28, Draw.DASH.equals(v) ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.R);
            d.line(c, x + 24, y + 48, x + w - 24, y + 48, Pal.EDGE, 1);
        }
        d.button(c, x + 24, top + h - 80, w - 48, 56, "Reset peaks", false, peaksBtn);
    }

    private void engine(Canvas c, Draw d, float x, float top, float w, float h) {
        boolean dongle = car.obd.address() != null;
        String sub = car.demo ? "demo values" : !dongle ? "needs the OBD dongle" : car.obd.state == Obd.LIVE ? "OBD" : "OBD waiting";
        d.card(c, x, top, w, h, "ENGINE", sub, 0);
        double kmh = car.speedOrGps();
        double per100 = Car.litresPer100(car.fuelLh, kmh);
        String approx = car.fuelFromAir ? "≈ " : "";
        String[] lab = {"Engine load", "Throttle", "Airflow", "Fuel flow", "Economy now"};
        String[] val = {Draw.f0(car.engLoad), Draw.f0(car.throttle), Draw.f1(car.airGs),
                Double.isNaN(car.fuelLh) ? Draw.DASH : approx + Draw.f1(car.fuelLh),
                Double.isNaN(per100) ? Draw.DASH : approx + Draw.f1(per100)};
        String[] unit = {"%", "%", "g/s", "L/h", "L/100 km"};
        // The 2.0T's ECU gives no airflow or fuel rate over OBD; its own engine values fill those rows.
        boolean gwm = Double.isNaN(car.airGs) && Double.isNaN(car.fuelLh)
                && !(Double.isNaN(car.wastegatePct) && Double.isNaN(car.knockMax) && Double.isNaN(car.misfires));
        if (gwm) {
            lab = new String[]{"Engine load", "Throttle", "Wastegate", "Knock retard", "Misfires"};
            val = new String[]{Draw.f0(car.engLoad), Draw.f0(car.throttle), Draw.f0(car.wastegatePct),
                    Double.isNaN(car.knockMax) ? Draw.DASH : Draw.f1(Math.abs(car.knockMax)), Draw.f0(car.misfires)};
            unit = new String[]{"%", "%", "% open", "° max", "count"};
        }
        double[] bar = {car.engLoad, car.throttle, Double.NaN, Double.NaN, Double.NaN};
        for (int i = 0; i < lab.length; i++) {
            float y = top + 64 + i * 74;
            d.text(c, x + 24, y + 30, lab[i], 18, Pal.DIM, Draw.MED, Draw.L);
            float uw = d.width(unit[i], 15, Draw.MED);
            d.text(c, x + w - 24, y + 30, unit[i], 15, Pal.DIM, Draw.MED, Draw.R);
            d.text(c, x + w - 32 - uw, y + 32, val[i], 30, Draw.DASH.equals(val[i]) ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.R);
            if (i < 2) d.bar(c, x + 24, y + 48, w - 48, 8, Double.isNaN(bar[i]) ? Double.NaN : bar[i] / 100.0, Pal.AMB);
            else d.line(c, x + 24, y + 52, x + w - 24, y + 52, Pal.EDGE, 1);
        }
        String foot;
        if (car.demo) foot = "Made-up numbers while demo data is on.";
        else if (!dongle) foot = "Choose a Bluetooth OBD dongle on All data to fill these.";
        else if (Double.isNaN(per100) && !Double.isNaN(car.fuelLh)) foot = "Economy shows above 5 km/h.";
        else if (gwm) foot = "Engine ECU values (GWM), read over the dongle.";
        else foot = car.fuelFromAir ? "≈ fuel worked out from airflow." : "Fuel from the engine's own fuel rate.";
        d.text(c, x + 24, top + h - 30, foot, 14, Pal.FAINT, Draw.MED, Draw.L);
    }

    private static String since(long t) {
        Date s = new Date(t);
        boolean today = new SimpleDateFormat("yyyyMMdd", Locale.US).format(s).equals(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()));
        return new SimpleDateFormat(today ? "HH:mm" : "d MMM", Locale.US).format(s);
    }
}
