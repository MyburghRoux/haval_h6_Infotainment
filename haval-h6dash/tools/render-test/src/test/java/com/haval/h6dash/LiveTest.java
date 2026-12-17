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

/**
 * Feeds fake car-service data through the app's real read path: android.car.Car ->
 * CarPropertyManager with Android 9's typed getProperty(Class, id, area) and its
 * exact-class check, plus the Aptiv vendor functions. Then renders every tab.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class LiveTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    @Before public void carOn() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarHvacFunction.VALUES.clear();
        AptivCarSettingFunction.initFailures = 2;          // cold vendor service: first inits fail
        AptivCarSettingFunction.GEAR = null;
        AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.dead = false;

        CarPropertyManager.put(Car.P_SPEED, 0, (float) (60 / Car.CAN_STEP_KMH));       // raw CAN steps, as this H6 sends them
        CarPropertyManager.put(Car.P_RPM, 0, 2100f);
        CarPropertyManager.put(Car.P_GEAR_SEL, 0, 8);      // D
        CarPropertyManager.put(Car.P_GEAR_CUR, 0, 0x40);   // 3rd
        CarPropertyManager.put(Car.P_OUTSIDE, 0, 24);      // vendor quirk: Integer on a FLOAT id
        CarPropertyManager.put(Car.P_CABIN, Car.A_DRIVER, 22f);
        CarPropertyManager.put(Car.P_FUEL, 0, 29000f);
        CarPropertyManager.put(Car.P_FUEL_CAP, 0, 58000f);
        CarPropertyManager.put(Car.P_RANGE, 0, 420000f);
        CarPropertyManager.put(Car.P_ODO, 0, 61234f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        CarPropertyManager.put(Car.P_PBRAKE, 0, false);
        CarPropertyManager.put(Car.P_AC, Car.A_HVAC, true);

        AptivCarSettingFunction.VALUES.put(Car.F_TQ_FRONT, 45);
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_REAR, 55);
        AptivCarSettingFunction.VALUES.put(Car.F_DIFF_FRONT, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_DIFF_MID, 1);
        AptivCarSettingFunction.VALUES.put(Car.F_DIFF_REAR, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_BARO, 862);       // hPa -> 86.2 kPa
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 1);
        for (int i = 0; i < 4; i++) {
            AptivCarSettingFunction.VALUES.put(Car.F_TP[i], 240000 + i * 2000);   // Pa
            AptivCarSettingFunction.VALUES.put(Car.F_TT[i], 31 + i);
        }
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_D, 2);
        AptivCarHvacFunction.VALUES.put(Car.H_POWER, 1);
        AptivCarHvacFunction.VALUES.put(Car.H_AUTO, 1);
        AptivCarHvacFunction.VALUES.put(Car.H_AC, 1);         // vendor value wins over the AOSP sample layer
        CarPropertyManager.put(Car.P_RECIRC, Car.A_HVAC, true); // AOSP says on, vendor says off: vendor wins
        AptivCarHvacFunction.VALUES.put(Car.H_RECIRC, 1);       // the car's own screen: 1 = fresh air, 0 = recirculating
        AptivCarHvacFunction.VALUES.put(Car.H_T10_DRIVER, 200);   // 20 °C (tenths, as this H6 reads it)
        AptivCarHvacFunction.VALUES.put(Car.H_T10_PASS, 210);    // 21 °C
        AptivCarHvacFunction.VALUES.put(Car.H_FAN8, 3);
        AptivCarHvacFunction.VALUES.put(Car.H_AIRFLOW, 1);    // face and feet
    }

    @After public void carOff() { android.car.Car.available = false; }

    private static Car carOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("car");
        f.setAccessible(true);
        return (Car) f.get(a);
    }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    @Test public void liveDataFlowsAndRenders() throws Exception {
        Intent i = new Intent();
        i.putExtra("demo", false);
        i.putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (Double.isNaN(car.tDriver) || Double.isNaN(car.outsideC))) pump(200);
        pump(1200);

        assertEquals("LIVE", car.sourceLabel());
        assertEquals(60.0, car.speedKmh, 0.1);
        assertEquals(2100.0, car.rpm, 0.1);
        assertEquals("D", Car.gearText(car.gearSel, car.gearCur));
        assertEquals("Integer on a FLOAT id still reads", 24.0, car.outsideC, 0.01);
        assertEquals(22.0, car.cabinC, 0.01);
        assertEquals(50.0, car.fuelPct, 0.1);
        assertEquals(420.0, car.rangeKm, 0.1);
        assertEquals(4, car.ignition);
        assertEquals(Integer.valueOf(0), car.parkBrake);
        assertEquals(Integer.valueOf(1), car.ac);
        assertEquals(Integer.valueOf(1), car.auto);
        assertEquals(Integer.valueOf(0), car.recirc);
        assertEquals(20.0, car.tDriver, 0.01);
        assertEquals(21.0, car.tPass, 0.01);
        assertEquals(3.0, car.fan, 0.01);
        assertEquals(1, car.airflow);
        assertEquals(45.0, car.frontShare(), 0.1);
        assertEquals(86.2, car.baroKpa, 0.01);
        assertEquals(2.4, car.tyreBar[0], 0.001);
        assertEquals(31.0, car.tyreC[0], 0.01);
        assertEquals(Integer.valueOf(1), car.diffMid);
        assertEquals(Integer.valueOf(2), car.seatHeatD);

        // The vendor gear call, when the firmware has it, wins over the standard prop (as the stock launcher does).
        AptivCarSettingFunction.GEAR = 1;
        pump(600);
        assertEquals("R", Car.gearText(car.gearSel, car.gearCur));
        AptivCarSettingFunction.GEAR = 9;                   // nonsense: back to the standard prop
        pump(600);
        assertEquals("D", Car.gearText(car.gearSel, car.gearCur));
        AptivCarSettingFunction.GEAR = null;

        // Cluster functions GWM's home screen reads: its range wins (so the app matches the dash);
        // its outside temperature only fills in when the standard one is missing.
        AptivCarSettingFunction.VALUES.put(Car.F_CLUSTER_RANGE, 433);
        AptivCarSettingFunction.VALUES.put(Car.F_CLUSTER_OUTSIDE, 126);     // 126 x 0.5 - 40 = 23
        pump(1600);
        assertEquals(433.0, car.rangeKm, 0.1);
        assertEquals("standard outside temperature still first", 24.0, car.outsideC, 0.01);
        CarPropertyManager.put(Car.P_OUTSIDE, 0, 200);                    // out of range: no standard value
        pump(1600);
        assertEquals(23.0, car.outsideC, 0.01);
        AptivCarSettingFunction.VALUES.put(Car.F_CLUSTER_RANGE, 0xFFFF);   // no value: back to the standard range
        pump(1600);
        assertEquals(420.0, car.rangeKm, 0.1);
        AptivCarSettingFunction.VALUES.remove(Car.F_CLUSTER_RANGE);
        AptivCarSettingFunction.VALUES.remove(Car.F_CLUSTER_OUTSIDE);
        CarPropertyManager.put(Car.P_OUTSIDE, 0, 24);

        // The typed lookup must settle: after warm-up, reads stay bounded (no per-tick retry storm).
        int r0 = CarPropertyManager.reads;
        pump(2000);
        int perSec = (CarPropertyManager.reads - r0) / 2;
        System.out.println("LiveTest: property reads per second = " + perSec);
        assertTrue("reads/s " + perSec, perSec < 200);

        // A value change shows up on the next tick.
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (100 / Car.CAN_STEP_KMH));
        pump(800);
        assertEquals(100.0, car.speedKmh, 0.1);

        new File(OUT).mkdirs();
        for (int tab = 0; tab < 7; tab++) {
            a.onTab(tab);
            View root = a.getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, CarScreen.W, 720);
            pump(1500);
            root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, CarScreen.W, 720);
            ShadowLooper.idleMainLooper();
            Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
            CarScreen.draw(root, b);
            try (FileOutputStream fo = new FileOutputStream(new File(OUT, "live-" + tab + ".png"))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, fo);
            }
        }
        // Save report on All data writes every signal with its live value.
        a.onTab(5);
        pump(800);
        View btn = findView(a.getWindow().getDecorView(), "Save report");
        assertNotNull(btn);
        btn.performClick();
        pump(1500);
        File rep = new File(a.getExternalFilesDir(null), "h6dash-report.txt");
        if (!rep.exists()) rep = new File(a.getFilesDir(), "h6dash-report.txt");
        assertTrue(rep.getPath(), rep.exists());
        String txt = new String(java.nio.file.Files.readAllBytes(rep.toPath()), "UTF-8");
        System.out.println("LiveTest report head: " + txt.substring(0, Math.min(400, txt.length())));
        assertTrue(txt.contains("prop\t" + Car.P_RPM + "\t0\tENGINE_RPM\t2100"));
        assertTrue(txt.contains("fn\t" + Car.F_TQ_FRONT + "\t"));
        assertTrue("vendor state word in the report", txt.contains("\t45\t\t64\n"));   // front torque 45, state 0x40
        assertTrue(txt.contains("car service: car connected"));
        for (ShadowLog.LogItem it : ShadowLog.getLogs()) {
            if (!"H6Dash".equals(it.tag)) continue;
            assertFalse(it.msg, it.msg.startsWith("poll: ") || it.msg.startsWith("ui: ") || it.msg.startsWith("draw "));
        }
        ac.pause().stop().destroy();
    }

    private static View findView(View v, String text) {
        if (v instanceof android.widget.TextView && text.contentEquals(((android.widget.TextView) v).getText())) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int k = 0; k < g.getChildCount(); k++) { View r = findView(g.getChildAt(k), text); if (r != null) return r; }
        }
        return null;
    }

    /** The vendor service dies: after 15 s of nothing working the app connects again by itself. */
    @Test public void vendorServiceComesBack() throws Exception {
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 2);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        Car car = carOf(ac.get());
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && Double.isNaN(car.baroKpa)) pump(200);
        int made = AptivCarSettingFunction.created;
        AptivCarSettingFunction.dead = true;
        pump(1000);
        assertTrue(Double.isNaN(car.baroKpa));
        assertTrue(car.aptiv.ready());                                 // a short gap isn't a lost service
        Field ok = AptivBridge.class.getDeclaredField("lastOk"); ok.setAccessible(true);
        ok.setLong(car.aptiv, ok.getLong(car.aptiv) - 20000);          // as if 20 s had passed
        AptivCarSettingFunction.dead = false;                          // the service restarts
        until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && Double.isNaN(car.baroKpa)) pump(200);
        assertEquals(86.2, car.baroKpa, 0.01);
        assertTrue("reconnected", AptivCarSettingFunction.created > made);
        assertTrue(car.aptiv.ready());
        ac.pause().stop().destroy();
    }

    /** Once the car marks anything NORMAL (64), values it marks not present or not accessible are hidden. */
    @Test public void stateWordsHideUnavailable() throws Exception {
        AptivCarSettingFunction.STATES.put(Car.F_BARO, 0x40);
        AptivCarSettingFunction.STATES.put(Car.F_TQ_FRONT, 0x10 | 3);    // NOT_ACCESSIBLE, as another H6 reads
        AptivCarSettingFunction.STATES.put(Car.F_TQ_REAR, 0x10 | 3);
        AptivCarSettingFunction.STATES.put(Car.F_DIFF_MID, 0x00);        // NOT_EXIST
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 2);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && Double.isNaN(car.baroKpa)) pump(200);
        pump(1500);
        assertEquals(86.2, car.baroKpa, 0.01);
        assertTrue(car.aptiv.stateWorks());
        assertTrue("torque hidden", Double.isNaN(car.frontTq) && Double.isNaN(car.rearTq));
        assertNull("diff hidden", car.diffMid);
        assertEquals("not on this car", car.aptiv.stateNote(Car.F_DIFF_MID));
        assertEquals("not available now", car.aptiv.stateNote(Car.F_TQ_FRONT));
        assertNull(car.aptiv.stateNote(Car.F_BARO));
        assertEquals(2.4, car.tyreBar[0], 0.001);                       // NORMAL values still show
        // Vehicle tab: the centre diff row says why instead of a false "Open"
        a.onTab(4);
        View root = a.getWindow().getDecorView();
        for (int k = 0; k < 2; k++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, CarScreen.W, 720);
            pump(1500);
        }
        ShadowLooper.idleMainLooper();
        Bitmap bm = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, bm);
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, "live-states.png"))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        assertNotNull("row says why", findText(root, "not on this car"));
        ac.pause().stop().destroy();
    }

    /** Tilt sensor present: max values show, only the "Set level here" button zeroes. */
    @Test public void setLevelButton() throws Exception {
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 2);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        car.prefs.edit().remove("zero.x").remove("zero.y").remove("zero.z").commit();
        Field g = Car.class.getDeclaredField("grav"); g.setAccessible(true);
        float[] grav = (float[]) g.get(car);
        grav[0] = 0.8f; grav[1] = 9.6f; grav[2] = 1.7f;
        Field hg = Car.class.getDeclaredField("haveGrav"); hg.setAccessible(true); hg.setBoolean(car, true);
        car.tiltSensor = true;
        java.lang.reflect.Method ct = Car.class.getDeclaredMethod("computeTilt"); ct.setAccessible(true); ct.invoke(car);
        assertEquals(-10.0, car.pitch, 0.5);
        assertEquals(4.8, car.roll, 0.5);
        assertEquals(10.0, car.maxPitch, 0.5);
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, b);
        new File(OUT).mkdirs();
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, "live-tilt.png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        Field pf = MainActivity.class.getDeclaredField("pages"); pf.setAccessible(true);
        Page trail = ((java.util.List<Page>) pf.get(a)).get(2);
        assertFalse("a tap on the gauge does not zero", trail.tap(1600, 222));
        assertEquals(-10.0, car.pitch, 0.5);
        assertTrue("the button zeroes", trail.tap(1680, 714));
        assertEquals(0.0, car.pitch, 0.01);
        assertEquals(0.0, car.roll, 0.01);
        assertEquals("peaks restart from the new level", 0.0, car.maxPitch, 0.01);
        car.prefs.edit().remove("zero.x").remove("zero.y").remove("zero.z").commit();
        ac.pause().stop().destroy();
    }

    @Test public void nameTheDriveMode() throws Exception {
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && car.driveMode < 0) pump(200);
        assertEquals(1, car.driveMode);
        car.setModeName(1, null);
        assertEquals("SPORT", car.modeName(1));   // no name of the driver's: the car's own
        // at 60 km/h the list stays shut
        assertTrue(car.moving());
        a.onModeChip(1);
        pump(300);
        assertNull("no dialog while moving", org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
        // parked: it opens
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (0 / Car.CAN_STEP_KMH));
        pump(800);
        assertFalse(car.moving());
        // a mode the app knows (1 is Sport) can't be renamed: that's how Eco once showed as "Off-road"
        a.onModeChip(1);
        pump(300);
        assertNull("no naming for a known mode", org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
        car.prefs.edit().putString("mode.name.1", "Off-road").commit();
        assertEquals("a stored name for a known mode is ignored", "SPORT", car.modeName(1));
        // a mode the app doesn't know: the list opens
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 3);
        for (int k = 0; k < 30 && car.driveMode != 3; k++) pump(200);
        assertEquals(3, car.driveMode);
        assertEquals("Mode 3", car.modeName(3));
        a.onModeChip(3);
        pump(300);
        android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        org.junit.Assert.assertNotNull(d);
        CharSequence title = ((org.robolectric.shadows.ShadowAlertDialog) org.robolectric.shadow.api.Shadow.extract(d)).getTitle();
        assertTrue(String.valueOf(title), String.valueOf(title).contains("mode 3"));
        android.widget.ListView lv = d.getListView();
        lv.performItemClick(lv.getAdapter().getView(2, null, lv), 2, 2);   // "Sport"
        pump(300);
        assertEquals("Sport", car.modeName(3));
        assertEquals("SNOW", car.modeName(2));      // unnamed: the car's own name
        // the Vehicle tab's Driving mode row uses the name too
        a.onTab(4);
        View root = a.getWindow().getDecorView();
        View hit = null;
        for (int k = 0; k < 30 && hit == null; k++) { pump(200); hit = findView(root, "Sport (3)"); }
        assertNotNull("Vehicle tab shows the named mode", hit);
        a.onTab(0);
        // the last row clears it again
        a.onModeChip(3);
        pump(300);
        d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        lv = d.getListView();
        int last = lv.getAdapter().getCount() - 1;
        lv.performItemClick(lv.getAdapter().getView(last, null, lv), last, last);
        pump(300);
        assertEquals("Mode 3", car.modeName(3));
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 1);
        ac.pause().stop().destroy();
    }

    /** Right-hand drive: the driver can swap the climate sides once, while parked, if the car's zones come out reversed. */
    @Test public void swapClimateSides() throws Exception {
        // tapping either seat panel asks; the middle doesn't
        final int[] asked = {0};
        ClimatePage cp = new ClimatePage(null, null, new Runnable() { public void run() { asked[0]++; } });
        assertTrue(cp.tap(200, 300)); assertTrue(cp.tap(1700, 300));
        assertFalse(cp.tap(960, 200));
        assertEquals(2, asked[0]);

        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 3);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && Double.isNaN(car.tDriver)) pump(200);
        car.setClimateSidesSwapped(false);
        assertTrue(car.moving());
        a.askClimateSides();
        pump(300);
        assertNull("no dialog while moving", org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (0 / Car.CAN_STEP_KMH));
        pump(800);
        a.askClimateSides();
        pump(300);
        android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(d);
        android.widget.ListView lv = d.getListView();
        lv.performItemClick(lv.getAdapter().getView(1, null, lv), 1, 1);   // "No, swap the two sides"
        pump(300);
        assertTrue(car.climateSidesSwapped());
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        Bitmap bm = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, bm);
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, "live-climate-swapped.png"))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        // "Yes" leaves it as it is; asking again and swapping puts it back
        a.askClimateSides(); pump(300);
        d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        lv = d.getListView();
        lv.performItemClick(lv.getAdapter().getView(0, null, lv), 0, 0);
        pump(300);
        assertTrue(car.climateSidesSwapped());
        a.askClimateSides(); pump(300);
        d = (android.app.AlertDialog) org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        lv = d.getListView();
        lv.performItemClick(lv.getAdapter().getView(1, null, lv), 1, 1);
        pump(300);
        assertFalse(car.climateSidesSwapped());
        ac.pause().stop().destroy();
    }

    /** Car service drops away mid-drive: no crash, label leaves LIVE. */
    @Test public void serviceGoesAway() throws Exception {
        Intent i = new Intent();
        i.putExtra("demo", false);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        Car car = carOf(ac.get());
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && !"LIVE".equals(car.sourceLabel())) pump(200);
        assertEquals("LIVE", car.sourceLabel());
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarHvacFunction.VALUES.clear();
        pump(6500);
        assertNotEquals("LIVE", car.sourceLabel());
        assertTrue(Double.isNaN(car.speedKmh));
        for (int tab = 0; tab < 7; tab++) { ac.get().onTab(tab); pump(300); }
        for (ShadowLog.LogItem it : ShadowLog.getLogs()) {
            if (!"H6Dash".equals(it.tag)) continue;
            assertFalse(it.msg, it.msg.startsWith("poll: ") || it.msg.startsWith("ui: ") || it.msg.startsWith("draw "));
        }
        ac.pause().stop().destroy();
    }

    private static String findText(View v, String part) {
        if (v instanceof android.widget.TextView) {
            String t = String.valueOf(((android.widget.TextView) v).getText());
            if (t.contains(part)) return t;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int k = 0; k < g.getChildCount(); k++) { String r = findText(g.getChildAt(k), part); if (r != null) return r; }
        }
        return null;
    }

    /** All data opened before the car service is up: its list fills in once the service connects. */
    @Test public void allDataPicksUpLateService() throws Exception {
        android.car.Car.available = false;
        Intent i = new Intent();
        i.putExtra("demo", false);
        i.putExtra("tab", 5);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        a.onTab(5);
        pump(1500);
        String before = findText(a.getWindow().getDecorView(), "signals.");
        System.out.println("LiveTest late: before = " + before);
        android.car.Car.available = true;
        long until = System.currentTimeMillis() + 40000;
        String after = null;
        while (System.currentTimeMillis() < until) {
            pump(500);
            after = findText(a.getWindow().getDecorView(), "signals.");
            if (after != null && after.contains("car connected") && after.contains("climate ready")
                    && after.startsWith((FnNames.IDS.length + CarPropertyManager.VALUES.size()) + " of")) break;
        }
        System.out.println("LiveTest late: after = " + after);
        for (ShadowLog.LogItem it : ShadowLog.getLogs()) if ("H6Dash".equals(it.tag)) System.out.println("LOGLATE " + it.msg);
        assertTrue(after, after.startsWith((FnNames.IDS.length + CarPropertyManager.VALUES.size()) + " of"));
        assertTrue(after, after.contains("car connected"));
        ac.pause().stop().destroy();
    }

    /** Out of retries while the car was off; coming back to the screen tries again at once. */
    @Test public void retriesAfterReturningToScreen() throws Exception {
        android.car.Car.available = false;
        Intent i = new Intent();
        i.putExtra("demo", false);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        Car car = carOf(ac.get());
        pump(1500);
        assertEquals("NO DATA", car.sourceLabel());
        for (String f : new String[]{"bridgeTries", "aptivTries"}) {
            Field t = Car.class.getDeclaredField(f); t.setAccessible(true); t.setInt(car, 3);
        }
        ac.pause().stop();
        android.car.Car.available = true;
        ac.start().resume();
        long until = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < until && !"LIVE".equals(car.sourceLabel())) pump(200);
        assertEquals("LIVE", car.sourceLabel());
        ac.pause().stop().destroy();
    }
}
