package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Intent;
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
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.List;
import static org.junit.Assert.*;

/** A second-by-second CSV of what the car reported, for checking a drive afterwards. No position in it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class DriveLogTest {

    @Before public void carOn() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.dead = false;
        AptivCarHvacFunction.VALUES.clear();
        CarPropertyManager.put(Car.P_SPEED, 0, 409f);          // the 2026-12-15 drive: 409 raw = 23 km/h
        CarPropertyManager.put(Car.P_SPEED_DISPLAY, 0, 23f);
        CarPropertyManager.put(Car.P_RPM, 0, 1500f);
        CarPropertyManager.put(Car.P_ODO, 0, 61234f);
        AptivCarHvacFunction.VALUES.put(Car.H_AC, 1);
    }

    @After public void carOff() { android.car.Car.available = false; }

    @Test public void writesOneLineASecond() throws Exception {
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class,
                new Intent().putExtra("demo", false).putExtra("tab", 0)).setup();
        Car car = carOf(ac.get());
        File dir = car.driveLog.dir();
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (car.driveLog.file() == null || lines(car).size() < 4)) pump(300);
        car.driveLog.flush();
        List<String> l = lines(car);
        assertTrue("lines: " + l.size(), l.size() >= 4);
        assertEquals(DriveLog.HEADER, l.get(0));
        String[] head = l.get(0).split(",");
        for (String h : head) assertFalse("no position in the log: " + h, h.contains("lat") || h.contains("lon"));
        String[] row = l.get(l.size() - 1).split(",", -1);
        assertEquals(head.length, row.length);
        assertEquals("409.0", row[1]);                       // raw
        assertEquals(23.0, Double.parseDouble(row[2]), 0.1);   // km/h from 0.05625 steps
        assertEquals("23.0", row[3]);                        // display speed property
        assertEquals("1", row[18]);                          // A/C
        assertTrue(dir.getPath(), dir.getPath().contains("drive"));
        ac.pause().stop().destroy();
    }

    @Test public void keepsAtMostTwentyFiles() throws Exception {
        DriveLog d = new DriveLog(org.robolectric.RuntimeEnvironment.getApplication());
        d.dir().mkdirs();
        for (int i = 0; i < 30; i++) new File(d.dir(), String.format("drive-20260101-%06d.csv", i)).createNewFile();
        Car car = new Car(org.robolectric.RuntimeEnvironment.getApplication());
        d.write(car);
        d.close();
        assertEquals(DriveLog.KEEP, d.dir().listFiles().length);
        assertFalse("oldest went first", new File(d.dir(), "drive-20260101-000000.csv").exists());
    }

    private static List<String> lines(Car car) throws Exception {
        File f = car.driveLog.file();
        car.driveLog.flush();
        return f == null || !f.exists() ? java.util.Collections.<String>emptyList() : Files.readAllLines(f.toPath());
    }

    private static Car carOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("car");
        f.setAccessible(true);
        return (Car) f.get(a);
    }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }
}
