package com.haval.h6dash;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/**
 * Comfort › Sound. Three views tune the car's own amplifier (CarSound, driver 2026-12-23): Equaliser, Surround and
 * Speakers. The fourth, App effects, is Android's equaliser and loudness (SoundFx, 2026-12-19).
 */
final class SoundPage extends Page {
    private final Car car;
    private final RectF eqSw = new RectF(), loudSw = new RectF();
    private final RectF[] presetR = rects(SoundFx.PRESETS.length), upR = rects(SoundFx.BANDS), downR = rects(SoundFx.BANDS), loudR = rects(3);

    static final String[] VIEWS = {"Equaliser", "Surround", "Speakers", "App effects"};
    static final int V_EQ = 0, V_SURROUND = 1, V_SPEAKERS = 2, V_APP = 3;
    int view;

    /** What can be tapped now, as last drawn. */
    private static final class Hit { final RectF r; final Runnable go; Hit(RectF r, Runnable go) { this.r = r; this.go = go; } }
    private List<Hit> hits = new ArrayList<Hit>(), drawing = new ArrayList<Hit>();
    private RectF hit(Runnable go) { RectF r = new RectF(); drawing.add(new Hit(r, go)); return r; }

    SoundPage(Car car) { super("Sound"); this.car = car; }

    private static RectF[] rects(int n) { RectF[] r = new RectF[n]; for (int i = 0; i < n; i++) r[i] = new RectF(); return r; }

    @Override void onShow() { CarSound.pageShown = true; SoundFx.apply(car.prefs); }
    @Override void onHide() { CarSound.pageShown = false; }

    // ---------------------------------------------------------------- changes
    /** The tune is kept and its group sent; the first change also switches the tuning on, and then everything goes. */
    private void put(float[] v, int groups, int preset) {
        boolean was = CarSound.on(car.prefs);
        CarSound.save(car.prefs, v, preset);
        car.controls.sound(was ? groups : CarSound.ALL);
    }
    private void set(int i, float val) {
        float[] v = CarSound.tune(car.prefs);
        v[i] = CarSound.clamp(i, val);
        int g = CarSound.group(i);
        put(v, g, g == CarSound.EQ ? -1 : CarSound.presetNo(car.prefs));
    }
    private void bump(int i, int dir) { set(i, CarSound.step(i, CarSound.tune(car.prefs)[i], dir)); }
    private void master(boolean on) {
        car.prefs.edit().putBoolean(CarSound.K_ON, on).apply();
        if (on) car.controls.sound(CarSound.ALL); else car.controls.soundStock();
    }
    /** Whole car, front and rear are the car's own seat setting; the driver's is ours, on top of whole car. */
    private void seat(int s, boolean driver) {
        float[] v = CarSound.tune(car.prefs);
        if (driver) CarSound.save(car.prefs, CarSound.driver(v), CarSound.presetNo(car.prefs));   // needs the tuning on
        else CarSound.keep(car.prefs, CarSound.seated(v, s));
        car.controls.soundOwn("Sound seat " + (driver ? "driver" : SEATS[s == 0 ? 0 : s + 1].toLowerCase(java.util.Locale.US)), CarSound.SEAT, s);
    }
    private void own(String name, int which, int by) {
        Integer v = CarSound.own[which];
        if (v == null) return;     // not read yet: no guessing where it stands
        int n = Math.max(-10, Math.min(10, v + by));
        CarSound.own[which] = n;   // shown at once; the car's answer replaces it
        car.controls.soundOwn(name + " " + n, which, n);
    }

    // ---------------------------------------------------------------- touch
    private int slotArmed = -1; private long slotAt;
    private int band;                       // 0 bass, 1 mid, 2 treble
    private final RectF graph = new RectF();
    private boolean dragged; private long sentAt;

