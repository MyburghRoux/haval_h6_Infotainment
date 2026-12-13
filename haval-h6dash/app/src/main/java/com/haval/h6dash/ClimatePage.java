package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * "Climate": live climate state (read-only). Changes go through the car's own
 * climate screen, which the big button opens.
 */
final class ClimatePage extends Page {
    private final Car car;
    private final Launcher launcher;
    private final RectF openBtn = new RectF();
    private final Runnable askSides;
    static final RectF LEFT_ZONE = new RectF(40, 80, 460, 624), RIGHT_ZONE = new RectF(1460, 80, 1880, 624);

    ClimatePage(Car car, Launcher launcher, Runnable askSides) { super("Climate"); this.car = car; this.launcher = launcher; this.askSides = askSides; }

    @Override boolean tap(float x, float y) {
        if (openBtn.contains(x, y)) { launcher.openClimate(); return true; }
        // Tap a seat panel to say which side the car calls "driver" (asked only while parked).
        if (askSides != null && (LEFT_ZONE.contains(x, y) || RIGHT_ZONE.contains(x, y))) { askSides.run(); return true; }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = 80, bot = 624;
        // Right-hand drive: the driver's panel is on the right. If the car's "driver" zone turned
        // out to be the left seat on this unit, the driver swapped them on this page.
        boolean sw = car.climateSidesSwapped();
        zone(c, d, 1460, top, bot, "DRIVER", sw ? car.tPass : car.tDriver, sw ? car.seatHeatP : car.seatHeatD, sw ? car.seatVentP : car.seatVentD, true);
        zone(c, d, 40, top, bot, "PASSENGER", sw ? car.tDriver : car.tPass, sw ? car.seatHeatD : car.seatHeatP, sw ? car.seatVentD : car.seatVentP, false);

        // centre card
        d.card(c, 476, top, 968, bot - top, "CLIMATE", car.hvacPower == null ? "not reported" : car.hvacPower == 1 ? "on" : "off", 0);
        String[] names = {"A/C", "Auto", "Recirculate", "Dual zone", "Front defrost", "Rear defrost"};
        Integer[] vals = {car.ac, car.auto, car.recirc, car.dual, car.frontDef, car.rearDef};
        for (int i = 0; i < 6; i++) {
            float x = 500 + (i % 3) * 312, y = top + 64 + (i / 3) * 84;
            pill(c, d, x, y, 296, 68, names[i], vals[i]);
        }
        // fan
        float fy = top + 262;
        d.text(c, 500, fy + 28, "Fan", 19, Pal.TEXT, Draw.MED, Draw.L);
        double fan = car.fan;
        // Where the air goes means nothing while the fan is off, so it's only shown with the fan running (or unknown).
        String air = !Double.isNaN(fan) && fan <= 0 ? null : Car.airflowText(car.airflow < 0 ? null : car.airflow);
        if (air != null) d.text(c, 500, fy + 54, air, 15, Pal.DIM, Draw.REG, Draw.L);
        d.text(c, 1420, fy + 28, Double.isNaN(fan) ? Draw.DASH : (fan <= 0 ? "off" : "speed " + Math.round(fan)), 19,
                Double.isNaN(fan) ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        for (int i = 0; i < 7; i++) {
            float bx = 640 + i * 90, bh = 14 + i * 5;
            boolean on = !Double.isNaN(fan) && fan >= i + 1;
            d.rect(c, bx, fy + 34 - bh, 74, bh, 5, on ? Pal.AMB : Pal.TRACK);
        }
        // temps
        float ty = top + 352;
        d.line(c, 500, ty - 20, 1420, ty - 20, Pal.EDGE, 1);
        mini(c, d, 500, ty, "Outside", Draw.f0(car.outsideC), "°C");
        mini(c, d, 820, ty, "Cabin", Draw.f1(car.cabinC), "°C");
        mini(c, d, 1140, ty, "Steering wheel heat", car.wheelHeat == null ? Draw.DASH : car.wheelHeat != 0 ? "On" : "Off", "");
        d.button(c, 500, bot - 92, 920, 64, "Open climate controls", true, openBtn);
    }

    private void zone(Canvas c, Draw d, float x, float top, float bot, String title, double t, Integer heat, Integer vent, boolean left) {
        d.card(c, x, top, 420, bot - top, title, null, 0);
        float cx = x + 210;
        d.glow(c, cx, top + 200, 170, 140, Pal.GLOW, Double.isNaN(t) ? 0.2f : 0.55f);
        String v = Double.isNaN(t) ? Draw.DASH : String.format(java.util.Locale.US, "%.1f", t);
        float w = d.text(c, cx, top + 232, v, 120, Double.isNaN(t) ? Pal.FAINT : Pal.TEXT, Draw.LIGHT, Draw.C);
        if (!Double.isNaN(t)) d.text(c, cx + w / 2 + 6, top + 170, "°C", 22, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, cx, top + 272, "set temperature", 15, Pal.DIM, Draw.MED, Draw.C, 1);
        levels(c, d, x + 24, top + 330, "Seat heat", heat, Pal.WARN);
        levels(c, d, x + 24, top + 420, "Seat ventilation", vent, Pal.BLUE);
    }

    private void levels(Canvas c, Draw d, float x, float y, String label, Integer lvl, int col) {
        d.text(c, x, y, label, 17, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, x + 372, y, lvl == null ? Draw.DASH : lvl == 0 ? "off" : "level " + lvl, 17,
                lvl == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        for (int i = 0; i < 3; i++) {
            boolean on = lvl != null && lvl >= i + 1;
            d.rect(c, x + i * 126, y + 18, 120, 12, 6, on ? col : Pal.TRACK);
        }
    }

    private void pill(Canvas c, Draw d, float x, float y, float w, float h, String name, Integer v) {
        boolean on = v != null && v != 0;
        d.rect(c, x, y, w, h, 18, on ? Pal.AMB_FILL : Pal.CARD2);
        d.rectS(c, x, y, w, h, 18, 0, on ? Pal.AMB : Pal.EDGE, on ? 1.5f : 1f);
        d.circle(c, x + 26, y + h / 2, 6, v == null ? Pal.FAINT : on ? Pal.AMB2 : Pal.TRACK);
        d.text(c, x + 46, y + h / 2 + 7, name, 19, on ? Pal.AMB2 : v == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 20, y + h / 2 + 6, v == null ? "—" : on ? "ON" : "OFF", 14, on ? Pal.AMB : Pal.DIM, Draw.MED, Draw.R, 2);
    }

    private void mini(Canvas c, Draw d, float x, float y, String label, String v, String unit) {
        d.text(c, x, y + 6, label, 16, Pal.DIM, Draw.MED, Draw.L);
        float w = d.text(c, x, y + 56, v, 40, Draw.DASH.equals(v) ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.L);
        if (!unit.isEmpty() && !Draw.DASH.equals(v)) d.text(c, x + w + 6, y + 56, unit, 16, Pal.DIM, Draw.MED, Draw.L);
    }
}
