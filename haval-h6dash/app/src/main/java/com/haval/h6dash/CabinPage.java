package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * "Cabin": windows, sunroof and shade (with open all / close all), the comfort switches from the
 * car's side menu (the warning lights are on the header chip). Everything that changes the car goes through
 * Controls (its allow-list, the Controls on/off switch, and a read-back); with Controls off the
 * buttons only say so. Open all and Close all take a second tap within a few seconds.
 */
final class CabinPage extends Page {
    static final float TOP = 80, BOT = Pal.CY1;
    static final long CONFIRM_MS = 5000;

    private final Car car;
    // Hit areas, filled in by draw() (design units).
    private final RectF[] winOpen = new RectF[4], winClose = new RectF[4];
    private final RectF[] roofBtn = new RectF[4], shadeBtn = new RectF[3];
    private final RectF allOpen = new RectF(), allClose = new RectF(), ctlBtn = new RectF();
    private final RectF hudPill = new RectF(), wpcPill = new RectF(), ambPill = new RectF(), dynPill = new RectF();
    private final RectF hMinus = new RectF(), hPlus = new RectF(), bMinus = new RectF(), bPlus = new RectF();
    private final RectF gateBtn = new RectF();
    private final RectF aMinus = new RectF(), aPlus = new RectF();
    private final RectF[] swatch = new RectF[Car.AMB_VALUES.length];
    { for (int i = 0; i < swatch.length; i++) swatch[i] = new RectF(); }
    static final String[] ROOF_LABELS = {"Tilt", "Open", "Close", "Stop"};
    static final int[] ROOF_VALUES = {Car.ROOF_TILT, Car.ROOF_OPEN, Car.ROOF_CLOSE, Car.ROOF_STOP};
    static final String[] SHADE_LABELS = {"Open", "Close", "Stop"};
    static final int[] SHADE_VALUES = {Car.ROOF_OPEN, Car.ROOF_CLOSE, Car.ROOF_STOP};
    /** Which "all" button was tapped once (1 open, 2 close) and when. */
    private int armed;
    private long armedAt;

    CabinPage(Car car) {
        super("Cabin");
        this.car = car;
        for (int i = 0; i < 4; i++) { winOpen[i] = new RectF(); winClose[i] = new RectF(); roofBtn[i] = new RectF(); }
        for (int i = 0; i < 3; i++) shadeBtn[i] = new RectF();
    }

    private boolean armed(int which) { return armed == which && System.currentTimeMillis() - armedAt < CONFIRM_MS; }