    @Override boolean tap(float x, float y) {
        for (Hit h : hits) if (h.r.contains(x, y)) { h.go.run(); return true; }
        if (view != V_APP) {
            if (view == V_EQ && graph.contains(x, y)) { band = nearest(x); return true; }
            return false;
        }
        SharedPreferences p = car.prefs;
        boolean hit = false;
        if (eqSw.contains(x, y)) { p.edit().putBoolean(SoundFx.K_EQ_ON, !SoundFx.eqOn(p)).apply(); hit = true; }
        else if (loudSw.contains(x, y)) { p.edit().putBoolean(SoundFx.K_LOUD, !SoundFx.loudOn(p)).apply(); hit = true; }
        for (int i = 0; !hit && i < presetR.length; i++) if (presetR[i].contains(x, y)) { SoundFx.usePreset(p, i); p.edit().putBoolean(SoundFx.K_EQ_ON, true).apply(); hit = true; }
        for (int i = 0; !hit && i < SoundFx.BANDS; i++) {
            if (upR[i].contains(x, y)) { SoundFx.nudge(p, i, 1); p.edit().putBoolean(SoundFx.K_EQ_ON, true).apply(); hit = true; }
            else if (downR[i].contains(x, y)) { SoundFx.nudge(p, i, -1); p.edit().putBoolean(SoundFx.K_EQ_ON, true).apply(); hit = true; }
        }
        for (int i = 0; !hit && i < 3; i++) if (loudR[i].contains(x, y)) { p.edit().putInt(SoundFx.K_LOUD_LVL, i).putBoolean(SoundFx.K_LOUD, true).apply(); hit = true; }
        if (hit) SoundFx.apply(p);
        return hit;
    }

    private static final double LO = Math.log(20), HI = Math.log(20000);
    private float gx(double hz) { return graph.left + (float) ((Math.log(hz) - LO) / (HI - LO)) * graph.width(); }
    private float gy(double db) { return graph.centerY() - (float) (db / 12) * graph.height() / 2; }
    private int nearest(float x) {
        float[] v = CarSound.tune(car.prefs);
        int b = 0;
        for (int i = 1; i < 3; i++) if (Math.abs(gx(v[i * 3]) - x) < Math.abs(gx(v[b * 3]) - x)) b = i;
        return b;
    }

    @Override boolean dragStart(float x, float y) {
        if (view != V_EQ || !graph.contains(x, y)) return false;
        band = nearest(x);
        dragged = false;
        return true;
    }
    @Override void dragMove(float x, float y) {
        if (Float.isNaN(x)) return;
        float[] v = CarSound.tune(car.prefs);
        double hz = Math.exp(LO + (x - graph.left) / graph.width() * (HI - LO)), db = (graph.centerY() - y) / (graph.height() / 2) * 12;
        float hs = band == 0 ? 5 : band == 1 ? 50 : 500;
        v[band * 3] = CarSound.clamp(band * 3, Math.round(hz / hs) * hs);
        v[band * 3 + 2] = CarSound.clamp(band * 3 + 2, Math.round(db * 2) / 2f);
        boolean was = CarSound.on(car.prefs);
        CarSound.save(car.prefs, v, -1);
        dragged = true;
        long now = android.os.SystemClock.uptimeMillis();
        if (!was || now - sentAt > 200) { sentAt = now; car.controls.sound(was ? CarSound.EQ : CarSound.ALL); }   // heard while the finger moves
    }
    @Override void dragEnd(float x, float y) { dragMove(x, y); if (dragged) car.controls.sound(CarSound.EQ); dragged = false; }

    // ---------------------------------------------------------------- drawing
    private static final float TOP = 152, HT = 460;

    @Override void draw(Canvas c, Draw d, Car car) {
        drawing = new ArrayList<Hit>();
        graph.setEmpty();
        float[] v = CarSound.tune(car.prefs);
        bar(c, d);
        if (view == V_EQ) { eq(c, d, v, 32, TOP, 1200, HT); presets(c, d, 1248, TOP, 640, HT); }
        else if (view == V_SURROUND) surround(c, d, v);
        else if (view == V_SPEAKERS) speakers(c, d, v);
        else { appEqualiser(c, d, 32, TOP, 1200, HT); appLoudness(c, d, 1248, TOP, 640, HT); }
        hits = drawing;
    }

