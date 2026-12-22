package com.haval.h6dash;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * "Vehicle": the car's own vehicle settings, read live from the vendor API and
 * grouped like the car's settings app. Read-only; each group has a button that
 * opens that section of the car's own settings screen to change it.
 */
final class VehiclePage extends Page {
    // {title, deep-link action, ids...}
    private static final Object[][] GROUPS = {
            {"Driving", "com.gwmv3.vehicle.driving", new int[]{57, 58, 52, 48, 49, 51, 53, 50, 55, 56, 63}},
            // Expert Mode (user, 2026-12-17: "add it to vehicle tab"). The car's own Expert Mode screen,
            // with its warning, turns it on; H6 Dash never does that itself.
            {"Expert mode", "com.gwmv3.vehicle.expertmode", new int[]{Car.F_EXPERT_ON, Car.F_EXPERT_DRIVE, Car.F_STEERING, Car.F_ESP_MODE}},
            // no button: the car's off-road screen shows a Haval H7 here, and less than H6 Dash does (driver, 2026-12-22)
            {"Off-road", null, new int[]{294, 313, 151, 188, 189, 190, 191}},
            {"Lights", "com.gwmv3.vehicle.lightings", new int[]{27, 33, 36, 16, 17, 19, 20, 21, 22, 23, 24, 25, 32, 34, 35, 37, 38, 39, 40, 41, 42, 43, 44}},
            {"Comfort", "com.gwmv3.vehicle.comfort", new int[]{149, 146, 150, 152, 153, 147, 148, 145, 144}},
            {"Seats", "com.gwmv3.vehicle.seat", new int[]{64, 65, 66, 67, 68, 75}},
            {"Driver assist", "com.gwmv3.vehicle.intelligentdrive", new int[]{87, 89, 81, 80, 82, 83, 84, 85, 86, 88, 90, 91, 92, 96, 97, 98, 99, 100, 101, 102, 103, 104, 105, 106, 107, 108}},
            {"Head-up display", "com.gwmv3.vehicle.hud", new int[]{128, 129, 130, 131, 132}},
    };

    private final Context ctx;
    private final Car car;
    private final Launcher launcher;
    private View root;
    private Ui ui;
    private TextView summary, service, themeNote, projNote, cpBtn, aaBtn;
    private LinearLayout themeRow;
    private String themeKey = "";
    private final List<int[]> rowIds = new ArrayList<int[]>();
    private final List<TextView> rowVals = new ArrayList<TextView>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private volatile boolean shown, reading;

    VehiclePage(Context ctx, Car car, Launcher launcher) {
        super("Vehicle"); this.ctx = ctx; this.car = car; this.launcher = launcher;
    }

    @Override boolean hasView() { return true; }

