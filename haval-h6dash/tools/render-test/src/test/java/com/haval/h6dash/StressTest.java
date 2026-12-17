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
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;

import static org.junit.Assert.*;

/** Garbage from the car service: every screen must keep drawing and show "—" rather than nonsense. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class StressTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    @Before public void carOn() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarHvacFunction.VALUES.clear();
        AptivCarSettingFunction.initFailures = 0;
    }
    @After public void carOff() { android.car.Car.available = false; }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    private static boolean okOrNaN(double v, double lo, double hi) { return Double.isNaN(v) || (v >= lo && v <= hi); }

    @Test public void garbageValues() throws Exception {
        CarPropertyManager.put(Car.P_SPEED, 0, Float.POSITIVE_INFINITY);
        CarPropertyManager.put(Car.P_RPM, 0, -5000f);
        CarPropertyManager.put(Car.P_GEAR_SEL, 0, 12345);
        CarPropertyManager.put(Car.P_GEAR_CUR, 0, Integer.MIN_VALUE);
        CarPropertyManager.put(Car.P_OUTSIDE, 0, Float.NaN);
        CarPropertyManager.put(Car.P_CABIN, Car.A_DRIVER, new Float[]{21f, 22f});
        CarPropertyManager.put(Car.P_FUEL, 0, -1f);
        CarPropertyManager.put(Car.P_FUEL_CAP, 0, 0f);
        CarPropertyManager.put(Car.P_RANGE, 0, 3.4e38f);
        CarPropertyManager.put(Car.P_ODO, 0, -12f);
        CarPropertyManager.put(Car.P_IGN, 0, 99);
        CarPropertyManager.put(Car.P_PBRAKE, 0, "yes");
        CarPropertyManager.put(Car.P_AC, Car.A_HVAC, new Integer[0]);
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_FRONT, -32768);
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_REAR, 65535);
        AptivCarSettingFunction.VALUES.put(Car.F_BARO, Integer.MAX_VALUE);
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 255);
        AptivCarSettingFunction.VALUES.put(Car.F_DIFF_MID, 7);
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_D, 200);
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.VALUES.put(Car.F_TP[i], Integer.MAX_VALUE); AptivCarSettingFunction.VALUES.put(Car.F_TT[i], 255); }
        AptivCarHvacFunction.VALUES.put(Car.H_T10_DRIVER, 9999);
        AptivCarHvacFunction.VALUES.put(Car.H_T10_PASS, -1);
        AptivCarHvacFunction.VALUES.put(Car.H_FAN8, 99);
        AptivCarHvacFunction.VALUES.put(Car.H_AC, 255);
        AptivCarHvacFunction.VALUES.put(Car.H_AUTO, 2);
        AptivCarHvacFunction.VALUES.put(Car.H_POWER, 7);
        AptivCarHvacFunction.VALUES.put(Car.H_REAR_DEF, -1);

        Intent i = new Intent();
        i.putExtra("demo", false);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Field f = MainActivity.class.getDeclaredField("car"); f.setAccessible(true);
        Car car = (Car) f.get(a);
        pump(4000);

        StringBuilder bad = new StringBuilder();
        if (!okOrNaN(car.speedKmh, 0, 300)) bad.append(" speed=").append(car.speedKmh);
        if (!okOrNaN(car.rpm, 0, 9000)) bad.append(" rpm=").append(car.rpm);
        if (!okOrNaN(car.outsideC, -50, 70)) bad.append(" outside=").append(car.outsideC);
        if (!okOrNaN(car.fuelPct, 0, 100)) bad.append(" fuel=").append(car.fuelPct);
        if (!okOrNaN(car.rangeKm, 0, 2000)) bad.append(" range=").append(car.rangeKm);
        if (!okOrNaN(car.odoKm, 0, 2000000)) bad.append(" odo=").append(car.odoKm);
        if (!okOrNaN(car.frontTq, -2000, 5000) || !okOrNaN(car.rearTq, -2000, 5000)) bad.append(" torque=").append(car.frontTq).append('/').append(car.rearTq);
        if (!okOrNaN(car.frontShare(), 0, 100)) bad.append(" share=").append(car.frontShare());
        if (!okOrNaN(car.baroKpa, 30, 110)) bad.append(" baro=").append(car.baroKpa);
        for (int k = 0; k < 4; k++) {
            if (!okOrNaN(car.tyreBar[k], 0, 6)) bad.append(" tyre").append(k).append('=').append(car.tyreBar[k]);
            if (!okOrNaN(car.tyreC[k], -40, 150)) bad.append(" tyreC").append(k).append('=').append(car.tyreC[k]);
        }
        if (!okOrNaN(car.tDriver, 10, 35) || !okOrNaN(car.tPass, 10, 35)) bad.append(" set=").append(car.tDriver).append('/').append(car.tPass);
        if (car.seatHeatD != null) bad.append(" seatHeat=").append(car.seatHeatD);
        if (car.driveMode != -1) bad.append(" mode=").append(car.driveMode);
        if (car.diffMid != null) bad.append(" diff=").append(car.diffMid);
        if (!Double.isNaN(car.fuelPct)) bad.append(" fuelPct=").append(car.fuelPct);
        if (car.ac != null || car.auto != null || car.hvacPower != null || car.rearDef != null) bad.append(" hvac=").append(car.ac).append('/').append(car.auto).append('/').append(car.hvacPower).append('/').append(car.rearDef);
        if (!okOrNaN(car.fan, 0, 10)) bad.append(" fan=").append(car.fan);

        new File(OUT).mkdirs();
        for (int tab = 0; tab < 7; tab++) {
            a.onTab(tab);
            View root = a.getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, CarScreen.W, 720);
            pump(1200);
            Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
            CarScreen.draw(root, b);
            try (FileOutputStream fo = new FileOutputStream(new File(OUT, "stress-" + tab + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        }
        for (ShadowLog.LogItem it : ShadowLog.getLogs()) {
            if (!"H6Dash".equals(it.tag)) continue;
            if (it.msg.startsWith("poll: ") || it.msg.startsWith("ui: ") || it.msg.startsWith("draw ")) bad.append(" log:").append(it.msg);
        }
        ac.pause().stop().destroy();
        assertEquals("", bad.toString());
    }
}