    /** The views, and the switch for the tuning with what it did last. */
    private void bar(Canvas c, Draw d) {
        for (int i = 0; i < VIEWS.length; i++) {
            final int n = i;
            TrailPage.flatButton(c, d, 32 + i * 196, 84, 184, 56, VIEWS[i], view == i, hit(new Runnable() { public void run() { view = n; } }));
        }
        if (view == V_APP) return;
        final boolean on = CarSound.on(car.prefs);
        SettingsPage.toggle(c, d, 1876, 112, on, hit(new Runnable() { public void run() { master(!on); } }));
        d.text(c, 1780, 119, "Amplifier tuning", 20, Pal.TEXT, Draw.MED, Draw.R);
        Controls k = car.controls;
        boolean fresh = k.last.startsWith("Sound") && System.currentTimeMillis() - k.lastAt < 8000;
        String s = fresh ? k.last : !on ? "Off: the car's own sound" : SoundFx.eqOn(car.prefs) ? "On. The app equaliser is on too" : "On, put back at every start";
        d.textFit(c, 1610, 119, s, 18, 770, fresh && k.lastOk < 0 ? Pal.WARN2 : Pal.DIM, Draw.MED, Draw.R);
    }

    private static final String[] BANDS = {"Bass", "Mid", "Treble"};
    private final Path path = new Path();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void eq(Canvas c, Draw d, float[] v, float x, float y, float w, float h) {
        boolean on = CarSound.on(car.prefs);
        d.card(c, x, y, w, h, "EQUALISER", null, 0);
        graph.set(x + 76, y + 56, x + w - 24, y + 292);
        for (int db = -10; db <= 10; db += 5) {
            d.line(c, graph.left, gy(db), graph.right, gy(db), Pal.EDGE, db == 0 ? 2 : 1);
            d.text(c, graph.left - 12, gy(db) + 6, (db > 0 ? "+" : "") + db, 17, Pal.DIM, Draw.MED, Draw.R);
        }
        int[] marks = {50, 100, 200, 500, 1000, 2000, 5000, 10000};
        for (int m : marks) {
            d.line(c, gx(m), graph.top, gx(m), graph.bottom, Pal.EDGE, 1);
            d.text(c, gx(m), graph.bottom + 24, m >= 1000 ? m / 1000 + "k" : "" + m, 17, Pal.DIM, Draw.MED, Draw.C);
        }
        path.reset();
        for (int i = 0; i <= 200; i++) {
            double hz = Math.exp(LO + (HI - LO) * i / 200);
            float px = gx(hz), py = Math.max(graph.top, Math.min(graph.bottom, gy(CarSound.curve(v, hz))));
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
        }
        line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(4); line.setColor(on ? Pal.AMB : Pal.DIM);
        c.drawPath(path, line);
        for (int b = 0; b < 3; b++) {
            float hx = gx(v[b * 3]), hy = gy(v[b * 3 + 2]);
            d.circle(c, hx, hy, b == band ? 18 : 13, on ? Pal.AMB : Pal.BLUE);
            d.circle(c, hx, hy, b == band ? 8 : 5, Pal.CARD);
        }
        float cy = y + h - 48;
        for (int b = 0; b < 3; b++) {
            final int n = b;
            TrailPage.flatButton(c, d, x + 24 + b * 124, cy - 28, 112, 56, BANDS[b], band == b, hit(new Runnable() { public void run() { band = n; } }));
        }
        step(c, d, x + w - 24 - 2 * 264, cy, "FREQUENCY", band * 3, v);
        step(c, d, x + w - 24 - 264, cy, "WIDTH (Q)", band * 3 + 1, v);
        step(c, d, x + w - 24, cy, "GAIN", band * 3 + 2, v);
    }

