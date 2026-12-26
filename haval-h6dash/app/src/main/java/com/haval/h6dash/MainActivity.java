package com.haval.h6dash;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * H6 Dash: twenty pages in six sections (Home, Drive, Off-road, Comfort, Trips, Vehicle) drawn for
 * the H6's 1920x720 screen. Reads the car; every change it sends goes through Controls' allow-list.
 */
public class MainActivity extends Activity implements DashView.Host {
    private Car car;
    private DashView dash;
    private TrailPage trail;
    private TrailCamera trailCam;
    private FrameLayout host, root;
    private SongCard songCard;
    private QuickPanel quickPanel;
    StartCard startCard;
    private final List<Page> pages = new ArrayList<Page>();
    private int current = -1;
    int currentTab() { return current; }
    private float scale = 1, ox, oy;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean resumed;

    /**
     * A failure on a worker thread (a car read, the report writer) is logged and that thread ends;
     * by default Android would close the whole app for it. A failure on the screen thread still
     * goes to the normal handler, because the screen can't carry on safely after one.
     */
    static void guardWorkers() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        if (prev instanceof WorkerGuard) return;
        Thread.setDefaultUncaughtExceptionHandler(new WorkerGuard(prev));
    }

    static final class WorkerGuard implements Thread.UncaughtExceptionHandler {
        final Thread.UncaughtExceptionHandler prev;
        WorkerGuard(Thread.UncaughtExceptionHandler prev) { this.prev = prev; }
        @Override public void uncaughtException(Thread t, Throwable e) {
            if (t != Looper.getMainLooper().getThread()) {
                Log.e(Pal.TAG, "worker " + t.getName() + " stopped: " + e, e);
                return;
            }
            if (prev != null) prev.uncaughtException(t, e);
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        guardWorkers();
        try { L.i("H6 Dash " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName + " starting"); } catch (Throwable ignore) {}
        Draw.loadFonts(this);
        try { requestWindowFeature(Window.FEATURE_NO_TITLE); } catch (Throwable ignore) {}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        car = new Car(this);
        applyIntent(getIntent());
        Pal.apply(car.wantNight(System.currentTimeMillis()));   // before any page is built
        final Launcher launcher = new Launcher(this);
        pages.add(new DrivePage(car, launcher));
        TripPage trip = new TripPage(car, new Runnable() { public void run() { askResetTripA(); } });
        pages.add(trip);
        trail = new TrailPage(car);
        pages.add(trail);
        pages.add(new ClimatePage(car, launcher, new Runnable() { public void run() { askClimateSides(); } }));
        pages.add(new VehiclePage(this, car, launcher));
        pages.add(new AllDataPage(this, car, new Runnable() { public void run() { dash.invalidate(); } }));
        // Added after All data (the Camera tab that sat before Vehicle went to Trail, 2026-12-16).
        pages.add(new PerfPage(car, new Runnable() { public void run() { askResetBest(); } }));
        // Windows, roof, comfort switches and warning lights (2026-12-17); last, so the other tabs keep their places.
        pages.add(new CabinPage(car));
        // Air-down helper, track, tilt alarm, puncture watch; then the logbook and fuel costs (2026-12-17).
        pages.add(new OffRoadPage(this, car));
        pages.add(new LogPage(this, car));
        // Every car function with live values and decoded buttons (2026-12-17); last.
        pages.add(new TestPage(this, car));
        SettingsPage settings = new SettingsPage(car, launcher);
        settings.resetTrips = new Runnable() { public void run() { askResetAllTrips(); } };
        pages.add(settings);                           // 11: Vehicle settings, as the concept board
        pages.add(new HealthPage(car));                // 12: battery, warm-up, engine health check
        pages.add(new FuelPage(car, new FuelPage.Asker() {   // 13: range and fill-ups
            public void editRefuel(Logbook.Refuel r) { askRefuel(r); }
            public void addRefuel() { askRefuel(null); }
            public void askPrice() { askFuelPrice(); }
        }));
        pages.add(new TrailLogPage(this, car));        // 14: off-road runs, daylight, way back to tar, surface
        pages.add(new RoadPage(this, car));            // 15: pothole memory, hard-brake / jolt snapshots
        pages.add(new ServicePage(this, car));         // 16: service countdown, tyres, puncture watch
        pages.add(new AutoClimatePage(car));           // 17: arrive cool, recirculate in tunnels / on dust, sunshade
        pages.add(new HomePage(car, new HomePage.Go() { public void to(int p) { if (p == HomePage.TO_CARPLAY_MAPS) launcher.openCarPlay(3); else onTab(p); } }));   // 18: Home, day-to-day at a glance
        pages.add(new SoundPage(car));                 // 19: equaliser and loudness
        pages.add(new GuidePage(this, car));           // 20: follow a track, way out, saved places; arrows on the cluster and HUD
        SoundFx.apply(car.prefs);

        root = new FrameLayout(this);
        root.setBackgroundColor(Pal.BG);
        dash = new DashView(this, car, pages, this);
        trailCam = new TrailCamera(this, car, pages, new TrailCamera.Host() {
            public int[] dashRect() { int[] p = new int[2]; dash.getLocationOnScreen(p); return new int[]{p[0], p[1], dash.getWidth(), dash.getHeight()}; }
            public DashView.Host dashHost() { return MainActivity.this; }
            public int trailIndex() { return pages.indexOf(trail); }
        });
        trail.cam = trailCam;
        root.addView(dash, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // the offline map, under the dashboard: Home's Map card is see-through where it shows (2026-12-21)
        try { MapHost.CURRENT[0] = MapHost.create(this, root); } catch (Throwable t) { L.w("map: " + t); }
        host = new FrameLayout(this);
        root.addView(host, new FrameLayout.LayoutParams(0, 0));
        startCard = new StartCard(this, car);   // on top of every tab for a few seconds after the engine starts
        quickPanel = new QuickPanel(this, car, new QuickPanel.Actions() {
            public void carPlay() { launcher.openCarPlay(); }
            public void btAudio() { launcher.openBtAudio(); }
            public void radio() { launcher.openRadio(); }
            public void phone() { launcher.openPhone(); }
            public void camera360() {
                if (trailCam != null) trailCam.openCarView();   // the car's own 360 view (close it with the car's X)
            }
        });
        root.addView(quickPanel, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        songCard = new SongCard(this, car);   // above every tab, under the start card
        root.addView(songCard, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(startCard, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // The GWM system UI has an 80 px status bar on top and a 100 px rail on the left.
        // We ask for full screen; if the unit keeps its bars anyway, they report insets
        // here and the dashboard shrinks to the space left instead of drawing under them.
        // The H6 reports its 100 px left rail as an inset even while full screen hides it
        // (seen on the car 2026-12-17: l=100, rail window not visible), so the insets only
        // count while the system UI is actually showing.
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                insets = new int[]{in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(),
                        in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom()};
                applyInsets();
                return in.consumeSystemWindowInsets();
            }
        });
        root.setOnSystemUiVisibilityChangeListener(new View.OnSystemUiVisibilityChangeListener() {
            @Override public void onSystemUiVisibilityChange(int vis) { applyInsets(); }
        });
        setContentView(root);

        car.addListener(new Runnable() { public void run() {
            checkTheme();
            dash.invalidate();
            if (current >= 0) pages.get(current).onData();
        }});
        int start = car.prefs.getInt("tab", 0);
        select(Math.max(0, Math.min(pages.size() - 1, start)));
        ui.post(clockTick);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        applyIntent(i);
        if (i != null && i.hasExtra("tab")) select(Math.max(0, Math.min(pages.size() - 1, i.getIntExtra("tab", 0))));
    }

    /** am start ... --ez demo true|false, --ei tab N (handy for testing over adb). */
    private void applyIntent(Intent i) {
        if (i == null) return;
        if (i.hasExtra("demo")) car.setDemo(i.getBooleanExtra("demo", false));
        if (i.hasExtra("tab")) car.prefs.edit().putInt("tab", i.getIntExtra("tab", 0)).apply();
        if (i.hasExtra("obdaddr")) car.setObd(i.getStringExtra("obdaddr"), i.getStringExtra("obdname"));
        if (i.hasExtra("obddump")) car.obd.requestDump(i.getStringExtra("obddump"));
        if (i.hasExtra("dumpall")) car.dumpAll(i.getStringExtra("dumpall"));
    }

    private final Runnable clockTick = new Runnable() { public void run() {
        checkTheme();
        checkNewRefuel();
        dash.invalidate();
        ui.postDelayed(this, 10000);
    }};

    @Override protected void onStart() {
        super.onStart(); AutoService.screenUp = true; car.start(); AutoService.kick(this);
        if (car.music == null) car.music = new NowPlaying(this, new Runnable() { public void run() { if (dash != null) dash.invalidate(); } });
        if (!car.demo) car.music.start();
        if (MapHost.CURRENT[0] != null) MapHost.CURRENT[0].start();
    }
    // Leaving the screen mid-drive (maps, CarPlay): the background service takes over the logbook, track
    // and puncture watch for the rest of the drive. Before, they stopped until the screen came back.
    @Override protected void onStop() {
        super.onStop();
        if (!car.demo && Auto.running(car)) AutoService.openDone(car.prefs, true);   // left with the car on: stay away until the next start
        car.stop(); AutoService.screenUp = false; AutoService.kick(this);
        if (car.music != null) car.music.stop();
        if (MapHost.CURRENT[0] != null) MapHost.CURRENT[0].stop();
    }

    private PopupGuard popupGuard;
    private PopupGuard popupGuard() { if (popupGuard == null) popupGuard = new PopupGuard(this, car.prefs); return popupGuard; }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (trailCam != null) trailCam.close("app closed");
        car.release();
        if (MapHost.CURRENT[0] != null) { MapHost.CURRENT[0].destroy(); MapHost.CURRENT[0] = null; }
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (!car.demo) popupGuard().engage();
        immersive();
        car.startSensors();
        if (MapHost.CURRENT[0] != null) MapHost.CURRENT[0].resume();
        if (current >= 0) pages.get(current).onShow();
    }

    @Override protected void onPause() {
        super.onPause();
        if (trailCam != null) trailCam.close("app left");
        resumed = false;
        popupGuard().release();
        car.stopSensors();
        if (MapHost.CURRENT[0] != null) MapHost.CURRENT[0].pause();
        if (current >= 0) pages.get(current).onHide();   // closes any camera preview
    }

    private int[] insets = {0, 0, 0, 0};

    /** Pads the dashboard for the system bars only while they're on screen. */
    private void applyInsets() {
        View v = root;
        if (v == null) return;
        boolean full = (getWindow().getDecorView().getSystemUiVisibility() & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0;
        int l = full ? 0 : insets[0], t = full ? 0 : insets[1], r = full ? 0 : insets[2], b = full ? 0 : insets[3];
        if (l != v.getPaddingLeft() || t != v.getPaddingTop() || r != v.getPaddingRight() || b != v.getPaddingBottom()) {
            L.i("layout: system bars take l=" + l + " t=" + t + " r=" + r + " b=" + b + (full ? " (full screen)" : ""));
            v.setPadding(l, t, r, b);
        }
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }

    private void immersive() {
        try {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        } catch (Throwable ignore) {}
    }

    @Override public void onTab(int index) { select(index); }

    private static final String[] MODE_NAMES = {"Normal", "Eco", "Sport", "Snow", "Mud", "Sand", "Off-road", "Custom"};

    /** Tap on the drive-mode chip: name the number the car sends (stored in the app only). */
    /** Another H6 app on the same head unit (yyn0210/haval-launcher) reads 0, 1 and 6 this way; a hint, not a fact here. */
    static String modeHint(int m) {
        String n = m == 0 ? "standard" : m == 1 ? "sport" : m == 6 ? "eco" : null;
        return n == null ? "" : " On other H6s, " + m + " is " + n + ".";
    }

    void parkedOnly() {
        try { H6Dialog.toast(this, "You can do this once the car is parked", false); } catch (Throwable ignore) {}
    }

    @Override public void onModeChip(final int mode) {
        if (mode < 0 || car.demo || isFinishing()) return;   // demo numbers are made up: don't name them
        // Only modes the app doesn't know can be named: a known mode (Eco is 6) renamed by mistake
        // showed the wrong name for good (2026-12-17).
        if (Car.builtInModeName(mode) != null) return;
        if (car.moving()) { parkedOnly(); return; }
        final String[] items = new String[MODE_NAMES.length + 1];
        System.arraycopy(MODE_NAMES, 0, items, 0, MODE_NAMES.length);
        items[MODE_NAMES.length] = "Show the number (Mode " + mode + ")";
        try {
            new H6Dialog.Builder(this)
                    .setTitle("The car reports mode " + mode + "." + modeHint(mode) + " What does your car call it?")
                    .setItems(items, new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            car.setModeName(mode, which < MODE_NAMES.length ? MODE_NAMES[which] : null);
                            dash.invalidate();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { L.w("ui: mode dialog: " + t); }
    }

    /** Reset button on Trip A: asks first, so a stray tap can't wipe it. */
    /** The header's song title: the song card drops down from it. */
    @Override public void onSong(float x0, float x1) { if (songCard != null) songCard.show(x0, x1); }

    /** The header's apps button: quick launches and HUD brightness drop down from it. */
    @Override public void onApps(float x) { if (quickPanel != null) quickPanel.show(x); }

    /** The header's warning-light chip: which cluster warning lights are on. */
    @Override public void onWarnings() {
        if (isFinishing()) return;
        int word = car.telltales;
        StringBuilder sb = new StringBuilder();
        for (int lvl = 2; lvl >= 1; lvl--)
            for (int i = 0; i < Car.TELLTALES.length; i++)
                if (word >= 0 && (word >> i & 1) != 0 && Car.TELLTALE_LEVEL[i] == lvl)
                    sb.append(lvl == 2 ? "●  " : "○  ").append(Car.TELLTALES[i]).append('\n');
        if (sb.length() == 0) sb.append("No warning lights on.");
        try {
            new H6Dialog.Builder(this)
                    .setTitle("Warning lights on the cluster")
                    .setMessage(sb.toString().trim())
                    .setPositiveButton("OK", null)
                    .show();
        } catch (Throwable t) { L.w("ui: warnings dialog: " + t); }
    }

    /** The exact pump price per litre, typed in (e.g. 26.35). */
    void askFuelPrice() {
        if (isFinishing()) return;
        try {
            final Logbook book = Logbook.get(this);
            final android.widget.EditText in = new android.widget.EditText(this);
            in.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            in.setSingleLine(true);
            double cur = book.price();
            if (cur > 0) { in.setText(String.format(java.util.Locale.US, "%.2f", cur)); in.selectAll(); }
            in.setHint("e.g. 26.35");
            final android.app.Dialog dlg = new H6Dialog.Builder(this)
                    .setTitle("Fuel price per litre (R)")
                    .setView(H6Dialog.withPad(this, in, in))
                    .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            try {
                                double v = Double.parseDouble(in.getText().toString().trim().replace(',', '.'));
                                if (v > 0 && v < 1000) { book.setPrice(Math.round(v * 100) / 100.0); dash.invalidate(); }
                            } catch (NumberFormatException ignore) {}
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .create();
            dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            dlg.show();
            H6Dialog.popIn(dlg);
            in.requestFocus();
        } catch (Throwable t) { L.w("ui: price dialog: " + t); }
    }

    /**
     * A fill-up from the pump (driver, 2026-12-21): the rand amount and the price per litre; the litres are
     * worked out from them. r null: add one now. r the gauge's guess (not in the log): add it at its time.
     * r already in the log: correct it, or delete it.
     */
    void askRefuel(final Logbook.Refuel r) {
        if (isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        try {
            final Logbook book = Logbook.get(this);
            final boolean inLog;
            synchronized (book) { inLog = r != null && book.refuels.contains(r); }
            android.widget.LinearLayout box = new android.widget.LinearLayout(this);
            box.setOrientation(android.widget.LinearLayout.VERTICAL);
            final android.widget.EditText rand = new android.widget.EditText(this), price = new android.widget.EditText(this);
            for (android.widget.EditText e : new android.widget.EditText[]{rand, price}) {
                e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
                e.setSingleLine(true);
            }
            rand.setHint("amount paid, R (e.g. 300)");
            price.setHint("price per litre, R (e.g. 25.85)");
            double p = r != null && r.price > 0 ? r.price : book.price();
            if (inLog && r.price > 0 && r.litres > 0) rand.setText(String.format(java.util.Locale.US, "%.2f", r.litres * r.price));
            if (p > 0) price.setText(String.format(java.util.Locale.US, "%.2f", p));
            final android.widget.TextView litresOut = new android.widget.TextView(this);
            litresOut.setTextColor(Pal.SILVER);
            litresOut.setTypeface(Draw.MED);
            litresOut.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 22 * getResources().getDisplayMetrics().density);
            final Runnable showLitres = new Runnable() { public void run() {
                double a = num(rand), pr = num(price);
                litresOut.setText(a > 0 && pr > 0 ? String.format(java.util.Locale.US, "= %.2f litres", a / pr) : "");
            }};
            android.text.TextWatcher tw = new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence x, int a, int b, int c) {}
                public void onTextChanged(CharSequence x, int a, int b, int c) {}
                public void afterTextChanged(android.text.Editable e) { showLitres.run(); }
            };
            rand.addTextChangedListener(tw); price.addTextChangedListener(tw);
            showLitres.run();
            int gapPx = Math.round(14 * getResources().getDisplayMetrics().density);
            rand.setHint("amount paid, R");
            price.setHint("price per litre, R");
            box.addView(fieldLabel("Amount paid (R)"));
            box.addView(rand);
            box.addView(new android.view.View(this), new android.widget.LinearLayout.LayoutParams(1, gapPx));
            box.addView(fieldLabel("Price per litre (R)"));
            box.addView(price);
            box.addView(new android.view.View(this), new android.widget.LinearLayout.LayoutParams(1, gapPx));
            box.addView(litresOut);
            String when = r == null ? "" : " (" + new java.text.SimpleDateFormat("EEE d MMM, HH:mm", java.util.Locale.US).format(new java.util.Date(r.at)) + ")";
            H6Dialog.Builder bld = new H6Dialog.Builder(this)
                    .setTitle((inLog ? "Fill-up" : "How much fuel?") + when)
                    .setView(H6Dialog.withPad(this, box, rand, price))
                    .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            double a = num(rand), pr = num(price);
                            if (!(pr > 0 && pr < 1000)) pr = book.price();
                            else { pr = Math.round(pr * 100) / 100.0; book.setPrice(pr); }
                            double l = a > 0 && pr > 0 ? a / pr : 0;
                            if (l <= 0 || l >= 200) return;
                            if (inLog) book.editRefuel(r, l, pr);
                            else book.addRefuel(r == null ? System.currentTimeMillis() : r.at, l, pr);
                            if (r != null && book.seen == r) book.seen = null;
                            dash.invalidate();
                        }
                    });
            if (inLog) bld.setNegativeButton("Delete", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface di, int which) { askDeleteRefuel(r); }
            });
            else bld.setNegativeButton("Cancel", null);
            final android.app.Dialog dlg = bld.create();
            dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            dlg.show();
            H6Dialog.popIn(dlg);
            rand.requestFocus();
        } catch (Throwable t) { L.w("ui: refuel dialog: " + t); }
    }

    private android.widget.TextView fieldLabel(String t) {
        android.widget.TextView v = new android.widget.TextView(this);
        v.setText(t);
        v.setTextColor(Pal.SILVER);
        v.setTypeface(Draw.MED);
        v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 17 * getResources().getDisplayMetrics().density);
        v.setPadding(0, 0, 0, Math.round(6 * getResources().getDisplayMetrics().density));
        return v;
    }

    private void askDeleteRefuel(final Logbook.Refuel r) {
        try {
            new H6Dialog.Builder(this)
                    .setTitle(String.format(java.util.Locale.US, "Delete the %.1f L fill-up?", r.litres))
                    .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) { Logbook.get(MainActivity.this).deleteRefuel(r); dash.invalidate(); }
                    })
                    .setNegativeButton("Keep", null)
                    .show();
        } catch (Throwable t) { L.w("ui: delete refuel dialog: " + t); }
    }

    /** The flashing Trips button was pressed: did they put in fuel? Yes: how much. */
    private void askDidRefuel(final Logbook.Refuel r) {
        if (car.moving()) { parkedOnly(); return; }
        try {
            new H6Dialog.Builder(this)
                    .setTitle("Did you just put in fuel?")
                    .setPositiveButton("Yes", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) { askRefuel(r); }
                    })
                    .setNegativeButton("No", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            Logbook b = Logbook.get(MainActivity.this);
                            if (b.seen == r) b.seen = null;
                        }
                    })
                    .show();
        } catch (Throwable t) { L.w("ui: did refuel dialog: " + t); }
    }

    private static double num(android.widget.EditText e) {
        try { return Double.parseDouble(e.getText().toString().trim().replace(',', '.')); } catch (NumberFormatException x) { return 0; }
    }

    /** After the gauge sees a fill-up: flash Trips once it has settled, parked (never added by itself). */
    private void checkNewRefuel() {
        if (pendingRefuel != null && Logbook.get(this).loggedAround(pendingRefuel.at)) {   // added by hand meanwhile: stop flashing
            pendingRefuel = null;
            dash.flashSection = -1;
            dash.invalidate();
        }
        if (car.demo || car.moving() || isFinishing() || !resumed) return;
        Logbook book = Logbook.get(this);
        Logbook.Refuel last = book.seen;
        if (last == null) return;
        long asked = car.prefs.getLong("refuel.asked", 0);
        if (last.at <= asked) return;
        if (System.currentTimeMillis() - last.grewAt < 90000) return;   // the gauge is still climbing: ask once it's settled
        car.prefs.edit().putLong("refuel.asked", last.at).apply();
        if (System.currentTimeMillis() - last.at > 30 * 60000L) return;   // an old one: don't ask about it
        // No popup by itself (driver, 2026-12-19): the Trips button flashes; pressing it opens Fuel and asks there.
        pendingRefuel = last;
        dash.flashSection = DashView.sectionIndex("Trips");
        dash.invalidate();
    }
    private Logbook.Refuel pendingRefuel;

    void askResetTripA() {
        if (car.demo || isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        try {
            new H6Dialog.Builder(this)
                    .setTitle("Start Trip A again from zero?")
                    .setPositiveButton("Reset", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) { car.resetTrip(Car.TRIP_A); dash.invalidate(); }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { L.w("ui: trip reset dialog: " + t); }
    }

    /** Vehicle › Settings: every trip (this drive, this tank, Trip A) from zero. Asks first, parked only. */
    void askResetAllTrips() {
        if (car.demo || isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        try {
            new H6Dialog.Builder(this)
                    .setTitle("Start every trip again from zero?")
                    .setMessage("This drive, this tank and Trip A, and the logbook: every drive and fill-up is deleted.")
                    .setPositiveButton("Reset all", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            for (int i = 0; i < car.trips.length; i++) car.resetTrip(i);
                            try { Logbook.get(MainActivity.this).clear(); } catch (Throwable t) { L.w("logbook: clear " + t); }
                            car.recentPer100 = Double.NaN;
                            L.i("trip: all trips and the logbook reset by the driver");
                            dash.invalidate();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { L.w("ui: trips reset dialog: " + t); }
    }

    /** Reset button under the acceleration times: asks first, parked only. */
    void askResetBest() {
        if (car.demo || isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        try {
            new H6Dialog.Builder(this)
                    .setTitle("Clear the best acceleration times?")
                    .setPositiveButton("Clear", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) { car.resetSprintBest(); dash.invalidate(); }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { L.w("ui: best times dialog: " + t); }
    }

    /** Day or night look, as the driver set it (or following sunset and sunrise where the car is). */
    void checkTheme() {
        try {
            if (Pal.apply(car.wantNight(System.currentTimeMillis()))) retheme();
        } catch (Throwable t) { L.w("ui: theme: " + t); }
    }

    /** The palette changed: canvas pages pick it up on the next frame; view pages are rebuilt. */
    private void retheme() {
        L.i("theme: " + (Pal.night ? "night" : "day") + " look");
        if (root != null) root.setBackgroundColor(Pal.BG);
        if (current >= 0 && pages.get(current).hasView()) {
            Page p = pages.get(current);
            if (resumed) p.onHide();     // its readers stop before the view is replaced
            mountView(p);
            if (resumed) p.onShow();
        }
        dash.invalidate();
    }

    static final String[] THEMES = {"Automatic (sunset and sunrise)", "Day", "Night"};

    /** Tap on the clock: choose the look. Parked only, like the other settings. */
    @Override public void onClock() {
        if (isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        try {
            new H6Dialog.Builder(this)
                    .setTitle("Screen look")
                    .setSingleChoiceItems(THEMES, car.theme(), new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            car.setTheme(which);
                            checkTheme();
                            di.dismiss();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { L.w("ui: theme dialog: " + t); }
    }

    /** Tap on a seat panel on Climate: check the sides against the car's own climate screen. */
    void askClimateSides() {
        if (car.demo || isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        final boolean sw = car.climateSidesSwapped();
        String[] items = {"Yes, the right-hand panel is my side", "No, swap the two sides"};
        try {
            new H6Dialog.Builder(this)
                    .setTitle("Set the two sides of the car's climate screen to different temperatures. Does the right-hand panel here match the driver's side?")
                    .setItems(items, new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            if (which == 1) car.setClimateSidesSwapped(!sw);
                            dash.invalidate();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { L.w("ui: climate sides dialog: " + t); }
    }

    /** Tap on the wordmark: open the car's own home screen (the app keeps running behind it). */
    @Override public void onHome() {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) { L.w("ui: home: " + t); moveTaskToBack(true); }
    }

    @Override public void onScale(float s, float ox, float oy) {
        scale = s; this.ox = ox; this.oy = oy;
        if (songCard != null) songCard.setScale(s, ox, oy);
        if (quickPanel != null) quickPanel.setScale(s, ox, oy);
        // view pages fill the same frame the canvas pages are fitted into (left of the rail, under the header)
        float k = Pal.PS * s;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round((Pal.CX1 - Pal.CX0) * k), Math.round((Pal.CY1 - Pal.CY0) * k));
        lp.leftMargin = Math.round(ox + Pal.CX0 * k);
        lp.topMargin = Math.round(oy + (Pal.PTY + Pal.CY0 * Pal.PS) * s);
        host.setLayoutParams(lp);
        if (current >= 0) mountView(pages.get(current));
    }

    private void select(int i) {
        if (pendingRefuel != null && dash != null && dash.sectionOf(i) == DashView.sectionIndex("Trips")) {
            // the flashing Trips button was pressed: the Fuel page, then the fill-up popup
            Logbook.Refuel r = pendingRefuel;
            pendingRefuel = null;
            dash.flashSection = -1;
            int fuel = Car.TAB_FUEL;
            if (fuel != current) select(fuel);
            askDidRefuel(r);
            return;
        }
        if (i == current) return;
        if (current >= 0 && resumed) pages.get(current).onHide();
        current = i;
        car.tab = i;
        car.prefs.edit().putInt("tab", i).apply();
        Page p = pages.get(i);
        mountView(p);
        dash.setCurrent(i);
        // a view page slides in like the drawn ones (2026-12-18)
        if (p.hasView() && host.getChildCount() > 0 && Draw.animate) {
            View v = host.getChildAt(0);
            v.animate().cancel();
            v.setAlpha(0.25f);
            v.setTranslationX(dash.slideDir() * 70 * scale);
            v.animate().alpha(1).translationX(0).setDuration(DashView.SLIDE_MS)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
        }
        if (resumed) p.onShow();
    }

    private void mountView(Page p) {
        host.removeAllViews();
        if (!p.hasView()) { host.setVisibility(View.GONE); return; }
        try {
            View v = p.view(new Ui(this, scale));
            if (v.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) v.getParent()).removeView(v);
            host.addView(v, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            host.setVisibility(View.VISIBLE);
        } catch (Throwable t) {
            L.w("page " + p.name + ": " + t);
            host.setVisibility(View.GONE);
        }
    }
}
