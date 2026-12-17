package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * "Climate": live climate state, and with Controls on, the same tiles change the car:
 * tap a toggle, a fan bar, a seat level, or - / + on a temperature. Every change is read
 * back from the car and the result shows above the buttons (see Controls).
 * With Controls off, tapping a seat panel asks which side is the driver's, as before.
 */
final class ClimatePage extends Page {
    private final Car car;
    private final Launcher launcher;
    private final RectF openBtn = new RectF(), ctlBtn = new RectF();
    private final Runnable askSides;
    static final RectF LEFT_ZONE = new RectF(40, 80, 460, 624), RIGHT_ZONE = new RectF(1460, 80, 1880, 624);
    static final float TOP = 80, BOT = 624;

    // Hit areas, filled in by draw() (design units).
    private final RectF[] pills = new RectF[8];
    private final RectF[] fanBars = new RectF[7];
    private final RectF airBtn = new RectF();
    // [0] right (driver) panel, [1] left (passenger) panel
    private final RectF[] minus = { new RectF(), new RectF() }, plus = { new RectF(), new RectF() };
    private final RectF[][] heatSeg = new RectF[2][3], ventSeg = new RectF[2][3];

    static final String[] PILL_NAMES = {"Power", "A/C", "Auto", "Recirculate", "Dual zone", "Front defrost", "Rear defrost", "Wheel heat"};
    static final int[] PILL_ACTIONS = {Car.H_POWER, Car.H_AC, Car.H_AUTO, Car.H_RECIRC, Car.H_DUAL, Car.H_FRONT_DEF, Car.H_REAR_DEF, -1};

    ClimatePage(Car car, Launcher launcher, Runnable askSides) {
        super("Climate"); this.car = car; this.launcher = launcher; this.askSides = askSides;
        for (int i = 0; i < pills.length; i++) pills[i] = new RectF();
        for (int i = 0; i < fanBars.length; i++) fanBars[i] = new RectF();
        for (int s = 0; s < 2; s++) for (int i = 0; i < 3; i++) { heatSeg[s][i] = new RectF(); ventSeg[s][i] = new RectF(); }
    }

    private boolean on() { return car != null && car.controls.enabled(); }

    @Override boolean tap(float x, float y) {
        if (openBtn.contains(x, y)) { launcher.openClimate(); return true; }
        if (car != null && ctlBtn.contains(x, y)) { car.controls.setEnabled(!car.controls.enabled()); return true; }
        if (on() && control(x, y)) return true;
        // Tap a seat panel to say which side the car calls "driver" (asked only while parked).
        // With controls on, only the panel's title row asks, so the controls below it stay free.
        if (askSides != null && (LEFT_ZONE.contains(x, y) || RIGHT_ZONE.contains(x, y))
                && (!on() || y < TOP + 64)) { askSides.run(); return true; }
        return false;
    }

    private boolean control(float x, float y) {
        Controls k = car.controls;
        for (int i = 0; i < pills.length; i++) {
            if (!pills[i].contains(x, y)) continue;
            if (i == 7 && !car.wheelHeatFitted) continue;
            Integer v = pillValue(i);
            boolean to = v == null || v == 0;
            if (PILL_ACTIONS[i] >= 0) k.toggle(PILL_NAMES[i], PILL_ACTIONS[i], to);
            else k.setting("Wheel heat " + (to ? "on" : "off"), Car.F_WHEEL_HEAT, to ? 1 : 0);
            return true;
        }
        for (int i = 0; i < fanBars.length; i++) {
            if (fanBars[i].contains(x, y)) { k.fan("Fan speed " + (i + 1), i + 1); return true; }
        }
        if (airBtn.contains(x, y)) {
            int cur = car.airflow;
            int next = cur < 0 || cur >= Controls.AIRFLOW_MAX ? 0 : cur + 1;
            k.value("Air to " + Car.airflowText(next), Car.H_AIRFLOW, next);
            return true;
        }
        boolean sw = car.climateSidesSwapped();
        for (int s = 0; s < 2; s++) {
            boolean driverPanel = s == 0;
            // which of the car's zones this panel shows (the driver may have swapped them)
            boolean carDriver = driverPanel != sw;
            String who = driverPanel ? "Driver" : "Passenger";
            if (minus[s].contains(x, y) || plus[s].contains(x, y)) {
                // Half a degree from what the car reads now; nothing is sent if that isn't known.
                double cur = carDriver ? car.tDriver : car.tPass;
                if (Double.isNaN(cur)) return true;
                int next = (int) Math.round(cur * 2) * 5 + (plus[s].contains(x, y) ? 5 : -5);
                if (next < Controls.TEMP_MIN || next > Controls.TEMP_MAX) return true;
                k.temp(who + " temperature " + String.format(java.util.Locale.US, "%.1f", next / 10.0) + " °C",
                        carDriver ? Car.H_T_DRIVER : Car.H_T_PASS, next);
                return true;
            }
            for (int i = 0; i < 3; i++) {
                boolean heat = heatSeg[s][i].contains(x, y), vent = car.ventFitted && ventSeg[s][i].contains(x, y);
                if (!heat && !vent) continue;
                Integer cur = heat ? (carDriver ? car.seatHeatD : car.seatHeatP) : (carDriver ? car.seatVentD : car.seatVentP);
                int lvl = cur != null && cur == i + 1 ? 0 : i + 1;   // tapping the current level turns it off
                int fn = heat ? (carDriver ? Car.F_SEAT_HEAT_D : Car.F_SEAT_HEAT_P) : (carDriver ? Car.F_SEAT_VENT_D : Car.F_SEAT_VENT_P);
                k.setting(who + " seat " + (heat ? "heat " : "ventilation ") + (lvl == 0 ? "off" : "level " + lvl), fn, lvl);
                return true;
            }
        }
        return false;
    }

