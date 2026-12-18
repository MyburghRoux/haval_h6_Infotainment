package com.haval.h6dash;

import android.graphics.Canvas;

import java.util.Locale;

/**
 * "Health": the 12 V battery (the car's own battery sensor, no dongle needed), engine warm-up, and an
 * engine health check from the OBD dongle: each reading with a plain verdict (green fine, amber worth
 * a look, red see someone). The check's extra readings are only asked for while this page is open.
 */
final class HealthPage extends Page {
    static final int OK = 0, LOOK = 1, BAD = 2, INFO = 3;
    private final Car car;

    HealthPage(Car car) { super("Health"); this.car = car; }
    private final android.graphics.RectF codesBtn = new android.graphics.RectF();

    @Override boolean tap(float x, float y) {
        if (codesBtn.contains(x, y) && !car.demo) {
            if (car.moving()) { try { H6Dialog.toast(car.context(), "You can do this once the car is parked", false); } catch (Throwable ignore) {} return true; }
            car.obd.requestCodes();
            return true;
        }
        return false;
    }

    @Override void onShow() { car.obd.healthWanted = true; }
    @Override void onHide() { car.obd.healthWanted = false; }

    @Override void draw(Canvas c, Draw d, Car car) {
        battery(c, d, 32, 80, 430, 532);
        warmup(c, d, 478, 80, 430, 532);
        engine(c, d, 924, 80, 964, 532);
    }

