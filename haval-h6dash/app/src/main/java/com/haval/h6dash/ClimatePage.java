package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.util.Log;

/**
 * "Climate": live climate state, and with Controls on, the same tiles change the car:
 * tap a toggle, a fan bar, a seat level, or - / + on a temperature. Every change is read
 * back from the car and the result shows above the buttons (see Controls).
 * With Controls off, tapping a seat panel asks which side is the driver's, as before.
 */
final class ClimatePage extends Page {
    private final Car car;
    private final Launcher launcher;
    private final RectF openBtn = new RectF(), ctlBtn = new RectF(), closeAllBtn = new RectF(), openAllBtn = new RectF();
    private long closeArmed, openArmed;
    // windows, sunroof and sunshade controls (moved here from Cabin by the driver, 2026-12-19)
    private final RectF[] winOpen = new RectF[4], winClose = new RectF[4], roofBtn = new RectF[4], shadeBtn = new RectF[3];
    { for (int i = 0; i < 4; i++) { winOpen[i] = new RectF(); winClose[i] = new RectF(); roofBtn[i] = new RectF(); } for (int i = 0; i < 3; i++) shadeBtn[i] = new RectF(); }
    // Temperature: taps add up on screen and go to the car one second after the last one (the car is
    // slow to answer, so stepping from its read-back made fast taps fight it).
    static final long TEMP_SETTLE_MS = 1000;
    private final int[] pend = {-1, -1};          // tenths of a degree waiting to go, per panel
    private final int[] shown = {-1, -1};         // last sent, shown until the car reads it back
    private final long[] shownUntil = new long[2];
    private final Runnable[] sendTemp = new Runnable[2];
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable askSides;
    // Concept board layout (2026-12-17): cabin | passenger | climate | driver (right-hand drive).
    static final float CAB_X = 32, CAB_W = 468, PAS_X = 520, ZONE_W = 300, CLI_X = 840, CLI_W = 728, DRV_X = 1588;
    static final RectF LEFT_ZONE = new RectF(PAS_X, 80, PAS_X + ZONE_W, Pal.CY1), RIGHT_ZONE = new RectF(DRV_X, 80, DRV_X + ZONE_W, Pal.CY1);
    static final float TOP = 80, BOT = Pal.CY1;

    // Hit areas, filled in by draw() (design units).
    private final RectF[] pills = new RectF[8];
    private final RectF[] fanBars = new RectF[7];
    private final RectF airBtn = new RectF();
    /** The windscreen-only picture is the front defroster: the car takes no such air direction. */
    static final int AIR_SCREEN = 4;
    private final RectF[] airTiles = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    private final android.graphics.Path ip = new android.graphics.Path();
    // [0] right (driver) panel, [1] left (passenger) panel
    private final RectF[] minus = { new RectF(), new RectF() }, plus = { new RectF(), new RectF() };
    // seat heat, seat ventilation and (if fitted) wheel heat tiles: [0] driver panel, [1] passenger panel
    private final RectF[] heatTile = { new RectF(), new RectF() }, ventTile = { new RectF(), new RectF() };
    private final RectF wheelTile = new RectF();

    static final String[] PILL_NAMES = {"Power", "A/C", "Auto", "Recirculate", "Dual zone", "Front defrost", "Rear defrost", "Wheel heat"};
    static final int[] PILL_ACTIONS = {Car.H_POWER, Car.H_AC, Car.H_AUTO, Car.H_RECIRC, Car.H_DUAL, Car.H_FRONT_DEF, Car.H_REAR_DEF, -1};

    ClimatePage(Car car, Launcher launcher, Runnable askSides) {
        super("Climate"); this.car = car; this.launcher = launcher; this.askSides = askSides;
        for (int i = 0; i < pills.length; i++) pills[i] = new RectF();
        for (int i = 0; i < fanBars.length; i++) fanBars[i] = new RectF();
    }


