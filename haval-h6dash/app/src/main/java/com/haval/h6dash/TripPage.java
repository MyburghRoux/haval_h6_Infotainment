package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * "Trips", laid out as the concept board (2026-12-17): fuel costs | the latest drives from the
 * logbook | the three trip meters (worked out in the app, see Trip). Right-hand drive, so This drive
 * sits top right. The full logbook is on the next sub-tab.
 */
final class TripPage extends Page {
    private final Car car;
    private final Runnable askResetA;
    Runnable askPrice;   // MainActivity: type the exact price per litre
    private final RectF priceR = new RectF();
    private final RectF resetBtn = new RectF(), exportBtn = new RectF(), resetAllBtn = new RectF();
    private long resetAllArmed;   // Reset all takes a second tap within 5 s
    private final RectF[] stepR = { new RectF(), new RectF(), new RectF(), new RectF() };
    static final double[] STEPS = {-1, -0.1, 0.1, 1};
    static final String[] STEP_LABELS = {"−1", "−0.10", "+0.10", "+1"};
    static final int ROWS = 5;
    private final RectF[] tagR = new RectF[ROWS];
    private final Logbook.Drive[] tagDrive = new Logbook.Drive[ROWS];
    private String note = "";
    private long noteAt;

    TripPage(Car car, Runnable askResetA) {
        super("Trip"); this.car = car; this.askResetA = askResetA;
        for (int i = 0; i < ROWS; i++) tagR[i] = new RectF();
    }

    private Logbook book() { return Logbook.get(car.context()); }

    @Override boolean tap(float x, float y) {
        if (resetBtn.contains(x, y) && askResetA != null) { askResetA.run(); return true; }
        if (priceR.contains(x, y) && askPrice != null) { askPrice.run(); return true; }
        if (resetAllBtn.contains(x, y)) {
            long now = System.currentTimeMillis();
            if (now - resetAllArmed <= 5000) {
                resetAllArmed = 0;
                for (int i = 0; i < 3; i++) car.resetTrip(i);
                note = "This drive, this tank and Trip A start again from now"; noteAt = now;
            } else resetAllArmed = now;
            return true;
        }
        for (int i = 0; i < 4; i++) {
            if (!stepR[i].contains(x, y)) continue;
            double p = book().price();
            if (p <= 0) p = 22;   // a sensible start for petrol in South Africa, late 2026
            book().setPrice(Math.round((p + STEPS[i]) * 100) / 100.0);
            return true;
        }
        for (int i = 0; i < ROWS; i++) {
            if (tagDrive[i] != null && tagR[i].contains(x, y)) { book().tag(tagDrive[i], !tagDrive[i].business); return true; }
        }
        if (exportBtn.contains(x, y)) {
            try { note = "Saved " + book().export().getName(); } catch (Throwable t) { note = "Not saved: " + t.getMessage(); }
            noteAt = System.currentTimeMillis();
            return true;
        }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        costs(c, d, 32, 80, 560, 532);
        logbook(c, d, 612, 80, 676, 532);
        Trip[] t = car.trips();
        trip(c, d, 1308, 80, 580, 164, "THIS DRIVE", t[Car.TRIP_DRIVE], 2, true);
        trip(c, d, 1308, 264, 580, 164, "THIS TANK", t[Car.TRIP_TANK], 1, false);
        trip(c, d, 1308, 448, 580, 164, "TRIP A", t[Car.TRIP_A], 0, false);
    }

