package com.haval.h6dash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * A test (driver, 2026-12-23: "go ahead with the dash test on cluster"): the head unit has two more Android screens,
 * 1 and 2, both 1920 x 720 and empty. Whether the instrument cluster shows one of them is unknown. This puts a small
 * label on one for ten seconds, parked only, and takes it off again; it also goes at once when the car moves. Nothing
 * is set in the car, and the window goes with H6 Dash.
 */
final class ClusterScreen {
    private ClusterScreen() {}
    static final long SHOW_MS = 10000;
    static final int LABEL_W = 420, LABEL_H = 120;
    /** For the Test page. */
    static volatile String last = "";

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static View shown;
    private static WindowManager shownIn;
    private static long until;

    static boolean showing() { return shown != null; }

    /** From the main thread. corners: nine numbered tags, to see which part of the screen reaches the driver. */
    static void show(final Car car, Context ctx, int id, boolean corners) {
        hide();
        if (!car.controls.parked()) { last = "Park first."; return; }
        DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
        Display d = id == Display.DEFAULT_DISPLAY || dm == null ? null : dm.getDisplay(id);
        if (d == null) { last = "This head unit has no screen " + id + "."; return; }
        String why = "";
        // the overlay the camera window uses, if the ordinary one is refused
        for (int type : new int[]{WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, TrailCamera.TYPE_SECURE_SYSTEM_OVERLAY}) {
            try {
                Context on = ctx.getApplicationContext().createDisplayContext(d);
                WindowManager wm = (WindowManager) on.getSystemService(Context.WINDOW_SERVICE);
                View v = new Label(on, id, corners);
                WindowManager.LayoutParams p = new WindowManager.LayoutParams(corners ? -1 : LABEL_W, corners ? -1 : LABEL_H, type,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                p.gravity = Gravity.CENTER;
                p.setTitle("H6DashClusterTest");
                wm.addView(v, p);
                shown = v; shownIn = wm; until = android.os.SystemClock.elapsedRealtime() + SHOW_MS;
                last = "On screen " + id + " for 10 seconds: look at the cluster.";
                L.i("cluster screen: test on " + id + ", type " + type);
                H.postDelayed(new Runnable() { public void run() {
                    if (shown == null) return;
                    boolean moving = !car.controls.parked();
                    if (moving || android.os.SystemClock.elapsedRealtime() >= until) { hide(); last = moving ? "Taken off: the car moved." : "Done, taken off again."; }
                    else H.postDelayed(this, 300);
                }}, 300);
                return;
            } catch (Throwable t) { why = String.valueOf(t.getMessage()); L.w("cluster screen " + id + ", type " + type + ": " + t); }
        }
        last = "Screen " + id + " refused it: " + why;
    }

    static void hide() {
        H.removeCallbacksAndMessages(null);
        View v = shown; WindowManager wm = shownIn;
        shown = null; shownIn = null;
        if (v != null) try { wm.removeViewImmediate(v); } catch (Throwable t) { L.w("cluster screen: " + t); }
    }

    private static final class Label extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int id; private final boolean corners;
        Label(Context c, int id, boolean corners) { super(c); this.id = id; this.corners = corners; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (!corners) { tag(c, w / 2, h / 2, w - 8, h - 8, "H6 Dash · screen " + id, 40); return; }
            for (int i = 0; i < 9; i++) tag(c, w * (0.06f + 0.44f * (i % 3)), h * (0.09f + 0.41f * (i / 3)), 90, 64, String.valueOf(i + 1), 44);
        }
        private void tag(Canvas c, float x, float y, float w, float h, String s, float size) {
            p.setStyle(Paint.Style.FILL); p.setColor(0xD0101010);
            c.drawRoundRect(x - w / 2, y - h / 2, x + w / 2, y + h / 2, 16, 16, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(0xFFFFB020);
            c.drawRoundRect(x - w / 2, y - h / 2, x + w / 2, y + h / 2, 16, 16, p);
            p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(size);
            c.drawText(s, x, y + size * 0.35f, p);
        }
    }
}