    /** − value + for one value of the tune, right edge at xr, with a caption above. */
    private void step(Canvas c, Draw d, float xr, float cy, String cap, final int i, float[] v) {
        if (cap != null) d.text(c, xr - 126, cy - 42, cap, 17, Pal.DIM, Draw.MED, Draw.C, 0.06f);
        RectF minus = hit(new Runnable() { public void run() { bump(i, -1); } }), plus = hit(new Runnable() { public void run() { bump(i, 1); } });
        SettingsPage.stepper(c, d, xr, cy, CarSound.show(i, v[i]), minus, plus);
    }

    private void presets(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        boolean on = CarSound.on(p);
        d.card(c, x, y, w, h, "PRESETS", null, 0);
        float bw = (w - 48 - 12) / 2;
        for (int i = 0; i < CarSound.PRESETS.length; i++) {
            final int n = i;
            TrailPage.flatButton(c, d, x + 24 + (i % 2) * (bw + 12), y + 56 + (i / 2) * 66, bw, 56, CarSound.PRESETS[i], on && CarSound.presetNo(p) == i,
                    hit(new Runnable() { public void run() { put(CarSound.preset(CarSound.tune(car.prefs), n), CarSound.EQ, n); } }));
        }
        d.text(c, x + 24, y + 290, "MY TUNES", 18, Pal.DIM, Draw.MED, Draw.L, 0.08f);
        d.text(c, x + w - 24, y + 290, "Everything but the seat, balance and fade", 17, Pal.DIM, Draw.MED, Draw.R);
        float sw = (w - 48 - 24) / 3;
        String now = CarSound.text(CarSound.tune(p));
        for (int i = 0; i < 3; i++) {
            final int n = i;
            final float[] kept = CarSound.slot(p, i);
            float sx = x + 24 + i * (sw + 12);
            String name = String.valueOf((char) ('A' + i));
            TrailPage.flatButton(c, d, sx, y + 308, sw, 60, kept == null ? name + ": empty" : "Play " + name, on && kept != null && CarSound.text(kept).equals(now),
                    hit(new Runnable() { public void run() { if (kept != null) put(kept, CarSound.ALL, -1); } }));
            boolean sure = slotArmed == i && System.currentTimeMillis() - slotAt < 4000;
            TrailPage.flatButton(c, d, sx, y + 380, sw, 56, sure ? "Replace " + name + "?" : "Save " + name, sure, hit(new Runnable() { public void run() {
                if (kept == null || (slotArmed == n && System.currentTimeMillis() - slotAt < 4000)) { CarSound.saveSlot(car.prefs, n, CarSound.tune(car.prefs)); slotArmed = -1; }
                else { slotArmed = n; slotAt = System.currentTimeMillis(); }
            } }));
        }
    }

    // ---------------------------------------------------------------- surround
    private static final String[] MODES = {"Car's own", "Music", "Cinema", "Pro", "Mono", "LCRS"};
    private static final int[] MODE_NO = {-1, 2, 0, 1, 3, 4};   // the library's order: cinema, pro, music, mono, LCRS