    // ------------------------------------------------------------------ fuel costs
    private void costs(Canvas c, Draw d, float x, float y, float w, float h) {
        Logbook b = book();
        d.card(c, x, y, w, h, "FUEL COSTS", null, 0);
        DrivePage.caps(c, d, x + w - 24, y + 38, "PER LITRE", Pal.DIM);
        double p = b.price();
        float pw = d.text(c, x + 24, y + 104, p > 0 ? LogPage.money(p) : "Tap to set", p > 0 ? 50 : 30, p > 0 ? Pal.TEXT : Pal.FAINT, Draw.COND, Draw.L);
        d.line(c, x + 24, y + 114, x + 24 + pw, y + 114, Pal.EDGE, 2);   // underlined: tap to type the exact price
        priceR.set(x + 12, y + 56, x + 36 + pw, y + 124);
        float sx = x + w - 24;
        for (int i = 3; i >= 0; i--) {
            float sw = 24 + d.width(STEP_LABELS[i], 15, Draw.MED);
            sx -= sw;
            d.rect(c, sx, y + 70, sw, 38, 19, Pal.CARD2);
            d.text(c, sx + sw / 2, y + 95, STEP_LABELS[i], 15, Pal.TEXT, Draw.MED, Draw.C);
            stepR[i].set(sx - 3, y + 62, sx + sw + 3, y + 116);
            sx -= 8;
        }
        long now = System.currentTimeMillis();
        Logbook.Sum wk = b.since(Logbook.startOfWeek(now)), mo = b.since(Logbook.startOfMonth(now)), m30 = b.since(now - 30L * 24 * 3600 * 1000);
        String[][] tiles = {
                {"WEEK", wk.costKnown && wk.cost > 0 ? LogPage.money(wk.cost) : Draw.DASH, Math.round(wk.km) + " km"},
                {"MONTH", mo.costKnown && mo.cost > 0 ? LogPage.money(mo.cost) : Draw.DASH, Math.round(mo.km) + " km"},
                {"PER KM", m30.costKnown && m30.cost > 0 && m30.km > 1 ? LogPage.money(m30.cost / m30.km) : Draw.DASH, "30 days"}};
        float tw = (w - 48 - 20) / 3, ty = y + 132, th = 84;
        for (int i = 0; i < 3; i++) {
            float tx = x + 24 + i * (tw + 10);
            d.rect(c, tx, ty, tw, th, 14, Pal.CARD2);
            d.text(c, tx + 14, ty + 26, tiles[i][0], 13, Pal.DIM, Draw.MED, Draw.L, 2);
            d.textFit(c, tx + 14, ty + 58, tiles[i][1], 30, tw - 24, Draw.DASH.equals(tiles[i][1]) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
            d.text(c, tx + 14, ty + 76, tiles[i][2], 14, Pal.SILVER, Draw.MED, Draw.L);
        }
        // economy of the last 12 drives (the newest bright)
        List<Double> v = new ArrayList<Double>();
        for (Logbook.Drive dr : b.drivesNewestFirst()) { if (!Double.isNaN(dr.per100())) v.add(0, dr.per100()); }
        while (v.size() > 12) v.remove(0);
        double avg = 0;
        for (double e : v) avg += e;
        avg = v.isEmpty() ? Double.NaN : avg / v.size();
        float cy0 = ty + th + 40, cy1 = y + h - 70;
        d.text(c, x + 24, cy0 - 10, "L/100, LAST " + Math.max(v.size(), 12) + " DRIVES" + (Double.isNaN(avg) ? "" : String.format(Locale.US, " · AVG %.1f", avg)), 13, Pal.DIM, Draw.MED, Draw.L, 2.5f);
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
        // fill-ups
        StringBuilder f = new StringBuilder();
        SimpleDateFormat df = new SimpleDateFormat("EEE d MMM", Locale.US);
        for (int i = b.refuels.size() - 1, n = 0; i >= 0 && n < 2; i--, n++) {
            Logbook.Refuel r = b.refuels.get(i);
            f.append(n == 0 ? "Fill-ups: " : " · ").append(df.format(new Date(r.at))).append(String.format(Locale.US, " · %.1f L", r.litres));
            if (!Double.isNaN(r.cost())) f.append(" · ").append(LogPage.money(r.cost()));
        }
        d.textFit(c, x + 24, y + h - 30, f.length() == 0 ? "No fill-ups seen yet (a rise of 3 L or more while parked)." : f.toString(), 15, w - 48, Pal.SILVER, Draw.MED, Draw.L);
    }

    // ------------------------------------------------------------------ logbook
    private void logbook(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "LOGBOOK", null, 0);
        float ew = 140;
        d.rect(c, x + w - 24 - ew, y + 16, ew, 38, 19, Pal.CARD2);
        d.text(c, x + w - 24 - ew / 2, y + 41, "Export CSV", 15, Pal.TEXT, Draw.MED, Draw.C);
        exportBtn.set(x + w - 24 - ew, y + 8, x + w - 24, y + 62);
        List<Logbook.Drive> ds = book().drivesNewestFirst();
        SimpleDateFormat day = new SimpleDateFormat("EEE d MMM", Locale.US), hm = new SimpleDateFormat("HH:mm", Locale.US);
        float ry = y + 70, rh = 76;
        for (int i = 0; i < ROWS; i++) {
            tagR[i].setEmpty(); tagDrive[i] = null;
            if (i >= ds.size()) continue;
            Logbook.Drive dr = ds.get(i);
            float yy = ry + i * (rh + 8);
            d.rect(c, x + 24, yy, w - 48, rh, 12, Pal.CARD2);
            String when = day.format(new Date(dr.start)) + " · " + hm.format(new Date(dr.start)) + " – " + (dr.open ? "now" : hm.format(new Date(dr.end)));
            d.text(c, x + 42, yy + 32, when, 19, Pal.TEXT, Draw.BOLD, Draw.L);
            String sub = String.format(Locale.US, "%.1f km · %.2f L", dr.km, dr.litres) + (Double.isNaN(dr.cost()) ? "" : " · " + LogPage.money(dr.cost()))
                    + (Double.isNaN(dr.per100()) ? "" : String.format(Locale.US, " · %.1f L/100", dr.per100()));
            d.text(c, x + 42, yy + 58, sub, 15, Pal.SILVER, Draw.MED, Draw.L);
            float tw = 118, tx = x + w - 40 - tw, ty = yy + (rh - 40) / 2;
            d.rect(c, tx, ty, tw, 40, 20, dr.business ? Pal.AMB_FILL : Pal.CARD);
            d.rectS(c, tx, ty, tw, 40, 20, 0, dr.business ? Pal.AMB : Pal.EDGE, dr.business ? 1.5f : 1.2f);
            d.text(c, tx + tw / 2, ty + 27, dr.business ? "Business" : "Private", 16, Pal.TEXT, Draw.MED, Draw.C);
            tagR[i].set(tx - 6, yy, tx + tw + 6, yy + rh);
            tagDrive[i] = dr;
        }
        if (ds.isEmpty()) d.wrap(c, x + 24, y + 100, w - 48, "Drives appear here by themselves, from engine on to engine off, even with H6 Dash closed.", 17, Pal.FAINT, Draw.MED, 24);
        boolean showNote = System.currentTimeMillis() - noteAt < 10000 && !note.isEmpty();
        d.text(c, x + 24, y + h - 22, showNote ? note : ds.size() > ROWS ? (ds.size() - ROWS) + " more on Logbook & fuel" : "", 15, showNote ? Pal.GREEN : Pal.DIM, Draw.MED, Draw.L);
    }

