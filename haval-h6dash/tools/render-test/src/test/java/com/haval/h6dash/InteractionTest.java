package com.haval.h6dash;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** Taps, tab switches, lifecycle churn and demo toggles must never crash or log a draw/UI error. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class InteractionTest {

    private static void idle(int n) throws Exception {
        for (int k = 0; k < n; k++) { Thread.sleep(60); ShadowLooper.idleMainLooper(60, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    private static void layoutAndDraw(MainActivity a) {
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        ShadowLooper.idleMainLooper();
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, b);
    }

    /** x, y in the 1920 x 720 design; scaled into the car's 1820-wide window as DashView does. */
    private static void tap(View v, float x, float y) {
        float k = Math.min(v.getWidth() / Pal.W, v.getHeight() / Pal.H);
        x = x * k + (v.getWidth() - Pal.W * k) / 2;
        y = y * k + (v.getHeight() - Pal.H * k) / 2;
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent u = MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0);
        v.dispatchTouchEvent(d); v.dispatchTouchEvent(u);
        d.recycle(); u.recycle();
    }

    private static void collectClickables(View v, List<View> out) {
        if (v.isClickable() && v.getVisibility() == View.VISIBLE) out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectClickables(g.getChildAt(i), out);
        }
    }

    private static void assertNoErrors() {
        StringBuilder bad = new StringBuilder();
        int n = 0; for (ShadowLog.LogItem li : ShadowLog.getLogs()) if ("H6Dash".equals(li.tag)) { n++; if (n < 15) System.out.println("LOG " + li.type + " " + li.msg); }
        System.out.println("H6Dash log lines: " + n);
        for (ShadowLog.LogItem li : ShadowLog.getLogs()) {
            if (!"H6Dash".equals(li.tag) && !"AndroidRuntime".equals(li.tag)) continue;
            String m = li.msg == null ? "" : li.msg;
            if (m.startsWith("draw ") || m.startsWith("ui: ") || m.startsWith("page ") || m.startsWith("poll: ")
                    || li.type >= android.util.Log.ERROR) bad.append(li.tag).append(": ").append(m).append('\n');
        }
        assertEquals("errors logged:\n" + bad, "", bad.toString());
    }

    private static android.widget.ListView findList(View v) {
        if (v instanceof android.widget.ListView) return (android.widget.ListView) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            android.widget.ListView l = findList(((ViewGroup) v).getChildAt(i)); if (l != null) return l;
        }
        return null;
    }

    /** All data: open a signal's dialog, assign it to a slot, then clear it again. */
    private static void exerciseList(MainActivity a) throws Exception {
        android.widget.ListView lv = findList(a.getWindow().getDecorView());
        assertNotNull("All data list", lv);
        List<View> cl = new ArrayList<View>(); collectClickables(a.getWindow().getDecorView(), cl);
        for (View c : cl) if (c instanceof android.widget.TextView && "Changed only: on".contentEquals(((android.widget.TextView) c).getText())) c.performClick();
        idle(2);
        int n = lv.getAdapter().getCount();
        for (int w = 0; w < 50 && n <= 1; w++) { idle(1); n = lv.getAdapter().getCount(); }
        System.out.println("list rows=" + n);
        assertTrue("list has rows", n > 1);
        for (int pos = 1; pos < Math.min(n, 4); pos++) {
            lv.performItemClick(lv.getAdapter().getView(pos, null, lv), pos, lv.getAdapter().getItemId(pos));
            idle(2);
            android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            if (d == null) continue;
            android.widget.ListView items = d.getListView();
            if (items != null && items.getAdapter() != null && items.getAdapter().getCount() > 0) {
                items.performItemClick(items.getAdapter().getView(0, null, items), 0, 0);   // pick the first slot
                idle(2);
                android.app.AlertDialog d2 = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
                if (d2 != null && d2 != d && d2.isShowing()) {
                    View ok = d2.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
                    if (ok != null) ok.performClick();
                    idle(2);
                }
            }
            if (d.isShowing()) d.dismiss();
        }
        layoutAndDraw(a);
    }

    @After public void clear() { ShadowLog.clear(); }

    private void exercise(boolean demo) throws Exception {
        Intent i = new Intent().putExtra("demo", demo).putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        idle(8);
        layoutAndDraw(a);
        View dash = ((ViewGroup) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0)).getChildAt(0);

        for (int round = 0; round < 2; round++) {
            for (int tab = 0; tab < 11; tab++) {   // Drive, Trip, Trail, Climate, Vehicle, All data, Perf, Cabin, Off-road, Log, Test
                // switch with real taps: the section on the rail, then its sub-tab in the header
                DashView dv = (DashView) dash;
                float[] r = DashView.railItem(dv.sectionOf(tab));
                tap(dash, r[0], r[1]);
                idle(4);
                layoutAndDraw(a);
                float[] st = dv.subTab(tab);
                if (st != null) { tap(dash, st[0], st[1]); idle(4); layoutAndDraw(a); }
                assertEquals("tab " + tab + " reached through the rail", tab, a.currentTab());
                // tap a grid over the content area (canvas pages handle it; view pages ignore it)
                for (float y = 100; y < 710; y += 65) for (float x = 60; x < 1800; x += 120) tap(dash, x, y);
                if (tab == 5) exerciseList(a);
                // press every clickable view on view pages, except ones that launch other apps
                List<View> clicks = new ArrayList<View>();
                collectClickables(a.getWindow().getDecorView(), clicks);
                System.out.println("tab " + tab + " clickables=" + clicks.size());
                for (View c : clicks) {
                    CharSequence t = c instanceof android.widget.TextView ? ((android.widget.TextView) c).getText() : "";
                    String s = String.valueOf(t);
                    if (s.startsWith("Open")) continue;          // opens car apps: tested separately
                    try { c.performClick(); } catch (Throwable th) { fail("click '" + s + "' on tab " + tab + ": " + th); }
                    idle(1);
                }
                layoutAndDraw(a);
            }
            // lifecycle churn
            ac.pause(); idle(2); ac.resume(); idle(2);
            ac.pause().stop(); idle(2); ac.start().resume(); idle(4);
            layoutAndDraw(a);
            // demo flip through the intent path
            Intent j = new Intent().putExtra("demo", !demo).putExtra("tab", 5);
            ac.newIntent(j); idle(4); layoutAndDraw(a);
            ac.newIntent(new Intent().putExtra("demo", demo)); idle(4); layoutAndDraw(a);
        }
        ac.pause().stop().destroy();
        idle(2);
        assertNoErrors();
    }

    @Test public void demoNoCrash() throws Exception { exercise(true); }
    @Test public void noCarNoCrash() throws Exception { exercise(false); }

    @Test public void wordmarkOpensCarHome() throws Exception {
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", true)).setup();
        MainActivity a = ac.get();
        idle(4);
        layoutAndDraw(a);
        View dash = ((ViewGroup) ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0)).getChildAt(0);
        tap(dash, 1864, 44);   // HAVAL at the top of the rail
        idle(1);
        Intent next = ((org.robolectric.shadows.ShadowActivity) org.robolectric.shadow.api.Shadow.extract(a)).getNextStartedActivity();
        assertNotNull("home intent", next);
        assertTrue(next.hasCategory(Intent.CATEGORY_HOME));
        // a tap elsewhere on the top bar does nothing
        tap(dash, 900, 44);
        idle(1);
        org.junit.Assert.assertNull(((org.robolectric.shadows.ShadowActivity) org.robolectric.shadow.api.Shadow.extract(a)).getNextStartedActivity());
        ac.pause().stop().destroy();
        assertNoErrors();
    }

    @Test public void rotateConfigAndRecreate() throws Exception {
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", true)).setup();
        idle(4);
        ac.recreate(); idle(6);
        layoutAndDraw(ac.get());
        ac.pause().stop().destroy();
        assertNoErrors();
    }
}
