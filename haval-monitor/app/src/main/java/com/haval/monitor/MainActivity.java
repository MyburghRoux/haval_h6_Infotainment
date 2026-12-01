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
    private AptivBridge aptiv;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private List<CarBridge.Prop> props = new ArrayList<>();

    private TextView status;
    private ScrollView scroll;
    private LinearLayout body;
    // REAL control via the APTIV vendor APIs (AptivCarHvacFunction /
    // AptivCarSettingFunction) — the path the car's own app uses. The standard
    // android.car HVAC props are a decoupled layer; writes there do nothing.

    // HVAC toggles: {actionCode, label, mirrorPropId, mirrorArea}  (mirror = a
    // standard prop that reflects the real state for read-back; 0 = none)
    static final Object[][] HVAC_TOGGLES = {
            {7, "HVAC power", 354419984, 117},
            {2, "A/C", 354419973, 117},
            {3, "Auto", 354419978, 117},
            {4, "Recirculate", 354419976, 117},
            {5, "Dual zone", 354419977, 117},
            {10, "Front defrost", 320865540, 1},
            {11, "Rear defrost", 0, 0},
    };
    // HVAC steppers: {fn, label, mirrorPropId, mirrorArea, minIdx, maxIdx}
    static final Object[][] HVAC_STEPPERS = {
            {38, "Driver temperature", 624959549, 49, 0, 32},    // idx; °C = 16 + 0.5*idx
            {39, "Passenger temperature", 624959550, 68, 0, 32},
            {40, "Fan speed", 356517120, 117, 0, 7},
    };
    // AptivCarSettingFunction: {functionId, label, min, max}
    static final Object[][] SETTING_CONTROLS = {
            {64, "Seat heat — driver", 0, 3},
            {65, "Seat heat — passenger", 0, 3},
            {66, "Seat vent — driver", 0, 3},
            {67, "Seat vent — passenger", 0, 3},
            {149, "Steering-wheel heat", 0, 1},
    };

    // Live telemetry read via AptivCarSettingFunction.getVehicleFunctionValue(id).
    // {fnId, "label"}
    static final Object[][] TELE_DRIVETRAIN = {
            {193, "Front axle torque"},
            {194, "Rear axle torque"},
            {191, "Front diff lock"},
            {188, "Centre diff lock"},
            {190, "Rear diff lock"},
            {186, "Barometer"},
    };
    static final Object[][] TELE_TYRES = {
            {160, "Tyre FL pressure"}, {161, "Tyre FR pressure"},
            {162, "Tyre RL pressure"}, {163, "Tyre RR pressure"},
            {164, "Tyre FL temp"}, {165, "Tyre FR temp"},
            {166, "Tyre RL temp"}, {167, "Tyre RR temp"},
    };
    static final Object[][] TELE_BATTERY = {
            {225, "Battery SOC"},
            {227, "SOC / SOH / SUL"},
    };

    private Button tabLive, tabControl, tabAll, tabInfo;
    private int tab = 0; // 0 live, 1 control, 2 all, 3 info

    private final List<Runnable> liveUpdaters = new ArrayList<>(); // LIVE tab refreshers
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
        aptiv = new AptivBridge(getApplicationContext());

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
            final String ast = aptiv.connect();
            ui.post(new Runnable() { public void run() {
                props = list;
                status.setText(st + " · " + list.size() + " props · " + ast);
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
        liveUpdaters.clear(); allRows.clear(); controls.clear();
        if (tab == 0) buildLive();
        else if (tab == 1) buildControl();
        else if (tab == 2) buildAll();
        else buildInfo();
        scroll.scrollTo(0, 0);
    }

    // ---- LIVE ----
    private void buildLive() {
        if (!bridge.isConnected()) { body.addView(note("Car service not connected yet…")); return; }

        if (aptiv.isReady()) {
            // HERO — live power split
            LinearLayout hero = roundedCard(18);
            final PowerSplitView psv = new PowerSplitView(this);
            psv.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(210)));
            hero.addView(psv);
            body.addView(hero);
            liveUpdaters.add(new Runnable() { public void run() {
                final Integer f = aptiv.getVehicleFunctionValue(193);
                final Integer r = aptiv.getVehicleFunctionValue(194);
                ui.post(new Runnable() { public void run() {
                    psv.setTorque(f == null ? 0 : f, r == null ? 0 : r);
                }});
            }});

            // TYRES — 2×2 corner tiles (pressure + temp)
            body.addView(sectionTitle("Tyres"));
            LinearLayout tr1 = tileRow();
            tr1.addView(tyreTile("Front left", 160, 164)); tr1.addView(tileGap());
            tr1.addView(tyreTile("Front right", 161, 165)); body.addView(tr1);
            LinearLayout tr2 = tileRow();
            tr2.addView(tyreTile("Rear left", 162, 166)); tr2.addView(tileGap());
            tr2.addView(tyreTile("Rear right", 163, 167)); body.addView(tr2);

            // DIFFS + BATTERY
            body.addView(sectionTitle("Drivetrain & battery"));
            LinearLayout dr1 = tileRow();
            dr1.addView(tile("Front diff", new Reader() { public String read() { return diffStr(191); }}, null));
            dr1.addView(tileGap());
            dr1.addView(tile("Centre diff", new Reader() { public String read() { return diffStr(188); }}, null));
            dr1.addView(tileGap());
            dr1.addView(tile("Rear diff", new Reader() { public String read() { return diffStr(190); }}, null));
            body.addView(dr1);
            LinearLayout dr2 = tileRow();
            dr2.addView(tile("Barometer", new Reader() { public String read() { return aInt(186); }}, null));
            dr2.addView(tileGap());
            dr2.addView(tile("Battery SOC", new Reader() { public String read() { return aInt(225); }}, null));
            body.addView(dr2);
        } else {
            body.addView(note("Live telemetry loading… (power split, tyres, battery)"));
        }

        // POWERTRAIN — CarProperty tiles, 2 per row
        java.util.Set<Integer> have = new java.util.HashSet<>();
        for (CarBridge.Prop p : props) have.add(p.id);
        final List<View> ptiles = new ArrayList<>();
        for (Object[] row : LIVE) {
            final int id = (Integer) row[0];
            if (!have.contains(id)) continue;
            final int area = areaOf(id);
            final String unit = (String) row[2];
            ptiles.add(tile((String) row[1], new Reader() { public String read() {
                String v = bridge.read(id, area);
                if (v.startsWith("ERR") || v.equals("null")) return "—";
                return v + (unit.isEmpty() ? "" : " " + unit);
            }}, null));
        }
        if (!ptiles.isEmpty()) {
            body.addView(sectionTitle("Powertrain"));
            for (int i = 0; i < ptiles.size(); i += 2) {
                LinearLayout r = tileRow();
                r.addView(ptiles.get(i));
                r.addView(tileGap());
                if (i + 1 < ptiles.size()) r.addView(ptiles.get(i + 1));
                else { View sp = new View(this); sp.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f)); r.addView(sp); }
                body.addView(r);
            }
        }
        updateLive();
    }

    private View tyreTile(String corner, final int pFn, final int tFn) {
        return tile(corner,
                new Reader() { public String read() {
                    Integer v = aptiv.getVehicleFunctionValue(pFn);
                    return v == null ? "—" : String.format(java.util.Locale.US, "%.2f bar", v / 100000f);
                }},
                new Reader() { public String read() {
                    Integer v = aptiv.getVehicleFunctionValue(tFn);
                    return v == null ? "" : ("tread " + v + "°");
                }});
    }

    private String diffStr(int fn) {
        Integer v = aptiv.getVehicleFunctionValue(fn);
        return v == null ? "—" : (v == 0 ? "OPEN" : "LOCKED");
    }
    private String aInt(int fn) {
        Integer v = aptiv.getVehicleFunctionValue(fn);
        return v == null ? "—" : String.valueOf(v);
    }

    private void updateLive() {
        final List<Runnable> us = new ArrayList<>(liveUpdaters);
        new Thread(new Runnable() { public void run() {
            for (Runnable r : us) { try { r.run(); } catch (Throwable ignore) {} }
        }}).start();
    }

    // ---- modern tile / card helpers ----
    private float density() { return getResources().getDisplayMetrics().density; }

    private android.graphics.drawable.GradientDrawable panel(int top, int bottom, float radiusDp) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{top, bottom});
        g.setCornerRadius(radiusDp * density());
        g.setStroke(Math.max(1, (int) density()), LINE);
        return g;
    }

    private LinearLayout roundedCard(int radiusDp) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(panel(0xFF1B0D12, 0xFF120A0E, radiusDp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        l.setLayoutParams(lp);
        l.setPadding(dp(14), dp(12), dp(14), dp(12));
        return l;
    }

    private LinearLayout tileRow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        r.setLayoutParams(lp);
        return r;
    }

    private View tileGap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        return v;
    }

    /** A rounded stat tile (weight 1) with a title, big value, optional sub. */
    private View tile(String title, final Reader valueR, final Reader subR) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setBackground(panel(0xFF1E0F14, 0xFF150B0F, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t.setLayoutParams(lp);
        t.setPadding(dp(14), dp(11), dp(14), dp(12));
        TextView tt = new TextView(this);
        tt.setText(title.toUpperCase()); tt.setTextColor(DIM); tt.setTextSize(10.5f);
        tt.setLetterSpacing(0.07f);
        final TextView val = new TextView(this);
        val.setText("…"); val.setTextColor(TEXT); val.setTextSize(23);
        val.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        val.setPadding(0, dp(3), 0, 0);
        t.addView(tt); t.addView(val);
        final TextView sub;
        if (subR != null) {
            sub = new TextView(this);
            sub.setTextColor(ROSE); sub.setTextSize(11.5f); sub.setTypeface(Typeface.MONOSPACE);
            t.addView(sub);
        } else sub = null;
        liveUpdaters.add(new Runnable() { public void run() {
            final String v = valueR.read();
            final String s = subR == null ? null : subR.read();
            ui.post(new Runnable() { public void run() {
                val.setText(v);
                val.setTextColor(v.equals("—") ? DIM : TEXT);
                if (sub != null) sub.setText(s);
            }});
        }});
        return t;
    }

    private int areaOf(int id) {
        for (CarBridge.Prop p : props) if (p.id == id) return p.firstArea();
        return 0;
    }

    // ---- CONTROL (REAL writes via the APTIV vendor APIs) ----
    private interface Reader { String read(); }      // returns display string
    private interface Writer { String write(); }      // performs write, returns status
    private final class ControlEntry {
        final TextView cur; final Reader reader;
        ControlEntry(TextView cur, Reader reader) { this.cur = cur; this.reader = reader; }
    }

    private CarBridge.Prop byId(int id) {
        for (CarBridge.Prop p : props) if (p.id == id) return p;
        return null;
    }

    private void buildControl() {
        if (!bridge.isConnected()) { body.addView(note("Car service not connected yet…")); return; }
        body.addView(note("Writes go to the REAL vehicle via the Aptiv API. Do these parked, "
                + "engine off. Each change reads back from the car."));
        if (!aptiv.isReady()) body.addView(note("⚠ Aptiv API not ready — see the status line. "
                + "Controls will error until it connects."));

        body.addView(sectionTitle("Climate"));
        for (Object[] t : HVAC_TOGGLES)
            body.addView(hvacToggleCard((Integer) t[0], (String) t[1], (Integer) t[2], (Integer) t[3]));
        for (Object[] s : HVAC_STEPPERS)
            body.addView(hvacStepperCard((Integer) s[0], (String) s[1], (Integer) s[2], (Integer) s[3],
                    (Integer) s[4], (Integer) s[5]));

        body.addView(sectionTitle("Seats & comfort"));
        for (Object[] c : SETTING_CONTROLS)
            body.addView(settingCard((Integer) c[0], (String) c[1], (Integer) c[2], (Integer) c[3]));

        updateControl();
    }

    // --- HVAC toggle: Aptiv setHvacFunctionAction(action,on); read-back via mirror prop ---
    private View hvacToggleCard(final int action, String label, final int mirrorProp, final int mirrorArea) {
        final Reader reader = new Reader() { public String read() {
            return mirrorProp == 0 ? "—" : bridge.read(mirrorProp, mirrorArea);
        }};
        LinearLayout card = ctlCardTop(label, "aptiv action " + action
                + (mirrorProp != 0 ? " · mirror " + CarBridge.nameFor(mirrorProp) : ""));
        final TextView cur = (TextView) card.getTag();
        LinearLayout ctl = row(); ctl.setPadding(0, dp(10), 0, 0);
        ctl.addView(ctlButton("OFF", new View.OnClickListener() { public void onClick(View v) {
            send(cur, reader, new Writer() { public String write() { return aptiv.hvacAction(action, false); }});
        }}));
        ctl.addView(spacer());
        ctl.addView(ctlButton("ON", new View.OnClickListener() { public void onClick(View v) {
            send(cur, reader, new Writer() { public String write() { return aptiv.hvacAction(action, true); }});
        }}));
        card.addView(ctl);
        controls.add(new ControlEntry(cur, reader));
        return card;
    }

    // --- HVAC stepper: Aptiv setHvacFunctionValue(fn, idx); temp shown in °C ---
    private View hvacStepperCard(final int fn, String label, final int mirrorProp, final int mirrorArea,
                                 final int minIdx, final int maxIdx) {
        final boolean isTemp = (fn == 38 || fn == 39);
        final Reader reader = new Reader() { public String read() {
            String raw = bridge.read(mirrorProp, mirrorArea);
            try {
                int idx = Integer.parseInt(raw.replaceAll("[^0-9\\-]", ""));
                return isTemp ? (16f + 0.5f * idx) + "°C" : ("level " + idx);
            } catch (Exception e) { return raw; }
        }};
        LinearLayout card = ctlCardTop(label, "aptiv value fn " + fn + " · idx " + minIdx + "–" + maxIdx
                + " · mirror " + CarBridge.nameFor(mirrorProp));
        final TextView cur = (TextView) card.getTag();
        LinearLayout ctl = row(); ctl.setPadding(0, dp(10), 0, 0);
        ctl.addView(ctlButton("−", new View.OnClickListener() { public void onClick(View v) {
            stepHvac(fn, mirrorProp, mirrorArea, -1, minIdx, maxIdx, cur, reader);
        }}));
        ctl.addView(spacer());
        ctl.addView(ctlButton("+", new View.OnClickListener() { public void onClick(View v) {
            stepHvac(fn, mirrorProp, mirrorArea, +1, minIdx, maxIdx, cur, reader);
        }}));
        card.addView(ctl);
        controls.add(new ControlEntry(cur, reader));
        return card;
    }

    private void stepHvac(final int fn, final int mirrorProp, final int mirrorArea, final int delta,
                          final int minIdx, final int maxIdx, final TextView cur, final Reader reader) {
        new Thread(new Runnable() { public void run() {
            int idx;
            try { idx = Integer.parseInt(bridge.read(mirrorProp, mirrorArea).replaceAll("[^0-9\\-]", "")); }
            catch (Exception e) { idx = minIdx; }
            int nv = Math.max(minIdx, Math.min(maxIdx, idx + delta));
            final String res = aptiv.hvacValue(fn, nv);
            postBack(cur, reader, res);
        }}).start();
    }

    // --- AptivCarSettingFunction stepper: setVehicleFunctionValue(id,val) ---
    private View settingCard(final int id, String label, final int min, final int max) {
        final Reader reader = new Reader() { public String read() {
            Integer v = aptiv.getVehicleFunctionValue(id);
            return v == null ? "—" : String.valueOf(v);
        }};
        LinearLayout card = ctlCardTop(label, "aptiv fn " + id + " · " + min + "–" + max);
        final TextView cur = (TextView) card.getTag();
        LinearLayout ctl = row(); ctl.setPadding(0, dp(10), 0, 0);
        ctl.addView(ctlButton("−", new View.OnClickListener() { public void onClick(View v) {
            stepSetting(id, min, max, -1, cur, reader);
        }}));
        ctl.addView(spacer());
        ctl.addView(ctlButton("+", new View.OnClickListener() { public void onClick(View v) {
            stepSetting(id, min, max, +1, cur, reader);
        }}));
        card.addView(ctl);
        controls.add(new ControlEntry(cur, reader));
        return card;
    }

    private void stepSetting(final int id, final int min, final int max, final int delta,
                             final TextView cur, final Reader reader) {
        new Thread(new Runnable() { public void run() {
            Integer c = aptiv.getVehicleFunctionValue(id);
            int base = c == null ? min : c;
            int nv = Math.max(min, Math.min(max, base + delta));
            final String res = aptiv.setVehicleFunctionValue(id, nv);
            postBack(cur, reader, res);
        }}).start();
    }

    /** Run a write on a bg thread, then read back and toast. */
    private void send(final TextView cur, final Reader reader, final Writer writer) {
        new Thread(new Runnable() { public void run() {
            final String res = writer.write();
            postBack(cur, reader, res);
        }}).start();
    }

    private void postBack(final TextView cur, final Reader reader, final String res) {
        try { Thread.sleep(250); } catch (InterruptedException ignore) {}   // let the car propagate
        final String back = reader.read();
        ui.post(new Runnable() { public void run() { cur.setText(back); toast(res); }});
    }

    private LinearLayout ctlCardTop(String label, String metaText) {
        LinearLayout card = card();
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = row(); top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView l = new TextView(this);
        l.setText(label); l.setTextColor(TEXT); l.setTextSize(16);
        TextView meta = new TextView(this);
        meta.setText(metaText); meta.setTextColor(DIM); meta.setTextSize(11);
        meta.setTypeface(Typeface.MONOSPACE);
        left.addView(l); left.addView(meta);
        TextView cur = new TextView(this);
        cur.setText("…"); cur.setTextColor(ROSE); cur.setTextSize(22);
        cur.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        cur.setGravity(Gravity.END);
        top.addView(left); top.addView(cur);
        card.addView(top);
        card.setTag(cur);   // expose the value view to the caller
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

    private void updateControl() {
        final List<ControlEntry> es = new ArrayList<>(controls);
        new Thread(new Runnable() { public void run() {
            for (final ControlEntry e : es) {
                final String v = e.reader.read();
                ui.post(new Runnable() { public void run() {
                    e.cur.setText(v);
                    e.cur.setTextColor(v.startsWith("ERR") || v.equals("null") || v.equals("—") ? DIM : ROSE);
                }});
            }
        }}).start();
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
