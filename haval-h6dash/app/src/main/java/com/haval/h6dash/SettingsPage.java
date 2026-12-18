package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Vehicle "Settings", laid out as the concept board (2026-12-17): theme and phone projection |
 * automations and service | drive settings. Every change goes through Controls, as on the other
 * tabs; the car's raw settings are on the "Car settings" sub-tab (VehiclePage).
 */
final class SettingsPage extends Page {
    private final Car car;
    private final Launcher launcher;
    private final RectF engBtn = new RectF(), cpSw = new RectF(), aaSw = new RectF(), modeSw = new RectF(), heatSw = new RectF(),
            belowM = new RectF(), belowP = new RectF(), seatM = new RectF(), seatP = new RectF(), expertBtn = new RectF();
    private final RectF[] expertOnR = {new RectF(), new RectF()};
    private final RectF[] themeR = { new RectF(), new RectF(), new RectF(), new RectF() };
    private final ThemeBridge.Theme[] themeAt = new ThemeBridge.Theme[4];
    private final RectF[] modeR = rects(Car.MODES.length), steerR = rects(Car.STEER.length), ssR = rects(2), espR = rects(Car.ESP.length), presetR = rects(3);
    private long espArmed;
    // themes come over the binder: read off the drawing thread, every few seconds
    private volatile List<ThemeBridge.Theme> themes = new ArrayList<ThemeBridge.Theme>();
    private volatile int curTheme = -1;
    private volatile long themesAt;
    private volatile boolean reading;

    SettingsPage(Car car, Launcher launcher) { super("Settings"); this.car = car; this.launcher = launcher; }

    private static RectF[] rects(int n) { RectF[] r = new RectF[n]; for (int i = 0; i < n; i++) r[i] = new RectF(); return r; }


    @Override boolean tap(float x, float y) {
        Controls k = car.controls;
        android.content.SharedPreferences p = car.prefs;
        if (engBtn.contains(x, y)) { if (launcher != null) launcher.openEngineer(); return true; }
        for (int i = 0; i < themeAt.length; i++) if (themeAt[i] != null && themeR[i].contains(x, y)) { k.theme(themeAt[i]); return true; }
        if (cpSw.contains(x, y)) { Integer cur = car.carplayWireless; k.projection(Car.K_CARPLAY_WIRELESS, cur == null || cur == 0); return true; }
        if (aaSw.contains(x, y)) { Integer cur = car.androidAuto; k.projection(Car.K_ANDROID_AUTO, cur == null || cur == 0); return true; }
        if (modeSw.contains(x, y)) { flip(Auto.K_MODE); return true; }
        if (heatSw.contains(x, y)) { flip(Auto.K_HEAT); return true; }
        if (belowM.contains(x, y) || belowP.contains(x, y)) {
            p.edit().putInt(Auto.K_HEAT_BELOW, Math.max(Auto.BELOW_MIN, Math.min(Auto.BELOW_MAX, Auto.below(p) + (belowP.contains(x, y) ? 1 : -1)))).apply(); return true;
        }
        if (seatM.contains(x, y) || seatP.contains(x, y)) {
            p.edit().putInt(Auto.K_HEAT_SEAT, Math.max(1, Math.min(3, Auto.seatLevel(p) + (seatP.contains(x, y) ? 1 : -1)))).apply(); return true;
        }
        for (int i = 0; i < modeR.length; i++)
            if (modeR[i].contains(x, y)) { k.setting("Drive mode " + Car.MODE_NAMES[i], Car.F_DRIVE_MODE, Car.MODES[i]); return true; }
        for (int i = 0; i < steerR.length; i++)
            if (steerR[i].contains(x, y)) { k.setting("Steering " + Car.STEER_NAMES[i], Car.F_STEERING, Car.STEER[i]); return true; }
        for (int i = 0; i < 2; i++)
            if (ssR[i].contains(x, y)) { k.setting("Auto stop-start " + (i == 0 ? "on" : "off"), Car.F_STOP_START, i == 0 ? 1 : 0); return true; }
        for (int i = 0; i < presetR.length; i++)
            if (presetR[i].contains(x, y)) { espArmed = 0; k.expertPreset(i); return true; }
        for (int i = 0; i < 2; i++) if (expertOnR[i].contains(x, y)) { espArmed = 0; k.expert(i == 0); return true; }
        if (expertBtn.contains(x, y)) { espArmed = 0; if (launcher != null) launcher.openExpert(); return true; }
        for (int i = 0; i < espR.length; i++)
            if (espR[i].contains(x, y)) {
                long now = System.currentTimeMillis();
                if (Car.ESP[i] == 2 && now - espArmed > DrivePage.ESP_CONFIRM_MS) { espArmed = now; return true; }   // first tap only arms it
                espArmed = 0;
                k.setting("Stability control " + Car.ESP_NAMES[i].toLowerCase(Locale.ROOT), Car.F_ESP_MODE, Car.ESP[i]);
                return true;
            }
        espArmed = 0;
        return false;
    }

