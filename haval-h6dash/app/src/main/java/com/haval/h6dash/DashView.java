package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.util.Log;
import android.graphics.RadialGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Root canvas (Ambient Red, 2026-12-17): header across the top, the navigation rail on the right
 * (right-hand drive: nearest the driver), and the current canvas page fitted into the space left.
 * Eleven pages sit in six sections; a section's pages are its sub-tabs, shown at the header's right.
 */
final class DashView extends View {
    interface Host {
        void onTab(int index);
        void onHome();
        void onModeChip(int mode);
        void onScale(float s, float ox, float oy);
        void onClock();
    }

    /** Sections: rail label, then the page names in it (first is the default sub-tab). */
    static final String[][] SECTIONS = {
            {"Drive", "Drive", "Perf"},
            {"Off-road", "Trail", "Off-road"},
            {"Comfort", "Climate", "Cabin"},
            {"Trips", "Trip", "Log"},
            {"Vehicle", "Vehicle"},
            {"Data", "All data", "Test"},
    };
    /** Sub-tab label for a page name. */
    static String subLabel(String page) {
        switch (page) {
            case "Drive": return "Overview";
            case "Perf": return "Performance";
            case "Off-road": return "Air down & track";
            case "Trip": return "Trips";
            case "Log": return "Logbook & fuel";
            case "Vehicle": return "Settings";
            case "Test": return "Test bench";
            default: return page;
        }
    }
    static final float RAIL_Y0 = 84, RAIL_STEP = 100;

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
    /** The Trail camera's copy of the dashboard: no rail, so the car's picture shows to the screen edge. */
    boolean cameraMode;
    /** Page indices per section, and the sub-tab last open in each. */
    private final int[][] secPages = new int[SECTIONS.length][];
    private final int[] secLast = new int[SECTIONS.length];
    private final RectF[] subRects = {new RectF(), new RectF(), new RectF()};
    private final int[] subPage = new int[3];
    private final Path icon = new Path();

    DashView(Context ctx, Car car, List<Page> pages, Host host) {
        super(ctx);
        this.car = car; this.pages = pages; this.host = host;
        setBackgroundColor(Pal.BG);
        for (int k = 0; k < SECTIONS.length; k++) {
            int[] ix = new int[SECTIONS[k].length - 1];
            int n = 0;
            for (int m = 1; m < SECTIONS[k].length; m++) {
                int at = indexOf(SECTIONS[k][m]);
                if (at >= 0) ix[n++] = at;
            }
            secPages[k] = java.util.Arrays.copyOf(ix, n);
            secLast[k] = n > 0 ? ix[0] : -1;
        }
    }

    private int indexOf(String name) {
        for (int i = 0; i < pages.size(); i++) if (pages.get(i).name.equals(name)) return i;
        return -1;
    }

    /** The section a page is in (-1: none). */
    int sectionOf(int page) {
        for (int k = 0; k < secPages.length; k++) for (int p : secPages[k]) if (p == page) return k;
        return -1;
    }

