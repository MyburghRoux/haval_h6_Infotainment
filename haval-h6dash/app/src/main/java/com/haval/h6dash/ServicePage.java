package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;

import java.util.Locale;

/**
 * Vehicle › "Service" (2026-12-18, everything maintenance in one place): the service countdown and
 * odometer (were on Settings), the four tyres and the puncture watch (were on the Off-road tabs).
 */
final class ServicePage extends Page {
    private final Context ctx;
    private final Car car;
    private final RectF setBtn = new RectF();
    private long setAt;

    ServicePage(Context ctx, Car car) { super("Service"); this.ctx = ctx; this.car = car; }

    @Override boolean tap(float x, float y) {
        if (setBtn.contains(x, y)) { TyreWatch.get(ctx).tyresSet(System.currentTimeMillis()); setAt = System.currentTimeMillis(); return true; }
        return false;
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        service(c, d, 32, 80, 600, 532);
        tyres(c, d, 648, 80, 740, 532);
        watch(c, d, 1404, 80, 484, 532);
    }

    private void service(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SERVICE", "the car's own reminder", 0);
        Integer s = car.serviceKm, o = car.overdueKm;
        String big = o != null ? Draw.grouped(o) : s != null ? Draw.grouped(s) : Draw.DASH;
        float bw = d.text(c, x + 24, y + 140, big, 80, o != null ? Pal.RED : s != null && s < 1000 ? Pal.WARN2 : s == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 24 + bw + 12, y + 140, o != null ? "km overdue" : s != null ? "km to service" : "not reported", 20, Pal.SILVER, Draw.MED, Draw.L);
        // a 15 000 km interval, as the car's own service reminder counts down
        d.bar(c, x + 24, y + 172, w - 48, 10, o != null ? 1 : s == null ? Double.NaN : 1 - Math.min(1, s / 15000.0), o != null ? Pal.RED : Pal.BLUE);
        d.text(c, x + 24, y + 270, "Odometer", 19, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 272, Double.isNaN(car.odoKm) ? Draw.DASH : Draw.grouped(car.odoKm) + " km", 30, Pal.TEXT, Draw.COND, Draw.R);
        d.line(c, x + 24, y + 296, x + w - 24, y + 296, Pal.EDGE, 1);
        double soh = car.battSoh;
        d.text(c, x + 24, y + 340, "12 V battery health", 19, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + 342, Double.isNaN(soh) ? Draw.DASH : Math.round(soh) + " %", 30, Double.isNaN(soh) ? Pal.FAINT : soh < 60 ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.R);
        d.wrap(c, x + 24, y + 400, w - 48, "The countdown is the car's own service reminder (a 15 000 km interval). Battery details and the engine check are on Health.",
                16, Pal.SILVER, Draw.MED, 23);
    }

    private void tyres(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "TYRES", "pressure and temperature, from the car's sensors", 0);
        String[] names = {"FRONT LEFT", "FRONT RIGHT", "REAR LEFT", "REAR RIGHT"};
        float tw = (w - 48 - 16) / 2, th = (h - 96 - 16) / 2;
        for (int i = 0; i < 4; i++) {
            float tx = x + 24 + (i % 2) * (tw + 16), ty = y + 64 + (i / 2) * (th + 16);
            double bar = car.tyreBar[i], t = car.tyreC[i];
            boolean low = !Double.isNaN(bar) && bar < 1.9;
            d.rect(c, tx, ty, tw, th, 16, low ? Pal.WARN_ROW : Pal.CARD2);
            d.text(c, tx + 20, ty + 34, names[i], 13, Pal.DIM, Draw.MED, Draw.L, 2);
            d.text(c, tx + 20, ty + th / 2 + 34, Double.isNaN(bar) ? Draw.DASH : String.format(Locale.US, "%.2f", bar), 64, Double.isNaN(bar) ? Pal.FAINT : low ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.L);
            d.text(c, tx + tw - 20, ty + th / 2 + 34, "bar", 18, Pal.SILVER, Draw.MED, Draw.R);
            d.text(c, tx + 20, ty + th - 20, Double.isNaN(t) ? "temperature not read" : Math.round(t) + " °C", 17, Pal.SILVER, Draw.MED, Draw.L);
        }
        d.text(c, x + 24, y + h - 18, "Air down and pump up for the trail: Off-road › Air down & track.", 14, Pal.DIM, Draw.MED, Draw.L);
    }

    private void watch(Canvas c, Draw d, float x, float y, float w, float h) {
        TyreWatch tw = TyreWatch.get(ctx);
        String worst = tw.worst();
        d.card(c, x, y, w, h, "PUNCTURE WATCH", null, worst != null ? (tw.anyFast() ? Pal.RED : Pal.WARN) : 0);
        int n = tw.samplesSinceSet();
        String big = worst != null ? (tw.anyFast() ? "Losing air" : "Check") : n < 3 ? "Learning" : "Holding";
        d.text(c, x + 24, y + 120, big, 52, worst != null ? (tw.anyFast() ? Pal.RED : Pal.WARN2) : n < 3 ? Pal.SILVER : Pal.GREEN, Draw.COND, Draw.L);
        String msg = worst != null ? worst
                : n < 3 ? n + " of 3 cold readings so far (one at the start of each drive)."
                : "All four holding. " + n + " cold readings since the tyres were set.";
        d.wrap(c, x + 24, y + 170, w - 48, msg, 18, worst != null ? (tw.anyFast() ? Pal.RED : Pal.WARN2) : Pal.TEXT, Draw.MED, 25);
        d.wrap(c, x + 24, y + 290, w - 48, "Watches for one tyre falling behind the other three. After pumping or airing down, tell it the change was on purpose:",
                15, Pal.SILVER, Draw.MED, 21);
        boolean just = System.currentTimeMillis() - setAt < 5000;
        d.button(c, x + 24, y + h - 76, w - 48, 52, just ? "Set: comparing from now" : "Tyres set (pumped / aired)", false, setBtn);
    }
}
