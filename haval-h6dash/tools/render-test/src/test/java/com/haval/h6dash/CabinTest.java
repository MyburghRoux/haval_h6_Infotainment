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

/** Windows and roof (on the Climate tab since 2026-12-19), Cabin comfort switches, warning lights, phone projection. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class CabinTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");
    static final int CABIN = 7, CLIMATE = 3;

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
        // The parked dump of 2026-12-16: windows up, tailgate closed, HUD on at 7 / 9.
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.VALUES.put(Car.F_WIN[i], 0); AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[i], Car.POS_UP); }
        AptivCarSettingFunction.VALUES.put(Car.F_ROOF, Car.ROOF_CLOSE);
        AptivCarSettingFunction.VALUES.put(Car.F_SHADE, Car.ROOF_OPEN);
        AptivCarSettingFunction.VALUES.put(Car.F_TAILGATE, 2);
        AptivCarSettingFunction.VALUES.put(Car.F_HUD, 1);
        AptivCarSettingFunction.VALUES.put(Car.F_HUD_HEIGHT, 7);
        AptivCarSettingFunction.VALUES.put(Car.F_HUD_BRIGHT, 9);
        AptivCarSettingFunction.VALUES.put(Car.F_WPC, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_BRIGHT_ALL, 10);
        AptivCarSettingFunction.VALUES.put(Car.F_AMB_STATIC, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_AMB_DYN, 0);
        CarPropertyManager.put(Car.P_OUTSIDE, 0, 25f);
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 128);   // the car's own value: 24.0 °C
        CarPropertyManager.put(Car.P_DOOR_LOCK, 1, true);
        CarPropertyManager.put(Car.P_DOOR_LOCK, 4, true);
        // oil pressure (bit 1, red), tyre pressure (bit 5, amber), adaptive cruise (bit 16, a status light)
        CarPropertyManager.put(Car.P_V_TELLTALE, 0, new byte[]{0x22, 0, 0x01, 0});
    }

    @After public void carOff() { android.car.Car.available = false; }

    @Test public void allowList() {
        assertTrue(Controls.allowedSetting(321, Car.WIN_OPEN));
        assertTrue(Controls.allowedSetting(324, Car.WIN_CLOSE));
        assertFalse("windows take 1-3 only", Controls.allowedSetting(321, 4));
        assertFalse("window positions are read, never sent", Controls.allowedSetting(329, 1));
        assertTrue(Controls.allowedSetting(Car.F_ROOF, Car.ROOF_TILT));
        assertTrue(Controls.allowedSetting(Car.F_ROOF, Car.ROOF_STOP));
        assertFalse("no in-between roof positions", Controls.allowedSetting(Car.F_ROOF, 50));
        assertFalse("the shade doesn't tilt", Controls.allowedSetting(Car.F_SHADE, Car.ROOF_TILT));
        assertFalse("the tailgate is status only", Controls.allowedSetting(Car.F_TAILGATE, 1));
        assertFalse("door locks are status only", Controls.allowedSetting(344, 1));
        assertTrue(Controls.allowedSetting(Car.F_HUD_HEIGHT, 21));
        assertFalse(Controls.allowedSetting(Car.F_HUD_HEIGHT, 22));
        assertFalse(Controls.allowedSetting(Car.F_HUD_BRIGHT, 0));
        assertTrue(Controls.allowedSetting(Car.F_BRIGHT_ALL, 1)); assertTrue(Controls.allowedSetting(Car.F_BRIGHT_ALL, 10));
        assertFalse(Controls.allowedSetting(Car.F_BRIGHT_ALL, 0)); assertFalse(Controls.allowedSetting(Car.F_BRIGHT_ALL, 11));
        assertFalse("the screens' own levels are left alone", Controls.allowedSetting(243, 5));
        assertTrue(Controls.allowedSetting(Car.F_WPC, 1));
        assertFalse(Controls.allowedSetting(Car.F_AMB_DYN, 2));
    }

    @Test public void decoding() {
        assertEquals(0x010022, Car.telltaleWord(new byte[]{0x22, 0, 0x01, 0}));
        assertEquals(-1, Car.telltaleWord(null));
        assertEquals(0, Car.telltaleWord(new byte[]{0, 0, 0, (byte) 0x80}));   // bits past the 23 lights ignored
        assertEquals(2, Car.warnings(0x010022, 1));
        assertEquals(1, Car.warnings(0x010022, 2));
        assertEquals(0, Car.warnings(1 << 16, 1));   // cruise is a status light
        assertEquals("Closed", Car.windowText(Car.POS_UP));
        assertEquals("Open", Car.windowText(Car.POS_DOWN));
        assertEquals("Part open", Car.windowText(Car.POS_PART));
        assertEquals("Closed", Car.roofText(Car.ROOF_CLOSE, false));
        assertEquals("Closed", Car.roofText(0, true));
        assertEquals("30% open", Car.roofText(30, false));
        assertEquals("closed", Car.tailgateText(2));
        assertTrue("254 / 255: no value", Double.isNaN(Car.clusterOutsideC(255)));
        assertTrue(Double.isNaN(Car.clusterOutsideC(254)));
        assertEquals(24.0, Car.clusterOutsideC(128), 0.001);
    }

    @Test public void cabinControls() throws Exception {
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", CABIN);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        Page p = pagesOf(a).get(CABIN);
        assertEquals("Cabin", p.name);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (car.hud == null || car.telltales <= 0 || car.winPos[0] == null || !car.aptiv.hvacReady())) pump(200);
        assertEquals(Integer.valueOf(Car.POS_UP), car.winPos[0]);
        assertEquals(Integer.valueOf(7), car.hudHeight);
        assertEquals(Integer.valueOf(1), car.doorsLocked);
        assertEquals(2, Car.warnings(car.telltales, 1));
        assertEquals("the car's half-degree value wins", 24.0, car.outsideC, 0.01);
        assertTrue("no inside temperature on this car", Double.isNaN(car.cabinC));
        render(a, "live-cabin.png");

        // windows and roof live on the Climate tab
        a.onTab(CLIMATE);
        Page w = pagesOf(a).get(CLIMATE);
        render(a, "live-climate-windows.png");
        // Controls off: nothing goes out
        car.controls.setEnabled(false);
        assertTrue(tapR(w, "winOpen", 0));         // driver window (closed: opens)
        assertTrue(AptivCarSettingFunction.SENT.isEmpty());
        assertEquals("Controls are off", car.controls.last);
        assertTrue(tapR(w, "openAllBtn", -1));      // Open all
        assertTrue(AptivCarSettingFunction.SENT.isEmpty());

        car.controls.setEnabled(true);
        car.controls.bodyMs = 1500;
        tapR(w, "winOpen", 0);                      // driver window open
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 321=2"));
        assertEquals(1, car.controls.lastOk);
        // the sunroof tile on Climate: closed, so it opens (2026-12-20); Cabin has the full set
        tapR(w, "roofBtn", 0);
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 325=100"));
        AptivCarSettingFunction.SENT.clear();
        AptivCarSettingFunction.VALUES.put(Car.F_ROOF, Car.ROOF_CLOSE);
        a.onTab(CABIN);
        render(a, "live-cabin-roof.png");
        tapR(p, "roofBtn", 1);                      // sunroof Open
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 325=100"));
        a.onTab(CLIMATE);
        render(a, "live-climate-windows2.png");

        // Open all takes a second tap
        int n = AptivCarSettingFunction.SENT.size();
        tapR(w, "openAllBtn", -1);
        assertEquals(n, AptivCarSettingFunction.SENT.size());
        render(a, "live-climate-confirm.png");
        tapR(w, "openAllBtn", -1);
        waitDone(car);
        List<String> sent = AptivCarSettingFunction.SENT.subList(n, AptivCarSettingFunction.SENT.size());
        assertEquals(sent.toString(), "[setting 321=2, setting 322=2, setting 323=2, setting 324=2, setting 326=100, setting 325=100]", sent.toString());
        assertEquals(1, car.controls.lastOk);
        // Close all
        n = AptivCarSettingFunction.SENT.size();
        tapR(w, "closeAllBtn", -1); tapR(w, "closeAllBtn", -1);
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.subList(n, AptivCarSettingFunction.SENT.size()).contains("setting 325=101"));

        a.onTab(CABIN);
        render(a, null);
        // comfort switches
        tapR(p, "hudPill", -1);                   // HUD off
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.contains("setting 128=0"));
        android.graphics.RectF hp = (android.graphics.RectF) field(p, "hPlus");
        p.tap(hp.centerX(), hp.centerY());        // HUD height +
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 130=8"));
        android.graphics.RectF up = (android.graphics.RectF) field(p, "aPlus"), dn = (android.graphics.RectF) field(p, "aMinus");
        n = AptivCarSettingFunction.SENT.size();
        p.tap(up.centerX(), up.centerY());        // already at the top: nothing sent
        assertEquals(n, AptivCarSettingFunction.SENT.size());
        p.tap(dn.centerX(), dn.centerY());        // the red light and the screens, one step down
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 242=9"));
        assertEquals(1, car.controls.lastOk);
        render(a, "live-cabin-controls.png");

        // phone projection: only the two listed keys
        car.controls.projection(Car.K_CARPLAY_WIRELESS, true);
        assertEquals(1, android.provider.Settings.System.getInt(a.getContentResolver(), Car.K_CARPLAY_WIRELESS, 0));
        assertEquals(Integer.valueOf(1), car.carplayWireless);
        assertTrue(car.controls.last, car.controls.last.contains("Restart"));
        car.controls.projection("adb_enabled", true);
        assertEquals("adb_enabled on: not allowed", car.controls.last);
        assertEquals(-1, android.provider.Settings.System.getInt(a.getContentResolver(), "adb_enabled", -1));
        a.onTab(11);   // Vehicle > Settings
        pump(2500);
        render(a, "live-vehicle-projection.png");
        a.onTab(0);
        render(a, "live-drive-warning-chip.png");
        car.controls.setEnabled(false);
        ac.pause().stop().destroy();
    }

    /** A car without a sunroof or HUD: their buttons are gone and nothing is sent. */
    @Test public void notFittedIsHidden() throws Exception {
        AptivCarSettingFunction.VALUES.remove(Car.F_ROOF);
        AptivCarSettingFunction.VALUES.remove(Car.F_SHADE);
        AptivCarSettingFunction.VALUES.remove(Car.F_HUD);
        AptivCarSettingFunction.VALUES.remove(Car.F_HUD_HEIGHT);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", CABIN);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        Page p = pagesOf(a).get(CABIN);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (car.roofFitted || car.hudFitted)) pump(200);
        assertFalse(car.roofFitted);
        assertFalse(car.hudFitted);
        car.controls.setEnabled(true);
        car.controls.bodyMs = 1500;
        a.onTab(CLIMATE);
        Page w = pagesOf(a).get(CLIMATE);
        render(a, "live-climate-no-roof.png");
        assertFalse("no sunroof buttons", tapR(w, "roofBtn", 1));
        a.onTab(CABIN);
        render(a, null);
        tapR(p, "hudPill", -1);                   // HUD pill (not fitted)
        car.controls.setting("Sunroof open", Car.F_ROOF, Car.ROOF_OPEN);
        assertTrue(car.controls.last, car.controls.last.contains("not fitted"));
        a.onTab(CLIMATE);
        render(a, null);
        tapR(w, "openAllBtn", -1); tapR(w, "openAllBtn", -1);   // Open all: windows only
        waitDone(car);
        assertFalse(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.toString().contains("setting 325="));
        assertTrue(AptivCarSettingFunction.SENT.contains("setting 324=2"));
        assertFalse(AptivCarSettingFunction.SENT.toString().contains("setting 128="));
        car.controls.setEnabled(false);
        ac.pause().stop().destroy();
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

    /** Taps the middle of a page's button (idx >= 0: one of an array); false when it isn't shown. */
    static boolean tapR(Page p, String name, int idx) throws Exception {
        Object o = field(p, name);
        android.graphics.RectF r = (android.graphics.RectF) (idx >= 0 ? ((Object[]) o)[idx] : o);
        if (r.isEmpty()) return false;
        return p.tap(r.centerX(), r.centerY());
    }

    static Object field(Object o, String name) throws Exception {
        java.lang.reflect.Field f = o.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(o);
    }
}
