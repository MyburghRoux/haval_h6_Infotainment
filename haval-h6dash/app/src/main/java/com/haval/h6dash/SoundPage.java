package com.haval.h6dash;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.RectF;

/** Comfort › Sound: the equaliser and loudness (SoundFx). */
final class SoundPage extends Page {
    private final Car car;
    private final RectF eqSw = new RectF(), loudSw = new RectF();
    private final RectF[] presetR = rects(SoundFx.PRESETS.length), upR = rects(SoundFx.BANDS), downR = rects(SoundFx.BANDS), loudR = rects(3);

    SoundPage(Car car) { super("Sound"); this.car = car; }

    private static RectF[] rects(int n) { RectF[] r = new RectF[n]; for (int i = 0; i < n; i++) r[i] = new RectF(); return r; }

    @Override void onShow() { SoundFx.apply(car.prefs); }

    @Override boolean tap(float x, float y) {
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

    @Override void draw(Canvas c, Draw d, Car car) {
        equaliser(c, d, 32, 80, 1200, 532);
        loudness(c, d, 1252, 80, 636, 532);
    }

    private void equaliser(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        boolean on = SoundFx.eqOn(p);
        d.card(c, x, y, w, h, "EQUALISER", null, 0);
        SettingsPage.toggle(c, d, x + w - 24, y + 36, on, eqSw);
        int pr = SoundFx.preset(p);
        float pw = (w - 48 - 12 * (SoundFx.PRESETS.length - 1)) / SoundFx.PRESETS.length;
        for (int i = 0; i < SoundFx.PRESETS.length; i++) {
            float px = x + 24 + i * (pw + 12);
            TrailPage.flatButton(c, d, px, y + 70, pw, 58, SoundFx.PRESETS[i], on && pr == i, presetR[i]);
        }
        int[] b = SoundFx.bands(p);
        int n = SoundFx.bandCount;
        float cw = (w - 48) / n, top = y + 180, bot = y + 396, mid = (top + bot) / 2;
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

    private void loudness(Canvas c, Draw d, float x, float y, float w, float h) {
        SharedPreferences p = car.prefs;
        boolean on = SoundFx.loudOn(p);
        d.card(c, x, y, w, h, "LOUDNESS", null, 0);
        SettingsPage.toggle(c, d, x + w - 24, y + 36, on, loudSw);
        int lv = SoundFx.loudLevel(p);
        float bw = (w - 48 - 24) / 3;
        for (int i = 0; i < 3; i++) TrailPage.flatButton(c, d, x + 24 + i * (bw + 12), y + 70, bw, 58, SoundFx.LOUD_NAMES[i], on && lv == i, loudR[i]);
        d.wrap(c, x + 24, y + 170, w - 48, "Lifts quiet songs, podcasts and calls so they carry over road noise, and holds the loud parts back. "
                + "Start on Low; turn the volume down a little when it's on.", 18, Pal.TEXT, Draw.MED, 27);
        String prob = SoundFx.problem;
        d.wrap(c, x + 24, y + h - 96, w - 48, !prob.isEmpty() ? prob
                : "Both work on everything played through the head unit: CarPlay, Bluetooth and USB. The radio may not follow. Off: the sound is exactly as before.",
                15, prob.isEmpty() ? Pal.SILVER : Pal.WARN2, Draw.MED, 21);
    }
}