    @Override boolean tap(float x, float y) {
        Controls k = car.controls;
        if (ctlBtn.contains(x, y)) { k.setEnabled(!k.enabled()); return true; }
        for (int i = 0; i < 4; i++) {
            String w = Car.WIN_NAMES[i] + " window";
            if (winOpen[i].contains(x, y)) { k.setting(w + " open", Car.F_WIN[i], Car.WIN_OPEN); return true; }
            if (winClose[i].contains(x, y)) { k.setting(w + " close", Car.F_WIN[i], Car.WIN_CLOSE); return true; }
        }
        for (int i = 0; i < 4; i++) {
            if (roofBtn[i].contains(x, y)) { k.setting("Sunroof " + ROOF_LABELS[i].toLowerCase(java.util.Locale.ROOT), Car.F_ROOF, ROOF_VALUES[i]); return true; }
        }
        for (int i = 0; i < 3; i++) {
            if (shadeBtn[i].contains(x, y)) { k.setting("Sunshade " + SHADE_LABELS[i].toLowerCase(java.util.Locale.ROOT), Car.F_SHADE, SHADE_VALUES[i]); return true; }
        }
        if (allOpen.contains(x, y) || allClose.contains(x, y)) {
            int which = allOpen.contains(x, y) ? 1 : 2;
            if (!k.enabled()) { k.allOpenings(which == 1); return true; }   // reports "Controls are off"
            if (armed(which)) { armed = 0; k.allOpenings(which == 1); }
            else { armed = which; armedAt = System.currentTimeMillis(); }
            return true;
        }
        if (hudPill.contains(x, y)) { flip(k, "Head-up display", Car.F_HUD, car.hud); return true; }
        if (gateBtn.contains(x, y)) {
            boolean open = car.tailgate == null || car.tailgate != Controls.GATE_OPENED;
            int which = open ? 3 : 4;
            if (!k.enabled() || (!open && !Controls.gateKnown(car.prefs))) { k.tailgate(open); return true; }   // says why not
            if (armed(which)) { armed = 0; k.tailgate(open); }
            else { armed = which; armedAt = System.currentTimeMillis(); }
            return true;
        }
        if (wpcPill.contains(x, y)) { flip(k, "Phone charger", Car.F_WPC, car.wpc); return true; }
        if (ambPill.contains(x, y)) { flip(k, "Ambient light", Car.F_AMB_STATIC, car.ambStatic); return true; }
        if (dynPill.contains(x, y)) { flip(k, "Dynamic ambient light", Car.F_AMB_DYN, car.ambDyn); return true; }
        if (hMinus.contains(x, y) || hPlus.contains(x, y)) { step(k, "HUD height", Car.F_HUD_HEIGHT, car.hudHeight, hPlus.contains(x, y)); return true; }
        if (bMinus.contains(x, y) || bPlus.contains(x, y)) { step(k, "HUD brightness", Car.F_HUD_BRIGHT, car.hudBright, bPlus.contains(x, y)); return true; }
        if (aMinus.contains(x, y) || aPlus.contains(x, y)) {
            Integer b = car.brightAll;
            step(k, "Brightness", Car.F_BRIGHT_ALL, b, aPlus.contains(x, y));
            // shown at once, so a few quick taps count up; the next reading corrects it
            if (b != null && k.enabled()) car.brightAll = Math.max(Car.BRIGHT_MIN, Math.min(Car.BRIGHT_MAX, b + (aPlus.contains(x, y) ? 1 : -1)));
            return true;
        }
        for (int i = 0; i < swatch.length; i++)
            if (swatch[i].contains(x, y)) { k.setting("Ambient colour " + Car.AMB_NAMES[i], Car.F_AMB_COLOR, Car.AMB_VALUES[i]); return true; }
        return false;
    }

    private static void flip(Controls k, String name, int fn, Integer cur) {
        boolean to = cur == null || cur == 0;
        k.setting(name + (to ? " on" : " off"), fn, to ? 1 : 0);
    }

    /** One step from what the car reads now; nothing is sent when that isn't known or at the end. */
    private static void step(Controls k, String name, int fn, Integer cur, boolean up) {
        if (cur == null) return;
        int next = cur + (up ? 1 : -1);
        if (!Controls.allowedSetting(fn, next)) return;
        k.setting(name + " " + next, fn, next);
    }

    @Override void draw(Canvas c, Draw d, Car car) {
        boolean ctl = car.controls.enabled();
        // windows, sunroof and sunshade live on the Climate tab now (driver, 2026-12-19); the rest of the cabin here
        comfort(c, d, car, ctl);   // warning lights: the header chip (not on Comfort, by request)
    }

