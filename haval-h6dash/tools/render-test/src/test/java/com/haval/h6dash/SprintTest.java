package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import aptiv.support.car.AptivCarHvacFunction;
import aptiv.support.car.AptivCarSettingFunction;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

import static org.junit.Assert.*;

/** The Perf tab's acceleration timer and peaks, from the car's speed at four readings a second. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class SprintTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");
    static final long T0 = 1_000_000L;

    /** Feeds a speed curve v(t seconds) at 4 Hz from `from` to `to` seconds. Returns the time reached. */
    interface Curve { double at(double s); }
    static long feed(Sprint sp, long start, double from, double to, Curve c) {
        long t = start;
        for (double s = from; s <= to + 1e-9; s += 0.25) { t = start + Math.round((s - from) * 1000); sp.step(t, c.at(s)); }
        return t;
    }

    @Test public void standingStartAndRolling() {
        Sprint sp = new Sprint();
        assertEquals("stop fully to start", sp.status(Sprint.E_0_100));
        long t = feed(sp, T0, 0, 2, s -> 0);                        // parked
        assertEquals("ready: go when you like", sp.status(Sprint.E_0_100));
        // 11 km/h every second, from 0 to 132 km/h
        t = feed(sp, t + 250, 0, 12, s -> 11 * s);
        // the clock starts at 1 km/h: 0-60 is (60-1)/11 s, 0-100 is (100-1)/11 s, 80-120 is 40/11 s
        assertEquals(59 / 11.0, sp.last[Sprint.E_0_60], 0.02);
        assertEquals(99 / 11.0, sp.last[Sprint.E_0_100], 0.02);
        assertEquals(40 / 11.0, sp.last[Sprint.E_80_120], 0.02);
        for (int e = 0; e < 3; e++) { assertEquals(sp.last[e], sp.best[e], 1e-9); assertTrue(sp.lastWasBest[e]); }
        assertEquals("stop fully to start", sp.status(Sprint.E_0_100));
        assertEquals("slow below 80 to arm", sp.status(Sprint.E_80_120));
        // a slower second run: last changes, best stays
        t = feed(sp, t + 250, 0, 15, s -> Math.max(0, 132 - 15 * s));    // brake to a stop
        assertEquals("ready: speed up through 80", sp.status(Sprint.E_80_120));
        t = feed(sp, t + 250, 0, 15, s -> 8 * s);
        assertEquals(99 / 8.0, sp.last[Sprint.E_0_100], 0.02);
        assertEquals(99 / 11.0, sp.best[Sprint.E_0_100], 0.02);
        assertFalse(sp.lastWasBest[Sprint.E_0_100]);
        assertEquals(40 / 8.0, sp.last[Sprint.E_80_120], 0.02);
    }

    @Test public void runningClockAndAborts() {
        Sprint sp = new Sprint();
        long t = feed(sp, T0, 0, 1, s -> 0);
        t = feed(sp, t + 250, 0, 3, s -> 10 * s);                    // 30 km/h after 3 s
        assertEquals("timing", sp.status(Sprint.E_0_100));
        assertEquals(2.9, sp.running(Sprint.E_0_100, t), 0.05);
        assertTrue("80-120 isn't running", Double.isNaN(sp.running(Sprint.E_80_120, t)));
        // lift off at 70: 0-60 counts, 0-100 is dropped
        t = feed(sp, t + 250, 3.25, 7, s -> 10 * s);   // carries on from 3 s without repeating a reading
        t = feed(sp, t + 250, 0, 2, s -> 70 - 4 * s);
        assertEquals(5.9, sp.last[Sprint.E_0_60], 0.05);
        assertTrue(Double.isNaN(sp.last[Sprint.E_0_100]));
        assertTrue(Double.isNaN(sp.running(Sprint.E_0_100, t)));
        assertEquals("stop fully to start", sp.status(Sprint.E_0_100));
        // too slow: over 30 s is not a run
        t = feed(sp, t + 250, 0, 8, s -> Math.max(0, 62 - 8 * s));
        t = feed(sp, t + 250, 0, 34, s -> 3 * s);
        assertEquals("60 came within 30 s", 59 / 3.0, sp.last[Sprint.E_0_60], 0.05);
        assertTrue("100 took 33 s", Double.isNaN(sp.last[Sprint.E_0_100]));
        assertEquals("best is still the quick one", 5.9, sp.best[Sprint.E_0_60], 0.05);
        // merge through 80 and settle at 95: the 80-120 clock stops after 3 s without gaining
        Sprint m = new Sprint();
        long tm = feed(m, T0, 0, 2, s -> 60);
        tm = feed(m, tm + 250, 0, 2, s -> 60 + 17.5 * s);           // 60 to 95 in 2 s
        assertEquals("timing", m.status(Sprint.E_80_120));
        tm = feed(m, tm + 250, 0, 2.5, s -> 95);
        assertEquals("still within 3 s", "timing", m.status(Sprint.E_80_120));
        tm = feed(m, tm + 250, 0, 1, s -> 95);
        assertEquals("slow below 80 to arm", m.status(Sprint.E_80_120));
        assertTrue(Double.isNaN(m.running(Sprint.E_80_120, tm)));
        // a slow but steady climb is still a run
        Sprint slow = new Sprint();
        long ts = feed(slow, T0, 0, 1, s -> 0);
        feed(slow, ts + 250, 0, 28, s -> 3.6 * s);
        assertEquals(99 / 3.6, slow.last[Sprint.E_0_100], 0.05);
        // readings stop for 3 s in the middle of a run: dropped
        t = feed(sp, t + 250, 0, 12, s -> Math.max(0, 102 - 9 * s));
        t = feed(sp, t + 250, 0, 4, s -> 12 * s);
        t = feed(sp, t + 3000, 4, 9, s -> 12 * s);
        assertTrue(Double.isNaN(sp.last[Sprint.E_0_100]));
        // the signal glitches from 0 to 120 in one reading: not a run
        Sprint g = new Sprint();
        t = feed(g, T0, 0, 1, s -> 0);
        g.step(t + 250, 120);
        assertTrue(Double.isNaN(g.last[Sprint.E_0_100]));
        assertTrue(Double.isNaN(g.last[Sprint.E_0_60]));
        // NaN speed drops a run
        Sprint n = new Sprint();
        t = feed(n, T0, 0, 1, s -> 0);
        t = feed(n, t + 250, 0, 3, s -> 10 * s);
        n.step(t + 250, Double.NaN);
        assertTrue(Double.isNaN(n.running(Sprint.E_0_100, t + 250)));
    }

    @Test public void keptAcrossRestartsAndReset() {
        SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("sprint-test", Context.MODE_PRIVATE);
        Sprint sp = new Sprint();
        long t = feed(sp, T0, 0, 1, s -> 0);
        feed(sp, t + 250, 0, 12, s -> 11 * s);
        assertTrue(sp.dirty);
        SharedPreferences.Editor e = p.edit(); sp.save(e); e.commit();
        assertFalse(sp.dirty);
        Sprint back = new Sprint();
        back.load(p);
        assertEquals(sp.best[Sprint.E_0_100], back.best[Sprint.E_0_100], 1e-6);
        assertEquals(sp.last[Sprint.E_80_120], back.last[Sprint.E_80_120], 1e-6);
        back.resetBest();
        for (int i = 0; i < 3; i++) { assertTrue(Double.isNaN(back.best[i])); assertTrue(Double.isNaN(back.last[i])); }
        assertEquals("—", Sprint.secs(Double.NaN));
        assertEquals("9.0 s", Sprint.secs(9.0));
        // peaks
        Sprint.Peaks pk = new Sprint.Peaks();
        pk.note(80, 3000, Double.NaN, 90, Double.NaN, 40);
        pk.note(120, 2500, 0.9, 95, 101, Double.NaN);
        pk.note(60, 5510, 0.4, 88, 99, 35);
        assertEquals("120", pk.text(0));
        assertEquals("5510", pk.text(1));
        assertEquals("0.90", pk.text(2));
        assertEquals("95", pk.text(3));
        assertEquals("101", pk.text(4));
        assertEquals("40", pk.text(5));
        pk.reset(T0);
        assertEquals("—", pk.text(0));
        assertEquals(T0, pk.since);
    }

    // ------------------------------------------------------------------ in the app
    @After public void carOff() { android.car.Car.available = false; }

    private static Car carOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("car");
        f.setAccessible(true);
        return (Car) f.get(a);
    }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 50) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    private static void shoot(MainActivity a, String name) throws Exception {
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        ShadowLooper.idleMainLooper();
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, b);
        new File(OUT).mkdirs();
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, name))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
    }

    /** A real launch through the app's read path: the time lands on the Perf tab and is kept. */
    @Test public void launchInTheApp() throws Exception {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarHvacFunction.VALUES.clear();
        AptivCarSettingFunction.initFailures = 0;
        AptivCarSettingFunction.GEAR = null;
        AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.dead = false;
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        CarPropertyManager.put(Car.P_RPM, 0, 800f);
        CarPropertyManager.put(Car.P_GEAR_SEL, 0, 8);
        CarPropertyManager.put(Car.P_ODO, 0, 61234f);
        CarPropertyManager.put(Car.P_OIL, 0, 91f);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 6);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && !"LIVE".equals(car.sourceLabel())) pump(200);
        pump(1000);
        assertEquals("ready: go when you like", car.sprint.status(Sprint.E_0_100));
        // 0 to 110 km/h at 25 km/h a second, as the car's speed signal
        long start = System.currentTimeMillis();
        for (;;) {
            double s = (System.currentTimeMillis() - start) / 1000.0;
            double v = Math.min(110, 25 * s);
            CarPropertyManager.put(Car.P_SPEED, 0, (float) (v / Car.CAN_STEP_KMH));
            CarPropertyManager.put(Car.P_RPM, 0, (float) (800 + 45 * v));
            if (s > 2.4 && s < 2.6) shoot(a, "live-perf-timing.png");
            if (v >= 110 && s > 5) break;
            pump(50);
        }
        pump(1500);
        double t100 = car.sprint.last[Sprint.E_0_100];
        System.out.println("SprintTest: 0-100 in the app = " + t100 + " s (expected about " + (99 / 25.0) + ")");
        assertEquals(99 / 25.0, t100, 0.35);
        assertEquals(59 / 25.0, car.sprint.last[Sprint.E_0_60], 0.35);
        assertEquals(110, car.peaks.max[0], 0.5);
        assertEquals(800 + 45 * 110, car.peaks.max[1], 50);
        assertEquals("oil from the car", 91, car.peaks.max[4], 1e-9);
        assertEquals("kept for next time", t100, car.prefs.getFloat("sprint.1.best", Float.NaN), 1e-3);
        shoot(a, "live-perf.png");

        // reset best times: not while moving; parked, it asks first
        a.askResetBest();
        pump(200);
        assertNull("no dialog while moving", org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        pump(800);
        a.askResetBest();
        pump(200);
        android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);
        assertFalse("still there until confirmed", Double.isNaN(car.sprint.best[Sprint.E_0_100]));
        d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        pump(200);
        assertTrue(Double.isNaN(car.sprint.best[Sprint.E_0_100]));
        assertTrue(Double.isNaN(car.prefs.getFloat("sprint.1.best", Float.NaN)));

        // reset peaks with the button on the tab (a tap in design units)
        PerfPage perf = null;
        Field pf = MainActivity.class.getDeclaredField("pages"); pf.setAccessible(true);
        for (Object p : (java.util.List<?>) pf.get(a)) if (p instanceof PerfPage) perf = (PerfPage) p;
        assertNotNull(perf);
        assertTrue(perf.tap(1162, 704));
        for (int w = 0; w < 15 && Double.isNaN(car.peaks.max[0]); w++) pump(200);   // the next car reading refills it
        assertEquals("peaks start again from what the car shows now", 0, car.peaks.max[0], 0.5);
        ac.pause().stop().destroy();
    }

    /** Demo data fills the tab with sample times; the real ones aren't touched. */
    @Test public void demoNumbers() throws Exception {
        Intent i = new Intent().putExtra("demo", true).putExtra("tab", 6);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        pump(1500);
        assertEquals(8.3, car.sprint().last[Sprint.E_0_100], 1e-9);
        assertTrue(Double.isNaN(car.sprint.last[Sprint.E_0_100]));
        assertFalse(Double.isNaN(car.engLoad));
        a.askResetBest();   // does nothing in demo
        pump(200);
        assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
        ac.pause().stop().destroy();
    }
}
