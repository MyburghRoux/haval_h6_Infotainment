package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * "Trips": the latest drives from the logbook | the three trip meters (worked out in the app, see Trip).
 * Right-hand drive, so This drive sits top right. Fuel costs are on Fuel; the full logbook on Logbook.
 */
final class TripPage extends Page {
    private final Car car;
    private final Runnable askResetA;
    private final RectF resetBtn = new RectF(), exportBtn = new RectF(), resetAllBtn = new RectF();
    private long resetAllArmed;   // Reset all takes a second tap within 5 s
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
        if (resetAllBtn.contains(x, y)) {
            long now = System.currentTimeMillis();
            if (now - resetAllArmed <= 5000) {
                resetAllArmed = 0;
                for (int i = 0; i < 3; i++) car.resetTrip(i);
                note = "This drive, this tank and Trip A start again from now"; noteAt = now;
            } else resetAllArmed = now;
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
        logbook(c, d, 32, 80, 900, 532);   // trip meters wider (2026-12-20): five figures each, none cut off
        Trip[] t = car.trips();
        trip(c, d, 952, 80, 936, 164, "THIS DRIVE", t[Car.TRIP_DRIVE], 2, true);
        trip(c, d, 952, 264, 936, 164, "THIS TANK", t[Car.TRIP_TANK], 1, false);
        trip(c, d, 952, 448, 936, 164, "TRIP A", t[Car.TRIP_A], 0, false);
    }

    // ------------------------------------------------------------------ logbook
    private void logbook(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "LOGBOOK", null, 0);
        float ew = 170;
        d.rect(c, x + w - 24 - ew, y + 12, ew, 50, 25, Pal.CARD2);
        d.text(c, x + w - 24 - ew / 2, y + 44, "Export CSV", 20, Pal.TEXT, Draw.MED, Draw.C);
        exportBtn.set(x + w - 24 - ew - 8, y, x + w - 16, y + 72);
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
        d.text(c, x + 24, y + h - 22, showNote ? note : ds.size() > ROWS ? (ds.size() - ROWS) + " more on Logbook" : "", 15, showNote ? Pal.GREEN : Pal.DIM, Draw.MED, Draw.L);
    }

    // ------------------------------------------------------------------ trip meters
    /** extra: 0 drive time (Trip A, with Reset), 1 litres used (tank), 2 average speed (this drive). */
    private void trip(Canvas c, Draw d, float x, float y, float w, float h, String title, Trip t, int extra, boolean accent) {
        d.card(c, x, y, w, h, accent ? null : title, null, 0);
        if (accent) d.cardTitle(c, x, y, title, Pal.AMB);   // drawn once, in red
        String since = since(t);
        String when = extra == 1 ? "to next fill-up" : null;
        String cap = (since == null ? "" : since) + (when == null ? "" : (since == null ? "" : " · ") + when);
        if (extra == 0) {
            float rw = 120;
            d.rect(c, x + w - 24 - rw, y + 12, rw, 50, 25, Pal.CARD2);
            d.text(c, x + w - 24 - rw / 2, y + 44, "Reset", 20, Pal.TEXT, Draw.MED, Draw.C);
            resetBtn.set(x + w - 24 - rw - 8, y, x + w - 16, y + 72);
            if (since != null) DrivePage.caps(c, d, x + w - 24 - rw - 16, y + 38, since, Pal.DIM);
        } else if (extra == 2) {
            // the top card carries Reset all (all three trip meters), with a second tap to confirm
            boolean armed = System.currentTimeMillis() - resetAllArmed <= 5000;
            String lab = armed ? "Tap again to reset all" : "Reset all";
            float rw = armed ? 260 : 140;
            d.rect(c, x + w - 24 - rw, y + 12, rw, 50, 25, armed ? Pal.AMB_FILL : Pal.CARD2);
            if (armed) d.rectS(c, x + w - 24 - rw, y + 12, rw, 50, 25, 0, Pal.AMB, 1.5f);
            d.text(c, x + w - 24 - rw / 2, y + 44, lab, 20, Pal.TEXT, Draw.MED, Draw.C);
            resetAllBtn.set(x + w - 24 - rw - 8, y, x + w - 16, y + 72);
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
