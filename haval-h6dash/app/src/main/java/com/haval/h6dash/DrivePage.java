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
    private final RectF expertBtn = new RectF(), expertChip = new RectF();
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
            if (modeBtn.contains(x, y) || expertChip.contains(x, y)) { panel = true; return true; }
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

    // Concept B board layout (2026-12-17): temperatures and tyres | power split and fuel | speed on the
    // driver's side (right-hand drive). Flat cards, silver bars, red only for what matters.
    @Override void draw(Canvas c, Draw d, Car car) {
        temps(c, d, 32, 80, 658, 196);
        tyres(c, d, 32, 296, 658, 316);
        split(c, d, 710, 80, 656, 222);
        fuel(c, d, 710, 322, 656, 290);
        speed(c, d, 1388, 80, 500, 532);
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
        // Expert Mode: the car's three presets. The car's own Expert mode screen (with its warning) turns it on.
        d.text(c, ex, y0 + 108, "Expert Mode  " + (car.expertOn ? "on" : "off: a preset or ESP choice switches it on"), 17, car.expertOn ? Pal.AMB2 : Pal.DIM, Draw.MED, Draw.L);
        for (int i = 0; i < 3; i++) {
            float px = ex + i * (ebw + gap);
            choice(c, d, px, y0 + 122, ebw, 50, "Preset " + (i + 1), car.expertOn && car.expertSelect == i, presetR[i]);
            int[] p = car.expertPresets[i];
            if (car.expertRead) d.text(c, px + ebw / 2, y0 + 192, Car.expertDriveName(p[0]) + " · " + Car.steerName(p[1]) + " · " + Car.espName(p[2]), 13, Pal.DIM, Draw.MED, Draw.C);
        }
        d.text(c, ex, y0 + 238, "Stability control (ESP)  " + (car.espMode == null ? "(not reported)" : ""), 17, Pal.DIM, Draw.MED, Draw.L);
        for (int i = 0; i < Car.ESP.length; i++)
            choice(c, d, ex + i * (ebw + gap), y0 + 252, ebw, bh, Car.ESP_NAMES[i], car.espMode != null && car.espMode == Car.ESP[i], espR[i]);
        boolean armed = espArmed != 0 && System.currentTimeMillis() - espArmed <= ESP_CONFIRM_MS;
        if (armed) d.text(c, ex, y0 + 350, "Tap All off again to switch ESP fully off", 17, Pal.WARN2, Draw.MED, Draw.L);
        else if (car.espMode != null && car.espMode == 2) d.text(c, ex, y0 + 350, "ESP is fully off", 17, Pal.RED, Draw.MED, Draw.L);
        d.button(c, ex, y0 + 382, 300, 56, "Expert mode in car", false, expertBtn);
        String line = !k.enabled() ? "Controls are switched off on Data > Test bench"
                : System.currentTimeMillis() - k.lastAt < 15000 ? k.last : "Tap to change. The car confirms within a few seconds.";
        int col = !k.enabled() ? Pal.DIM : System.currentTimeMillis() - k.lastAt >= 15000 ? Pal.DIM : k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB2 : Pal.RED;
        d.text(c, x0 + w - 30, y0 + h - 28, line, 17, col, Draw.MED, Draw.R);
    }

    private static void choice(Canvas c, Draw d, float x, float y, float w, float h, String name, boolean lit, RectF out) {
        d.rect(c, x, y, w, h, 18, lit ? Pal.AMB_FILL : Pal.CARD2);
        d.rectS(c, x, y, w, h, 18, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1f);
        d.textFit(c, x + w / 2, y + h / 2 + 8, name, 22, w - 16, lit ? Pal.AMB2 : Pal.TEXT, Draw.MED, Draw.C);
        out.set(x - 4, y - 4, x + w + 4, y + h + 4);
    }

    /** An outlined pill, red-edged when lit (the boards' chips). Returns its width. */
    static float pill(Canvas c, Draw d, float x, float y, String label, boolean lit) {
        float w = 36 + d.width(label, 19, Draw.MED), h = 42;
        d.rect(c, x, y, w, h, h / 2, lit ? Pal.AMB_FILL : Pal.CARD);
        d.rectS(c, x, y, w, h, h / 2, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1.2f);
        d.text(c, x + w / 2, y + 28, label, 19, Pal.TEXT, Draw.MED, Draw.C);
        return w;
    }

    /** A card's right-hand caption in the boards' small capitals. */
    static void caps(Canvas c, Draw d, float xr, float y, String s, int col) {
        d.caps(c, xr, y + 2, s.toUpperCase(java.util.Locale.ROOT), col);   // fits after the card's title
    }

    /** Big condensed number with a small unit after it; returns the right edge. */
    static float numUnit(Canvas c, Draw d, float x, float y, String n, float size, String unit, float usize, int col) {
        float w = d.text(c, x, y, n, size, col, Draw.COND, Draw.L);
        if (unit == null) return x + w;
        return x + w + 6 + d.text(c, x + w + 6, y, unit, usize, Pal.DIM, Draw.COND, Draw.L);
    }

    private void temps(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "TEMPERATURES", null, 0);
        caps(c, d, x + w - 24, y + 38, "°C", Pal.DIM);
        String[] lab = {"Coolant", "Oil", "Gearbox", "Intake air"};
        int[] slotIx = {0, 1, 3, 2};
        double[] lo = {40, 40, 20, -10}, hi = {130, 150, 140, 80};
        double[] wlo = {60, Double.NaN, Double.NaN, Double.NaN}, whi = {110, 130, 120, 45};
        float cw = (w - 48 - 32) / 2;
        for (int i = 0; i < 4; i++) {
            float cx = x + 24 + (i % 2) * (cw + 32), ly = y + 82 + (i / 2) * 62;
            double v = car.slot[slotIx[i]];
            boolean hot = !Double.isNaN(v) && v >= whi[i];
            boolean cold = !Double.isNaN(v) && !Double.isNaN(wlo[i]) && v < wlo[i];
            float lw = d.text(c, cx, ly, lab[i], 18, Pal.SILVER, Draw.MED, Draw.L);
            if (car.slotObd[slotIx[i]]) d.text(c, cx + lw + 8, ly - 1, "OBD", 11, Pal.DIM, Draw.MED, Draw.L, 2);
            if (Double.isNaN(v)) {
                boolean mapped = car.slotMapped[slotIx[i]];
                d.text(c, cx + cw, ly + 2, mapped ? Draw.DASH : "see All data", mapped ? 30 : 15, Pal.FAINT, mapped ? Draw.COND : Draw.MED, Draw.R);
            } else {
                d.text(c, cx + cw, ly + 4, String.valueOf(Math.round(v)), 34, hot ? Pal.RED : cold ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.R);
            }
            d.bar(c, cx, ly + 18, cw, 6, Double.isNaN(v) ? Double.NaN : (v - lo[i]) / (hi[i] - lo[i]), hot ? Pal.RED : cold ? Pal.WARN : Pal.BLUE);
            // the warning limits as small marks on the bar (coolant < 60 / >= 110, oil >= 130, gearbox >= 120, intake >= 45)
            for (double th : new double[]{wlo[i], whi[i]}) {
                if (Double.isNaN(th)) continue;
                float tx = (float) (cx + cw * (th - lo[i]) / (hi[i] - lo[i]));
                d.line(c, tx, ly + 13, tx, ly + 29, Draw.alpha(Pal.RED, 0.7f), 2);
            }
        }
    }

    private void tyres(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "TYRES", null, 0);
        String alert = null;
        boolean fast = false;
        try { TyreWatch tw = TyreWatch.get(car.context()); alert = tw.worst(); fast = tw.anyFast(); } catch (Throwable ignore) {}
        if (alert != null) caps(c, d, x + w - 24, y + 38, "WATCH: " + alert, fast ? Pal.RED : Pal.WARN2);
        else caps(c, d, x + w - 24, y + 38, "WATCH: ALL HOLDING", Pal.GREEN);
        // top-down outline, nose up: FL top left (right-hand drive or not, the wheels are where they are)
        float cx = x + w / 2, cy = y + 40 + (h - 40) / 2, cw = 54, ch = 124;
        d.rectS(c, cx - cw / 2, cy - ch / 2, cw, ch, 24, 0, Pal.BLUE, 2.5f);
        for (int i = 0; i < 4; i++) {
            float wx = (i % 2 == 0) ? cx - cw / 2 - 6 : cx + cw / 2 - 4, wy = (i / 2 == 0) ? cy - ch / 2 + 16 : cy + ch / 2 - 42;
            d.rect(c, wx, wy, 10, 26, 3, Pal.BLUE);
        }
        for (int i = 0; i < 4; i++) {
            boolean left = i % 2 == 0;
            float ty = (i / 2 == 0) ? cy - ch / 2 + 6 : cy + ch / 2 + 22;
            double p = car.tyreBar[i];
            boolean warn = !Double.isNaN(p) && (p < 1.8 || p > 3.2);
            String n = car.tyreText(i);
            String unit = (car.tyreRaw(i) ? "raw" : "bar") + (Double.isNaN(car.tyreC[i]) ? "" : " · " + Math.round(car.tyreC[i]) + "°");
            float nw = d.width(n, 44, Draw.COND), uw = d.width(unit, 18, Draw.MED), tw = nw + 8 + uw;
            float tx = left ? cx - cw / 2 - 40 - tw : cx + cw / 2 + 40;
            int col = Double.isNaN(p) ? (car.tyreRaw(i) ? Pal.DIM : Pal.FAINT) : warn ? Pal.WARN2 : Pal.TEXT;
            d.text(c, tx, ty, n, 44, col, Draw.COND, Draw.L);
            d.text(c, tx + nw + 8, ty, unit, 18, Pal.DIM, Draw.MED, Draw.L);
        }
    }

    private void split(Canvas c, Draw d, float x, float y, float w, float h) {
        double fsh = car.frontShare();
        boolean known = !Double.isNaN(fsh);
        // No torque figures on this car: the AWD coupling (decoded 2026-12-17) shows how hard the rear is driven.
        double cp = car.coupling;
        boolean cpl = !known && !Double.isNaN(cp);
        d.card(c, x, y, w, h, known ? "POWER SPLIT" : "ALL-WHEEL DRIVE", null, 0);
        caps(c, d, x + w - 24, y + 38, known ? "AXLE TORQUE %" : cpl ? "REAR COUPLING" : "NOT REPORTED", Pal.DIM);
        double ff = known ? fsh / 100 : cpl ? 1 : Double.NaN, rf = known ? 1 - fsh / 100 : cpl ? cp / 100 : Double.NaN;
        String fv = known ? String.valueOf(Math.round(fsh)) : cpl ? "ON" : Draw.DASH;
        String rv = known ? String.valueOf(Math.round(100 - fsh)) : cpl ? Math.round(cp) + "%" : Draw.DASH;
        float bx = x + 110, bw = w - 110 - 104;
        String[] lab = {"Front", "Rear"};
        double[] f = {ff, rf};
        String[] v = {fv, rv};
        for (int i = 0; i < 2; i++) {
            float ry = y + 84 + i * 48;
            d.text(c, x + 24, ry, lab[i], 19, Pal.SILVER, Draw.MED, Draw.L);
            d.bar(c, bx, ry - 13, bw, 13, f[i], i == 0 ? Pal.BLUE : Pal.AMB);
            d.text(c, x + w - 24, ry + 4, v[i], 34, Double.isNaN(f[i]) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        }
        // what the driveline is doing, as the boards' chips
        float px = x + 24, py = y + h - 50;
        boolean rearOn = known ? fsh < 99 : cpl && cp >= 1;
        px += pill(c, d, px, py, known || cpl ? (rearOn ? "Rear axle engaged" : "Front-wheel drive") : "Drive split unknown", false) + 10;
        double[] spin = car.wheelSpin();
        String[] wn = {"FL", "FR", "RL", "RR"};
        int worst = -1;
        for (int i = 0; i < 4; i++) if (spin[i] > 0 && (worst < 0 || spin[i] > spin[worst])) worst = i;
        boolean wheels = !Double.isNaN(car.wheelKmh[0]);
        if (worst >= 0) pill(c, d, px, py, "Wheel spin " + wn[worst] + " +" + Math.round(spin[worst]), true);
        else if (wheels) pill(c, d, px, py, "No wheel spin", false);
    }

    private void fuel(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "FUEL & RANGE", null, 0);
        double fp = car.fuelPct;
        boolean low = (car.fuelLow != null && car.fuelLow == 1) || (!Double.isNaN(fp) && fp < 12);
        String sub = !Double.isNaN(car.per100Used) ? Draw.f1(car.per100Used) + " L/100 THIS TANK"
                : car.rangeEst ? "RANGE ESTIMATED" : null;
        if (sub != null) caps(c, d, x + w - 24, y + 38, sub, Pal.DIM);
        float nx = numUnit(c, d, x + 24, y + 128, Draw.f0(car.rangeKm), 78, "km", 26, Double.isNaN(car.rangeKm) ? Pal.FAINT : Pal.TEXT);
        if (!Double.isNaN(car.fuelL)) numUnit(c, d, nx + 34, y + 128, Draw.f0(car.fuelL), 50, "L", 24, Pal.TEXT);
        d.bar(c, x + 24, y + 160, w - 48, 10, Double.isNaN(fp) ? Double.NaN : fp / 100, low ? Pal.WARN : Pal.BLUE);
        d.text(c, x + 24, y + 200, Double.isNaN(fp) ? "" : Math.round(fp) + "% in the tank" + (low ? " · low" : ""), 17, low ? Pal.WARN2 : Pal.DIM, Draw.MED, Draw.L);
        // The 12 V battery (this H6 is the 2.0T petrol: no high-voltage pack) and the odometer, as the board's footer.
        double v = car.slot[5];
        boolean lowV = !Double.isNaN(v) && v < 12.2;
        float fy = y + h - 30, fx = x + 24;
        fx += d.text(c, fx, fy, "Battery ", 19, Pal.SILVER, Draw.MED, Draw.L);
        String bv = Double.isNaN(v) ? (car.slotMapped[5] || car.slotObd[5] ? Draw.DASH : "see All data") : Draw.f1(v) + " V";
        d.text(c, fx, fy + 1, bv, Double.isNaN(v) && !car.slotMapped[5] ? 16 : 26, lowV ? Pal.WARN2 : Double.isNaN(v) ? Pal.FAINT : Pal.TEXT, Double.isNaN(v) && !car.slotMapped[5] ? Draw.MED : Draw.COND, Draw.L);
        // (no odometer: the driver doesn't want it shown, 2026-12-19; trips and the logbook still use it)
    }

    private void speed(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SPEED", null, 0);
        // The drive mode in red capitals, as on the board; tapping it opens the drive settings.
        String mode = car.driveMode >= 0 ? car.modeName(car.driveMode) : "Drive settings";
        String ms = mode.toUpperCase(java.util.Locale.ROOT) + "  ›";
        float mw = d.width(ms, 14, Draw.MED) + ms.length() * 2.5f;
        caps(c, d, x + w - 24, y + 38, ms, Pal.AMB);
        modeBtn.set(x + w - 24 - mw - 24, y, x + w, y + 70);
        // Expert Mode, in sight (user, 2026-12-17): on / off and the preset; tap for the presets and ESP
        String ex = car.expertOn ? (car.expertSelect >= 0 ? "EXPERT · PRESET " + (car.expertSelect + 1) : "EXPERT ON") : "EXPERT";
        float ew = d.width(ex, 14, Draw.MED) + ex.length() * 2.5f + 36, ey = y + 60;
        d.rect(c, x + 24, ey, ew, 40, 20, car.expertOn ? Pal.AMB_FILL : Pal.CARD2);
        if (car.expertOn) d.rectS(c, x + 24, ey, ew, 40, 20, 0, Pal.AMB, 1.5f);
        d.text(c, x + 24 + ew / 2, ey + 26, ex, 14, car.expertOn ? Pal.TEXT : Pal.SILVER, Draw.MED, Draw.C, 2.5f);
        expertChip.set(x + 14, ey - 10, x + 34 + ew, ey + 50);
        float gx = x + w / 2, gy = y + 244, gr = 148;
        d.arc(c, gx, gy, gr, -135, 135, Pal.TRACK, 14);
        d.ring(c, gx, gy, gr - 32, Pal.EDGE, 2);
        double spd = car.speedOrGps();
        float frac = Double.isNaN(spd) ? 0 : (float) Math.max(0, Math.min(1, spd / 200.0));
        if (frac > 0.003f) d.arc(c, gx, gy, gr, -135, -135 + 270 * frac, Pal.AMB, 14);
        d.snap = true;   // speed and rpm as read, no glide
        d.textFit(c, gx, gy + 40, Draw.f0(spd), 120, 220, Double.isNaN(spd) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.C);
        d.snap = false;
        d.text(c, gx, gy + 72, "km/h", 18, Pal.SILVER, Draw.MED, Draw.C);
        // gear, rpm, boost along the bottom
        double rpm = car.rpm, b = car.slot[4];
        String[] lab = {"GEAR", "RPM", "BOOST"};
        String[] val = {car.gearLabel(), Double.isNaN(rpm) ? Draw.DASH : String.valueOf(Math.round(rpm / 10.0) * 10), Double.isNaN(b) ? Draw.DASH : Draw.f1(b)};
        // under the boost: its target (OBD), its source, or where to find it
        String bNote = !Double.isNaN(car.boostTgtBar) ? "target " + Draw.f1(car.boostTgtBar) : car.slotObd[4] ? "OBD" : !car.slotMapped[4] ? "see All data" : null;
        if (bNote != null) d.text(c, x + 24 + (w - 48) * 5 / 6, y + h - 14, bNote, 13, Pal.DIM, Draw.MED, Draw.C);
        float colW = (w - 48) / 3;
        for (int i = 0; i < 3; i++) {
            float cx = x + 24 + colW * i + colW / 2;
            d.text(c, cx, y + h - 96, lab[i], 14, Pal.DIM, Draw.MED, Draw.C, 2.5f);
            float vw = d.width(val[i], 44, Draw.COND), uw = i == 2 && !Double.isNaN(b) ? 6 + d.width("bar", 20, Draw.COND) : 0;
            float vx = cx - (vw + uw) / 2;
            d.snap = i == 1;
            d.textFit(c, vx, y + h - 40, val[i], 44, colW - 10, val[i].equals(Draw.DASH) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
            d.snap = false;
            if (uw > 0) d.text(c, vx + vw + 6, y + h - 40, "bar", 20, Pal.DIM, Draw.COND, Draw.L);
        }
    }
}
