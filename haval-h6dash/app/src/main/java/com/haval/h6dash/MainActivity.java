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
 * H6 Dash. Eight tabs (Drive, Trip, Trail, Climate, Camera, Vehicle, All data, Perf) drawn
 * for the H6's 1920x720 screen. Reads the car only; never writes to it.
 */
public class MainActivity extends Activity implements DashView.Host {
    private Car car;
    private DashView dash;
    private TrailPage trail;
    private TrailCamera trailCam;
    private FrameLayout host, root;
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
        Draw.loadFonts(this);
        try { requestWindowFeature(Window.FEATURE_NO_TITLE); } catch (Throwable ignore) {}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        car = new Car(this);
        applyIntent(getIntent());
        Pal.apply(car.wantNight(System.currentTimeMillis()));   // before any page is built
        Launcher launcher = new Launcher(this);
        pages.add(new DrivePage(car, launcher));
        pages.add(new TripPage(car, new Runnable() { public void run() { askResetTripA(); } }));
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
        host = new FrameLayout(this);
        root.addView(host, new FrameLayout.LayoutParams(0, 0));
        startCard = new StartCard(this, car);   // on top of every tab for a few seconds after the engine starts
        root.addView(startCard, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // The GWM system UI has an 80 px status bar on top and a 100 px rail on the left.
        // We ask for full screen; if the unit keeps its bars anyway, they report insets
        // here and the dashboard shrinks to the space left instead of drawing under them.
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int l = in.getSystemWindowInsetLeft(), t = in.getSystemWindowInsetTop(),
                    r = in.getSystemWindowInsetRight(), btm = in.getSystemWindowInsetBottom();
                if (l != v.getPaddingLeft() || t != v.getPaddingTop() || r != v.getPaddingRight() || btm != v.getPaddingBottom()) {
                    Log.i(Pal.TAG, "layout: system bars take l=" + l + " t=" + t + " r=" + r + " b=" + btm);
                    v.setPadding(l, t, r, btm);
                }
                return in.consumeSystemWindowInsets();
            }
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
        dash.invalidate();
        ui.postDelayed(this, 10000);
    }};

    @Override protected void onStart() { super.onStart(); AutoService.screenUp = true; car.start(); AutoService.kick(this); }
    // Leaving the screen mid-drive (maps, CarPlay): the background service takes over the logbook, track
    // and puncture watch for the rest of the drive. Before, they stopped until the screen came back.
    @Override protected void onStop() { super.onStop(); car.stop(); AutoService.screenUp = false; AutoService.kick(this); }

    private PopupGuard popupGuard;
    private PopupGuard popupGuard() { if (popupGuard == null) popupGuard = new PopupGuard(this, car.prefs); return popupGuard; }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (trailCam != null) trailCam.close("app closed");
        car.release();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (!car.demo) popupGuard().engage();
        immersive();
        car.startSensors();
        if (current >= 0) pages.get(current).onShow();
    }

    @Override protected void onPause() {
        super.onPause();
        if (trailCam != null) trailCam.close("app left");
        resumed = false;
        popupGuard().release();
        car.stopSensors();
        if (current >= 0) pages.get(current).onHide();   // closes any camera preview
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
        try { android.widget.Toast.makeText(this, "You can do this once the car is parked", android.widget.Toast.LENGTH_SHORT).show(); } catch (Throwable ignore) {}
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
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("The car reports mode " + mode + "." + modeHint(mode) + " What does your car call it?")
                    .setItems(items, new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            car.setModeName(mode, which < MODE_NAMES.length ? MODE_NAMES[which] : null);
                            dash.invalidate();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { Log.w(Pal.TAG, "ui: mode dialog: " + t); }
    }

    /** Reset button on Trip A: asks first, so a stray tap can't wipe it. */
    void askResetTripA() {
        if (car.demo || isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        try {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Start Trip A again from zero?")
                    .setPositiveButton("Reset", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) { car.resetTrip(Car.TRIP_A); dash.invalidate(); }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { Log.w(Pal.TAG, "ui: trip reset dialog: " + t); }
    }

    /** Reset button under the acceleration times: asks first, parked only. */
    void askResetBest() {
        if (car.demo || isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        try {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Clear the best acceleration times?")
                    .setPositiveButton("Clear", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) { car.resetSprintBest(); dash.invalidate(); }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { Log.w(Pal.TAG, "ui: best times dialog: " + t); }
    }

    /** Day or night look, as the driver set it (or following the car's headlights). */
    void checkTheme() {
        try {
            if (Pal.apply(car.wantNight(System.currentTimeMillis()))) retheme();
        } catch (Throwable t) { Log.w(Pal.TAG, "ui: theme: " + t); }
    }

    /** The palette changed: canvas pages pick it up on the next frame; view pages are rebuilt. */
    private void retheme() {
        Log.i(Pal.TAG, "theme: " + (Pal.night ? "night" : "day") + " look");
        if (root != null) root.setBackgroundColor(Pal.BG);
        if (current >= 0 && pages.get(current).hasView()) {
            Page p = pages.get(current);
            if (resumed) p.onHide();     // its readers stop before the view is replaced
            mountView(p);
            if (resumed) p.onShow();
        }
        dash.invalidate();
    }

    static final String[] THEMES = {"Automatic (follows the car's headlights)", "Day", "Night"};

    /** Tap on the clock: choose the look. Parked only, like the other settings. */
    @Override public void onClock() {
        if (isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        try {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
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
        } catch (Throwable t) { Log.w(Pal.TAG, "ui: theme dialog: " + t); }
    }

    /** Tap on a seat panel on Climate: check the sides against the car's own climate screen. */
    void askClimateSides() {
        if (car.demo || isFinishing()) return;
        if (car.moving()) { parkedOnly(); return; }
        final boolean sw = car.climateSidesSwapped();
        String[] items = {"Yes, the right-hand panel is my side", "No, swap the two sides"};
        try {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Set the two sides of the car's climate screen to different temperatures. Does the right-hand panel here match the driver's side?")
                    .setItems(items, new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface di, int which) {
                            if (which == 1) car.setClimateSidesSwapped(!sw);
                            dash.invalidate();
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { Log.w(Pal.TAG, "ui: climate sides dialog: " + t); }
    }

    /** Tap on the wordmark: open the car's own home screen (the app keeps running behind it). */
    @Override public void onHome() {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) { Log.w(Pal.TAG, "ui: home: " + t); moveTaskToBack(true); }
    }

    @Override public void onScale(float s, float ox, float oy) {
        scale = s; this.ox = ox; this.oy = oy;
        // view pages fill the same frame the canvas pages are fitted into (left of the rail, under the header)
        float k = Pal.PS * s;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round((Pal.CX1 - Pal.CX0) * k), Math.round((Pal.CY1 - Pal.CY0) * k));
        lp.leftMargin = Math.round(ox + Pal.CX0 * k);
        lp.topMargin = Math.round(oy + (Pal.PTY + Pal.CY0 * Pal.PS) * s);
        host.setLayoutParams(lp);
        if (current >= 0) mountView(pages.get(current));
    }

    private void select(int i) {
        if (i == current) return;
        if (current >= 0 && resumed) pages.get(current).onHide();
        current = i;
        car.tab = i;
        car.prefs.edit().putInt("tab", i).apply();
        Page p = pages.get(i);
        mountView(p);
        dash.setCurrent(i);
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
            Log.w(Pal.TAG, "page " + p.name + ": " + t);
            host.setVisibility(View.GONE);
        }
    }
}