    private Integer pillValue(int i) {
        switch (i) {
            case 0: return car.hvacPower; case 1: return car.ac; case 2: return car.auto; case 3: return car.recirc;
            case 4: return car.dual; case 5: return car.frontDef; case 6: return car.rearDef; default: return car.wheelHeat;
        }
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = TOP, bot = BOT;
        boolean ctl = car.controls.enabled();
        // Right-hand drive: the driver's panel is on the right. If the car's "driver" zone turned
        // out to be the left seat on this unit, the driver swapped them on this page.
        boolean sw = car.climateSidesSwapped();
        zone(c, d, 0, 1460, top, bot, "DRIVER", sw ? car.tPass : car.tDriver, sw ? car.seatHeatP : car.seatHeatD, sw ? car.seatVentP : car.seatVentD, ctl, car.ventFitted);
        zone(c, d, 1, 40, top, bot, "PASSENGER", sw ? car.tDriver : car.tPass, sw ? car.seatHeatD : car.seatHeatP, sw ? car.seatVentD : car.seatVentP, ctl, car.ventFitted);

        // centre card
        d.card(c, 476, top, 968, bot - top, "CLIMATE", car.hvacPower == null ? "not reported" : car.hvacPower == 1 ? "on" : "off", 0);
        // Wheel heat only when the car has it (this H6 doesn't).
        int n = car.wheelHeatFitted ? 8 : 7;
        for (int i = 0; i < 8; i++) {
            if (i >= n) { pills[i].setEmpty(); continue; }
            float x = 500 + (i % 4) * 232, y = top + 60 + (i / 4) * 80;
            pill(c, d, x, y, 220, 66, PILL_NAMES[i], pillValue(i), ctl, pills[i]);
        }
        // fan
        float fy = top + 250;
        d.text(c, 500, fy + 28, "Fan", 19, Pal.TEXT, Draw.MED, Draw.L);
        double fan = car.fan;
        d.text(c, 1420, fy + 28, Double.isNaN(fan) ? Draw.DASH : (fan <= 0 ? "off" : "speed " + Math.round(fan)), 19,
                Double.isNaN(fan) ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        for (int i = 0; i < 7; i++) {
            float bx = 640 + i * 90, bh = 14 + i * 5;
            boolean lit = !Double.isNaN(fan) && fan >= i + 1;
            d.rect(c, bx, fy + 34 - bh, 74, bh, 5, lit ? Pal.AMB : Pal.TRACK);
            fanBars[i].set(bx - 8, fy - 30, bx + 82, fy + 52);
        }
        // temps and air direction
        float ty = top + 340;
        d.line(c, 500, ty - 20, 1420, ty - 20, Pal.EDGE, 1);
        mini(c, d, 500, ty, "Outside", Draw.f0(car.outsideC), "°C");
        // This H6 sends no cabin temperature to the head unit (2026-12-17); say so rather than show a dash.
        mini(c, d, 800, ty, "Inside", Double.isNaN(car.cabinC) ? "not sent" : Draw.f1(car.cabinC), Double.isNaN(car.cabinC) ? "" : "°C");
        // Where the air goes means nothing while the fan is off, so it's only shown with the fan running (or unknown).
        String air = !Double.isNaN(fan) && fan <= 0 ? null : Car.airflowText(car.airflow < 0 ? null : car.airflow);
        mini(c, d, 1100, ty, ctl ? "Air direction (tap)" : "Air direction", air == null ? Draw.DASH : air, "");
        airBtn.set(1090, ty - 20, 1430, ty + 70);
        if (ctl) d.rectS(c, 1090, ty - 14, 330, 84, 14, 0, Pal.EDGE, 1);

        // last control result
        Controls k = car.controls;
        if (k.lastAt != 0 && System.currentTimeMillis() - k.lastAt < 15000) {
            int col = k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB2 : Pal.RED;
            d.text(c, 960, bot - 98, k.last, 17, col, Draw.MED, Draw.C);
        }
        d.button(c, 500, bot - 80, 448, 60, "Open climate controls", false, openBtn);
        d.button(c, 972, bot - 80, 448, 60, ctl ? "Controls ON  (tap to turn off)" : "Controls OFF  (tap to turn on)", ctl, ctlBtn);
    }

    private void zone(Canvas c, Draw d, int s, float x, float top, float bot, String title, double t, Integer heat, Integer vent, boolean ctl, boolean ventFitted) {
        d.card(c, x, top, 420, bot - top, title, null, 0);
        float cx = x + 210;
        d.glow(c, cx, top + 200, 170, 140, Pal.GLOW, Double.isNaN(t) ? 0.2f : 0.55f);
        String v = Double.isNaN(t) ? Draw.DASH : String.format(java.util.Locale.US, "%.1f", t);
        float w = d.text(c, cx, top + 232, v, 120, Double.isNaN(t) ? Pal.FAINT : Pal.TEXT, Draw.LIGHT, Draw.C);
        if (!Double.isNaN(t)) d.text(c, cx + w / 2 + 6, top + 170, "°C", 22, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, cx, top + 272, "set temperature", 15, Pal.DIM, Draw.MED, Draw.C, 1);
        if (ctl) {
            stepBtn(c, d, x + 16, top + 284, "−", minus[s]);
            stepBtn(c, d, x + 420 - 16 - 84, top + 284, "+", plus[s]);
        } else { minus[s].setEmpty(); plus[s].setEmpty(); }
        levels(c, d, x + 24, top + 380, "Seat heat", heat, Pal.WARN, heatSeg[s]);
        // Seat ventilation only when the car has it (this H6 doesn't).
        if (ventFitted) levels(c, d, x + 24, top + 460, "Seat ventilation", vent, Pal.BLUE, ventSeg[s]);
        else for (RectF r : ventSeg[s]) r.setEmpty();
    }

    private static void stepBtn(Canvas c, Draw d, float x, float y, String label, RectF out) {
        d.rect(c, x, y - 48, 84, 64, 20, Pal.CARD2);
        d.rectS(c, x, y - 48, 84, 64, 20, 0, Pal.EDGE, 1);
        d.text(c, x + 42, y - 4, label, 40, Pal.TEXT, Draw.MED, Draw.C);
        out.set(x - 8, y - 56, x + 92, y + 24);
    }

    private void levels(Canvas c, Draw d, float x, float y, String label, Integer lvl, int col, RectF[] segs) {
        d.text(c, x, y, label, 17, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, x + 372, y, lvl == null ? Draw.DASH : lvl == 0 ? "off" : "level " + lvl, 17,
                lvl == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        for (int i = 0; i < 3; i++) {
            boolean lit = lvl != null && lvl >= i + 1;
            d.rect(c, x + i * 126, y + 18, 120, 12, 6, lit ? col : Pal.TRACK);
            segs[i].set(x + i * 126, y - 24, x + i * 126 + 120, y + 52);
        }
    }

    private static void pill(Canvas c, Draw d, float x, float y, float w, float h, String name, Integer v, boolean ctl, RectF out) {
        boolean lit = v != null && v != 0;
        d.rect(c, x, y, w, h, 18, lit ? Pal.AMB_FILL : Pal.CARD2);
        d.rectS(c, x, y, w, h, 18, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1f);
        d.circle(c, x + 24, y + h / 2, 6, v == null ? Pal.FAINT : lit ? Pal.AMB2 : Pal.TRACK);
        d.text(c, x + 40, y + h / 2 + 7, name, 18, lit ? Pal.AMB2 : v == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.L);
        if (!ctl) d.text(c, x + w - 14, y + h - 10, v == null ? "—" : lit ? "ON" : "OFF", 12, lit ? Pal.AMB : Pal.DIM, Draw.MED, Draw.R, 2);
        out.set(x, y, x + w, y + h);
    }

    private void mini(Canvas c, Draw d, float x, float y, String label, String v, String unit) {
        d.text(c, x, y + 6, label, 16, Pal.DIM, Draw.MED, Draw.L);
        float w = d.text(c, x, y + 56, v, Draw.DASH.equals(v) || v.length() < 6 ? 40 : 26, Draw.DASH.equals(v) ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.L);
        if (!unit.isEmpty() && !Draw.DASH.equals(v)) d.text(c, x + w + 6, y + 56, unit, 16, Pal.DIM, Draw.MED, Draw.L);
    }
}