    @Override View view(Ui u) {
        if (root != null && ui != null && ui.same(u)) return root;
        ui = u; rowIds.clear(); rowVals.clear();
        ScrollView sv = new ScrollView(ctx);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout body = u.col();
        summary = u.text("Reading the car's settings…", 16, Pal.DIM, Draw.MED);
        summary.setPadding(u.px(8), 0, 0, u.px(14));
        body.addView(summary);
        // Service, theme, projection and the automations moved to the Settings sub-tab (SettingsPage, 2026-12-17).
        // three columns of group cards; right-hand drive, so the first groups fill the right column
        LinearLayout cols = u.row();
        cols.setGravity(Gravity.TOP);
        LinearLayout[] col = {u.col(), u.col(), u.col()};   // left, middle, right
        for (int i = 0; i < 3; i++) {
            if (i > 0) cols.addView(u.gap(16, 1));
            cols.addView(col[i], new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        }
        int[] heights = {0, 0, 0};
        int[] order = {2, 1, 0};
        for (Object[] g : GROUPS) {
            int[] ids = (int[]) g[2];
            int best = order[0];
            for (int k : order) if (heights[k] < heights[best]) best = k;
            heights[best] += ids.length + 3;
            col[best].addView(group((String) g[0], (String) g[1], ids));
        }
        body.addView(cols);
        TextView foot = u.text("Shown read-only. To change a setting, use Open in car on its group.", 15, Pal.FAINT, Draw.MED);
        foot.setPadding(u.px(8), u.px(6), 0, u.px(10));
        body.addView(foot);
        sv.addView(body);
        root = sv;
        return sv;
    }

    /** Service due, the car's themes (through Controls) and the Engineer Mode shortcut. */
    private View carCard(Ui u) {
        LinearLayout card = u.card(null);
        LinearLayout head = u.row();
        service = u.text("Service: …", 19, Pal.TEXT, Draw.MED);
        head.addView(service, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        TextView eng = u.button("Engineer Mode", false);
        eng.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { launcher.openEngineer(); } });
        head.addView(eng);
        card.addView(head);
        card.addView(u.gap(1, 12));
        card.addView(u.caps("THEME (HEAD UNIT AND CLUSTER)"));
        card.addView(u.gap(1, 8));
        themeRow = u.row();
        card.addView(themeRow);
        themeNote = u.text("", 15, Pal.FAINT, Draw.MED);
        themeNote.setPadding(0, u.px(8), 0, 0);
        card.addView(themeNote);
        themeKey = "";
        card.addView(u.gap(1, 16));
        card.addView(u.caps("PHONE PROJECTION"));
        card.addView(u.gap(1, 8));
        LinearLayout pr = u.row();
        cpBtn = u.button("Wireless CarPlay", false);
        cpBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            Integer cur = car.carplayWireless; car.controls.projection(Car.K_CARPLAY_WIRELESS, cur == null || cur == 0); } });
        pr.addView(cpBtn);
        pr.addView(u.gap(12, 1));
        aaBtn = u.button("Android Auto", false);
        aaBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            Integer cur = car.androidAuto; car.controls.projection(Car.K_ANDROID_AUTO, cur == null || cur == 0); } });
        pr.addView(aaBtn);
        card.addView(pr);
        projNote = u.text("", 15, Pal.FAINT, Draw.MED);
        projNote.setPadding(0, u.px(8), 0, 0);
        card.addView(projNote);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = u.px(16);
        card.setLayoutParams(lp);
        return card;
    }

    // ------------------------------------------------------------------ automations (2026-12-17)
    private TextView autoMode, autoHeat, autoBelow, autoSeat, autoNote;

    /** Remember drive mode and automatic heating: their switches and settings. */
    private View autoCard(Ui u) {
        LinearLayout card = u.card("AUTOMATIC, ONCE A DRIVE");
        card.addView(u.gap(1, 12));
        LinearLayout r1 = u.row();
        autoMode = u.button("", false);
        autoMode.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            // Off, Normal, Eco, Off...
            int cur = Auto.startMode(car.prefs), i = 0;
            for (int k = 0; k < Auto.START_MODES.length; k++) if (Auto.START_MODES[k] == cur) i = k;
            car.prefs.edit().putInt(Auto.K_START_MODE, Auto.START_MODES[(i + 1) % Auto.START_MODES.length]).apply();
            showAuto(); } });
        r1.addView(autoMode);
        card.addView(r1);
        card.addView(u.gap(1, 12));
        LinearLayout r2 = u.row();
        autoHeat = u.button("", false);
        autoHeat.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { flip(Auto.K_HEAT); } });
        r2.addView(autoHeat);
        r2.addView(u.gap(16, 1));
        autoBelow = stepper(u, r2, Auto.K_HEAT_BELOW, Auto.HEAT_BELOW_DEF, Auto.BELOW_MIN, Auto.BELOW_MAX);
        r2.addView(u.gap(16, 1));
        autoSeat = stepper(u, r2, Auto.K_HEAT_STEP, Auto.HEAT_STEP_DEF, 1, Auto.HEAT_STEP_MAX);
        card.addView(r2);
        autoNote = u.text("", 15, Pal.FAINT, Draw.MED);
        autoNote.setPadding(0, u.px(10), 0, 0);
        card.addView(autoNote);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = u.px(16);
        card.setLayoutParams(lp);
        showAuto();
        return card;
    }

    private void flip(String key) {
        boolean on = !car.prefs.getBoolean(key, false);
        car.prefs.edit().putBoolean(key, on).apply();
        L.i("auto: " + key + (on ? " on" : " off"));
        if (on) AutoService.kick(ctx);
        showAuto();
    }

    /** A "−  value  +" group for an integer preference. */
    private TextView stepper(Ui u, LinearLayout row, final String key, final int def, final int lo, final int hi) {
        TextView minus = u.button("−", false), plus = u.button("+", false), val = u.text("", 17, Pal.TEXT, Draw.MED);
        val.setGravity(Gravity.CENTER);
        val.setPadding(u.px(12), 0, u.px(12), 0);
        minus.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            car.prefs.edit().putInt(key, Math.max(lo, car.prefs.getInt(key, def) - 1)).apply(); showAuto(); } });
        plus.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            car.prefs.edit().putInt(key, Math.min(hi, car.prefs.getInt(key, def) + 1)).apply(); showAuto(); } });
        row.addView(minus); row.addView(val); row.addView(plus);
        return val;
    }

    void showAuto() {
        if (autoMode == null) return;
        android.content.SharedPreferences p = car.prefs;
        boolean heat = Auto.heatOn(p);
        int sm = Auto.startMode(p);
        autoMode.setText("Drive mode at start: " + (sm < 0 ? "OFF" : car.modeName(sm)));
        u().lit(autoMode, sm >= 0);
        autoHeat.setText(heat ? "Automatic heating: ON" : "Automatic heating: OFF");
        u().lit(autoHeat, heat);
        autoBelow.setText("below " + Auto.below(p) + " °C");
        autoSeat.setText(Auto.heatStep(p) + " min a level");
        String note = "At each start, parked: the drive mode is set to the one picked here; when it's colder outside than the set "
                + "temperature, the driver's seat heat comes on. Works with H6 Dash closed too, "
                + "for 4 minutes after the head unit wakes.";
        autoNote.setText(Auto.last.isEmpty() ? note : "Last: " + Auto.last + "\n" + note);
    }

    private Ui u() { return ui; }

    /** Rebuilt only when the list or the current theme changes. */
    private void showThemes(List<ThemeBridge.Theme> list, int cur) {
        if (themeRow == null) return;
        StringBuilder k = new StringBuilder().append(cur);
        for (ThemeBridge.Theme t : list) k.append(',').append(t.id);
        Controls c = car.controls;
        String note = list.isEmpty() ? (car.demo ? "Themes need the car" : car.themes.status())
                : !c.enabled() ? "Turn controls on (Climate tab) to change the theme"
                : System.currentTimeMillis() - c.lastAt < 15000 && c.last.startsWith("Theme") ? c.last
                : "The car takes a few seconds to switch.";
        themeNote.setText(note);
        if (k.toString().equals(themeKey)) return;
        themeKey = k.toString();
        themeRow.removeAllViews();
        for (final ThemeBridge.Theme t : list) {
            TextView b = ui.button(ThemeBridge.label(t), t.id == cur);
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { car.controls.theme(t); } });
            themeRow.addView(b);
            themeRow.addView(ui.gap(12, 1));
        }
    }

    /** The two switches; Wired CarPlay is always on. The apps read them at start, so a change waits for a restart. */
    private void showProjection() {
        if (cpBtn == null) return;
        Integer cp = car.carplayWireless, aa = car.androidAuto;
        cpBtn.setText("Wireless CarPlay: " + (cp == null ? "—" : cp == 1 ? "On" : "Off"));
        aaBtn.setText("Android Auto: " + (aa == null ? "—" : aa == 1 ? "On" : "Off"));
        ui.lit(cpBtn, cp != null && cp == 1);
        ui.lit(aaBtn, aa != null && aa == 1);
        Controls c = car.controls;
        String last = System.currentTimeMillis() - c.lastAt < 20000 && (c.last.startsWith("Wireless CarPlay") || c.last.startsWith("Android Auto")) ? c.last : null;
        projNote.setText(last != null ? last : !c.enabled() ? "Turn controls on (Climate or Cabin tab) to change these. Wired CarPlay is always on."
                : "Takes effect after the head unit restarts (car off, then on).");
    }

    private View group(String title, final String action, int[] ids) {
        LinearLayout card = ui.card(null);
        LinearLayout head = ui.row();
        TextView t = ui.caps(title.toUpperCase(java.util.Locale.ROOT));
        head.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
        if (action != null) {
        TextView open = ui.button("Open in car", false);
        open.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, ui.px(Draw.legible(15)));
        open.setPadding(ui.px(16), ui.px(8), ui.px(16), ui.px(8));
        open.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { launcher.openVehicle(action); } });
        head.addView(open);
        }
        card.addView(head);
        card.addView(ui.gap(1, 8));
        for (int i = 0; i < ids.length; i++) {
            int id = ids[i];
            LinearLayout r = ui.row();
            r.setPadding(0, ui.px(9), 0, ui.px(9));
            TextView n = ui.text(pretty(id), 17, Pal.TEXT, Draw.REG);
            r.addView(n, new LinearLayout.LayoutParams(0, Ui.WRAP, 1f));
            TextView v = ui.text("…", 17, Pal.FAINT, Draw.MED);
            v.setGravity(Gravity.END);
            r.addView(v, new LinearLayout.LayoutParams(ui.px(170), Ui.WRAP));
            card.addView(r);
            if (i < ids.length - 1) card.addView(ui.hair());
            rowIds.add(new int[]{id}); rowVals.add(v);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = ui.px(16);
        card.setLayoutParams(lp);
        return card;
    }

    static String pretty(int id) {
        if (id == Car.F_EXPERT_ON) return "Expert mode";
        if (id == Car.F_EXPERT_DRIVE) return "Expert drive mode";
        if (id == Car.F_ESP_MODE) return "Stability control (ESP)";
        String n = FnNames.name(id);
        if (n == null) return "Function " + id;
        n = n.replaceFirst("^FUNCTION_(LIGHT|DRIVING|SEAT|INTELLIGENT|HUD|COMFORT|RE300|OFFROAD|INFORMATION)_", "");
        n = n.replace("_ONOFF", "").replace("_SWITCH", "").replace("BRIGNTNESS", "BRIGHTNESS");
        n = n.replace("HIGH_WAY", "HIGHWAY").replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        n = n.replace(" eps ", " EPS ").replace("hud", "HUD").replace(" dst", " DST").replace("re300", "RE300");
        if (n.startsWith("eps")) n = "EPS" + n.substring(3);
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /** Words for the Expert Mode rows, or null for any other row (or a value with no name). */
    static String expertValue(int id, int x) {
        if (id == Car.F_EXPERT_ON) return x == 1 ? "On" : x == 0 ? "Off" : null;
        if (id == Car.F_EXPERT_DRIVE) return x >= 0 && x < Car.EXPERT_DRIVE_NAMES.length ? Car.EXPERT_DRIVE_NAMES[x] : null;
        if (id == Car.F_ESP_MODE) { for (int i = 0; i < Car.ESP.length; i++) if (Car.ESP[i] == x) return Car.ESP_NAMES[i]; return null; }
        return null;
    }

    static boolean isOnOff(int id) {
        String n = FnNames.name(id);
        return n != null && (n.endsWith("_ONOFF") || n.contains("DIFFERENTIAL_LOCK"));
    }

    private final Runnable loop = new Runnable() { public void run() {
        if (!shown) return;
        refresh();
        h.postDelayed(this, 2000);
    }};

    @Override void onShow() { shown = true; h.removeCallbacks(loop); h.post(loop); }
    @Override void onHide() { shown = false; h.removeCallbacks(loop); }

    private void refresh() {
        if (reading) return;
        reading = true;
        final int n = rowIds.size();
        final int[] ids = new int[n];
        for (int i = 0; i < n; i++) ids[i] = rowIds.get(i)[0];
        new Thread(new Runnable() { public void run() {
            final Integer[] vals = new Integer[n];
            final List<ThemeBridge.Theme> themes = car.themes.themes();
            final int curTheme = car.themes.current();
            final String[] why = new String[n];
            if (car.demo) {
                for (int i = 0; i < n; i++) vals[i] = isOnOff(ids[i]) ? (ids[i] % 3 == 0 ? 0 : 1) : ids[i] % 4;
            } else {
                // live(): a setting the car marks as not on this car reads 0, which would look like "Off"
                // Words only where the car gave a number it marks invalid; a plain missing value stays a dash.
                for (int i = 0; i < n; i++) {
                    try {
                        vals[i] = car.aptiv.live(ids[i]);
                        if (vals[i] == null && car.aptiv.value(ids[i]) != null) why[i] = car.aptiv.stateNote(ids[i]);
                    } catch (Throwable t) { vals[i] = null; }   // one bad row never stops the page refreshing
                }
            }
            h.post(new Runnable() { public void run() {
                int got = 0;
                for (int i = 0; i < n && i < rowVals.size(); i++) {
                    TextView v = rowVals.get(i);
                    Integer x = vals[i];
                    if (x == null) { v.setText(why[i] != null ? why[i] : "—"); v.setTextColor(Pal.FAINT); continue; }
                    got++;
                    String named = expertValue(ids[i], x);
                    if (named != null) {
                        v.setText(named);
                        v.setTextColor(ids[i] == Car.F_EXPERT_ON && x == 1 || ids[i] == Car.F_ESP_MODE && x == 2 ? Pal.AMB2 : Pal.TEXT);
                    } else if (isOnOff(ids[i]) && (x == 0 || x == 1)) {   // anything else isn't a plain on/off: show the raw number
                        boolean on = x == 1;
                        v.setText(FnNames.name(ids[i]).contains("DIFFERENTIAL") ? (on ? "Locked" : "Open") : (on ? "On" : "Off"));
                        v.setTextColor(on ? Pal.AMB2 : Pal.DIM);
                    } else if ((ids[i] == Car.F_DRIVE_MODE || ids[i] == Car.F_RE300_MODE) && !car.demo && car.userModeName(x) != null) {
                        v.setText(car.userModeName(x) + " (" + x + ")"); v.setTextColor(Pal.TEXT);   // the name given on the mode chip
                    } else {
                        v.setText(String.valueOf(x)); v.setTextColor(Pal.TEXT);
                    }
                }
                showThemes(themes, curTheme);
                showProjection();
                showAuto();
                if (service != null) {
                    Integer s = car.serviceKm, o = car.overdueKm;
                    service.setText(o != null ? "Service overdue by " + o + " km"
                            : s != null ? "Service due in " + String.format(java.util.Locale.US, "%,d", s).replace(',', ' ') + " km"
                            : "Service: not reported");
                    service.setTextColor(o != null ? Pal.RED : s != null && s < 1000 ? Pal.WARN2 : Pal.TEXT);
                }
                if (summary != null) summary.setText(got == 0
                        ? (car.aptiv.ready() || car.demo ? "The car isn't reporting these settings right now." : "Vehicle settings need the car's vendor service, which isn't connected.")
                        : got + " settings read from the car" + (car.demo ? " (demo values)" : "") + ". Numbers are the car's own raw values.");
                reading = false;
            }});
        }}, "h6dash-vehicle").start();
    }
}