    // ------------------------------------------------------------------ trip meters
    /** extra: 0 drive time (Trip A, with Reset), 1 litres used (tank), 2 average speed (this drive). */
    private void trip(Canvas c, Draw d, float x, float y, float w, float h, String title, Trip t, int extra, boolean accent) {
        d.card(c, x, y, w, h, title, null, 0);
        if (accent) d.text(c, x + 24, y + 38, title, 14, Pal.AMB, Draw.MED, Draw.L, 2.5f);
        String since = since(t);
        String when = extra == 1 ? "to next fill-up" : null;
        String cap = (since == null ? "" : since) + (when == null ? "" : (since == null ? "" : " · ") + when);
        if (extra == 0) {
            float rw = 96;
            d.rect(c, x + w - 24 - rw, y + 16, rw, 36, 18, Pal.CARD2);
            d.text(c, x + w - 24 - rw / 2, y + 40, "Reset", 15, Pal.TEXT, Draw.MED, Draw.C);
            resetBtn.set(x + w - 24 - rw - 6, y + 8, x + w - 18, y + 60);
            if (since != null) DrivePage.caps(c, d, x + w - 24 - rw - 16, y + 38, since, Pal.DIM);
        } else if (extra == 2) {
            // the top card carries Reset all (all three trip meters), with a second tap to confirm
            boolean armed = System.currentTimeMillis() - resetAllArmed <= 5000;
            String lab = armed ? "Tap again to reset all" : "Reset all";
            float rw = armed ? 210 : 112;
            d.rect(c, x + w - 24 - rw, y + 16, rw, 36, 18, armed ? Pal.AMB_FILL : Pal.CARD2);
            if (armed) d.rectS(c, x + w - 24 - rw, y + 16, rw, 36, 18, 0, Pal.AMB, 1.5f);
            d.text(c, x + w - 24 - rw / 2, y + 40, lab, 15, Pal.TEXT, Draw.MED, Draw.C);
            resetAllBtn.set(x + w - 24 - rw - 6, y + 8, x + w - 18, y + 60);
            if (!cap.isEmpty()) DrivePage.caps(c, d, x + w - 24 - rw - 16, y + 38, since == null ? "" : since, Pal.DIM);
        } else if (!cap.isEmpty()) DrivePage.caps(c, d, x + w - 24, y + 38, cap, Pal.DIM);
        double km = t.startedAt == 0 ? Double.NaN : t.km();
        double tank = car.tankL;
        double litres = Double.isNaN(t.lastFuel) ? Double.NaN : t.litres(tank);
        double per = Double.isNaN(t.lastFuel) ? Double.NaN : t.perHundred(tank);
        String approx = car.tankAssumed ? "≈" : "";
        // all five for every trip: distance, economy, fuel used, average speed, drive time
        String econ = !Double.isNaN(per) ? approx + Draw.f1(per) : Double.isNaN(t.lastFuel) ? Draw.DASH : "after " + Math.round(Trip.MIN_KM_FOR_ECONOMY) + " km";
        String[] v = {
                Double.isNaN(km) ? Draw.DASH : km < 100 ? Draw.f1(km) : Draw.grouped(km),
                econ,
                Double.isNaN(litres) ? Draw.DASH : approx + Draw.f1(litres),
                Double.isNaN(t.avgKmh()) ? Draw.DASH : String.valueOf(Math.round(t.avgKmh())),
                t.startedAt == 0 ? Draw.DASH : Trip.duration(t.driveSec)};
        String[] u = {"km", "L/100", "L used", "avg km/h", "drive time"};
        float[] cwk = {1.0f, 1.0f, 1.0f, 1.0f, 1.5f};
        float tot = 0;
        for (float f : cwk) tot += f;
        float cx = x + 24;
        for (int i = 0; i < 5; i++) {
            float cw = (w - 48) * cwk[i] / tot;
            boolean small = v[i].startsWith("after");
            d.textFit(c, cx, y + 104, v[i], small ? 18 : 40, cw - 12, Draw.DASH.equals(v[i]) || small ? Pal.FAINT : Pal.TEXT, small ? Draw.MED : Draw.COND, Draw.L);
            d.text(c, cx, y + 132, u[i], 15, Pal.SILVER, Draw.MED, Draw.L);
            cx += cw;
        }
    }

    private static String since(Trip t) {
        if (t.startedAt == 0) return null;
        Date s = new Date(t.startedAt);
        boolean today = System.currentTimeMillis() - t.startedAt < 20 * 3600 * 1000L
                && new SimpleDateFormat("yyyyMMdd", Locale.US).format(s).equals(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()));
        return "since " + new SimpleDateFormat(today ? "HH:mm" : "d MMM", Locale.US).format(s);
    }
}
