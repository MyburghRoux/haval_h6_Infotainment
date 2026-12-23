package com.haval.h6dash;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * "Test": every car function the head unit's library knows (TestFns, generated from the 2026-12-16
 * dump), each with its live value and the value's name. Functions with decoded values get buttons;
 * a value goes out on the second tap, only with Controls and Test writes both on, and only while
 * parked (windows and roof any time). Status-only and blocked rows show why.
 */
final class TestPage extends Page {
    static final long CONFIRM_MS = 5000, READ_MS = 1000;

    private final Context ctx;
    private final Car car;
    private Ui ui;
    private View root;
    private ListView lv;
    private Adapter adapter;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "h6dash-test-read"); t.setDaemon(true); return t; }
    });

    /** What the car says for each row: value (null: none) and why there's none. */
    static final class Live {
        volatile Integer value; volatile String text; volatile String note; volatile boolean absent;
        /** The text when Mark was tapped (null: not marked). */
        volatile String mark;
        boolean changed() { return mark != null && text != null && !mark.equals(text); }
    }
    private final Map<TestTable.Row, Live> live = new HashMap<TestTable.Row, Live>();
    /** List items: a group title (String) or a row. */
    private final List<Object> shown = new ArrayList<Object>();
    private String filter = "";
    boolean fittedOnly = true, changedOnly;
    private volatile boolean visible, reading, scanned;

    /** The value waiting for its second tap. */
    TestTable.Row pendRow; int pendValue; long pendAt;
    /** The row last sent from, which shows what came of it. */
    private TestTable.Row sentRow; private long sentAt;
    /** Stepper values not sent yet, per row. */
    private final Map<TestTable.Row, Integer> stepVal = new HashMap<TestTable.Row, Integer>();

    private TextView tControls, tArm, tFitted, tCount, tLast, tSpeed, tMark, tChanged, tRec, tFast, tLog;
    final SignalRecorder recorder;

    TestPage(Context ctx, Car car) {
        super("Test");
        this.ctx = ctx; this.car = car;
        for (TestTable.Row r : TestTable.ROWS) live.put(r, new Live());
        recorder = new SignalRecorder(ctx, car, this);
    }

    @Override boolean hasView() { return true; }

    @Override View view(Ui u) {
        if (root != null && ui != null && ui.same(u)) return root;
        ui = u;
        lv = new ListView(ctx);
        lv.setDivider(null);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0));
        lv.setItemsCanFocus(true);
        // one card holding the whole list, as on the concept board (2026-12-18)
        lv.setBackground(ui.box(Pal.CARD, Pal.EDGE, 24, 1));
        lv.setPadding(ui.px(24), ui.px(14), ui.px(24), ui.px(12));
        lv.setClipToPadding(false);
        adapter = new Adapter();
        lv.setAdapter(adapter);
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int s) { if (s == SCROLL_STATE_IDLE) readSoon(); }
            public void onScroll(AbsListView v, int a, int b, int c) {}
        });
        LinearLayout row = ui.row();
        row.setGravity(Gravity.TOP);
        row.addView(lv, new LinearLayout.LayoutParams(0, Ui.MATCH, 1f));
        row.addView(ui.gap(16, 1));
        android.widget.ScrollView side = new android.widget.ScrollView(ctx);
        side.setVerticalScrollBarEnabled(false);
        side.addView(side(), new android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        row.addView(side, new LinearLayout.LayoutParams(ui.px(470), Ui.MATCH));
        root = row;
        applyFilter();
        sync();
        return row;
    }

    // ------------------------------------------------------------------ side panel
    private View side() {
        LinearLayout box = ui.card("TEST");
        TextView intro = ui.text("Every car function in the head unit's library, with live values and the names the car's "
                + "own software gives them. A value is sent on the second tap, only with both switches on and the car "
                + "parked (windows and roof any time). Untested on the car: check each one by hand.", 15, Pal.DIM, Draw.REG);
        intro.setPadding(0, ui.px(12), 0, ui.px(14));
        intro.setLineSpacing(0, 1.15f);
        tLast = ui.text("", 16, Pal.TEXT, Draw.MED);   // at the top: it was below everything, off the screen
        tLast.setPadding(0, ui.px(10), 0, 0);
        box.addView(tLast);
        // GWM's cluster designs this model isn't offered (driver, 2026-12-23)
        TextView ch = ui.caps("CLUSTER THEMES, PARKED");
        ch.setPadding(0, ui.px(12), 0, ui.px(8));
        box.addView(ch);
        LinearLayout cl = ui.row();
        for (final int id : Controls.TRY_THEMES) half(cl, Controls.clusterName(id), new View.OnClickListener() { public void onClick(View v) { car.controls.tryClusterTheme(id); clusterTick(); } });
        box.addView(cl, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        LinearLayout ck = ui.row();
        half(ck, "Keep", new View.OnClickListener() { public void onClick(View v) { car.controls.keepClusterTheme(); clusterTick(); } });
        half(ck, "Back to mine", new View.OnClickListener() { public void onClick(View v) { car.controls.clusterBack(); clusterTick(); } });
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        kp.topMargin = ui.px(10);
        box.addView(ck, kp);
        tCluster = ui.text(CLUSTER_HOW, 15, Pal.DIM, Draw.MED);
        tCluster.setPadding(0, ui.px(8), 0, 0);
        box.addView(tCluster);
        box.addView(intro);
        tControls = button(box, new View.OnClickListener() { public void onClick(View v) {
            car.controls.setEnabled(!car.controls.enabled()); sync();
        }});
        tArm = button(box, new View.OnClickListener() { public void onClick(View v) {
            car.controls.testArmed = !car.controls.testArmed;
            pendRow = null;
            L.i("control: test writes " + (car.controls.testArmed ? "on" : "off"));
            sync(); refreshVisible();
        }});
        tFitted = button(box, new View.OnClickListener() { public void onClick(View v) {
            fittedOnly = !fittedOnly; applyFilter(); sync();
        }});
        LinearLayout marks = ui.row();
        tMark = half(marks, "Mark values", new View.OnClickListener() { public void onClick(View v) { mark(); } });
        tChanged = half(marks, "", new View.OnClickListener() { public void onClick(View v) {
            changedOnly = !changedOnly; applyFilter(); sync();
        }});
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        mp.topMargin = ui.px(10);
        box.addView(marks, mp);
        // Diagnostic logging (2026-12-19): off by default; Send logs and decoding need it on
        tLog = button(box, new View.OnClickListener() { public void onClick(View v) {
            L.set(car.prefs, !L.on);
            sync();
        }});
        tRec = button(box, new View.OnClickListener() { public void onClick(View v) {
            if (recorder.running()) recorder.stop(); else recorder.start();
            sync();
        }});
        tFast = button(box, new View.OnClickListener() { public void onClick(View v) {
            if (recorder.running()) recorder.stop(); else recorder.start(true);
            sync();
        }});
        EditText search = new EditText(ctx);
        search.setHint("Search: name, group or number");
        search.setSingleLine(true);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(Draw.legible(17)));
        search.setTextColor(Pal.TEXT);
        search.setHintTextColor(Pal.FAINT);
        search.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
        search.setPadding(ui.px(16), ui.px(12), ui.px(16), ui.px(12));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { filter = e.toString().trim().toLowerCase(Locale.US); applyFilter(); }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        sp.topMargin = ui.px(10);
        box.addView(search, sp);
        tCount = ui.text("", 14, Pal.FAINT, Draw.REG);
        tCount.setPadding(0, ui.px(10), 0, 0);
        box.addView(tCount);
        tSpeed = ui.text("", 15, Pal.DIM, Draw.MED);
        tSpeed.setPadding(0, ui.px(14), 0, 0);
        box.addView(tSpeed);
        return box;
    }

    private static final String CLUSTER_HOW = "Shows on the cluster for 20 seconds, then yours comes back. Check speed, warning lights and indicators before Keep.";
    private TextView tCluster;
    private final Runnable clusterTicker = new Runnable() { public void run() { clusterTick(); } };
    private void clusterTick() {
        if (tCluster == null) return;
        Controls k = car.controls;
        long left = (k.tryUntil - System.currentTimeMillis() + 999) / 1000;
        boolean mine = k.last.startsWith("Cluster ");
        tCluster.setText((mine ? k.last + "." : CLUSTER_HOW) + (k.tryId != 0 && !k.tryKept && left > 0 && k.lastOk > 0 && mine ? " Back in " + left + " s." : ""));
        tCluster.removeCallbacks(clusterTicker);
        if ((k.tryId != 0 && !k.tryKept) || System.currentTimeMillis() - k.lastAt < 12000) tCluster.postDelayed(clusterTicker, 500);
    }

    private TextView half(LinearLayout row, String t, View.OnClickListener l) {
        TextView b = ui.button(t, false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.WRAP, 1f);
        if (row.getChildCount() > 0) p.leftMargin = ui.px(10);
        row.addView(b, p);
        return b;
    }

    /** Remember every value now, so the ones that move when something is done on the car stand out. */
    void mark() {
        for (Live l : live.values()) l.mark = l.text;
        L.i("test: values marked");
        tMark.setText("Marked: do something, then Changed");
        applyFilter();
    }

    private TextView button(LinearLayout box, View.OnClickListener l) {
        TextView b = ui.button("", false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        p.topMargin = ui.px(10);
        box.addView(b, p);
        return b;
    }

    /** Side panel text and lit states. */
    void sync() {
        if (tControls == null) return;
        boolean on = car.controls.enabled(), armed = car.controls.testArmed;
        tControls.setText(on ? "Controls ON (tap to turn off)" : "Controls OFF");
        ui.lit(tControls, on);
        tArm.setText(armed ? "Test writes ON (tap to turn off)" : "Test writes OFF");
        ui.lit(tArm, armed);
        tFitted.setText(fittedOnly ? "Showing: on this car (tap for all)" : "Showing: all functions");
        tChanged.setText(changedOnly ? "Changed only: ON" : "Changed only");
        ui.lit(tChanged, changedOnly);
        boolean rf = recorder.running() && recorder.fast(), ra = recorder.running() && !recorder.fast();
        tRec.setText(ra ? "Recording all signals: " + recorder.status() + " (tap to stop)" : "Record all signals (for decoding)");
        ui.lit(tRec, ra);
        tLog.setText(L.on ? "Diagnostic logging ON: log and drive file kept (tap to turn off)" : "Diagnostic logging OFF (tap to keep a log for fault finding)");
        ui.lit(tLog, L.on);
        tFast.setText(rf ? "Fast drivetrain recording: " + recorder.status() + " (tap to stop)" : "Fast drivetrain recording (AWD, gearbox, ABS)");
        ui.lit(tFast, rf);
        int rows = 0;
        for (Object o : shown) if (o instanceof TestTable.Row) rows++;
        tCount.setText(rows + " of " + TestTable.ROWS.size() + " rows" + (scanned ? "" : " · checking which are on this car"));
        double v = car.speedKmh;
        tSpeed.setText(Double.isNaN(v) ? "Speed unknown: writes wait for the car's speed"
                : car.controls.parked() ? "Parked: test writes allowed" : String.format(Locale.US, "Moving (%.0f km/h): only windows and roof", v));
        Controls k = car.controls;
        if (k.lastAt != 0) {
            tLast.setText(k.last);
            tLast.setTextColor(k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB2 : Pal.RED);
        }
    }

    // ------------------------------------------------------------------ filtering
    void applyFilter() {
        shown.clear();
        String g = null;
        for (TestTable.Row r : TestTable.ROWS) {
            Live l = live.get(r);
            if (fittedOnly && l.absent) continue;
            if (changedOnly && !l.changed()) continue;
            if (!filter.isEmpty()) {
                String hay = (r.group + " " + r.label + " " + r.id() + " " + r.note).toLowerCase(Locale.US);
                if (!hay.contains(filter)) continue;
            }
            if (!r.group.equals(g)) { shown.add(r.group); g = r.group; }
            shown.add(r);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        sync();
    }

    /** The rows currently shown, for tests. */
    List<TestTable.Row> shownRows() {
        List<TestTable.Row> out = new ArrayList<TestTable.Row>();
        for (Object o : shown) if (o instanceof TestTable.Row) out.add((TestTable.Row) o);
        return out;
    }

    // ------------------------------------------------------------------ reading
    @Override void onShow() { visible = true; scanSoon(); loop.run(); }
    @Override void onHide() { visible = false; h.removeCallbacks(loop); pendRow = null; }

    private final Runnable loop = new Runnable() { public void run() {
        h.removeCallbacks(this);
        if (!visible) return;
        scanSoon();
        readSoon();
        sync();
        h.postDelayed(this, READ_MS);
    }};

    /** Once: which functions the car says aren't fitted, so they can be hidden. */
    private volatile boolean scanning;
    /** Until the car's state words are trusted: which functions the car says aren't fitted, so they can be hidden. */
    private void scanSoon() {
        if (scanned || scanning) return;
        scanning = true;
        reader.execute(new Runnable() { public void run() {
            try {
                for (TestTable.Row r : TestTable.ROWS) read(r);
                AptivBridge a = car.aptiv;
                scanned = a != null && a.ready() && a.stateWorks();
            } finally { scanning = false; }
            h.post(new Runnable() { public void run() { applyFilter(); } });
        }});
    }

    /** Values for the rows on screen. */
    void readSoon() {
        if (reading || lv == null) return;
        int first = Math.max(0, lv.getFirstVisiblePosition()), last = Math.min(shown.size() - 1, lv.getLastVisiblePosition() + 2);
        final List<TestTable.Row> rows = new ArrayList<TestTable.Row>();
        for (int i = first; i <= last && i < shown.size(); i++) if (shown.get(i) instanceof TestTable.Row) rows.add((TestTable.Row) shown.get(i));
        if (rows.isEmpty()) return;
        reading = true;
        reader.execute(new Runnable() { public void run() {
            try { for (TestTable.Row r : rows) read(r); }
            finally { reading = false; }
            h.post(new Runnable() { public void run() { refreshVisible(); } });
        }});
    }

    /** Read one row from the car (worker thread). */
    void read(TestTable.Row r) {
        Live l = live.get(r);
        try {
            if (r.kind == TestTable.VENDOR) {
                Object o = car.bridge.get(r.id, r.area);
                l.absent = o == null;
                l.value = o instanceof Integer ? (Integer) o : o instanceof Boolean ? (((Boolean) o) ? 1 : 0) : null;
                l.text = o == null ? "—" : decode(r, o);
                l.note = null;
                return;
            }
            if (r.kind == TestTable.KEY) {
                String s = android.provider.Settings.System.getString(car.context().getContentResolver(), r.key);
                Integer v = null;
                try { v = s == null ? null : Integer.valueOf(s.trim()); } catch (NumberFormatException ignore) {}
                l.value = v;
                l.text = s == null ? "not set" : v != null ? r.name(v) : s;
                l.note = null;
                return;
            }
            AptivBridge a = car.aptiv;
            if (a == null || !a.ready()) { l.value = null; l.text = "—"; l.note = "car not connected"; return; }
            Integer v = r.kind == TestTable.HVAC ? a.hvacValue(r.id) : a.value(r.id);
            String note = r.kind == TestTable.SETTING ? a.stateNote(r.id) : null;
            l.value = v;
            l.note = note;
            l.absent = "not on this car".equals(note) || r.group.startsWith("Hybrid");
            l.text = v == null ? "—" : r.name(v).equals(Integer.toString(v)) ? Integer.toString(v) : v + " = " + r.name(v);
        } catch (Throwable t) { l.value = null; l.text = "—"; l.note = CarBridge.why(t); }
    }

    /** A vendor value as text: raw, with the meaning where it is decoded. */
    static String decode(TestTable.Row r, Object o) {
        String raw = raw(o);
        if (r.id == Car.P_V_OUTSIDE && o instanceof Integer) {
            double c = Car.clusterOutsideC((Integer) o);
            return Double.isNaN(c) ? raw + " = no value" : raw + " = " + Draw.f1(c) + " °C";
        }
        if (r.id == Car.P_V_TELLTALE && o instanceof byte[]) {
            int w = Car.telltaleWord((byte[]) o);
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < Car.TELLTALES.length; i++) if ((w >> i & 1) != 0) s.append(s.length() > 0 ? ", " : "").append(Car.TELLTALES[i]);
            return raw + " = " + (s.length() == 0 ? "no lights" : s);
        }
        return raw;
    }

    static String raw(Object o) {
        if (o instanceof byte[]) {
            byte[] b = (byte[]) o;
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < b.length; i++) s.append(i > 0 && i % 4 == 0 ? " " : "").append(String.format(Locale.US, "%02x", b[i] & 0xFF));
            return s.length() == 0 ? "(empty)" : s.toString();
        }
        if (o instanceof int[]) return java.util.Arrays.toString((int[]) o);
        if (o instanceof float[]) return java.util.Arrays.toString((float[]) o);
        if (o instanceof long[]) return java.util.Arrays.toString((long[]) o);
        if (o instanceof Object[]) return java.util.Arrays.toString((Object[]) o);
        if (o instanceof Float) return Draw.f1((Float) o);
        return String.valueOf(o);
    }

    /** The row's value as shown, for the recorder. */
    String text(TestTable.Row r) { return live.get(r).text; }

    // ------------------------------------------------------------------ taps
    /** A value button: the first tap arms it, the second within 5 s sends it. */
    void press(TestTable.Row r, int v) {
        long now = System.currentTimeMillis();
        boolean off = !car.controls.testArmed || !car.controls.enabled();   // say so at the first tap
        if (off || pendRow == r && pendValue == v && now - pendAt < CONFIRM_MS) {
            pendRow = null; sentRow = r; sentAt = now;
            car.controls.test(r, v);
        } else {
            pendRow = r; pendValue = v; pendAt = now;
        }
        refreshVisible();
        sync();
        h.postDelayed(new Runnable() { public void run() { refreshVisible(); sync(); } }, CONFIRM_MS + 50);
        h.postDelayed(new Runnable() { public void run() { readSoon(); sync(); } }, 1500);
    }

    /** A stepper: the value to send next, from the last one picked or the car's. */
    int stepFrom(TestTable.Row r) {
        Integer s = stepVal.get(r);
        if (s != null) return s;
        Integer v = live.get(r).value;
        return v != null && v >= r.lo && v <= r.hi ? v : r.lo;
    }

    void step(TestTable.Row r, int dir) {
        int v = Math.max(r.lo, Math.min(r.hi, stepFrom(r) + dir * r.step));
        stepVal.put(r, v);
        pendRow = null;
        refreshVisible();
    }

    boolean pending(TestTable.Row r, int v) {
        return pendRow == r && pendValue == v && System.currentTimeMillis() - pendAt < CONFIRM_MS;
    }

    // ------------------------------------------------------------------ list
    private void refreshVisible() {
        if (lv == null) return;
        for (int i = 0; i < lv.getChildCount(); i++) {
            Object tag = lv.getChildAt(i).getTag();
            if (tag instanceof Holder) fill((Holder) tag);
        }
    }

    private static final class Holder {
        TestTable.Row row;
        TextView name, sub, val;
        LinearLayout buttons;
        final List<TextView> vb = new ArrayList<TextView>();
        final List<Integer> vv = new ArrayList<Integer>();
        TextView stepSend;
    }

    private void fill(Holder hd) {
        TestTable.Row r = hd.row;
        Live l = live.get(r);
        hd.val.setText(l.text == null ? "…" : l.text);
        hd.val.setTextColor(l.changed() ? Pal.AMB2 : l.text == null || "—".equals(l.text) ? Pal.FAINT : Pal.TEXT);
        StringBuilder sub = new StringBuilder(r.id());
        if (r.mode == TestTable.READ) sub.append("  ·  status only");
        if (r.mode == TestTable.BLOCKED) sub.append("  ·  not sent from here: ").append(r.note);
        else if (!r.note.isEmpty()) sub.append("  ·  ").append(r.note);
        if (l.note != null) sub.append("  ·  ").append(l.note);
        if (l.changed()) sub.append("  ·  was ").append(l.mark);
        Controls k = car.controls;
        boolean result = r == sentRow && k.lastAt >= sentAt && System.currentTimeMillis() - k.lastAt < 15000;
        hd.sub.setText(result ? k.last : sub);
        hd.sub.setTextColor(!result ? Pal.FAINT : k.lastOk > 0 ? Pal.GREEN : k.lastOk == 0 ? Pal.AMB2 : Pal.RED);
        for (int i = 0; i < hd.vb.size(); i++) {
            int v = hd.vv.get(i);
            TextView b = hd.vb.get(i);
            boolean cur = l.value != null && l.value == v, pend = pending(r, v);
            b.setText(pend ? "Send " + r.name(v) + "?" : r.name(v));
            ui.lit(b, cur || pend);
            if (pend) b.setBackground(ui.box(Pal.AMB_FILL, Pal.AMB2, 14, 2.5f));
        }
        if (hd.stepSend != null) {
            int v = stepFrom(r);
            boolean pend = pending(r, v);
            hd.stepSend.setText(pend ? "Send " + r.name(v) + "?" : "Set " + r.name(v));
            ui.lit(hd.stepSend, pend);
        }
    }

    private final class Adapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int i) { return shown.get(i); }
        public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return shown.get(i) instanceof String ? 0 : 1; }
        @Override public boolean isEnabled(int i) { return false; }

        public View getView(int i, View cv, ViewGroup parent) {
            Object o = shown.get(i);
            if (o instanceof String) {
                TextView t = cv instanceof TextView ? (TextView) cv : ui.caps("");
                t.setText(((String) o).toUpperCase(Locale.US));
                t.setPadding(ui.px(12), ui.px(i == 0 ? 8 : 26), 0, ui.px(10));
                t.setTextColor(Pal.AMB2);
                return t;
            }
            return row((TestTable.Row) o, i);
        }
    }

    /** One function: name, id and state, value, and its buttons. Built fresh, since the buttons differ. */
    private View row(final TestTable.Row r, int i) {
        Holder hd = new Holder();
        hd.row = r;
        LinearLayout box = ui.col();
        box.setPadding(ui.px(12), ui.px(14), ui.px(12), ui.px(14));
        // plain rows with a hairline under each (the card is the frame)
        android.graphics.drawable.GradientDrawable line = ui.box(Pal.EDGE, 0, 0, 0);
        android.graphics.drawable.LayerDrawable bg = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                line, ui.box(Pal.CARD, 0, 0, 0)});
        bg.setLayerInset(1, 0, 0, 0, Math.max(1, ui.px(1)));
        box.setBackground(bg);
        LinearLayout top = ui.row();
        LinearLayout names = ui.col();
        hd.name = ui.text(r.label, 17, r.mode == TestTable.WRITE ? Pal.TEXT : Pal.DIM, Draw.MED);
        hd.sub = ui.text("", 13, Pal.FAINT, Draw.REG);
        hd.sub.setPadding(0, ui.px(4), 0, 0);
        names.addView(hd.name); names.addView(hd.sub);
        top.addView(names, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        hd.val = ui.text("", 18, Pal.TEXT, Draw.REG);
        hd.val.setGravity(Gravity.END);
        hd.val.setSingleLine(r.kind != TestTable.VENDOR);
        top.addView(hd.val, new LinearLayout.LayoutParams(ui.px(r.kind == TestTable.VENDOR ? 520 : 360), Ui.WRAP));
        box.addView(top);
        if (r.mode == TestTable.WRITE) {
            LinearLayout btns = ui.row();
            btns.setPadding(0, ui.px(10), 0, 0);
            if (r.ranged()) {
                small(btns, "−", new View.OnClickListener() { public void onClick(View v) { step(r, -1); } });
                small(btns, "+", new View.OnClickListener() { public void onClick(View v) { step(r, 1); } });
                hd.stepSend = small(btns, "", new View.OnClickListener() { public void onClick(View v) { press(r, stepFrom(r)); } });
                TextView range = ui.text(r.name(r.lo) + " to " + r.name(r.hi), 13, Pal.FAINT, Draw.REG);
                range.setPadding(ui.px(8), 0, 0, 0);
                btns.addView(range);
            } else {
                for (final int v : r.buttons()) {
                    hd.vb.add(small(btns, r.name(v), new View.OnClickListener() { public void onClick(View x) { press(r, v); } }));
                    hd.vv.add(v);
                }
            }
            HorizontalScrollView hs = new HorizontalScrollView(ctx);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(btns);
            box.addView(hs);
        }
        box.setTag(hd);
        fill(hd);
        return box;
    }

    private TextView small(LinearLayout parent, String t, View.OnClickListener l) {
        TextView b = ui.text(t, 15, Pal.TEXT, Draw.MED);
        b.setGravity(Gravity.CENTER);
        b.setPadding(ui.px(16), ui.px(9), ui.px(16), ui.px(9));
        b.setMinWidth(ui.px(56));
        b.setBackground(ui.box(Pal.CARD2, Pal.EDGE, 14, 1));
        b.setClickable(true);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        p.rightMargin = ui.px(8);
        parent.addView(b, p);
        return b;
    }

    @Override void onData() { if (visible) h.post(new Runnable() { public void run() { sync(); } }); }
}
