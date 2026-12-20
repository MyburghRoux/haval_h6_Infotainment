package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * Home (driver, 2026-12-19: "a home page with all the most important day-to-day stuff"). One look:
 * speed, fuel and range, windows and sunroof (with Close all), climate, this drive, tyres and service.
 * Tapping a card opens its full page.
 */
final class HomePage extends Page {
    interface Go { void to(int page); }
    static final int TO_DRIVE = 0, TO_TRIP = 1, TO_CLIMATE = 3, TO_FUEL = 13, TO_SERVICE = 16;

    private final Car car;
    private final Go go;
    private final RectF speedR = new RectF(), fuelR = new RectF(), openR = new RectF(), climR = new RectF(), tripR = new RectF(), tyreR = new RectF();
    private final RectF closeAllBtn = new RectF();
    private long closeArmed;

    HomePage(Car car, Go go) { super("Home"); this.car = car; this.go = go; }

    @Override void draw(Canvas c, Draw d, Car car) {
        speed(c, d, 32, 80, 560, 250);
        fuel(c, d, 32, 350, 560, 262);
        openings(c, d, 612, 80, 640, 250);
        climate(c, d, 612, 350, 640, 262);
        drive(c, d, 1272, 80, 616, 250);
        care(c, d, 1272, 350, 616, 262);
    }

    @Override boolean tap(float x, float y) {
        if (closeAllBtn.contains(x, y)) {
            // a second tap within 5 s, as on Climate, so a stray tap can't shut every window
            long now = System.currentTimeMillis();
            if (!car.controls.enabled() || now - closeArmed <= 5000) { closeArmed = 0; car.controls.allOpenings(false); }
            else closeArmed = now;
            return true;
        }
        if (speedR.contains(x, y)) { go.to(TO_DRIVE); return true; }
        if (fuelR.contains(x, y)) { go.to(TO_FUEL); return true; }
        if (openR.contains(x, y) || climR.contains(x, y)) { go.to(TO_CLIMATE); return true; }
        if (tripR.contains(x, y)) { go.to(TO_TRIP); return true; }
        if (tyreR.contains(x, y)) { go.to(TO_SERVICE); return true; }
        return false;
    }

    @Override boolean animating() { return closeArmed > 0 && System.currentTimeMillis() - closeArmed <= 5000; }

    // ------------------------------------------------------------------ cards
    private void speed(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SPEED", null, 0);
        speedR.set(x, y, x + w, y + h);
        double s = car.speedOrGps();
        float nw = d.text(c, x + 24, y + 170, Draw.f0(s), 120, Double.isNaN(s) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 32 + nw, y + 170, "km/h", 22, Pal.SILVER, Draw.MED, Draw.L);
        String gear = car.gearLabel();
        d.text(c, x + w - 24, y + 120, gear == null ? Draw.DASH : gear, 64, Pal.AMB, Draw.COND, Draw.R);
        double r = car.rpm;
        d.text(c, x + w - 24, y + 170, Double.isNaN(r) ? Draw.DASH + " rpm" : Math.round(r / 10.0) * 10 + " rpm", 22, Pal.SILVER, Draw.MED, Draw.R);
        double out = car.outsideC;
        d.text(c, x + 24, y + h - 26, "Outside " + (Double.isNaN(out) ? Draw.DASH : Math.round(out) + " °C"), 18, Pal.SILVER, Draw.MED, Draw.L);
    }