    /** Show a temperature on a panel now and send it once no tap or slide has come for a second. */
    private void queueTemp(final int s, int next) {
        final Controls k = car.controls;
        final boolean carDriver = (s == 0) != car.climateSidesSwapped();
        final String who = s == 0 ? "Driver" : "Passenger";
        // Dual zone off (or not reported): one temperature for the whole car, both sides move together
        final boolean both = car.dual == null || car.dual == 0;
        pend[s] = next;
        if (both) pend[1 - s] = next;
        final int ps = s; final String fwho = who; final int fn = carDriver ? Car.H_T_DRIVER : Car.H_T_PASS;
        final Controls fk = k;
        for (int o = 0; o < 2; o++) if (sendTemp[o] != null) ui.removeCallbacks(sendTemp[o]);
        sendTemp[s] = new Runnable() { public void run() {
            int v = pend[ps];
            if (v < 0) return;
            long until = System.currentTimeMillis() + 6000;
            pend[ps] = -1; shown[ps] = v; shownUntil[ps] = until;
            String t = String.format(java.util.Locale.US, "%.1f", v / 10.0) + " °C";
            L.i("climate: send " + t + (both ? " both sides" : " " + fwho));
            if (both) {
                // dual zone off: the car runs one temperature, set from the driver's side; sending the
                // passenger's could switch dual zone on
                pend[1 - ps] = -1; shown[1 - ps] = v; shownUntil[1 - ps] = until;
                fk.temp("Temperature " + t, car.climateSidesSwapped() ? Car.H_T_PASS : Car.H_T_DRIVER, v);
            } else fk.temp(fwho + " temperature " + t, fn, v);
        }};
        ui.postDelayed(sendTemp[s], TEMP_SETTLE_MS);
    }

    // ---- slide on a temperature card: the card's full height is the full range, so the fill follows the finger
    private int dragSide = -1;
    private float dragY0;
    private int dragT0;

    @Override boolean dragStart(float x, float y) {
        if (car == null || !car.controls.enabled()) return false;
        int s = x >= PAS_X && x <= PAS_X + ZONE_W ? 1 : x >= DRV_X && x <= DRV_X + ZONE_W ? 0 : -1;
        if (s < 0 || y < TOP || y > BOT) return false;
        boolean sw = car.climateSidesSwapped();
        boolean carDriver = (s == 0) != sw;
        double cur = shownTemp(s, carDriver ? car.tDriver : car.tPass);
        if (Double.isNaN(cur)) return false;
        dragSide = s; dragY0 = y; dragT0 = (int) Math.round(cur * 2) * 5;
        return true;
    }

    @Override void dragMove(float x, float y) {
        if (dragSide < 0 || Float.isNaN(y)) return;
        float perStep = (BOT - TOP) / ((Controls.TEMP_MAX - Controls.TEMP_MIN) / 5f);   // card height per half degree
        int next = dragT0 + Math.round((dragY0 - y) / perStep) * 5;
        next = Math.max(Controls.TEMP_MIN, Math.min(Controls.TEMP_MAX, next));
        if (next != pend[dragSide]) queueTemp(dragSide, next);
    }

    @Override void dragEnd(float x, float y) { dragMove(x, y); dragSide = -1; }

    /** What a temperature panel shows: taps not sent yet, then the value sent until the car reads it back. */
    private double shownTemp(int s, double car) {
        if (pend[s] >= 0) return pend[s] / 10.0;
        if (this.car != null && this.car.quick.tempPending()
                && (s == 0 || this.car.dual == null || this.car.dual == 0)) return this.car.quick.temp();   // the header's taps
        if (shown[s] >= 0 && System.currentTimeMillis() < shownUntil[s]
                && (Double.isNaN(car) || Math.abs(car - shown[s] / 10.0) > 0.01)) return shown[s] / 10.0;
        shown[s] = -1;
        return car;
    }

    private boolean on() { return car != null && car.controls.enabled(); }

