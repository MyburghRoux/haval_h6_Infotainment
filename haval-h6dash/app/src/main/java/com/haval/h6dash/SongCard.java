package com.haval.h6dash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/**
 * The song card: opens from the header's song title (tap the title), dropping down from it with a small
 * pointer up to it, and shows everything the source sends: title, artist, album, art, CarPlay or
 * Bluetooth, playing or paused, and how far into the song. Any tap closes it. Sits above every tab.
 */
final class SongCard extends View {
    static final long OPEN_MS = 180;
    static final float W = 640, H_ART = 236, H_NO_ART = 214;

    private final Car car;
    private final Draw d = new Draw();
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float s = 1, ox, oy, ax0, ax1;
    private long openedAt;

    SongCard(Context ctx, Car car) {
        super(ctx);
        this.car = car;
        setVisibility(GONE);
    }

    /** The dashboard's scale and offset, so the card lines up with the header (design units). */
    void setScale(float s, float ox, float oy) { this.s = s; this.ox = ox; this.oy = oy; invalidate(); }

    /** Opens under the title, which spans x0..x1 in design units. */
    void show(float x0, float x1) {
        ax0 = x0; ax1 = x1; openedAt = System.currentTimeMillis();
        setVisibility(VISIBLE);
        invalidate();
        H6Dialog.dropIn(this);
    }

    void hide() { setVisibility(GONE); }

    boolean open() { return getVisibility() == VISIBLE; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) hide();
        return true;   // the card and the dim around it take the tap: it only closes the card
    }

    @Override protected void onDraw(Canvas c) {
        NowPlaying m = car.music;
        if (m == null || m.line() == null) { hide(); return; }
        float f = Math.min(1f, (System.currentTimeMillis() - openedAt) / (float) OPEN_MS);
        float e = 1 - (1 - f) * (1 - f);                        // ease out
        c.drawColor((Math.round(0x50 * e) << 24));              // dim behind, so the card reads
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        Bitmap art = m.art;
        float h = art != null ? H_ART : H_NO_ART;
        float cxT = (ax0 + ax1) / 2;
        float x = Math.max(Pal.CX0, Math.min(Pal.CX1 - W, ax0 - 30)), y = 74;
        // grows down from the title: scale from the pointer's tip
        c.scale(0.6f + 0.4f * e, 0.2f + 0.8f * e, cxT, y - 12);
        // the card with its pointer
        path.reset();
        path.addRoundRect(new RectF(x, y, x + W, y + h), 22, 22, Path.Direction.CW);
        float px = Math.max(x + 34, Math.min(x + W - 34, cxT));
        path.moveTo(px - 14, y + 1); path.lineTo(px, y - 13); path.lineTo(px + 14, y + 1); path.close();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Pal.CARD);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(Pal.AMB);
        c.drawPath(path, p);

        float ix = x + 26, top = y + 24;
        if (art != null) {
            float sz = h - 48;
            c.drawBitmap(art, new Rect(0, 0, art.getWidth(), art.getHeight()), new RectF(ix, top, ix + sz, top + sz), bmp);
            ix += sz + 24;
        }
        float tw = x + W - 26 - ix;
        // source and state
        String src = m.source == null ? "" : m.source.toUpperCase(Locale.US);
        d.text(c, ix, top + 14, src + (m.playing ? "  ·  PLAYING" : "  ·  PAUSED"), 13, m.playing ? Pal.AMB2 : Pal.DIM, Draw.MED, Draw.L, 2.5f);
        // full size; long names pan through (2026-12-19)
        String ar = m.artist, al = m.album;
        boolean pan = false;
        c.save();
        c.clipRect(ix, top, ix + tw, top + 140);
        if (m.title != null) pan |= d.marquee(c, "card.title", ix, top + 58, m.title, 34, tw, Pal.TEXT, Draw.COND);
        if (ar != null && !ar.isEmpty()) pan |= d.marquee(c, "card.artist", ix, top + 94, ar, 22, tw, Pal.TEXT, Draw.MED);
        if (al != null && !al.isEmpty() && !al.equals(m.title)) pan |= d.marquee(c, "card.album", ix, top + 124, al, 17, tw, Pal.DIM, Draw.MED);
        c.restore();
        if (pan) postInvalidateDelayed(50);
        // how far in
        long dur = m.durMs, pos = m.positionNow();
        float by = y + h - 40;
        if (dur > 0 && pos >= 0) {
            d.rect(c, ix, by, tw, 6, 3, Pal.TRACK);
            d.rect(c, ix, by, tw * Math.min(1f, pos / (float) dur), 6, 3, Pal.AMB);
            d.text(c, ix, by + 26, time(pos), 14, Pal.DIM, Draw.MED, Draw.L);
            d.text(c, ix + tw, by + 26, time(dur), 14, Pal.DIM, Draw.MED, Draw.R);
        }
        c.restore();
        postInvalidateDelayed(f < 1 ? 16 : 500);
    }

    static String time(long ms) {
        long sec = ms / 1000;
        return sec / 60 + ":" + String.format(Locale.US, "%02d", sec % 60);
    }
}