    private void fuel(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "FUEL & RANGE", null, 0);
        fuelR.set(x, y, x + w, y + h);
        double fp = car.fuelPct, rk = car.rangeKm;
        boolean low = (car.fuelLow != null && car.fuelLow == 1) || (!Double.isNaN(fp) && fp < 12);
        float nw = d.text(c, x + 24, y + 136, Draw.f0(rk), 80, Double.isNaN(rk) ? Pal.FAINT : low ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 32 + nw, y + 136, "km range", 22, Pal.SILVER, Draw.MED, Draw.L);
        d.bar(c, x + 24, y + 166, w - 48, 10, Double.isNaN(fp) ? Double.NaN : fp / 100, low ? Pal.WARN : Pal.BLUE);
        String l = Double.isNaN(car.fuelL) ? "" : " · " + Math.round(car.fuelL) + " L";
        d.text(c, x + 24, y + 206, Double.isNaN(fp) ? Draw.DASH : Math.round(fp) + "% in the tank" + l + (low ? " · low" : ""), 18, low ? Pal.WARN2 : Pal.DIM, Draw.MED, Draw.L);
        double v = car.slot[5];
        d.text(c, x + 24, y + h - 22, "12 V battery " + (Double.isNaN(v) ? Draw.DASH : Draw.f1(v) + " V"), 17, !Double.isNaN(v) && v < 12.2 ? Pal.WARN2 : Pal.SILVER, Draw.MED, Draw.L);
    }

    private void openings(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "WINDOWS & ROOF", null, 0);
        openR.set(x, y, x + w, y + h - 70);
        int open = 0;
        float cw = (w - 48) / 2;
        for (int i = 0; i < 4; i++) {
            String t = Car.windowText(car.winPos[i]);
            boolean o = car.winPos[i] != null && car.winPos[i] != Car.POS_UP;
            if (o) open++;
            // as the car sits (right-hand drive): passenger and rear left on the left, driver and rear right on the right
            int col = i == 0 || i == 3 ? 1 : 0;
            float tx = x + 24 + col * cw, ty = y + 92 + (i / 2) * 36;
            d.text(c, tx, ty, Car.WIN_NAMES[i], 18, Pal.SILVER, Draw.MED, Draw.L);
            d.text(c, tx + cw - 16, ty, t == null ? Draw.DASH : t, 18, o ? Pal.AMB2 : t == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        }
        String rt = Car.roofText(car.roof, false);
        boolean ro = rt != null && !rt.equals("Closed");
        if (ro) open++;
        if (car.roofFitted) {
            d.text(c, x + 24, y + 164, "Sunroof", 18, Pal.SILVER, Draw.MED, Draw.L);
            d.text(c, x + 24 + cw - 16, y + 164, rt == null ? Draw.DASH : rt, 18, ro ? Pal.AMB2 : rt == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        }
        if (open > 0) DrivePage.caps(c, d, x + w - 24, y + 38, open + " OPEN", Pal.AMB);
        else DrivePage.caps(c, d, x + w - 24, y + 38, "ALL CLOSED", Pal.GREEN);
        boolean armed = closeArmed > 0 && System.currentTimeMillis() - closeArmed <= 5000;
        TrailPage.flatButton(c, d, x + 24, y + h - 62, w - 48, 44, armed ? "Tap again to close all" : "Close all", armed, closeAllBtn);
    }

    private void climate(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "CLIMATE", null, 0);
        climR.set(x, y, x + w, y + h);
        boolean on = car.hvacPower == null || car.hvacPower == 1;
        double t = car.tDriver;
        float nw = d.text(c, x + 24, y + 136, !on ? "Off" : Double.isNaN(t) ? Draw.DASH : Draw.f1(t), 80, on && !Double.isNaN(t) ? Pal.TEXT : Pal.FAINT, Draw.COND, Draw.L);
        if (on) d.text(c, x + 32 + nw, y + 136, "°C set", 22, Pal.SILVER, Draw.MED, Draw.L);
        String fan = Double.isNaN(car.fan) ? Draw.DASH : String.valueOf(Math.round(car.fan));
        String line = "A/C " + (car.ac == null ? Draw.DASH : car.ac == 1 ? "on" : "off") + "  ·  fan " + fan
                + "  ·  " + (car.recirc != null && car.recirc == 1 ? "recirculating" : "fresh air") + (car.auto != null && car.auto == 1 ? "  ·  auto" : "");
        d.textFit(c, x + 24, y + 186, line, 19, w - 48, Pal.TEXT, Draw.MED, Draw.L);
        String last = ClimateAuto.lastCool;
        d.textFit(c, x + 24, y + h - 22, last == null || last.isEmpty() ? "Arrive cool and recirculation: Comfort › Auto climate." : "Arrive cool: " + last, 16, w - 48, Pal.SILVER, Draw.MED, Draw.L);
    }

    private void drive(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "THIS DRIVE", null, 0);
        tripR.set(x, y, x + w, y + h);
        Trip t = car.trips[Car.TRIP_DRIVE];
        double km = t.km(), per = t.perHundred(car.tankL), avg = t.avgKmh();
        float nw = d.text(c, x + 24, y + 136, Draw.f1(km), 80, Double.isNaN(km) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 32 + nw, y + 136, "km", 22, Pal.SILVER, Draw.MED, Draw.L);
        long min = Math.round(t.driveSec / 60);
        String time = min < 60 ? min + " min" : (min / 60) + " h " + (min % 60) + " min";
        d.textFit(c, x + 24, y + 186, time + "  ·  " + (Double.isNaN(avg) ? Draw.DASH : Math.round(avg) + " km/h avg") + "  ·  "
                + (Double.isNaN(per) ? Draw.DASH : Draw.f1(per) + " L/100"), 19, w - 48, Pal.TEXT, Draw.MED, Draw.L);
        d.textFit(c, x + 24, y + h - 22, Auto.last.isEmpty() ? "Trips, fuel and the logbook: Trips." : "Last automation: " + Auto.last, 16, w - 48, Pal.SILVER, Draw.MED, Draw.L);
    }

    private void care(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "TYRES & SERVICE", null, 0);
        tyreR.set(x, y, x + w, y + h);
        String[] at = {"FL", "FR", "RL", "RR"};
        float cw = (w - 48) / 4;
        for (int i = 0; i < 4; i++) {
            double p = car.tyreBar[i];
            boolean warn = !Double.isNaN(p) && (p < 1.8 || p > 3.2);
            float tx = x + 24 + i * cw;
            d.text(c, tx, y + 84, at[i], 15, Pal.DIM, Draw.MED, Draw.L);
            d.text(c, tx, y + 130, car.tyreText(i), 40, Double.isNaN(p) ? Pal.FAINT : warn ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.L);
        }
        String alert = null;
        try { alert = TyreWatch.get(car.context()).worst(); } catch (Throwable ignore) {}
        DrivePage.caps(c, d, x + w - 24, y + 38, alert != null ? "WATCH: " + alert : "BAR", alert != null ? Pal.WARN2 : Pal.DIM);
        d.line(c, x + 24, y + 158, x + w - 24, y + 158, Pal.EDGE, 1);
        Integer s = car.serviceKm, o = car.overdueKm;
        String sv = o != null ? "Service overdue by " + Draw.grouped(o) + " km" : s != null ? "Service in " + Draw.grouped(s) + " km" : "Service: not reported";
        d.textFit(c, x + 24, y + 200, sv, 22, w - 48, o != null ? Pal.RED : s != null && s < 1000 ? Pal.WARN2 : Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + 24, y + h - 22, "Tap for tyres, the puncture watch and service.", 16, Pal.SILVER, Draw.MED, Draw.L);
    }
}
