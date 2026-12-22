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

/**
 * Climate controls: off until the driver turns them on; only calls on the allow-list go out;
 * each one is read back, and a car that doesn't take it is reported as such.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ControlsTest {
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
        AptivCarHvacFunction.ignore = AptivCarHvacFunction.noDirect = false;
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        CarPropertyManager.put(Car.P_ODO, 0, 61234f);
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_D, 2);
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_P, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_VENT_D, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_VENT_P, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_WHEEL_HEAT, 0);
        AptivCarHvacFunction.VALUES.put(Car.H_POWER, 1);
        AptivCarHvacFunction.VALUES.put(Car.H_AC, 1);
        AptivCarHvacFunction.VALUES.put(Car.H_T10_DRIVER, 200);   // 20 °C, tenths, as this H6 reads it
        AptivCarHvacFunction.VALUES.put(Car.H_T10_PASS, 210);     // 21 °C
        AptivCarHvacFunction.VALUES.put(Car.H_FAN8, 3);
        AptivCarHvacFunction.VALUES.put(Car.H_AIRFLOW, 1);
    }

    @After public void carOff() { android.car.Car.available = false; AptivCarHvacFunction.ignore = AptivCarHvacFunction.noDirect = false; }

    @Test public void allowList() {
        assertTrue(Controls.allowedAction(Car.H_AC));
        assertFalse("drive mode is not a climate action", Controls.allowedAction(Car.F_DRIVE_MODE));
        assertFalse("the slider's release marker is never a speed", Controls.allowedValue(Car.H_FAN, Controls.FAN_RELEASE));
        assertTrue(Controls.allowedValue(Car.H_FAN, 7));
        assertFalse(Controls.allowedValue(Car.H_FAN, 0));
        assertFalse(Controls.allowedValue(Car.H_FAN, 8));
        assertTrue(Controls.allowedValue(Car.H_VR_T_PASS, 160));
        assertFalse(Controls.allowedValue(Car.H_VR_T_DRIVER, 330));
        assertFalse("screen only isn't an air direction the car takes", Controls.allowedValue(Car.H_AIRFLOW, 4));
        assertTrue(Controls.allowedValue(Car.H_T_DRIVER, 205));
        assertFalse("tenths of a degree, not a step number", Controls.allowedValue(Car.H_T_DRIVER, 1));
        assertFalse(Controls.allowedValue(Car.H_T_DRIVER, 325));
        assertFalse("half degrees only", Controls.allowedValue(Car.H_T_DRIVER, 203));
        assertFalse(Controls.allowedValue(Car.H_AC, 1));
        assertTrue(Controls.allowedSetting(Car.F_SEAT_HEAT_D, 3));
        assertFalse(Controls.allowedSetting(Car.F_SEAT_HEAT_D, 4));
        assertFalse("only the climate, seats and drive settings are on the list", Controls.allowedSetting(Car.F_DIFF_REAR, 1));
        assertTrue("SPORT", Controls.allowedSetting(Car.F_DRIVE_MODE, 1));
        assertTrue("OFFROAD", Controls.allowedSetting(Car.F_DRIVE_MODE, 10));
        assertFalse("not a mode this H6's screen offers", Controls.allowedSetting(Car.F_DRIVE_MODE, 3));
        assertTrue(Controls.allowedSetting(Car.F_STEERING, 2));
        assertFalse(Controls.allowedSetting(Car.F_STEERING, 3));
        assertTrue(Controls.allowedSetting(Car.F_STOP_START, 0));
        assertFalse(Controls.allowedSetting(Car.F_STOP_START, 2));
        assertTrue(Controls.allowedSetting(Car.F_WHEEL_HEAT, 1));
        assertFalse(Controls.allowedSetting(Car.F_WHEEL_HEAT, 2));
    }

    private static int count(String start) { int n = 0; for (String s : AptivCarHvacFunction.SENT) if (s.startsWith(start)) n++; return n; }
    private static void waitFor(int fn, int v) throws Exception {
        long end = System.currentTimeMillis() + 12000;
        while (System.currentTimeMillis() < end && !Integer.valueOf(v).equals(AptivCarHvacFunction.VALUES.get(fn))) pump(100);
        assertEquals(AptivCarHvacFunction.SENT.toString(), Integer.valueOf(v), AptivCarHvacFunction.VALUES.get(fn));
    }

    /** Driver, 2026-12-22: the car's own screen sets the fan at once, H6 Dash after a second. Sent and shown with the tap; the last of quick taps wins. */
    @Test public void fanGoesAtOnce() throws Exception {
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 3);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        Car car = carOf(ac.get());
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (Double.isNaN(car.fan) || !car.aptiv.hvacReady())) pump(200);
        car.controls.setEnabled(true);
        long t0 = System.currentTimeMillis();
        car.quick.stepFan(true);   // the header's +
        assertEquals("shown with the tap", 4.0, car.quick.fan(), 0.01);
        while (System.currentTimeMillis() - t0 < 900 && !Integer.valueOf(4).equals(AptivCarHvacFunction.VALUES.get(Car.H_FAN8))) Thread.sleep(5);
        long took = System.currentTimeMillis() - t0;
        assertEquals(Integer.valueOf(4), AptivCarHvacFunction.VALUES.get(Car.H_FAN8));
        assertTrue("took " + took + " ms", took < 400);
        waitDone(car);
        assertEquals("as the car's slider: the speed, then the finger lifts", "[value 40=4, value 40=-1]", AptivCarHvacFunction.SENT.toString());
        // a run of quick taps ends at the last one
        for (int n = 5; n <= 7; n++) car.quick.setFan(n);
        car.quick.setFan(2);
        assertEquals(2.0, car.quick.fan(), 0.01);
        waitDone(car);
        assertEquals(Integer.valueOf(2), AptivCarHvacFunction.VALUES.get(Car.H_FAN8));
        assertTrue(car.controls.last, car.controls.last.startsWith("Fan speed 2: car confirmed"));
        // from off: the fan switches the climate on, as on the car's own screen
        AptivCarHvacFunction.VALUES.put(Car.H_POWER, 0); AptivCarHvacFunction.VALUES.put(Car.H_FAN8, 0);
        pump(5000);
        int sent = AptivCarHvacFunction.SENT.size();
        car.quick.stepFan(false); pump(500);
        assertEquals("minus while off does nothing", sent, AptivCarHvacFunction.SENT.size());
        car.quick.setFan(3);
        waitDone(car);
        assertEquals(Integer.valueOf(1), AptivCarHvacFunction.VALUES.get(Car.H_POWER));
        assertEquals(Integer.valueOf(3), AptivCarHvacFunction.VALUES.get(Car.H_FAN8));
        // Controls off: nothing pretended
        car.controls.setEnabled(false); pump(1500);
        car.quick.setFan(6);
        assertEquals(3.0, car.quick.fan(), 0.01);
        car.controls.setEnabled(true);
        ac.pause().stop().destroy();
    }

    /** Driver, 2026-12-22: with the climate off, Power did nothing. 7 only switches it off; Fan up brings it back as it was. */
    @Test public void powerSwitchesTheClimateOnAgain() throws Exception {
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 3);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        Car car = carOf(ac.get());
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (car.hvacPower == null || !car.aptiv.hvacReady())) pump(200);
        car.controls.verifyMs = 1500;
        car.controls.setEnabled(true);
        car.controls.toggle("Power", Car.H_POWER, false);
        waitDone(car);
        assertEquals("[action 7=1, action 7=0]", AptivCarHvacFunction.SENT.toString());
        assertTrue(car.controls.last, car.controls.last.startsWith("Power off: car confirmed"));
        AptivCarHvacFunction.SENT.clear();
        car.controls.toggle("Power", Car.H_POWER, true);
        waitDone(car);
        assertEquals("[action 36=1, action 36=0]", AptivCarHvacFunction.SENT.toString());
        assertTrue(car.controls.last, car.controls.last.startsWith("Power on: car confirmed"));
        assertEquals("the fan speed it had", Integer.valueOf(3), AptivCarHvacFunction.VALUES.get(Car.H_FAN8));
        // already on: nothing sent, so the fan doesn't creep up
        AptivCarHvacFunction.SENT.clear();
        car.controls.toggle("Power", Car.H_POWER, true);
        waitDone(car);
        assertTrue(AptivCarHvacFunction.SENT.toString(), AptivCarHvacFunction.SENT.isEmpty());
        ac.pause().stop().destroy();
    }

    @Test public void climateControlsEndToEnd() throws Exception {
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 3);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        ClimatePage p = (ClimatePage) pagesOf(a).get(3);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (Double.isNaN(car.tDriver) || !car.aptiv.hvacReady())) pump(200);
        assertEquals("set temperature read in tenths", 20.0, car.tDriver, 0.01);
        assertEquals(3.0, car.fan, 0.01);
        car.controls.verifyMs = 1500;
        render(a, null);

        // switched off: the A/C tile does nothing
        car.controls.setEnabled(false);
        p.tap(1117, 235);
        assertTrue(AptivCarHvacFunction.SENT.isEmpty());

        // a refused call never reaches the car, even with controls on
        car.controls.setEnabled(true);   // the Climate page's on/off button is gone: Controls are on unless switched off
        car.controls.toggle("Drive mode", Car.F_DRIVE_MODE, true);
        assertTrue(car.controls.last, car.controls.last.contains("not allowed"));
        assertTrue(AptivCarHvacFunction.SENT.isEmpty());

        // A/C (on) -> off, confirmed by the car
        render(a, null);
        p.tap(1117, 235);
        waitDone(car);
        assertEquals("a press and a release, like the car's own button", "[action 2=1, action 2=0]", AptivCarHvacFunction.SENT.toString());
        assertEquals(1, car.controls.lastOk);
        assertTrue(car.controls.last, car.controls.last.startsWith("A/C off: car confirmed"));
        pump(600);
        assertEquals(Integer.valueOf(0), car.ac);

        // A/C is off now: "off" again sends nothing
        int n0 = AptivCarHvacFunction.SENT.size();
        car.controls.toggle("A/C", Car.H_AC, false);
        waitDone(car);
        assertEquals(n0, AptivCarHvacFunction.SENT.size());
        // fan bar 5 from 3: one direct value, no presses
        p.tap(1290, 160);
        waitDone(car);
        assertEquals(Integer.valueOf(5), AptivCarHvacFunction.VALUES.get(Car.H_FAN8));
        assertTrue(AptivCarHvacFunction.SENT.contains("value 40=5"));
        assertFalse(AptivCarHvacFunction.SENT.contains("action 36=1"));
        assertEquals(1, car.controls.lastOk);
        // driver +: 20.0 -> 20.5 °C, sent in tenths
        pump(1200);
        tapAt(p, "plus", 0);
        pump(1300);                            // sent once no tap has come for a second
        waitDone(car);
        assertTrue(AptivCarHvacFunction.SENT.toString(), AptivCarHvacFunction.SENT.contains("value 80=205"));
        assertEquals(car.controls.last, 1, car.controls.lastOk);
        // air direction: face and feet -> feet
        tapAt(p, "airTiles", 2);   // the "feet" picture
        waitDone(car);
        assertTrue(AptivCarHvacFunction.SENT.contains("value 19=2"));
        // the direct functions do nothing on this car: the presses and 38/39 still get there
        AptivCarHvacFunction.noDirect = true;
        AptivCarHvacFunction.SENT.clear();
        int[] fans = {2, 4, 3};
        for (int f : fans) { car.controls.fan("Fan speed " + f, f); waitFor(Car.H_FAN8, f); }
        assertEquals("given up on after two misses", 2, count("value 40=") - count("value 40=-1"));
        assertTrue(AptivCarHvacFunction.SENT.contains("action 37=1"));
        int[] temps = {190, 220, 205};
        for (int t : temps) { car.controls.temp("Temperature", Car.H_T_DRIVER, t); waitFor(Car.H_T10_DRIVER, t); }
        assertEquals(2, count("value 80="));
        assertTrue(AptivCarHvacFunction.SENT.contains("value 38=-10"));
        AptivCarHvacFunction.noDirect = false;
        // driver seat heat steps down: level 2 -> tap -> 1; tap it again -> off
        pump(1200);
        tapAt(p, "heatTile", 0);
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 64=1"));
        pump(1200);
        tapAt(p, "heatTile", 0);
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 64=0"));
        // wheel heat tile
        tapAt(p, "wheelTile", -1);
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.contains("setting 149=1"));

        // the car takes the call but nothing changes: say so
        AptivCarHvacFunction.ignore = true;
        tapAt(p, "pills", 6);   // rear defrost
        waitDone(car);
        assertEquals(0, car.controls.lastOk);
        assertTrue(car.controls.last, car.controls.last.contains("didn't confirm"));
        AptivCarHvacFunction.ignore = false;

        // (the direct functions were given up on above)
        // swapped sides: the right panel shows (and now sets) the car's passenger zone
        car.setClimateSidesSwapped(true);
        pump(1200);
        tapAt(p, "plus", 0);
        pump(1300);                            // sent once no tap has come for a second
        waitDone(car);
        assertTrue(AptivCarHvacFunction.SENT.toString(), AptivCarHvacFunction.SENT.contains("value 39=215"));
        car.setClimateSidesSwapped(false);

        // with controls on, the panel's title row still asks about the sides
        render(a, "live-climate-controls.png");

        // demo mode never sends
        int before = AptivCarHvacFunction.SENT.size();
        car.demo = true;
        car.controls.toggle("A/C", Car.H_AC, true);
        assertTrue(car.controls.last, car.controls.last.contains("demo"));
        assertEquals(before, AptivCarHvacFunction.SENT.size());
        car.demo = false;

        // off again (the switch is on the Cabin and Test tabs now): kept across restarts
        car.controls.setEnabled(false);
        assertFalse(car.controls.enabled());
        assertFalse(new Car(a).controls.enabled());
        ac.pause().stop().destroy();
    }

    /** Drive tab: the mode button opens the panel; drive mode, steering and stop-start go to the car and are confirmed. */
    @Test public void driveSettingsPanel() throws Exception {
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 6);     // ECO
        AptivCarSettingFunction.VALUES.put(Car.F_STEERING, 0);       // Comfort
        AptivCarSettingFunction.VALUES.put(Car.F_STOP_START, 1);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        Page p = pagesOf(a).get(0);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (car.driveMode != 6 || car.steering == null || !car.aptiv.hvacReady())) pump(200);
        assertEquals("ECO", car.modeName(6));
        assertEquals("OFFROAD", car.modeName(10));
        car.controls.verifyMs = 1500;
        render(a, null);
        assertTrue("the drive mode caption opens the panel", p.tap(1800, 110));
        render(a, "live-drive-settings.png");
        // controls off: nothing sent
        car.controls.setEnabled(false);
        p.tap(390, 250);
        assertTrue(AptivCarSettingFunction.SENT.isEmpty());
        car.controls.setEnabled(true);
        p.tap(390, 250);                       // SPORT
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 57=1"));
        assertEquals(1, car.controls.lastOk);
        p.tap(170, 380);                       // steering Light
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.contains("setting 58=2"));
        p.tap(391, 510);                       // stop-start off
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.contains("setting 52=0"));
        assertEquals(1, car.controls.lastOk);
        // ESP is an Expert Mode value: with Expert Mode off, it is switched on first (driver's yes 2026-12-17)
        p.tap(1079, 381);                      // Traction off
        waitDone(car);
        String esp = AptivCarSettingFunction.SENT.toString();
        assertTrue(esp, esp.indexOf("setting 210=1") >= 0 && esp.indexOf("setting 210=1") < esp.indexOf("setting 213=1"));
        assertTrue(car.expertOn);
        // never in 4L, as the car refuses
        AptivCarSettingFunction.VALUES.put(Car.F_EXPERT_ON, 0); car.expertOn = false;
        AptivCarSettingFunction.VALUES.put(Controls.F_EXPERT_SYS, Controls.EXPERT_SYS_4L);
        AptivCarSettingFunction.SENT.clear();
        p.tap(1290, 381); p.tap(1290, 381);    // All off (two taps)
        waitDone(car);
        assertFalse(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.toString().contains("setting 210=1"));
        assertTrue(car.controls.last, car.controls.last.contains("4L"));
        AptivCarSettingFunction.VALUES.remove(Controls.F_EXPERT_SYS);
        // Expert Mode on; preset 2 as the car's Expert Mode screen stored it
        android.content.ContentResolver cr = a.getContentResolver();
        android.provider.Settings.System.putInt(cr, "def_expert_mode_2_drive_mode", 1);
        android.provider.Settings.System.putInt(cr, "def_expert_mode_2_steer_mode", 1);
        android.provider.Settings.System.putInt(cr, "def_expert_mode_2_esp_setting", 1);
        AptivCarSettingFunction.VALUES.put(Car.F_EXPERT_ON, 1);
        until = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < until && (!car.expertOn || car.expertPresets[1][0] != 1)) pump(200);
        assertTrue(car.expertOn);
        render(a, "live-drive-settings-expert.png");
        AptivCarSettingFunction.SENT.clear();
        p.tap(1079, 243);                      // Preset 2
        waitDone(car);
        String sent = AptivCarSettingFunction.SENT.toString();
        assertTrue(sent, sent.contains("setting 212=1") && sent.contains("setting 58=1") && sent.contains("setting 58=3") && sent.contains("setting 213=1"));
        assertEquals(1, android.provider.Settings.System.getInt(cr, "def_expert_mode_select", 0));
        // All off takes two taps
        int n = AptivCarSettingFunction.SENT.size();
        p.tap(1290, 381);
        assertEquals(n, AptivCarSettingFunction.SENT.size());
        p.tap(1290, 381);
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.contains("setting 213=2"));
        AptivCarSettingFunction.VALUES.remove(Car.F_EXPERT_ON);
        // terrain modes live on the Trail tab (this car has no diff locks)
        Page trail = pagesOf(a).get(2);
        a.runOnUiThread(new Runnable() { public void run() {} });
        selectTab(a, 2);
        render(a, "live-trail-terrain.png");
        assertTrue(trail.tap(1200, 170));      // OFFROAD
        waitDone(car);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 57=10"));
        selectTab(a, 0);
        render(a, null);
        p.tap(1300, 140);                      // Close
        render(a, null);
        assertFalse("closed: the panel's buttons don't act", p.tap(390, 250));
        car.controls.setEnabled(false);
        ac.pause().stop().destroy();
    }

    /** This H6: no seat ventilation, no heated wheel. The car says so (state NOT_EXIST), so they're hidden and never sent. */
    @Test public void notFittedIsHidden() throws Exception {
        AptivCarSettingFunction.VALUES.remove(Car.F_SEAT_VENT_D);
        AptivCarSettingFunction.VALUES.remove(Car.F_SEAT_VENT_P);
        AptivCarSettingFunction.VALUES.remove(Car.F_WHEEL_HEAT);
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 3);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        ClimatePage p = (ClimatePage) pagesOf(a).get(3);
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && (car.seatHeatD == null || car.ventFitted || car.wheelHeatFitted)) pump(200);
        assertFalse("ventilation not fitted", car.ventFitted);
        assertFalse("wheel heat not fitted", car.wheelHeatFitted);
        car.controls.setEnabled(true);
        render(a, "live-climate-controls-h6.png");
        // nothing fitted but seat heat: the driver's panel has the one tile, across the panel
        p.tap(1825, 470);    // above the tiles, where nothing is
        tapAt(p, "heatTile", 0);    // the seat heat tile (vent and wheel heat would share this row)
        waitDone(car);
        assertEquals(AptivCarSettingFunction.SENT.toString(), 1, AptivCarSettingFunction.SENT.size());
        assertTrue(AptivCarSettingFunction.SENT.get(0).startsWith("setting 64="));
        car.controls.setting("Wheel heat on", Car.F_WHEEL_HEAT, 1);
        assertTrue(car.controls.last, car.controls.last.contains("not fitted"));
        assertEquals(1, AptivCarSettingFunction.SENT.size());
        car.controls.setEnabled(false);
        ac.pause().stop().destroy();
    }

    /** The car reads ventilation as 0 even without it: hidden until a level has really been seen (driver, 2026-12-22). */
    @Test public void seatVentOnlyOnceSeen() throws Exception {
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", 3)).setup();
        Car car = carOf(ac.get());
        long until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && car.seatVentD == null) pump(200);
        pump(1200);
        assertEquals(Integer.valueOf(0), car.seatVentD);
        assertFalse("reads 0: not shown", car.ventFitted);
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_VENT_D, 2);
        until = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < until && !car.ventFitted) pump(200);
        assertTrue("running: this car has it", car.ventFitted);
        ac.pause().stop().destroy();
    }

    private static void waitDone(Car car) throws Exception {
        long end = System.currentTimeMillis() + 5000;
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
    private static void selectTab(MainActivity a, int i) throws Exception {
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("select", int.class);
        m.setAccessible(true);
        m.invoke(a, i);
        pump(300);
    }

        private static List<Page> pagesOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("pages");
        f.setAccessible(true);
        return (List<Page>) f.get(a);
    }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    /** Taps the middle of one of the page's own buttons (by field name; index -1 for a single one). */
    static boolean tapAt(Page p, String name, int i) throws Exception {
        java.lang.reflect.Field f = p.getClass().getDeclaredField(name); f.setAccessible(true);
        Object o = f.get(p);
        android.graphics.RectF r = i < 0 ? (android.graphics.RectF) o : ((android.graphics.RectF[]) o)[i];
        return p.tap(r.centerX(), r.centerY());
    }
}
