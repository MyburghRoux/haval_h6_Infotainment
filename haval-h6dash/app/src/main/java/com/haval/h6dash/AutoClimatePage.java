package com.haval.h6dash;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;

/** Comfort › "Auto climate" (2026-12-18): the switches and what each automation did last (see ClimateAuto). */
final class AutoClimatePage extends Page {
    private final Car car;
    private final RectF coolSw = new RectF(), tunnelSw = new RectF(), dustSw = new RectF(), shadeSw = new RectF(),
            saveBtn = new RectF(), forgetBtn = new RectF();
    private String note = "";
    private long noteAt, forgetArmedAt;

    AutoClimatePage(Car car) { super("Auto climate"); this.car = car; }

    @Override boolean tap(float x, float y) {
        SharedPreferences p = car.prefs;
        String k = coolSw.contains(x, y) ? ClimateAuto.K_COOL : tunnelSw.contains(x, y) ? ClimateAuto.K_TUNNEL
                : dustSw.contains(x, y) ? ClimateAuto.K_DUST : shadeSw.contains(x, y) ? ClimateAuto.K_SHADE : null;
        if (k != null) { p.edit().putBoolean(k, !ClimateAuto.on(p, k)).apply(); return true; }
        long now = System.currentTimeMillis();
        if (saveBtn.contains(x, y)) {
            say(car.demo ? "Not in demo mode." : ClimateAuto.saveSpot(car) ? "Saved: recirculates within 300 m of here." : "Needs a GPS fix first.");
            return true;
        }
        if (forgetBtn.contains(x, y)) {
            if (now - forgetArmedAt < 4000) { ClimateAuto.forgetSpots(p); forgetArmedAt = 0; say("Saved spots forgotten."); }
            else { forgetArmedAt = now; say("Tap again to forget every saved spot."); }
            return true;
        }
        return false;
    }

    private void say(String s) { note = s; noteAt = System.currentTimeMillis(); }

    @Override void draw(Canvas c, Draw d, Car car) {
        cool(c, d, 32, 80, 520, 532);
        recirc(c, d, 568, 80, 780, 532);
        shade(c, d, 1364, 80, 524, 532);
    }

    private void head(Canvas c, Draw d, float x, float y, float w, float h, String title, String key, RectF sw) {
        boolean on = ClimateAuto.on(car.prefs, key);
        d.card(c, x, y, w, h, title, null, 0);
        SettingsPage.toggle(c, d, x + w - 24, y + 34, on, sw);
    }

    // ------------------------------------------------------------------ arrive cool
    private void cool(Canvas c, Draw d, float x, float y, float w, float h) {
        head(c, d, x, y, w, h, "ARRIVE COOL", ClimateAuto.K_COOL, coolSw);
        boolean on = ClimateAuto.on(car.prefs, ClimateAuto.K_COOL);
        // the cabin at this start, estimated from the last park (2026-12-19); the outside air before there's one
        double est = Auto.startCabin, out = car.outsideC;
        boolean byPark = !Double.isNaN(est);
        double big = byPark ? est : out;
        boolean hot = !Double.isNaN(big) && big >= (byPark ? ClimateAuto.CABIN_HOT_C : ClimateAuto.COOL_C);
        d.text(c, x + 24, y + 140, Double.isNaN(big) ? Draw.DASH : String.valueOf(Math.round(big)), 72, Double.isNaN(big) ? Pal.FAINT : hot ? Pal.AMB2 : Pal.TEXT, Draw.COND, Draw.L);
        d.textFit(c, x + 24, y + 172, byPark ? "°C cabin at the start (≈) · " + Auto.startNote.replaceFirst(", cabin.*", "") : "°C outside · cools from " + Math.round(ClimateAuto.COOL_C) + " °C",
                17, w - 48, Pal.SILVER, Draw.MED, Draw.L);
        d.wrap(c, x + 24, y + 230, w - 48, "When the cabin got hot while parked (worked out from how long, the outside air and the sun): A/C on, 16 °C and fan " + ClimateAuto.COOL_FAN
                + " for 1 to 5 minutes, then your own settings come back. Change either yourself and it stays as you set it.", 17, Pal.TEXT, Draw.MED, 25);
        last(c, d, x, y, w, h, on ? ClimateAuto.lastCool : "Off", "Not needed yet this drive.");
    }

