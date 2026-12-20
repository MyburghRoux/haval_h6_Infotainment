package com.haval.h6dash;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/** Canvas helpers that mirror the SVG design (all coordinates in 1920x720 design units). */
final class Draw {
    /** Big numbers and titles: condensed, like the car's own cluster (Ambient Red, 2026-12-17). */
    // Barlow and Barlow Condensed, the concept boards' type (SIL Open Font License, assets/fonts/OFL.txt),
    // bundled so the car shows them rather than its own system font. loadFonts() swaps them in at start;
    // until then (and if a file is missing) the system's fonts stand in.
    static Typeface LIGHT = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
    static Typeface COND = LIGHT;
    static Typeface COND_B = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static Typeface REG = Typeface.create("sans-serif", Typeface.NORMAL);
    static Typeface MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static boolean fontsLoaded;

    /** From the app's assets, or (tests) from the folder the h6dash.fonts property names. */
    static synchronized void loadFonts(android.content.Context c) {
        if (fontsLoaded) return;
        String dir = System.getProperty("h6dash.fonts");
        LIGHT = font(c, dir, "BarlowCondensed-Medium", LIGHT);
        COND = font(c, dir, "BarlowCondensed-SemiBold", COND);
        COND_B = font(c, dir, "BarlowCondensed-Bold", COND_B);
        REG = font(c, dir, "Barlow-Regular", REG);
        MED = font(c, dir, "Barlow-Medium", MED);
        BOLD = font(c, dir, "Barlow-SemiBold", BOLD);
        fontsLoaded = true;
    }
    private static Typeface font(android.content.Context c, String dir, String name, Typeface fallback) {
        try {
            if (dir != null) return Typeface.createFromFile(dir + "/" + name + ".ttf");
            return Typeface.createFromAsset(c.getAssets(), "fonts/" + name + ".ttf");
        } catch (Throwable t) {
            com.haval.h6dash.L.w("font " + name + ": " + t);
            return fallback;
        }
    }
    static final int L = 0, C = 1, R = 2;

    final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Path path = new Path();

    // ---------------------------------------------------------------- animation (2026-12-18)
    // Values glide to a new reading instead of jumping: bars, gauge arcs and big numbers. Each is
    // keyed by where it's drawn (and the page), so nothing else has to change. A value not drawn for
    // a while, or seen for the first time, snaps (no glide when a tab opens).
    /** Off: everything snaps (tests may switch it off). */
    static boolean animate = true;
    /** The page being drawn (-1: header), part of each key. */
    int page = -1;
    /** Set when something is still on its way: DashView draws again on the next frame. */
    boolean moving;
    private long frameT;
    // value and last frame time as doubles: a float can't hold a millisecond clock (it rounds it to ~131 s,
    // so glides stood still and then jumped: the speed and the temperature froze, 2026-12-19)
    private final java.util.HashMap<Long, double[]> glides = new java.util.HashMap<Long, double[]>();
    static final float GLIDE_MS = 120;   // time constant: about 0.4 s to settle

    /** DashView calls this at the start of each frame. */
    void frame(long now) {
        frameT = now;
        moving = false;
        if (glides.size() > 3000) glides.clear();
    }

    private long key(int kind, float a, float b, float c2) {
        long k = kind;
        k = k * 31 + page;
        k = k * 1000003 + Math.round(a * 4);
        k = k * 1000003 + Math.round(b * 4);
        k = k * 1000003 + Math.round(c2 * 4);
        return k;
    }

    /** The value to show now for a target, gliding from what was shown last; eps: close enough to stop. */
    /** A glide keyed by the caller's own number (on the current page). */
    float glide(int id, float target, float eps) { return glide(key(5, id, 0, 0), target, eps); }

