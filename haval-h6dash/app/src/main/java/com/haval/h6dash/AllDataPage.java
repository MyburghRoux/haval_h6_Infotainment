package com.haval.h6dash;

import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "All data": every property the car service lists plus the vendor functions,
 * with live values. Mark + Changed only finds the signal that moves when you do
 * something on the car (the haval-monitor diff idea). Tap a row to use it for
 * one of the unmapped gauges (coolant, boost, intake, gearbox, battery volts).
 */
final class AllDataPage extends Page {
    static final class Entry {
        final int kind, id, area; final String name, sub;
        volatile String val = "…"; volatile String mark;
        Entry(int kind, int id, int area, String name, String sub) {
            this.kind = kind; this.id = id; this.area = area; this.name = name; this.sub = sub;
        }
        boolean changed() { return mark != null && !mark.equals(val); }
    }

    private final Context ctx;
    private final Car car;
    private final Runnable onPrefsChanged;
    private Ui ui;
    private View root;
    private ListView lv;
    private final List<Entry> all = new ArrayList<Entry>();
    private final List<Entry> shownList = new ArrayList<Entry>();
    private final Map<String, Entry> byKey = new HashMap<String, Entry>();
    private String filter = "";
    private boolean changedOnly, built, listing, haveProps;
    private int listTries;
    private String reportPath;
    private long lastList;
    private TextView tDemo, tChanged, tMark, tScan, count, tReport, tObd, obdLine, codesLine;
    private LinearLayout slotsBox;
    private TextView countTop;
    private final Handler h = new Handler(Looper.getMainLooper());
    private volatile boolean shown, reading;
    private Adapter adapter;

    AllDataPage(Context ctx, Car car, Runnable onPrefsChanged) {
        super("All data"); this.ctx = ctx; this.car = car; this.onPrefsChanged = onPrefsChanged;
    }

    @Override boolean hasView() { return true; }

