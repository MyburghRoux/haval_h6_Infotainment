package com.haval.h6dash;

import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Reads and taps H6 Dash's own popups (H6Dialog: title, message, item rows in a scroll list, buttons). */
final class Dlg {
    private Dlg() {}

    /** The newest popup still on screen, or null. */
    static Dialog latest() {
        Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        return d != null && d.isShowing() ? d : null;
    }

    static View root(Dialog d) { return d.getWindow().getDecorView(); }

    /** The rows of a list popup, in order. */
    static List<TextView> items(Dialog d) {
        List<TextView> out = new ArrayList<TextView>();
        ScrollView sv = find(root(d), ScrollView.class);
        if (sv == null || sv.getChildCount() == 0) return out;
        ViewGroup list = (ViewGroup) sv.getChildAt(0);
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i) instanceof TextView) out.add((TextView) list.getChildAt(i));
        return out;
    }

    static int count(Dialog d) { return items(d).size(); }
    static void item(Dialog d, int i) { items(d).get(i).performClick(); }

    /** The first line: the title. */
    static String title(Dialog d) {
        TextView t = find(root(d), TextView.class);
        return t == null ? "" : String.valueOf(t.getText());
    }

    /** The buttons along the bottom, left to right (the positive one is last). */
    static List<TextView> buttons(Dialog d) {
        List<TextView> out = new ArrayList<TextView>();
        collect(root(d), out);
        return out;
    }

    static boolean positive(Dialog d) {
        List<TextView> b = buttons(d);
        if (b.isEmpty()) return false;
        b.get(b.size() - 1).performClick();
        return true;
    }

    private static void collect(View v, List<TextView> out) {
        if (v instanceof ScrollView) return;
        if (v instanceof TextView && v.hasOnClickListeners()) { out.add((TextView) v); return; }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collect(((ViewGroup) v).getChildAt(i), out);
    }

    private static <T extends View> T find(View v, Class<T> c) {
        if (c.isInstance(v)) return c.cast(v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            T t = find(((ViewGroup) v).getChildAt(i), c);
            if (t != null) return t;
        }
        return null;
    }
}
