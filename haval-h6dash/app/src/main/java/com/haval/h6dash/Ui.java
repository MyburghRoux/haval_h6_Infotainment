package com.haval.h6dash;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small helpers for the view-based pages. Sizes are design units multiplied by s. */
final class Ui {
    final Context ctx;
    final float s;
    /** The palette this was made with; a page built with an older one rebuilds. */
    final int gen;
    Ui(Context ctx, float s) { this.ctx = ctx; this.s = s; this.gen = Pal.gen; }
    /** True when a page built with this can be reused for u (same scale and palette). */
    boolean same(Ui u) { return u != null && u.s == s && u.gen == gen; }

    int px(float design) { return Math.round(design * s); }

    GradientDrawable box(int fill, int stroke, float radius, float sw) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius * s);
        if (stroke != 0) g.setStroke(Math.max(1, Math.round(sw * s)), stroke);
        return g;
    }

    TextView text(String t, float size, int color, Typeface tf) {
        TextView v = new TextView(ctx);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, Draw.legible(size) * s);   // the same type scale as the canvas pages
        v.setTextColor(color);
        v.setTypeface(tf);
        v.setIncludeFontPadding(false);
        return v;
    }

    TextView caps(String t) {
        TextView v = text(t, 14, Pal.DIM, Draw.MED);
        v.setLetterSpacing(2.5f / 14f);
        return v;
    }

    TextView button(String t, boolean primary) {
        TextView v = text(t, 17, primary ? Pal.AMB2 : Pal.TEXT, Draw.MED);
        v.setGravity(Gravity.CENTER);
        v.setPadding(px(24), px(16), px(24), px(16));
        v.setMinHeight(px(56));   // docs/UX.md
        v.setBackground(primary ? box(Pal.AMB_FILL, Pal.AMB, 28, 1.5f) : box(Pal.CARD2, Pal.EDGE, 28, 1));
        v.setClickable(true);
        return v;
    }

    /** Restyle a button() as lit (primary) or not. */
    void lit(TextView v, boolean primary) {
        v.setTextColor(primary ? Pal.AMB2 : Pal.TEXT);
        v.setBackground(primary ? box(Pal.AMB_FILL, Pal.AMB, 16, 1.5f) : box(Pal.CARD2, Pal.EDGE, 16, 1));
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout col() {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout card(String title) {
        LinearLayout l = col();
        l.setBackground(box(Pal.CARD, Pal.EDGE, 24, 1));
        l.setPadding(px(24), px(22), px(24), px(18));
        if (title != null) l.addView(caps(title));
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
    }
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    View gap(float w, float h) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(px(w), px(h)));
        return v;
    }

    View hair() {
        View v = new View(ctx);
        v.setBackgroundColor(Pal.EDGE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, Math.max(1, px(1)));
        v.setLayoutParams(p);
        return v;
    }
}
