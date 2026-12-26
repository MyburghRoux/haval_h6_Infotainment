package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * Home (driver, 2026-12-19: "a home page with all the most important day-to-day stuff"). One look:
 * speed, fuel and range, windows and sunroof (with Close all), alerts (Alerts; driver, 2026-12-26, in place of this drive),
 * now playing (driver, 2026-12-20; the header leaves out the climate and the song here), and climate:
 * sliders for the temperature (both sides at once) and the fan, and four buttons (driver, 2026-12-20:
 * tyres off Home; no A/C or Power, the car has its own buttons for those).
 * Tapping a card opens its full page.
 */
final class HomePage extends Page {
    interface Go { void to(int page); }
    /** Not a tab: CarPlay's navigation screen. */
    static final int TO_CARPLAY_MAPS = -3;
    static final int TO_DRIVE = 0, TO_CLIMATE = 3, TO_FUEL = 13, TO_SOUND = 19;
    /** The quick climate buttons, in the Climate page's names and actions. */
    // the driver's pick (2026-12-20): air to the head and to head and feet in place of the defrosts
    static final String[] AC_NAMES = {"Auto", "Recirculate", "Head", "Head & feet"};
    static final int[] AC_ACTIONS = {Car.H_AUTO, Car.H_RECIRC, Car.H_AIRFLOW, Car.H_AIRFLOW};
    /** The air direction (Car.H_AIRFLOW: 0 face, 1 face and feet) each direction button sets. */
    static final int[] AC_AIR = {-1, -1, 0, 1};

    private final Car car;
    private final Go go;
    private final RectF speedR = new RectF(), fuelR = new RectF(), openR = new RectF(), climR = new RectF(), musicR = new RectF();
    /** Now playing: previous, play / pause, next. */
    private final RectF prevBtn = new RectF(), playBtn = new RectF(), nextBtn = new RectF();
    private final android.graphics.Paint bmp = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Path icon = new android.graphics.Path();
    private boolean panning;
    private final RectF[] acBtn = {new RectF(), new RectF(), new RectF(), new RectF()};
    /** The two sliders: where each track runs (x0..x1) and the band a finger can grab it in. */
    private final RectF tempZone = new RectF(), fanZone = new RectF();
    private float tempX0, tempX1, fanX0, fanX1;
    private int dragging = -1;   // 0 temperature, 1 fan
    private final RectF closeAllBtn = new RectF();
    private long closeArmed;

    HomePage(Car car, Go go) { super("Home"); this.car = car; this.go = go; }

    @Override void draw(Canvas c, Draw d, Car car) {
        // only what's drawn this time can be tapped
        for (RectF r : new RectF[]{speedR, fuelR, openR, climR, musicR, alertsR, bumpB, holeB, prevBtn, playBtn, nextBtn, closeAllBtn, tempZone, fanZone}) r.setEmpty();
        for (RectF r : acBtn) r.setEmpty();
        alertR.clear(); alertGo.clear(); alertsOn = false;
        holeOn = false;
        boolean m = mapOn();
        if (m && mapFull) { map(c, d, 32, 80, 1856, 532); return; }   // the expand button: the map fills the page
        // the map takes the left column, with the speed on it (driver, 2026-12-21); off: Speed and Fuel
        if (m) map(c, d, 32, 80, 560, 532);
        else {
            speed(c, d, 32, 80, 560, 250);
            fuel(c, d, 32, 350, 560, 262);
        }
        openings(c, d, 612, 80, 640, 250);
        alerts(c, d, 612, 350, 640, 262);
        music(c, d, 1272, 80, 616, 250);
        quickAc(c, d, 1272, 350, 616, 262);
    }

    @Override boolean tap(float x, float y) {
        if (closeAllBtn.contains(x, y)) {
            // a second tap within 5 s, as on Climate, so a stray tap can't shut every window
            long now = System.currentTimeMillis();
            if (!car.controls.enabled() || now - closeArmed <= 5000) { closeArmed = 0; car.controls.allOpenings(false); }
            else closeArmed = now;
            return true;
        }
        if (alertTap(x, y)) return true;
        if (mapTap(x, y)) return true;
        if (slide(x, y)) return true;
        for (int i = 0; i < acBtn.length; i++) {
            if (!acBtn[i].contains(x, y)) continue;
            if (AC_AIR[i] >= 0) { car.controls.value("Air " + AC_NAMES[i], Car.H_AIRFLOW, AC_AIR[i]); return true; }
            Integer v = acValue(i);
            car.controls.toggle(AC_NAMES[i], AC_ACTIONS[i], v == null || v == 0);   // says "Controls are off" when they are
            return true;
        }
        if (speedR.contains(x, y)) { go.to(TO_DRIVE); return true; }
        if (fuelR.contains(x, y)) { go.to(TO_FUEL); return true; }
        if (openR.contains(x, y) || climR.contains(x, y)) { go.to(TO_CLIMATE); return true; }
        NowPlaying m = car.music;
        if (m != null && m.line() != null) {
            if (prevBtn.contains(x, y)) { m.previous(); return true; }
            if (playBtn.contains(x, y)) { m.playPause(); return true; }
            if (nextBtn.contains(x, y)) { m.next(); return true; }
        }
        if (musicR.contains(x, y)) { go.to(TO_SOUND); return true; }
        return false;
    }

    // ------------------------------------------------------------------ sliders
    @Override boolean dragStart(float x, float y) {
        // a finger on the map (not on its buttons) pans it; Re-centre follows the car again
        if (holeOn && hole.contains(x, y) && !zinB.contains(x, y) && !zoutB.contains(x, y) && !upB.contains(x, y)
                && !fullB.contains(x, y) && !recB.contains(x, y) && !navBtn.contains(x, y) && !dropB.contains(x, y) && !keepB.contains(x, y) && MapHost.CURRENT[0] != null) {
            mapDrag = true; follow = false; dragX = x; dragY = y;
            return true;
        }
        dragging = !car.controls.enabled() ? -1 : tempZone.contains(x, y) ? 0 : fanZone.contains(x, y) ? 1 : -1;
        return dragging >= 0;
    }
    @Override void dragMove(float x, float y) {
        if (mapDrag) { panMap(x, y); return; }
        if (dragging >= 0 && !Float.isNaN(x)) set(dragging, x); }
    @Override void dragEnd(float x, float y) {
        if (mapDrag) { panMap(x, y); mapDrag = false; return; }
        if (dragging >= 0 && !Float.isNaN(x)) set(dragging, x); dragging = -1; }