    @Override boolean tap(float x, float y) {
        if (openBtn.contains(x, y)) { launcher.openClimate(); return true; }
        if (car != null && ctlBtn.contains(x, y)) { car.controls.setEnabled(!car.controls.enabled()); return true; }
        if (car != null && (closeAllBtn.contains(x, y) || openAllBtn.contains(x, y))) {
            // as on the Cabin tab: a second tap within 5 s, so a stray tap can't open or shut every window
            boolean open = openAllBtn.contains(x, y);
            long now = System.currentTimeMillis();
            if (!car.controls.enabled()) { car.controls.allOpenings(open); return true; }   // reports "Controls are off"
            if (open) { closeArmed = 0; if (now - openArmed <= 5000) { openArmed = 0; car.controls.allOpenings(true); } else openArmed = now; }
            else { openArmed = 0; if (now - closeArmed <= 5000) { closeArmed = 0; car.controls.allOpenings(false); } else closeArmed = now; }
            return true;
        }
        if (car != null) {
            Controls k = car.controls;
            for (int i = 0; i < 4; i++) {
                String w = Car.WIN_NAMES[i] + " window";
                // one button a window: closes it when it's open (or part open), opens it when it's closed
                if (winOpen[i].contains(x, y)) {
                    boolean shut = car.winPos[i] == null || car.winPos[i] == Car.POS_UP;
                    k.setting(w + (shut ? " open" : " close"), Car.F_WIN[i], shut ? Car.WIN_OPEN : Car.WIN_CLOSE);
                    return true;
                }
            }
            // sunroof and sunshade tiles, like the windows: open when closed, close otherwise (2026-12-20)
            if (roofBtn[0].contains(x, y)) {
                boolean shut = "Closed".equals(Car.roofText(car.roof, false));
                k.setting("Sunroof " + (shut ? "open" : "close"), Car.F_ROOF, shut ? Car.ROOF_OPEN : Car.ROOF_CLOSE);
                return true;
            }
            if (shadeBtn[0].contains(x, y)) {
                boolean shut = "Closed".equals(Car.roofText(car.shade, true));
                k.setting("Sunshade " + (shut ? "open" : "close"), Car.F_SHADE, shut ? Car.ROOF_OPEN : Car.ROOF_CLOSE);
                return true;
            }
        }
        if (on() && control(x, y)) return true;
        // Tap a seat panel to say which side the car calls "driver" (asked only while parked).
        // With controls on, only the panel's title row asks, so the controls below it stay free.
        if (askSides != null && (LEFT_ZONE.contains(x, y) || RIGHT_ZONE.contains(x, y))
                && (!on() || y < TOP + 64)) { askSides.run(); return true; }
        return false;
    }

