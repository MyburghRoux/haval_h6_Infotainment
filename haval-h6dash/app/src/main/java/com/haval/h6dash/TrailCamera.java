package com.haval.h6dash;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.widget.FrameLayout;

import java.util.List;

/**
 * Trail tab camera: the 360 module's left and right cameras, seen inside H6 Dash's Trail tab.
 *
 * How (found at the car, 2026-12-16): Android's camera list is empty here. The 360 module shows
 * its whole layout on a hardware layer at fixed screen positions: bird's-eye on the left, the
 * picked camera on the right (from about x 860). It switches camera on command
 * (aptiv.camera AptivAvmManager.setViewAngleSwitchMode(2D, n): 3 left, 4 right). Starting it
 * (setAvmStartByKey, same as the car's camera button) always opens the car's 360 window, a
 * SECURE_SYSTEM_OVERLAY. So while the camera is on, H6 Dash shows itself in a window of that same
 * type, added later and so on top: a second DashView drawing the same live dashboard in the same
 * place, with the Trail tab's camera card see-through over the car's camera picture.
 *
 * H6 Dash never takes the video (tested: handing it our own surface works, but then the car's
 * screen has to get it back, which made reverse slow). So on reverse this window just goes and
 * the car's own screen, already underneath, shows the reversing view.
 */
final class TrailCamera {
    static final int LEFT = 3, RIGHT = 4;          // the car's 2D view numbers
    static final int TYPE_SECURE_SYSTEM_OVERLAY = 2015;
    /**
     * The see-through part of the Trail tab's camera card, in dashboard design units: the car's
     * picture runs from about screen x 860 to the right edge, so this goes to the edge too (the
     * camera window hides the navigation rail; 2026-12-17, the picture was cut off at the rail).
     */
    static final RectF VIDEO = new RectF(830, 134, 1920, 692);
    /** VIDEO in page units (pages are drawn scaled and shifted under the header). */
    static RectF videoInPage() {
        return new RectF(VIDEO.left / Pal.PS, (VIDEO.top - Pal.PTY) / Pal.PS, VIDEO.right / Pal.PS, (VIDEO.bottom - Pal.PTY) / Pal.PS);
    }

    interface Host {
        /** Screen rect of the app's dashboard view, so the copy lands on exactly the same pixels. */
        int[] dashRect();
        DashView.Host dashHost();
        int trailIndex();
    }

    private final Context ctx;
    private final Car car;
    private final List<Page> pages;
    private final Host host;
    final CameraBridge bridge;
    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private FrameLayout root;
    private DashView dash;
    volatile int view = LEFT;
    volatile String note = "";
    private long shownAt, offSince, noteAt;

    TrailCamera(Context ctx, Car car, List<Page> pages, Host host) {
        this.ctx = ctx; this.car = car; this.pages = pages; this.host = host;
        bridge = new CameraBridge(ctx);
        h.post(new Runnable() { public void run() { bridge.connect(); } });   // ready before the first tap
    }

    /** On, and not on the way out. */
    boolean on() { return root != null && !closing; }
    private boolean closing;

    /** A short message for the Trail tab (why the camera didn't open), or "". */
    String note() { return System.currentTimeMillis() - noteAt < 6000 ? note : ""; }
    private void say(String s) { note = s; noteAt = System.currentTimeMillis(); L.i("camera: " + s); }

    void toggle() { if (on()) close("button"); else open(); }

    /** The car's own full 360 view, as its camera button opens it (the header's apps panel). */
    void openCarView() {
        new Thread(new Runnable() { public void run() {
            try { bridge.avm("setAvmStartByKey"); } catch (Throwable t) { L.w("360: " + t); }
        }}).start();
    }

    // ---------------------------------------------------------------- see-through ground and guide lines (picks 64 and 65, 2026-12-22)
    // The module only has "switch over" calls, so each is read first and switched only when it differs, and what was
    // changed is switched back before the camera closes. 1 is on (the car's own 360 screen reads its switches so).
    static final String K_GROUND = "cam.ground", K_LINES = "cam.lines";
    static boolean groundOn(android.content.SharedPreferences p) { return p.getBoolean(K_GROUND, false); }
    static boolean linesOn(android.content.SharedPreferences p) { return p.getBoolean(K_LINES, false); }
    private boolean groundChanged, linesChanged;
    volatile String extrasNote = "";

    /** Bring both to what the driver picked, while the camera is on. */
    void extras() {
        if (!on() || !bridge.working()) return;
        if (groundOn(car.prefs) != groundChanged) { if (flipTo("getCarBottomTransparencyStatus", groundOn(car.prefs) ? 1 : 0)) { bridge.avm("setCarBottomTransparencyStatus"); groundChanged = !groundChanged; } }
        if (linesOn(car.prefs) != linesChanged) { if (flipTo("getGuidelineStatus", linesOn(car.prefs) ? 1 : 0)) { bridge.avm("setGuidelineStatus"); linesChanged = !linesChanged; } }
        h.postDelayed(new Runnable() { public void run() {
            Object g = bridge.avm("getCarBottomTransparencyStatus"), l = bridge.avm("getGuidelineStatus");
            extrasNote = "The camera reads: see-through ground " + word(g) + ", guide lines " + word(l) + ".";
            L.i("control: camera extras, " + extrasNote);
        }}, 600);
    }
    private boolean flipTo(String get, int want) { Object v = bridge.avm(get); return v instanceof Integer && (Integer) v != want; }
    private static String word(Object v) { return v instanceof Integer ? (Integer) v == 1 ? "on" : "off" : "unknown"; }
    private void extrasBack() {
        if (groundChanged && flipTo("getCarBottomTransparencyStatus", 0)) bridge.avm("setCarBottomTransparencyStatus");
        if (linesChanged && flipTo("getGuidelineStatus", 0)) bridge.avm("setGuidelineStatus");
        groundChanged = linesChanged = false;
    }

