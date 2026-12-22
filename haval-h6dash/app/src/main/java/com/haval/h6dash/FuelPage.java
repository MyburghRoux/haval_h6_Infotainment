package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.ArrayList;

/**
 * "Fuel": range left (this tank's consumption, else the last few hundred km of drives), what a fill to
 * full would cost, and the fill-up log: each fill's litres, price and cost, with the distance and
 * consumption since the one before. A rise of 3 L+ while standing flashes Trips and asks (never added by itself); tap
 * one to correct it from the pump slip, or add one the car missed.
 */
final class FuelPage extends Page {
    interface Asker {
        void editRefuel(Logbook.Refuel r);
        void addRefuel();
        void askPrice();
    }

    static final int ROWS = 6;
    private final Car car;
    private final Asker ask;
    private final RectF[] rowR = new RectF[ROWS];
    private final Logbook.Refuel[] rowF = new Logbook.Refuel[ROWS];
    private final RectF addBtn = new RectF(), priceR = new RectF();
    private final SimpleDateFormat day = new SimpleDateFormat("EEE d MMM", Locale.US);

    FuelPage(Car car, Asker ask) {
        super("Fuel");
        this.car = car; this.ask = ask;
        for (int i = 0; i < ROWS; i++) rowR[i] = new RectF();
    }

    @Override boolean tap(float x, float y) {
        if (ask == null) return false;
        if (addBtn.contains(x, y)) { ask.addRefuel(); return true; }
        if (priceR.contains(x, y)) { ask.askPrice(); return true; }
        for (int i = 0; i < ROWS; i++) if (rowF[i] != null && rowR[i].contains(x, y)) { ask.editRefuel(rowF[i]); return true; }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        range(c, d, 32, 80, 480, 532);
        costs(c, d, 528, 80, 540, 532);
        log(c, d, 1084, 80, 804, 532);
    }