    private void panMap(float x, float y) {
        MapHost mh = MapHost.CURRENT[0];
        if (mh == null || Float.isNaN(x) || hole.height() <= 0) return;
        float s = mh.heightPx() / hole.height();
        mh.panBy((x - dragX) * s, (y - dragY) * s);
        dragX = x; dragY = y;
    }

    /** A tap on a slider's band sets it there. */
    private boolean slide(float x, float y) {
        int which = tempZone.contains(x, y) ? 0 : fanZone.contains(x, y) ? 1 : -1;
        if (which < 0) return false;
        if (car.controls.enabled()) set(which, x);
        return true;
    }

    private void set(int which, float x) {
        if (which == 0) {
            float f = Math.max(0, Math.min(1, (x - tempX0) / (tempX1 - tempX0)));
            car.quick.setTemp(Math.round(Controls.TEMP_MIN + f * (Controls.TEMP_MAX - Controls.TEMP_MIN)));   // both sides
        } else {
            float f = Math.max(0, Math.min(1, (x - fanX0) / (fanX1 - fanX0)));
            car.quick.setFan(1 + Math.round(f * (Controls.FAN_MAX - 1)));
        }
    }

    @Override boolean animating() { return panning || holeOn || alertsOn || closeArmed > 0 && System.currentTimeMillis() - closeArmed <= 5000; }

    // ------------------------------------------------------------------ cards
    private void speed(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "SPEED", null, 0);
        speedR.set(x, y, x + w, y + h);
        double s = car.speedOrGps();
        d.snap = true;
        float nw = d.text(c, x + 24, y + 170, Draw.f0(s), 120, Double.isNaN(s) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.snap = false;
        d.text(c, x + 32 + nw, y + 170, "km/h", 22, Pal.SILVER, Draw.MED, Draw.L);
        String gear = car.gearLabel();
        d.text(c, x + w - 24, y + 120, gear == null ? Draw.DASH : gear, 64, Pal.AMB, Draw.COND, Draw.R);
        double r = car.rpm;
        d.text(c, x + w - 24, y + 170, Double.isNaN(r) ? Draw.DASH + " rpm" : Math.round(r / 10.0) * 10 + " rpm", 24, Pal.SILVER, Draw.MED, Draw.R);
        double out = car.outsideC;
        d.text(c, x + 24, y + h - 24, "Outside " + (Double.isNaN(out) ? Draw.DASH : Math.round(out) + " °C"), 22, Pal.SILVER, Draw.MED, Draw.L);
    }

