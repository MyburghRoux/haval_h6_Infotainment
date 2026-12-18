package com.haval.h6dash;

import android.content.Context;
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

/** "Logbook": every drive (business / private) with totals and the CSV export. Fuel costs are on Fuel. */
final class LogPage extends Page {
    private final Context ctx;
    private final Car car;
    private Ui ui;
    private View root;
    private ListView lv;
    private final List<Logbook.Drive> shown = new ArrayList<Logbook.Drive>();
    private Adapter adapter;
    private TextView tExport, tEmpty, tCount;
    private TextView[][] tiles;
    private long lastRefresh;

    LogPage(Context ctx, Car car) { super("Log"); this.ctx = ctx; this.car = car; }

    Logbook book() { return Logbook.get(ctx); }

    @Override boolean hasView() { return true; }

    @Override View view(Ui u) {
        if (root != null && ui != null && ui.same(u)) return root;
        ui = u;
        lv = new ListView(ctx);
        lv.setDivider(new android.graphics.drawable.ColorDrawable(Pal.EDGE));
        lv.setDividerHeight(Math.max(1, ui.px(1)));
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0));
        // one card holding the table, as on the concept boards (2026-12-18)
        lv.setBackground(ui.box(Pal.CARD, Pal.EDGE, 24, 1));
        lv.setPadding(ui.px(24), ui.px(4), ui.px(24), ui.px(12));
        lv.setClipToPadding(false);
        LinearLayout head = ui.col();
        head.setPadding(0, ui.px(18), 0, 0);
        LinearLayout tr = ui.row();
        tr.addView(ui.caps("DRIVES"), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        tCount = ui.text("", 14, Pal.DIM, Draw.MED);
        tr.addView(tCount);
        head.addView(tr);
        tEmpty = ui.text("", 15, Pal.FAINT, Draw.MED);
        tEmpty.setPadding(0, ui.px(10), 0, 0);
        head.addView(tEmpty);
        LinearLayout heads = ui.row();
        heads.setPadding(ui.px(12), ui.px(18), ui.px(12), ui.px(10));
        heads.addView(ui.caps("WHEN"), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        for (int k = 0; k < COLS.length; k++) {
            TextView t = ui.caps(COLS[k]);
            t.setGravity(Gravity.END);
            heads.addView(t, new LinearLayout.LayoutParams(ui.px(COL_W[k]), Ui.WRAP));
        }
        TextView tg = ui.caps("TAG");
        tg.setGravity(Gravity.END);
        heads.addView(tg, new LinearLayout.LayoutParams(ui.px(150), Ui.WRAP));
        head.addView(heads);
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
        row.addView(side, new LinearLayout.LayoutParams(ui.px(560), Ui.MATCH));
        root = row;
        refresh();
        return row;
    }

    static final String[] COLS = {"KM", "TIME", "L/100", "COST", "TOP"};
    static final float[] COL_W = {110, 110, 110, 130, 120};

    private View side() {
        LinearLayout box = ui.card("TOTALS");
        tiles = new TextView[3][3];
        String[] names = {"THIS WEEK", "THIS MONTH", "30 DAYS"};
        for (int k = 0; k < 3; k++) {
            LinearLayout t = ui.col();
            t.setBackground(ui.box(Pal.CARD2, 0, 16, 0));
            t.setPadding(ui.px(18), ui.px(14), ui.px(18), ui.px(14));
            LinearLayout top = ui.row();
            top.addView(ui.caps(names[k]), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            tiles[k][2] = ui.text("", 15, Pal.SILVER, Draw.MED);
            top.addView(tiles[k][2]);
            t.addView(top);
            LinearLayout big = ui.row();
            big.setGravity(Gravity.BOTTOM);
            big.setPadding(0, ui.px(8), 0, 0);
            tiles[k][0] = ui.text("", 40, Pal.TEXT, Draw.COND);
            big.addView(tiles[k][0]);
            TextView km = ui.text(" km", 17, Pal.SILVER, Draw.MED);
            km.setPadding(0, 0, 0, ui.px(5));
            big.addView(km);
            t.addView(big);
            tiles[k][1] = ui.text("", 15, Pal.DIM, Draw.MED);
            tiles[k][1].setPadding(0, ui.px(6), 0, 0);
            t.addView(tiles[k][1]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
            lp.topMargin = ui.px(k == 0 ? 14 : 10);
            box.addView(t, lp);
        }
        TextView hint = ui.text("Fuel price, costs and fill-ups are on Trips › Fuel.", 13, Pal.FAINT, Draw.MED);
        hint.setPadding(0, ui.px(12), 0, 0);
        box.addView(hint);

        TextView ex = ui.button("Export logbook (CSV)", false);
        ex.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            try { tExport.setText("Saved " + book().export().getName() + " (tools/car.sh pull copies it)"); }
            catch (Throwable t) { tExport.setText("Not saved: " + t.getMessage()); }
        }});
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        ep.topMargin = ui.px(14);
        box.addView(ex, ep);
        tExport = ui.text("", 14, Pal.FAINT, Draw.REG);
        tExport.setPadding(0, ui.px(8), 0, 0);
        box.addView(tExport);
        return box;
    }

    private TextView small(String t) {
        TextView b = ui.text(t, 15, Pal.TEXT, Draw.MED);
        b.setGravity(Gravity.CENTER);
        b.setPadding(ui.px(14), ui.px(9), ui.px(14), ui.px(9));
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
        if (tiles == null) return;
        Logbook b = book();
        long now = System.currentTimeMillis();
        List<Logbook.Drive> all = car.demo ? demoDrives(now) : b.drivesNewestFirst();
        Logbook.Sum[] sums = car.demo ? demoSums(all, now) : new Logbook.Sum[]{
                b.since(Logbook.startOfWeek(now)), b.since(Logbook.startOfMonth(now)), b.since(now - 30L * 24 * 3600 * 1000)};
        for (int k = 0; k < 3; k++) {
            Logbook.Sum m = sums[k];
            tiles[k][0].setText(m.drives == 0 ? "—" : String.valueOf(Math.round(m.km)));
            tiles[k][0].setTextColor(m.drives == 0 ? Pal.FAINT : Pal.TEXT);
            tiles[k][2].setText(m.costKnown && m.cost > 0 ? money(m.cost) : "");
            tiles[k][1].setText(m.drives == 0 ? "no drives" : String.format(Locale.US, "%d drive%s · %.1f L%s", m.drives, m.drives == 1 ? "" : "s", m.litres,
                    m.km >= 5 && m.litres >= 0.3 ? String.format(Locale.US, " · %.1f L/100", m.litres / m.km * 100) : ""));
        }
        shown.clear();
        shown.addAll(all);
        tEmpty.setText(shown.isEmpty() ? "Drives appear here by themselves, from engine on to engine off, even with H6 Dash closed." : "");
        tEmpty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        tCount.setText(shown.isEmpty() ? "" : shown.size() + " drives · tap a tag to change it" + (car.demo ? " · demo" : ""));
        adapter.notifyDataSetChanged();
        lastRefresh = now;
    }

    /** Made-up drives for demo mode (not saved). */
    private List<Logbook.Drive> demo;
    private List<Logbook.Drive> demoDrives(long now) {
        if (demo != null) return demo;
        demo = new ArrayList<Logbook.Drive>();
        double[][] v = {{23.4, 31, 2.1, 118}, {8.2, 17, 0.9, 72}, {41.0, 38, 3.4, 124}, {6.1, 12, 0.8, 64}, {112.6, 84, 9.8, 131}, {14.8, 22, 1.5, 96},
                {3.2, 9, 0.5, 58}, {27.5, 33, 2.6, 110}, {18.3, 26, 1.8, 102}};
        long t = now - 2 * 3600000L;
        for (int k = 0; k < v.length; k++) {
            Logbook.Drive d = new Logbook.Drive();
            d.end = t; d.start = t - (long) v[k][1] * 60000; d.km = v[k][0]; d.litres = v[k][2]; d.maxKmh = v[k][3];
            d.price = 22.85; d.business = k % 3 == 0;
            demo.add(d);
            t -= (k % 2 == 0 ? 9 : 20) * 3600000L;
        }
        return demo;
    }

    private static Logbook.Sum[] demoSums(List<Logbook.Drive> all, long now) {
        long[] from = {Logbook.startOfWeek(now), Logbook.startOfMonth(now), now - 30L * 24 * 3600 * 1000};
        Logbook.Sum[] out = new Logbook.Sum[3];
        for (int k = 0; k < 3; k++) {
            Logbook.Sum m = new Logbook.Sum();
            for (Logbook.Drive d : all) if (d.start >= from[k]) { m.drives++; m.km += d.km; m.litres += d.litres; m.cost += d.cost(); }
            out[k] = m;
        }
        return out;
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
            r.setPadding(ui.px(12), ui.px(12), ui.px(12), ui.px(12));
            if (d.open) r.setBackground(ui.box(Pal.AMB_ROW, 0, 10, 0));
            LinearLayout names = ui.col();
            SimpleDateFormat day = new SimpleDateFormat("EEE d MMM", Locale.US), hm = new SimpleDateFormat("HH:mm", Locale.US);
            names.addView(ui.text(day.format(new Date(d.start)), 18, Pal.TEXT, Draw.MED));
            TextView when = ui.text(hm.format(new Date(d.start)) + "–" + hm.format(new Date(d.end)) + (d.open ? " · driving now" : ""), 14, d.open ? Pal.AMB2 : Pal.DIM, Draw.MED);
            when.setPadding(0, ui.px(4), 0, 0);
            names.addView(when);
            r.addView(names, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            double per = d.per100(), cost = d.cost();
            String[] vals = {String.format(Locale.US, "%.1f", d.km), d.minutes() + " min", Double.isNaN(per) ? "—" : String.format(Locale.US, "%.1f", per),
                    Double.isNaN(cost) ? "—" : money(cost), String.format(Locale.US, "%.0f", d.maxKmh)};
            for (int k = 0; k < vals.length; k++) {
                TextView t = ui.text(vals[k], k == 0 ? 24 : 19, "—".equals(vals[k]) ? Pal.FAINT : Pal.TEXT, k == 0 ? Draw.COND : Draw.MED);
                t.setGravity(Gravity.END);
                t.setSingleLine(true);
                r.addView(t, new LinearLayout.LayoutParams(ui.px(COL_W[k]), Ui.WRAP));
            }
            LinearLayout tw = ui.row();
            tw.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            final TextView tag = small(d.business ? "Business" : "Private");
            ui.lit(tag, d.business);
            tag.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                if (car.demo) d.business = !d.business; else book().tag(d, !d.business);
                tag.setText(d.business ? "Business" : "Private");
                ui.lit(tag, d.business);
            }});
            tw.addView(tag);
            r.addView(tw, new LinearLayout.LayoutParams(ui.px(150), Ui.WRAP));
            return r;
        }
    }
}