    // ---------------------------------------------------------------- windows and roof
    private void openings(Canvas c, Draw d, Car car, boolean ctl) {
        String sub = null;
        String tg = Car.tailgateText(car.tailgate);
        String lk = car.doorsLocked == null ? null : car.doorsLocked == 1 ? "doors locked" : "doors unlocked";
        if (tg != null || lk != null) sub = (tg != null ? "Tailgate " + tg : "") + (tg != null && lk != null ? "  ·  " : "") + (lk != null ? lk : "");
        if (sub != null) sub = Character.toUpperCase(sub.charAt(0)) + sub.substring(1);
        d.card(c, 40, TOP, 900, BOT - TOP, "WINDOWS", sub, 0);
        // Seen from above, nose up: right-hand drive, so the driver's window is top right.
        int[] order = {1, 0, 2, 3};   // grid slot -> window index: passenger, driver, rear left, rear right
        for (int slot = 0; slot < 4; slot++) {
            int i = order[slot];
            // each window, then Open all / Close all under them (driver's layout, 2026-12-19)
            float x = 64 + (slot % 2) * 440, y = TOP + 60 + (slot / 2) * 176;
            window(c, d, x, y, 160, i, ctl, car);
        }
        float by = BOT - 76;
        d.button(c, 64, by, 410, 58, armed(1) ? "Tap again to open all" : "Open all", armed(1), allOpen);
        d.button(c, 506, by, 410, 58, armed(2) ? "Tap again to close all" : "Close all", armed(2), allClose);
    }

    private void window(Canvas c, Draw d, float x, float y, float h, int i, boolean ctl, Car car) {
        d.rect(c, x, y, 412, h, 18, Pal.CARD2);
        d.rectS(c, x, y, 412, h, 18, 0, Pal.EDGE, 1);
        d.text(c, x + 20, y + 34, Car.WIN_NAMES[i], 16, Pal.DIM, Draw.MED, Draw.L);
        String st = car.winFitted ? Car.windowText(car.winPos[i]) : "not on this car";
        boolean open = car.winPos[i] != null && car.winPos[i] != Car.POS_UP;
        d.text(c, x + 20, y + h - 24, st == null ? Draw.DASH : st, 26, st == null ? Pal.FAINT : open ? Pal.AMB2 : Pal.TEXT, Draw.REG, Draw.L);
        if (!car.winFitted) { winOpen[i].setEmpty(); winClose[i].setEmpty(); return; }
        float bt = y + (h - 52) / 2;
        d.button(c, x + 190, bt, 100, 52, "Open", false, winOpen[i]);
        d.button(c, x + 300, bt, 100, 52, "Close", false, winClose[i]);
        if (!ctl) { dim(c, d, winOpen[i]); dim(c, d, winClose[i]); }
    }

    private void row(Canvas c, Draw d, float x0, float x1, float y, String name, String state, String[] labels, RectF[] out, boolean fitted, boolean ctl) {
        d.text(c, x0, y + 24, name, 16, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, x0, y + 54, state == null ? Draw.DASH : state, 22, state == null ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.L);
        for (int i = 0; i < out.length; i++) {
            if (!fitted) { out[i].setEmpty(); continue; }
            float bx = x1 - (labels.length - i) * 136;
            d.button(c, bx, y + 4, 124, 52, labels[i], false, out[i]);
            if (!ctl) dim(c, d, out[i]);
        }
    }

    /** Buttons look switched off while Controls are off (they still say why when tapped). */
    private static void dim(Canvas c, Draw d, RectF r) {
        d.rect(c, r.left, r.top, r.width(), r.height(), r.height() / 2.6f, 0x99000000 | (Pal.BG & 0xFFFFFF));
    }