    // ------------------------------------------------------------------ recirculation
    private void recirc(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "RECIRCULATE BY ITSELF", null, 0);
        int r = car.demo ? ClimateAuto.R_DUST : ClimateAuto.reasons();
        Integer rc = car.demo ? Integer.valueOf(1) : car.recirc;
        String big = r != 0 ? ClimateAuto.why(r) : rc == null ? Draw.DASH : rc == 1 ? "Recirculating" : "Fresh air";
        d.text(c, x + 24, y + 116, big, 48, r != 0 ? Pal.AMB2 : rc == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 24, y + 146, r != 0 ? "recirculating until it passes" : "now", 16, Pal.SILVER, Draw.MED, Draw.L);
        float ry = y + 206;
        row(c, d, x, ry, w, "Tunnels", "GPS lost while driving over " + Math.round(ClimateAuto.TUNNEL_KMH) + " km/h, plus your saved spots", ClimateAuto.K_TUNNEL, tunnelSw);
        d.line(c, x + 24, ry + 40, x + w - 24, ry + 40, Pal.EDGE, 1);
        row(c, d, x, ry + 84, w, "Dust roads", "while Road watch reads gravel; fresh air after a minute of tar", ClimateAuto.K_DUST, dustSw);
        d.line(c, x + 24, ry + 124, x + w - 24, ry + 124, Pal.EDGE, 1);
        int n = ClimateAuto.spots(car.prefs).size();
        d.text(c, x + 24, ry + 170, "Saved spots", 19, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + 24, ry + 194, n == 0 ? "smoke, a dump, a factory: save it as you pass" : n + " saved · recirculates within 300 m", 14, Pal.DIM, Draw.MED, Draw.L);
        float bw = 190;
        TrailPage.flatButton(c, d, x + w - 24 - bw, ry + 150, bw, 46, "Save this spot", false, saveBtn);
        if (n > 0) TrailPage.flatButton(c, d, x + w - 36 - 2 * bw, ry + 150, bw, 46, System.currentTimeMillis() - forgetArmedAt < 4000 ? "Tap again" : "Forget spots", false, forgetBtn);
        else forgetBtn.setEmpty();
        boolean any = ClimateAuto.on(car.prefs, ClimateAuto.K_TUNNEL) || ClimateAuto.on(car.prefs, ClimateAuto.K_DUST);
        last(c, d, x, y, w, h, any ? ClimateAuto.lastRecirc : "Off", "Nothing yet this drive. Switch to fresh air yourself and it leaves it.", true);
    }

    private void row(Canvas c, Draw d, float x, float cy, float w, String name, String sub, String key, RectF sw) {
        d.text(c, x + 24, cy - 2, name, 19, Pal.TEXT, Draw.MED, Draw.L);
        d.textFit(c, x + 24, cy + 22, sub, 14, w - 160, Pal.DIM, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, cy + 6, ClimateAuto.on(car.prefs, key), sw);
    }

    // ------------------------------------------------------------------ sunshade
    private void shade(Canvas c, Draw d, float x, float y, float w, float h) {
        head(c, d, x, y, w, h, "SUNSHADE", ClimateAuto.K_SHADE, shadeSw);
        boolean on = ClimateAuto.on(car.prefs, ClimateAuto.K_SHADE);
        double el = ClimateAuto.sunNow(car, System.currentTimeMillis());
        // the sun's height on a quarter arc: horizon on the left, overhead at the top
        float cx = x + 60, cy = y + 230, R = 130;
        d.arc(c, cx, cy, R, 0, 90, Pal.TRACK, 6);
        d.line(c, cx, cy, cx + R + 20, cy, Pal.EDGE, 2);
        float lim = (float) (90 - ClimateAuto.SHADE_SUN_DEG);
        d.arc(c, cx, cy, R, 0, lim, Pal.AMB_LO, 6);
        if (!Double.isNaN(el) && el > -5) {
            float a = (float) (90 - Math.max(0, Math.min(90, el)));   // 0 = overhead (up), 90 = horizon (right)
            d.circle(c, Draw.px(cx, R, a), Draw.py(cy, R, a), 14, el >= ClimateAuto.SHADE_SUN_DEG ? Pal.AMB : Pal.WARN);
        }
        d.text(c, x + w - 24, y + 150, Double.isNaN(el) ? Draw.DASH : Math.round(el) + "°", 64, Double.isNaN(el) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        d.text(c, x + w - 24, y + 180, Double.isNaN(el) ? "needs a GPS fix" : el < 0 ? "sun below the horizon" : "sun height now", 15, Pal.SILVER, Draw.MED, Draw.R);
        d.wrap(c, x + 24, y + 290, w - 48, "Closes the sunshade once a drive when the sun is over " + Math.round(ClimateAuto.SHADE_SUN_DEG)
                + "° and it's " + Math.round(ClimateAuto.SHADE_C) + " °C or more outside. Open it again and it stays open."
                + (car.shadeFitted ? "" : " This car reports no sunshade."), 16, Pal.TEXT, Draw.MED, 23);
        last(c, d, x, y, w, h, on ? ClimateAuto.lastShade : "Off", "Not needed yet this drive.");
    }

    private void last(Canvas c, Draw d, float x, float y, float w, float h, String s, String none) { last(c, d, x, y, w, h, s, none, false); }

    private void last(Canvas c, Draw d, float x, float y, float w, float h, String s, String none, boolean mine) {
        boolean fresh = mine && System.currentTimeMillis() - noteAt < 5000 && !note.isEmpty();
        String t = fresh ? note : s == null || s.isEmpty() ? none : s;
        d.rect(c, x + 16, y + h - 64, w - 32, 48, 14, Pal.CARD2);
        d.textFit(c, x + 32, y + h - 33, t, 15, w - 64, fresh ? Pal.GREEN : s == null || s.isEmpty() ? Pal.DIM : Pal.TEXT, Draw.MED, Draw.L);
    }

}