    private void surround(Canvas c, Draw d, float[] v) {
        float w = 452, g = 16, y = TOP;
        float x = 32;
        d.card(c, x, y, w, HT, "DTS", null, 0);
        final Integer dts = car.demo ? Integer.valueOf(1) : CarSound.own[CarSound.DTS];
        SettingsPage.toggle(c, d, x + w - 24, y + 36, dts == null ? null : dts == 1, hit(new Runnable() { public void run() {
            if (dts != null) car.controls.soundOwn("Sound DTS " + (dts == 1 ? "off" : "on"), CarSound.DTS, 1 - dts);
        } }));
        float bw = (w - 60) / 2;
        for (int i = 0; i < MODES.length; i++) {
            final int m = MODE_NO[i];
            TrailPage.flatButton(c, d, x + 24 + (i % 2) * (bw + 12), y + 80 + (i / 2) * 68, bw, 56, MODES[i], Math.round(v[CarSound.LISTEN]) == m,
                    hit(new Runnable() { public void run() { set(CarSound.LISTEN, m); } }));
        }
        d.wrap(c, x + 24, y + 312, w - 48, "The switch is the car's own DTS setting. A listening mode only does something while it's on. "
                + "Going back to Car's own takes a restart of the head unit.", 18, Pal.DIM, Draw.MED, 25);

        x += w + g;
        d.card(c, x, y, w, HT, "STAGE", null, 0);
        onOff(c, d, x, y + 92, w, "Lift the front", CarSound.FOCUS_F, v);
        onOff(c, d, x, y + 156, w, "Lift the rear", CarSound.FOCUS_R, v);
        onOff(c, d, x, y + 220, w, "Lift the voices", CarSound.FOCUS_C, v);
        amount(c, d, x, y + 284, w, "Voices", CarSound.CENTRE, v);
        onOff(c, d, x, y + 348, w, "Phantom centre", CarSound.PHANTOM, v);
        d.wrap(c, x + 24, y + 408, w - 48, "Raises the sound to ear height and puts singers in the middle.", 17, Pal.DIM, Draw.MED, 23);

        x += w + g;
        d.card(c, x, y, w, HT, "BASS BOOST", null, 0);
        onOff(c, d, x, y + 92, w, "Front speakers", CarSound.BOOST_F, v);
        amount(c, d, x, y + 156, w, "Front", CarSound.BOOST_F_AMT, v);
        onOff(c, d, x, y + 220, w, "Rear speakers", CarSound.BOOST_R, v);
        amount(c, d, x, y + 284, w, "Rear", CarSound.BOOST_R_AMT, v);
        onOff(c, d, x, y + 348, w, "Subwoofer", CarSound.BOOST_S, v);
        d.wrap(c, x + 24, y + 408, w - 48, "If the doors rattle or crackle, turn the amount down.", 17, Pal.DIM, Draw.MED, 23);

        x += w + g;
        d.card(c, x, y, w, HT, "LEVEL", null, 0);
        onOff(c, d, x, y + 92, w, "Even out songs", CarSound.LEVELER, v);
        onOff(c, d, x, y + 156, w, "Level control", CarSound.ALE, v);
        amount(c, d, x, y + 220, w, "Peak limit", CarSound.LIMIT, v);
        amount(c, d, x, y + 284, w, "Reference", CarSound.REF, v);
        amount(c, d, x, y + 348, w, "Smoothing", CarSound.SMOOTH, v);
        amount(c, d, x, y + 412, w, "Input", CarSound.INPUT, v);
    }

    private void onOff(Canvas c, Draw d, float x, float cy, float w, String name, final int i, float[] v) {
        final boolean on = v[i] >= 0.5f;
        d.text(c, x + 24, cy + 7, name, 21, Pal.TEXT, Draw.MED, Draw.L);
        SettingsPage.toggle(c, d, x + w - 24, cy, on, hit(new Runnable() { public void run() { set(i, on ? 0 : 1); } }));
    }
    private void amount(Canvas c, Draw d, float x, float cy, float w, String name, int i, float[] v) {
        d.textFit(c, x + 24, cy + 7, name, 21, w - 48 - 264, Pal.TEXT, Draw.MED, Draw.L);
        step(c, d, x + w - 24, cy, null, i, v);
    }

    // ---------------------------------------------------------------- speakers
    private static final String[] SEATS = {"Whole car", "Driver", "Front", "Rear"};
    private static final String[] SPEEDS = {"Off", "Low", "Medium", "High"};
    /** By place on the card: left speakers on the left, as you sit. */
    private static final int[] SPEAKER = {CarSound.D_FL, CarSound.D_FR, CarSound.D_RL, CarSound.D_RR, CarSound.D_C, CarSound.D_SUB};
    private static final String[] SPEAKER_NAME = {"FRONT LEFT", "FRONT RIGHT", "REAR LEFT", "REAR RIGHT", "CENTRE, IF FITTED", "SUBWOOFER, IF FITTED"};

