package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * "Trip": three trip meters worked out in the app (see Trip). Right-hand drive, so the one that
 * matters while driving, This drive, sits on the right.
 */
final class TripPage extends Page {
    private final Car car;
    private final Runnable askResetA;
    private final RectF resetBtn = new RectF();

    TripPage(Car car, Runnable askResetA) { super("Trip"); this.car = car; this.askResetA = askResetA; }

    @Override boolean tap(float x, float y) {
        if (resetBtn.contains(x, y) && askResetA != null) { askResetA.run(); return true; }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        Trip[] t = car.trips();
        float top = 80, h = Pal.CY1 - 80;
        card(c, d, 1280, top, h, "THIS DRIVE", t[Car.TRIP_DRIVE], "Starts again when the ignition comes on.", false, true);
        card(c, d, 660, top, h, "THIS TANK", t[Car.TRIP_TANK], "Starts again when you fill up.", false, false);
        card(c, d, 40, top, h, "TRIP A", t[Car.TRIP_A], null, true, false);
    }

    private void card(Canvas c, Draw d, float x, float top, float h, String title, Trip t, String foot, boolean resettable, boolean accent) {
        float w = 600;
        d.card(c, x, top, w, h, title, since(t), accent ? Pal.AMB : 0);
        double km = t.startedAt == 0 ? Double.NaN : t.km();
        float vw = d.text(c, x + 24, top + 138, km < 100 ? Draw.f1(km) : Draw.grouped(km), 76, Double.isNaN(km) ? Pal.FAINT : Pal.TEXT, Draw.LIGHT, Draw.L);
        if (!Double.isNaN(km)) d.text(c, x + 24 + vw + 10, top + 138, "km", 22, Pal.DIM, Draw.MED, Draw.L);

        double tank = car.tankL;
        double litres = Double.isNaN(t.lastFuel) ? Double.NaN : t.litres(tank);
        double per = Double.isNaN(t.lastFuel) ? Double.NaN : t.perHundred(tank);
        String approx = car.tankAssumed ? "≈ " : "";
        float ry = top + 200;
        row(c, d, x, ry, "Drive time", t.startedAt == 0 ? Draw.DASH : Trip.duration(t.driveSec));
        row(c, d, x, ry + 62, "Average speed", Double.isNaN(t.avgKmh()) ? Draw.DASH : Math.round(t.avgKmh()) + " km/h");
        row(c, d, x, ry + 124, "Fuel used", Double.isNaN(litres) ? Draw.DASH : approx + Draw.f1(litres) + " L");
        String econ = !Double.isNaN(per) ? approx + Draw.f1(per) + " L/100 km"
                : Double.isNaN(t.lastFuel) ? Draw.DASH : "after " + Math.round(Trip.MIN_KM_FOR_ECONOMY) + " km";
        row(c, d, x, ry + 186, "Average economy", econ);

        if (resettable) {
            d.button(c, x + 24, top + h - 84, w - 48, 60, "Reset Trip A", false, resetBtn);
        } else if (foot != null) {
            d.text(c, x + 24, top + h - 56, foot, 15, Pal.DIM, Draw.MED, Draw.L);
            if (!accent) d.text(c, x + 24, top + h - 30, "From the odometer, speed and fuel gauge" + (car.tankAssumed ? ", for a 61 L tank." : "."), 13, Pal.FAINT, Draw.MED, Draw.L);
        }
    }

    private void row(Canvas c, Draw d, float x, float y, String label, String v) {
        d.text(c, x + 24, y + 30, label, 18, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, x + 576, y + 30, v, 22, Draw.DASH.equals(v) || v.startsWith("after") ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        d.line(c, x + 24, y + 48, x + 576, y + 48, Pal.EDGE, 1);
    }

    private static String since(Trip t) {
        if (t.startedAt == 0) return null;
        Date s = new Date(t.startedAt);
        boolean today = System.currentTimeMillis() - t.startedAt < 20 * 3600 * 1000L
                && new SimpleDateFormat("yyyyMMdd", Locale.US).format(s).equals(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()));
        return "since " + new SimpleDateFormat(today ? "HH:mm" : "d MMM", Locale.US).format(s);
    }
}
