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
        void onWarnings();
        void onSong(float x0, float x1);
        void onApps(float x);
    }

    /** Sections: rail label, then the page names in it (first is the default sub-tab). */
    static final String[][] SECTIONS = {
            {"Home", "Home"},                                  // day-to-day at a glance (2026-12-19), nearest the driver
            {"Drive", "Drive", "Perf", "Road"},
            {"Off-road", "Trail", "Off-road", "Run", "Guide"},
            {"Comfort", "Climate", "Cabin", "Auto climate", "Sound"},
            {"Trips", "Trip", "Fuel", "Log"},
            {"Vehicle", "Settings", "Health", "Service", "Vehicle", "All data", "Test"},   // Data moved in here (2026-12-19)
    };
    /** A section whose button flashes for attention (a fill-up to confirm), -1 none. */
    int flashSection = -1;
    static int sectionIndex(String label) { for (int k = 0; k < SECTIONS.length; k++) if (SECTIONS[k][0].equals(label)) return k; return -1; }
    /** Rail icon per section: house, gauge, mountain, thermometer, route, car. */
    static final int[] ICONS = {6, 0, 1, 2, 3, 4};
    /** Sub-tab label for a page name. */
    static String subLabel(String page) {
        switch (page) {
            case "Drive": return "Overview";
            case "Perf": return "Performance";
            case "Off-road": return "Air & track";
            case "Run": return "Trail log";
            case "Road": return "Road watch";
            case "Trip": return "Trips";
            case "Log": return "Logbook";
            case "Settings": return "Settings";
            case "Vehicle": return "Car";
            case "Health": return "Health";
            case "Fuel": return "Fuel";
            case "Service": return "Service";
            case "Auto climate": return "Auto climate";
            case "Test": return "Test";
            case "All data": return "Data";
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
    private final RectF[] subRects = {new RectF(), new RectF(), new RectF(), new RectF(), new RectF(), new RectF()};
    private final int[] subPage = new int[6];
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

    // tab change: the new page slides in from the side it lies on and fades up (2026-12-18)
    static final long SLIDE_MS = 260, RIPPLE_MS = 320;
    private long slideAt;
    private int slideDir;
    // the tap ripple, in design units
    private float ripX, ripY;
    private long ripAt;

    void setCurrent(int i) {
        if (i != current && current >= 0 && Draw.animate) {
            int k0 = sectionOf(current), k1 = sectionOf(i);
            slideDir = k0 != k1 ? (k1 > k0 ? 1 : -1) : (indexIn(k1, i) > indexIn(k0, current) ? 1 : -1);
            slideAt = System.currentTimeMillis();
        }
        current = i;
        int k = sectionOf(i);
        if (k >= 0) secLast[k] = i;
        invalidate();
    }
    float scale() { return s; }

    private int indexIn(int k, int page) {
        if (k < 0) return 0;
        for (int m = 0; m < secPages[k].length; m++) if (secPages[k][m] == page) return m;
        return 0;
    }

    /** How far into the slide we are, 0..1 eased (1: done). */
    float slide(long now) {
        if (slideAt == 0) return 1;
        float t = (now - slideAt) / (float) SLIDE_MS;
        if (t >= 1) { slideAt = 0; return 1; }
        return 1 - (1 - t) * (1 - t) * (1 - t);
    }
    int slideDir() { return slideDir; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        s = Math.min(w / Pal.W, h / Pal.H);
        ox = (w - Pal.W * s) / 2f;
        oy = (h - Pal.H * s) / 2f;
        bgGen = -1;
        host.onScale(s, ox, oy);
    }

    /**
     * The map (Home's Map card) sits under this view: put it where the page cleared its hole, or hide it
     * (other tabs, while sliding, view pages). Only the real screen does this, not the camera's copy.
     */
    private void placeMap(Page p, float sl) {
        MapHost mh = MapHost.CURRENT[0];
        if (mh == null || cameraMode) return;
        mh.night(Pal.night);
        android.graphics.RectF h = sl >= 1 && !p.hasView() ? p.mapHole() : null;
        if (h == null) { mh.place(0, 0, 0, 0); return; }
        mh.place(Math.round(ox + h.left * Pal.PS * s), Math.round(oy + (Pal.PTY + h.top * Pal.PS) * s),
                Math.round(ox + h.right * Pal.PS * s), Math.round(oy + (Pal.PTY + h.bottom * Pal.PS) * s));
    }

    /** For Car's watchdog: when the screen last drew, and whether it is showing. */
    static volatile long drawnAt;
    static volatile boolean shown;
    @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); shown = v == VISIBLE; drawnAt = 0; }

    @Override protected void onDraw(Canvas c) {
        drawnAt = System.currentTimeMillis();
        if (bgGen != Pal.gen) {   // palette changed (day / night): new background
            bgGen = Pal.gen;
            int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
            bgPaint.setShader(new RadialGradient(w * 0.45f, 0, Math.max(w, h) * 0.7f, Pal.BG_TOP, Pal.BG, Shader.TileMode.CLAMP));
            setBackgroundColor(Pal.BG);
        }
        c.drawRect(0, 0, getWidth(), getHeight(), bgPaint);
        long now = System.currentTimeMillis();
        d.frame(now);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        Page p = pages.get(current);
        float sl = slide(now);
        if (!p.hasView()) {
            c.save();
            int layer = -1;
            if (sl < 1) {
                layer = c.saveLayerAlpha(0, Pal.HEAD, Pal.W, Pal.RAIL_Y, Math.round(255 * Math.min(1, 0.25f + sl)));
                c.translate(slideDir * 70 * (1 - sl), 0);
            }
            c.translate(0, Pal.PTY);
            c.scale(Pal.PS, Pal.PS);
            d.page = current;
            try { p.draw(c, d, car); } catch (Throwable t) { L.w("draw " + p.name + ": " + t); }
            d.page = -1;
            if (p.animating()) postInvalidateDelayed(250);
            if (layer >= 0) c.restoreToCount(layer);
            c.restore();
        }
        placeMap(p, sl);
        header(c);
        if (!cameraMode) rail(c);
        ripple(c, now);
        c.restore();
        // Tab slides and taps at the screen's own rate; the gliding numbers and bars (nearly always moving
        // while driving) at 25 frames a second, which looks the same and costs the head unit far less (2026-12-19)
        if (sl < 1 || now - ripAt < RIPPLE_MS) postInvalidateOnAnimation();
        else if (d.moving) postInvalidateDelayed(40);
    }

    /** A soft ring spreading from where the finger touched, so every tap answers at once. */
    private void ripple(Canvas c, long now) {
        long age = now - ripAt;
        if (ripAt == 0 || age >= RIPPLE_MS || !Draw.animate) return;
        float t = age / (float) RIPPLE_MS, e = 1 - (1 - t) * (1 - t);
        int a = Math.round((Pal.night ? 70 : 50) * (1 - t));
        d.circle(c, ripX, ripY, 10 + 26 * e, (a << 24) | (Pal.AMB & 0xFFFFFF));   // up to 36 px (was 70; driver, 2026-12-20: "a bit big")
    }

    private float modeX0 = -1, modeX1 = -1, hbX0 = -1, hbX1 = -1, clockX1 = -1, bannerX1 = -1, warnX0 = -1, warnX1 = -1;
    // the header's quick climate: temperature (both sides) and fan, - and + each
    private final RectF songR = new RectF();   // the header's song title: tap for the song card, swipe to skip
    private final RectF eqR = new RectF();     // the little equaliser: play / pause
    private boolean songSwipe;
    private final RectF qtValue = new RectF();
    private final RectF qvMinus = new RectF(), qvPlus = new RectF(), appsR = new RectF();   // the header temperature itself: swipe to change
    private boolean tempSwipe;
    private int tempSwipeBase;
    private float songDX;                      // the title following the finger (design units)
    private long songInAt;                     // when a new song started sliding in
    private int songInDir;                     // which side it slides in from (+1 from the left)
    private final RectF qtMinus = new RectF(), qtPlus = new RectF(), qfMinus = new RectF(), qfPlus = new RectF();
    private int modeShown = -1;

    // ------------------------------------------------------------------ header
    private void header(Canvas c) {
        // left: clock (tap: day / night look), outside temperature, status chips
        String clock = (android.text.format.DateFormat.is24HourFormat(getContext()) ? clock24 : clock12).format(new Date());
        float x = 32;
        x += d.text(c, x, 53, clock, 36, Pal.TEXT, Draw.COND, Draw.L) + 18;
        clockX1 = x;
        if (!Double.isNaN(car.outsideC)) x += d.text(c, x, 52, Math.round(car.outsideC) + "°", 34, Pal.SILVER, Draw.COND, Draw.L) + 20;   // was 26 ("a bit small", 2026-12-20)
        String src = car.sourceLabel();
        int dot = "LIVE".equals(src) ? Pal.GREEN : "NO DATA".equals(src) ? Pal.RED : Pal.WARN;
        // status only when it isn't normal: a LIVE chip on every screen is noise (docs/UX.md)
        if (!"LIVE".equals(src)) x += d.chip(c, x, 16, src, dot) + 12;
        if (car.gearSel == 2) x += d.chip(c, x, 16, "Reverse", Pal.WARN) + 12;
        // A red or amber cluster warning light (status lights such as cruise aren't counted); tap it for the list.
        int warn = Car.warnings(car.telltales, 1);
        warnX0 = warnX1 = -1;
        if (warn > 0) { warnX0 = x; x += d.chip(c, x, 16, warn == 1 ? "1 warning light" : warn + " warning lights", Car.warnings(car.telltales, 2) > 0 ? Pal.RED : Pal.WARN) + 10; warnX1 = x - 10; }
        // engine still cold (running, oil under 80 °C): go easy
        double warm = car.warmth();
        boolean running = !Double.isNaN(car.rpm) && car.rpm > 300;
        if (running && !Double.isNaN(warm) && warm < 1) {
            double oil = car.slot[1];
            x += d.chip(c, x, 16, Double.isNaN(oil) ? "Warming up" : "Warming up · oil " + Math.round(oil) + "°", Pal.WARN) + 12;
        }
        // 12 V battery sagged with the engine off
        if (!Double.isNaN(car.battLowV)) x += d.chip(c, x, 16, String.format(Locale.US, "Battery %.1f V", car.battLowV), car.battLowV < 11.8 ? Pal.RED : Pal.WARN) + 12;
        double fsh = car.frontShare();
        if (!Double.isNaN(fsh)) {
            boolean four = fsh > 5 && fsh < 95;
            x += d.chip(c, x, 16, four ? "4WD active" : "2WD", four ? Pal.GREEN : Pal.DIM) + 12;
        }
        float leftEnd = x;

        // right: section title, its sub-tabs, the drive-mode chip and the page's own header button
        int k = sectionOf(current);
        float r = Pal.RAIL_X - 32;
        String title = k >= 0 ? SECTIONS[k][0].toUpperCase(Locale.US) : pages.get(current).name.toUpperCase(Locale.US);
        // no section name up here (the bottom bar shows which section is open; removed by request 2026-12-17)
        float bannerEnd = r;
        for (RectF f : subRects) f.setEmpty();
        if (k >= 0 && secPages[k].length > 1) {
            for (int m = secPages[k].length - 1; m >= 0; m--) {
                int pi = secPages[k][m];
                String lab = subLabel(pages.get(pi).name);
                float w = 40 + d.width(lab, 20, Draw.MED);
                float bx = r - w;
                boolean on = pi == current;
                if (on) { d.rect(c, bx, 12, w, 52, 26, Pal.AMB_FILL); d.rectS(c, bx, 12, w, 52, 26, 0, Pal.AMB, 1.5f); }
                d.text(c, bx + w / 2, 45, lab, 20, on ? Pal.TEXT : Pal.DIM, Draw.MED, Draw.C);
                subRects[m].set(bx, 0, bx + w, Pal.HEAD);   // the whole header height: a 76 px target
                subPage[m] = pi;
                r = bx - 6;
            }
            bannerEnd = r;
            r -= 14;
        }
        // apps: quick launches and HUD brightness, in a panel that drops down from here
        appsR.setEmpty();
        if (!cameraMode && r - 60 > leftEnd + 300) {
            float acx = r - 28, acy = 38;
            d.circle(c, acx, acy, 28, Pal.CARD2);
            for (int gx = 0; gx < 2; gx++) for (int gy = 0; gy < 2; gy++)
                d.rect(c, acx - 11 + gx * 13, acy - 11 + gy * 13, 9, 9, 2, Pal.TEXT);
            appsR.set(acx - 38, 0, acx + 38, Pal.HEAD);
            r -= 70;
        }
        modeX0 = modeX1 = -1;
        if (car.driveMode >= 0) {
            String m = car.modeName(car.driveMode);
            float w = 40 + d.width(m, 20, Draw.MED);
            if (r - w > leftEnd + 20) {
                float bx = r - w;
                d.rect(c, bx, 12, w, 52, 26, Pal.AMB_FILL);
                d.rectS(c, bx, 12, w, 52, 26, 0, Pal.AMB, 1.5f);
                d.text(c, bx + w / 2, 45, m, 20, Pal.TEXT, Draw.MED, Draw.C);
                modeX0 = bx; modeX1 = bx + w; modeShown = car.driveMode;
                r = bx - 12;
            }
        }
        // a tab's own header button (Trail: Camera)
        String hb = pages.get(current).headerButton();
        hbX0 = -1;
        if (hb != null) {
            boolean lit = pages.get(current).headerLit();
            float w = 44 + d.width(hb, 20, Draw.MED), bx = r - w;
            if (bx > leftEnd + 10) {
                d.rect(c, bx, 12, w, 52, 26, lit ? Pal.AMB_FILL : Pal.CARD2);
                d.rectS(c, bx, 12, w, 52, 26, 0, lit ? Pal.AMB : Pal.EDGE, lit ? 1.5f : 1);
                d.text(c, bx + w / 2, 45, hb, 20, Pal.TEXT, Draw.MED, Draw.C);
                hbX0 = bx; hbX1 = bx + w;
                r = bx - 12;   // its room is taken: the song and quick climate stop short of it (2026-12-20)
            }
        }
        // Home has its own now playing and climate cards (driver, 2026-12-20): only the volume up here then
        boolean home = pages.get(current) instanceof HomePage;
        float qEnd = quickClimate(c, leftEnd + 16, r - 16, home);
        if (home) { songR.setEmpty(); eqR.setEmpty(); } else nowPlaying(c, qEnd + 28, r - 20);
        RoadWatch rw = RoadWatch.get(getContext());
        String ra = car.tiltAlarm == 0 ? rw.alert : null;   // the tilt warning wins
        if (!rw.alertUrgent && pages.get(current).showsAlerts()) ra = null;   // Home's alerts card has it
        roadBanner = ra != null;
        bannerX1 = car.tiltAlarm > 0 || roadBanner ? bannerEnd - 16 : -1;
        tiltBanner(c, bannerEnd - 16);
        if (roadBanner) {
            float x1 = bannerEnd - 16;
            boolean tapIt = rw.alertTapSwitches, urgent = rw.alertUrgent;
            d.rect(c, 300, 16, x1 - 300, 46, 23, urgent ? Pal.HOT_ROW : tapIt ? Pal.AMB_FILL : Pal.WARN_ROW);
            d.rectS(c, 300, 16, x1 - 300, 46, 23, 0, urgent ? Pal.RED : tapIt ? Pal.AMB : Pal.WARN, 2);
            d.textFit(c, (300 + x1) / 2, 47, ra, 20, x1 - 330, urgent ? Pal.RED : tapIt ? Pal.TEXT : Pal.WARN2, Draw.BOLD, Draw.C);
            postInvalidateDelayed(1000);
        }
    }

    /** Temperature for both sides and the fan, centred in the header's free space when there's room. */
    /** Draws the quick climate and returns where it ends (x0 when it isn't drawn). */
    private float quickClimate(Canvas c, float x0, float x1, boolean volOnly) {
        qtMinus.setEmpty(); qtPlus.setEmpty(); qfMinus.setEmpty(); qfPlus.setEmpty(); qtValue.setEmpty();
        if (cameraMode) return x0;   // not over the car's camera picture
        float bw = 56, valW = 96, gap = 30;
        float groupW = bw + valW + bw;
        float fanLab = d.width("FAN", 16, Draw.MED) + 20;
        float total = volOnly ? 0 : groupW + gap + fanLab + groupW;
        if (x1 - x0 < total + 20) return x0;
        float x = x0 + 12, cy = 38;   // straight after the status chips (the user asked for it on the left)
        boolean ctl = car.controls.enabled();
        QuickClimate q = car.quick;
        double t = q.temp(), f = q.fan();
        if (!volOnly) {
        // temperature
        quickBtn(c, x, cy, bw, "−", ctl, qtMinus);
        String ts = Double.isNaN(t) ? Draw.DASH : String.format(Locale.US, "%.1f°", t);
        d.text(c, x + bw + valW / 2, cy + 13, ts, 36, ClimatePage.tempColour(t), Draw.COND, Draw.C);   // was 30
        quickBtn(c, x + bw + valW, cy, bw, "+", ctl, qtPlus);
        qtValue.set(x + bw + 2, 6, x + bw + valW - 2, 70);
        x += groupW + gap;
        // fan
        d.text(c, x, cy + 6, "FAN", 16, Pal.DIM, Draw.MED, Draw.L, 2f);
        x += fanLab;
        quickBtn(c, x, cy, bw, "−", ctl, qfMinus);
        String fs = Double.isNaN(f) ? Draw.DASH : Math.round(f) == 0 ? "off" : String.valueOf(Math.round(f));
        d.text(c, x + bw + valW / 2, cy + 11, fs, 30, Double.isNaN(f) ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.C);
        quickBtn(c, x + bw + valW, cy, bw, "+", ctl, qfPlus);
        x += bw + valW + bw;
        }
        // media volume (the car's knob volume), when there's room for it
        qvMinus.setEmpty(); qvPlus.setEmpty();
        int vol = q.volume();
        float volLab = d.width("VOL", 16, Draw.MED) + 20, vW = 64;
        if (vol >= 0 && x1 - x > gap + volLab + bw + vW + bw + 160) {
            x += gap;
            d.text(c, x, cy + 6, "VOL", 16, Pal.DIM, Draw.MED, Draw.L, 2f);
            x += volLab;
            quickBtn(c, x, cy, bw, "−", ctl, qvMinus);
            d.text(c, x + bw + vW / 2, cy + 11, String.valueOf(vol), 30, Pal.TEXT, Draw.COND, Draw.C);
            quickBtn(c, x + bw + vW, cy, bw, "+", ctl, qvPlus);
            x += bw + vW + bw;
        }
        return x;
    }

    /** Song and artist from whatever the car is playing (Bluetooth, CarPlay if it publishes), in the space left. */
    private void nowPlaying(Canvas c, float x0, float x1) {
        songR.setEmpty(); eqR.setEmpty();
        NowPlaying m = car.music;
        String line = m == null ? null : m.line();
        if (line == null || cameraMode || x1 - x0 < 160) return;
        // a small equaliser while playing, two bars when paused
        float bx = x0, by = 52;
        int col = m.playing ? Pal.AMB : Pal.DIM;
        if (m.playing) {
            long t = System.currentTimeMillis() / 180;
            for (int i = 0; i < 5; i++) {   // five bars, 7 wide: easy to see and to tap (play / pause)
                float hgt = 8 + ((t + i * 3) % 5) * 4;
                d.rect(c, bx + i * 10, by - hgt, 7, hgt, 2f, col);
            }
            postInvalidateDelayed(180);
        } else { d.rect(c, bx + 12, by - 22, 8, 22, 2f, col); d.rect(c, bx + 26, by - 22, 8, 22, 2f, col); }
        float tx = bx + 64;
        float lw = Math.min(d.width(line, 24, Draw.MED), x1 - tx);
        eqR.set(x0 - 12, 8, x0 + 54, 70);
        songR.set(tx - 10, 8, tx + lw + 10, 70);
        // the title follows a swipe, then the next one slides in from the side it was flicked towards
        float off = songDX;
        float in = Math.min(1f, (System.currentTimeMillis() - songInAt) / 260f);
        if (in < 1) { off = songInDir * -90 * (1 - in) * (1 - in); postInvalidateDelayed(16); }
        int alpha = Math.max(0, Math.min(255, Math.round(255 * (1 - Math.abs(off) / 160f))));
        int tcol = m.playing ? Pal.TEXT : Pal.DIM;
        c.save();
        c.clipRect(tx - 4, 0, x1 + 4, Pal.HEAD);
        // full size; a long name pans through (2026-12-19)
        if (d.marquee(c, "song", tx + off, 47, line, 24, x1 - tx, (alpha << 24) | (tcol & 0xFFFFFF), Draw.MED)) postInvalidateDelayed(50);
        c.restore();
    }

    private void quickBtn(Canvas c, float x, float cy, float w, String lab, boolean on, RectF out) {
        d.circle(c, x + w / 2, cy, w / 2, Pal.CARD2);
        d.rectS(c, x, cy - w / 2, w, w, w / 2, 0, Pal.EDGE, 1);
        d.text(c, x + w / 2, cy + 10, lab, 30, on ? Pal.TEXT : Pal.FAINT, Draw.MED, Draw.C);
        out.set(x - 10, 0, x + w + 10, Pal.HEAD);   // 76 px target: the header's full height (docs/UX.md)
    }

    /** A quick-climate tap: true when it hit one of the four buttons. */
    private boolean quickTap(float x, float y) {
        boolean tm = qtMinus.contains(x, y), tp = qtPlus.contains(x, y), fm = qfMinus.contains(x, y), fp = qfPlus.contains(x, y);
        boolean vm = qvMinus.contains(x, y), vp = qvPlus.contains(x, y);
        if (!tm && !tp && !fm && !fp && !vm && !vp) return false;
        if (!car.controls.enabled()) {
            H6Dialog.toast(getContext(), "Controls are switched off on Data > Test bench", false);
            return true;
        }
        if (tm || tp) car.quick.stepTemp(tp); else if (vm || vp) car.quick.stepVolume(vp); else car.quick.stepFan(fp);
        invalidate();
        return true;
    }

    // ------------------------------------------------------------------ rail
    /** Width of one section on the bottom bar; Drive (section 0) sits on the right, by the driver. */
    static final float SLOT_W = Pal.HAVAL_X / 6f;
    static float slotX(int section) { return (5 - section) * SLOT_W; }

    private void rail(Canvas c) {
        float y0 = Pal.RAIL_Y, h = Pal.H - y0 + oy / Math.max(s, 0.01f) + 2;   // down to the screen's edge
        d.rect(c, -ox / Math.max(s, 0.01f), y0, Pal.W + 2 * ox / Math.max(s, 0.01f), h, 0, Pal.RAIL);
        d.rect(c, 0, y0, Pal.W, 3, 0, Pal.RAIL_EDGE);
        int k = sectionOf(current);
        float cy = y0 + 3 + (Pal.H - y0 - 3) / 2;
        for (int i = 0; i < SECTIONS.length; i++) {
            float x = slotX(i);
            boolean on = i == k;
            if (on) {
                d.rect(c, x, y0 + 3, SLOT_W, Pal.H - y0 - 3 + oy / Math.max(s, 0.01f), 0, Pal.RAIL_SEL);
                d.rect(c, x, y0, SLOT_W, 3, 0, 0xFFFF4D5E);
            }
            int col = on ? Pal.RAIL_TEXT : Pal.RAIL_DIM;
            if (i == flashSection && !on) {
                // blinks twice a second: lit, then plain
                if ((System.currentTimeMillis() / 500) % 2 == 0) {
                    d.rect(c, x, y0 + 3, SLOT_W, Pal.H - y0 - 3, 0, Pal.RAIL_SEL);
                    d.rect(c, x, y0, SLOT_W, 3, 0, 0xFFFF4D5E);
                    col = Pal.RAIL_TEXT;
                }
                postInvalidateDelayed(500);
            }
            String lab = SECTIONS[i][0];
            float tw = d.width(lab, 22, Draw.MED), gw = 36 + 14 + tw, gx = x + (SLOT_W - gw) / 2;
            railIcon(c, ICONS[i], gx + 18, cy, col);
            d.text(c, gx + 50, cy + 8, lab, 22, col, Draw.MED, Draw.L);
        }
        d.text(c, (Pal.HAVAL_X + Pal.W) / 2, cy + 8, "HAVAL", 20, Pal.RAIL_TEXT, Draw.BOLD, Draw.C, 6);
    }

    /** Stroke icons drawn on a 24-unit grid, centred at cx, cy. */
    private void railIcon(Canvas c, int which, float cx, float cy, int col) {
        float k = 1.5f, ox = cx - 12 * k, oy = cy - 12 * k;
        Paint p = d.stroke;
        p.setColor(col); p.setStrokeWidth(2.4f);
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
            case 6:   // house
                icon.moveTo(ox + 4 * k, oy + 11 * k); icon.lineTo(ox + 12 * k, oy + 4 * k); icon.lineTo(ox + 20 * k, oy + 11 * k);
                icon.moveTo(ox + 6 * k, oy + 10 * k); icon.lineTo(ox + 6 * k, oy + 20 * k); icon.lineTo(ox + 18 * k, oy + 20 * k); icon.lineTo(ox + 18 * k, oy + 10 * k);
                icon.moveTo(ox + 10 * k, oy + 20 * k); icon.lineTo(ox + 10 * k, oy + 14 * k); icon.lineTo(ox + 14 * k, oy + 14 * k); icon.lineTo(ox + 14 * k, oy + 20 * k);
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
            Beep.warn();
        }
        postInvalidateDelayed(200);   // keep blinking
    }

    private boolean dragging, roadBanner;

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY(); downT = System.currentTimeMillis();
                ripX = (downX - ox) / s; ripY = (downY - oy) / s; ripAt = downT;
                d.pressX = ripX / Pal.PS; d.pressY = (ripY - Pal.PTY) / Pal.PS;
                invalidate();
                dragging = false;
                songSwipe = songR.contains((downX - ox) / s, (downY - oy) / s);
                songDX = 0;
                tempSwipe = false;
                if (qtValue.contains((downX - ox) / s, (downY - oy) / s) && car.controls.enabled()) {
                    double t = car.quick.temp();
                    if (!Double.isNaN(t)) { tempSwipe = true; tempSwipeBase = (int) Math.round(t * 2) * 5; }
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!Float.isNaN(d.pressX) && Math.hypot(e.getX() - downX, e.getY() - downY) > 30 * s) { d.pressX = d.pressY = Float.NaN; invalidate(); }
                if (tempSwipe) {
                    // right or up: warmer; half a degree per 26 design px
                    float dd = ((e.getX() - downX) - (e.getY() - downY)) / s;
                    if (Math.abs(dd) > 12) { car.quick.setTemp(tempSwipeBase + Math.round(dd / 26f) * 5); invalidate(); }
                    return true;
                }
                if (songSwipe) { songDX = (e.getX() - downX) / s; invalidate(); return true; }
                // a slide on a page (Climate: the temperature cards) once the finger has moved a little
                Page p = pages.get(current);
                float px = (e.getX() - ox) / s / Pal.PS, py = ((e.getY() - oy) / s - Pal.PTY) / Pal.PS;
                if (!dragging && !p.hasView() && Math.hypot(e.getX() - downX, e.getY() - downY) > 14 * s) {   // any direction: Home's sliders go sideways
                    float dy = (downY - oy) / s;
                    if (dy > Pal.HEAD && dy < Pal.RAIL_Y)
                        dragging = p.dragStart((downX - ox) / s / Pal.PS, (dy - Pal.PTY) / Pal.PS);
                }
                if (dragging) { p.dragMove(px, py); invalidate(); }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                d.pressX = d.pressY = Float.NaN;
                if (dragging) { dragging = false; pages.get(current).dragEnd(Float.NaN, Float.NaN); invalidate(); }
                return true;
            case MotionEvent.ACTION_UP:
                d.pressX = d.pressY = Float.NaN;
                invalidate();
                if (tempSwipe) {
                    tempSwipe = false;
                    if (Math.hypot(e.getX() - downX, e.getY() - downY) > 12 * s) return true;   // a swipe, not a tap
                }
                if (songSwipe) {
                    songSwipe = false;
                    float dx = songDX;
                    songDX = 0;
                    if (Math.abs(dx) > 70 && car.music != null) {
                        // swipe left: next song; swipe right: previous (or back to the start, as the source does it)
                        if (dx < 0) car.music.next(); else car.music.previous();
                        songInDir = dx > 0 ? 1 : -1;
                        songInAt = System.currentTimeMillis() + 350;   // after the source has moved on
                        invalidate();
                        return true;
                    }
                    invalidate();
                    if (Math.abs(dx) > 30) return true;   // a short drag: nothing
                }
                if (dragging) {
                    dragging = false;
                    pages.get(current).dragEnd((e.getX() - ox) / s / Pal.PS, ((e.getY() - oy) / s - Pal.PTY) / Pal.PS);
                    invalidate();
                    return true;
                }
                if (Math.hypot(e.getX() - downX, e.getY() - downY) > 30 * s) return true;
                float x = (e.getX() - ox) / s, y = (e.getY() - oy) / s;
                tapAt(x, y);
                return true;
        }
        return true;
    }

    /** A tap in design units (1920 x 720). */
    void tapAt(float x, float y) {
        if (y >= Pal.RAIL_Y && !cameraMode) {
            if (x >= Pal.HAVAL_X) { host.onHome(); return; }   // HAVAL: the car's home screen
            int i = 5 - (int) (Math.max(0, x) / SLOT_W);
            if (i >= 0 && i < SECTIONS.length && secLast[i] >= 0) host.onTab(secLast[i]);
            return;
        }
        if (y <= Pal.HEAD) {
            if (quickTap(x, y)) return;
            if (songR.contains(x, y)) { host.onSong(songR.left + 10, songR.right - 10); return; }   // the song card
            if (eqR.contains(x, y) && car.music != null) { car.music.playPause(); return; }      // play / pause
            if (appsR.contains(x, y)) { host.onApps(appsR.centerX()); return; }                  // the apps panel
            for (int m = 0; m < subRects.length; m++) if (subRects[m].contains(x, y)) { host.onTab(subPage[m]); return; }
            if (roadBanner && x >= 300 && x <= bannerX1) { RoadWatch.get(getContext()).alertTapped(car); invalidate(); return; }   // pothole / loose-surface banner
            if (bannerX1 > 0 && x >= 300 && x <= bannerX1) return;   // the tilt warning covers what's under it
            if (hbX0 >= 0 && x >= hbX0 - 10 && x <= hbX1 + 10) { pages.get(current).headerTap(); invalidate(); return; }
            if (modeX0 >= 0 && x >= modeX0 - 8 && x <= modeX1 + 8) { host.onModeChip(modeShown); return; }   // name this drive mode
            if (warnX0 >= 0 && x >= warnX0 - 8 && x <= warnX1 + 8) { host.onWarnings(); return; }   // which warning lights are on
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
    static float[] railItem(int section) { return new float[]{slotX(section) + SLOT_W / 2, (Pal.RAIL_Y + Pal.H) / 2}; }
    /** The HAVAL wordmark (home), for tests. */
    static float[] havalItem() { return new float[]{(Pal.HAVAL_X + Pal.W) / 2, (Pal.RAIL_Y + Pal.H) / 2}; }
}