    private boolean control(float x, float y) {
        Controls k = car.controls;
        for (int i = 0; i < pills.length; i++) {
            if (!pills[i].contains(x, y)) continue;
            if (i == 7 && !car.wheelHeatFitted) continue;
            Integer v = pillValue(i);
            boolean to = v == null || v == 0;
            if (PILL_ACTIONS[i] >= 0) k.toggle(PILL_NAMES[i], PILL_ACTIONS[i], to);
            else k.setting("Wheel heat " + (to ? "on" : "off"), Car.F_WHEEL_HEAT, to ? 1 : 0);
            return true;
        }
        for (int i = 0; i < fanBars.length; i++) {
            if (fanBars[i].contains(x, y)) { k.fan("Fan speed " + (i + 1), i + 1); return true; }
        }
        for (int i = 0; i < airTiles.length; i++) {
            if (!airTiles[i].contains(x, y)) continue;
            boolean def = car.frontDef != null && car.frontDef == 1;
            if (i == AIR_SCREEN) { k.toggle("Front defrost", Car.H_FRONT_DEF, !def); return true; }
            if (def) k.toggle("Front defrost", Car.H_FRONT_DEF, false);
            k.value("Air " + Car.airflowText(i), Car.H_AIRFLOW, i);
            return true;
        }
        boolean sw = car.climateSidesSwapped();
        for (int s = 0; s < 2; s++) {
            boolean driverPanel = s == 0;
            // which of the car's zones this panel shows (the driver may have swapped them)
            boolean carDriver = driverPanel != sw;
            String who = driverPanel ? "Driver" : "Passenger";
            if (minus[s].contains(x, y) || plus[s].contains(x, y)) {
                // Half a degree per tap from what's on screen; sent once no tap has come for a second.
                double cur = shownTemp(s, carDriver ? car.tDriver : car.tPass);
                if (Double.isNaN(cur)) return true;
                int next = (int) Math.round(cur * 2) * 5 + (plus[s].contains(x, y) ? 5 : -5);
                if (next < Controls.TEMP_MIN || next > Controls.TEMP_MAX) return true;
                queueTemp(s, next);
                return true;
            }
            boolean heat = heatTile[s].contains(x, y), vent = car.ventFitted && ventTile[s].contains(x, y);
            if (heat || vent) {
                // each tap steps the level up, and past 3 back to off (as the car's own seat buttons do)
                Integer cur = heat ? (carDriver ? car.seatHeatD : car.seatHeatP) : (carDriver ? car.seatVentD : car.seatVentP);
                int lvl = cur == null ? 1 : (cur + 1) % 4;
                int fn = heat ? (carDriver ? Car.F_SEAT_HEAT_D : Car.F_SEAT_HEAT_P) : (carDriver ? Car.F_SEAT_VENT_D : Car.F_SEAT_VENT_P);
                k.setting(who + " seat " + (heat ? "heat " : "ventilation ") + (lvl == 0 ? "off" : "level " + lvl), fn, lvl);
                return true;
            }
        }
        if (car.wheelHeatFitted && wheelTile.contains(x, y)) {
            boolean to = car.wheelHeat == null || car.wheelHeat == 0;
            k.setting("Wheel heat " + (to ? "on" : "off"), Car.F_WHEEL_HEAT, to ? 1 : 0);
            return true;
        }
        return false;
    }

    private Integer pillValue(int i) {
        switch (i) {
            case 0: return car.hvacPower; case 1: return car.ac; case 2: return car.auto; case 3: return car.recirc;
            case 4: return car.dual; case 5: return car.frontDef; case 6: return car.rearDef; default: return car.wheelHeat;
        }
    }

    /** Toggles in the board's order; the last tile opens the car's own climate screen. */
    static final int[] ORDER = {0, 1, 2, 4, 3, 5, 6};   // Power, A/C, Auto, Dual zone, then the rest (the user's order, 2026-12-17)

