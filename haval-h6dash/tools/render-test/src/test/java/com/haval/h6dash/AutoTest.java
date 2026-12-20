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
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.List;
import static org.junit.Assert.*;

/** Automations: remember drive mode and automatic heating, once a drive. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class AutoTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    @Before public void carOn() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.SENT.clear();
        AptivCarSettingFunction.dead = false;
        AptivCarSettingFunction.GEAR = null;
        AptivCarHvacFunction.VALUES.clear();
        AptivCarHvacFunction.SENT.clear();
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);                  // ignition on
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 100);   // raw x 0.5 - 40 = 10.0 °C
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 0);   // the car starts in Standard
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_D, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_WHEEL_HEAT, 0);
        Auto.reset();
        Auto.modeHoldMs = 3000; Auto.modeRetryMs = 1500;
    }

    private ActivityController<MainActivity> ac;

    @After public void carOff() throws Exception {
        if (ac != null) { ac.pause().stop().destroy(); ac = null; }
        pump(500);
        android.car.Car.available = false; Auto.reset(); Auto.modeHoldMs = 20000; Auto.modeRetryMs = 6000;
    }

    private MainActivity start(boolean mode, boolean heat, int below) {
        android.content.SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0);
        p.edit().clear().putBoolean("demo", false).putBoolean("controls.on", false).putInt(Auto.K_START_MODE, mode ? 6 : -1)
                .putBoolean(Auto.K_HEAT, heat).putInt(Auto.K_HEAT_BELOW, below).commit();
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 11);
        ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        return ac.get();
    }

    @Test public void setsDriveModeAtStart() throws Exception {
        MainActivity a = start(true, false, 10);   // Eco at start
        Car car = carOf(a);
        assertFalse("works without the Controls switch", car.controls.enabled());
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting 57=6"), 15000);
        assertEquals("[setting 57=6]", AptivCarSettingFunction.SENT.toString());
        // the car puts its own mode back a few seconds in: set again
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 0);
        waitFor(() -> AptivCarSettingFunction.SENT.size() == 2, 15000);
        assertEquals("setting 57=6", AptivCarSettingFunction.SENT.get(1));
        render(a, "live-vehicle-auto.png");
        // held: then the driver's own pick stays for the drive
        pump(4500);
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 1);
        pump(4000);
        assertEquals(AptivCarSettingFunction.SENT.toString(), 2, AptivCarSettingFunction.SENT.size());
        // engine off and on again: Eco again
        CarPropertyManager.put(Car.P_IGN, 0, 2);
        pump(3000);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        waitFor(() -> AptivCarSettingFunction.SENT.size() == 3, 15000);
        assertEquals("setting 57=6", AptivCarSettingFunction.SENT.get(2));
    }

    @Test public void coldStartHeating() throws Exception {
        MainActivity a = start(false, true, 12);   // 10 °C outside, heat below 12
        Car car = carOf(a);
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting 64=2"), 20000);
        pump(3000);
        assertEquals("seat only: this H6 has no wheel heat", "[setting 64=2]", AptivCarSettingFunction.SENT.toString());
        assertTrue(Auto.last, Auto.last.startsWith("Cold start"));
        // the driver turns the seat off: it stays off
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_D, 0);
        pump(7000);
        assertEquals(AptivCarSettingFunction.SENT.toString(), 1, AptivCarSettingFunction.SENT.size());
    }

    @Test public void warmEnoughDoesNothing() throws Exception {
        start(false, true, 5);
        pump(9000);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.isEmpty());
    }

    @Test public void openedMidDriveDoesNothing() throws Exception {
        CarPropertyManager.put(Car.P_SPEED, 0, 2000f);   // raw count: well over 3 km/h
        start(true, true, 30);
        pump(9000);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.isEmpty());
    }

    interface Cond { boolean ok() throws Exception; }
    private static void waitFor(Cond c, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end && !c.ok()) pump(200);
        assertTrue("timed out; sent " + AptivCarSettingFunction.SENT + ", last " + Auto.last, c.ok());
    }

    private static void render(MainActivity a, String name) throws Exception {
        pump(300);
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        Bitmap bm = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, bm);
        if (name == null) return;
        new File(OUT).mkdirs();
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, name))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
    }

    private static Car carOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("car");
        f.setAccessible(true);
        return (Car) f.get(a);
    }

    @SuppressWarnings("unchecked")
    private static List<Page> pagesOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("pages");
        f.setAccessible(true);
        return (List<Page>) f.get(a);
    }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }
}