    // ---------------------------------------------------------------- comfort
    private void comfort(Canvas c, Draw d, Car car, boolean ctl) {
        // left: the head-up display; middle: sunroof and sunshade (moved from Climate, 2026-12-20, so
        // Climate's window card keeps six big buttons); right: charger, ambient light, doors
        float hx = 40, hw = 600;
        d.card(c, hx, TOP, hw, BOT - TOP, "HEAD-UP DISPLAY", car.hudFitted ? null : "not fitted", 0);
        pill(c, d, hx + 24, TOP + 60, hw - 48, "Head-up display", car.hudFitted ? car.hud : null, car.hudFitted, hudPill);
        stepper(c, d, hx + 24, TOP + 190, hw - 48, "Height", car.hudFitted ? car.hudHeight : null, ctl && car.hudFitted, hMinus, hPlus);
        d.line(c, hx + 24, TOP + 236, hx + hw - 24, TOP + 236, Pal.EDGE, 1);
        stepper(c, d, hx + 24, TOP + 282, hw - 48, "Brightness", car.hudFitted ? car.hudBright : null, ctl && car.hudFitted, bMinus, bPlus);
        d.textFit(c, hx + 24, TOP + 360, "Height moves the picture to suit your seat.", 18, hw - 48, Pal.DIM, Draw.MED, Draw.L);
        roof(c, d, car, 660, TOP, 600, BOT - TOP);
        float x = 1280, w = Pal.CX1 - 1280;
        d.card(c, x, TOP, w, BOT - TOP, "CABIN", null, 0);
        pill(c, d, x + 24, TOP + 60, w - 48, "Phone charger", car.wpcFitted ? car.wpc : null, car.wpcFitted, wpcPill);
        pill(c, d, x + 24, TOP + 136, w - 48, "Ambient light", car.ambStaticFitted ? car.ambStatic : null, car.ambStaticFitted, ambPill);
        // the red light follows the car's main brightness, and so do the screens
        stepper(c, d, x + 24, TOP + 238, w - 48, "Ambient brightness", car.brightAll, ctl && car.brightAll != null, aMinus, aPlus);
        d.textFit(c, x + 24, TOP + 290, "Dims the screens too. The red light needs the headlights on.", 16, w - 48, Pal.DIM, Draw.MED, Draw.L);
        d.line(c, x + 24, TOP + 308, x + w - 24, TOP + 308, Pal.EDGE, 1);
        String tg = Car.tailgateText(car.tailgate);
        String lk = car.doorsLocked == null ? null : car.doorsLocked == 1 ? "locked" : "unlocked";
        String[][] rows = {{"Doors", lk}, {"Tailgate", tg}};
        for (int i = 0; i < rows.length; i++) {
            float ry = TOP + 342 + i * 38;
            d.text(c, x + 24, ry, rows[i][0], 20, Pal.SILVER, Draw.MED, Draw.L);
            String v = rows[i][1];
            d.text(c, x + w - 24, ry + 2, v == null ? Draw.DASH : v.toLowerCase(java.util.Locale.ROOT), 22, v == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        }
        // power tailgate: two taps, standing still in P
        gateBtn.setEmpty();
        if (tg != null) {
            boolean opened = car.tailgate == Controls.GATE_OPENED, still = opened || car.tailgate == Controls.GATE_CLOSED;
            boolean a = armed(opened ? 4 : 3);
            TrailPage.flatButton(c, d, x + 24, TOP + 402, w - 48, 64, a ? "Tap again: is there room?" : !still ? "Tailgate " + tg : opened ? "Close tailgate" : "Open tailgate", a, gateBtn);
            Controls k = car.controls;
            boolean recent = k.lastAt != 0 && System.currentTimeMillis() - k.lastAt < 8000 && k.last.startsWith("Tailgate");
            d.textFit(c, x + 24, TOP + 490, recent ? k.last : "Standing still in P only.", 16, w - 48, recent && k.lastOk < 0 ? Pal.RED : Pal.DIM, Draw.MED, Draw.L);
        }
        dynPill.setEmpty();
        for (RectF r : swatch) r.setEmpty();
        for (int i = 0; i < 4; i++) { winOpen[i].setEmpty(); winClose[i].setEmpty(); }
        allOpen.setEmpty(); allClose.setEmpty();
        if (!ctl) d.textFit(c, x + w / 2, BOT - 14, "Controls are switched off on Data > Test bench", 16, w - 40, Pal.DIM, Draw.MED, Draw.C);
        ctlBtn.setEmpty();   // no Controls on/off button any more (Data > Test bench still has the switch)
    }

    /** Sunroof (2 x 2: Tilt, Open, Close, Stop) and sunshade (Open, Close, Stop), each with its state. */
    private void roof(Canvas c, Draw d, Car car, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SUNROOF & SUNSHADE", null, 0);
        float ix = x + 24, iw = w - 48, g = 12;
        String rs = car.roofFitted ? Car.roofText(car.roof, false) : "not fitted";
        d.text(c, ix, y + 86, "Sunroof", 22, Pal.SILVER, Draw.MED, Draw.L);
        d.text(c, ix + iw, y + 88, rs == null ? Draw.DASH : rs.toLowerCase(java.util.Locale.ROOT), 28, rs == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        float bw = (iw - g) / 2;
        for (int i = 0; i < 4; i++) {
            if (!car.roofFitted) { roofBtn[i].setEmpty(); continue; }
            TrailPage.flatButton(c, d, ix + (i % 2) * (bw + g), y + 108 + (i / 2) * (64 + g), bw, 64, ROOF_LABELS[i], false, roofBtn[i]);
        }
        d.line(c, ix, y + 274, ix + iw, y + 274, Pal.EDGE, 1);
        String ss = car.shadeFitted ? Car.roofText(car.shade, true) : "not fitted";
        d.text(c, ix, y + 322, "Sunshade", 22, Pal.SILVER, Draw.MED, Draw.L);
        d.text(c, ix + iw, y + 324, ss == null ? Draw.DASH : ss.toLowerCase(java.util.Locale.ROOT), 28, ss == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        float sw = (iw - 2 * g) / 3;
        for (int i = 0; i < 3; i++) {
            if (!car.shadeFitted) { shadeBtn[i].setEmpty(); continue; }
            TrailPage.flatButton(c, d, ix + i * (sw + g), y + 344, sw, 64, SHADE_LABELS[i], false, shadeBtn[i]);
        }
    }

    /** Each outside source side by side, so a wrong one shows. */
    static String sources(Car car) {
        StringBuilder s = new StringBuilder();
        if (!Double.isNaN(car.outsideCar)) s.append("car ").append(Draw.f1(car.outsideCar));
        if (!Double.isNaN(car.outsideEcu)) s.append(s.length() > 0 ? "  ·  " : "").append("engine ").append(Draw.f0(car.outsideEcu));
        if (!Double.isNaN(car.outsideStd)) s.append(s.length() > 0 ? "  ·  " : "").append("standard ").append(Draw.f0(car.outsideStd));
        return s.length() == 0 ? "" : "Sources: " + s;
    }

    private static void pill(Canvas c, Draw d, float x, float y, float w, String name, Integer v, boolean fitted, RectF out) {
        boolean lit = v != null && v != 0;
        d.rect(c, x, y, w, 60, 18, lit ? Pal.AMB_FILL : Pal.CARD2);
        d.rectS(c, x, y, w, 60, 18, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1f);
        d.circle(c, x + 22, y + 30, 6, v == null ? Pal.FAINT : lit ? Pal.AMB2 : Pal.TRACK);
        d.text(c, x + 38, y + 37, name, 17, lit ? Pal.AMB2 : v == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.L);
        if (fitted) out.set(x, y, x + w, y + 60); else out.setEmpty();
    }

    /** One setting: name on the left, − value + on the right (cy is the row's middle). */
    private static void stepper(Canvas c, Draw d, float x, float cy, float w, String label, Integer v, boolean on, RectF minus, RectF plus) {
        d.text(c, x, cy + 7, label, 19, Pal.TEXT, Draw.MED, Draw.L);
        String val = v == null ? Draw.DASH : String.valueOf(v);
        if (!on) {
            minus.setEmpty(); plus.setEmpty();
            d.text(c, x + w, cy + 11, val, 30, v == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
            return;
        }
        SettingsPage.stepper(c, d, x + w, cy, val, minus, plus);
    }
}
