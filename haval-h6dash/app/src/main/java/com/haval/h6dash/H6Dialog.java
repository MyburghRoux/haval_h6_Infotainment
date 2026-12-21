package com.haval.h6dash;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * H6 Dash's own popup, in the app's look (dark or cream card, red accent, Barlow, big touch targets)
 * instead of Android's stock dialog (user, 2026-12-17: "some popups show android style popups").
 * Builder takes the same calls as AlertDialog.Builder, so every popup switches with one line.
 */
final class H6Dialog {
    private H6Dialog() {}

    /** Popups fade up and grow in from 94 % instead of appearing at once (2026-12-18). */
    static void popIn(Dialog d) {
        if (!Draw.animate || d == null || d.getWindow() == null) return;
        try {
            android.view.View v = d.getWindow().getDecorView();
            v.setAlpha(0f); v.setScaleX(0.94f); v.setScaleY(0.94f);
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
        } catch (Throwable ignore) {}
    }

    /** A panel under the header (apps, now playing) drops in from the top: fade and a little growth. */
    static void dropIn(android.view.View v) {
        if (!Draw.animate) return;
        try {
            v.animate().cancel();
            v.setPivotX(v.getWidth() / 2f); v.setPivotY(0);
            v.setAlpha(0f); v.setScaleX(0.97f); v.setScaleY(0.97f); v.setTranslationY(-12);
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0).setDuration(180)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
        } catch (Throwable ignore) {}
    }

    /** A short message in the app's look (a rounded chip near the bottom), instead of Android's toast. */
    static void toast(Context ctx, String msg, boolean longer) {
        try {
            float s = ctx.getResources().getDisplayMetrics().widthPixels / Pal.W;
            Ui ui = new Ui(ctx, Math.max(0.5f, Math.min(2f, s)));
            TextView v = ui.text(msg, 20, Pal.TEXT, Draw.MED);
            v.setPadding(ui.px(28), ui.px(16), ui.px(28), ui.px(16));
            v.setBackground(ui.box(Pal.CARD, Pal.AMB, 22, 1.5f));
            android.widget.Toast t = new android.widget.Toast(ctx.getApplicationContext());
            t.setView(v);
            t.setDuration(longer ? android.widget.Toast.LENGTH_LONG : android.widget.Toast.LENGTH_SHORT);
            t.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, ui.px(130));
            t.show();
        } catch (Throwable ignore) {}
    }

    /**
     * H6 Dash's own number pad beside the fields (driver, 2026-12-21: "can't you use a built in H6 Dash
     * keyboard instead of the car's?"). The car's keyboard never opens: the fields take the pad's keys,
     * whichever one is tapped (the first to begin with). Returns the row to give setView().
     */
    static View withPad(Context ctx, View fields, final EditText... ins) {
        float sc = ctx.getResources().getDisplayMetrics().widthPixels / Pal.W;
        final Ui ui = new Ui(ctx, Math.max(0.5f, Math.min(2f, sc)));
        for (EditText e : ins) {
            e.setShowSoftInputOnFocus(false);
            e.setSelectAllOnFocus(true);
            e.setCursorVisible(true);
        }
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);
        row.addView(fields, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(ui.gap(24, 1));
        LinearLayout pad = ui.col();
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "⌫"};
        for (int r = 0; r < 4; r++) {
            LinearLayout line = ui.row();
            for (int k = 0; k < 3; k++) {
                final String key = keys[r * 3 + k];
                TextView b = ui.text(key, 30, Pal.TEXT, Draw.COND);
                b.setGravity(Gravity.CENTER);
                b.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
                b.setClickable(true);
                b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                    EditText e = ins[0];
                    for (EditText x : ins) if (x.hasFocus()) e = x;
                    android.text.Editable t = e.getText();
                    int a = Math.max(0, Math.min(e.getSelectionStart(), e.getSelectionEnd()));
                    int z = Math.max(0, Math.max(e.getSelectionStart(), e.getSelectionEnd()));
                    if (key.equals("⌫")) {
                        if (z > a) t.delete(a, z);
                        else if (a > 0) t.delete(a - 1, a);
                    } else {
                        if (key.equals(".") && t.toString().contains(".") && !t.subSequence(a, z).toString().contains(".")) return;
                        t.replace(a, z, key);
                    }
                }});
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.px(84), ui.px(62));
                if (k > 0) lp.leftMargin = ui.px(10);
                line.addView(b, lp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r > 0) lp.topMargin = ui.px(10);
            pad.addView(line, lp);
        }
        row.addView(pad);
        if (ins.length > 0) ins[0].requestFocus();
        return row;
    }

    static final class Builder {
        private final Context ctx;
        private final Ui ui;
        private String title, message;
        private String[] items;
        private int checked = -2;   // -2: plain list; >= -1: single choice with that one ticked
        private DialogInterface.OnClickListener itemL, posL, negL;
        private String pos, neg;
        private View view;
        private boolean cancelable = true;

        Builder(Context ctx) { this(ctx, 0); }
        Builder(Context ctx, int ignoredTheme) {
            this.ctx = ctx;
            float s = ctx.getResources().getDisplayMetrics().widthPixels / Pal.W;
            ui = new Ui(ctx, Math.max(0.5f, Math.min(2f, s)));
        }

        Builder setTitle(CharSequence t) { title = t == null ? null : t.toString(); return this; }
        Builder setMessage(CharSequence m) { message = m == null ? null : m.toString(); return this; }
        Builder setItems(String[] it, DialogInterface.OnClickListener l) { items = it; itemL = l; checked = -2; return this; }
        Builder setItems(CharSequence[] it, DialogInterface.OnClickListener l) { return setItems(str(it), l); }
        Builder setSingleChoiceItems(String[] it, int sel, DialogInterface.OnClickListener l) { items = it; itemL = l; checked = sel; return this; }
        Builder setSingleChoiceItems(CharSequence[] it, int sel, DialogInterface.OnClickListener l) { return setSingleChoiceItems(str(it), sel, l); }
        Builder setView(View v) { view = v; return this; }
        Builder setPositiveButton(CharSequence t, DialogInterface.OnClickListener l) { pos = t.toString(); posL = l; return this; }
        Builder setNegativeButton(CharSequence t, DialogInterface.OnClickListener l) { neg = t.toString(); negL = l; return this; }
        Builder setCancelable(boolean c) { cancelable = c; return this; }

        private static String[] str(CharSequence[] a) {
            String[] s = new String[a.length];
            for (int i = 0; i < a.length; i++) s[i] = a[i].toString();
            return s;
        }

        Dialog create() {
            final Dialog d = new Dialog(ctx);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            d.setCancelable(cancelable);
            LinearLayout card = ui.col();
            card.setBackground(ui.box(Pal.CARD, Pal.AMB, 26, 1.5f));
            card.setPadding(ui.px(34), ui.px(30), ui.px(34), ui.px(26));

            if (title != null) {
                TextView t = ui.text(title, 28, Pal.TEXT, Draw.COND_B);
                t.setLineSpacing(0, 1.1f);
                card.addView(t);
                card.addView(ui.gap(1, 16));
            }
            if (message != null) {
                TextView m = ui.text(message, 20, Pal.SILVER, Draw.MED);
                m.setLineSpacing(0, 1.35f);
                card.addView(m);
                card.addView(ui.gap(1, 18));
            }
            if (view != null) {
                styleInputs(view);
                if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
                card.addView(view, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
                card.addView(ui.gap(1, 20));
            }
            if (items != null) {
                LinearLayout list = ui.col();
                final List<TextView> rows = new ArrayList<TextView>();
                for (int i = 0; i < items.length; i++) {
                    final int which = i;
                    boolean on = checked >= 0 && i == checked;
                    TextView r = ui.text(items[i], 21, on ? Pal.AMB2 : Pal.TEXT, Draw.MED);
                    r.setGravity(Gravity.CENTER_VERTICAL);
                    r.setMinHeight(ui.px(64));
                    r.setPadding(ui.px(22), ui.px(14), ui.px(22), ui.px(14));
                    r.setBackground(on ? ui.box(Pal.AMB_FILL, Pal.AMB, 16, 1.5f) : ui.box(Pal.CARD2, 0, 16, 0));
                    r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (itemL != null) itemL.onClick(d, which);
                        d.dismiss();
                    }});
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
                    lp.bottomMargin = ui.px(10);
                    list.addView(r, lp);
                    rows.add(r);
                }
                final ScrollView sv = new ScrollView(ctx);
                sv.addView(list);
                final int maxH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.55f);
                card.addView(sv, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
                sv.post(new Runnable() { public void run() {
                    if (sv.getHeight() > maxH) sv.setLayoutParams(new LinearLayout.LayoutParams(Ui.MATCH, maxH));
                }});
                card.addView(ui.gap(1, 10));
            }
            if (pos != null || neg != null) {
                LinearLayout btns = ui.row();
                btns.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                if (neg != null) btns.addView(button(d, neg, false, negL, DialogInterface.BUTTON_NEGATIVE));
                if (neg != null && pos != null) btns.addView(ui.gap(14, 1));
                if (pos != null) btns.addView(button(d, pos, true, posL, DialogInterface.BUTTON_POSITIVE));
                card.addView(btns, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
            }
            d.setContentView(card);
            Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setLayout(Math.min(ui.px(820), Math.round(ctx.getResources().getDisplayMetrics().widthPixels * 0.8f)), ViewGroup.LayoutParams.WRAP_CONTENT);
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                w.setDimAmount(0.55f);
            }
            return d;
        }

        private TextView button(final Dialog d, String label, boolean primary, final DialogInterface.OnClickListener l, final int which) {
            TextView b = ui.button(label, primary);
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(20));
            b.setMinWidth(ui.px(160));
            b.setMinHeight(ui.px(60));
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                if (l != null) l.onClick(d, which);
                d.dismiss();
            }});
            return b;
        }

        private void styleInputs(View v) {
            if (v instanceof EditText) { styleInput((EditText) v); return; }
            if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) styleInputs(((ViewGroup) v).getChildAt(i));
        }

        private void styleInput(EditText e) {
            e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(30));
            e.setTypeface(Draw.COND);
            e.setTextColor(Pal.TEXT);
            e.setHintTextColor(Pal.FAINT);
            e.setPadding(ui.px(20), ui.px(14), ui.px(20), ui.px(14));
            e.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
        }

        Dialog show() {
            Dialog d = create();
            d.show();
            popIn(d);
            return d;
        }
    }
}