    private void fuel(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "FUEL & RANGE", null, 0);
        fuelR.set(x, y, x + w, y + h);
        double fp = car.fuelPct, rk = car.rangeKm;
        boolean low = (car.fuelLow != null && car.fuelLow == 1) || (!Double.isNaN(fp) && fp < 12);
        float nw = d.text(c, x + 24, y + 136, Draw.f0(rk), 80, Double.isNaN(rk) ? Pal.FAINT : low ? Pal.WARN2 : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 32 + nw, y + 136, "km range", 22, Pal.SILVER, Draw.MED, Draw.L);
        d.bar(c, x + 24, y + 160, w - 48, 12, Double.isNaN(fp) ? Double.NaN : fp / 100, low ? Pal.WARN : Pal.BLUE);
        String l = Double.isNaN(car.fuelL) ? "" : " · " + Math.round(car.fuelL) + " L";
        d.text(c, x + 24, y + 204, Double.isNaN(fp) ? Draw.DASH : Math.round(fp) + "% in the tank" + l + (low ? " · low" : ""), 22, low ? Pal.WARN2 : Pal.DIM, Draw.MED, Draw.L);
        double v = car.slot[5];
        d.text(c, x + 24, y + h - 22, "12 V battery " + (Double.isNaN(v) ? Draw.DASH : Draw.f1(v) + " V"), 20, !Double.isNaN(v) && v < 12.2 ? Pal.WARN2 : Pal.SILVER, Draw.MED, Draw.L);
    }

    private void openings(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "WINDOWS & ROOF", null, 0);
        openR.set(x, y, x + w, y + h - 76);
        int open = 0;
        float cw = (w - 48) / 2;
        for (int i = 0; i < 4; i++) {
            String t = Car.windowText(car.winPos[i]);
            boolean o = car.winPos[i] != null && car.winPos[i] != Car.POS_UP;
            if (o) open++;
            // as the car sits (right-hand drive): passenger and rear left on the left, driver and rear right on the right
            int col = i == 0 || i == 3 ? 1 : 0;
            float tx = x + 24 + col * cw, ty = y + 84 + (i / 2) * 36;
            d.text(c, tx, ty, Car.WIN_NAMES[i], 22, Pal.SILVER, Draw.MED, Draw.L);
            d.text(c, tx + cw - 16, ty, t == null ? Draw.DASH : t, 22, o ? Pal.AMB2 : t == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        }
        String rt = Car.roofText(car.roof, false);
        boolean ro = rt != null && !rt.equals("Closed");
        if (ro) open++;
        if (car.roofFitted) {
            d.text(c, x + 24, y + 156, "Sunroof", 22, Pal.SILVER, Draw.MED, Draw.L);
            d.text(c, x + 24 + cw - 16, y + 156, rt == null ? Draw.DASH : rt, 22, ro ? Pal.AMB2 : rt == null ? Pal.FAINT : Pal.TEXT, Draw.MED, Draw.R);
        }
        if (open > 0) DrivePage.caps(c, d, x + w - 24, y + 38, open + " OPEN", Pal.AMB);
        else DrivePage.caps(c, d, x + w - 24, y + 38, "ALL CLOSED", Pal.GREEN);
        boolean armed = closeArmed > 0 && System.currentTimeMillis() - closeArmed <= 5000;
        TrailPage.flatButton(c, d, x + 24, y + h - 74, w - 48, 62, armed ? "Tap again to close all" : "Close all", armed, closeAllBtn);
    }


    // ------------------------------------------------------------------ map (driver, 2026-12-21)
    /**
     * The offline map: the map and where you are (directions stay with CarPlay). Header button Map: on, it
     * takes the left column (the speed shows on it); off, Speed and Fuel are back. The expand button on the
     * map fills the page with it. Zoom only with + and −, in set distances (top to bottom of the map).
     */
    static final String K_MAP_ON = "map.on", K_ZSTEP = "map.zstep", K_UP = "map.up";
    static final int[] STEPS = {200, 500, 1000, 2000, 5000, 10000, 20000, 50000};
    private static final android.graphics.Paint CLEAR = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    static { CLEAR.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)); }
    private final android.graphics.Path mp = new android.graphics.Path();
    private final android.graphics.Paint mpaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    /** The map's see-through part (page units) while it shows, for DashView to put the map there. */
    private final RectF hole = new RectF();
    private boolean holeOn, mapFull, follow = true, camDirty = true, mapDrag;
    private final RectF zinB = new RectF(), dropB = new RectF(), keepB = new RectF(), zoutB = new RectF(), upB = new RectF(), fullB = new RectF(), recB = new RectF();
    /** The Directions button: CarPlay's navigation screen (CarPlay does turn-by-turn). */
    private final RectF navBtn = new RectF();
    private long lastFixAt, roadAt;
    private double lastHead;
    private String road;
    private float dragX, dragY;
    /** The drive so far, lon / lat pairs, a point every 15 m or so. */
    private final double[] trail = new double[2 * 800];
    private int trailN;
    /**
     * The line's tip follows the car arrow (driver, 2026-12-21: "draws a red line where I've driven in sections,
     * pops up and draws in front of the car"). The camera glides to each fix over a second, so the line ends
     * where the camera is in that glide, not at the newest fix, and grows a little every frame.
     */
    private double glideFromLat = Double.NaN, glideFromLon, glideToLat, glideToLon;
    private long glideAt, trailSentAt;
    private int glideMs;
    private boolean trailDirty, lastIsFix;
    private double[] trailOut = new double[0];

    boolean mapOn() { return car.prefs.getBoolean(K_MAP_ON, true); }
    private boolean headingUp() { return car.prefs.getBoolean(K_UP, false); }
    private int zstep() { return Math.max(0, Math.min(STEPS.length - 1, car.prefs.getInt(K_ZSTEP, 2))); }
    static String stepName(int m) { return m < 1000 ? m + " m" : (m / 1000) + " km"; }

    @Override String headerButton() { return "Map"; }
    @Override boolean headerLit() { return mapOn(); }
    @Override void headerTap() { car.prefs.edit().putBoolean(K_MAP_ON, !mapOn()).apply(); mapFull = false; camDirty = true; }
    @Override android.graphics.RectF mapHole() { return holeOn ? hole : null; }

    /** The zoom at which the map's height covers the set distance (512 px tiles, as MapLibre). */
    private double zoomFor(double lat, int heightPx) {
        return Math.log(40075016.686 * Math.cos(Math.toRadians(lat)) * Math.max(100, heightPx) / (512.0 * STEPS[zstep()])) / Math.log(2);
    }

    private void map(Canvas c, Draw d, float x, float y, float w, float h) {
        MapHost mh = MapHost.CURRENT[0];
        d.card(c, x, y, w, h, "MAP", car.gpsFix ? "© OPENSTREETMAP" : "NO GPS FIX · © OPENSTREETMAP", 0);
        float mx = x + 16, my = y + 58, mw = w - 32, mH = h - 74;
        hole.set(mx, my, mx + mw, my + mH);
        holeOn = mh != null;
        zinB.setEmpty(); zoutB.setEmpty(); upB.setEmpty(); fullB.setEmpty(); recB.setEmpty(); navBtn.setEmpty(); dropB.setEmpty(); keepB.setEmpty();
        if (mh == null || !mh.ready()) {
            d.rect(c, mx, my, mw, mH, 14, Pal.CARD2);
            String why = mh == null ? "The map isn't in this build" : mh.problem();
            d.textFit(c, mx + mw / 2, my + mH / 2, why, 22, mw - 48, Pal.DIM, Draw.MED, Draw.C);
            if (mh != null && why.startsWith("No map"))
                d.textFit(c, mx + mw / 2, my + mH / 2 + 34, "Copy western-cape.pmtiles to Android/data/com.haval.h6dash/files/maps", 17, mw - 48, Pal.FAINT, Draw.MED, Draw.C);
            return;
        }
        // see-through: the map, drawn underneath, shows here
        c.drawRoundRect(hole, 14, 14, CLEAR);
        int hPx = mh.heightPx();
        float s = hPx / mH;   // screen pixels per page unit
        boolean up = headingUp();

        // where we are: the GPS fix, else the last place the car stood, else the middle of Cape Town
        double lat = car.lat, lon = car.lon;
        boolean fix = car.gpsFix && !Double.isNaN(lat);
        if (!fix) {
            lat = car.prefs.contains("loc.lat") ? car.prefs.getFloat("loc.lat", 0) : -33.9249;
            lon = car.prefs.contains("loc.lon") ? car.prefs.getFloat("loc.lon", 0) : 18.4241;
        }
        if (!Double.isNaN(car.headingDeg)) lastHead = car.headingDeg;
        float pad = up ? hPx * 0.32f : 0;
        if (follow && (camDirty || (fix && car.fixAt != lastFixAt))) {
            // glide to each new fix over a second: the next one comes about then, so it moves evenly
            int ms = camDirty ? 0 : 1000;
            double[] tip = glideTip(System.currentTimeMillis());
            glideFromLat = tip == null || ms == 0 ? lat : tip[0]; glideFromLon = tip == null || ms == 0 ? lon : tip[1];
            glideToLat = lat; glideToLon = lon; glideAt = System.currentTimeMillis(); glideMs = ms;
            mh.follow(lat, lon, up ? lastHead : 0, zoomFor(lat, hPx), pad, ms);
            lastFixAt = car.fixAt; camDirty = false;
        }
        if (fix) addTrail(lat, lon);
        sendTrail(mh, fix && follow);
        RoadWatch rw = RoadWatch.get(car.context());
        sendPotholes(mh, rw);

        // the car: at the camera's focus while following, else wherever it is on the map
        float cx, cy;
        if (follow) { cx = mx + mw / 2; cy = my + (pad + (hPx - pad) / 2) / s; }
        else {
            float[] v = mh.toView(lat, lon);
            if (v == null) { cx = cy = -1; } else { cx = mx + v[0] / s; cy = my + v[1] / s; }
        }
        if (cx >= mx && cx <= mx + mw && cy >= my && cy <= my + mH) {
            c.save();
            c.clipRect(hole);
            carArrow(c, d, cx, cy, (float) (lastHead - mh.bearing()), fix);
            c.restore();
            long now = System.currentTimeMillis();
            if (now - roadAt > 2000) { roadAt = now; road = mh.roadAt((cx - mx) * s, (cy - my) * s); }
        }

        // a tapped pothole: ringed, with Remove and Keep above the bar (driver, 2026-12-26)
        if (picked != null && (System.currentTimeMillis() - pickedAt > 10000 || !rw.potholes.contains(picked))) picked = null;
        if (picked != null) {
            float[] v = mh.toView(picked.lat, picked.lon);
            if (v != null) {
                c.save(); c.clipRect(hole);
                d.ring(c, mx + v[0] / s, my + v[1] / s, 24, Pal.RED, 4);
                c.restore();
            }
            float px = mx + 88, py = my + mH - 84 - 84, pw = Math.min(520, mw - 100);
            d.rect(c, px, py, pw, 74, 14, Pal.CARD);
            d.rectS(c, px, py, pw, 74, 14, 0, Pal.RED, 2);
            d.text(c, px + 16, py + 33, picked.name(), 20, Pal.TEXT, Draw.BOLD, Draw.L);
            d.text(c, px + 16, py + 57, picked.hits > 1 ? "Hit " + picked.hits + " times" : picked.hits == 1 ? "Hit once" : "You added it", 16, Pal.SILVER, Draw.MED, Draw.L);
            TrailPage.flatButton(c, d, px + pw - 8 - 110 - 12 - 140, py + 7, 140, 60, "Remove", true, dropB);
            TrailPage.flatButton(c, d, px + pw - 8 - 110, py + 7, 110, 60, "Keep", false, keepB);
        }

        // left: zoom in, the set distance, zoom out, north / heading up, full map
        float bx = mx + 12 + 32;
        mapBtn(c, d, bx, my + 12 + 32, zinB);
        plus(c, d, bx, my + 44, true);
        d.text(c, bx, my + 104, stepName(STEPS[zstep()]), 20, Pal.TEXT, Draw.COND, Draw.C);
        mapBtn(c, d, bx, my + 114 + 32, zoutB);
        plus(c, d, bx, my + 146, false);
        mapBtn(c, d, bx, my + 200 + 32, upB);
        if (up) arrowUp(c, d, bx, my + 232); else d.text(c, bx, my + 241, "N", 26, Pal.TEXT, Draw.BOLD, Draw.C);
        if (mH >= 420) {
            mapBtn(c, d, bx, my + 276 + 32, fullB);
            expandIcon(c, d, bx, my + 308, mapFull);
        }
        // a pothole coming up (Road watch's warning): how far, between the buttons and the speed
        RoadWatch.Pothole ah = rw.ahead;
        double ahM = rw.aheadM;
        float warnX1 = mx + 88;
        double sp = car.speedOrGps();
        String st = Double.isNaN(sp) ? Draw.DASH : Draw.f0(sp);
        float nw = d.width(st, 64, Draw.COND), uw = d.width("km/h", 18, Draw.MED), bw = Math.max(120, nw + uw + 44);
        float sx = mx + mw - 12 - bw;
        d.rect(c, sx, my + 12, bw, 84, 14, Pal.CARD);
        d.rectS(c, sx, my + 12, bw, 84, 14, 0, Pal.EDGE, 1);
        d.snap = true;
        d.text(c, sx + (bw - nw - uw - 6) / 2, my + 78, st, 64, Pal.TEXT, Draw.COND, Draw.L);
        d.snap = false;
        d.text(c, sx + (bw + nw - uw + 6) / 2, my + 78, "km/h", 18, Pal.SILVER, Draw.MED, Draw.L);
        if (!follow) TrailPage.flatButton(c, d, mx + mw - 12 - 180, my + 108, 180, 60, "Re-centre", false, recB);
        if (ah != null && !Double.isNaN(ahM)) potholeChip(c, d, warnX1, my + 12, sx - 12 - warnX1, ah, ahM);
        // bottom: the road and heading, and directions through CarPlay
        float barY = my + mH - 84, cw = Math.min(260, mw * 0.45f);
        d.rect(c, mx + 12, barY, mw - 24, 72, 14, Pal.CARD);
        d.rectS(c, mx + 12, barY, mw - 24, 72, 14, 0, Pal.EDGE, 1);
        String where = road == null ? (fix ? "Off road" : "Waiting for GPS") : road.isEmpty() ? "Unnamed road" : road;
        String head = Double.isNaN(lastHead) || !fix ? "" : "  ·  " + compass(lastHead);
        d.textFit(c, mx + 32, barY + 45, where + head, 24, mw - 24 - cw - 52, Pal.TEXT, Draw.MED, Draw.L);
        TrailPage.flatButton(c, d, mx + mw - 18 - cw, barY + 6, cw, 60, "Directions: CarPlay", true, navBtn);
    }

    /** Road watch's potholes to the map, when they or the one ahead change (and every 10 s, for a new map style). */
    private int holesSent = -1; private RoadWatch.Pothole aheadSent; private long holesAt;
    private void sendPotholes(MapHost mh, RoadWatch rw) {
        RoadWatch.Pothole ah = rw.ahead;
        long now = System.currentTimeMillis();
        if (rw.changes == holesSent && ah == aheadSent && now - holesAt < 10000) return;
        holesSent = rw.changes; aheadSent = ah; holesAt = now;
        double[] pts; int[] hits; int n = 0, ahead = -1;
        synchronized (rw.potholes) {
            pts = new double[rw.potholes.size() * 2]; hits = new int[rw.potholes.size()];
            for (RoadWatch.Pothole q : rw.potholes) {
                if (q == ah) ahead = n;
                pts[n * 2] = q.lon; pts[n * 2 + 1] = q.lat; hits[n] = Math.max(1, q.hits); n++;
            }
        }
        mh.potholes(pts, hits, n, ahead);
    }

    /** "⚠ 120 m  Pothole / hit 3 times", in the danger red, on the map. */
    private void potholeChip(Canvas c, Draw d, float x, float y, float maxW, RoadWatch.Pothole q, double m) {
        String n = String.valueOf(Math.round(m / 10) * 10);
        String sub = !q.bump && q.hits > 1 ? "hit " + q.hits + " times" : "ahead";
        float nw = d.width(n, 44, Draw.COND), uw = d.width("m", 18, Draw.MED);
        float tw = Math.max(d.width(q.name(), 18, Draw.MED), d.width(sub, 15, Draw.MED));
        float w = Math.min(maxW, 16 + 40 + 12 + nw + 4 + uw + 12 + tw + 20);
        if (w < 140) return;
        d.rect(c, x, y, w, 84, 14, Pal.CARD);
        d.rectS(c, x, y, w, 84, 14, 0, Pal.RED, 2);
        // warning triangle
        android.graphics.Paint p = mpaint;
        float tx = x + 16, ty = y + 22;
        p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(3.2f); p.setColor(Pal.RED);
        p.setStrokeJoin(android.graphics.Paint.Join.ROUND); p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        mp.reset(); mp.moveTo(tx + 20, ty + 4); mp.lineTo(tx + 37, ty + 34); mp.lineTo(tx + 3, ty + 34); mp.close();
        c.drawPath(mp, p);
        c.drawLine(tx + 20, ty + 15, tx + 20, ty + 24, p);
        p.setStyle(android.graphics.Paint.Style.FILL); c.drawCircle(tx + 20, ty + 29, 2.1f, p);
        float ax = tx + 40 + 12;
        d.text(c, ax, y + 62, n, 44, Pal.RED, Draw.COND, Draw.L);
        d.text(c, ax + nw + 4, y + 62, "m", 18, Pal.SILVER, Draw.MED, Draw.L);
        float lx = ax + nw + 4 + uw + 12;
        d.textFit(c, lx, y + 44, q.name(), 18, x + w - 16 - lx, Pal.TEXT, Draw.MED, Draw.L);
        d.textFit(c, lx, y + 64, sub, 15, x + w - 16 - lx, Pal.SILVER, Draw.MED, Draw.L);
    }

    private void addTrail(double lat, double lon) {
        if (trailN > 0) {
            double plon = trail[(trailN - 1) * 2], plat = trail[(trailN - 1) * 2 + 1];
            if (plon == lon && plat == lat) return;
            double dx = (lon - plon) * 111320 * Math.cos(Math.toRadians(lat)), dy = (lat - plat) * 110540;
            if (dx * dx + dy * dy < 15 * 15) { lastIsFix = false; return; }
        }
        if (trailN == trail.length / 2) { System.arraycopy(trail, 2, trail, 0, trail.length - 2); trailN--; }
        trail[trailN * 2] = lon; trail[trailN * 2 + 1] = lat; trailN++;
        lastIsFix = true; trailDirty = true;
    }

    /** Where the camera is in its glide to the newest fix (null: no glide yet). Linear, as MapPane eases. */
    private double[] glideTip(long now) {
        if (Double.isNaN(glideFromLat)) return null;
        double t = glideMs <= 0 ? 1 : Math.max(0, Math.min(1, (now - glideAt) / (double) glideMs));
        return new double[]{glideFromLat + (glideToLat - glideFromLat) * t, glideFromLon + (glideToLon - glideFromLon) * t};
    }

    /** The driven line, its tip at the car arrow while following; about 10 times a second while it glides. */
    private void sendTrail(MapHost mh, boolean tipAtCar) {
        long now = System.currentTimeMillis();
        boolean gliding = tipAtCar && glideMs > 0 && now - glideAt < glideMs + 100;
        if (!trailDirty && !(gliding && now - trailSentAt >= 100)) return;
        trailDirty = false; trailSentAt = now;
        double[] tip = tipAtCar ? glideTip(now) : null;
        if (tip == null) { mh.trail(trail, trailN); return; }
        // the newest stored point is the fix the camera is still gliding to: the tip stands in for it
        int keep = lastIsFix && trailN > 0 && trail[(trailN - 1) * 2] == glideToLon && trail[(trailN - 1) * 2 + 1] == glideToLat ? trailN - 1 : trailN;
        if (trailOut.length < (keep + 1) * 2) trailOut = new double[trail.length + 2];
        System.arraycopy(trail, 0, trailOut, 0, keep * 2);
        trailOut[keep * 2] = tip[1]; trailOut[keep * 2 + 1] = tip[0];
        mh.trail(trailOut, keep + 1);
    }

    /** A round map button, 64 px, with a 76 px target. */
    private void mapBtn(Canvas c, Draw d, float cx, float cy, RectF out) {
        d.circle(c, cx, cy, 32, Pal.CARD);
        d.ring(c, cx, cy, 32, Pal.EDGE, 1);
        out.set(cx - 38, cy - 38, cx + 38, cy + 38);
    }
    private void plus(Canvas c, Draw d, float cx, float cy, boolean vertical) {
        d.line(c, cx - 11, cy, cx + 11, cy, Pal.TEXT, 3);
        if (vertical) d.line(c, cx, cy - 11, cx, cy + 11, Pal.TEXT, 3);
    }
    private void arrowUp(Canvas c, Draw d, float cx, float cy) {
        d.line(c, cx, cy - 13, cx, cy + 13, Pal.TEXT, 3);
        d.line(c, cx - 9, cy - 4, cx, cy - 13, Pal.TEXT, 3);
        d.line(c, cx + 9, cy - 4, cx, cy - 13, Pal.TEXT, 3);
    }
    /** Four corners pointing out (expand) or in (back to the card). */
    private void expandIcon(Canvas c, Draw d, float cx, float cy, boolean in) {
        float a = 11, b = 4;
        for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
            float px = cx + sx * (in ? b : a), py = cy + sy * (in ? b : a), o = in ? 7 : -7;   // out from the corner, or in
            d.line(c, px, py, px + sx * o, py, Pal.TEXT, 2.6f);
            d.line(c, px, py, px, py + sy * o, Pal.TEXT, 2.6f);
        }
    }
    /** Where you are: a soft ring and the arrow, turned to the heading on the map as it's drawn. */
    private void carArrow(Canvas c, Draw d, float cx, float cy, float rot, boolean fix) {
        int col = fix ? Pal.AMB : Pal.DIM;
        android.graphics.Paint p = mpaint;
        p.setStyle(android.graphics.Paint.Style.FILL);
        p.setColor((col & 0x00ffffff) | 0x30000000); c.drawCircle(cx, cy, 30, p);
        p.setColor(Pal.CARD); c.drawCircle(cx, cy, 18, p);
        p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(2); p.setColor(col); c.drawCircle(cx, cy, 18, p);
        p.setStyle(android.graphics.Paint.Style.FILL);
        c.save(); c.rotate(rot, cx, cy);
        mp.reset(); mp.moveTo(cx, cy - 12); mp.lineTo(cx + 9, cy + 9); mp.lineTo(cx, cy + 4); mp.lineTo(cx - 9, cy + 9); mp.close();
        c.drawPath(mp, p);
        c.restore();
    }

    private RoadWatch.Pothole picked;
    private long pickedAt;

    /** The saved pothole under a tap on the map (within 40 px), or null. */
    private RoadWatch.Pothole potholeAt(MapHost mh, float x, float y) {
        if (mh == null || !mh.ready() || mh.heightPx() <= 0) return null;
        float s = mh.heightPx() / hole.height();
        RoadWatch rw = RoadWatch.get(car.context());
        RoadWatch.Pothole best = null; double bd = 40;
        synchronized (rw.potholes) {
            for (RoadWatch.Pothole q : rw.potholes) {
                float[] v = mh.toView(q.lat, q.lon);
                if (v == null) continue;
                double dd = Math.hypot(hole.left + v[0] / s - x, hole.top + v[1] / s - y);
                if (dd < bd) { bd = dd; best = q; }
            }
        }
        return best;
    }

    private boolean mapTap(float x, float y) {
        if (!holeOn) return false;
        MapHost mh = MapHost.CURRENT[0];
        if (dropB.contains(x, y)) { if (picked != null) RoadWatch.get(car.context()).forget(picked); picked = null; return true; }
        if (keepB.contains(x, y)) { picked = null; return true; }
        if (zinB.contains(x, y) || zoutB.contains(x, y)) {
            int z = Math.max(0, Math.min(STEPS.length - 1, zstep() + (zinB.contains(x, y) ? -1 : 1)));
            car.prefs.edit().putInt(K_ZSTEP, z).apply();
            if (follow) camDirty = true;
            else if (mh != null) mh.zoomTo(zoomFor(car.lat, mh.heightPx()));
            return true;
        }
        if (upB.contains(x, y)) { car.prefs.edit().putBoolean(K_UP, !headingUp()).apply(); follow = true; camDirty = true; return true; }
        if (fullB.contains(x, y)) { mapFull = !mapFull; camDirty = true; return true; }
        if (recB.contains(x, y)) { follow = true; camDirty = true; return true; }
        if (navBtn.contains(x, y)) { go.to(TO_CARPLAY_MAPS); return true; }
        if (!hole.contains(x, y)) return false;
        picked = potholeAt(mh, x, y); pickedAt = System.currentTimeMillis();   // the rest of the map: nothing (a drag pans it)
        return true;
    }

    private static String compass(double deg) {
        String[] n = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return n[(int) Math.round(((deg % 360) + 360) % 360 / 45) % 8];
    }

    // ------------------------------------------------------------------ alerts (driver, 2026-12-26, in place of this drive)
    private final java.util.List<RectF> alertR = new java.util.ArrayList<RectF>();
    private final java.util.List<Runnable> alertGo = new java.util.ArrayList<Runnable>();
    private final RectF bumpB = new RectF(), holeB = new RectF();
    private RoadWatch.Pothole asked;
    private boolean alertsOn, demoAnswered;
    private final RectF alertsR = new RectF();
    /** Why the last tap on the card couldn't add anything, for 5 s. */
    private String cantAdd;
    private long cantAt;

    @Override boolean showsAlerts() { return !(mapOn() && mapFull); }

    /** Up to three rows, the most important first; a felt jolt takes the bottom with "What was that?": speed bump or pothole. */
    private void alerts(Canvas c, Draw d, float x, float y, float w, float h) {
        long now = System.currentTimeMillis();
        java.util.List<Alerts.Item> l = Alerts.now(car, now);
        if (cantAdd != null) { if (now - cantAt < 5000) l.add(0, new Alerts.Item(Alerts.WARN, "Can't add one here", cantAdd)); else cantAdd = null; }
        alertsR.set(x, y, x + w, y + h);
        asked = car.demo ? null : RoadWatch.get(car.context()).asking(now);
        boolean ask = asked != null || (car.demo && !demoAnswered);
        int fit = ask ? 1 : 3, more = l.size() - fit;
        alertsOn = ask || !l.isEmpty();
        d.card(c, x, y, w, h, "ALERTS", null, 0);
        if (more > 0) DrivePage.caps(c, d, x + w - 24, y + 38, "+" + more + " MORE", Pal.DIM);
        if (!alertsOn) {
            d.text(c, x + 24, y + 116, "All quiet", 34, Pal.FAINT, Draw.COND, Draw.L);
            d.textWrap(c, x + 24, y + 156, w - 48, "Tap to add a pothole or speed bump you just passed.", 19, Pal.SILVER, Draw.MED);
            if (!Auto.last.isEmpty()) d.textFit(c, x + 24, y + h - 22, "Last: " + Auto.last, 18, w - 48, Pal.DIM, Draw.MED, Draw.L);
            return;
        }
        for (int i = 0; i < l.size() && i < fit; i++) alertRow(c, d, x + 16, y + 54 + i * 68, w - 32, 62, l.get(i), now);
        if (!ask) return;
        float qy = y + h - 134;
        long left = asked == null ? 16000 : asked.at + RoadWatch.ASK_MS - now;   // then it goes away
        d.rect(c, x + 16, qy, w - 32, 122, 14, Pal.WARN_ROW);
        d.text(c, x + 32, qy + 36, asked != null && asked.own ? "Add one here?" : "What was that?", 26, Pal.TEXT, Draw.BOLD, Draw.L);
        d.text(c, x + w - 32, qy + 34, Alerts.left(left), 24, Pal.WARN2, Draw.COND, Draw.R);
        float bw = (w - 64 - 12) / 2;
        TrailPage.flatButton(c, d, x + 32, qy + 50, bw, 62, "Speed bump", true, bumpB);
        TrailPage.flatButton(c, d, x + 44 + bw, qy + 50, bw, 62, "Pothole", true, holeB);
    }

    private void alertRow(Canvas c, Draw d, float x, float y, float w, float h, Alerts.Item i, long now) {
        int col = i.kind == Alerts.RED ? Pal.RED : i.kind == Alerts.WARN ? Pal.WARN2 : i.kind == Alerts.GOOD ? Pal.GREEN : Pal.TEXT;
        d.rect(c, x, y, w, h, 14, i.kind == Alerts.RED ? Pal.HOT_ROW : i.kind == Alerts.WARN ? Pal.WARN_ROW : i.kind == Alerts.GOOD ? Pal.OK_FILL : Pal.CARD2);
        float tw = w - 32;
        String r = i.until > 0 ? Alerts.left(i.until - now) : i.right;
        if (r != null) { d.text(c, x + w - 16, y + 41, r, 32, col, Draw.COND, Draw.R); tw -= d.width(r, 32, Draw.COND) + 16; }
        d.textFit(c, x + 16, y + 27, i.text, 21, tw, col, Draw.BOLD, Draw.L);
        d.textFit(c, x + 16, y + 49, i.sub, 16, tw, Pal.SILVER, Draw.MED, Draw.L);
        if (i.until > 0 && i.total > 0) {
            float f = Math.max(0, Math.min(1, (i.until - now) / (float) i.total));
            d.rect(c, x + 16, y + h - 7, (w - 32) * f, 3, 1.5f, col);
        }
        if (i.tap != null) { alertR.add(new RectF(x, y, x + w, y + h)); alertGo.add(i.tap); }
    }

    private boolean alertTap(float x, float y) {
        boolean bump = bumpB.contains(x, y);
        if (bump || holeB.contains(x, y)) {
            if (car.demo) demoAnswered = true; else if (asked != null) RoadWatch.get(car.context()).answer(asked, bump);
            return true;
        }
        for (int i = 0; i < alertR.size(); i++) if (alertR.get(i).contains(x, y)) { alertGo.get(i).run(); return true; }
        if (!alertsR.contains(x, y)) return false;
        // the rest of the card: add one by hand; tapped again, never mind
        if (car.demo) demoAnswered = !demoAnswered;
        else if (asked == null) { cantAdd = RoadWatch.get(car.context()).addHere(car, System.currentTimeMillis()); cantAt = System.currentTimeMillis(); }
        else if (asked.own) RoadWatch.get(car.context()).dismiss(asked);
        return true;
    }

    /**
     * Now playing (driver, 2026-12-20, in place of this drive): what the car plays (Bluetooth, CarPlay when it
     * publishes), with the art, how far in, and previous / play-pause / next as 64 px buttons. The rest of
     * the card opens Sound.
     */
    private void music(Canvas c, Draw d, float x, float y, float w, float h) {
        prevBtn.setEmpty(); playBtn.setEmpty(); nextBtn.setEmpty();
        panning = false;
        NowPlaying m = car.music;
        String line = m == null ? null : m.line();
        String src = m == null || m.source == null ? "" : m.source.toUpperCase(java.util.Locale.US);
        d.card(c, x, y, w, h, "NOW PLAYING", line == null ? null : (m.playing ? src : "PAUSED"), 0);
        musicR.set(x, y, x + w, y + h);
        float ix = x + 24, iw = w - 48;
        if (line == null) {
            d.text(c, ix, y + 120, "Nothing playing", 34, Pal.FAINT, Draw.COND, Draw.L);
            d.textFit(c, ix, y + 162, "Play from the phone, radio or USB and it shows here.", 19, iw, Pal.SILVER, Draw.MED, Draw.L);
            return;
        }
        android.graphics.Bitmap art = m.art;
        float tx = ix;
        if (art != null) {
            float sz = 112;
            c.drawBitmap(art, new android.graphics.Rect(0, 0, art.getWidth(), art.getHeight()), new RectF(ix, y + 58, ix + sz, y + 58 + sz), bmp);
            tx += sz + 20;
        }
        float tw = x + w - 24 - tx;
        c.save();
        c.clipRect(tx, y + 50, tx + tw, y + 180);
        if (m.title != null) panning |= d.marquee(c, "home.title", tx, y + 100, m.title, 34, tw, m.playing ? Pal.TEXT : Pal.DIM, Draw.COND);
        else panning |= d.marquee(c, "home.title", tx, y + 100, line, 34, tw, m.playing ? Pal.TEXT : Pal.DIM, Draw.COND);
        if (m.artist != null && !m.artist.isEmpty()) panning |= d.marquee(c, "home.artist", tx, y + 136, m.artist, 22, tw, Pal.SILVER, Draw.MED);
        c.restore();
        long dur = m.durMs, pos = m.positionNow();
        if (dur > 0 && pos >= 0) {
            d.rect(c, tx, y + 156, tw, 6, 3, Pal.TRACK);
            d.rect(c, tx, y + 156, tw * Math.min(1f, pos / (float) dur), 6, 3, Pal.AMB);
        }
        // previous / play-pause / next
        // under the title, between the two times (album art takes the left: CarPlay sends it)
        float cy = y + h - 44, cx = tx + tw / 2, gap = Math.min(120, tw / 2 - 108);
        roundBtn(c, d, cx - gap, cy, 30, Pal.CARD2, prevBtn);
        roundBtn(c, d, cx, cy, 32, Pal.AMB, playBtn);
        roundBtn(c, d, cx + gap, cy, 30, Pal.CARD2, nextBtn);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(Pal.TEXT);
        skip(c, p, cx - gap, cy, -1);
        skip(c, p, cx + gap, cy, 1);
        p.setColor(0xFFFFFFFF);
        if (m.playing) { c.drawRect(cx - 9, cy - 11, cx - 3, cy + 11, p); c.drawRect(cx + 3, cy - 11, cx + 9, cy + 11, p); }
        else { icon.reset(); icon.moveTo(cx - 7, cy - 12); icon.lineTo(cx + 12, cy); icon.lineTo(cx - 7, cy + 12); icon.close(); c.drawPath(icon, p); }
        if (dur > 0 && pos >= 0) {
            d.text(c, tx, cy + 8, SongCard.time(pos), 18, Pal.DIM, Draw.MED, Draw.L);
            d.text(c, x + w - 24, cy + 8, SongCard.time(dur), 18, Pal.DIM, Draw.MED, Draw.R);
        }
    }

    /** A round button with a 76 px target. */
    private static void roundBtn(Canvas c, Draw d, float cx, float cy, float r, int col, RectF out) {
        d.circle(c, cx, cy, r, col);
        out.set(cx - 44, cy - 38, cx + 44, cy + 38);
    }

    /** A skip icon: two triangles and a bar, pointing left (-1) or right (+1). */
    private void skip(Canvas c, android.graphics.Paint p, float cx, float cy, int dir) {
        icon.reset();
        icon.moveTo(cx - dir * 9, cy - 10); icon.lineTo(cx + dir * 3, cy); icon.lineTo(cx - dir * 9, cy + 10); icon.close();
        icon.moveTo(cx - dir * 1, cy - 10); icon.lineTo(cx + dir * 11, cy); icon.lineTo(cx - dir * 1, cy + 10); icon.close();
        c.drawPath(icon, p);
        c.drawRect(Math.min(cx + dir * 11, cx + dir * 14), cy - 10, Math.max(cx + dir * 11, cx + dir * 14), cy + 10, p);
    }

    private Integer acValue(int i) {
        switch (i) {
            case 0: return car.auto; case 1: return car.recirc;
            default: return car.airflow == AC_AIR[i] ? 1 : 0;
        }
    }

    /**
     * Quick climate: a temperature slider that sets both sides at once (as the header does), a fan
     * slider (1 to 7), and four one-tap buttons lit when on. Values show at once; the car gets them a
     * second after the finger stops.
     */
    private void quickAc(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "CLIMATE", null, 0);
        climR.set(x, y, x + w, y + h);   // a tap off the controls opens Climate
        Controls k = car.controls;
        boolean ctl = k.enabled();
        long age = System.currentTimeMillis() - k.lastAt;
        boolean recent = k.lastAt != 0 && age < 8000;
        DrivePage.caps(c, d, x + w - 24, y + 38, !ctl ? "CONTROLS OFF" : recent ? (k.lastOk > 0 ? "CAR CONFIRMED" : k.lastOk == 0 ? "SENDING" : "NOT SENT") : "BOTH SIDES",
                !ctl ? Pal.WARN2 : recent ? (k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB : Pal.RED) : Pal.DIM);
        float ix = x + 24, iw = w - 48, lab = 72, valW = 96;
        QuickClimate q = car.quick;
        double t = q.temp(), f = q.fan();
        // temperature
        float ty = y + 92;
        tempX0 = ix + lab + 16; tempX1 = ix + iw - valW - 16;
        d.text(c, ix, ty + 8, "Temp", 22, Pal.SILVER, Draw.MED, Draw.L);
        double tf = Double.isNaN(t) ? Double.NaN : (t * 10 - Controls.TEMP_MIN) / (double) (Controls.TEMP_MAX - Controls.TEMP_MIN);
        slider(c, d, tempX0, tempX1, ty, tf, ctl ? ClimatePage.tempColour(t) : Pal.FAINT);
        d.text(c, ix + iw, ty + 14, Double.isNaN(t) ? Draw.DASH : String.format(java.util.Locale.US, "%.1f°", t), 40,
                Double.isNaN(t) ? Pal.FAINT : ClimatePage.tempColour(t), Draw.COND, Draw.R);
        tempZone.set(ix, ty - 32, ix + iw, ty + 28);
        // fan
        float fy = y + 152;
        fanX0 = tempX0; fanX1 = tempX1;
        d.text(c, ix, fy + 8, "Fan", 22, Pal.SILVER, Draw.MED, Draw.L);
        for (int n = 1; n <= Controls.FAN_MAX; n++) {   // a tick for each speed
            float tx = fanX0 + (fanX1 - fanX0) * (n - 1) / (Controls.FAN_MAX - 1f);
            d.rect(c, tx - 1.5f, fy + 12, 3, 8, 1.5f, Pal.EDGE);
        }
        double ff = Double.isNaN(f) || f < 1 ? (Double.isNaN(f) ? Double.NaN : 0) : (f - 1) / (Controls.FAN_MAX - 1.0);
        slider(c, d, fanX0, fanX1, fy, ff, ctl ? Pal.AMB : Pal.FAINT);
        d.text(c, ix + iw, fy + 14, Double.isNaN(f) ? Draw.DASH : f <= 0 ? "off" : String.valueOf(Math.round(f)), 40,
                Double.isNaN(f) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.R);
        fanZone.set(ix, fy - 28, ix + iw, fy + 32);
        // four buttons
        float g = 10, bw = (iw - 3 * g) / 4, bh = 60, by = y + h - bh - 14;
        for (int i = 0; i < acBtn.length; i++) {
            Integer v = acValue(i);
            TrailPage.flatButton(c, d, ix + i * (bw + g), by, bw, bh, AC_NAMES[i], v != null && v != 0, acBtn[i]);
        }
    }

    /** A track with the part up to the value filled and a round handle (frac NaN: no handle). */
    private static void slider(Canvas c, Draw d, float x0, float x1, float cy, double frac, int col) {
        d.rect(c, x0, cy - 6, x1 - x0, 12, 6, Pal.TRACK);
        if (Double.isNaN(frac)) return;
        float hx = x0 + (x1 - x0) * (float) Math.max(0, Math.min(1, frac));
        d.rect(c, x0, cy - 6, hx - x0, 12, 6, col);
        d.circle(c, hx, cy, 20, col);
        d.circle(c, hx, cy, 9, Pal.CARD);
    }
}
