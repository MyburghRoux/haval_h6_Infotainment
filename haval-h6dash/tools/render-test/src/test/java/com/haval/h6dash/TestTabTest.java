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
import java.util.List;
import static org.junit.Assert.*;

/** Test tab: the generated function table, its write rules, and the page. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class TestTabTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");
    static final int TEST = 10;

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
        CarPropertyManager.put(Car.P_ODO, 0, 61234f);
        AptivCarSettingFunction.VALUES.put(17, 1);      // dome lamp 10 s
        AptivCarSettingFunction.VALUES.put(57, 0);      // drive mode standard
        AptivCarSettingFunction.VALUES.put(130, 7);     // HUD height
        AptivCarSettingFunction.VALUES.put(321, 0);
        AptivCarSettingFunction.VALUES.put(329, 1);
        AptivCarSettingFunction.VALUES.put(344, 3);     // all doors unlocked
        AptivCarSettingFunction.VALUES.put(250, 0);
        AptivCarSettingFunction.VALUES.put(68, 0);
        AptivCarSettingFunction.STATES.put(68, 0x00);   // massage: not on this car
        AptivCarHvacFunction.VALUES.put(4, 1);
    }

    @After public void carOff() { android.car.Car.available = false; }

    @Test public void table() {
        assertTrue(TestTable.ROWS.size() > 250);
        TestTable.Row dome = TestTable.find(TestTable.SETTING, 17);
        assertEquals("10 s", dome.name(1));
        assertTrue(dome.writable(3));
        assertFalse(dome.writable(4));
        assertFalse("factory reset is never sent", TestTable.find(TestTable.SETTING, 250).writable(0));
        assertFalse("stability control goes through the Expert panel", TestTable.find(TestTable.SETTING, 213).writable(0));
        assertFalse("video while driving isn't offered", TestTable.find(TestTable.SETTING, 246).writable(1));
        assertFalse("window positions are status", TestTable.find(TestTable.SETTING, 329).writable(1));
        assertFalse("door lock status is status", TestTable.find(TestTable.SETTING, 344).writable(1));
        assertEquals("All doors unlocked", TestTable.find(TestTable.SETTING, 344).name(3));
        TestTable.Row win = TestTable.find(TestTable.SETTING, 321);
        assertTrue("the library takes 1-6 for windows", win.writable(6));
        assertEquals("1/3 open", win.name(6));
        assertFalse(win.writable(7));
        TestTable.Row mode = TestTable.find(TestTable.SETTING, 57);
        assertTrue(mode.writable(10));
        assertFalse("only the modes this H6's own screen sends", mode.writable(3));
        TestTable.Row hud = TestTable.find(TestTable.SETTING, 130);
        assertTrue(hud.writable(21)); assertFalse(hud.writable(22));
        TestTable.Row t = TestTable.find(TestTable.HVAC, 16);
        assertTrue(t.writable(225)); assertFalse(t.writable(223)); assertFalse(t.writable(330));
        assertEquals("22.5 °C", t.name(225));
        assertEquals("Fresh", TestTable.find(TestTable.HVAC, 4).name(1));
        assertTrue(TestTable.key("def_torque_display_enable").writable(1));
        assertFalse(TestTable.key("video_limit").writable(0));
        assertNull("only listed keys", TestTable.key("adb_enabled"));
        // vendor signals: all of them from the dump, read-only, with the decoded ones explained
        int vendor = 0;
        for (TestTable.Row r : TestTable.ROWS) if (r.kind == TestTable.VENDOR) { vendor++; assertFalse(r.label, r.mode == TestTable.WRITE); }
        assertTrue("every vendor signal in the dump: " + vendor, vendor > 900);
        TestTable.Row out = TestTable.find(TestTable.VENDOR, Car.P_V_OUTSIDE);
        assertEquals("Climate signals", out.group);
        assertEquals("128 = 24.0 °C", TestPage.decode(out, 128));
        assertEquals("01020304 05", TestPage.raw(new byte[]{1, 2, 3, 4, 5}));
        assertEquals("CAN frames: drivetrain", TestTable.find(TestTable.VENDOR, 0x217038c1).group);
        for (TestTable.Row r : TestTable.ROWS) {
            if (r.group.startsWith("Hybrid")) assertFalse(r.label, r.mode == TestTable.WRITE);
            for (int v : r.buttons()) assertTrue(r.label + " " + v, r.writable(v));
        }
    }

    @Test public void page() throws Exception {
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", TEST);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        TestPage p = (TestPage) pagesOf(a).get(TEST);
        assertEquals("Test", p.name);
        long until = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < until && (Double.isNaN(car.speedKmh) || !rowsContain(p, 17) || rowsContain(p, 68))) pump(200);
        assertTrue("dome lamp listed", rowsContain(p, 17));
        assertFalse("massage hidden: the car says it isn't fitted", rowsContain(p, 68));
        p.fittedOnly = false; p.applyFilter();
        assertTrue(rowsContain(p, 68));
        p.fittedOnly = true; p.applyFilter();
        pump(1500);
        render(a, "live-test.png");
        TestTable.Row dome = TestTable.find(TestTable.SETTING, 17);
        // Controls off, then Test writes off: nothing goes out
        p.press(dome, 3); p.press(dome, 3);
        assertTrue(AptivCarSettingFunction.SENT.isEmpty());
        car.controls.setEnabled(true);
        p.press(dome, 3); p.press(dome, 3);
        assertTrue(AptivCarSettingFunction.SENT.isEmpty());
        assertTrue(car.controls.last, car.controls.last.startsWith("Test writes are off"));
        car.controls.testArmed = true;
        // one tap arms, the second sends
        p.press(dome, 3);
        assertTrue(AptivCarSettingFunction.SENT.isEmpty());
        render(a, "live-test-confirm.png");
        p.press(dome, 3);
        waitDone(car);
        assertEquals("[setting 17=3]", AptivCarSettingFunction.SENT.toString());
        assertEquals(1, car.controls.lastOk);
        // a value the table doesn't list is refused
        car.controls.test(dome, 9);
        assertEquals(1, AptivCarSettingFunction.SENT.size());
        // a function the car says isn't fitted
        car.controls.test(TestTable.find(TestTable.SETTING, 68), 1);
        assertTrue(car.controls.last, car.controls.last.endsWith("not on this car"));
        // climate value
        car.controls.test(TestTable.find(TestTable.HVAC, 4), 0);
        waitDone(car);
        assertTrue(AptivCarHvacFunction.SENT.toString(), AptivCarHvacFunction.SENT.toString().contains("4=0"));
        // what the Climate page does with a press is pressed from here too, not sent as a value the car ignores
        AptivCarHvacFunction.VALUES.put(2, 0); AptivCarHvacFunction.SENT.clear();
        car.controls.test(TestTable.find(TestTable.HVAC, 2), 1);
        waitDone(car);
        assertEquals("[action 2=1, action 2=0]", AptivCarHvacFunction.SENT.toString());
        assertEquals(1, car.controls.lastOk);
        AptivCarHvacFunction.VALUES.put(9, 0); AptivCarHvacFunction.SENT.clear();
        car.controls.test(TestTable.find(TestTable.HVAC, 9), 1);
        waitDone(car);
        assertEquals("[action 9=1, action 9=0]", AptivCarHvacFunction.SENT.toString());
        AptivCarHvacFunction.SENT.clear();
        car.controls.test(TestTable.find(TestTable.HVAC, 18), 4);
        waitDone(car);
        assertTrue(AptivCarHvacFunction.SENT.toString(), AptivCarHvacFunction.SENT.contains("value 40=4"));
        // a head-unit switch
        car.controls.test(TestTable.key("def_torque_display_enable"), 1);
        assertEquals(1, android.provider.Settings.System.getInt(a.getContentResolver(), "def_torque_display_enable", -1));
        // moving: settings wait, windows still go
        CarPropertyManager.put(Car.P_SPEED, 0, 20f);
        until = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < until && car.controls.parked()) pump(200);
        int n = AptivCarSettingFunction.SENT.size();
        car.controls.test(dome, 0);
        assertTrue(car.controls.last, car.controls.last.endsWith("only while parked"));
        car.controls.bodyMs = 1000;
        car.controls.test(TestTable.find(TestTable.SETTING, 321), 6);
        waitDone(car);
        assertEquals(n + 1, AptivCarSettingFunction.SENT.size());
        assertTrue(AptivCarSettingFunction.SENT.contains("setting 321=6"));
        render(a, "live-test-done.png");
        car.controls.testArmed = false;
        car.controls.setEnabled(false);
        ac.pause().stop().destroy();
    }

    static boolean rowsContain(TestPage p, int id) {
        for (TestTable.Row r : p.shownRows()) if (r.kind == TestTable.SETTING && r.id == id) return true;
        return false;
    }
    private static void waitDone(Car car) throws Exception {
        long end = System.currentTimeMillis() + 6000;
        pump(100);
        while (System.currentTimeMillis() < end && car.controls.last.endsWith(": sending")) pump(100);
        assertFalse("still sending: " + car.controls.last, car.controls.last.endsWith(": sending"));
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