    float glide(long key, float target, float eps) {
        if (!animate || Float.isNaN(target) || frameT == 0) return target;
        double[] g = glides.get(key);
        if (g == null || frameT - g[1] > 1500 || frameT < g[1] || Double.isNaN(g[0])) {
            if (g == null) { g = new double[2]; glides.put(key, g); }
            g[0] = target; g[1] = frameT;
            return target;
        }
        double dt = Math.max(0, Math.min(100, frameT - g[1]));
        g[1] = frameT;
        g[0] += (target - g[0]) * (1 - Math.exp(-dt / GLIDE_MS));
        if (Math.abs(target - g[0]) <= eps) g[0] = target; else moving = true;
        return (float) g[0];
    }

    /** A plain number ("412", "-3", "14.1", "2.31") a big figure shows, so it can glide; null otherwise. */
    private static final java.util.regex.Pattern NUM = java.util.regex.Pattern.compile("-?\\d{1,6}(\\.\\d{1,2})?");
    /** Set around a draw that must show the reading as it is (speed, rpm): no glide (driver, 2026-12-20). */
    boolean snap;

    private String glideNumber(String s, float x, float y, float size) {
        if (!animate || snap || size < 40 || s.length() > 9 || !NUM.matcher(s).matches()) return s;
        int dot = s.indexOf('.');
        int dec = dot < 0 ? 0 : s.length() - dot - 1;
        float v = Float.parseFloat(s);
        float shown = glide(key(3, x, y, size), v, 0.5f * (float) Math.pow(10, -dec));
        if (shown == v) return s;
        return String.format(java.util.Locale.US, "%." + dec + "f", shown);
    }

