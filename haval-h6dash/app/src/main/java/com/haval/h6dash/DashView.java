package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.util.Log;
import android.graphics.RadialGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Root canvas: background, top bar, tab bar, and the current canvas page. */
final class DashView extends View {
    interface Host {
        void onTab(int index);
        void onHome();
        void onModeChip(int mode);
        void onScale(float s, float ox, float oy);
        void onClock();
    }

    private final Car car;
    private final List<Page> pages;
    private final Host host;
    private final Draw d = new Draw();
    private final Paint bgPaint = new Paint();
    private final SimpleDateFormat clock24 = new SimpleDateFormat("HH:mm", Locale.US);
    private final SimpleDateFormat clock12 = new SimpleDateFormat("h:mm", Locale.US);   // follows the car's 12/24-hour setting
    private int current;
    private float s = 1, ox, oy, downX, downY;
    private long downT;
    private int bgGen = -1;

    DashView(Context ctx, Car car, List<Page> pages, Host host) {
        super(ctx);
        this.car = car; this.pages = pages; this.host = host;
        setBackgroundColor(Pal.BG);
    }

    void setCurrent(int i) { current = i; invalidate(); }
    float scale() { return s; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        s = Math.min(w / Pal.W, h / Pal.H);
        ox = (w - Pal.W * s) / 2f;
        oy = (h - Pal.H * s) / 2f;
        bgGen = -1;
        host.onScale(s, ox, oy);
    }

    @Override protected void onDraw(Canvas c) {
        if (bgGen != Pal.gen) {   // palette changed (day / night): new background
            bgGen = Pal.gen;
            int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
            bgPaint.setShader(new RadialGradient(w / 2f, 0, Math.max(w, h) * 0.7f, Pal.BG_TOP, Pal.BG, Shader.TileMode.CLAMP));
            setBackgroundColor(Pal.BG);
        }
        c.drawRect(0, 0, getWidth(), getHeight(), bgPaint);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        topBar(c);
        tabBar(c);
        Page p = pages.get(current);
        if (!p.hasView()) {
            try { p.draw(c, d, car); } catch (Throwable t) { android.util.Log.w(Pal.TAG, "draw " + p.name + ": " + t); }
        }
        c.restore();
    }

    private float modeX0 = -1, modeX1 = -1, hbX0 = -1, hbX1 = -1;
    private int modeShown = -1;

    private void topBar(Canvas c) {
        d.text(c, 48, 50, "HAVAL", 20, Pal.TEXT, Draw.MED, Draw.L, 7);
        d.text(c, 176, 50, "H6 Dash", 18, Pal.DIM, Draw.MED, Draw.L);
        String src = car.sourceLabel();
        int dot = "LIVE".equals(src) ? Pal.GREEN : "NO DATA".equals(src) ? Pal.RED : Pal.AMB;
        // a tab's own header button (Trail: Camera), top right before the temperature
        String hb = pages.get(current).headerButton();
        hbX0 = -1;
        if (hb != null) {
            boolean lit = pages.get(current).headerLit();
            float w = 40 + d.width(hb, 16, Draw.MED), bx = 1610 - w;
            d.rect(c, bx, 22, w, 40, 20, lit ? Pal.AMB_FILL : Pal.CARD2);
            d.rectS(c, bx, 22, w, 40, 20, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1);
            d.text(c, bx + w / 2, 48, hb, 16, lit ? Pal.AMB2 : Pal.TEXT, Draw.MED, Draw.C);
            hbX0 = bx; hbX1 = bx + w;
        }
        float x = hb != null ? 1000 : 1200;
        x += d.chip(c, x, 24, src, dot) + 12;
        if (car.gearSel == 2) x += d.chip(c, x, 24, "Reverse", Pal.WARN) + 12;
        // A red or amber cluster warning light (status lights such as cruise aren't counted); details on Cabin.
        int warn = Car.warnings(car.telltales, 1);
        if (warn > 0) x += d.chip(c, x, 24, warn == 1 ? "1 warning light" : warn + " warning lights", Car.warnings(car.telltales, 2) > 0 ? Pal.RED : Pal.WARN) + 12;
        double fsh = car.frontShare();
        if (!Double.isNaN(fsh)) {
            boolean four = fsh > 5 && fsh < 95;
            x += d.chip(c, x, 24, four ? "4WD active" : "2WD", four ? Pal.GREEN : Pal.DIM) + 12;
        }
        modeX0 = modeX1 = -1;
        if (car.driveMode >= 0 && x < (hb != null ? 1400 : 1560)) {
            float w = d.chip(c, x, 24, car.modeName(car.driveMode), Pal.AMB);
            modeX0 = x; modeX1 = x + w; modeShown = car.driveMode;
            x += w + 12;
        }
        tiltBanner(c);
        d.text(c, 1720, 50, Double.isNaN(car.outsideC) ? "" : Math.round(car.outsideC) + "°C", 19, Pal.DIM, Draw.MED, Draw.R);
        d.text(c, 1872, 51, (android.text.format.DateFormat.is24HourFormat(getContext()) ? clock24 : clock12).format(new Date()), 24, Pal.TEXT, Draw.MED, Draw.R);
    }