    private void speakers(Canvas c, Draw d, float[] v) {
        float y = TOP, x = 32, w = 560;
        boolean on = CarSound.on(car.prefs);
        d.card(c, x, y, w, HT, "TUNED FOR", null, 0);
        Integer seat = car.demo ? Integer.valueOf(0) : CarSound.own[CarSound.SEAT];
        int now = seat == null ? -1 : seat == 0 ? (on && CarSound.isDriver(v) ? 1 : 0) : seat + 1;
        float bw = (w - 60) / 2;
        for (int i = 0; i < 4; i++) {
            final int n = i;
            TrailPage.flatButton(c, d, x + 24 + (i % 2) * (bw + 12), y + 60 + (i / 2) * 76, bw, 64, SEATS[i], now == i,
                    hit(new Runnable() { public void run() { seat(n < 2 ? 0 : n - 1, n == 1); } }));
        }
        d.wrap(c, x + 24, y + 244, w - 48, "Whole car, Front and Rear are the factory's own settings. Its Front was made for left-hand drive: it waits for the left "
                + "speakers. Driver is the same thing mirrored for this car, so the music sits in front of you instead of at the right door.", 18, Pal.TEXT, Draw.MED, 26);

        x = 608; w = 680;
        d.card(c, x, y, w, HT, "SPEAKER DELAY", null, 0);
        for (int i = 0; i < 6; i++) step(c, d, x + (i % 2 == 0 ? w / 2 - 34 : w - 34), y + 122 + (i / 2) * 112, SPEAKER_NAME[i], SPEAKER[i], v);
        d.wrap(c, x + 24, y + 418, w - 48, "Hold back the speakers closest to you. 1 ms is about 34 cm.", 17, Pal.DIM, Draw.MED, 23);

        x = 1304; w = 584;
        d.card(c, x, y, w, HT, "THE CAR'S OWN SETTINGS", null, 0);
        ownStep(c, d, x, y + 100, w, "Balance", CarSound.BALANCE, "left", "right");
        ownStep(c, d, x, y + 180, w, "Fade", CarSound.FADE, "rear", "front");
        d.text(c, x + 24, y + 254, "Louder with speed", 21, Pal.TEXT, Draw.MED, Draw.L);
        final Integer sp = car.demo ? Integer.valueOf(0) : CarSound.own[CarSound.SPEED_VOL];
        float sw = (w - 48 - 36) / 4;
        for (int i = 0; i < 4; i++) {
            final int n = i;
            TrailPage.flatButton(c, d, x + 24 + i * (sw + 12), y + 276, sw, 56, SPEEDS[i], sp != null && sp == i,
                    hit(new Runnable() { public void run() { CarSound.own[CarSound.SPEED_VOL] = n; car.controls.soundOwn("Sound with speed " + SPEEDS[n].toLowerCase(java.util.Locale.US), CarSound.SPEED_VOL, n); } }));
        }
        d.wrap(c, x + 24, y + 372, w - 48, "The car remembers these itself, and they stay as they are when the amplifier tuning is off.", 18, Pal.DIM, Draw.MED, 25);
    }

    private void ownStep(Canvas c, Draw d, float x, float cy, float w, final String name, final int which, String neg, String pos) {
        Integer v = car.demo ? Integer.valueOf(0) : CarSound.own[which];
        d.text(c, x + 24, cy + 7, name, 21, Pal.TEXT, Draw.MED, Draw.L);
        d.text(c, x + w - 24 - 268, cy + 7, v == null ? "" : v == 0 ? "middle" : v < 0 ? neg : pos, 18, Pal.DIM, Draw.MED, Draw.R);
        RectF minus = hit(new Runnable() { public void run() { own("Sound " + name.toLowerCase(java.util.Locale.US), which, -1); } });
        RectF plus = hit(new Runnable() { public void run() { own("Sound " + name.toLowerCase(java.util.Locale.US), which, 1); } });
        SettingsPage.stepper(c, d, x + w - 24, cy, v == null ? Draw.DASH : String.valueOf(Math.abs(v)), minus, plus);
    }