    private void flip(String key) {
        boolean on = !car.prefs.getBoolean(key, false);
        car.prefs.edit().putBoolean(key, on).apply();
        android.util.Log.i(Pal.TAG, "auto: " + key + (on ? " on" : " off"));
        if (on) AutoService.kick(car.context());
    }

    private void readThemes() {
        if (reading || System.currentTimeMillis() - themesAt < 3000) return;
        reading = true;
        new Thread(new Runnable() { public void run() {
            try { themes = car.themes.themes(); curTheme = car.themes.current(); }
            catch (Throwable ignore) {}
            finally { themesAt = System.currentTimeMillis(); reading = false; }
        }}, "h6dash-themes").start();
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        readThemes();
        theme(c, d, 32, 80, 560, 200);
        projection(c, d, 32, 300, 560, 312);
        auto(c, d, 612, 80, 600, 300);
        service(c, d, 612, 400, 600, 212);
        drive(c, d, 1232, 80, 656, 532);
    }

    // ------------------------------------------------------------------ pieces
    /** A switch as on the board: red when on. */
    static void toggle(Canvas c, Draw d, float xr, float cy, Boolean on, RectF out) {
        float w = 60, h = 34, x = xr - w, y = cy - h / 2;
        boolean lit = on != null && on;
        d.rect(c, x, y, w, h, h / 2, lit ? Pal.AMB : on == null ? Pal.TRACK : Pal.BLUE);
        d.circle(c, lit ? x + w - h / 2 : x + h / 2, cy, h / 2 - 4, on == null ? Pal.CARD : 0xFFF6EFE2);
        out.set(x - 30, y - 12, xr + 10, y + h + 12);
    }

    static void stepper(Canvas c, Draw d, float xr, float cy, String v, RectF minus, RectF plus) {
        float bw = 52;
        d.circle(c, xr - bw / 2, cy, 22, Pal.CARD2);
        d.text(c, xr - bw / 2, cy + 8, "+", 22, Pal.TEXT, Draw.MED, Draw.C);
        plus.set(xr - bw - 6, cy - 30, xr + 6, cy + 30);
        float vx = xr - bw - 70;
        d.text(c, vx, cy + 11, v, 30, Pal.TEXT, Draw.COND, Draw.C);
        float mc = vx - (xr - bw / 2 - vx);   // the minus as far left of the value as the plus is right of it
        d.circle(c, mc, cy, 22, Pal.CARD2);
        d.text(c, mc, cy + 8, "−", 22, Pal.TEXT, Draw.MED, Draw.C);
        minus.set(mc - bw / 2 - 6, cy - 30, mc + bw / 2 + 6, cy + 30);
    }

    private static void pill(Canvas c, Draw d, float x, float y, float w, float h, String label, boolean lit, RectF out) {
        d.rect(c, x, y, w, h, h / 2.4f, lit ? Pal.AMB_FILL : Pal.CARD2);
        if (lit) d.rectS(c, x, y, w, h, h / 2.4f, 0, Pal.AMB, 1.5f);
        d.textFit(c, x + w / 2, y + h / 2 + 7, label, 18, w - 12, Pal.TEXT, Draw.MED, Draw.C);
        out.set(x, y, x + w, y + h);
    }

    private static String note(Controls k, String... prefixes) {
        if (System.currentTimeMillis() - k.lastAt >= 15000) return null;
        for (String p : prefixes) if (k.last.startsWith(p)) return k.last;
        return null;
    }