    Draw() {
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    // ---------------------------------------------------------------- shapes
    void rect(Canvas c, float x, float y, float w, float h, float r, int fillC) {
        fill.setShader(null); fill.setColor(fillC);
        rf.set(x, y, x + w, y + h); c.drawRoundRect(rf, r, r, fill);
    }

    void rectS(Canvas c, float x, float y, float w, float h, float r, int fillC, int strokeC, float sw) {
        if (fillC != 0) rect(c, x, y, w, h, r, fillC);
        stroke.setShader(null); stroke.setColor(strokeC); stroke.setStrokeWidth(sw);
        rf.set(x, y, x + w, y + h); c.drawRoundRect(rf, r, r, stroke);
    }

    void circle(Canvas c, float x, float y, float r, int col) {
        fill.setShader(null); fill.setColor(col); c.drawCircle(x, y, r, fill);
    }

    void ring(Canvas c, float x, float y, float r, int col, float sw) {
        stroke.setShader(null); stroke.setColor(col); stroke.setStrokeWidth(sw); c.drawCircle(x, y, r, stroke);
    }

    void line(Canvas c, float x1, float y1, float x2, float y2, int col, float sw) {
        stroke.setShader(null); stroke.setColor(col); stroke.setStrokeWidth(sw); c.drawLine(x1, y1, x2, y2, stroke);
    }

    /** Soft round glow (the SVG used radial gradients for these). */
    void glow(Canvas c, float x, float y, float rx, float ry, int col, float alpha) {
        if (rx <= 1 || ry <= 1) return;
        int a = Math.max(0, Math.min(255, (int) (alpha * 255)));
        int inner = (col & 0x00FFFFFF) | (a << 24);
        c.save();
        c.scale(1f, ry / rx, x, y);
        glow.setShader(new RadialGradient(x, y, rx, new int[]{inner, (col & 0x00FFFFFF) | ((a / 3) << 24), col & 0x00FFFFFF},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, rx, glow);
        c.restore();
        glow.setShader(null);
    }

    /** Arc, angles in degrees with 0 = up and clockwise positive (as in the design). */
    void arc(Canvas c, float cx, float cy, float r, float a0, float a1, int col, float sw) {
        a1 = glide(key(1, cx + a0, cy, r), a1, 0.3f);
        stroke.setShader(null); stroke.setColor(col); stroke.setStrokeWidth(sw);
        rf.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(rf, a0 - 90, a1 - a0, false, stroke);
    }

    void arcGrad(Canvas c, float cx, float cy, float r, float a0, float a1, int c0, int c1, float sw) {
        a1 = glide(key(2, cx + a0, cy, r), a1, 0.3f);
        stroke.setShader(new LinearGradient(cx - r, cy, cx + r, cy, c0, c1, Shader.TileMode.CLAMP));
        stroke.setStrokeWidth(sw);
        rf.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(rf, a0 - 90, a1 - a0, false, stroke);
        stroke.setShader(null);
    }

    static float px(float cx, float r, float a) { return (float) (cx + r * Math.cos(Math.toRadians(a - 90))); }
    static float py(float cy, float r, float a) { return (float) (cy + r * Math.sin(Math.toRadians(a - 90))); }

    /** Horizontal bar with a track; frac is clamped to 0..1, NaN draws only the track. */
    void bar(Canvas c, float x, float y, float w, float h, double frac, int col) {
        rect(c, x, y, w, h, h / 2, Pal.TRACK);
        if (Double.isNaN(frac)) return;
        float f = glide(key(4, x, y, w), (float) Math.max(0, Math.min(1, frac)), 0.002f);
        if (f * w >= h) rect(c, x, y, w * f, h, h / 2, col);
        else if (f > 0) rect(c, x, y, h, h, h / 2, col);
    }

    // ---------------------------------------------------------------- text
    Paint tp(float size, int col, Typeface tf, float ls) {
        txt.setTextSize(size); txt.setColor(col); txt.setTypeface(tf);
        txt.setLetterSpacing(ls == 0 ? 0 : ls / size);
        return txt;
    }

    /** Draws text with its baseline at y (like SVG). align: L, C or R. */
    float text(Canvas c, float x, float y, String s, float size, int col, Typeface tf, int align) {
        return text(c, x, y, s, size, col, tf, align, 0);
    }

    float text(Canvas c, float x, float y, String s, float size, int col, Typeface tf, int align, float ls) {
        return exact(c, x, y, s, legible(size), col, tf, align, ls);
    }

    /** Draws at exactly this size (already on the type scale). */
    private float exact(Canvas c, float x, float y, String s, float size, int col, Typeface tf, int align, float ls) {
        if (s == null) return 0;
        s = glideNumber(s, x, y, size);
        Paint p = tp(size, col, tf, ls);
        float w = p.measureText(s);
        float xx = align == C ? x - w / 2 : align == R ? x - w : x;
        c.drawText(s, xx, y, p);
        return w;
    }

    float width(String s, float size, Typeface tf) { return tp(legible(size), 0, tf, 0).measureText(s); }

    /** Smallest text drawn anywhere (docs/UX.md): 16 px, about 2.4 mm on this screen. */
    static final float MIN_TEXT = 16;
    /**
     * The type scale (docs/UX.md, 2026-12-20). Pages were drawn with captions of 12 to 15 px and body
     * text of 16 to 19; on this 12.3" screen at arm's length that's too small to read at a glance.
     * Each small size moves up a step here, so every page follows the scale without 400 edits:
     * up to 15 → 17 (secondary), 16 to 17 → 19, 18 to 20 → 22 (body). 21 and up are drawn as asked.
     */
    static float legible(float size) {
        if (size < 5) return size;            // not a text size (a stroke, a gap)
        if (size < 16) return 17;
        if (size < 18) return 19;
        if (size <= 20) return 22;
        return size;
    }

    /** Text wrapped to width w, left-aligned, first baseline at y; returns the y after the last line. */
    float textWrap(Canvas c, float x, float y, float w, String s, float size, int color, Typeface tf) {
        String[] words = s.split(" ");
        StringBuilder line = new StringBuilder();
        float lh = size * 1.4f;
        for (String word : words) {
            String next = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && width(next, size, tf) > w) {
                text(c, x, y, line.toString(), size, color, tf, L);
                y += lh;
                line.setLength(0);
                line.append(word);
            } else { line.setLength(0); line.append(next); }
        }
        if (line.length() > 0) { text(c, x, y, line.toString(), size, color, tf, L); y += lh; }
        return y;
    }

    /** Shrinks text to fit maxW. */
    /**
     * Left-aligned text that keeps its size: when it is wider than maxW it rests 2 s, then pans through at
     * 45 px/s and comes round again (the song name, 2026-12-19: "pan through it, don't shrink the font").
     * The caller clips to the box. True while it pans, so the caller keeps redrawing (about 30 fps).
     */
    private final java.util.HashMap<String, long[]> marquees = new java.util.HashMap<String, long[]>();
    static final long MARQUEE_REST_MS = 2000;
    static final float MARQUEE_PX_S = 45, MARQUEE_GAP = 80;
    boolean marquee(Canvas c, String id, float x, float y, String s, float size, float maxW, int col, Typeface tf) {
        float w = width(s, size, tf);
        if (w <= maxW || s == null) { marquees.remove(id); text(c, x, y, s, size, col, tf, L); return false; }
        long now = System.currentTimeMillis();
        long[] m = marquees.get(id);
        if (m == null || m[0] != s.hashCode()) { m = new long[]{s.hashCode(), now}; marquees.put(id, m); }
        float loop = w + MARQUEE_GAP;
        long t = now - m[1];
        float off = 0;
        if (t > MARQUEE_REST_MS) {
            off = (t - MARQUEE_REST_MS) / 1000f * MARQUEE_PX_S;
            if (off >= loop) { m[1] = now; off = 0; }   // back at the start: rest again
        }
        text(c, x - off, y, s, size, col, tf, L);
        if (off > 0) text(c, x - off + loop, y, s, size, col, tf, L);
        return true;
    }

    /** Text shrunk to fit maxW, never below MIN_TEXT: past that the end is cut off with "…". */
    float textFit(Canvas c, float x, float y, String s, float size, float maxW, int col, Typeface tf, int align) {
        if (s == null) return 0;
        float f = legible(size), w = tp(f, 0, tf, 0).measureText(s);
        if (w > maxW && w > 0 && maxW > 0) {
            f = Math.max(MIN_TEXT, f * maxW / w);
            if (tp(f, 0, tf, 0).measureText(s) > maxW + 1) {   // + 1: scaled to fit, it can measure a hair over
                while (s.length() > 1 && tp(f, 0, tf, 0).measureText(s + "…") > maxW) s = s.substring(0, s.length() - 1);
                s = s.trim() + "…";
            }
        }
        return exact(c, x, y, s, f, col, tf, align, 0);
    }

    // ---------------------------------------------------------------- composite pieces
    void card(Canvas c, float x, float y, float w, float h, String title, String sub, int accent) {
        rect(c, x, y, w, h, 18, Pal.CARD);
        rectS(c, x, y, w, h, 18, 0, accent != 0 ? accent : Pal.EDGE, accent != 0 ? 1.5f : 1f);
        // Fixed room for each (driver, 2026-12-20: "each header should have a predefined width to prevent
        // overlap"): the title keeps up to 60 % of the line (all of it with no caption); the caption on the
        // right gets what's left after a 24 px gap, shrinking or cut with "…" rather than running into it.
        float inner = w - 48, f = legible(17), gap = 24;
        float tw = title == null ? 0 : tp(f, 0, MED, 2.5f).measureText(title);
        float sw = sub == null ? 0 : tp(f, 0, MED, 0).measureText(sub);
        float tMax = sub == null ? inner : Math.max(inner * 0.6f, inner - sw - gap);
        float tUsed = Math.min(tw, tMax);
        if (title != null) exact(c, x + 24, y + 40, cut(title, f, 2.5f, tMax), f, accent != 0 ? Pal.AMB2 : Pal.DIM, MED, L, 2.5f);
        titleY = y + 40; titleEnd = x + 24 + tUsed + (title == null ? 0 : gap);
        if (sub != null) textFit(c, x + w - 24, y + 40, sub, 17, inner - tUsed - (title == null ? 0 : gap), Pal.DIM, MED, R);
    }

    /**
     * Where the last card's title ends on its header line (titleY), so a caption drawn on the same line
     * (DrivePage.caps) fits in after it.
     */
    float titleY = Float.NaN, titleEnd;

    /** A card title drawn by the page itself (in red, say), after card(..., null, ...): recorded like card()'s. */
    void cardTitle(Canvas c, float x, float y, String title, int col) {
        float f = legible(17);
        titleEnd = x + 24 + exact(c, x + 24, y + 40, title, f, col, MED, L, 2.5f) + 24;
        titleY = y + 40;
    }

    /** Small spaced capitals, right-aligned at xr, cut to fit after the card's title on the same line. */
    void caps(Canvas c, float xr, float y, String s, int col) {
        float f = legible(16), maxW = Math.abs(y - titleY) < 12 ? xr - titleEnd : Float.MAX_VALUE;
        if (maxW <= 0) return;
        exact(c, xr, y, cut(s, f, 2f, maxW), f, col, MED, R, 2f);
    }

    /** s cut with "…" to fit maxW at this size and letter spacing. */
    private String cut(String s, float size, float ls, float maxW) {
        Paint p = tp(size, 0, MED, ls);
        if (p.measureText(s) <= maxW) return s;
        while (s.length() > 1 && p.measureText(s + "…") > maxW) s = s.substring(0, s.length() - 1);
        return s.trim() + "…";
    }

    float chip(Canvas c, float x, float y, String label, int dot) {
        float w = 50 + width(label, 19, MED);   // 44 px tall, 19 px text (docs/UX.md)
        rect(c, x, y, w, 44, 22, Pal.CARD);
        rectS(c, x, y, w, 44, 22, 0, Pal.EDGE, 1);
        circle(c, x + 20, y + 22, 6, dot);
        text(c, x + 34, y + 29, label, 19, Pal.TEXT, MED, L);
        return w;
    }

    /** A pill button; returns its rect via out. */
    /** Where the finger is down, in page units (NaN: not touching); set by DashView. */
    float pressX = Float.NaN, pressY = Float.NaN;

    /** Darkens a button while the finger is on it. */
    void pressed(Canvas c, float x, float y, float w, float h, float r) {
        if (Float.isNaN(pressX) || pressX < x || pressX > x + w || pressY < y || pressY > y + h) return;
        rect(c, x, y, w, h, r, Pal.night ? 0x22FFFFFF : 0x1A000000);
    }

    void button(Canvas c, float x, float y, float w, float h, String label, boolean primary, RectF out) {
        if (primary) { rect(c, x, y, w, h, h / 2.6f, Pal.AMB_FILL); rectS(c, x, y, w, h, h / 2.6f, 0, Pal.AMB, 1.5f); }
        else { rect(c, x, y, w, h, h / 2.6f, Pal.CARD2); rectS(c, x, y, w, h, h / 2.6f, 0, Pal.EDGE, 1); }
        pressed(c, x, y, w, h, h / 2.6f);
        float ts = Math.min(22, Math.max(18, h * 0.36f));   // docs/UX.md: 22 px on a 64 px button
        textFit(c, x + w / 2, y + h / 2 + ts * 0.36f, label, ts, w - 20, Pal.TEXT, MED, C);
        if (out != null) out.set(x - 4, y - 4, x + w + 4, y + h + 4);
    }

    /**
     * Top-down car, nose to the right. fShare/rShare 0..1 drive the axle glow
     * (NaN = no torque reported). Fills wheel centres into wheels[8] (FL, FR, RL, RR as x,y pairs).
     */
    void carTop(Canvas c, float cx, float cy, float Lw, float Wd, double fShareD, double rShareD, float[] wheels) {
        boolean known = !Double.isNaN(fShareD) && !Double.isNaN(rShareD);
        float fs = known ? (float) fShareD : 0f, rs = known ? (float) rShareD : 0f;
        int fc = Pal.AMB2, rc = Pal.BLUE;
        float x0 = cx - Lw / 2, x1 = cx + Lw / 2, y0 = cy - Wd / 2, y1 = cy + Wd / 2;
        float fa = x0 + Lw * 0.79f, ra = x0 + Lw * 0.21f;
        float ww = Lw * 0.13f, wh = Wd * 0.17f;
        if (known) {
            glow(c, fa, cy, Lw * 0.26f * (0.5f + fs), Wd * 0.95f * (0.5f + fs), fc, 0.55f);
            glow(c, ra, cy, Lw * 0.26f * (0.5f + rs), Wd * 0.95f * (0.5f + rs), rc, 0.55f);
        }
        float[][] wp = {{fa, y0}, {fa, y1}, {ra, y0}, {ra, y1}};
        for (int i = 0; i < 4; i++) {
            float wx = wp[i][0], wy = wp[i][1];
            boolean front = i < 2;
            int col = front ? fc : rc;
            float sh = front ? fs : rs;
            rect(c, wx - ww / 2, wy - wh / 2, ww, wh, wh * 0.28f, Pal.WHEEL);
            rectS(c, wx - ww / 2, wy - wh / 2, ww, wh, wh * 0.28f, 0, known ? col : Pal.FAINT, 2.2f);
            if (known) rect(c, wx - ww / 2 + 4, wy - wh / 2 + 4, ww - 8, wh - 8, wh * 0.2f, alpha(col, 0.25f + 0.6f * sh));
            if (wheels != null) { wheels[i * 2] = wx; wheels[i * 2 + 1] = wy; }
        }
        float r = Wd * 0.30f, nose = Wd * 0.08f;
        path.reset();
        path.moveTo(x0 + r, y0);
        path.lineTo(x1 - r - 10, y0 + nose * 0.4f);
        path.quadTo(x1, y0 + nose, x1, y0 + r + nose);
        path.lineTo(x1, y1 - r - nose);
        path.quadTo(x1, y1 - nose, x1 - r - 10, y1 - nose * 0.4f);
        path.lineTo(x0 + r, y1);
        path.quadTo(x0, y1, x0, y1 - r);
        path.lineTo(x0, y0 + r);
        path.quadTo(x0, y0, x0 + r, y0);
        path.close();
        fill.setShader(new LinearGradient(x0, 0, x1, 0, new int[]{Pal.BODY1, Pal.BODY2, Pal.BODY1}, null, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        stroke.setColor(Pal.BODY_EDGE); stroke.setStrokeWidth(2); c.drawPath(path, stroke);
        // glass house
        float gx0 = x0 + Lw * 0.20f, gx1 = x0 + Lw * 0.70f, gy0 = y0 + Wd * 0.14f, gy1 = y1 - Wd * 0.14f;
        path.reset();
        path.moveTo(gx0 + 14, gy0 + 6);
        path.lineTo(gx1 - 30, gy0);
        path.quadTo(gx1, gy0 + 10, gx1 + 6, cy);
        path.quadTo(gx1, gy1 - 10, gx1 - 30, gy1);
        path.lineTo(gx0 + 14, gy1 - 6);
        path.quadTo(gx0, cy, gx0 + 14, gy0 + 6);
        path.close();
        fill.setColor(Pal.GLASS); c.drawPath(path, fill);
        stroke.setStrokeWidth(1.5f); c.drawPath(path, stroke);
        float rx0 = gx0 + Lw * 0.07f, rx1 = gx1 - Lw * 0.12f;
        rect(c, rx0, gy0 + Wd * 0.07f, rx1 - rx0, (gy1 - gy0) - Wd * 0.14f, 18, Pal.BODY2);
        rectS(c, rx0, gy0 + Wd * 0.07f, rx1 - rx0, (gy1 - gy0) - Wd * 0.14f, 18, 0, Pal.BODY_EDGE, 1.2f);
        // hood lines
        stroke.setColor(Pal.BODY_EDGE); stroke.setStrokeWidth(1.4f);
        path.reset(); path.moveTo(gx1 + 30, y0 + Wd * 0.2f); path.quadTo(x1 - 30, cy - Wd * 0.12f, x1 - 18, cy - Wd * 0.18f); c.drawPath(path, stroke);
        path.reset(); path.moveTo(gx1 + 30, y1 - Wd * 0.2f); path.quadTo(x1 - 30, cy + Wd * 0.12f, x1 - 18, cy + Wd * 0.18f); c.drawPath(path, stroke);
        // mirrors
        for (int s = 0; s < 2; s++) {
            float yy = s == 0 ? y0 : y1; float sg = s == 0 ? -1 : 1;
            path.reset(); path.moveTo(gx1 - 40, yy); path.rLineTo(14, sg * 16); path.rLineTo(22, 0); path.rLineTo(-6, -sg * 16); path.close();
            fill.setColor(Pal.BODY2); c.drawPath(path, fill);
            stroke.setStrokeWidth(1.2f); c.drawPath(path, stroke);
        }
        // driveline
        float tx = x0 + Lw * 0.47f;
        line(c, ra, cy, fa, cy, Pal.BODY_EDGE, 6);
        int fcol = known ? alpha(fc, 0.35f + 0.6f * fs) : alpha(Pal.FAINT, 0.6f);
        int rcol = known ? alpha(rc, 0.35f + 0.6f * rs) : alpha(Pal.FAINT, 0.6f);
        line(c, tx, cy, fa, cy, fcol, 4);
        line(c, ra, cy, tx, cy, rcol, 4);
        line(c, fa, y0 + wh / 2, fa, y1 - wh / 2, fcol, 4);
        line(c, ra, y0 + wh / 2, ra, y1 - wh / 2, rcol, 4);
        if (known) {
            for (int i = 0; i < 3; i++) {
                float xx = tx + 40 + i * 34;
                stroke.setColor(alpha(fc, 0.4f + 0.2f * i)); stroke.setStrokeWidth(3);
                path.reset(); path.moveTo(xx, cy - 9); path.rLineTo(10, 9); path.rLineTo(-10, 9); c.drawPath(path, stroke);
                xx = tx - 40 - i * 34;
                stroke.setColor(alpha(rc, 0.4f + 0.2f * i));
                path.reset(); path.moveTo(xx, cy - 9); path.rLineTo(-10, 9); path.rLineTo(10, 9); c.drawPath(path, stroke);
            }
        }
        circle(c, tx, cy, 11, Pal.BODY1);
        ring(c, tx, cy, 11, known ? fc : Pal.FAINT, 3);
        circle(c, fa, cy, 7, known ? fc : Pal.FAINT);
        circle(c, ra, cy, 7, known ? rc : Pal.FAINT);
    }

    static int alpha(int col, float a) {
        int al = Math.max(0, Math.min(255, (int) (a * ((col >>> 24) & 0xFF))));
        return (col & 0x00FFFFFF) | (al << 24);
    }

    // ---------------------------------------------------------------- formatting
    /** Word-wrapped left-aligned text; returns the y below the last line. */
    float wrap(Canvas c, float x, float y, float w, String s, float size, int col, Typeface tf, float lh) {
        String[] words = s.split(" ");
        StringBuilder line = new StringBuilder();
        for (String wd : words) {
            String t = line.length() == 0 ? wd : line + " " + wd;
            if (line.length() > 0 && width(t, size, tf) > w) { text(c, x, y, line.toString(), size, col, tf, L); y += lh; line.setLength(0); line.append(wd); }
            else { line.setLength(0); line.append(t); }
        }
        if (line.length() > 0) { text(c, x, y, line.toString(), size, col, tf, L); y += lh; }
        return y;
    }

    static final String DASH = "—";
    static String f0(double v) { return Double.isNaN(v) ? DASH : String.valueOf(Math.round(v)); }
    static String f1(double v) { return Double.isNaN(v) ? DASH : String.format(java.util.Locale.US, "%.1f", v); }
    static String f2(double v) { return Double.isNaN(v) ? DASH : String.format(java.util.Locale.US, "%.2f", v); }
    static String grouped(double v) { return Double.isNaN(v) ? DASH : String.format(java.util.Locale.US, "%,d", Math.round(v)).replace(',', ' '); }
}