    @Override void draw(Canvas c, Draw d, Car car) {
        float top = TOP, bot = BOT;
        boolean ctl = car.controls.enabled();
        // Right-hand drive: the driver's panel is on the right. If the car's "driver" zone turned
        // out to be the left seat on this unit, the driver swapped them on this page.
        boolean sw = car.climateSidesSwapped();
        cabin(c, d, CAB_X, top, CAB_W, bot - top);
        zone(c, d, 1, PAS_X, top, bot, "PASSENGER", shownTemp(1, sw ? car.tDriver : car.tPass), sw ? car.seatHeatD : car.seatHeatP, sw ? car.seatVentD : car.seatVentP, ctl, car.ventFitted, false);
        zone(c, d, 0, DRV_X, top, bot, "DRIVER", shownTemp(0, sw ? car.tPass : car.tDriver), sw ? car.seatHeatP : car.seatHeatD, sw ? car.seatVentP : car.seatVentD, ctl, car.ventFitted, car.wheelHeatFitted);

        float x = CLI_X, w = CLI_W, ix = x + 24, iw = w - 48;
        d.card(c, x, top, w, bot - top, "CLIMATE", null, 0);
        DrivePage.caps(c, d, x + w - 24, top + 38, "OUTSIDE " + (Double.isNaN(car.outsideC) ? Draw.DASH : Math.round(car.outsideC) + "°")
                + (Double.isNaN(car.cabinC) ? "" : " · INSIDE " + Math.round(car.cabinC) + "°"), Pal.DIM);   // no "not sent" note (driver, 2026-12-19)
        // fan: seven steps, tap one to set it
        double fan = car.fan;
        float fy = top + 62;
        d.text(c, ix, fy + 26, "Fan", 19, Pal.SILVER, Draw.MED, Draw.L);
        float bw = (iw - 90 - 70 - 6 * 6) / 7f;
        for (int i = 0; i < 7; i++) {
            float bx = ix + 90 + i * (bw + 6);
            boolean lit = !Double.isNaN(fan) && fan >= i + 1;
            d.rect(c, bx, fy, bw, 38, 6, lit ? Pal.AMB : Pal.CARD2);
            fanBars[i].set(bx - 3, fy - 14, bx + bw + 3, fy + 52);
        }
        d.text(c, ix + iw, fy + 34, Double.isNaN(fan) ? Draw.DASH : fan <= 0 ? "off" : String.valueOf(Math.round(fan)), 40,
                Double.isNaN(fan) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        // toggles, two rows of four (the eighth opens the car's climate screen)
        float tw = (iw - 3 * 12) / 4f, th = 62;
        for (RectF r : pills) r.setEmpty();
        for (int n = 0; n < 8; n++) {
            float tx = ix + (n % 4) * (tw + 12), ty = top + 124 + (n / 4) * (th + 12);
            if (n == 7) { tile(c, d, tx, ty, tw, th, "Open car climate", null, false); openBtn.set(tx, ty, tx + tw, ty + th); continue; }
            int i = ORDER[n];
            tile(c, d, tx, ty, tw, th, PILL_NAMES[i], pillValue(i), true);
            pills[i].set(tx, ty, tx + tw, ty + th);
        }
        // Air direction as pictures, not words (the driver's ask, 2026-12-17): a seated person and red
        // arrows for where the air goes. The car's setting is lit; with controls on, a tap picks one.
        // Where the air goes means nothing while the fan is off, so nothing is lit then.
        boolean fanOff = !Double.isNaN(fan) && fan <= 0;
        int af = fanOff ? -1 : car.frontDef != null && car.frontDef == 1 ? AIR_SCREEN : car.airflow;
        float ay = top + 290;
        d.text(c, ix, ay, "AIR DIRECTION", 14, Pal.DIM, Draw.MED, Draw.L, 2.5f);
        String note = fanOff ? "fan off" : af == 7 ? "automatic" : af < 0 ? "not reported" : null;
        if (note != null) DrivePage.caps(c, d, ix + iw, ay, note, af == 7 ? Pal.AMB2 : Pal.DIM);
        float aw = (iw - 4 * 10) / 5f, ah = 84, tyy = ay + 14;
        for (int i = 0; i < airTiles.length; i++) {
            float tx = ix + i * (aw + 10);
            boolean on = af == i;
            d.rect(c, tx, tyy, aw, ah, 14, on ? Pal.AMB_FILL : Pal.CARD2);
            if (on) d.rectS(c, tx, tyy, aw, ah, 14, 0, Pal.AMB, 1.5f);
            airIcon(c, d, tx + aw / 2, tyy + ah / 2, i, on);
            airTiles[i].set(tx, tyy, tx + aw, tyy + ah);
        }
        airBtn.setEmpty();
        // bottom line: the last control result (or the hint), and the Controls switch
        Controls k = car.controls;
        float by = bot - 58;
        // no "sending / car confirmed" line (removed by request, 2026-12-17): the numbers show what the car has
        float cw = 220;
        ctlBtn.setEmpty();   // no Controls on/off button any more
        if (!ctl) d.wrap(c, ix, by + 16, iw, "Controls are switched off on Data > Test bench: taps don't change the car.", 15, Pal.DIM, Draw.MED, 20);
    }

    /**
     * Windows, sunroof and sunshade as six tiles, one Open-or-Close button each, then Open all / Close all
     * along the bottom (driver's layout, 2026-12-20: "make them actual buttons like windows").
     */
    private void cabin(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "WINDOWS & ROOF", null, 0);
        float ix = x + 24, iw = w - 48;
        float by = y + h - 24 - 64;              // Open all / Close all
        float gap = 12, tw = (iw - gap) / 2, top = y + 60;
        float th = (by - 16 - top - 2 * gap) / 3;
        int[] wo = {1, 0, 2, 3};   // passenger, driver, rear left, rear right: 2 x 2 as seen from above
        for (int r = 0; r < 4; r++) {
            int i = wo[r];
            float tx = ix + (r % 2) * (tw + gap), ty = top + (r / 2) * (th + gap);
            String st = car.winFitted ? Car.windowText(car.winPos[i]) : "not fitted";
            boolean open = car.winPos[i] != null && car.winPos[i] != Car.POS_UP;
            winClose[i].setEmpty();
            tile(c, d, tx, ty, tw, th, Car.WIN_NAMES[i], st, open, car.winFitted, winOpen[i]);
        }
        for (RectF r : roofBtn) r.setEmpty();
        for (RectF r : shadeBtn) r.setEmpty();
        float ty = top + 2 * (th + gap);
        String rs = car.roofFitted ? Car.roofText(car.roof, false) : "not fitted", ss = car.shadeFitted ? Car.roofText(car.shade, true) : "not fitted";
        tile(c, d, ix, ty, tw, th, "Sunroof", rs, car.roof != null && !"Closed".equals(rs), car.roofFitted && car.roof != null, roofBtn[0]);
        tile(c, d, ix + tw + gap, ty, tw, th, "Sunshade", ss, car.shade != null && !"Closed".equals(ss), car.shadeFitted && car.shade != null, shadeBtn[0]);
        long now = System.currentTimeMillis();
        boolean oArmed = openArmed != 0 && now - openArmed <= 5000, cArmed = closeArmed != 0 && now - closeArmed <= 5000;
        float bw2 = (iw - 12) / 2;
        TrailPage.flatButton(c, d, ix, by, bw2, 64, oArmed ? "Tap again" : "Open all", oArmed, openAllBtn);
        TrailPage.flatButton(c, d, ix + bw2 + 12, by, bw2, 64, cArmed ? "Tap again" : "Close all", cArmed, closeAllBtn);
    }

