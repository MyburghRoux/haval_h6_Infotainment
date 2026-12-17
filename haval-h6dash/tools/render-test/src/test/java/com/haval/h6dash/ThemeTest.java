package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import aptiv.support.car.AptivCarHvacFunction;
import aptiv.support.car.AptivCarSettingFunction;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

import static org.junit.Assert.*;

/** Night look: follows the car's night flag with a short wait each way, or the driver's choice. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ThemeTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    @Before public void carOn() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarHvacFunction.VALUES.clear();
        AptivCarSettingFunction.initFailures = 0;
        AptivCarSettingFunction.GEAR = null;
        AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.dead = false;
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (60 / Car.CAN_STEP_KMH));
        CarPropertyManager.put(Car.P_RPM, 0, 2100f);
        CarPropertyManager.put(Car.P_GEAR_SEL, 0, 8);
        CarPropertyManager.put(Car.P_OUTSIDE, 0, 24);
        CarPropertyManager.put(Car.P_FUEL, 0, 29000f);
        CarPropertyManager.put(Car.P_FUEL_CAP, 0, 58000f);
        CarPropertyManager.put(Car.P_ODO, 0, 61234f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        CarPropertyManager.put(Car.P_NIGHT, 0, true);       // headlights on
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_FRONT, 45);
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_REAR, 55);
        for (int i = 0; i < 4; i++) AptivCarSettingFunction.VALUES.put(Car.F_TP[i], 240000);
        AptivCarSettingFunction.VALUES.put(Car.F_TP[2], 150000);   // one low tyre: still amber at night
        AptivCarHvacFunction.VALUES.put(Car.H_POWER, 1);
        AptivCarHvacFunction.VALUES.put(Car.H_T10_DRIVER, 200);
        AptivCarHvacFunction.VALUES.put(Car.H_FAN8, 3);
    }

    @After public void carOff() { android.car.Car.available = false; Pal.apply(false); }

    private static Car carOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("car");
        f.setAccessible(true);
        return (Car) f.get(a);
    }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    private static void shoot(MainActivity a, String name) throws Exception {
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        ShadowLooper.idleMainLooper();
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, b);
        if (name != null) try (FileOutputStream fo = new FileOutputStream(new File(OUT, name))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        lastShot = b;
    }
    private static Bitmap lastShot;

    @Test public void waitsBeforeSwitching() {
        Car.AutoNight n = new Car.AutoNight();
        long t = 1_000_000;
        assertFalse("no flag: stays as it is", n.step(null, t));
        assertFalse(n.step(1, t));
        assertFalse("not yet", n.step(1, t + 2900));
        assertTrue("dark after 3 s of night", n.step(1, t + 3000));
        // a bright moment (under a streetlight, out of a short tunnel) doesn't flick it back
        assertTrue(n.step(0, t + 4000));
        assertTrue(n.step(0, t + 20000));
        assertTrue("the wait starts again", n.step(1, t + 21000));
        assertTrue(n.step(0, t + 22000));
        assertTrue(n.step(0, t + 41000));
        assertFalse("light again after 20 s of day", n.step(0, t + 42000));
        assertFalse("losing the flag keeps the look", n.step(null, t + 50000));
        // the clock going backwards doesn't get it stuck
        assertFalse(n.step(1, t + 60000));
        assertFalse(n.step(1, t + 1000));
        assertTrue(n.step(1, t + 4000));
    }

    @Test public void twoPalettes() {
        Pal.apply(false);
        int day = Pal.BG, g = Pal.gen;
        assertFalse("same look twice changes nothing", Pal.apply(false));
        assertEquals(g, Pal.gen);
        assertTrue(Pal.apply(true));
        assertEquals(g + 1, Pal.gen);
        assertEquals("black for the OLED screen", 0xFF000000, Pal.BG);
        assertNotEquals(day, Pal.BG);
        // warnings stay amber: more red than blue
        for (int c : new int[]{Pal.WARN, Pal.WARN2}) assertTrue(((c >> 16) & 0xFF) > (c & 0xFF) + 80);
        // night: light text on black; day: dark text on the cream headliner colour
        int nightText = Pal.TEXT;
        assertTrue((nightText & 0xFF) > 0x80);
        Pal.apply(false);
        assertEquals("cream by day", 0xFFEFE6D4, Pal.BG);
        assertTrue((Pal.TEXT & 0xFF) < 0x40);
        assertTrue("the rail stays dark with light text", (Pal.RAIL & 0xFF) < 0x40 && (Pal.RAIL_TEXT & 0xFF) > 0xC0);
    }

    @Test public void followsHeadlightsAndRenders() throws Exception {
        new File(OUT).mkdirs();
        Pal.apply(false);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        assertEquals(Car.THEME_AUTO, car.theme());
        assertFalse("starts in the day look", Pal.night);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && !Pal.night) pump(200);
        assertTrue("dark once the night flag has been on a while", Pal.night);
        for (int tab = 0; tab < 7; tab++) {
            a.onTab(tab);
            pump(1200);
            shoot(a, "night-" + tab + ".png");
            int px = lastShot.getPixel(CarScreen.X0 + 4, 700);
            assertEquals("tab " + tab + ": black edge", 0, (px & 0xFFFFFF) > 0x101010 ? 1 : 0);
        }
        // a view page rebuilt in the day look when the headlights go off
        a.onTab(4);
        pump(600);
        CarPropertyManager.put(Car.P_NIGHT, 0, false);
        until = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < until && Pal.night) pump(500);
        assertFalse("light again", Pal.night);
        pump(600);
        shoot(a, null);
        assertTrue("day background", (lastShot.getPixel(CarScreen.X0 + 4, 700) & 0xFFFFFF) > 0x080808);
        ac.pause().stop().destroy();
    }

    @Test public void driverChoosesTheLook() throws Exception {
        Pal.apply(false);
        CarPropertyManager.put(Car.P_NIGHT, 0, false);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 4);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && !car.moving()) pump(200);
        a.onClock();
        pump(300);
        assertNull("no dialog while moving", org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (0 / Car.CAN_STEP_KMH));
        pump(800);
        Field hf = MainActivity.class.getDeclaredField("host"); hf.setAccessible(true);
        android.widget.FrameLayout host = (android.widget.FrameLayout) hf.get(a);
        View camView = host.getChildAt(0);
        assertNotNull(camView);
        int[] picks = {Car.THEME_NIGHT, Car.THEME_DAY, Car.THEME_AUTO};
        boolean[] want = {true, false, false};
        for (int k = 0; k < picks.length; k++) {
            a.onClock();
            pump(300);
            android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(d);
            android.widget.ListView lv = d.getListView();
            assertEquals(3, lv.getAdapter().getCount());
            lv.performItemClick(lv.getAdapter().getView(picks[k], null, lv), picks[k], picks[k]);
            pump(300);
            assertEquals(picks[k], car.theme());
            assertEquals("pick " + picks[k], want[k], Pal.night);
            shoot(a, null);   // the Vehicle tab rebuilds cleanly in each look
        }
        a.onClock(); pump(300);
        android.app.AlertDialog d0 = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        d0.getListView().performItemClick(d0.getListView().getAdapter().getView(2, null, d0.getListView()), 2, 2);   // Night
        pump(300);
        assertTrue(Pal.night);
        a.onTab(5); pump(300); a.onTab(4); pump(300);
        assertNotSame("the Vehicle tab is rebuilt in the new look", camView, host.getChildAt(0));
        // the tap on the clock reaches it
        DashView dv = null;
        View root = a.getWindow().getDecorView();
        java.util.ArrayDeque<View> q = new java.util.ArrayDeque<View>(); q.add(root);
        while (!q.isEmpty() && dv == null) {
            View v = q.poll();
            if (v instanceof DashView) dv = (DashView) v;
            else if (v instanceof android.view.ViewGroup) for (int c = 0; c < ((android.view.ViewGroup) v).getChildCount(); c++) q.add(((android.view.ViewGroup) v).getChildAt(c));
        }
        assertNotNull(dv);
        long t0 = android.os.SystemClock.uptimeMillis();
        dv.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, 60, 44, 0));
        dv.dispatchTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 50, android.view.MotionEvent.ACTION_UP, 60, 44, 0));
        pump(300);
        android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(d.isShowing());
        ac.pause().stop().destroy();
    }
}