    // ------------------------------------------------------------------ tilt alarm (2026-12-17)
    private android.media.ToneGenerator tone;
    private long lastBeep;

    /** Over the header chips on every tab: amber near the driver's pitch/roll limit, red past it (with a beep). */
    private void tiltBanner(Canvas c) {
        int lvl = car.tiltAlarm;
        if (lvl == 0) return;
        boolean red = lvl == 2;
        boolean blink = red && (System.currentTimeMillis() / 400) % 2 == 0;
        d.rect(c, 330, 18, 1270, 48, 24, red ? (blink ? Pal.RED : Pal.WARN_ROW) : Pal.AMB_FILL);
        d.rectS(c, 330, 18, 1270, 48, 24, 0, red ? Pal.RED : Pal.AMB, 2);
        d.text(c, 965, 50, (red ? "TOO STEEP: " : "Getting steep: ") + car.tiltAlarmText, 20, red ? (blink ? Pal.BG : Pal.RED) : Pal.AMB2, Draw.BOLD, Draw.C);
        long now = System.currentTimeMillis();
        if (red && car.prefs.getBoolean(Car.K_TILT_SOUND, true) && now - lastBeep > 1500) {
            lastBeep = now;
            try {
                if (tone == null) tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 100);
                tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 300);
            } catch (Throwable t) { Log.w(Pal.TAG, "tilt beep: " + t); }
        }
        postInvalidateDelayed(200);   // keep blinking
    }

    private void tabBar(Canvas c) {
        d.rect(c, 40, 640, 1840, 64, 22, Pal.TABBAR);
        d.rectS(c, 40, 640, 1840, 64, 22, 0, Pal.EDGE, 1);
        int n = pages.size();
        float tw = 1840f / n;
        for (int i = 0; i < n; i++) {
            float x = 40 + tw * (i + 0.5f);
            String t = pages.get(i).name;
            if (i == current) {
                float pw = Math.min(260, tw - 24);
                d.rect(c, x - pw / 2, 650, pw, 44, 16, Pal.AMB_FILL);
                d.rectS(c, x - pw / 2, 650, pw, 44, 16, 0, Pal.AMB, 1);
                d.text(c, x, 679, t, 19, Pal.AMB2, Draw.MED, Draw.C);
            } else {
                d.text(c, x, 679, t, 19, Pal.DIM, Draw.MED, Draw.C);
            }
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); downT = System.currentTimeMillis();
                return true;
            case MotionEvent.ACTION_UP:
                if (Math.hypot(e.getX() - downX, e.getY() - downY) > 30 * s) return true;
                float x = (e.getX() - ox) / s, y = (e.getY() - oy) / s;
                if (y >= 632 && y <= 712 && x >= 40 && x <= 1880) {
                    int i = (int) ((x - 40) / (1840f / pages.size()));
                    host.onTab(Math.max(0, Math.min(pages.size() - 1, i)));
                    return true;
                }
                if (y >= 10 && y <= 74 && hbX0 >= 0 && x >= hbX0 - 10 && x <= hbX1 + 10) {
                    pages.get(current).headerTap();
                    invalidate();
                    return true;
                }
                if (y >= 14 && y <= 70 && modeX0 >= 0 && x >= modeX0 - 8 && x <= modeX1 + 8) {   // name this drive mode
                    host.onModeChip(modeShown);
                    return true;
                }
                if (y >= 8 && y <= 80 && x >= 1740 && x <= 1900) {   // the clock: day / night look
                    host.onClock();
                    return true;
                }
                if (y >= 8 && y <= 80 && x >= 20 && x <= 300) {   // HAVAL / H6 Dash wordmark: back to the car's home screen
                    host.onHome();
                    return true;
                }
                Page p = pages.get(current);
                if (!p.hasView() && p.tap(x, y)) invalidate();
                return true;
        }
        return true;
    }
}
