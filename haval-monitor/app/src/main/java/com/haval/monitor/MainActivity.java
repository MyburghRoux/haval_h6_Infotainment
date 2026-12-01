package com.haval.monitor;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Haval H6 native vehicle monitor — reads REAL CarProperty data (no simulation,
 * no WebView). Three tabs:
 *   LIVE  — curated telemetry, polled live
 *   ALL   — every property on the bus, searchable, with live values
 *   INFO  — identity + diagnostics
 */
public class MainActivity extends Activity {

    // palette
    static final int BG = 0xFF0C0507, CARD = 0xFF170A0E, CARD2 = 0xFF1E0E13;
    static final int LINE = 0xFF3A1C24, GARNET = 0xFFE23C5B, ROSE = 0xFFFF7D94;
    static final int TEXT = 0xFFF6EDEE, DIM = 0xFF9A8A8E, GREEN = 0xFF35C08A;

    // curated live props: {id, "label", "unit"}
    static final Object[][] LIVE = {
            {291504647, "Vehicle speed", "m/s"},
            {291504901, "Engine RPM", "rpm"},
            {291504897, "Coolant temp", "°C"},
            {291504900, "Oil temp", "°C"},
            {291505923, "Outside temp", "°C"},
            {291504903, "Fuel level", ""},
            {291504904, "Range remaining", "m"},
            {291504644, "Odometer", "km"},
            {289408000, "Gear selection", ""},
            {289408001, "Current gear", ""},
            {289408009, "Ignition state", ""},
            {287310850, "Parking brake", ""},
            {287310855, "Night mode", ""},
            {358614273, "HVAC temp (current)", "°C"},
            {358614274, "HVAC temp (set)", "°C"},
            {356517135, "HVAC fan speed", ""},
    };

    private CarBridge bridge;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private List<CarBridge.Prop> props = new ArrayList<>();

    private TextView status;
    private ScrollView scroll;
    private LinearLayout body;
    private Button tabLive, tabAll, tabInfo;
    private int tab = 0; // 0 live, 1 all, 2 info

    private final List<int[]> liveReads = new ArrayList<>();      // {id, area}
    private final List<TextView> liveVals = new ArrayList<>();
    private final List<AllRow> allRows = new ArrayList<>();
    private EditText filter;

    private final Runnable poller = new Runnable() {
        public void run() {
            if (tab == 0) updateLive();
            ui.postDelayed(this, 800);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        bridge = new CarBridge(getApplicationContext());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // header
        LinearLayout header = row();
        header.setPadding(dp(18), dp(14), dp(18), dp(8));
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("HAVAL");
        title.setTextColor(TEXT); title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.25f);
        TextView sub = new TextView(this);
        sub.setText("  vehicle monitor");
        sub.setTextColor(GARNET); sub.setTextSize(15);
        status = new TextView(this);
        status.setText("connecting…");
        status.setTextColor(DIM); status.setTextSize(12);
        status.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams grow = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        status.setLayoutParams(grow);
        status.setGravity(Gravity.END);
        header.addView(title); header.addView(sub); header.addView(status);
        root.addView(header);

        // tabs
        LinearLayout tabs = row();
        tabs.setPadding(dp(14), 0, dp(14), dp(8));
        tabLive = tab("LIVE", 0); tabAll = tab("ALL PROPS", 1); tabInfo = tab("INFO", 2);
        tabs.addView(tabLive); tabs.addView(tabAll); tabs.addView(tabInfo);
        root.addView(tabs);

        // content
        scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(4), dp(14), dp(20));
        scroll.addView(body);
        root.addView(scroll);

        setContentView(root);
        selectTab(0);

        // connect off the UI thread
        new Thread(new Runnable() { public void run() {
            final String st = bridge.connect();
            final List<CarBridge.Prop> list = bridge.listProps();
            ui.post(new Runnable() { public void run() {
                props = list;
                status.setText(st + " · " + list.size() + " props");
                status.setTextColor(bridge.isConnected() ? GREEN : GARNET);
                buildCurrentTab();
            }});
        }}).start();

