package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * "Drive": speed dial, power split, fuel, battery, temperatures, tyres, boost. The drive mode
 * button in the speed card opens a panel for drive mode, steering and auto stop-start, sent
 * through Controls (so only with controls on, and only the values the car's own screen uses).
 */
final class DrivePage extends Page {
    private final Car car;
    private final Launcher launcher;
    private boolean panel;
    private final RectF[] presetR = rects(3);
    private final RectF expertBtn = new RectF();
    /** NORMAL, SPORT, ECO: the first three of Car.MODES. */
    static final int ROAD_MODES = 3;
    private final RectF modeBtn = new RectF(), closeBtn = new RectF(), panelBox = new RectF(), tmp = new RectF();
    private final RectF[] modeR = rects(Car.MODES.length), steerR = rects(Car.STEER.length), ssR = rects(2), espR = rects(Car.ESP.length);
    /** "All off" needs a second tap within this long. */
    static final long ESP_CONFIRM_MS = 5000;
    private long espArmed;
    DrivePage(Car car, Launcher launcher) { super("Drive"); this.car = car; this.launcher = launcher; }

    private static RectF[] rects(int n) { RectF[] r = new RectF[n]; for (int i = 0; i < n; i++) r[i] = new RectF(); return r; }

    @Override boolean tap(float x, float y) {
        if (!panel) {
            if (modeBtn.contains(x, y)) { panel = true; return true; }
            return false;
        }
        Controls k = car.controls;
        for (int i = 0; i < ROAD_MODES; i++)
            if (modeR[i].contains(x, y)) { k.setting("Drive mode " + Car.MODE_NAMES[i], Car.F_DRIVE_MODE, Car.MODES[i]); return true; }
        for (int i = 0; i < steerR.length; i++)
            if (steerR[i].contains(x, y)) { k.setting("Steering " + Car.STEER_NAMES[i], Car.F_STEERING, Car.STEER[i]); return true; }
        for (int i = 0; i < 2; i++)
            if (ssR[i].contains(x, y)) { k.setting("Auto stop-start " + (i == 0 ? "on" : "off"), Car.F_STOP_START, i == 0 ? 1 : 0); return true; }
        for (int i = 0; i < presetR.length; i++)
            if (presetR[i].contains(x, y)) { espArmed = 0; k.expertPreset(i); return true; }
        if (expertBtn.contains(x, y)) { espArmed = 0; if (launcher != null) launcher.openExpert(); return true; }
        for (int i = 0; i < espR.length; i++)
            if (espR[i].contains(x, y)) {
                long now = System.currentTimeMillis();
                if (Car.ESP[i] == 2 && now - espArmed > ESP_CONFIRM_MS) { espArmed = now; return true; }   // first tap only arms it
                espArmed = 0;
                k.setting("Stability control " + Car.ESP_NAMES[i].toLowerCase(java.util.Locale.ROOT), Car.F_ESP_MODE, Car.ESP[i]);
                return true;
            }
        espArmed = 0;
        if (closeBtn.contains(x, y) || !panelBox.contains(x, y)) { panel = false; return true; }
        return true;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = 80, bot = Pal.CY1;
        // Right-hand drive: the speed dial sits on the driver's side (right).
        c.save(); c.translate(1410, 0);
        speed(c, d, top, bot);
        c.restore();
        c.save(); c.translate(-486, 0);
        split(c, d, top);
        float y2 = top + 352;
        fuel(c, d, y2, bot);
        battery(c, d, y2, bot);
        temps(c, d, top);
        tyres(c, d, y2, bot);
        boost(c, d, y2, bot);
        c.restore();
        if (panel) drivePanel(c, d);
    }

    private void drivePanel(Canvas c, Draw d) {
        float x0 = 40, y0 = 96, w = 1360, h = 512;
        panelBox.set(x0, y0, x0 + w, y0 + h);
        d.rect(c, x0, y0, w, h, 24, Pal.BG);
        d.card(c, x0, y0, w, h, "DRIVE SETTINGS", null, Pal.AMB);
        d.button(c, x0 + w - 200, y0 + 14, 176, 50, "Close", false, closeBtn);
        Controls k = car.controls;
        float lx = x0 + 30, bx = x0 + 30, bw = 206, gap = 15, bh = 66;
        d.text(c, lx, y0 + 108, "Drive mode", 17, Pal.DIM, Draw.MED, Draw.L);
        // Road modes here; SNOW, SAND and OFFROAD are on the Trail tab.
        for (int i = 0; i < ROAD_MODES; i++)
            choice(c, d, bx + i * (bw + gap), y0 + 122, bw, bh, Car.MODE_NAMES[i], car.driveMode == Car.MODES[i], modeR[i]);
        int cur = Car.modeIndex(car.driveMode);
        if (cur >= ROAD_MODES) d.text(c, bx + 3 * (bw + gap) + 10, y0 + 162, Car.MODE_NAMES[cur] + " is on (Trail tab)", 17, Pal.AMB2, Draw.MED, Draw.L);
        d.text(c, lx, y0 + 238, "Steering  " + (car.steering == null ? "(not reported)" : ""), 17, Pal.DIM, Draw.MED, Draw.L);
        for (int i = 0; i < Car.STEER.length; i++)
            choice(c, d, bx + i * (bw + gap), y0 + 252, bw, bh, Car.STEER_NAMES[i], car.steering != null && car.steering == Car.STEER[i], steerR[i]);
        d.text(c, lx, y0 + 368, "Auto stop-start  " + (car.stopStart == null ? "(not reported)" : ""), 17, Pal.DIM, Draw.MED, Draw.L);
        for (int i = 0; i < 2; i++)
            choice(c, d, bx + i * (bw + gap), y0 + 382, bw, bh, i == 0 ? "On" : "Off", car.stopStart != null && car.stopStart == (i == 0 ? 1 : 0), ssR[i]);
        float ex = x0 + 730, ebw = 196;
        // Expert Mode: the car's three presets. The Expert key and the car's own warning turn it on.
        d.text(c, ex, y0 + 108, "Expert Mode  " + (car.expertOn ? "on" : "off: press the Expert key on the console"), 17, car.expertOn ? Pal.AMB2 : Pal.DIM, Draw.MED, Draw.L);
        for (int i = 0; i < 3; i++) {
            float px = ex + i * (ebw + gap);
            choice(c, d, px, y0 + 122, ebw, 50, "Preset " + (i + 1), car.expertOn && car.expertSelect == i, presetR[i]);
            int[] p = car.expertPresets[i];
            if (car.expertRead) d.text(c, px + ebw / 2, y0 + 192, Car.expertDriveName(p[0]) + " · " + Car.steerName(p[1]) + " · " + Car.espName(p[2]), 13, Pal.DIM, Draw.MED, Draw.C);
        }
        d.text(c, ex, y0 + 238, "Stability control (ESP)  " + (!car.expertOn ? "(in Expert Mode)" : car.espMode == null ? "(not reported)" : ""), 17, Pal.DIM, Draw.MED, Draw.L);
        for (int i = 0; i < Car.ESP.length; i++)
            choice(c, d, ex + i * (ebw + gap), y0 + 252, ebw, bh, Car.ESP_NAMES[i], car.espMode != null && car.espMode == Car.ESP[i], espR[i]);
        boolean armed = espArmed != 0 && System.currentTimeMillis() - espArmed <= ESP_CONFIRM_MS;
        if (armed) d.text(c, ex, y0 + 350, "Tap All off again to switch ESP fully off", 17, Pal.WARN2, Draw.MED, Draw.L);
        else if (car.espMode != null && car.espMode == 2) d.text(c, ex, y0 + 350, "ESP is fully off", 17, Pal.RED, Draw.MED, Draw.L);
        d.button(c, ex, y0 + 382, 300, 56, "Edit presets in car", false, expertBtn);
        String line = !k.enabled() ? "Controls are off: turn them on on the Climate tab"
                : System.currentTimeMillis() - k.lastAt < 15000 ? k.last : "Tap to change. The car confirms within a few seconds.";
        int col = !k.enabled() ? Pal.DIM : System.currentTimeMillis() - k.lastAt >= 15000 ? Pal.DIM : k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB2 : Pal.RED;
        d.text(c, x0 + w - 30, y0 + h - 28, line, 17, col, Draw.MED, Draw.R);
    }

    private static void choice(Canvas c, Draw d, float x, float y, float w, float h, String name, boolean lit, RectF out) {
        d.rect(c, x, y, w, h, 18, lit ? Pal.AMB_FILL : Pal.CARD2);
        d.rectS(c, x, y, w, h, 18, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1f);
        d.text(c, x + w / 2, y + h / 2 + 7, name, 19, lit ? Pal.AMB2 : Pal.TEXT, Draw.MED, Draw.C);
        out.set(x, y, x + w, y + h);
    }

    private void speed(Canvas c, Draw d, float top, float bot) {
        d.card(c, 40, top, 470, bot - top, "SPEED", null, 0);
        float gx = 275, gy = 352, gr = 186;
        d.glow(c, gx, gy, 220, 220, Pal.GLOW, 0.6f);
        d.arc(c, gx, gy, gr, -135, 135, Pal.TRACK, 14);
        double rpm = car.rpm;
        float frac = Double.isNaN(rpm) ? 0 : (float) Math.max(0, Math.min(1, rpm / 7000.0));
        if (frac > 0.002f) d.arcGrad(c, gx, gy, gr, -135, -135 + 270 * frac, Pal.AMB_LO, Pal.AMB2, 14);
        for (int i = 0; i < 8; i++) {
            float a = -135 + 270 * i / 7f;
            int col = i >= 6 ? Pal.RED : Pal.FAINT;
            d.line(c, Draw.px(gx, gr - 22, a), Draw.py(gy, gr - 22, a), Draw.px(gx, gr - 34, a), Draw.py(gy, gr - 34, a), col, 3);
            if (i > 0 && i < 7)
                d.text(c, Draw.px(gx, gr - 54, a), Draw.py(gy, gr - 54, a) + 6, String.valueOf(i), 15, i >= 6 ? Pal.RED : Pal.DIM, Draw.MED, Draw.C);
        }
        if (!Double.isNaN(rpm)) {
            float ea = -135 + 270 * frac;
            float ex = Draw.px(gx, gr, ea), ey = Draw.py(gy, gr, ea);
            d.glow(c, ex, ey, 30, 30, Pal.AMB2, 0.9f);
            d.circle(c, ex, ey, 8, 0xFFFFFFFF);
        }
        double spd = car.speedOrGps();
        d.textFit(c, gx, gy + 22, Draw.f0(spd), 128, 330, Double.isNaN(spd) ? Pal.FAINT : Pal.TEXT, Draw.LIGHT, Draw.C);
        d.text(c, gx, gy + 58, "km/h", 20, Pal.DIM, Draw.MED, Draw.C, 2);
        d.rect(c, gx - 36, gy + 80, 72, 42, 12, Pal.AMB_FILL);
        d.rectS(c, gx - 36, gy + 80, 72, 42, 12, 0, Pal.AMB, 1);
        d.textFit(c, gx, gy + 109, car.gearLabel(), 22, 60, Pal.AMB2, Draw.MED, Draw.C);
        d.text(c, gx, gy + 160, Double.isNaN(rpm) ? "— rpm" : (Math.round(rpm / 10.0) * 10 + " rpm"), 18, Pal.DIM, Draw.MED, Draw.C);
        String mode = car.driveMode >= 0 ? car.modeName(car.driveMode) : "—";
        d.button(c, 64, bot - 92, 382, 48, "Drive mode: " + mode + "  ›", true, tmp);
        modeBtn.set(1410 + 64, bot - 92, 1410 + 446, bot - 44);
        d.text(c, 64, bot - 26, "Odometer " + Draw.grouped(car.odoKm) + " km", 15, Pal.FAINT, Draw.MED, Draw.L);
    }

    /** The AWD card from the coupling: front always driven, the rear clutched in 0-100 %. */
    private void couplingCard(Canvas c, Draw d, float top, double cp) {
        d.card(c, 526, top, 660, 336, "ALL-WHEEL DRIVE", "rear coupling, from the car", 0);
        d.carTop(c, 856, top + 182, 380, 154, 1.0, cp / 100, null);
        d.text(c, 1162, top + 128, "ON", 44, Pal.TEXT, Draw.REG, Draw.R);
        d.text(c, 1162, top + 152, "FRONT", 13, Pal.AMB, Draw.MED, Draw.R, 3);
        d.text(c, 550, top + 128, Math.round(cp) + "%", 44, cp > 0 ? Pal.TEXT : Pal.DIM, Draw.REG, Draw.L);
        d.text(c, 550, top + 152, "REAR", 13, Pal.BLUE, Draw.MED, Draw.L, 3);
        float bx = 550, by = top + 286, bw = 612;
        d.rect(c, bx, by, bw, 10, 5, Pal.TRACK);
        if (cp > 0) d.rect(c, bx, by, Math.max(10, (float) (bw * cp / 100)), 10, 5, Pal.BLUE);
        d.text(c, bx, by + 34, cp < 1 ? "front-wheel drive now" : "rear axle engaged", 15, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, bx + bw, by + 34, "of the coupling's full range", 15, Pal.DIM, Draw.MED, Draw.R);
    }

    private void split(Canvas c, Draw d, float top) {
        double fsh = car.frontShare();
        boolean known = !Double.isNaN(fsh);
        // Without the torque figures, the AWD coupling (decoded 2026-12-17) shows how hard the rear is driven.
        double cp = car.coupling;
        boolean cpl = !known && !Double.isNaN(cp);
        if (cpl) { couplingCard(c, d, top, cp); return; }
        d.card(c, 526, top, 660, 336, "POWER SPLIT", known ? "axle torque, 0 to 100 each" : "no torque reported", 0);
        d.carTop(c, 856, top + 182, 380, 154, known ? fsh / 100 : Double.NaN, known ? 1 - fsh / 100 : Double.NaN, null);
        String fs = known ? Math.round(fsh) + "%" : Draw.DASH, rs = known ? Math.round(100 - fsh) + "%" : Draw.DASH;
        d.text(c, 1162, top + 128, fs, 44, known ? Pal.TEXT : Pal.FAINT, Draw.REG, Draw.R);
        d.text(c, 1162, top + 152, "FRONT", 13, Pal.AMB, Draw.MED, Draw.R, 3);
        d.text(c, 550, top + 128, rs, 44, known ? Pal.TEXT : Pal.FAINT, Draw.REG, Draw.L);
        d.text(c, 550, top + 152, "REAR", 13, Pal.BLUE, Draw.MED, Draw.L, 3);
        float bx = 550, by = top + 286, bw = 612;
        d.rect(c, bx, by, bw, 10, 5, Pal.TRACK);
        if (known) {
            float rw = (float) (bw * (100 - fsh) / 100);
            if (rw > 0) d.rect(c, bx, by, Math.max(10, rw), 10, 5, Pal.BLUE);
            if (bw - rw - 3 > 0) d.rect(c, bx + rw + 3, by, Math.max(10, bw - rw - 3), 10, 5, Pal.AMB);
        }
        d.text(c, bx, by + 34, "rear " + Draw.f0(car.rearTq), 15, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, bx + bw, by + 34, "front " + Draw.f0(car.frontTq), 15, Pal.DIM, Draw.MED, Draw.R);
    }

    private void fuel(Canvas c, Draw d, float y2, float bot) {
        d.card(c, 526, y2, 322, bot - y2, "FUEL & RANGE", null, 0);
        String rk = Draw.f0(car.rangeKm);
        float w = d.text(c, 550, y2 + 130, rk, 64, Double.isNaN(car.rangeKm) ? Pal.FAINT : Pal.TEXT, Draw.LIGHT, Draw.L);
        d.text(c, 556 + w, y2 + 130, "km", 18, Pal.DIM, Draw.MED, Draw.L);
        double fp = car.fuelPct;
        boolean low = (car.fuelLow != null && car.fuelLow == 1) || (!Double.isNaN(fp) && fp < 12);
        // range worked out at a default consumption until this tank has taught it the car's own
        d.text(c, 824, y2 + 38, (car.rangeEst ? "est. · " : "") + (Double.isNaN(fp) ? Draw.DASH : Math.round(fp) + "%"), 16, low ? Pal.WARN2 : Pal.TEXT, Draw.MED, Draw.R);
        if (!Double.isNaN(car.fuelL)) d.text(c, 824, y2 + 130, Draw.f1(car.fuelL) + " L", 18, Pal.DIM, Draw.MED, Draw.R);
        d.bar(c, 550, y2 + 160, 274, 8, Double.isNaN(fp) ? Double.NaN : fp / 100, low ? Pal.WARN : Pal.GREEN);
    }

    private void battery(Canvas c, Draw d, float y2, float bot) {
        // The 12 V battery: this H6 is the 2.0T petrol, so there is no high-voltage charge to show.
        double v = car.slot[5];
        d.card(c, 864, y2, 322, bot - y2, "BATTERY", car.slotObd[5] ? "OBD" : car.slotMapped[5] ? null : "volts: see All data", 0);
        float w = d.text(c, 888, y2 + 130, Double.isNaN(v) ? Draw.DASH : Draw.f1(v), 64, Double.isNaN(v) ? Pal.FAINT : Pal.TEXT, Draw.LIGHT, Draw.L);
        d.text(c, 894 + w, y2 + 130, "V", 18, Pal.DIM, Draw.MED, Draw.L);
        // 11.8 V flat .. 14.8 V charging; under 12.2 with the engine off is low
        boolean lowV = !Double.isNaN(v) && v < 12.2;
        d.bar(c, 888, y2 + 160, 274, 8, Double.isNaN(v) ? Double.NaN : Math.max(0, Math.min(1, (v - 11.8) / 3.0)), lowV ? Pal.WARN : Pal.GREEN);
    }

    private void temps(Canvas c, Draw d, float top) {
        d.card(c, 1202, top, 678, 336, "TEMPERATURES", "warn: coolant <60 / ≥110 · intake ≥45", 0);
        String[] lab = {"Coolant", "Engine oil", "Intake air", "Gearbox"};
        int[] slotIx = {0, 1, 2, 3};
        double[] lo = {40, 40, -10, 20}, hi = {130, 150, 80, 140};
        double[] wlo = {60, Double.NaN, Double.NaN, Double.NaN}, whi = {110, 130, 45, 120};
        for (int i = 0; i < 4; i++) {
            float y = top + 100 + i * 60;
            double v = car.slot[slotIx[i]];
            boolean hot = !Double.isNaN(v) && v >= whi[i];
            boolean cold = !Double.isNaN(v) && !Double.isNaN(wlo[i]) && v < wlo[i];
            if (hot) d.rect(c, 1216, y - 34, 650, 54, 14, Pal.HOT_ROW);
            else if (cold) d.rect(c, 1216, y - 34, 650, 54, 14, Pal.WARN_ROW);
            float lw = d.text(c, 1228, y, lab[i], 19, Pal.TEXT, Draw.MED, Draw.L);
            if (car.slotObd[slotIx[i]]) d.text(c, 1228 + lw + 10, y - 1, "OBD", 11, Pal.DIM, Draw.MED, Draw.L, 2);
            if (Double.isNaN(v)) {
                boolean mapped = car.slotMapped[slotIx[i]];
                d.text(c, 1852, y, mapped ? Draw.DASH : "see All data", mapped ? 28 : 15, Pal.FAINT, Draw.MED, Draw.R);
            } else {
                d.text(c, 1852, y, Math.round(v) + "°", 28, hot ? Pal.RED : cold ? Pal.WARN2 : Pal.TEXT, Draw.REG, Draw.R);
            }
            float bx0 = 1410, bw0 = 330;
            int col = hot ? Pal.RED : cold ? Pal.WARN : Pal.GREEN;
            d.bar(c, bx0, y - 8, bw0, 8, Double.isNaN(v) ? Double.NaN : (v - lo[i]) / (hi[i] - lo[i]), col);
            double[] th = {wlo[i], whi[i]};
            for (double t : th) {
                if (Double.isNaN(t)) continue;
                float xx = (float) (bx0 + bw0 * (t - lo[i]) / (hi[i] - lo[i]));
                d.line(c, xx, y - 16, xx, y + 8, Draw.alpha(Pal.RED, 0.8f), 2);
            }
        }
    }

    private void tyres(Canvas c, Draw d, float y2, float bot) {
        d.card(c, 1202, y2, 420, bot - y2, "TYRES", "bar · °C", 0);
        String[] k = {"FL", "FR", "RL", "RR"};
        for (int i = 0; i < 4; i++) {
            float x = 1222 + (i % 2) * 196, y = y2 + 56 + (i / 2) * 68;
            double p = car.tyreBar[i];
            boolean warn = !Double.isNaN(p) && (p < 1.8 || p > 3.2);
            d.rect(c, x, y, 184, 60, 14, warn ? Pal.WARN_ROW : Pal.CARD2);
            d.rectS(c, x, y, 184, 60, 14, 0, warn ? Pal.WARN : Pal.EDGE, 1);
            d.text(c, x + 16, y + 37, k[i], 13, Pal.DIM, Draw.MED, Draw.L, 2);
            d.text(c, x + 118, y + 41, car.tyreText(i), 28, Double.isNaN(p) ? (car.tyreRaw(i) ? Pal.DIM : Pal.FAINT) : warn ? Pal.WARN2 : Pal.TEXT, Draw.REG, Draw.R);
            d.text(c, x + 170, y + 38, Double.isNaN(car.tyreC[i]) ? "" : Math.round(car.tyreC[i]) + "°", 15, Pal.DIM, Draw.MED, Draw.R);
        }
    }

    private void boost(Canvas c, Draw d, float y2, float bot) {
        double b = car.slot[4];
        d.card(c, 1638, y2, 242, bot - y2, "BOOST", car.slotObd[4] ? "OBD" : car.slotMapped[4] ? null : "see All data", 0);
        float gx = 1759, gy = y2 + 176, gr = 86;
        d.arc(c, gx, gy, gr, -90, 90, Pal.TRACK, 12);
        if (!Double.isNaN(b)) {
            float f = (float) Math.max(0, Math.min(1, b / 1.6));
            if (f > 0.005f) d.arc(c, gx, gy, gr, -90, -90 + 180 * f, Pal.AMB, 12);
            d.text(c, gx, gy - 18, Draw.f1(b), 40, Pal.TEXT, Draw.REG, Draw.C);
        } else {
            d.text(c, gx, gy - 18, Draw.DASH, 40, Pal.FAINT, Draw.REG, Draw.C);
        }
        d.text(c, gx, gy + 6, Double.isNaN(car.boostTgtBar) ? "bar" : "bar · target " + Draw.f1(car.boostTgtBar), 14, Pal.DIM, Draw.MED, Draw.C);
    }
}