    /** One opening: its name and state, and a button that opens it when closed and closes it otherwise. */
    private static void tile(Canvas c, Draw d, float tx, float ty, float tw, float th, String name, String st, boolean open, boolean usable, RectF out) {
        d.rect(c, tx, ty, tw, th, 14, Pal.CARD2);
        float nw = d.text(c, tx + 14, ty + 30, name, 18, Pal.SILVER, Draw.MED, Draw.L);
        // the state gets the rest of the line after the name ("56 % open" ran into it, 2026-12-20)
        if (st != null) st = st.replace("% open", " %");   // red already says open
        d.textFit(c, tx + tw - 14, ty + 30, st == null ? Draw.DASH : st.toLowerCase(java.util.Locale.ROOT), 18, tw - 28 - nw - 12, open ? Pal.AMB : Pal.TEXT, Draw.BOLD, Draw.R);
        if (!usable) { out.setEmpty(); return; }
        float bh = Math.min(58, th - 52);
        TrailPage.flatButton(c, d, tx + 10, ty + th - bh - 10, tw - 20, bh, open ? "Close" : "Open", open, out);
        out.set(tx, ty, tx + tw, ty + th);   // the whole tile is the button
    }

    /**
     * The set temperature's colour: cold blue at 16 °C running to the interface's own red (Pal.AMB, the
     * fan bars and lit tiles) at 30 °C and above. Used on the seat cards and the header's quick climate.
     */
    static int tempColour(double t) {
        if (Double.isNaN(t)) return Pal.FAINT;
        int cold = Pal.night ? 0xFF4D8FEA : 0xFF1F5FC8, hot = Pal.AMB;
        float f = (float) Math.max(0, Math.min(1, (t - 16.0) / 14.0));
        return 0xFF000000
                | Math.round(((cold >> 16) & 0xFF) + f * (((hot >> 16) & 0xFF) - ((cold >> 16) & 0xFF))) << 16
                | Math.round(((cold >> 8) & 0xFF) + f * (((hot >> 8) & 0xFF) - ((cold >> 8) & 0xFF))) << 8
                | Math.round((cold & 0xFF) + f * ((hot & 0xFF) - (cold & 0xFF)));
    }

