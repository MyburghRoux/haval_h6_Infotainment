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
        if (wpcPill.contains(x, y)) { flip(k, "Phone charger", Car.F_WPC, car.wpc); return true; }
        if (ambPill.contains(x, y)) { flip(k, "Ambient light", Car.F_AMB_STATIC, car.ambStatic); return true; }
        if (dynPill.contains(x, y)) { flip(k, "Dynamic ambient light", Car.F_AMB_DYN, car.ambDyn); return true; }
        if (hMinus.contains(x, y) || hPlus.contains(x, y)) { step(k, "HUD height", Car.F_HUD_HEIGHT, car.hudHeight, hPlus.contains(x, y)); return true; }
        if (bMinus.contains(x, y) || bPlus.contains(x, y)) { step(k, "HUD brightness", Car.F_HUD_BRIGHT, car.hudBright, bPlus.contains(x, y)); return true; }
        if (aMinus.contains(x, y) || aPlus.contains(x, y)) { step(k, "Ambient brightness", Car.F_AMB_BRIGHT, car.ambBright, aPlus.contains(x, y)); return true; }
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
        openings(c, d, car, ctl);
        comfort(c, d, car, ctl);   // warning lights: the header chip (not on Comfort, by request)
    }

    // ---------------------------------------------------------------- windows and roof
    private void openings(Canvas c, Draw d, Car car, boolean ctl) {
        String sub = null;
        String tg = Car.tailgateText(car.tailgate);
        String lk = car.doorsLocked == null ? null : car.doorsLocked == 1 ? "doors locked" : "doors unlocked";
        if (tg != null || lk != null) sub = (tg != null ? "Tailgate " + tg : "") + (tg != null && lk != null ? "  ·  " : "") + (lk != null ? lk : "");
        if (sub != null) sub = Character.toUpperCase(sub.charAt(0)) + sub.substring(1);
        d.card(c, 40, TOP, 900, BOT - TOP, "WINDOWS & ROOF", sub, 0);
        // Seen from above, nose up: right-hand drive, so the driver's window is top right.
        int[] order = {1, 0, 2, 3};   // grid slot -> window index: passenger, driver, rear left, rear right
        for (int slot = 0; slot < 4; slot++) {
            int i = order[slot];
            float x = 64 + (slot % 2) * 440, y = TOP + 60 + (slot / 2) * 120;
            window(c, d, x, y, i, ctl, car);
        }
        float ry = TOP + 312;
        d.line(c, 64, ry - 14, 916, ry - 14, Pal.EDGE, 1);
        row(c, d, ry, "Sunroof", car.roofFitted ? Car.roofText(car.roof, false) : "not on this car", ROOF_LABELS, roofBtn, car.roofFitted, ctl);
        row(c, d, ry + 74, "Sunshade", car.shadeFitted ? Car.roofText(car.shade, true) : "not on this car", SHADE_LABELS, shadeBtn, car.shadeFitted, ctl);
        float by = BOT - 76;
        d.button(c, 64, by, 410, 58, armed(1) ? "Tap again to open all" : "Open all", armed(1), allOpen);
        d.button(c, 506, by, 410, 58, armed(2) ? "Tap again to close all" : "Close all", armed(2), allClose);
    }

    private void window(Canvas c, Draw d, float x, float y, int i, boolean ctl, Car car) {
        d.rect(c, x, y, 412, 104, 18, Pal.CARD2);
        d.rectS(c, x, y, 412, 104, 18, 0, Pal.EDGE, 1);
        d.text(c, x + 20, y + 34, Car.WIN_NAMES[i], 16, Pal.DIM, Draw.MED, Draw.L);
        String st = car.winFitted ? Car.windowText(car.winPos[i]) : "not on this car";
        boolean open = car.winPos[i] != null && car.winPos[i] != Car.POS_UP;
        d.text(c, x + 20, y + 80, st == null ? Draw.DASH : st, 26, st == null ? Pal.FAINT : open ? Pal.AMB2 : Pal.TEXT, Draw.REG, Draw.L);
        if (!car.winFitted) { winOpen[i].setEmpty(); winClose[i].setEmpty(); return; }
        d.button(c, x + 190, y + 26, 100, 52, "Open", false, winOpen[i]);
        d.button(c, x + 300, y + 26, 100, 52, "Close", false, winClose[i]);
        if (!ctl) { dim(c, d, winOpen[i]); dim(c, d, winClose[i]); }
    }

    private void row(Canvas c, Draw d, float y, String name, String state, String[] labels, RectF[] out, boolean fitted, boolean ctl) {
        d.text(c, 64, y + 24, name, 16, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, 64, y + 54, state == null ? Draw.DASH : state, 22, state == null ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.L);
        for (int i = 0; i < out.length; i++) {
            if (!fitted) { out[i].setEmpty(); continue; }
            float bx = 916 - (labels.length - i) * 136;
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
        float x = 960, w = Pal.CX1 - 960;
        d.card(c, x, TOP, w, BOT - TOP, "COMFORT", null, 0);
        float pw = (w - 48 - 24) / 3;
        pill(c, d, x + 24, TOP + 56, pw, "HUD", car.hudFitted ? car.hud : null, car.hudFitted, hudPill);
        pill(c, d, x + 36 + pw, TOP + 56, pw, "Phone charger", car.wpcFitted ? car.wpc : null, car.wpcFitted, wpcPill);
        // ambient light back (driver's yes, 2026-12-19), with brightness and the car's seven named colours
        pill(c, d, x + 48 + 2 * pw, TOP + 56, pw, "Ambient", car.ambStaticFitted ? car.ambStatic : null, car.ambStaticFitted, ambPill);
        dynPill.setEmpty();
        // the head-up display's two settings, styled like Settings' steppers (2026-12-18)
        d.text(c, x + 24, TOP + 156, "HEAD-UP DISPLAY", 14, Pal.DIM, Draw.MED, Draw.L, 2.5f);
        if (!car.hudFitted) d.text(c, x + w - 24, TOP + 156, "not fitted", 14, Pal.FAINT, Draw.MED, Draw.R);
        stepper(c, d, x + 24, TOP + 198, w - 48, "Height", car.hudFitted ? car.hudHeight : null, ctl && car.hudFitted, hMinus, hPlus);
        d.line(c, x + 24, TOP + 234, x + w - 24, TOP + 234, Pal.EDGE, 1);
        stepper(c, d, x + 24, TOP + 270, w - 48, "Brightness", car.hudFitted ? car.hudBright : null, ctl && car.hudFitted, bMinus, bPlus);
        // ambient light
        d.text(c, x + 24, TOP + 336, "AMBIENT LIGHT", 14, Pal.DIM, Draw.MED, Draw.L, 2.5f);
        d.text(c, x + w - 24, TOP + 336, "one fixed colour on this car", 14, Pal.FAINT, Draw.MED, Draw.R);
        stepper(c, d, x + 24, TOP + 378, w - 48, "Brightness", car.ambBright, ctl, aMinus, aPlus);
        int n = Car.AMB_VALUES.length;
        float sw = 48, gap = (w - 48 - n * sw) / (n - 1), sy = TOP + 424;
        Integer cur = car.ambColor;
        for (int i = 0; i < n; i++) {
            float sx = x + 24 + i * (sw + gap), cx = sx + sw / 2;
            boolean on = cur != null && cur == Car.AMB_VALUES[i];
            if (on) d.ring(c, cx, sy + sw / 2, sw / 2 + 5, Pal.AMB, 2.5f);
            d.circle(c, cx, sy + sw / 2, sw / 2, Car.AMB_RGB[i]);
            d.ring(c, cx, sy + sw / 2, sw / 2, Pal.EDGE, 1);
            d.text(c, cx, sy + sw + 22, Car.AMB_NAMES[i], 13, on ? Pal.TEXT : Pal.DIM, Draw.MED, Draw.C);
            if (ctl) swatch[i].set(sx - gap / 2, sy - 6, sx + sw + gap / 2, sy + sw + 30); else swatch[i].setEmpty();
        }
        if (!ctl) d.textFit(c, x + w / 2, BOT - 14, "Controls are switched off on Data > Test bench", 16, w - 40, Pal.DIM, Draw.MED, Draw.C);
        ctlBtn.setEmpty();   // no Controls on/off button any more (Data > Test bench still has the switch)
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
