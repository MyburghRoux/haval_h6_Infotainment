package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * The header's apps panel: drops down from the apps button with quick launches (CarPlay, Bluetooth
 * audio, radio, phone, the 360 camera) and the head-up display's brightness. A tap outside closes it.
 * Sits above every tab, like the song card.
 */
final class QuickPanel extends View {
    interface Actions {
        void carPlay();
        void btAudio();
        void radio();
        void phone();
        void camera360();
    }

    static final long OPEN_MS = 180;
    static final float W = 700, H = 300;
    static final String[] LABELS = {"CarPlay", "Bluetooth", "Radio", "Phone", "360 camera"};

    private final Car car;
    private final Actions act;
    private final Draw d = new Draw();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF[] tiles = new RectF[LABELS.length];
    private final RectF hudMinus = new RectF(), hudPlus = new RectF(), card = new RectF();
    private float s = 1, ox, oy, ax;
    private long openedAt;

    QuickPanel(Context ctx, Car car, Actions act) {
        super(ctx);
        this.car = car; this.act = act;
        for (int i = 0; i < tiles.length; i++) tiles[i] = new RectF();
        setVisibility(GONE);
    }

    void setScale(float s, float ox, float oy) { this.s = s; this.ox = ox; this.oy = oy; invalidate(); }

    /** Opens under the apps button, whose centre is at x (design units). */
    void show(float x) { ax = x; openedAt = System.currentTimeMillis(); setVisibility(VISIBLE); invalidate(); H6Dialog.dropIn(this); }
    void hide() { setVisibility(GONE); }
    boolean open() { return getVisibility() == VISIBLE; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float x = (e.getX() - ox) / s, y = (e.getY() - oy) / s;
        if (!card.contains(x, y)) { hide(); return true; }
        for (int i = 0; i < tiles.length; i++) {
            if (!tiles[i].contains(x, y)) continue;
            hide();
            switch (i) {
                case 0: act.carPlay(); break;
                case 1: act.btAudio(); break;
                case 2: act.radio(); break;
                case 3: act.phone(); break;
                default: act.camera360(); break;
            }
            return true;
        }
        boolean minus = hudMinus.contains(x, y), plus = hudPlus.contains(x, y);
        if (minus || plus) {
            Integer b = car.hudBright;
            if (!car.controls.enabled()) H6Dialog.toast(getContext(), "Controls are switched off on Data > Test bench", false);
            else if (b != null) {
                int next = Math.max(Car.HUD_BRIGHT_MIN, Math.min(Car.HUD_BRIGHT_MAX, b + (plus ? 1 : -1)));
                if (next != b) { car.hudBright = next; car.controls.setting("HUD brightness " + next, Car.F_HUD_BRIGHT, next); }
            }
            invalidate();
        }
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        float f = Math.min(1f, (System.currentTimeMillis() - openedAt) / (float) OPEN_MS);
        float e = 1 - (1 - f) * (1 - f);
        c.drawColor(Math.round(0x50 * e) << 24);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        float x = Math.max(Pal.CX0, Math.min(Pal.CX1 - W, ax - W + 60)), y = 74;
        card.set(x, y, x + W, y + H);
        c.scale(0.6f + 0.4f * e, 0.2f + 0.8f * e, ax, y - 12);
        path.reset();
        path.addRoundRect(new RectF(card), 22, 22, Path.Direction.CW);
        float px = Math.max(x + 34, Math.min(x + W - 34, ax));
        path.moveTo(px - 14, y + 1); path.lineTo(px, y - 13); path.lineTo(px + 14, y + 1); path.close();
        fill.setStyle(Paint.Style.FILL); fill.setColor(Pal.CARD);
        c.drawPath(path, fill);
        fill.setStyle(Paint.Style.STROKE); fill.setStrokeWidth(1.5f); fill.setColor(Pal.AMB);
        c.drawPath(path, fill);

        d.text(c, x + 26, y + 38, "OPEN", 13, Pal.DIM, Draw.MED, Draw.L, 2.5f);
        float tw = (W - 52 - 4 * 12) / 5f, ty = y + 54, th = 108;
        for (int i = 0; i < LABELS.length; i++) {
            float tx = x + 26 + i * (tw + 12);
            d.rect(c, tx, ty, tw, th, 16, Pal.CARD2);
            icon(c, i, tx + tw / 2, ty + 42);
            d.textFit(c, tx + tw / 2, ty + th - 16, LABELS[i], 16, tw - 10, Pal.TEXT, Draw.MED, Draw.C);
            tiles[i].set(tx, ty, tx + tw, ty + th);
        }
        // head-up display brightness
        float hy = ty + th + 34;
        d.text(c, x + 26, hy + 6, "HEAD-UP DISPLAY BRIGHTNESS", 13, Pal.DIM, Draw.MED, Draw.L, 2.5f);
        Integer b = car.hudFitted ? car.hudBright : null;
        boolean ctl = car.controls.enabled() && b != null;
        float bx = x + W - 26 - 3 * 64;
        roundBtn(c, bx, hy, "−", ctl, hudMinus);
        d.text(c, bx + 96, hy + 12, b == null ? Draw.DASH : String.valueOf(b), 32, b == null ? Pal.FAINT : Pal.TEXT, Draw.COND, Draw.C);
        roundBtn(c, bx + 128, hy, "+", ctl, hudPlus);
        c.restore();
        if (f < 1) postInvalidateDelayed(16);
    }