    void setCurrent(int i) {
        current = i;
        int k = sectionOf(i);
        if (k >= 0) secLast[k] = i;
        invalidate();
    }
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
            bgPaint.setShader(new RadialGradient(w * 0.45f, 0, Math.max(w, h) * 0.7f, Pal.BG_TOP, Pal.BG, Shader.TileMode.CLAMP));
            setBackgroundColor(Pal.BG);
        }
        c.drawRect(0, 0, getWidth(), getHeight(), bgPaint);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        Page p = pages.get(current);
        if (!p.hasView()) {
            c.save();
            c.translate(0, Pal.PTY);
            c.scale(Pal.PS, Pal.PS);
            try { p.draw(c, d, car); } catch (Throwable t) { android.util.Log.w(Pal.TAG, "draw " + p.name + ": " + t); }
            if (p.animating()) postInvalidateDelayed(250);
            c.restore();
        }
        header(c);
        if (!cameraMode) rail(c);
        c.restore();
    }

    private float modeX0 = -1, modeX1 = -1, hbX0 = -1, hbX1 = -1, clockX1 = -1, bannerX1 = -1;
    private int modeShown = -1;

    // ------------------------------------------------------------------ header
    private void header(Canvas c) {
        // left: clock (tap: day / night look), outside temperature, status chips
        String clock = (android.text.format.DateFormat.is24HourFormat(getContext()) ? clock24 : clock12).format(new Date());
        float x = 32;
        x += d.text(c, x, 52, clock, 32, Pal.TEXT, Draw.COND, Draw.L) + 18;
        clockX1 = x;
        if (!Double.isNaN(car.outsideC)) x += d.text(c, x, 51, Math.round(car.outsideC) + "°", 22, Pal.SILVER, Draw.COND, Draw.L) + 20;
        String src = car.sourceLabel();
        int dot = "LIVE".equals(src) ? Pal.GREEN : "NO DATA".equals(src) ? Pal.RED : Pal.WARN;
        x += d.chip(c, x, 20, src, dot) + 10;
        if (car.gearSel == 2) x += d.chip(c, x, 20, "Reverse", Pal.WARN) + 10;
        // A red or amber cluster warning light (status lights such as cruise aren't counted); details on Cabin.
        int warn = Car.warnings(car.telltales, 1);
        if (warn > 0) x += d.chip(c, x, 20, warn == 1 ? "1 warning light" : warn + " warning lights", Car.warnings(car.telltales, 2) > 0 ? Pal.RED : Pal.WARN) + 10;
        double fsh = car.frontShare();
        if (!Double.isNaN(fsh)) {
            boolean four = fsh > 5 && fsh < 95;
            x += d.chip(c, x, 20, four ? "4WD active" : "2WD", four ? Pal.GREEN : Pal.DIM) + 10;
        }
        float leftEnd = x;

        // right: section title, its sub-tabs, the drive-mode chip and the page's own header button
        int k = sectionOf(current);
        float r = Pal.RAIL_X - 32;
        String title = k >= 0 ? SECTIONS[k][0].toUpperCase(Locale.US) : pages.get(current).name.toUpperCase(Locale.US);
        r -= d.text(c, r, 52, title, 30, Pal.TEXT, Draw.COND_B, Draw.R, 1.5f) + 20;
        float bannerEnd = r;
        for (RectF f : subRects) f.setEmpty();
        if (k >= 0 && secPages[k].length > 1) {
            for (int m = secPages[k].length - 1; m >= 0; m--) {
                int pi = secPages[k][m];
                String lab = subLabel(pages.get(pi).name);
                float w = 36 + d.width(lab, 17, Draw.MED);
                float bx = r - w;
                boolean on = pi == current;
                if (on) { d.rect(c, bx, 17, w, 42, 21, Pal.AMB_FILL); d.rectS(c, bx, 17, w, 42, 21, 0, Pal.AMB, 1.5f); }
                d.text(c, bx + w / 2, 44, lab, 17, on ? Pal.TEXT : Pal.DIM, Draw.MED, Draw.C);
                subRects[m].set(bx, 10, bx + w, 66);
                subPage[m] = pi;
                r = bx - 6;
            }
            bannerEnd = r;
            r -= 14;
        }
        modeX0 = modeX1 = -1;
        if (car.driveMode >= 0) {
            String m = car.modeName(car.driveMode);
            float w = 30 + d.width(m, 16, Draw.MED);
            if (r - w > leftEnd + 20) {
                float bx = r - w;
                d.rect(c, bx, 20, w, 36, 18, Pal.AMB_FILL);
                d.rectS(c, bx, 20, w, 36, 18, 0, Pal.AMB, 1.5f);
                d.text(c, bx + w / 2, 44, m, 16, Pal.TEXT, Draw.MED, Draw.C);
                modeX0 = bx; modeX1 = bx + w; modeShown = car.driveMode;
                r = bx - 12;
            }
        }
        // a tab's own header button (Trail: Camera)
        String hb = pages.get(current).headerButton();
        hbX0 = -1;
        if (hb != null) {
            boolean lit = pages.get(current).headerLit();
            float w = 40 + d.width(hb, 16, Draw.MED), bx = r - w;
            if (bx > leftEnd + 10) {
                d.rect(c, bx, 18, w, 40, 20, lit ? Pal.AMB_FILL : Pal.CARD2);
                d.rectS(c, bx, 18, w, 40, 20, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1);
                d.text(c, bx + w / 2, 44, hb, 16, lit ? Pal.TEXT : Pal.TEXT, Draw.MED, Draw.C);
                hbX0 = bx; hbX1 = bx + w;
            }
        }
        bannerX1 = car.tiltAlarm > 0 ? bannerEnd - 16 : -1;
        tiltBanner(c, bannerEnd - 16);
    }

    // ------------------------------------------------------------------ rail
    private void rail(Canvas c) {
        float x0 = Pal.RAIL_X, w = Pal.W - x0, cx = x0 + w / 2;
        d.rect(c, x0, 0, w, Pal.H, 0, Pal.RAIL);
        d.rect(c, x0, 0, 2, Pal.H, 0, Pal.RAIL_EDGE);
        d.text(c, cx + 1, 48, "HAVAL", 15, Pal.RAIL_TEXT, Draw.MED, Draw.C, 4);
        int k = sectionOf(current);
        for (int i = 0; i < SECTIONS.length; i++) {
            float y = RAIL_Y0 + i * RAIL_STEP;
            boolean on = i == k;
            if (on) {
                d.rect(c, x0 + 2, y, w - 2, RAIL_STEP, 0, Pal.RAIL_SEL);
                d.rect(c, Pal.W - 4, y + 8, 4, RAIL_STEP - 16, 2, Pal.AMB);
            }
            int col = on ? Pal.RAIL_TEXT : Pal.RAIL_DIM;
            railIcon(c, i, cx, y + 38, col);
            d.text(c, cx, y + 80, SECTIONS[i][0], 14, col, Draw.MED, Draw.C);
        }
    }

    /** Stroke icons drawn on a 24-unit grid, centred at cx, cy. */
    private void railIcon(Canvas c, int which, float cx, float cy, int col) {
        float k = 1.3f, ox = cx - 12 * k, oy = cy - 12 * k;
        Paint p = d.stroke;
        p.setColor(col); p.setStrokeWidth(2.1f);
        icon.reset();
        switch (which) {
            case 0:   // gauge
                icon.addArc(new RectF(ox + 4 * k, oy + 9 * k, ox + 20 * k, oy + 25 * k), 180, 180);
                icon.moveTo(ox + 12 * k, oy + 17 * k); icon.lineTo(ox + 16 * k, oy + 12 * k);
                break;
            case 1:   // mountain
                icon.moveTo(ox + 3 * k, oy + 19 * k); icon.lineTo(ox + 9 * k, oy + 9 * k); icon.lineTo(ox + 13 * k, oy + 15 * k);
                icon.lineTo(ox + 16 * k, oy + 11 * k); icon.lineTo(ox + 21 * k, oy + 19 * k); icon.close();
                break;
            case 2:   // thermometer
                icon.addRoundRect(new RectF(ox + 10 * k, oy + 3 * k, ox + 14 * k, oy + 15 * k), 2 * k, 2 * k, Path.Direction.CW);
                icon.addCircle(ox + 12 * k, oy + 18 * k, 4 * k, Path.Direction.CW);
                break;
            case 3:   // route
                icon.addCircle(ox + 6 * k, oy + 18 * k, 2 * k, Path.Direction.CW);
                icon.addCircle(ox + 18 * k, oy + 6 * k, 2 * k, Path.Direction.CW);
                icon.moveTo(ox + 8 * k, oy + 18 * k); icon.lineTo(ox + 14 * k, oy + 18 * k);
                icon.quadTo(ox + 18 * k, oy + 15 * k, ox + 14 * k, oy + 12 * k); icon.lineTo(ox + 10 * k, oy + 12 * k);
                icon.quadTo(ox + 6 * k, oy + 9 * k, ox + 10 * k, oy + 6 * k); icon.lineTo(ox + 16 * k, oy + 6 * k);
                break;
            case 4:   // car
                icon.moveTo(ox + 4 * k, oy + 16 * k); icon.lineTo(ox + 4 * k, oy + 12 * k); icon.lineTo(ox + 6 * k, oy + 7 * k);
                icon.lineTo(ox + 18 * k, oy + 7 * k); icon.lineTo(ox + 20 * k, oy + 12 * k); icon.lineTo(ox + 20 * k, oy + 16 * k); icon.close();
                icon.addCircle(ox + 8 * k, oy + 16 * k, 1.6f * k, Path.Direction.CW);
                icon.addCircle(ox + 16 * k, oy + 16 * k, 1.6f * k, Path.Direction.CW);
                break;
            default:  // bars
                icon.moveTo(ox + 5 * k, oy + 20 * k); icon.lineTo(ox + 5 * k, oy + 10 * k);
                icon.moveTo(ox + 10 * k, oy + 20 * k); icon.lineTo(ox + 10 * k, oy + 4 * k);
                icon.moveTo(ox + 15 * k, oy + 20 * k); icon.lineTo(ox + 15 * k, oy + 13 * k);
                icon.moveTo(ox + 20 * k, oy + 20 * k); icon.lineTo(ox + 20 * k, oy + 9 * k);
        }
        c.drawPath(icon, p);
    }

    // ------------------------------------------------------------------ tilt alarm (2026-12-17)
    private android.media.ToneGenerator tone;
    private long lastBeep;

    /** Over the header chips on every tab: amber near the driver's pitch/roll limit, red past it (with a beep). */
    private void tiltBanner(Canvas c, float x1) {
        int lvl = car.tiltAlarm;
        if (lvl == 0) return;
        boolean red = lvl == 2;
        boolean blink = red && (System.currentTimeMillis() / 400) % 2 == 0;
        d.rect(c, 300, 16, x1 - 300, 46, 23, red ? (blink ? Pal.RED : Pal.WARN_ROW) : Pal.WARN_ROW);
        d.rectS(c, 300, 16, x1 - 300, 46, 23, 0, red ? Pal.RED : Pal.WARN, 2);
        d.text(c, (300 + x1) / 2, 47, (red ? "TOO STEEP: " : "Getting steep: ") + car.tiltAlarmText, 20, red ? (blink ? Pal.BG : Pal.RED) : Pal.WARN2, Draw.BOLD, Draw.C);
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

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); downT = System.currentTimeMillis();
                return true;
            case MotionEvent.ACTION_UP:
                if (Math.hypot(e.getX() - downX, e.getY() - downY) > 30 * s) return true;
                float x = (e.getX() - ox) / s, y = (e.getY() - oy) / s;
                tapAt(x, y);
                return true;
        }
        return true;
    }

    /** A tap in design units (1920 x 720). */
    void tapAt(float x, float y) {
        if (x >= Pal.RAIL_X && !cameraMode) {
            if (y < RAIL_Y0 - 4) { host.onHome(); return; }   // HAVAL: the car's home screen
            int i = (int) ((y - RAIL_Y0) / RAIL_STEP);
            if (i >= 0 && i < SECTIONS.length && secLast[i] >= 0) host.onTab(secLast[i]);
            return;
        }
        if (y <= Pal.HEAD) {
            for (int m = 0; m < subRects.length; m++) if (subRects[m].contains(x, y)) { host.onTab(subPage[m]); return; }
            if (bannerX1 > 0 && x >= 300 && x <= bannerX1) return;   // the tilt warning covers what's under it
            if (hbX0 >= 0 && x >= hbX0 - 10 && x <= hbX1 + 10) { pages.get(current).headerTap(); invalidate(); return; }
            if (modeX0 >= 0 && x >= modeX0 - 8 && x <= modeX1 + 8) { host.onModeChip(modeShown); return; }   // name this drive mode
            if (x >= 16 && x <= clockX1) { host.onClock(); return; }   // the clock: day / night look
            return;
        }
        Page p = pages.get(current);
        if (!p.hasView() && p.tap(x / Pal.PS, (y - Pal.PTY) / Pal.PS)) invalidate();
    }

    /** Centre of the sub-tab that opens page, in design units, or null when it isn't showing (for tests). */
    float[] subTab(int page) {
        for (int m = 0; m < subRects.length; m++)
            if (!subRects[m].isEmpty() && subPage[m] == page) return new float[]{subRects[m].centerX(), subRects[m].centerY()};
        return null;
    }

    /** Where a section's rail item is, for tests: centre in design units. */
    static float[] railItem(int section) { return new float[]{(Pal.RAIL_X + Pal.W) / 2, RAIL_Y0 + section * RAIL_STEP + RAIL_STEP / 2}; }
}
