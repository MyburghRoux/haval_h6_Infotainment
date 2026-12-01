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
    // curated writable comfort controls: {id, "label", "bool"|"num", step}
    static final Object[][] CONTROLS = {
            {358614274, "HVAC temperature", "num", 0.5f},
            {356517135, "Fan speed", "num", 1f},
            {356517136, "Fan direction", "num", 1f},
            {354419984, "HVAC power", "bool", 0f},
            {354419973, "A/C", "bool", 0f},
            {354419978, "Auto", "bool", 0f},
            {354419976, "Recirculate", "bool", 0f},
            {354419977, "Dual zone", "bool", 0f},
            {354419974, "Max A/C", "bool", 0f},
            {354419975, "Max defrost", "bool", 0f},
            {356517131, "Seat heat/cool", "num", 1f},
            {289408269, "Steering-wheel heat", "num", 1f},
            {289408068, "Display brightness", "num", 10f},
    };

    private Button tabLive, tabControl, tabAll, tabInfo;
    private int tab = 0; // 0 live, 1 control, 2 all, 3 info

    private final List<int[]> liveReads = new ArrayList<>();      // {id, area}
    private final List<TextView> liveVals = new ArrayList<>();
    private final List<ControlEntry> controls = new ArrayList<>();
    private final List<AllRow> allRows = new ArrayList<>();
    private EditText filter;
    // static so the snapshot survives the activity being recreated when the
    // car's A/C app comes to the foreground and back.
    private static final java.util.HashMap<Integer, String> baseline = new java.util.HashMap<>();

    private final Runnable poller = new Runnable() {
        public void run() {
            if (tab == 0) updateLive();
            else if (tab == 1) updateControl();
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
        tabLive = tab("LIVE", 0); tabControl = tab("CONTROL", 1);
        tabAll = tab("ALL PROPS", 2); tabInfo = tab("INFO", 3);
        tabs.addView(tabLive); tabs.addView(tabControl); tabs.addView(tabAll); tabs.addView(tabInfo);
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
        styleTab(tabControl, t == 1);
        styleTab(tabAll, t == 2);
        styleTab(tabInfo, t == 3);
        buildCurrentTab();
    }

    private void styleTab(Button b, boolean on) {
        b.setBackgroundColor(on ? CARD2 : BG);
        b.setTextColor(on ? ROSE : DIM);
        b.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void buildCurrentTab() {
        body.removeAllViews();
        liveReads.clear(); liveVals.clear(); allRows.clear(); controls.clear();
        if (tab == 0) buildLive();
        else if (tab == 1) buildControl();
        else if (tab == 2) buildAll();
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

    // ---- CONTROL (real writes, reversible comfort set) ----
    private final class ControlEntry {
        final CarBridge.Prop p; final int area; final TextView cur;
        ControlEntry(CarBridge.Prop p, int area, TextView cur) { this.p = p; this.area = area; this.cur = cur; }
    }

    private CarBridge.Prop byId(int id) {
        for (CarBridge.Prop p : props) if (p.id == id) return p;
        return null;
    }

    private void buildControl() {
        if (!bridge.isConnected()) { body.addView(note("Car service not connected yet…")); return; }
        body.addView(note("Writes go to the real vehicle. Do these parked, engine off. Each change reads back."));
        boolean any = false;
        for (Object[] spec : CONTROLS) {
            int id = (Integer) spec[0];
            CarBridge.Prop p = byId(id);
            if (p == null || !p.writable()) continue;
            any = true;
            int[] areas = (p.areas != null && p.areas.length > 0) ? p.areas : new int[]{0};
            for (int area : areas) {
                body.addView(controlCard(p, area, (String) spec[1], (String) spec[2], (Float) spec[3]));
            }
        }
        if (!any) body.addView(note("No writable comfort properties present on this bus. "
                + "Use ALL PROPS — any row tagged W/RW can be written there."));
        updateControl();
    }

    private View controlCard(final CarBridge.Prop p, final int area, String label, String kind, final float step) {
        LinearLayout card = card();
        card.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView l = new TextView(this);
        String areaTag = (p.areas != null && p.areas.length > 1) ? ("  · area " + area) : "";
        l.setText(label + areaTag);
        l.setTextColor(TEXT); l.setTextSize(16);
        TextView meta = new TextView(this);
        String range = (p.min != null && p.max != null) ? ("  " + p.min + "–" + p.max) : "";
        meta.setText(CarBridge.nameFor(p.id) + " · " + p.accessStr() + range);
        meta.setTextColor(DIM); meta.setTextSize(11); meta.setTypeface(Typeface.MONOSPACE);
        left.addView(l); left.addView(meta);
        final TextView cur = new TextView(this);
        cur.setText("…"); cur.setTextColor(ROSE); cur.setTextSize(24);
        cur.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        cur.setGravity(Gravity.END);
        top.addView(left); top.addView(cur);
        card.addView(top);

        LinearLayout ctl = row();
        ctl.setPadding(0, dp(10), 0, 0);
        if ("bool".equals(kind)) {
            ctl.addView(ctlButton("OFF", new View.OnClickListener() {
                public void onClick(View v) { writeBool(p, area, false, cur); }
            }));
            ctl.addView(spacer());
            ctl.addView(ctlButton("ON", new View.OnClickListener() {
                public void onClick(View v) { writeBool(p, area, true, cur); }
            }));
        } else {
            ctl.addView(ctlButton("−", new View.OnClickListener() {
                public void onClick(View v) { writeNum(p, area, -step, cur); }
            }));
            ctl.addView(spacer());
            ctl.addView(ctlButton("+", new View.OnClickListener() {
                public void onClick(View v) { writeNum(p, area, step, cur); }
            }));
        }
        card.addView(ctl);

        controls.add(new ControlEntry(p, area, cur));
        return card;
    }

    private Button ctlButton(String text, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(text); b.setTextColor(ROSE); b.setTextSize(18);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackgroundColor(CARD2);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, dp(46), 1f));
        b.setOnClickListener(onClick);
        return b;
    }

    private View spacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        return v;
    }

    private void writeBool(final CarBridge.Prop p, final int area, final boolean val, final TextView cur) {
        new Thread(new Runnable() { public void run() {
            final String res = bridge.write(p, area, val ? "true" : "false");
            final String back = bridge.read(p.id, area);
            ui.post(new Runnable() { public void run() { cur.setText(back); toast(res); }});
        }}).start();
    }

    private void writeNum(final CarBridge.Prop p, final int area, final float delta, final TextView cur) {
        new Thread(new Runnable() { public void run() {
            float base;
            try { base = Float.parseFloat(bridge.read(p.id, area).replaceAll("[^0-9.\\-]", "")); }
            catch (Exception e) { base = 0f; }
            float nv = base + delta;
            if (p.min instanceof Number) nv = Math.max(nv, ((Number) p.min).floatValue());
            if (p.max instanceof Number) nv = Math.min(nv, ((Number) p.max).floatValue());
            String raw = "Integer".equals(p.type) ? String.valueOf(Math.round(nv)) : String.valueOf(nv);
            final String res = bridge.write(p, area, raw);
            final String back = bridge.read(p.id, area);
            ui.post(new Runnable() { public void run() { cur.setText(back); toast(res); }});
        }}).start();
    }

    private void updateControl() {
        for (ControlEntry e : controls) {
            String v = bridge.read(e.p.id, e.area);
            e.cur.setText(v);
            e.cur.setTextColor(v.startsWith("ERR") || v.equals("null") ? DIM : ROSE);
        }
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }

    // ---- generic write dialog (ALL PROPS) ----
    private void openWrite(final CarBridge.Prop p, final int area, final TextView rowVal) {
        final EditText in = new EditText(this);
        in.setText(bridge.read(p.id, area));
        in.setTextColor(TEXT);
        if ("Boolean".equals(p.type)) in.setHint("true / false");
        android.app.AlertDialog.Builder b =
                new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog);
        b.setTitle(p.name);
        String range = (p.min != null && p.max != null) ? ("\nmin " + p.min + "  max " + p.max) : "";
        b.setMessage("id " + p.id + " · " + p.type + " · area " + area + " · " + p.accessStr() + range
                + "\n\nWrites to the real vehicle.");
        b.setView(in);
        b.setPositiveButton("WRITE", new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
                final String raw = in.getText().toString();
                new Thread(new Runnable() { public void run() {
                    final String res = bridge.write(p, area, raw);
                    final String back = bridge.read(p.id, area);
                    ui.post(new Runnable() { public void run() { rowVal.setText(back); toast(res); }});
                }}).start();
            }
        });
        b.setNegativeButton("Cancel", null);
        b.show();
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
        bar.addView(filter);
        bar.addView(allBtn("REFRESH", new View.OnClickListener() {
            public void onClick(View v) { refreshAll(); }
        }));
        body.addView(bar);

        // snapshot/diff reverse-mapper: find which property a real change moves
        LinearLayout diffbar = row();
        diffbar.setPadding(0, dp(6), 0, 0);
        diffbar.addView(allBtn("① SNAPSHOT", new View.OnClickListener() {
            public void onClick(View v) { snapshot(); }
        }));
        diffbar.addView(spacer());
        diffbar.addView(allBtn("② DIFF (what moved)", new View.OnClickListener() {
            public void onClick(View v) { diff(); }
        }));
        body.addView(diffbar);

        TextView count = new TextView(this);
        count.setText(props.size() + " props · tap a ✎ row to write · SNAPSHOT, change it on the car, DIFF");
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

    private Button allBtn(String text, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(text); b.setTextSize(12);
        b.setTextColor(ROSE); b.setBackgroundColor(CARD2);
        b.setOnClickListener(onClick);
        return b;
    }

    /** Capture every property's current value as a baseline for diffing. */
    private void snapshot() {
        final List<AllRow> rows = new ArrayList<>(allRows);
        new Thread(new Runnable() { public void run() {
            final java.util.HashMap<Integer, String> snap = new java.util.HashMap<>();
            for (AllRow r : rows) snap.put(r.p.id, bridge.read(r.p.id, r.p.firstArea()));
            ui.post(new Runnable() { public void run() {
                baseline.clear(); baseline.putAll(snap);
                toast("baseline captured: " + baseline.size() + " values. Now change it on the car, then DIFF.");
            }});
        }}).start();
    }

    /** Re-read all; show only properties whose value changed since snapshot. */
    private void diff() {
        if (baseline.isEmpty()) { toast("SNAPSHOT first, then change the control on the car, then DIFF."); return; }
        final List<AllRow> rows = new ArrayList<>(allRows);
        new Thread(new Runnable() { public void run() {
            final int[] changed = {0};
            for (final AllRow r : rows) {
                final String now = bridge.read(r.p.id, r.p.firstArea());
                final String was = baseline.get(r.p.id);
                final boolean diff = was != null && !was.equals(now);
                if (diff) changed[0]++;
                ui.post(new Runnable() { public void run() {
                    if (diff) {
                        r.val.setText(was + " → " + now);
                        r.val.setTextColor(GARNET);
                        r.view.setVisibility(View.VISIBLE);
                    } else {
                        r.view.setVisibility(View.GONE);
                    }
                }});
            }
            ui.post(new Runnable() { public void run() {
                toast(changed[0] + " propert" + (changed[0] == 1 ? "y" : "ies") + " changed. "
                        + "Clear the filter box to show all again.");
            }});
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
            name.setText((p.writable() ? "✎ " : "") + p.name);
            name.setTextColor(p.writable() ? ROSE : (known ? TEXT : DIM));
            name.setTextSize(13);
            name.setTypeface(Typeface.MONOSPACE);
            TextView meta = new TextView(MainActivity.this);
            meta.setText(p.type + " · id " + p.id + " · " + p.accessStr() + " · areas " + areasStr(p.areas));
            meta.setTextColor(DIM); meta.setTextSize(10); meta.setTypeface(Typeface.MONOSPACE);
            left.addView(name); left.addView(meta);

            val = new TextView(MainActivity.this);
            val.setText("…"); val.setTextColor(DIM); val.setTextSize(14);
            val.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            val.setGravity(Gravity.END);
            val.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            view.addView(left); view.addView(val);

            if (p.writable()) {
                view.setClickable(true);
                view.setBackgroundColor(0xFF140A0E);
                view.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { openWrite(p, p.firstArea(), val); }
                });
            }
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
