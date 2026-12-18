package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Start-up card (2026-12-17): for 12 seconds after the engine starts (or H6 Dash opens with it running
 * while standing), a summary over every tab: fuel and range, outside temperature, service, tyres,
 * warning lights, the puncture watch and what the automations did. A tap closes it.
 */
final class StartCard extends View {
    static final long SHOW_MS = 12000;
    private final Car car;
    private final Draw d = new Draw();
    private long dismissed = -1;

    StartCard(Context c, Car car) { super(c); this.car = car; setVisibility(GONE); tick(); }

    boolean due(long now) { long at = car.engineOnAt; return at > 0 && at != dismissed && now - at < SHOW_MS; }

    private void tick() {
        boolean show = due(System.currentTimeMillis());
        if ((getVisibility() == VISIBLE) != show) setVisibility(show ? VISIBLE : GONE);
        if (show) invalidate();
        postDelayed(new Runnable() { public void run() { tick(); } }, 500);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) dismiss();
        return true;
    }
    void dismiss() { dismissed = car.engineOnAt; setVisibility(GONE); }

    /** The lines, each {label, value, colour}. */
    List<Object[]> lines() {
        List<Object[]> out = new ArrayList<Object[]>();
        String fuel = Double.isNaN(car.fuelL) ? (Double.isNaN(car.fuelPct) ? Draw.DASH : Math.round(car.fuelPct) + " %")
                : String.format(Locale.US, "%.0f L", car.fuelL);
        String range = Double.isNaN(car.rangeKm) ? "" : String.format(Locale.US, "  ·  %.0f km range", car.rangeKm);
        boolean low = !Double.isNaN(car.rangeKm) && car.rangeKm < 80;
        out.add(new Object[]{"Fuel", fuel + range, low ? Pal.WARN : Pal.TEXT});
        out.add(new Object[]{"Outside", Double.isNaN(car.outsideC) ? Draw.DASH : Math.round(car.outsideC) + " °C", Pal.TEXT});
        Integer svc = car.serviceKm, over = car.overdueKm;
        out.add(new Object[]{"Service", over != null && over > 0 ? "overdue by " + over + " km" : svc == null ? Draw.DASH : "in " + svc + " km",
                over != null && over > 0 ? Pal.RED : svc != null && svc < 1000 ? Pal.WARN : Pal.TEXT});
        StringBuilder t = new StringBuilder();
        boolean tk = false;
        for (int i = 0; i < 4; i++) {
            if (i > 0) t.append(" · ");
            t.append(Double.isNaN(car.tyreBar[i]) ? Draw.DASH : String.format(Locale.US, "%.1f", car.tyreBar[i]));
            // and the tyre's temperature, as the cluster's tyre page shows
            if (!Double.isNaN(car.tyreC[i])) t.append(' ').append(Math.round(car.tyreC[i])).append('°');
            tk |= !Double.isNaN(car.tyreBar[i]);
        }
        String puncture = TyreWatch.get(getContext()).worst();
        out.add(new Object[]{"Tyres", puncture != null ? puncture : tk ? t + "  (bar; FL FR RL RR)" : "not read yet", puncture != null ? Pal.WARN : Pal.TEXT});
        int warn = Car.warnings(car.telltales, 1);
        out.add(new Object[]{"Warnings", warn == 0 ? "none" : warn + " warning light" + (warn == 1 ? "" : "s") + " (tap the header chip)",
                warn == 0 ? Pal.GREEN : Car.warnings(car.telltales, 2) > 0 ? Pal.RED : Pal.WARN});
        int[] st = Logbook.get(getContext()).shortTrips(System.currentTimeMillis());
        if (Logbook.tooManyShort(st))   // driver's ask, 2026-12-18
            out.add(new Object[]{"Short trips", st[0] + " this week and no long drive: take a 20-minute drive soon", Pal.WARN});
        String a = Auto.last;
        out.add(new Object[]{"Automatic", a == null || a.isEmpty() ? "nothing to do" : a, Pal.TEXT});
        return out;
    }

    @Override protected void onDraw(Canvas c) {
        float s = Math.min(getWidth() / Pal.W, getHeight() / Pal.H);
        c.save();
        c.translate((getWidth() - Pal.W * s) / 2f, (getHeight() - Pal.H * s) / 2f);
        c.scale(s, s);
        c.drawColor(0xB0000000);
        float w = 980, h = 520, x = (Pal.W - w) / 2, y = 100;
        d.rect(c, x, y, w, h, 28, Pal.CARD);
        d.rectS(c, x, y, w, h, 28, 0, Pal.AMB, 2);
        d.text(c, x + 40, y + 62, "Ready to go", 32, Pal.TEXT, Draw.MED, Draw.L);
        long left = Math.max(0, (SHOW_MS - (System.currentTimeMillis() - car.engineOnAt)) / 1000);
        d.text(c, x + w - 40, y + 60, "tap to close · " + left + " s", 15, Pal.DIM, Draw.MED, Draw.R);
        float ly = y + 128;
        for (Object[] l : lines()) {
            d.text(c, x + 40, ly, ((String) l[0]).toUpperCase(Locale.US), 14, Pal.DIM, Draw.MED, Draw.L, 2);
            String v = (String) l[1];
            if (d.width(v, 22, Draw.REG) > w - 300) d.wrap(c, x + 240, ly, w - 280, v, 18, (Integer) l[2], Draw.REG, 22);
            else d.text(c, x + 240, ly, v, 22, (Integer) l[2], Draw.REG, Draw.L);
            ly += 56;
        }
        c.restore();
    }
}