    @Override View view(Ui u) {
        if (root != null && ui != null && ui.same(u)) return root;
        ui = u;
        lv = new ListView(ctx);
        lv.setDivider(new android.graphics.drawable.ColorDrawable(Pal.EDGE));
        lv.setDividerHeight(Math.max(1, ui.px(1)));
        lv.setBackground(ui.box(Pal.CARD, Pal.EDGE, 24, 1));
        lv.setPadding(ui.px(24), ui.px(4), ui.px(24), ui.px(12));
        lv.setClipToPadding(false);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0));
        lv.setVerticalScrollBarEnabled(true);
        lv.addHeaderView(header(), null, false);
        adapter = new Adapter();
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                int i = pos - lv.getHeaderViewsCount();
                if (i >= 0 && i < shownList.size()) assign(shownList.get(i));
            }
        });
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int s) { if (s == SCROLL_STATE_IDLE) refreshSoon(); }
            public void onScroll(AbsListView v, int a, int b, int c) {}
        });
        // Right-hand drive: the signal list on the left, settings and gauges on the driver's side (right).
        LinearLayout row = ui.row();
        row.addView(lv, new LinearLayout.LayoutParams(0, Ui.MATCH, 1f));
        row.addView(ui.gap(16, 1));
        android.widget.ScrollView side = new android.widget.ScrollView(ctx);
        side.setVerticalScrollBarEnabled(false);
        side.addView(sideBox, new android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        row.addView(side, new LinearLayout.LayoutParams(ui.px(560), Ui.MATCH));
        syncToggles();
        buildSlots();
        root = row;
        return row;
    }

    // ------------------------------------------------------------------ header (settings + slots)
    private LinearLayout sideBox;

    private View header() {
        LinearLayout box = ui.col();
        box.setPadding(0, 0, 0, 0);
        sideBox = ui.col();

        LinearLayout set = ui.card("SETTINGS");
        LinearLayout r1 = ui.row();
        r1.setPadding(0, ui.px(14), 0, 0);
        tDemo = toggle(r1, "");
        tDemo.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            car.setDemo(!car.demo); syncToggles(); onPrefsChanged.run(); refreshSoon();
        }});
        tReport = toggle(r1, "Save report");
        tReport.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { saveReport(); } });
        set.addView(r1);
        TextView note = ui.text("Demo data fills every screen with made-up numbers so you can see the layout off the car. Leave it off when driving.",
                14, Pal.FAINT, Draw.MED);
        note.setPadding(0, ui.px(10), 0, 0);
        set.addView(note);
        sideBox.addView(set, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        sideBox.addView(ui.gap(1, 14));

        LinearLayout ob = ui.card("OBD DONGLE (BACKUP)");
        TextView obHow = ui.text("A Bluetooth ELM327 dongle in the OBD port can fill coolant, oil, intake air, boost and battery volts when the car's own data doesn't have them, give the Perf tab engine load and fuel flow, and feed Vehicle › Health (engine check and fault codes). It only reads: it can't clear codes.",
                14, Pal.FAINT, Draw.MED);
        obHow.setPadding(0, ui.px(10), 0, ui.px(8));
        ob.addView(obHow);
        LinearLayout r3 = ui.row();
        tObd = toggle(r3, "Choose dongle");
        tObd.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            new ObdChooser(ctx, car, new Runnable() { public void run() { syncObd(); onPrefsChanged.run(); } }).show();
        }});
        ob.addView(r3);
        obdLine = ui.text("", 15, Pal.DIM, Draw.MED);
        obdLine.setPadding(0, ui.px(10), 0, 0);
        ob.addView(obdLine);
        codesLine = ui.text("", 15, Pal.TEXT, Draw.MED);
        codesLine.setPadding(0, ui.px(8), 0, 0);
        codesLine.setVisibility(View.GONE);
        ob.addView(codesLine);
        sideBox.addView(ob, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        sideBox.addView(ui.gap(1, 14));

        LinearLayout sl = ui.card("GAUGES YOU CAN ASSIGN");
        TextView how = ui.text("Tap any signal on the left to use it for one of these. The H6 hasn't revealed these ids yet, so they start unmapped.", 14, Pal.FAINT, Draw.MED);
        how.setPadding(0, ui.px(10), 0, ui.px(6));
        sl.addView(how);
        slotsBox = ui.col();
        sl.addView(slotsBox);
        sideBox.addView(sl, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        LinearLayout tools = ui.col();
        tools.setPadding(0, ui.px(18), 0, 0);
        LinearLayout titleRow = ui.row();
        titleRow.addView(ui.caps("SIGNALS"), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        countTop = ui.text("", 14, Pal.DIM, Draw.MED);
        titleRow.addView(countTop);
        tools.addView(titleRow);
        LinearLayout r2 = ui.row();
        r2.setPadding(0, ui.px(14), 0, 0);
        EditText search = new EditText(ctx);
        search.setHint("Search by name or id");
        search.setHintTextColor(Pal.FAINT);
        search.setTextColor(Pal.TEXT);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(17));
        search.setSingleLine(true);
        search.setBackground(ui.box(Pal.INSET, Pal.EDGE, 14, 1));
        search.setPadding(ui.px(16), ui.px(10), ui.px(16), ui.px(10));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { filter = e.toString().trim().toLowerCase(Locale.US); applyFilter(); }
        });
        r2.addView(search, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        r2.addView(ui.gap(12, 1));
        tMark = toggle(r2, "Mark values");
        tMark.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { markAll(); } });
        tChanged = toggle(r2, "");
        tChanged.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            changedOnly = !changedOnly; syncToggles(); applyFilter(); refreshSoon();
        }});
        tScan = toggle(r2, "Scan vendor ids");
        tScan.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { scanVendor(); } });
        tools.addView(r2);
        count = ui.text("", 14, Pal.FAINT, Draw.MED);
        count.setPadding(0, ui.px(10), 0, 0);
        tools.addView(count);
        // column heads, as on the concept board
        LinearLayout heads = ui.row();
        heads.setPadding(0, ui.px(20), 0, ui.px(10));
        heads.addView(ui.caps("NAME"), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        heads.addView(ui.caps("ID"), new LinearLayout.LayoutParams(ui.px(COL_ID), Ui.WRAP));
        TextView hv = ui.caps("VALUE"); hv.setGravity(Gravity.END);
        heads.addView(hv, new LinearLayout.LayoutParams(ui.px(COL_VAL), Ui.WRAP));
        TextView hg = ui.caps("GAUGE"); hg.setGravity(Gravity.END);
        heads.addView(hg, new LinearLayout.LayoutParams(ui.px(COL_GAUGE), Ui.WRAP));
        tools.addView(heads);
        box.addView(tools, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        return box;
    }

    private TextView toggle(LinearLayout r, String label) {
        TextView t = ui.button(label, false);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        lp.rightMargin = ui.px(10);
        r.addView(t, lp);
        return t;
    }

    private void style(TextView t, String label, boolean on) {
        t.setText(label);
        t.setBackground(on ? ui.box(Pal.AMB_FILL, Pal.AMB, 16, 1.5f) : ui.box(Pal.CARD2, Pal.EDGE, 16, 1));
        t.setTextColor(on ? Pal.AMB2 : Pal.TEXT);
    }

    /** The dongle's line: which one, and what it's doing. */
    private void syncObd() {
        if (obdLine == null) return;
        String addr = car.obd.address();
        style(tObd, addr == null ? "Choose dongle" : "Dongle: " + (car.obdName() == null ? addr : car.obdName()), addr != null);
        String s = addr == null ? "No dongle chosen." : car.demo ? "Off while demo data is on." : car.obd.describe(car.obdName());
        if (car.obd.state == Obd.LIVE) {
            StringBuilder b = new StringBuilder(s).append(". Giving:");
            int n = 0;
            for (int i = 0; i < Slots.KEYS.length; i++) if (car.slotObd[i]) { b.append(n++ == 0 ? " " : ", ").append(Slots.LABELS[i].toLowerCase(Locale.US)); }
            if (n == 0) b.append(" nothing the car doesn't already show");
            s = b.append('.').toString();
        }
        obdLine.setText(s);
        String codes = car.demo ? "" : car.obd.codesText();
        codesLine.setText(codes);
        codesLine.setVisibility(codes.isEmpty() ? View.GONE : View.VISIBLE);
        boolean found = car.obd.dtcState == Obd.DTC_DONE && !(car.obd.dtcStored.isEmpty() && car.obd.dtcPending.isEmpty());
        codesLine.setTextColor(found ? Pal.WARN2 : Pal.DIM);
    }

    private void syncToggles() {
        syncObd();
        if (tDemo == null) return;
        style(tDemo, car.demo ? "Demo data: on" : "Demo data: off", car.demo);
        style(tChanged, changedOnly ? "Changed only: on" : "Changed only: off", changedOnly);
    }

    private void buildSlots() {
        if (slotsBox == null) return;
        slotsBox.removeAllViews();
        for (int i = 0; i < Slots.KEYS.length; i++) {
            final int slot = i;
            Slots.Map m = Slots.get(car.prefs, i);
            LinearLayout r = ui.row();
            r.setPadding(0, ui.px(8), 0, ui.px(8));
            r.addView(ui.text(Slots.LABELS[i], 17, Pal.TEXT, Draw.MED), new LinearLayout.LayoutParams(ui.px(230), Ui.WRAP));
            String d = m != null ? m.describe() : (i == 1 ? "built-in oil temperature" : i == 0 ? "built-in coolant (not reported on the test unit)" : "not assigned yet");
            r.addView(ui.text(d, 16, m != null ? Pal.AMB2 : Pal.FAINT, Draw.REG), new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            if (m != null) {
                TextView clr = ui.button("Clear", false);
                clr.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(15));
                clr.setPadding(ui.px(16), ui.px(6), ui.px(16), ui.px(6));
                clr.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                    Slots.set(car.prefs, slot, null); buildSlots(); onPrefsChanged.run();
                }});
                r.addView(clr);
            }
            slotsBox.addView(r);
            if (i < Slots.KEYS.length - 1) slotsBox.addView(ui.hair());
        }
    }

    // ------------------------------------------------------------------ data
    @Override void onShow() {
        shown = true;
        if (!built) buildEntries();
        syncToggles(); buildSlots();
        h.removeCallbacks(loop); h.post(loop);
    }
    @Override void onHide() { shown = false; h.removeCallbacks(loop); }

    private void buildEntries() {
        built = true;
        listing = true;
        listTries++;
        lastList = System.currentTimeMillis();
        new Thread(new Runnable() { public void run() {
            final List<Entry> list = new ArrayList<Entry>();
            List<CarBridge.Prop> got;
            try { got = car.bridge.listProps(); } catch (Throwable t) { android.util.Log.w(Pal.TAG, "list: " + t); got = new ArrayList<CarBridge.Prop>(); }
            final List<CarBridge.Prop> props = got;
            for (CarBridge.Prop p : props)
                list.add(new Entry(0, p.id, p.area, p.name, "property " + p.id + " · 0x" + Integer.toHexString(p.id) + (p.area != 0 ? " · area " + p.area : "")));
            for (int i = 0; i < FnNames.IDS.length; i++)
                list.add(new Entry(1, FnNames.IDS[i], 0, FnNames.NAMES[i], "vendor function " + FnNames.IDS[i]));
            h.post(new Runnable() { public void run() {
                listing = false;
                haveProps = !props.isEmpty();
                Map<String, Entry> old = new HashMap<String, Entry>(byKey);
                all.clear(); byKey.clear();
                for (Entry e : list) {
                    String k = e.kind + ":" + e.id + ":" + e.area;
                    Entry was = old.get(k);
                    if (was != null) { e.val = was.val; e.mark = was.mark; }   // keep marks across a rebuild
                    all.add(e); byKey.put(k, e);
                }
                applyFilter();
                refreshSoon();
            }});
        }}, "h6dash-list").start();
    }

    private void applyFilter() {
        shownList.clear();
        for (Entry e : all) {
            if (changedOnly && !e.changed()) continue;
            if (!filter.isEmpty() && !e.name.toLowerCase(Locale.US).contains(filter) && !e.sub.toLowerCase(Locale.US).contains(filter)) continue;
            shownList.add(e);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        applyStatus();
    }

    private void applyStatus() {
        if (count == null) return;
        {
            String src = car.demo ? "Demo data is on, so live values are paused here."
                    : (car.bridge.isConnected() ? car.bridge.status() : "Car service not connected: " + car.bridge.status())
                      + " · " + car.aptiv.status() + (car.aptiv.hvacReady() ? " · climate ready" : "");
            String t = shownList.size() + " of " + all.size() + " signals. " + src;
            if (reportPath != null) t += " · report saved to " + reportPath;
            if (!t.contentEquals(count.getText())) count.setText(t);
            int ch = 0;
            for (Entry e : shownList) if (e.changed()) ch++;
            String top = all.size() + " signals" + (ch > 0 ? " · " + ch + " changed" : "");
            if (!top.contentEquals(countTop.getText())) countTop.setText(top);
        }
    }

    private final Runnable loop = new Runnable() { public void run() {
        if (!shown) return;
        // The car service can come up after this page was first opened (it retries every 10 s):
        // pick up its property list then, and keep the status line current.
        long now = System.currentTimeMillis();
        if (!haveProps && !listing && !car.demo && car.bridge.isConnected() && listTries < 3 && now - lastList > 10000) buildEntries();
        else applyStatus();
        syncObd();
        refreshNow(changedOnly);
        h.postDelayed(this, changedOnly ? 2000 : 1000);
    }};

    private void refreshSoon() { h.removeCallbacks(kick); h.postDelayed(kick, 150); }
    private final Runnable kick = new Runnable() { public void run() { if (shown) refreshNow(changedOnly); } };

    /** Reads visible rows (or everything when filtering by change) on a worker thread. */
    private void refreshNow(boolean everything) {
        if (reading || lv == null || car.demo) return;
        final List<Entry> todo = new ArrayList<Entry>();
        if (everything) todo.addAll(all);
        else {
            int first = Math.max(0, lv.getFirstVisiblePosition() - lv.getHeaderViewsCount());
            // Visible rows plus a margin; also covers the first pass, before the list has laid out.
            int last = Math.min(shownList.size() - 1, Math.max(lv.getLastVisiblePosition() - lv.getHeaderViewsCount() + 2, first + 14));
            for (int i = first; i <= last; i++) todo.add(shownList.get(i));
        }
        if (todo.isEmpty()) return;
        reading = true;
        new Thread(new Runnable() { public void run() {
            try { for (Entry e : todo) e.val = read(e); }
            catch (Throwable t) { android.util.Log.w(Pal.TAG, "all data read: " + t); }   // never leave the page stuck on "reading"
            h.post(new Runnable() { public void run() {
                reading = false;
                if (changedOnly) applyFilter(); else if (adapter != null) adapter.notifyDataSetChanged();
            }});
        }}, "h6dash-read").start();
    }

    private String read(Entry e) {
        if (e.kind == 0) return CarBridge.render(car.bridge.get(e.id, e.area));
        Integer v = car.aptiv.value(e.id);
        if (v == null) return "—";
        String why = car.aptiv.stateNote(e.id);
        return why == null ? String.valueOf(v) : v + " (" + why + ")";
    }

    /**
     * Writes every signal and its current value, plus connection and GPS status, to a text file
     * that can be pulled over adb (path is shown on the button and logged). Reads only.
     */
    private void saveReport() {
        if (car.demo) { style(tReport, "Turn demo off first", false); return; }
        tReport.setText("Saving…");
        final List<Entry> todo = new ArrayList<Entry>(all);
        new Thread(new Runnable() { public void run() {
            String where;
            try {
                StringBuilder b = new StringBuilder();
                b.append("H6 Dash report ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new java.util.Date())).append('\n');
                b.append("car service: ").append(car.bridge.status()).append('\n');
                b.append("vendor API: ").append(car.aptiv.status()).append(car.aptiv.hvacReady() ? ", climate ready" : ", climate not ready")
                        .append(car.aptiv.hasTempTable() ? ", set temperatures from the car's own converter" : ", set temperatures from the 16 + 0.5 x step formula")
                        .append(car.aptiv.stateWorks() ? ", state words in use (values the car marks unavailable are hidden)" : ", state words not used")
                        .append(car.climateSidesSwapped() ? ", climate sides swapped by the driver" : "").append('\n');
                b.append("source: ").append(car.sourceLabel()).append(", ").append(car.gpsText()).append('\n');
                b.append("OBD dongle: ").append(car.obd.address() == null ? "none" : car.obd.describe(car.obdName()) + ", protocol " + car.obd.protocol
                        + ", coolant " + r1(car.obd.value(Elm.PID_COOLANT)) + ", MAP " + r1(car.obd.value(Elm.PID_MAP)) + " kPa, intake " + r1(car.obd.value(Elm.PID_INTAKE))
                        + ", oil " + r1(car.obd.value(Elm.PID_OIL)) + ", volts " + r1(car.obd.value(Elm.PID_VOLTS)) + ", baro " + r1(car.obd.value(Elm.PID_BARO))
                        + ", load " + r1(car.obd.value(Elm.PID_LOAD)) + " %, throttle " + r1(car.obd.value(Elm.PID_THROTTLE)) + " %, airflow " + r1(car.obd.value(Elm.PID_MAF))
                        + " g/s, fuel rate " + r1(car.obd.value(Elm.PID_FUEL_RATE)) + " L/h").append('\n');
                if (car.obd.dtcState == Obd.DTC_DONE) b.append("OBD fault codes: stored ").append(car.obd.dtcStored).append(", pending ").append(car.obd.dtcPending).append('\n');
                b.append("speed ").append(r1(car.speedKmh)).append(" km/h (car unit: ").append(car.speedUnitNote()).append("), GPS speed ").append(r1(car.gpsSpeedKmh)).append(" km/h, rpm ").append(r1(car.rpm)).append(", gear ").append(car.gearSel).append('/').append(car.gearCur)
                 .append(", drive mode ").append(car.driveMode).append(car.driveMode >= 0 ? " (" + car.modeName(car.driveMode) + ")" : "").append(", altitude ").append(r1(car.altM)).append(" m, baro ").append(r1(car.baroKpa)).append(" kPa")
                 .append(", pitch ").append(r1(car.pitch)).append(", roll ").append(r1(car.roll)).append('\n');
                double[] up = car.tiltUp(), fw = car.tiltForward(up);
                b.append("tilt: ").append(car.tiltNote()).append(", gravity ").append(r1(car.grav[0])).append('/').append(r1(car.grav[1])).append('/').append(r1(car.grav[2]))
                 .append(", raw ").append(r1(car.acc[0])).append('/').append(r1(car.acc[1])).append('/').append(r1(car.acc[2]))
                 .append(", up ").append(r1(up[0])).append('/').append(r1(up[1])).append('/').append(r1(up[2]))
                 .append(", forward ").append(r1(fw[0])).append('/').append(r1(fw[1])).append('/').append(r1(fw[2])).append('\n');
                b.append('\n').append("kind\tid\tarea\tname\tvalue\tmarked\tstate\n");
                for (Entry e : todo) {
                    String v = read(e);
                    Integer st = e.kind == 0 ? null : car.aptiv.state(e.id);   // vendor state word, raw
                    b.append(e.kind == 0 ? "prop" : "fn").append('\t').append(e.id).append('\t').append(e.area).append('\t')
                     .append(e.name).append('\t').append(v).append('\t').append(e.mark == null ? "" : e.mark).append('\t')
                     .append(st == null ? "" : String.valueOf(st)).append('\n');
                }
                byte[] data = b.toString().getBytes("UTF-8");
                java.io.File f = null;
                try { f = write(ctx.getExternalFilesDir(null), data); } catch (Throwable t) { android.util.Log.w(Pal.TAG, "report: external storage: " + t); }
                if (f == null) f = write(ctx.getFilesDir(), data);   // system-uid apps may not see /sdcard
                where = f.getAbsolutePath();
                android.util.Log.i(Pal.TAG, "report saved: " + where + " (" + todo.size() + " signals)");
            } catch (Throwable t) {
                where = null;
                android.util.Log.w(Pal.TAG, "report failed: " + t);
            }
            final String w = where;
            h.post(new Runnable() { public void run() {
                style(tReport, w != null ? "Saved " + todo.size() + " signals" : "Couldn't save", w != null);
                reportPath = w;
                applyStatus();
            }});
        }}, "h6dash-report").start();
    }

    private static java.io.File write(java.io.File dir, byte[] data) throws java.io.IOException {
        if (dir == null || !(dir.isDirectory() || dir.mkdirs())) return null;
        java.io.File f = new java.io.File(dir, "h6dash-report.txt");
        java.io.FileOutputStream o = new java.io.FileOutputStream(f);
        try { o.write(data); } finally { o.close(); }
        return f;
    }

    private void markAll() {
        if (car.demo) return;
        tMark.setText("Marking…");
        final List<Entry> snap = new ArrayList<Entry>(all);   // the list can change on screen while this reads
        new Thread(new Runnable() { public void run() {
            for (Entry e : snap) { e.val = read(e); e.mark = e.val; }
            h.post(new Runnable() { public void run() {
                style(tMark, "Marked " + new java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(new java.util.Date()), true);
                if (!changedOnly) { changedOnly = true; syncToggles(); }
                applyFilter();
            }});
        }}, "h6dash-mark").start();
    }

    private void scanVendor() {
        if (!car.aptiv.ready()) { tScan.setText("Vendor API not connected"); return; }
        tScan.setText("Scanning…");
        final java.util.Set<String> known = new java.util.HashSet<String>(byKey.keySet());
        new Thread(new Runnable() { public void run() {
            final List<Entry> found = new ArrayList<Entry>();
            // 0..400, then the instrument-cluster block GWM's home screen uses (1798-1809)
            for (int id = 0; id <= 1830; id = id == 400 ? 1790 : id + 1) {
                if (known.contains("1:" + id + ":0")) continue;
                Integer v = car.aptiv.value(id);
                if (v != null && v != 0) {
                    Entry e = new Entry(1, id, 0, "VENDOR_FUNCTION_" + id, "vendor function " + id + " (unnamed)");
                    e.val = String.valueOf(v);
                    found.add(e);
                }
            }
            h.post(new Runnable() { public void run() {
                for (Entry e : found) { if (byKey.containsKey("1:" + e.id + ":0")) continue; all.add(e); byKey.put("1:" + e.id + ":0", e); }
                style(tScan, "Found " + found.size() + " more", found.size() > 0);
                applyFilter();
            }});
        }}, "h6dash-scan").start();
    }

    // ------------------------------------------------------------------ assign dialog
    private void assign(final Entry e) {
        if (car.moving()) {
            try { H6Dialog.toast(ctx, "You can do this once the car is parked", false); } catch (Throwable ignore) {}
            return;
        }
        final String[] items = new String[Slots.LABELS.length];
        for (int i = 0; i < items.length; i++) items[i] = Slots.LABELS[i] + " (" + Slots.UNITS[i] + ")";
        try {
            new H6Dialog.Builder(ctx)
                    .setTitle("Use " + e.name + " for")
                    .setItems(items, new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int which) { scale(e, which); }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { /* no dialog support: ignore */ }
    }

    private void scale(final Entry e, final int slot) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(24 * ui.s);
        box.setPadding(pad, pad / 2, pad, 0);
        TextView info = new TextView(ctx);
        info.setText("Current raw value: " + e.val + "\nShown value = raw × factor + offset.\nExamples: Kelvin×10 → factor 0.1, offset −273.15. kPa absolute boost → factor 0.01, offset −1.013.");
        box.addView(info);
        final EditText f = new EditText(ctx);
        f.setHint("Factor (1)");
        f.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        box.addView(f);
        final EditText o = new EditText(ctx);
        o.setHint("Offset (0)");
        o.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        box.addView(o);
        try {
            new H6Dialog.Builder(ctx)
                    .setTitle(Slots.LABELS[slot] + " from " + e.name)
                    .setView(box)
                    .setPositiveButton("Use it", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                            double fac = parse(f.getText().toString(), 1), off = parse(o.getText().toString(), 0);
                            Slots.set(car.prefs, slot, new Slots.Map(e.kind == 0 ? "p" : "f", e.id, e.area, fac, off));
                            buildSlots(); onPrefsChanged.run();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { }
    }

    static double parse(String s, double def) {
        try { return s == null || s.trim().isEmpty() ? def : Double.parseDouble(s.trim().replace(',', '.')); }
        catch (Throwable t) { return def; }
    }

    // ------------------------------------------------------------------ list adapter
    private final class Adapter extends BaseAdapter {
        public int getCount() { return shownList.size(); }
        public Object getItem(int i) { return shownList.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View cv, ViewGroup parent) {
            Holder hd;
            if (cv == null) {
                LinearLayout r = ui.row();
                r.setPadding(ui.px(12), ui.px(12), ui.px(12), ui.px(12));
                hd = new Holder();
                hd.name = ui.text("", 18, Pal.TEXT, Draw.MED);
                hd.name.setSingleLine(true);
                hd.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                r.addView(hd.name, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
                hd.sub = ui.text("", 15, Pal.DIM, Draw.MED);
                hd.sub.setSingleLine(true);
                hd.sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                r.addView(hd.sub, new LinearLayout.LayoutParams(ui.px(COL_ID), Ui.WRAP));
                hd.val = ui.text("", 19, Pal.TEXT, Draw.MED);
                hd.val.setGravity(Gravity.END);
                hd.val.setSingleLine(true);
                hd.val.setEllipsize(android.text.TextUtils.TruncateAt.END);
                r.addView(hd.val, new LinearLayout.LayoutParams(ui.px(COL_VAL), Ui.WRAP));
                LinearLayout gw = ui.row();
                gw.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                hd.gauge = ui.text("", 13, Pal.GREEN, Draw.MED);
                hd.gauge.setPadding(ui.px(12), ui.px(5), ui.px(12), ui.px(5));
                gw.addView(hd.gauge);
                r.addView(gw, new LinearLayout.LayoutParams(ui.px(COL_GAUGE), Ui.WRAP));
                r.setTag(hd);
                cv = r;
            } else hd = (Holder) cv.getTag();
            Entry e = shownList.get(i);
            hd.name.setText(e.name);
            String sub = e.sub;
            if (e.mark != null && e.changed()) sub = "was " + e.mark + " · " + sub;
            hd.sub.setText(sub);
            hd.val.setText(e.val);
            boolean ch = e.changed();
            hd.val.setTextColor(ch ? Pal.AMB2 : "—".equals(e.val) ? Pal.FAINT : Pal.TEXT);
            String g = gaugeOf(e);
            hd.gauge.setText(g == null ? "+ add" : g);
            hd.gauge.setTextColor(g == null ? Pal.FAINT : Pal.GREEN);
            hd.gauge.setBackground(g == null ? null : ui.box(Pal.OK_FILL, 0, 14, 0));
            cv.setBackground(ch ? ui.box(Pal.AMB_ROW, 0, 10, 0) : null);
            return cv;
        }
    }

    static final float COL_ID = 300, COL_VAL = 240, COL_GAUGE = 170;

    /** The gauge this signal feeds, if the driver assigned it to one. */
    private String gaugeOf(Entry e) {
        String src = e.kind == 0 ? "p" : "f";
        for (int k = 0; k < Slots.KEYS.length; k++) {
            Slots.Map m = Slots.get(car.prefs, k);
            if (m != null && m.src.equals(src) && m.id == e.id && m.area == e.area) return Slots.LABELS[k];
        }
        return null;
    }

    private static final class Holder { TextView name, sub, val, gauge; }

    static String r1(double v) { return Double.isNaN(v) || Double.isInfinite(v) ? "-" : String.format(java.util.Locale.US, "%.1f", v); }
}