    // ------------------------------------------------------------------ cards
    private void theme(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "THEME · HEAD UNIT AND CLUSTER", null, 0);
        List<ThemeBridge.Theme> list = themes;
        for (int i = 0; i < themeAt.length; i++) { themeAt[i] = null; themeR[i].setEmpty(); }
        int n = Math.min(themeAt.length, list.size());
        float bw = n == 0 ? 0 : (w - 48 - 12 * (n - 1)) / n;
        for (int i = 0; i < n; i++) {
            ThemeBridge.Theme t = list.get(i);
            pill(c, d, x + 24 + i * (bw + 12), y + 56, bw, 56, ThemeBridge.label(t), t.id == curTheme, themeR[i]);
            themeAt[i] = t;
        }
        Controls k = car.controls;
        String nt = note(k, "Theme");
        String msg = nt != null ? nt : n == 0 ? (car.demo ? "Themes need the car." : car.themes.status())
                : !k.enabled() ? "Controls are switched off on Data > Test bench."
                : "The car's theme takes effect after the head unit restarts. H6 Dash day / night: tap the clock.";
        d.wrap(c, x + 24, y + (n == 0 ? 76 : 140), w - 48, msg, 15, nt != null ? Pal.AMB2 : Pal.SILVER, Draw.MED, 20);
    }

    private void projection(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "PHONE PROJECTION", null, 0);
        Integer aa = car.androidAuto, cp = car.carplayWireless;
        d.text(c, x + 24, y + 86, "Android Auto", 19, Pal.TEXT, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 80, aa == null ? null : aa == 1, aaSw);
        d.text(c, x + 24, y + 136, "Wireless CarPlay", 19, Pal.TEXT, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 130, cp == null ? null : cp == 1, cpSw);
        Controls k = car.controls;
        String nt = note(k, "Wireless CarPlay", "Android Auto");
        d.wrap(c, x + 24, y + 186, w - 48, nt != null ? nt : !k.enabled() ? "Controls are switched off on Data > Test bench. Wired CarPlay is always on."
                : "Takes effect after the head unit restarts (car off, then on).", 15, nt != null ? Pal.AMB2 : Pal.SILVER, Draw.MED, 20);
        TrailPage.flatButton(c, d, x + 24, y + h - 66, w - 48, 46, "Engineer mode", false, engBtn);
    }

    private void auto(Canvas c, Draw d, float x, float y, float w, float h) {
        android.content.SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "AUTOMATIC, ONCE A DRIVE", null, 0);
        int saved = Auto.savedMode(p);
        boolean mode = Auto.modeOn(p), heat = Auto.heatOn(p);
        d.text(c, x + 24, y + 84, "Remember drive mode" + (mode && Auto.validMode(saved) ? " (" + car.modeName(saved) + ")" : ""), 19, Pal.TEXT, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 78, mode, modeSw);
        d.text(c, x + 24, y + 130, "Automatic seat heating", 19, Pal.TEXT, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 124, heat, heatSw);
        d.text(c, x + 24, y + 180, "below", 18, Pal.SILVER, Draw.MED, Draw.L);
        stepper(c, d, x + w - 24, y + 174, Auto.below(p) + " °C", belowM, belowP);
        d.text(c, x + 24, y + 230, "seat level", 18, Pal.SILVER, Draw.MED, Draw.L);
        stepper(c, d, x + w - 24, y + 224, String.valueOf(Auto.seatLevel(p)), seatM, seatP);
        d.textFit(c, x + 24, y + h - 22, (Auto.last.isEmpty() ? "At each start, parked." : "Last: " + Auto.last + ".") + " Runs in the background too.",
                15, w - 48, Pal.SILVER, Draw.MED, Draw.L);
    }

    private void service(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SERVICE", null, 0);
        Integer s = car.serviceKm, o = car.overdueKm;
        String big = o != null ? Draw.grouped(o) : s != null ? Draw.grouped(s) : Draw.DASH;
        float bw = d.text(c, x + 24, y + 104, big, 56, o != null ? Pal.RED : s != null && s < 1000 ? Pal.WARN2 : s == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 24 + bw + 10, y + 104, o != null ? "km overdue" : s != null ? "km to service" : "not reported", 18, Pal.SILVER, Draw.MED, Draw.L);
        // a 15 000 km interval, as the car's own service reminder counts down
        d.bar(c, x + 24, y + 124, w - 48, 8, o != null ? 1 : s == null ? Double.NaN : 1 - Math.min(1, s / 15000.0), o != null ? Pal.RED : Pal.BLUE);
        d.text(c, x + 24, y + h - 30, "Odometer", 19, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24, y + h - 28, Draw.grouped(car.odoKm) + " km", 28, Pal.TEXT, Draw.COND, Draw.R);
    }

    private void drive(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "DRIVE SETTINGS", null, 0);
        d.text(c, x + 24, y + 38, "DRIVE SETTINGS", 14, Pal.AMB, Draw.MED, Draw.L, 2.5f);
        Controls k = car.controls;
        String nt = note(k, "Drive mode", "Steering", "Auto stop-start", "Stability", "Expert");
        DrivePage.caps(c, d, x + w - 24, y + 38, nt != null ? (k.lastOk > 0 ? "CAR CONFIRMED" : k.lastOk == 0 ? "SENDING" : "NOT SENT")
                : k.enabled() ? "THE CAR CONFIRMS IN A FEW SECONDS" : "CONTROLS OFF", nt != null && k.lastOk > 0 ? Pal.GREEN : nt != null && k.lastOk < 0 ? Pal.RED : Pal.DIM);
        // modes, two rows of three
        float mw = (w - 48 - 2 * 10) / 3, mh = 46;
        for (int i = 0; i < Car.MODES.length; i++) {
            float mx = x + 24 + (i % 3) * (mw + 10), my = y + 56 + (i / 3) * (mh + 10);
            pill(c, d, mx, my, mw, mh, TrailPage.cap(Car.MODE_NAMES[i]), car.driveMode == Car.MODES[i], modeR[i]);
        }
        float ry = y + 56 + 2 * (mh + 10) + 34;
        // steering
        d.text(c, x + 24, ry + 7, "Steering", 19, Pal.TEXT, Draw.MED, Draw.L);
        float px = x + w - 24;
        for (int i = Car.STEER.length - 1; i >= 0; i--) {
            float pw = 30 + d.width(Car.STEER_NAMES[i], 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, Car.STEER_NAMES[i], car.steering != null && car.steering == Car.STEER[i], steerR[i]);
            px -= 8;
        }
        d.line(c, x + 24, ry + 26, x + w - 24, ry + 26, Pal.EDGE, 1);
        ry += 54;
        d.text(c, x + 24, ry + 7, "Auto stop-start", 19, Pal.TEXT, Draw.MED, Draw.L);
        px = x + w - 24;
        for (int i = 1; i >= 0; i--) {
            String lab = i == 0 ? "On" : "Off";
            float pw = 30 + d.width(lab, 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, lab, car.stopStart != null && car.stopStart == (i == 0 ? 1 : 0), ssR[i]);
            px -= 8;
        }
        d.line(c, x + 24, ry + 26, x + w - 24, ry + 26, Pal.EDGE, 1);
        ry += 54;
        d.text(c, x + 24, ry + 7, "Stability control (ESP)", 19, Pal.TEXT, Draw.MED, Draw.L);
        boolean armed = espArmed != 0 && System.currentTimeMillis() - espArmed <= DrivePage.ESP_CONFIRM_MS;
        px = x + w - 24;
        for (int i = Car.ESP.length - 1; i >= 0; i--) {
            String lab = Car.ESP[i] == 2 ? (armed ? "Tap again: all off" : "All off (tap twice)") : Car.ESP_NAMES[i];
            float pw = 30 + d.width(lab, 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, lab, car.espMode != null && car.espMode == Car.ESP[i], espR[i]);
            px -= 8;
        }
        d.line(c, x + 24, ry + 26, x + w - 24, ry + 26, Pal.EDGE, 1);
        ry += 54;
        d.text(c, x + 24, ry + 7, "Expert mode", 19, Pal.TEXT, Draw.MED, Draw.L);
        px = x + w - 24;
        for (int i = 1; i >= 0; i--) {
            String lab = i == 0 ? "On" : "Off";
            float pw = 30 + d.width(lab, 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, lab, car.expertOn == (i == 0), expertOnR[i]);
            px -= 8;
        }
        d.line(c, x + 24, ry + 26, x + w - 24, ry + 26, Pal.EDGE, 1);
        ry += 54;
        d.text(c, x + 24, ry + 7, "Mode preset", 19, Pal.TEXT, Draw.MED, Draw.L);
        px = x + w - 24;
        String eb = "Open in car";
        float ew = 30 + d.width(eb, 16, Draw.MED);
        px -= ew;
        small(c, d, px, ry - 18, ew, eb, false, expertBtn);
        px -= 14;
        for (int i = 2; i >= 0; i--) {
            String lab = "Preset " + (i + 1);
            float pw = 30 + d.width(lab, 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, lab, car.expertOn && car.expertSelect == i, presetR[i]);
            px -= 8;
        }
        d.textFit(c, x + 24, y + h - 22, nt != null ? nt : "Tap the drive-mode chip in the header to name a mode number the car sends.", 15, w - 48,
                nt != null ? (k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB2 : Pal.RED) : Pal.SILVER, Draw.MED, Draw.L);
    }

    private static void small(Canvas c, Draw d, float x, float y, float w, String label, boolean lit, RectF out) {
        float h = 36;
        d.rect(c, x, y, w, h, h / 2, lit ? Pal.AMB_FILL : Pal.CARD2);
        if (lit) d.rectS(c, x, y, w, h, h / 2, 0, Pal.AMB, 1.5f);
        d.text(c, x + w / 2, y + 24, label, 16, Pal.TEXT, Draw.MED, Draw.C);
        out.set(x - 3, y - 10, x + w + 3, y + h + 10);
    }
}