    private void zone(Canvas c, Draw d, int s, float x, float top, float bot, String title, double t, Integer heat, Integer vent, boolean ctl, boolean ventFitted, boolean wheel) {
        float w = ZONE_W, cx = x + w / 2;
        d.card(c, x, top, w, bot - top, title, null, 0);
        if (ctl) {
            stepBtn(c, d, cx - 32, top + 64, "+", plus[s]);
            stepBtn(c, d, cx - 32, top + 300, "−", minus[s]);
        } else { minus[s].setEmpty(); plus[s].setEmpty(); }
        String v = Double.isNaN(t) ? Draw.DASH : String.format(java.util.Locale.US, "%.1f", t);
        float tw = d.text(c, cx, top + 260, v, 110, tempColour(t), Draw.COND, Draw.C);
        if (!Double.isNaN(t)) d.text(c, cx + tw / 2 + 4, top + 200, "°", 30, Pal.SILVER, Draw.MED, Draw.L);
        if (!ctl) d.text(c, cx, top + 300, "set temperature", 15, Pal.DIM, Draw.MED, Draw.C);
        // seat tiles along the bottom: heat, ventilation (when fitted), wheel heat (when fitted)
        int n = 1 + (ventFitted ? 1 : 0) + (wheel ? 1 : 0);
        float gap = 10, bw = (w - 48 - gap * (n - 1)) / n, by = bot - 96, bh = 72;
        int i = 0;
        seatTile(c, d, x + 24 + i++ * (bw + gap), by, bw, bh, "Seat heat", heat, heatTile[s]);
        if (ventFitted) seatTile(c, d, x + 24 + i++ * (bw + gap), by, bw, bh, "Seat vent", vent, ventTile[s]);
        else ventTile[s].setEmpty();
        if (wheel) seatTile(c, d, x + 24 + i * (bw + gap), by, bw, bh, "Wheel heat", car.wheelHeat, wheelTile);
        else if (s == 0) wheelTile.setEmpty();
    }

    private static void seatTile(Canvas c, Draw d, float x, float y, float w, float h, String label, Integer lvl, RectF out) {
        boolean lit = lvl != null && lvl > 0;
        d.rect(c, x, y, w, h, 16, lit ? Pal.AMB_FILL : Pal.CARD2);
        if (lit) d.rectS(c, x, y, w, h, 16, 0, Pal.AMB, 1.5f);
        d.text(c, x + w / 2, y + 28, label, 16, Pal.TEXT, Draw.MED, Draw.C);
        d.text(c, x + w / 2, y + 58, lvl == null ? Draw.DASH : lvl == 0 ? "off" : String.valueOf(lvl), 26, lvl == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.C);
        out.set(x, y, x + w, y + h);
    }

    private static void stepBtn(Canvas c, Draw d, float x, float y, String label, RectF out) {
        d.rect(c, x, y, 64, 64, 18, Pal.CARD);
        d.rectS(c, x, y, 64, 64, 18, 0, Pal.EDGE, 1.2f);
        d.text(c, x + 32, y + 44, label, 34, Pal.TEXT, Draw.MED, Draw.C);
        out.set(x - 14, y - 10, x + 78, y + 74);
    }