    private void roundBtn(Canvas c, float x, float cy, String lab, boolean on, RectF out) {
        d.circle(c, x + 32, cy, 28, Pal.CARD2);
        d.text(c, x + 32, cy + 9, lab, 26, on ? Pal.TEXT : Pal.FAINT, Draw.MED, Draw.C);
        out.set(x - 6, cy - 40, x + 70, cy + 40);
    }

    /** Simple line icons, in the app's red. */
    private void icon(Canvas c, int i, float cx, float cy) {
        int col = Pal.AMB;
        switch (i) {
            case 0: {   // CarPlay: a rounded screen with a play mark
                d.rectS(c, cx - 20, cy - 15, 40, 30, 7, 0, col, 2.5f);
                path.reset(); path.moveTo(cx - 5, cy - 8); path.lineTo(cx + 8, cy); path.lineTo(cx - 5, cy + 8); path.close();
                fill.setStyle(Paint.Style.FILL); fill.setColor(col); c.drawPath(path, fill);
                break;
            }
            case 1: {   // Bluetooth audio: a note
                d.circle(c, cx - 7, cy + 10, 6, col);
                d.line(c, cx - 2, cy + 10, cx - 2, cy - 14, col, 3);
                d.line(c, cx - 2, cy - 14, cx + 12, cy - 9, col, 3);
                break;
            }
            case 2: {   // radio: a box with a dial
                d.rectS(c, cx - 20, cy - 12, 40, 26, 5, 0, col, 2.5f);
                d.ring(c, cx + 8, cy + 1, 6, col, 2.5f);
                d.line(c, cx - 13, cy - 4, cx - 2, cy - 4, col, 2.5f);
                d.line(c, cx - 13, cy + 5, cx - 2, cy + 5, col, 2.5f);
                d.line(c, cx - 12, cy - 12, cx + 6, cy - 20, col, 2.5f);
                break;
            }
            case 3: {   // phone: a handset as a thick arc
                d.rectS(c, cx - 11, cy - 18, 22, 36, 6, 0, col, 2.5f);
                d.line(c, cx - 4, cy + 12, cx + 4, cy + 12, col, 2.5f);
                break;
            }
            default: {   // 360 camera: a car in a ring
                d.ring(c, cx, cy, 19, col, 2.5f);
                d.rectS(c, cx - 7, cy - 11, 14, 22, 4, 0, col, 2.5f);
                break;
            }
        }
    }
}
