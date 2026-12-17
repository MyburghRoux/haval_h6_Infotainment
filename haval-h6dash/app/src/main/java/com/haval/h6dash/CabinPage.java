package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * "Cabin": windows, sunroof and shade (with open all / close all), the comfort switches from the
 * car's side menu, and the cluster's warning lights. Everything that changes the car goes through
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
        comfort(c, d, car, ctl);
        warnings(c, d, car);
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
        boolean any = car.winFitted || car.roofFitted;
        if (any) {
            d.button(c, 64, by, 410, 58, armed(1) ? "Tap again to open all" : "Open all", armed(1), allOpen);
            d.button(c, 506, by, 410, 58, armed(2) ? "Tap again to close all" : "Close all", armed(2), allClose);
        } else { allOpen.setEmpty(); allClose.setEmpty(); }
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
        float x = 960, w = 440;
        d.card(c, x, TOP, w, BOT - TOP, "COMFORT", null, 0);
        pill(c, d, x + 24, TOP + 60, 190, "HUD", car.hudFitted ? car.hud : null, car.hudFitted, hudPill);
        pill(c, d, x + 226, TOP + 60, 190, "Phone charger", car.wpcFitted ? car.wpc : null, car.wpcFitted, wpcPill);
        pill(c, d, x + 24, TOP + 134, 190, "Ambient", car.ambStaticFitted ? car.ambStatic : null, car.ambStaticFitted, ambPill);
        pill(c, d, x + 226, TOP + 134, 190, "Dynamic", car.ambDynFitted ? car.ambDyn : null, car.ambDynFitted, dynPill);
        stepper(c, d, x + 24, TOP + 216, "HUD height", car.hudFitted ? car.hudHeight : null, ctl && car.hudFitted, hMinus, hPlus);
        stepper(c, d, x + 24, TOP + 284, "HUD brightness", car.hudFitted ? car.hudBright : null, ctl && car.hudFitted, bMinus, bPlus);
        // Temperatures: outside from the car's sensor; this H6 sends no inside temperature to the head unit.
        d.line(c, x + 24, TOP + 352, x + w - 24, TOP + 352, Pal.EDGE, 1);
        d.text(c, x + 24, TOP + 378, "Outside", 16, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, x + w - 24, TOP + 378, Double.isNaN(car.outsideC) ? Draw.DASH : Draw.f1(car.outsideC) + " °C", 20,
                Double.isNaN(car.outsideC) ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        d.text(c, x + 24, TOP + 400, sources(car), 13, Pal.FAINT, Draw.MED, Draw.L);
        d.text(c, x + 24, TOP + 426, "Inside", 16, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, x + w - 24, TOP + 426, Double.isNaN(car.cabinC) ? "not sent by the car" : Draw.f1(car.cabinC) + " °C", 17,
                Double.isNaN(car.cabinC) ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        Controls k = car.controls;
        if (k.lastAt != 0 && System.currentTimeMillis() - k.lastAt < 15000) {
            int col = k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB2 : Pal.RED;
            d.textFit(c, x + w / 2, BOT - 96, k.last, 16, w - 40, col, Draw.MED, Draw.C);
        }
        d.button(c, x + 24, BOT - 76, w - 48, 58, ctl ? "Controls ON  (tap to turn off)" : "Controls OFF  (tap to turn on)", ctl, ctlBtn);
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

    private static void stepper(Canvas c, Draw d, float x, float y, String label, Integer v, boolean on, RectF minus, RectF plus) {
        d.text(c, x, y + 4, label, 16, Pal.DIM, Draw.MED, Draw.L);
        d.text(c, x, y + 50, v == null ? Draw.DASH : String.valueOf(v), 34, v == null ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.L);
        if (!on) { minus.setEmpty(); plus.setEmpty(); return; }
        d.button(c, x + 212, y - 6, 84, 60, "−", false, minus);
        d.button(c, x + 308, y - 6, 84, 60, "+", false, plus);
    }

    // ---------------------------------------------------------------- warning lights
    private void warnings(Canvas c, Draw d, Car car) {
        float x = 1420, w = 460;
        int word = car.telltales;
        int n = Car.warnings(word, 1);
        d.card(c, x, TOP, w, BOT - TOP, "WARNING LIGHTS", word < 0 ? "not reported" : n == 0 ? "none" : n + " on", n > 0 ? Pal.RED : 0);
        if (word < 0) {
            d.text(c, x + 24, TOP + 96, "The car isn't sending its warning lights.", 17, Pal.FAINT, Draw.MED, Draw.L);
            return;
        }
        float y = TOP + 92;
        if (n == 0) {
            d.circle(c, x + 34, y - 6, 7, Pal.GREEN);
            d.text(c, x + 52, y, "No warning lights on", 20, Pal.TEXT, Draw.MED, Draw.L);
            y += 46;
        }
        for (int lvl = 2; lvl >= 0; lvl--) {
            for (int i = 0; i < Car.TELLTALES.length && y < BOT - 30; i++) {
                if ((word >> i & 1) == 0 || Car.TELLTALE_LEVEL[i] != lvl) continue;
                int col = lvl == 2 ? Pal.RED : lvl == 1 ? Pal.WARN : Pal.GREEN;
                d.circle(c, x + 34, y - 6, 7, col);
                d.text(c, x + 52, y, Car.TELLTALES[i], 19, lvl > 0 ? Pal.TEXT : Pal.DIM, Draw.MED, Draw.L);
                y += 40;
            }
        }
        d.text(c, x + 24, BOT - 24, "Watching " + Car.TELLTALES.length + " cluster lights", 14, Pal.FAINT, Draw.MED, Draw.L);
    }
}