    // ------------------------------------------------------------------ fuel costs (moved from Trips, 2026-12-18)
    private void costs(Canvas c, Draw d, float x, float y, float w, float h) {
        Logbook b = book();
        d.card(c, x, y, w, h, "FUEL COSTS", b.price() > 0 ? "at " + LogPage.money(b.price()) + " per litre" : "set the fuel price on Range", 0);
        long now = System.currentTimeMillis();
        Logbook.Sum wk = b.since(Logbook.startOfWeek(now)), mo = b.since(Logbook.startOfMonth(now)), m30 = b.since(now - 30L * 24 * 3600 * 1000);
        String[][] tiles = {
                {"WEEK", wk.costKnown && wk.cost > 0 ? LogPage.money(wk.cost) : Draw.DASH, Math.round(wk.km) + " km"},
                {"MONTH", mo.costKnown && mo.cost > 0 ? LogPage.money(mo.cost) : Draw.DASH, Math.round(mo.km) + " km"},
                {"PER KM", m30.costKnown && m30.cost > 0 && m30.km > 1 ? LogPage.money(m30.cost / m30.km) : Draw.DASH, "30 days"}};
        float tw = (w - 48 - 20) / 3, ty = y + 62, th = 96;
        for (int i = 0; i < 3; i++) {
            float tx = x + 24 + i * (tw + 10);
            d.rect(c, tx, ty, tw, th, 14, Pal.CARD2);
            d.text(c, tx + 14, ty + 26, tiles[i][0], 13, Pal.DIM, Draw.MED, Draw.L, 2);
            d.textFit(c, tx + 14, ty + 64, tiles[i][1], 32, tw - 24, Draw.DASH.equals(tiles[i][1]) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
            d.text(c, tx + 14, ty + 86, tiles[i][2], 14, Pal.SILVER, Draw.MED, Draw.L);
        }
        // economy of the last 12 drives (the newest bright)
        List<Double> v = new ArrayList<Double>();
        for (Logbook.Drive dr : b.drivesNewestFirst()) { if (!Double.isNaN(dr.per100())) v.add(0, dr.per100()); }
        while (v.size() > 12) v.remove(0);
        double avg = 0;
        for (double e : v) avg += e;
        avg = v.isEmpty() ? Double.NaN : avg / v.size();
        float cy0 = ty + th + 56, cy1 = y + h - 30;
        d.text(c, x + 24, cy0 - 16, "L/100, LAST " + Math.max(v.size(), 12) + " DRIVES" + (Double.isNaN(avg) ? "" : String.format(Locale.US, " · AVG %.1f", avg)), 13, Pal.DIM, Draw.MED, Draw.L, 2.5f);
        if (v.isEmpty()) {
            d.text(c, x + 24, cy0 + 40, "Fills in after drives of 5 km or more.", 16, Pal.FAINT, Draw.MED, Draw.L);
        } else {
            double mx = 0;
            for (double e : v) mx = Math.max(mx, e);
            float bw = (w - 48 - 11 * 8) / 12f;
            for (int i = 0; i < v.size(); i++) {
                float bh = (float) ((cy1 - cy0 - 6) * v.get(i) / Math.max(mx, 1));
                float bx = x + 24 + i * (bw + 8);
                d.rect(c, bx, cy1 - bh, bw, bh, 3, i == v.size() - 1 ? Pal.AMB : Pal.AMB_LO);
            }
        }
    }

    private Logbook book() { return Logbook.get(car.context()); }

    // ------------------------------------------------------------------ range
    private void range(Canvas c, Draw d, float x, float y, float w, float h) {
        double l = car.fuelL, r = car.rangeKm, per = car.per100Used, recent = car.recentPer100;
        String basis = !Double.isNaN(per) ? String.format(Locale.US, "this tank: %.1f L/100 km", per)
                : !Double.isNaN(recent) ? String.format(Locale.US, "recent drives: %.1f L/100 km", recent)
                : String.format(Locale.US, "estimate: %.0f L/100 km until there's driving to learn from", Car.DEFAULT_PER100);
        d.card(c, x, y, w, h, "RANGE", null, 0);
        String rs = Double.isNaN(r) ? Draw.DASH : String.valueOf(Math.round(r));
        float vw = d.text(c, x + 24, y + 160, rs, 110, Double.isNaN(r) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        if (!Double.isNaN(r)) d.text(c, x + 24 + vw + 10, y + 160, "km", 30, Pal.SILVER, Draw.COND, Draw.L);
        d.textWrap(c, x + 24, y + 200, w - 48, basis, 17, Pal.DIM, Draw.MED);
        // tank
        double tank = car.tankL, frac = Double.isNaN(l) || Double.isNaN(tank) ? Double.NaN : Math.max(0, Math.min(1, l / tank));
        float by = y + 262;
        d.rect(c, x + 24, by, w - 48, 14, 7, Pal.TRACK);
        if (!Double.isNaN(frac)) d.rect(c, x + 24, by, (float) ((w - 48) * frac), 14, 7, frac < 0.15 ? Pal.RED : Pal.AMB);
        row(c, d, x + 24, y + 330, w - 48, "In the tank", Double.isNaN(l) ? Draw.DASH
                : Double.isNaN(car.fuelFine) ? String.format(Locale.US, "%.0f L of %.0f", l, tank) : String.format(Locale.US, "≈ %.1f L of %.0f", car.fuelFine, tank));
        String side = car.fuelSense.secondText();
        if (side != null) d.textFit(c, x + 24, y + 490, "Second side of the tank " + side + ".", 15, w - 48, Pal.DIM, Draw.MED, Draw.L);
        double price = book().price();
        double fill = Double.isNaN(l) || Double.isNaN(tank) || price <= 0 ? Double.NaN : Math.max(0, tank - l) * price;
        row(c, d, x + 24, y + 380, w - 48, "To fill up", Double.isNaN(fill) ? (price <= 0 ? "set the price" : Draw.DASH) : "R " + Math.round(fill));
        String ps = price > 0 ? String.format(Locale.US, "R %.2f / L", price) : "tap to set";
        row(c, d, x + 24, y + 430, w - 48, "Fuel price", ps);
        float pw = d.width(ps, 24, Draw.COND);
        d.line(c, x + w - 24 - pw, y + 436, x + w - 24, y + 436, Pal.AMB, 1.5f);
        priceR.set(x + 24, y + 390, x + w - 24, y + 460);   // the whole row, 70 px tall
    }

    // ------------------------------------------------------------------ fill-up log
    private void log(Canvas c, Draw d, float x, float y, float w, float h) {
        Logbook b = book();
        List<Logbook.Refuel> fills;
        synchronized (b) { fills = new java.util.ArrayList<Logbook.Refuel>(b.refuels); }
        d.card(c, x, y, w, h, "FILL-UPS", "tap one to enter the pump slip", 0);
        // summary across the top
        double recent = car.recentPer100, price = b.price();
        double perKm = Double.isNaN(recent) || price <= 0 ? Double.NaN : recent / 100 * price;
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.DAY_OF_MONTH, 1); cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0);
        double month = 0;
        for (Logbook.Refuel f : fills) if (f.at >= cal.getTimeInMillis() && f.price > 0) month += f.cost();
        String[][] sum = {
                {"Average", Double.isNaN(recent) ? Draw.DASH : String.format(Locale.US, "%.1f", recent), "L/100 km"},
                {"Cost per km", Double.isNaN(perKm) ? Draw.DASH : String.format(Locale.US, "R %.2f", perKm), ""},
                {"This month", month > 0 ? "R " + Math.round(month) : Draw.DASH, ""}};
        float sw = (w - 48) / 3;
        for (int i = 0; i < 3; i++) {
            float sx = x + 24 + i * sw;
            d.text(c, sx, y + 80, sum[i][0], 17, Pal.SILVER, Draw.MED, Draw.L);
            boolean none = Draw.DASH.equals(sum[i][1]);
            float vw = d.text(c, sx, y + 126, sum[i][1], 44, none ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
            if (!none && !sum[i][2].isEmpty()) d.text(c, sx + vw + 8, y + 126, sum[i][2], 17, Pal.SILVER, Draw.MED, Draw.L);
        }
        // the list, newest first
        float ty = y + 168;
        String[] head = {"DATE", "LITRES", "PRICE", "COST", "SINCE LAST", "L/100 KM"};
        float[] col = {0, 0.22f, 0.36f, 0.5f, 0.66f, 0.84f};
        for (int i = 0; i < head.length; i++) d.text(c, x + 24 + (w - 48) * col[i], ty, head[i], 12, Pal.DIM, Draw.MED, Draw.L, 2f);
        for (int i = 0; i < ROWS; i++) { rowF[i] = null; rowR[i].setEmpty(); }
        if (fills.isEmpty()) {
            d.textWrap(c, x + 24, ty + 50, w - 48, "No fill-ups yet. When the fuel goes up while standing, Trips flashes and asks what you paid. Missed one? Add it below.", 18, Pal.SILVER, Draw.MED);
        }
        float rh = 48;
        for (int i = 0; i < ROWS && i < fills.size(); i++) {
            int k = fills.size() - 1 - i;
            Logbook.Refuel f = fills.get(k);
            float ry = ty + 22 + i * rh;
            if (i % 2 == 0) d.rect(c, x + 14, ry, w - 28, rh - 4, 12, Pal.CARD2);
            float base = ry + 31;
            String km = Draw.DASH, per = Draw.DASH;
            if (k > 0) {
                double[] kl = b.between(fills.get(k - 1).at, f.at);
                if (kl[0] >= 1) km = Math.round(kl[0]) + " km";
                if (kl[0] >= 30 && kl[1] >= 2) per = String.format(Locale.US, "%.1f", kl[1] / kl[0] * 100);
            }
            String[] v = {day.format(new Date(f.at)), String.format(Locale.US, "%.1f L", f.litres),
                    f.price > 0 ? String.format(Locale.US, "R %.2f", f.price) : Draw.DASH,
                    f.price > 0 ? "R " + Math.round(f.cost()) : Draw.DASH, km, per};
            for (int j = 0; j < v.length; j++)
                d.text(c, x + 24 + (w - 48) * col[j], base, v[j], 20, Draw.DASH.equals(v[j]) ? Pal.FAINT : Pal.TEXT, j == 0 ? Draw.MED : Draw.COND, Draw.L);
            rowF[i] = f;
            rowR[i].set(x + 14, ry, x + w - 14, ry + rh - 4);
        }
        TrailPage.flatButton(c, d, x + w - 24 - 240, y + h - 78, 240, 58, "Add a fill-up", false, addBtn);
    }

    private static void row(Canvas c, Draw d, float x, float y, float w, String label, String value) {
        d.text(c, x, y, label, 19, Pal.SILVER, Draw.MED, Draw.L);
        d.text(c, x + w, y + 2, value, 26, Draw.DASH.equals(value) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
    }
}