    /** A climate toggle as on the board: lit tiles red-edged; null value = not reported. */
    private static void tile(Canvas c, Draw d, float x, float y, float w, float h, String name, Integer v, boolean state) {
        boolean lit = v != null && v != 0;
        d.rect(c, x, y, w, h, 14, lit ? Pal.AMB_FILL : Pal.CARD2);
        if (lit) d.rectS(c, x, y, w, h, 14, 0, Pal.AMB, 1.5f);
        d.textFit(c, x + w / 2, y + h / 2 + 7, name, 18, w - 16, state && v == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.C);
    }

    /**
     * A seated person facing right (the dash), on a 72 x 56 grid centred at cx, cy: arrows from the
     * dash to the face (0), face and feet (1), feet (2), feet and windscreen (3), windscreen (4).
     */
    private void airIcon(Canvas c, Draw d, float cx, float cy, int mode, boolean on) {
        float k = 1.15f, ox = cx - 36 * k, oy = cy - 28 * k;
        android.graphics.Paint p = d.stroke;
        p.setStrokeWidth(3 * k);
        p.setColor(on ? Pal.SILVER : Pal.DIM);
        ip.reset();
        ip.addCircle(ox + 22 * k, oy + 14 * k, 6 * k, android.graphics.Path.Direction.CW);
        ip.moveTo(ox + 22 * k, oy + 21 * k); ip.lineTo(ox + 25 * k, oy + 38 * k); ip.lineTo(ox + 41 * k, oy + 38 * k); ip.lineTo(ox + 44 * k, oy + 54 * k);
        ip.moveTo(ox + 14 * k, oy + 22 * k); ip.lineTo(ox + 14 * k, oy + 46 * k); ip.lineTo(ox + 40 * k, oy + 46 * k);
        c.drawPath(ip, p);
        boolean face = mode == 0 || mode == 1, feet = mode >= 1 && mode <= 3, screen = mode >= 3;
        if (screen) {   // the windscreen, and air up onto it
            p.setStrokeWidth(3 * k); p.setColor(Pal.FAINT);
            c.drawLine(ox + 54 * k, oy + 2 * k, ox + 68 * k, oy + 22 * k, p);
        }
        p.setStrokeWidth(3.5f * k);
        p.setColor(on ? Pal.AMB2 : Pal.AMB);
        ip.reset();
        if (face) arrow(ox, oy, k, 66, 14, 34, 14);
        if (feet) arrow(ox, oy, k, 66, 50, 50, 50);
        if (screen) arrow(ox, oy, k, 58, 34, 62, 16);
        c.drawPath(ip, p);
    }

    private void arrow(float ox, float oy, float k, float x1, float y1, float x2, float y2) {
        ip.moveTo(ox + x1 * k, oy + y1 * k); ip.lineTo(ox + x2 * k, oy + y2 * k);
        double a = Math.atan2(y2 - y1, x2 - x1), h = 6.2;
        for (int sgn = -1; sgn <= 1; sgn += 2) {
            double b = a + Math.PI - sgn * 0.5;
            ip.moveTo(ox + x2 * k, oy + y2 * k);
            ip.lineTo(ox + (float) (x2 + h * Math.cos(b)) * k, oy + (float) (y2 + h * Math.sin(b)) * k);
        }
    }

    private void mini(Canvas c, Draw d, float x, float y, String label, String v, String unit) {
        d.text(c, x, y + 6, label, 16, Pal.DIM, Draw.MED, Draw.L);
        float w = d.text(c, x, y + 56, v, Draw.DASH.equals(v) || v.length() < 6 ? 40 : 26, Draw.DASH.equals(v) ? Pal.FAINT : Pal.TEXT, Draw.REG, Draw.L);
        if (!unit.isEmpty() && !Draw.DASH.equals(v)) d.text(c, x + w + 6, y + 56, unit, 16, Pal.DIM, Draw.MED, Draw.L);
    }
}