    // ---------------------------------------------------------------- App effects (Android's own, 2026-12-19)
    private void appEqualiser(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        boolean on = SoundFx.eqOn(p);
        d.card(c, x, y, w, h, "APP EQUALISER", null, 0);
        SettingsPage.toggle(c, d, x + w - 24, y + 36, on, eqSw);
        int pr = SoundFx.preset(p);
        float pw = (w - 48 - 12 * (SoundFx.PRESETS.length - 1)) / SoundFx.PRESETS.length;
        for (int i = 0; i < SoundFx.PRESETS.length; i++) {
            float px = x + 24 + i * (pw + 12);
            TrailPage.flatButton(c, d, px, y + 70, pw, 58, SoundFx.PRESETS[i], on && pr == i, presetR[i]);
        }
        int[] b = SoundFx.bands(p);
        int n = SoundFx.bandCount;
        float cw = (w - 48) / n, top = y + 172, bot = y + h - 128, mid = (top + bot) / 2;
        d.line(c, x + 24, mid, x + w - 24, mid, Pal.EDGE, 1);
        for (int i = 0; i < n; i++) {
            float cx = x + 24 + cw * i + cw / 2;
            float frac = b[i] / (float) SoundFx.MAX_MB;
            float bh = Math.abs(frac) * (bot - top) / 2;
            d.rect(c, cx - 14, top, 28, bot - top, 14, Pal.TRACK);
            if (bh > 1) d.rect(c, cx - 14, frac > 0 ? mid - bh : mid, 28, bh, 6, on ? Pal.AMB : Pal.DIM);
            String db = (b[i] > 0 ? "+" : "") + Math.round(b[i] / 100f) + " dB";
            d.text(c, cx, top - 14, db, 20, on ? Pal.TEXT : Pal.DIM, Draw.COND, Draw.C);
            int hz = i < SoundFx.centreHz.length ? SoundFx.centreHz[i] : 0;
            d.text(c, cx, bot + 30, hz >= 1000 ? (hz % 1000 == 0 ? hz / 1000 : Math.round(hz / 100f) / 10f) + " kHz" : hz + " Hz", 17, Pal.SILVER, Draw.MED, Draw.C);
            // − and + under each band
            float by = bot + 46;   // 56 px buttons, 76 px targets (docs/UX.md)
            d.circle(c, cx - 40, by + 28, 28, Pal.CARD2);
            d.text(c, cx - 40, by + 38, "−", 30, Pal.TEXT, Draw.MED, Draw.C);
            downR[i].set(cx - 78, by - 10, cx - 4, by + 66);
            d.circle(c, cx + 40, by + 28, 28, Pal.CARD2);
            d.text(c, cx + 40, by + 38, "+", 30, Pal.TEXT, Draw.MED, Draw.C);
            upR[i].set(cx + 4, by - 10, cx + 78, by + 66);
        }
    }

    private void appLoudness(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        boolean on = SoundFx.loudOn(p);
        d.card(c, x, y, w, h, "LOUDNESS", null, 0);
        SettingsPage.toggle(c, d, x + w - 24, y + 36, on, loudSw);
        int lv = SoundFx.loudLevel(p);
        float bw = (w - 48 - 24) / 3;
        for (int i = 0; i < 3; i++) TrailPage.flatButton(c, d, x + 24 + i * (bw + 12), y + 70, bw, 58, SoundFx.LOUD_NAMES[i], on && lv == i, loudR[i]);
        d.wrap(c, x + 24, y + 168, w - 48, "Lifts quiet songs, podcasts and calls so they carry over road noise, and holds the loud parts back. "
                + "Start on Low; turn the volume down a little when it's on.", 18, Pal.TEXT, Draw.MED, 27);
        String prob = SoundFx.problem;
        d.wrap(c, x + 24, y + h - 96, w - 48, !prob.isEmpty() ? prob
                : "These two are Android's own effects, on top of the amplifier: CarPlay, Bluetooth and USB, the radio may not follow. Best use one equaliser, not both.",
                15, prob.isEmpty() ? Pal.SILVER : Pal.WARN2, Draw.MED, 21);
    }
}
