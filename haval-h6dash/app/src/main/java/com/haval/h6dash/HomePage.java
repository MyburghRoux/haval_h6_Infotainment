package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.RectF;

/**
 * Home (driver, 2026-12-19: "a home page with all the most important day-to-day stuff"). One look:
 * speed, fuel and range, windows and sunroof (with Close all), this drive, now playing (driver, 2026-12-20, in
 * place of this drive; the header leaves out the climate and the song here), and climate:
 * sliders for the temperature (both sides at once) and the fan, and four buttons (driver, 2026-12-20:
 * tyres off Home; no A/C or Power, the car has its own buttons for those).
 * Tapping a card opens its full page.
 */
final class HomePage extends Page {
    interface Go { void to(int page); }
    static final int TO_DRIVE = 0, TO_TRIP = 1, TO_CLIMATE = 3, TO_FUEL = 13, TO_SOUND = 19;
    /** The quick climate buttons, in the Climate page's names and actions. */
    // the driver's pick (2026-12-20): air to the head and to head and feet in place of the defrosts
    static final String[] AC_NAMES = {"Auto", "Recirculate", "Head", "Head & feet"};
    static final int[] AC_ACTIONS = {Car.H_AUTO, Car.H_RECIRC, Car.H_AIRFLOW, Car.H_AIRFLOW};
    /** The air direction (Car.H_AIRFLOW: 0 face, 1 face and feet) each direction button sets. */
    static final int[] AC_AIR = {-1, -1, 0, 1};

    private final Car car;
    private final Go go;
    private final RectF speedR = new RectF(), fuelR = new RectF(), openR = new RectF(), climR = new RectF(), musicR = new RectF(), tripR = new RectF();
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
        speed(c, d, 32, 80, 560, 250);
        fuel(c, d, 32, 350, 560, 262);
        openings(c, d, 612, 80, 640, 250);
        drive(c, d, 612, 350, 640, 262);   // this drive where the climate summary was (driver, 2026-12-20)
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
        if (tripR.contains(x, y)) { go.to(TO_TRIP); return true; }
        return false;
    }

    // ------------------------------------------------------------------ sliders
    @Override boolean dragStart(float x, float y) {
        dragging = !car.controls.enabled() ? -1 : tempZone.contains(x, y) ? 0 : fanZone.contains(x, y) ? 1 : -1;
        return dragging >= 0;
    }
    @Override void dragMove(float x, float y) { if (dragging >= 0 && !Float.isNaN(x)) set(dragging, x); }
    @Override void dragEnd(float x, float y) { if (dragging >= 0 && !Float.isNaN(x)) set(dragging, x); dragging = -1; }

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

    @Override boolean animating() { return panning || closeArmed > 0 && System.currentTimeMillis() - closeArmed <= 5000; }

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


    private void drive(Canvas c, Draw d, float x, float y, float w, float h) {
        d.card(c, x, y, w, h, "THIS DRIVE", null, 0);
        tripR.set(x, y, x + w, y + h);
        Trip t = car.trips[Car.TRIP_DRIVE];
        double km = t.km(), per = t.perHundred(car.tankL), avg = t.avgKmh();
        float nw = d.text(c, x + 24, y + 150, Draw.f1(km), 96, Double.isNaN(km) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.L);
        d.text(c, x + 32 + nw, y + 150, "km", 22, Pal.SILVER, Draw.MED, Draw.L);
        long min = Math.round(t.driveSec / 60);
        String time = min < 60 ? min + " min" : (min / 60) + " h " + (min % 60) + " min";
        d.textFit(c, x + 24, y + 196, time + "  ·  " + (Double.isNaN(avg) ? Draw.DASH : Math.round(avg) + " km/h avg") + "  ·  "
                + (Double.isNaN(per) ? Draw.DASH : Draw.f1(per) + " L/100"), 22, w - 48, Pal.TEXT, Draw.MED, Draw.L);
        d.textFit(c, x + 24, y + h - 22, Auto.last.isEmpty() ? "Trips, fuel and the logbook: Trips." : "Last automation: " + Auto.last, 19, w - 48, Pal.SILVER, Draw.MED, Draw.L);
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
