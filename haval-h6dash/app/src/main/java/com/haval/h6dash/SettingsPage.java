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
    private final RectF shareBtn = new RectF(), updBtn = new RectF(), tripsBtn = new RectF();
    /** Asks, then resets every trip (MainActivity sets it). */
    Runnable resetTrips;
    private final RectF engBtn = new RectF(), cpSw = new RectF(), aaSw = new RectF(), heatSw = new RectF(), hotSw = new RectF(), leaveSw = new RectF(), openSw = new RectF(),
            belowM = new RectF(), belowP = new RectF(), seatM = new RectF(), seatP = new RectF(), expertBtn = new RectF();
    private final RectF[] expertOnR = {new RectF(), new RectF()};
    /** Drive mode at start: Off, Normal, Eco (Auto.START_MODES). */
    private final RectF[] startModeR = {new RectF(), new RectF(), new RectF()};
    /** The car's own two (also on the centre screen), then the cluster designs it doesn't offer. */
    private static final int[] THEMES = {1, 2, 3, 4, 8};
    private final RectF[] themeR = rects(THEMES.length);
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
        if (shareBtn.contains(x, y)) { if (PhoneShare.open()) PhoneShare.stop(); else PhoneShare.start(car.context()); return true; }
        if (updBtn.contains(x, y)) { Updater.tap(car); return true; }
        if (tripsBtn.contains(x, y)) { if (resetTrips != null) resetTrips.run(); return true; }
        for (int i = 0; i < THEMES.length; i++) if (themeR[i].contains(x, y)) {
            if (Controls.moreTheme(THEMES[i])) k.clusterTheme(THEMES[i]);
            else for (ThemeBridge.Theme t : themes) if (t.id == THEMES[i]) { k.theme(t); break; }
            return true;
        }
        if (cpSw.contains(x, y)) { Integer cur = car.carplayWireless; k.projection(Car.K_CARPLAY_WIRELESS, cur == null || cur == 0); return true; }
        if (aaSw.contains(x, y)) { Integer cur = car.androidAuto; k.projection(Car.K_ANDROID_AUTO, cur == null || cur == 0); return true; }
        for (int i = 0; i < startModeR.length; i++)
            if (startModeR[i].contains(x, y)) { p.edit().putInt(Auto.K_START_MODE, Auto.START_MODES[i]).apply(); return true; }
        if (heatSw.contains(x, y)) { flip(Auto.K_HEAT); return true; }
        if (openSw.contains(x, y)) { car.prefs.edit().putBoolean(AutoService.K_OPEN, !AutoService.openOn(car.prefs)).apply(); return true; }
        if (leaveSw.contains(x, y)) { car.prefs.edit().putBoolean(Auto.K_LEAVE, !Auto.leaveOn(car.prefs)).apply(); return true; }
        if (hotSw.contains(x, y)) { car.prefs.edit().putBoolean(Auto.K_HOT, !Auto.hotOn(car.prefs)).apply(); return true; }
        if (belowM.contains(x, y) || belowP.contains(x, y)) {
            p.edit().putInt(Auto.K_HEAT_BELOW, Math.max(Auto.BELOW_MIN, Math.min(Auto.BELOW_MAX, Auto.below(p) + (belowP.contains(x, y) ? 1 : -1)))).apply(); return true;
        }
        if (seatM.contains(x, y) || seatP.contains(x, y)) {
            p.edit().putInt(Auto.K_HEAT_STEP, Math.max(1, Math.min(Auto.HEAT_STEP_MAX, Auto.heatStep(p) + (seatP.contains(x, y) ? 1 : -1)))).apply(); return true;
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
        L.i("auto: " + key + (on ? " on" : " off"));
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
        theme(c, d, 32, 80, 560, 176);
        projection(c, d, 32, 276, 560, 336);
        auto(c, d, 612, 80, 600, 532);
        drive(c, d, 1232, 80, 656, 532);
    }

    // ------------------------------------------------------------------ pieces
    /** A switch as on the board: red when on. */
    static void toggle(Canvas c, Draw d, float xr, float cy, Boolean on, RectF out) {
        float w = 72, h = 40, x = xr - w, y = cy - h / 2;
        boolean lit = on != null && on;
        d.rect(c, x, y, w, h, h / 2, lit ? Pal.AMB : on == null ? Pal.TRACK : Pal.BLUE);
        d.circle(c, lit ? x + w - h / 2 : x + h / 2, cy, h / 2 - 5, on == null ? Pal.CARD : 0xFFF6EFE2);
        out.set(x - 40, cy - 32, xr + 12, cy + 32);   // 64 px tall; switch rows sit 64 px apart (docs/UX.md)
    }

    static void stepper(Canvas c, Draw d, float xr, float cy, String v, RectF minus, RectF plus) {
        float bw = 56;
        d.circle(c, xr - bw / 2, cy, 26, Pal.CARD2);
        d.text(c, xr - bw / 2, cy + 10, "+", 28, Pal.TEXT, Draw.MED, Draw.C);
        plus.set(xr - bw - 8, cy - 38, xr + 8, cy + 38);
        float vx = xr - bw - 70;
        d.text(c, vx, cy + 11, v, 30, Pal.TEXT, Draw.COND, Draw.C);
        float mc = vx - (xr - bw / 2 - vx);   // the minus as far left of the value as the plus is right of it
        d.circle(c, mc, cy, 26, Pal.CARD2);
        d.text(c, mc, cy + 10, "−", 28, Pal.TEXT, Draw.MED, Draw.C);
        minus.set(mc - bw / 2 - 8, cy - 38, mc + bw / 2 + 8, cy + 38);
    }

    private static void pill(Canvas c, Draw d, float x, float y, float w, float h, String label, boolean lit, RectF out) {
        d.rect(c, x, y, w, h, h / 2.4f, lit ? Pal.AMB_FILL : Pal.CARD2);
        if (lit) d.rectS(c, x, y, w, h, h / 2.4f, 0, Pal.AMB, 1.5f);
        d.textFit(c, x + w / 2, y + h / 2 + 8, label, 21, w - 12, Pal.TEXT, Draw.MED, Draw.C);
        out.set(x - 4, y - 4, x + w + 4, y + h + 4);
    }

    private static String note(Controls k, String... prefixes) {
        if (System.currentTimeMillis() - k.lastAt >= 15000) return null;
        for (String p : prefixes) if (k.last.startsWith(p)) return k.last;
        return null;
    }

    // ------------------------------------------------------------------ cards
    private void theme(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "CLUSTER THEME", null, 0);
        for (RectF r : themeR) r.setEmpty();
        int n = themes.size(), chosen = Controls.clusterTheme(car.prefs);
        float bw = (w - 48 - 8 * (THEMES.length - 1)) / THEMES.length;
        for (int i = 0; n > 0 && i < THEMES.length; i++)
            pill(c, d, x + 24 + i * (bw + 8), y + 56, bw, 56, Controls.clusterName(THEMES[i]), THEMES[i] == (chosen != 0 ? chosen : curTheme), themeR[i]);
        Controls k = car.controls;
        String nt = note(k, "Theme");
        String msg = nt != null ? nt : n == 0 ? (car.demo ? "Themes need the car." : car.themes.status())
                : !k.enabled() ? "Controls are switched off on Data > Test bench."
                : "Planet and Orange also change the centre screen, after a restart. Sand, Dials and Blue only change the cluster.";
        d.wrap(c, x + 24, y + (n == 0 ? 76 : 140), w - 48, msg, 15, nt != null ? Pal.AMB2 : Pal.SILVER, Draw.MED, 20);
    }

    private void projection(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "PHONE PROJECTION", null, 0);
        Integer aa = car.androidAuto, cp = car.carplayWireless;
        d.text(c, x + 24, y + 90, "Android Auto", 22, Pal.TEXT, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 82, aa == null ? null : aa == 1, aaSw);
        d.text(c, x + 24, y + 154, "Wireless CarPlay", 22, Pal.TEXT, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 146, cp == null ? null : cp == 1, cpSw);
        Controls k = car.controls;
        String nt = note(k, "Wireless CarPlay", "Android Auto");
        // logs to the phone and updates (2026-12-19): their status takes the note's place while there is one
        boolean sharing = PhoneShare.open();
        String st = sharing ? PhoneShare.status : !Updater.status.isEmpty() ? Updater.status : PhoneShare.status;
        if (nt == null && !st.isEmpty()) nt = st;
        // one line: the latest status, else the hint (docs/UX.md)
        d.textFit(c, x + 24, y + 194, nt != null ? nt : !k.enabled() ? "Controls are off (Vehicle › Test)."
                : "Takes effect after a restart (car off, then on).", 18, w - 48, nt != null ? Pal.AMB2 : Pal.SILVER, Draw.MED, Draw.L);
        float bw = (w - 48 - 12) / 2, by = y + h - 130;
        TrailPage.flatButton(c, d, x + 24, by, bw, 56, "Engineer mode", false, engBtn);
        TrailPage.flatButton(c, d, x + 36 + bw, by, bw, 56, "Reset all trips", false, tripsBtn);
        TrailPage.flatButton(c, d, x + 24, by + 66, bw, 56, sharing ? "Stop sending" : "Send logs", sharing, shareBtn);
        TrailPage.flatButton(c, d, x + 36 + bw, by + 66, bw, 56, Updater.busy ? "Working…" : Updater.offerUrl != null ? "Install update" : "Updates", Updater.offerUrl != null, updBtn);
    }

    private void auto(Canvas c, Draw d, float x, float y, float w, float h) {
        android.content.SharedPreferences p = car.prefs;
        d.card(c, x, y, w, h, "AUTOMATIC, ONCE A DRIVE", null, 0);
        boolean heat = Auto.heatOn(p);
        int sm = Auto.startMode(p);
        d.text(c, x + 24, y + 88, "Drive mode at start", 19, Pal.TEXT, Draw.MED, Draw.L);
        String[] smL = {"Off", "Normal", "Eco"};
        float cw = 84, cg = 8, cx0 = x + w - 24 - 3 * cw - 2 * cg;
        for (int i = 0; i < 3; i++) small(c, d, cx0 + i * (cw + cg), y + 82 - 18, cw, smL[i], sm == Auto.START_MODES[i], startModeR[i]);
        d.text(c, x + 24, y + 150, "Automatic seat heating", 19, Pal.TEXT, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 144, heat, heatSw);
        d.text(c, x + 44, y + 208, "below", 18, Pal.SILVER, Draw.MED, Draw.L);
        stepper(c, d, x + w - 24, y + 202, Auto.below(p) + " °C", belowM, belowP);
        d.text(c, x + 44, y + 270, "3, 2, 1, off: each", 18, Pal.SILVER, Draw.MED, Draw.L);
        stepper(c, d, x + w - 24, y + 264, Auto.heatStep(p) + " min", seatM, seatP);
        d.text(c, x + 24, y + 330, "Hot-day air dump", 19, Pal.TEXT, Draw.MED, Draw.L);
        // descriptions stop short of the switch on their right (w - 48 - its 72 px and a 24 px gap)
        d.textFit(c, x + 24, y + 354, car.roofFitted ? "Above 30 °C, parked: the sunroof tilts for a minute, then closes." : "Needs a sunroof.", 15, w - 144, Pal.DIM, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 324, Auto.hotOn(p), hotSw);
        d.text(c, x + 24, y + 400, "Close all when leaving", 19, Pal.TEXT, Draw.MED, Draw.L);
        String ln = p.getString(Auto.K_LEAVE_NOTE, "");
        d.textFit(c, x + 24, y + 424, ln.isEmpty() ? "Engine off: windows, sunroof and sunshade close in 3 s." : ln + ".", 15, w - 144, Pal.DIM, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 394, Auto.leaveOn(p), leaveSw);
        d.text(c, x + 24, y + 470, "Open H6 Dash at start", 19, Pal.TEXT, Draw.MED, Draw.L);
        toggle(c, d, x + w - 24, y + 464, AutoService.openOn(p), openSw);
        d.textFit(c, x + 24, y + h - 22, (Auto.last.isEmpty() ? "At each start, parked." : "Last: " + Auto.last + ".") + " Runs in the background too.",
                15, w - 48, Pal.SILVER, Draw.MED, Draw.L);
    }

    private void drive(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, null, null, 0);
        d.cardTitle(c, x, y, "DRIVE SETTINGS", Pal.AMB);   // drawn once, in red
        Controls k = car.controls;
        String nt = note(k, "Drive mode", "Steering", "Auto stop-start", "Stability", "Expert");
        DrivePage.caps(c, d, x + w - 24, y + 38, nt != null ? (k.lastOk > 0 ? "CAR CONFIRMED" : k.lastOk == 0 ? "SENDING" : "NOT SENT")
                : k.enabled() ? "THE CAR CONFIRMS IN A FEW SECONDS" : "CONTROLS OFF", nt != null && k.lastOk > 0 ? Pal.GREEN : nt != null && k.lastOk < 0 ? Pal.RED : Pal.DIM);
        // modes, two rows of three
        float mw = (w - 48 - 2 * 10) / 3, mh = 52;
        for (int i = 0; i < Car.MODES.length; i++) {
            float mx = x + 24 + (i % 3) * (mw + 10), my = y + 56 + (i / 3) * (mh + 10);
            pill(c, d, mx, my, mw, mh, TrailPage.cap(Car.MODE_NAMES[i]), car.driveMode == Car.MODES[i], modeR[i]);
        }
        float ry = y + 60 + 2 * (mh + 10) + 40;
        // steering
        d.text(c, x + 24, ry + 7, "Steering", 19, Pal.TEXT, Draw.MED, Draw.L);
        float px = x + w - 24;
        for (int i = Car.STEER.length - 1; i >= 0; i--) {
            float pw = 30 + d.width(Car.STEER_NAMES[i], 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, Car.STEER_NAMES[i], car.steering != null && car.steering == Car.STEER[i], steerR[i]);
            px -= 8;
        }
        d.line(c, x + 24, ry + 31, x + w - 24, ry + 31, Pal.EDGE, 1);
        ry += 62;
        d.text(c, x + 24, ry + 7, "Auto stop-start", 19, Pal.TEXT, Draw.MED, Draw.L);
        px = x + w - 24;
        for (int i = 1; i >= 0; i--) {
            String lab = i == 0 ? "On" : "Off";
            float pw = 30 + d.width(lab, 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, lab, car.stopStart != null && car.stopStart == (i == 0 ? 1 : 0), ssR[i]);
            px -= 8;
        }
        d.line(c, x + 24, ry + 31, x + w - 24, ry + 31, Pal.EDGE, 1);
        ry += 62;
        d.text(c, x + 24, ry + 7, "Stability (ESP)", 19, Pal.TEXT, Draw.MED, Draw.L);   // shorter: it touched its chips
        boolean armed = espArmed != 0 && System.currentTimeMillis() - espArmed <= DrivePage.ESP_CONFIRM_MS;
        px = x + w - 24;
        for (int i = Car.ESP.length - 1; i >= 0; i--) {
            String lab = Car.ESP[i] == 2 ? (armed ? "Tap again: all off" : "All off (tap twice)") : Car.ESP_NAMES[i];
            float pw = 30 + d.width(lab, 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, lab, car.espMode != null && car.espMode == Car.ESP[i], espR[i]);
            px -= 8;
        }
        d.line(c, x + 24, ry + 31, x + w - 24, ry + 31, Pal.EDGE, 1);
        ry += 62;
        d.text(c, x + 24, ry + 7, "Expert mode", 19, Pal.TEXT, Draw.MED, Draw.L);
        px = x + w - 24;
        for (int i = 1; i >= 0; i--) {
            String lab = i == 0 ? "On" : "Off";
            float pw = 30 + d.width(lab, 16, Draw.MED);
            px -= pw;
            small(c, d, px, ry - 18, pw, lab, car.expertOn == (i == 0), expertOnR[i]);
            px -= 8;
        }
        d.line(c, x + 24, ry + 31, x + w - 24, ry + 31, Pal.EDGE, 1);
        ry += 62;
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
        float h = 46;   // rows sit 62 apart, so the target fills the row (docs/UX.md)
        float yy = y - 5;
        d.rect(c, x, yy, w, h, h / 2, lit ? Pal.AMB_FILL : Pal.CARD2);
        if (lit) d.rectS(c, x, yy, w, h, h / 2, 0, Pal.AMB, 1.5f);
        d.text(c, x + w / 2, yy + 30, label, 16, Pal.TEXT, Draw.MED, Draw.C);
        out.set(x - 4, yy - 8, x + w + 4, yy + h + 8);
    }
}