    void open() {
        if (root != null) return;      // on, or still closing
        bridge.connect();
        if (!car.controls.enabled()) { say("Controls are switched off on Data > Test bench"); return; }
        if (!bridge.connected) { say("360 camera not connected yet, try again"); return; }
        if (car.gearSel == 2) { say("In reverse: the car's camera is showing"); return; }
        try { build(); } catch (Throwable t) { say("couldn't open: " + t); root = null; return; }
        boolean running = bridge.working();
        if (!running) bridge.avm("setAvmStartByKey");
        shownAt = System.currentTimeMillis();
        offSince = 0;
        h.postDelayed(new Runnable() { public void run() { pick(view); extras(); } }, running ? 50 : 900);
        h.post(tick);
    }

    /** Left or right camera. */
    void pick(int v) {
        view = v;
        if (!on()) return;
        Object dm = bridge.avm("getDMode");
        if (dm instanceof Integer && (Integer) dm != 0) bridge.avm("setDMode");   // 3D: back to 2D
        Object r = bridge.avm("setViewAngleSwitchMode", 0, v);
        L.i("control: trail camera " + (v == LEFT ? "left" : "right") + " -> " + r);
        if (dash != null) dash.invalidate();
    }

    /** Camera off: this window goes; the 360 system is switched off, except in reverse (the car's view is underneath). */
    void close(String why) {
        if (root == null) return;
        L.i("camera: trail camera off (" + why + ")");
        h.removeCallbacksAndMessages(null);
        if (bridge.connected) extrasBack();
        if ("app closed".equals(why)) { if (bridge.working()) bridge.avm("setAvmExit"); remove(); return; }
        boolean exit = !"reverse".equals(why) && !"360 off".equals(why) && bridge.working();
        if (!exit) { remove(); return; }      // reverse: go at once, the car's view is underneath
        // Otherwise switch the 360 system off first and stay on top (now showing the tyres) until
        // the car's window has gone, so it doesn't flash up.
        closing = true;
        if (dash != null) dash.invalidate();
        bridge.avm("setAvmExit");
        final long t0 = System.currentTimeMillis();
        h.post(new Runnable() { public void run() {
            if (root == null) return;
            if (car.gearSel == 2 || !bridge.working() || System.currentTimeMillis() - t0 > 1500) {
                // a moment more: the car's window hides just after the 360 system reports off
                h.postDelayed(new Runnable() { public void run() { remove(); } }, car.gearSel == 2 ? 0 : 250);
                return;
            }
            h.postDelayed(this, 50);
        }});
    }

    private void remove() {
        if (root == null) return;
        try { wm.removeViewImmediate(root); } catch (Throwable t) { L.w("camera: remove " + t); }
        root = null; dash = null; closing = false;
        L.i("camera: trail camera window removed");
    }

    /** Redraws the copy with live data, and watches for reverse and the 360 system going off. */
    private final Runnable tick = new Runnable() {
        int n;
        public void run() {
            if (root == null) return;
            if (car.gearSel == 2) { close("reverse"); return; }
            long now = System.currentTimeMillis();
            if (n++ % 4 == 0) {   // every ~0.4 s
                if (!bridge.working()) {
                    if (offSince == 0) offSince = now;
                    if (now - shownAt > 4000 && now - offSince > 1000) { close("360 off"); return; }
                } else offSince = 0;
            }
            if (dash != null) dash.invalidate();
            h.postDelayed(this, 100);
        }
    };

    private void build() {
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        int[] r = host.dashRect();     // x, y, w, h on screen
        root = new FrameLayout(ctx);
        root.setBackgroundColor(Pal.BG);
        final DashView.Host app = host.dashHost();
        dash = new DashView(ctx, car, pages, new DashView.Host() {
            public void onTab(int i) { if (dash != null) dash.setCurrent(i); close("tab"); app.onTab(i); }
            public void onHome() { close("home"); app.onHome(); }
            public void onModeChip(int m) { app.onModeChip(m); }
            public void onScale(float s, float ox, float oy) {}
            public void onClock() { app.onClock(); }
            public void onWarnings() { close("warnings"); app.onWarnings(); }
            public void onSong(float x0, float x1) { app.onSong(x0, x1); }
            public void onApps(float x) { app.onApps(x); }
        });
        dash.cameraMode = true;   // no rail over the car's picture
        dash.setCurrent(host.trailIndex());
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(r[2], r[3]);
        dl.leftMargin = r[0]; dl.topMargin = r[1];

        // the dashboard: opaque, except the camera card's VIDEO (TrailPage.camera clears it); its taps on
        // the camera card pick the side. The root's background covers the rest of the screen.
        root.addView(dash, dl);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        lp.type = TYPE_SECURE_SYSTEM_OVERLAY;
        lp.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        lp.format = PixelFormat.TRANSLUCENT;   // the video is behind this window and shows through its hole (OPAQUE hid it)
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.width = -1; lp.height = -1;
        lp.setTitle("H6DashTrailCamera");
        wm.addView(root, lp);
        L.i("camera: trail camera on, dash at " + r[0] + "," + r[1] + " " + r[2] + "x" + r[3]);
    }
}