        ui.postDelayed(poller, 800);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacks(poller);
    }

    // ---- tabs ----
    private Button tab(String label, final int idx) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(true);
        btn.setTextSize(13);
        btn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { selectTab(idx); }
        });
        return btn;
    }

    private void selectTab(int t) {
        tab = t;
        styleTab(tabLive, t == 0);
        styleTab(tabAll, t == 1);
        styleTab(tabInfo, t == 2);
        buildCurrentTab();
    }

    private void styleTab(Button b, boolean on) {
        b.setBackgroundColor(on ? CARD2 : BG);
        b.setTextColor(on ? ROSE : DIM);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void buildCurrentTab() {
        body.removeAllViews();
        liveReads.clear(); liveVals.clear(); allRows.clear();
        if (tab == 0) buildLive();
        else if (tab == 1) buildAll();
        else buildInfo();
        scroll.scrollTo(0, 0);
    }

    // ---- LIVE ----
    private void buildLive() {
        if (!bridge.isConnected()) { body.addView(note("Car service not connected yet…")); return; }
        java.util.Set<Integer> have = new java.util.HashSet<>();
        for (CarBridge.Prop p : props) have.add(p.id);
        boolean any = false;
        for (Object[] row : LIVE) {
            int id = (Integer) row[0];
            if (!have.contains(id)) continue;
            any = true;
            int area = areaOf(id);
            body.addView(liveCard((String) row[1], (String) row[2], id, area));
            liveReads.add(new int[]{id, area});
        }
        if (!any) body.addView(note("None of the curated telemetry props are present on this bus. See ALL PROPS."));
        updateLive();
    }

    private View liveCard(String label, String unit, int id, int area) {
        LinearLayout card = card();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView l = new TextView(this);
        l.setText(label); l.setTextColor(TEXT); l.setTextSize(16);
        TextView meta = new TextView(this);
        meta.setText(CarBridge.nameFor(id) + "  ·  area " + area);
        meta.setTextColor(DIM); meta.setTextSize(11); meta.setTypeface(Typeface.MONOSPACE);
        left.addView(l); left.addView(meta);

        TextView val = new TextView(this);
        val.setText("…"); val.setTextColor(ROSE); val.setTextSize(26);
        val.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        val.setGravity(Gravity.END);
        TextView u = new TextView(this);
        u.setText(" " + unit); u.setTextColor(DIM); u.setTextSize(13);

        card.addView(left); card.addView(val); card.addView(u);
        liveVals.add(val);
        return card;
    }

    private void updateLive() {
        for (int i = 0; i < liveReads.size() && i < liveVals.size(); i++) {
            int[] r = liveReads.get(i);
            String v = bridge.read(r[0], r[1]);
            TextView tv = liveVals.get(i);
            tv.setText(v);
            tv.setTextColor(v.startsWith("ERR") || v.equals("null") ? DIM : ROSE);
        }
    }

    private int areaOf(int id) {
        for (CarBridge.Prop p : props) if (p.id == id) return p.firstArea();
        return 0;
    }

    // ---- ALL PROPS ----
    private void buildAll() {
        if (!bridge.isConnected()) { body.addView(note("Car service not connected yet…")); return; }

        LinearLayout bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        filter = new EditText(this);
        filter.setHint("filter by name or id…");
        filter.setTextColor(TEXT); filter.setHintTextColor(DIM); filter.setTextSize(14);
        filter.setSingleLine(true);
        filter.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        filter.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(s.toString()); }
            public void afterTextChanged(Editable s) {}
        });
        Button refresh = new Button(this);
        refresh.setText("REFRESH"); refresh.setTextSize(12);
        refresh.setTextColor(ROSE); refresh.setBackgroundColor(CARD2);
        refresh.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { refreshAll(); }
        });
        bar.addView(filter); bar.addView(refresh);
        body.addView(bar);

        TextView count = new TextView(this);
        count.setText(props.size() + " properties");
        count.setTextColor(DIM); count.setTextSize(12); count.setPadding(dp(4), dp(6), 0, dp(8));
        body.addView(count);

        for (CarBridge.Prop p : props) {
            AllRow r = new AllRow(p);
            allRows.add(r);
            body.addView(r.view);
        }
        refreshAll();
    }

    private void applyFilter(String q) {
        String s = q.trim().toLowerCase();
        for (AllRow r : allRows) {
            boolean show = s.isEmpty()
                    || r.p.name.toLowerCase().contains(s)
                    || Integer.toString(r.p.id).contains(s)
                    || Integer.toHexString(r.p.id).contains(s)
                    || r.p.type.toLowerCase().contains(s);
            r.view.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    private void refreshAll() {
        final List<AllRow> rows = new ArrayList<>(allRows);
        new Thread(new Runnable() { public void run() {
            for (final AllRow r : rows) {
                final String v = bridge.read(r.p.id, r.p.firstArea());
                ui.post(new Runnable() { public void run() {
                    r.val.setText(v);
                    r.val.setTextColor(v.startsWith("ERR") || v.equals("null") ? DIM : TEXT);
                }});
            }
        }}).start();
    }

    private final class AllRow {
        final CarBridge.Prop p;
        final LinearLayout view;
        final TextView val;
        AllRow(CarBridge.Prop p) {
            this.p = p;
            view = new LinearLayout(MainActivity.this);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setPadding(dp(10), dp(7), dp(10), dp(7));
            view.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout left = new LinearLayout(MainActivity.this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
            TextView name = new TextView(MainActivity.this);
            boolean known = !p.name.startsWith("0x");
            name.setText(p.name);
            name.setTextColor(known ? TEXT : DIM);
            name.setTextSize(13);
            name.setTypeface(Typeface.MONOSPACE);
            TextView meta = new TextView(MainActivity.this);
            meta.setText(p.type + " · id " + p.id + " · areas " + areasStr(p.areas));
            meta.setTextColor(DIM); meta.setTextSize(10); meta.setTypeface(Typeface.MONOSPACE);
            left.addView(name); left.addView(meta);

            val = new TextView(MainActivity.this);
            val.setText("…"); val.setTextColor(DIM); val.setTextSize(14);
            val.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            val.setGravity(Gravity.END);
            val.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            view.addView(left); view.addView(val);
        }
    }

    private static String areasStr(int[] a) {
        if (a == null || a.length == 0) return "[global]";
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) { if (i > 0) b.append(','); b.append(a[i]); }
        return b.append(']').toString();
    }

    // ---- INFO ----
    private void buildInfo() {
        LinearLayout card = card();
        card.setOrientation(LinearLayout.VERTICAL);
        card.addView(sectionTitle("Identity"));
        Map<String, String> id = bridge.identity();
        String[] order = {
                "persist.sys.aptiv.product.vin", "persist.sys.aptiv.software",
                "persist.sys.aptiv.part.number", "persist.sys.aptiv.product.model",
                "persist.sys.aptiv.hut.type", "persist.sys.aptiv.hut.brand",
                "ro.build.version.release", "ro.build.fingerprint", "ro.build.tags",
        };
        for (String k : order) if (id.containsKey(k)) card.addView(kv(k, id.get(k)));
        body.addView(card);

        LinearLayout dcard = card();
        dcard.setOrientation(LinearLayout.VERTICAL);
        dcard.addView(sectionTitle("Diagnostics (CarDiagnosticManager)"));
        final TextView diag = new TextView(this);
        diag.setText("reading…"); diag.setTextColor(DIM); diag.setTextSize(12);
        diag.setTypeface(Typeface.MONOSPACE);
        dcard.addView(diag);
        body.addView(dcard);
        new Thread(new Runnable() { public void run() {
            final String d = bridge.diagnostics();
            ui.post(new Runnable() { public void run() { diag.setText(d); }});
        }}).start();
    }

    // ---- view helpers ----
    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(CARD);
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        l.setLayoutParams(lp);
        return l;
    }

    private TextView sectionTitle(String s) {
        TextView t = new TextView(this);
        t.setText(s.toUpperCase());
        t.setTextColor(GARNET); t.setTextSize(12);
        t.setLetterSpacing(0.15f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(8));
        return t;
    }

    private View kv(String k, String v) {
        LinearLayout r = row();
        r.setPadding(0, dp(4), 0, dp(4));
        TextView kk = new TextView(this);
        kk.setText(k); kk.setTextColor(DIM); kk.setTextSize(12); kk.setTypeface(Typeface.MONOSPACE);
        kk.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView vv = new TextView(this);
        vv.setText(v); vv.setTextColor(TEXT); vv.setTextSize(12); vv.setTypeface(Typeface.MONOSPACE);
        vv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f));
        r.addView(kk); r.addView(vv);
        return r;
    }

    private TextView note(String s) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(DIM); t.setTextSize(14);
        t.setPadding(dp(4), dp(20), dp(4), dp(20));
        return t;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
