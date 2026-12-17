package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** "Log": every drive (logbook, business/private) and fuel costs (2026-12-17). */
final class LogPage extends Page {
    private final Context ctx;
    private final Car car;
    private Ui ui;
    private View root;
    private ListView lv;
    private final List<Logbook.Drive> shown = new ArrayList<Logbook.Drive>();
    private Adapter adapter;
    private TextView tPrice, tWeek, tMonth, t30, tRefuels, tExport, tEmpty;
    private Chart chart;
    private long lastRefresh;

    LogPage(Context ctx, Car car) { super("Log"); this.ctx = ctx; this.car = car; }

    Logbook book() { return Logbook.get(ctx); }

    @Override boolean hasView() { return true; }

    @Override View view(Ui u) {
        if (root != null && ui != null && ui.same(u)) return root;
        ui = u;
        lv = new ListView(ctx);
        lv.setDivider(null);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0));
        LinearLayout head = ui.col();
        head.addView(ui.caps("DRIVES"));
        tEmpty = ui.text("", 15, Pal.FAINT, Draw.MED);
        tEmpty.setPadding(0, ui.px(8), 0, ui.px(8));
        head.addView(tEmpty);
        head.setPadding(ui.px(8), 0, 0, ui.px(6));
        lv.addHeaderView(head, null, false);
        adapter = new Adapter();
        lv.setAdapter(adapter);
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);
        row.addView(lv, new LinearLayout.LayoutParams(0, Ui.MATCH, 1f));
        row.addView(ui.gap(16, 1));
        android.widget.ScrollView side = new android.widget.ScrollView(ctx);
        side.setVerticalScrollBarEnabled(false);
        side.addView(side(), new android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        row.addView(side, new LinearLayout.LayoutParams(ui.px(640), Ui.MATCH));
        root = row;
        refresh();
        return row;
    }

    private View side() {
        LinearLayout box = ui.card("FUEL COSTS");
        LinearLayout pr = ui.row();
        pr.setPadding(0, ui.px(14), 0, 0);
        tPrice = ui.text("", 22, Pal.TEXT, Draw.MED);
        pr.addView(tPrice, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        double[] steps = {-1, -0.1, 0.1, 1};
        String[] labs = {"−1", "−0.10", "+0.10", "+1"};
        for (int i = 0; i < 4; i++) {
            final double st = steps[i];
            TextView b = small(labs[i]);
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                double p = book().price();
                if (p <= 0) p = 22;   // a sensible start for petrol in South Africa, late 2026
                book().setPrice(Math.round((p + st) * 100) / 100.0);
                refresh();
            }});
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
            lp.leftMargin = ui.px(8);
            pr.addView(b, lp);
        }
        box.addView(pr);
        TextView hint = ui.text("Price per litre at your last fill-up. Each drive keeps the price it was driven at.", 13, Pal.FAINT, Draw.REG);
        hint.setPadding(0, ui.px(6), 0, ui.px(12));
        box.addView(hint);
        tWeek = line(box); tMonth = line(box); t30 = line(box);
        box.addView(ui.gap(1, 12));
        box.addView(ui.caps("L/100 KM, LAST 20 DRIVES"));
        chart = new Chart(ctx);
        box.addView(chart, new LinearLayout.LayoutParams(Ui.MATCH, ui.px(140)));
        box.addView(ui.gap(1, 12));
        box.addView(ui.caps("FILL-UPS"));
        tRefuels = ui.text("", 15, Pal.DIM, Draw.REG);
        tRefuels.setPadding(0, ui.px(8), 0, 0);
        tRefuels.setLineSpacing(0, 1.2f);
        box.addView(tRefuels);
        TextView ex = ui.button("Export logbook (CSV)", false);
        ex.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try { tExport.setText("Saved " + book().export().getName() + " (tools/car.sh pull copies it)"); }
            catch (Throwable t) { tExport.setText("Not saved: " + t.getMessage()); }
        }});
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        ep.topMargin = ui.px(16);
        box.addView(ex, ep);
        tExport = ui.text("", 14, Pal.FAINT, Draw.REG);
        tExport.setPadding(0, ui.px(8), 0, 0);
        box.addView(tExport);
        return box;
    }

    private TextView line(LinearLayout box) {
        TextView t = ui.text("", 16, Pal.TEXT, Draw.REG);
        t.setPadding(0, ui.px(8), 0, 0);
        box.addView(t);
        return t;
    }

    private TextView small(String t) {
        TextView b = ui.text(t, 15, Pal.TEXT, Draw.MED);
        b.setGravity(Gravity.CENTER);
        b.setPadding(ui.px(14), ui.px(9), ui.px(14), ui.px(9));
        b.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
        b.setClickable(true);
        return b;
    }

    static String money(double v) { return Double.isNaN(v) ? "—" : String.format(Locale.US, "R%.2f", v); }

    static String sumText(String what, Logbook.Sum s) {
        if (s.drives == 0) return what + ": no drives";
        String per = s.km >= 5 && s.litres >= 0.3 ? String.format(Locale.US, " · %.1f L/100", s.litres / s.km * 100) : "";
        String cost = s.costKnown && s.cost > 0 ? " · " + money(s.cost) + String.format(Locale.US, " (R%.2f/km)", s.cost / Math.max(0.1, s.km)) : s.litres > 0.05 ? " · set the price" : "";
        return String.format(Locale.US, "%s: %d drive%s, %.0f km, %.1f L", what, s.drives, s.drives == 1 ? "" : "s", s.km, s.litres) + per + cost;
    }

    void refresh() {
        if (tPrice == null) return;
        Logbook b = book();
        long now = System.currentTimeMillis();
        double p = b.price();
        tPrice.setText(p > 0 ? String.format(Locale.US, "R%.2f per litre", p) : "Price not set");
        tWeek.setText(sumText("This week", b.since(Logbook.startOfWeek(now))));
        tMonth.setText(sumText("This month", b.since(Logbook.startOfMonth(now))));
        t30.setText(sumText("Last 30 days", b.since(now - 30L * 24 * 3600 * 1000)));
        StringBuilder r = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM HH:mm", Locale.US);
        synchronized (b) {
            for (int i = b.refuels.size() - 1, n = 0; i >= 0 && n < 5; i--, n++) {
                Logbook.Refuel x = b.refuels.get(i);
                r.append(f.format(new Date(x.at))).append(String.format(Locale.US, "  ·  %.1f L", x.litres));
                if (x.price > 0) r.append("  ·  ").append(money(x.cost()));
                r.append('\n');
            }
        }
        tRefuels.setText(r.length() == 0 ? "None seen yet (a rise of 3 L or more while parked)" : r.toString().trim());
        shown.clear();
        shown.addAll(b.drivesNewestFirst());
        tEmpty.setText(shown.isEmpty() ? "Drives appear here by themselves, from engine on to engine off, even with H6 Dash closed." : "Tap Private / Business to tag a drive.");
        adapter.notifyDataSetChanged();
        chart.invalidate();
        lastRefresh = now;
    }

    @Override void onShow() { refresh(); }
    @Override void onData() { if (System.currentTimeMillis() - lastRefresh > 5000 && root != null && root.isShown()) refresh(); }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }
        @Override public boolean isEnabled(int i) { return false; }
        public View getView(int i, View cv, ViewGroup parent) {
            final Logbook.Drive d = shown.get(i);
            LinearLayout r = ui.row();
            r.setPadding(ui.px(20), ui.px(12), ui.px(20), ui.px(12));
            r.setBackground(ui.box(i % 2 == 0 ? Pal.CARD : Pal.CARD_ALT, 0, 12, 0));
            LinearLayout names = ui.col();
            SimpleDateFormat day = new SimpleDateFormat("EEE d MMM  HH:mm", Locale.US), hm = new SimpleDateFormat("HH:mm", Locale.US);
            names.addView(ui.text(day.format(new Date(d.start)) + "–" + hm.format(new Date(d.end)) + (d.open ? "  (driving)" : ""), 17, Pal.TEXT, Draw.MED));
            String per = Double.isNaN(d.per100()) ? "" : String.format(Locale.US, "  ·  %.1f L/100", d.per100());
            TextView sub = ui.text(String.format(Locale.US, "%.1f km  ·  %d min  ·  %.2f L%s  ·  %s  ·  top %.0f km/h",
                    d.km, d.minutes(), d.litres, per, money(d.cost()), d.maxKmh), 14, Pal.DIM, Draw.REG);
            sub.setPadding(0, ui.px(4), 0, 0);
            names.addView(sub);
            r.addView(names, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            final TextView tag = ui.button(d.business ? "Business" : "Private", d.business);
            tag.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                book().tag(d, !d.business);
                tag.setText(d.business ? "Business" : "Private");
                ui.lit(tag, d.business);
            }});
            r.addView(tag);
            LinearLayout wrap = ui.col();
            wrap.setPadding(0, 0, 0, ui.px(6));
            wrap.addView(r);
            return wrap;
        }
    }

    /** Bars of L/100 km for the last 20 drives of 5 km or more, oldest on the left. */
    private final class Chart extends View {
        private final Draw d = new Draw();
        Chart(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float s = ui.s, w = getWidth() / s, h = getHeight() / s;
            c.save();
            c.scale(s, s);
            List<Double> v = new ArrayList<Double>();
            synchronized (book()) {
                for (Logbook.Drive x : book().drives) if (!Double.isNaN(x.per100())) v.add(x.per100());
            }
            if (v.size() > 20) v = v.subList(v.size() - 20, v.size());
            if (v.isEmpty()) {
                d.text(c, 0, h / 2, "Fills in after drives of 5 km or more", 14, Pal.FAINT, Draw.MED, Draw.L);
            } else {
                double max = 0, sum = 0;
                for (double x : v) { max = Math.max(max, x); sum += x; }
                max = Math.max(max, 12);
                float bw = w / 20f;
                for (int i = 0; i < v.size(); i++) {
                    float bh = (float) (v.get(i) / max * (h - 30));
                    d.rect(c, i * bw + 3, h - 8 - bh, bw - 6, bh, 4, i == v.size() - 1 ? Pal.AMB : Pal.AMB_LO);
                }
                d.text(c, w, 14, String.format(Locale.US, "average %.1f", sum / v.size()), 13, Pal.DIM, Draw.MED, Draw.R);
            }
            c.restore();
        }
    }
}