    // ------------------------------------------------------------------ battery
    private void battery(Canvas c, Draw d, float x, float y, float w, float h) {
        double v = car.batteryVolts(), soh = car.battSoh;
        boolean running = !Double.isNaN(car.rpm) && car.rpm > 300;
        d.card(c, x, y, w, h, "12 V BATTERY", Double.isNaN(car.battV) && !Double.isNaN(v) ? "from the OBD dongle" : "car's battery sensor", 0);
        int verdict = battVerdict(v, running);
        d.text(c, x + 24, y + 150, Double.isNaN(v) ? Draw.DASH : String.format(Locale.US, "%.1f", v), 96, Double.isNaN(v) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        if (!Double.isNaN(v)) d.text(c, x + 24 + d.width(String.format(Locale.US, "%.1f", v), 96, Draw.COND) + 8, y + 150, "V", 28, Pal.SILVER, Draw.COND, Draw.L);
        verdictLine(c, d, x + 24, y + 196, battText(v, running), verdict);
        row(c, d, x + 24, y + 270, w - 48, "Battery health", Double.isNaN(soh) ? Draw.DASH : Math.round(soh) + " %",
                Double.isNaN(soh) ? INFO : soh >= 70 ? OK : soh >= 50 ? LOOK : BAD);
        row(c, d, x + 24, y + 322, w - 48, "Charge", Double.isNaN(car.soc) ? Draw.DASH : Math.round(car.soc) + " %", INFO);
        String low = Double.isNaN(car.battLowV) ? "none since the engine last ran"
                : String.format(Locale.US, "%.1f V, %s", car.battLowV, ago(car.battLowAt));
        row(c, d, x + 24, y + 374, w - 48, "Low with engine off", low, Double.isNaN(car.battLowV) ? OK : LOOK);
        d.textWrap(c, x + 24, y + 440, w - 48, running ? "Engine running: 13.5–14.8 V means the alternator is charging."
                : "Engine off: 12.4 V+ is healthy, under 12.0 V the battery is getting flat.", 16, Pal.DIM, Draw.MED);
    }

    static int battVerdict(double v, boolean running) {
        if (Double.isNaN(v)) return INFO;
        if (running) return v >= 13.2 && v <= 15.0 ? OK : v >= 12.6 && v <= 15.3 ? LOOK : BAD;
        return v >= 12.4 ? OK : v >= 12.0 ? LOOK : BAD;
    }

    static String battText(double v, boolean running) {
        if (Double.isNaN(v)) return "no reading yet";
        if (running) return v >= 13.2 && v <= 15.0 ? "charging normally" : v > 15.0 ? "charging too high" : "not charging fully";
        return v >= 12.4 ? "healthy at rest" : v >= 12.0 ? "getting low" : "flat: start the engine";
    }

    // ------------------------------------------------------------------ warm-up
    private void warmup(Canvas c, Draw d, float x, float y, float w, float h) {
        double oil = car.slot[1], cool = car.slot[0], warm = car.warmth();
        boolean running = !Double.isNaN(car.rpm) && car.rpm > 300;
        d.card(c, x, y, w, h, "WARM-UP", !Double.isNaN(oil) ? "engine oil" : !Double.isNaN(cool) ? "coolant" : null, 0);
        String big = Double.isNaN(warm) ? Draw.DASH : warm >= 1 ? "Warm" : "Warming up";
        int col = Double.isNaN(warm) ? Pal.FAINT : warm >= 1 ? Pal.GREEN : Pal.WARN;
        d.textFit(c, x + 24, y + 140, big, 64, w - 48, col, Draw.COND, Draw.L);
        // progress to warm
        float bw = w - 48, by = y + 172;
        d.rect(c, x + 24, by, bw, 12, 6, Pal.TRACK);
        if (!Double.isNaN(warm)) d.rect(c, x + 24, by, bw * (float) Math.min(1, warm), 12, 6, warm >= 1 ? Pal.GREEN : Pal.WARN);
        row(c, d, x + 24, y + 250, w - 48, "Engine oil", Double.isNaN(oil) ? Draw.DASH : Math.round(oil) + " °C",
                Double.isNaN(oil) ? INFO : oil > 130 ? BAD : oil > 120 ? LOOK : oil >= Car.WARM_OIL_C ? OK : INFO);
        row(c, d, x + 24, y + 302, w - 48, "Coolant", Double.isNaN(cool) ? Draw.DASH : Math.round(cool) + " °C",
                Double.isNaN(cool) ? INFO : cool > 112 ? BAD : cool > 106 ? LOOK : cool >= Car.WARM_COOLANT_C ? OK : INFO);
        String advice = Double.isNaN(warm) ? "Oil and coolant temperatures come from the car or the OBD dongle."
                : warm >= 1 ? "Ready for full throttle and towing."
                : running ? "Go easy until the oil reaches " + Math.round(Car.WARM_OIL_C) + " °C: under 3,000 rpm, no full throttle. The turbo and gearbox wear most when cold."
                : "Engine off.";
        d.textWrap(c, x + 24, y + 356, w - 48, advice, 18, Pal.SILVER, Draw.MED);
        // short trips this week (driver's ask, 2026-12-18)
        int[] st = Logbook.get(car.context()).shortTrips(System.currentTimeMillis());
        boolean bad = Logbook.tooManyShort(st);
        row(c, d, x + 24, y + 452, w - 48, "Short trips, last 7 days", st[1] == 0 ? Draw.DASH : st[0] + " of " + st[1], st[1] == 0 ? INFO : bad ? LOOK : OK);
        d.textWrap(c, x + 24, y + 486, w - 48, bad ? "No long drive this week: take one of 20 minutes or more, so the oil gets hot enough to clear moisture and the battery charges fully."
                : "Under " + Math.round(Logbook.SHORT_KM) + " km or " + Logbook.SHORT_MIN + " min counts as short.", 15, bad ? Pal.AMB2 : Pal.DIM, Draw.MED);
    }

    // ------------------------------------------------------------------ engine health
    private void engine(Canvas c, Draw d, float x, float y, float w, float h) {
        Obd o = car.obd;
        boolean live = o.state == Obd.LIVE;
        d.card(c, x, y, w, h, "ENGINE HEALTH CHECK", null, 0);
        codesBtn.setEmpty();
        if (!live) {
            d.textWrap(c, x + 24, y + 110, w - 48, "Connect the OBD dongle (Data › All data) with the ignition on. The check reads the engine computer's fuel trims, timing, catalyst and turbo temperatures, misfires, knock, cam timing and the check-engine light, and says what each means.", 20, Pal.SILVER, Draw.MED);
            return;
        }
        double mon = o.value(Elm.PID_MONITOR);
        double stft = o.value(Elm.PID_STFT), ltft = o.value(Elm.PID_LTFT), timing = o.value(Elm.PID_TIMING);
        double rail = o.value(Elm.PID_RAIL), cat = o.value(Elm.PID_CAT);
        double turbo = o.gwm(Elm.G_TURBO_C), vvt = o.gwm(Elm.G_VVT), vvtT = o.gwm(Elm.G_VVT_TGT);
        boolean mil = !Double.isNaN(mon) && ((int) mon >> 8 & 0x80) != 0;
        int codes = Double.isNaN(mon) ? -1 : ((int) mon >> 8) & 0x7F, incomplete = Double.isNaN(mon) ? -1 : (int) mon & 0xFF;
        double trim = Double.isNaN(stft) || Double.isNaN(ltft) ? Double.NaN : stft + ltft;
        String[][] rows = {
                {"Check-engine light", Double.isNaN(mon) ? Draw.DASH : mil ? "ON" : "off"},
                {"Stored fault codes", codes < 0 ? Draw.DASH : String.valueOf(codes)},
                {"Readiness (roadworthy) tests", incomplete < 0 ? Draw.DASH : incomplete == 0 ? "all complete" : incomplete + " not yet run"},
                {"Fuel trim short + long", Double.isNaN(trim) ? Draw.DASH : String.format(Locale.US, "%+.0f %%  (%+.0f / %+.0f)", trim, stft, ltft)},
                {"Misfires", Double.isNaN(car.misfires) ? Draw.DASH : String.valueOf(Math.round(car.misfires))},
                {"Knock retard (worst cylinder)", Double.isNaN(car.knockMax) ? Draw.DASH : String.format(Locale.US, "%.1f°", car.knockMax)},
                {"Intake cam timing", Double.isNaN(vvt) ? Draw.DASH : String.format(Locale.US, "%.1f° (target %s)", vvt, Double.isNaN(vvtT) ? Draw.DASH : String.format(Locale.US, "%.1f°", vvtT))},
                {"Catalyst temperature", Double.isNaN(cat) ? Draw.DASH : Math.round(cat) + " °C"},
                {"Turbo inlet (exhaust) temp", Double.isNaN(turbo) ? Draw.DASH : Math.round(turbo) + " °C"},
                {"Ignition timing", Double.isNaN(timing) ? Draw.DASH : String.format(Locale.US, "%.0f° before top", timing)},
                {"Fuel rail pressure", Double.isNaN(rail) ? Draw.DASH : String.format(Locale.US, "%.1f MPa", rail)},
                {"A/C refrigerant pressure", Double.isNaN(car.acKpa) ? Draw.DASH : String.format(Locale.US, "%.0f kPa", car.acKpa)}};
        int[] v = {
                Double.isNaN(mon) ? INFO : mil ? BAD : OK,
                codes < 0 ? INFO : codes == 0 ? OK : LOOK,
                incomplete < 0 ? INFO : incomplete == 0 ? OK : LOOK,
                Double.isNaN(trim) ? INFO : Math.abs(trim) <= 10 ? OK : Math.abs(trim) <= 20 ? LOOK : BAD,
                Double.isNaN(car.misfires) ? INFO : car.misfires == 0 ? OK : car.misfires < 20 ? LOOK : BAD,
                Double.isNaN(car.knockMax) ? INFO : car.knockMax < 3 ? OK : car.knockMax < 6 ? LOOK : BAD,
                Double.isNaN(vvt) || Double.isNaN(vvtT) ? INFO : Math.abs(vvt - vvtT) <= 3 ? OK : Math.abs(vvt - vvtT) <= 8 ? LOOK : BAD,
                Double.isNaN(cat) ? INFO : cat <= 900 ? OK : cat <= 1000 ? LOOK : BAD,
                Double.isNaN(turbo) ? INFO : turbo <= 950 ? OK : turbo <= 1000 ? LOOK : BAD,
                INFO, INFO, INFO};
        int worst = OK, n = 0;
        for (int k : v) if (k != INFO) { n++; if (k > worst) worst = k; }
        int toCheck = 0;
        for (int k : v) if (k == LOOK || k == BAD) toCheck++;
        String head = n == 0 ? "READING…" : worst == OK ? "ALL GOOD" : toCheck + " TO CHECK";
        // fault codes (moved here from Data, 2026-12-18): stored and pending, read only
        float bw = 170;
        TrailPage.flatButton(c, d, x + w - 24 - bw, y + 14, bw, 40, o.dtcState == Obd.DTC_WAITING ? "Reading…" : "Read fault codes", false, codesBtn);
        DrivePage.caps(c, d, x + w - 40 - bw, y + 38, head, n == 0 ? Pal.DIM : worst == OK ? Pal.GREEN : worst == LOOK ? Pal.WARN : Pal.RED);
        float rh = 36, ry = y + 82;
        for (int i = 0; i < rows.length; i++) row(c, d, x + 24, ry + i * rh, w - 48, rows[i][0], rows[i][1], v[i]);
        String codesTxt = o.codesText();
        boolean found = o.dtcState == Obd.DTC_DONE && !(o.dtcStored.isEmpty() && o.dtcPending.isEmpty());
        d.textFit(c, x + 24, y + h - 20, !codesTxt.isEmpty() ? codesTxt.replace('\n', ' ') : "Green fine · amber worth a look · red see a mechanic. Trims, timing and temperatures move with load: judge them warm, at idle or cruising.",
                14, w - 48, found ? Pal.WARN2 : Pal.DIM, Draw.MED, Draw.L);
    }

    // ------------------------------------------------------------------ bits
    private static void row(Canvas c, Draw d, float x, float y, float w, String label, String value, int verdict) {
        int dot = verdict == OK ? Pal.GREEN : verdict == LOOK ? Pal.WARN : verdict == BAD ? Pal.RED : Pal.FAINT;
        d.circle(c, x + 6, y - 6, 6, dot);
        d.text(c, x + 24, y, label, 18, Pal.SILVER, Draw.MED, Draw.L);
        boolean none = Draw.DASH.equals(value);
        d.textFit(c, x + w, y + 1, value, 22, w * 0.5f, none ? Pal.FAINT : verdict == BAD ? Pal.RED : Pal.TEXT, Draw.COND, Draw.R);
    }

    private static void verdictLine(Canvas c, Draw d, float x, float y, String text, int verdict) {
        int col = verdict == OK ? Pal.GREEN : verdict == LOOK ? Pal.WARN : verdict == BAD ? Pal.RED : Pal.DIM;
        d.circle(c, x + 8, y - 7, 8, col);
        d.text(c, x + 26, y, text, 22, col, Draw.MED, Draw.L);
    }

    static String ago(long at) {
        long m = (System.currentTimeMillis() - at) / 60000;
        return m < 1 ? "just now" : m < 60 ? m + " min ago" : m / 60 + " h ago";
    }
}
