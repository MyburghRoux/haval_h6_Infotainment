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
        AptivCarHvacFunction.ignore = false;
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
        p.edit().clear().putBoolean("demo", false).putBoolean("controls.on", false)
                .putBoolean(Auto.K_LEAVE, true).putBoolean(Auto.K_HOT, true).putBoolean(ClimateAuto.K_COOL, true).putBoolean(ClimateAuto.K_SHADE, true).putInt(Auto.K_START_MODE, mode ? 6 : -1)
                .putBoolean(Auto.K_HEAT, heat).putInt(Auto.K_HEAT_BELOW, below).commit();
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 11);
        ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        return ac.get();
    }

    @Test public void setsDriveModeAtStart() throws Exception {
        MainActivity a = start(true, false, 10);   // Eco at start
        Car car = carOf(a);
        car.controls.verifyMs = 1000;   // as in the car (4 s against 6 s): the read-back ends before the next try, so tries don't queue up
        assertFalse("works without the Controls switch", car.controls.enabled());
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting 57=6"), 15000);
        assertEquals("[setting 57=6]", AptivCarSettingFunction.SENT.toString());
        // the car puts its own mode back a few seconds in: set again
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 0);
        waitFor(() -> AptivCarSettingFunction.SENT.size() == 2, 15000);
        assertEquals("setting 57=6", AptivCarSettingFunction.SENT.get(1));
        render(a, "live-vehicle-auto.png");
        // held: then the driver's own pick stays for the drive
        pump(8000);   // read once a second, then held for 3 s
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

    private static void engine(int power, int engine, int start) {
        CarPropertyManager.put(Car.P_V_POWER_MODE, 0, power);
        CarPropertyManager.put(Car.P_V_ENGINE_STATE, 0, new byte[]{(byte) power, 0, (byte) engine, (byte) start, 0x30});
    }

    /**
     * Driver, 2026-12-22: "drive mode does not get set to eco even after the car says so". The car powers up again
     * about 2 s after switching off, with the engine still off, and again when the driver gets in: Eco was sent (and
     * read back) then, and never again once the engine really started.
     */
    @Test public void driveModeWaitsForTheEngine() throws Exception {
        engine(2, 0, 0);   // ignition on, engine not started
        MainActivity a = start(true, false, 10);
        Car car = carOf(a);
        car.controls.verifyMs = 1000;
        pump(6000);
        assertTrue("nothing before the engine: " + AptivCarSettingFunction.SENT, AptivCarSettingFunction.SENT.isEmpty());
        engine(3, 1, 1); pump(1000); engine(2, 2, 1);   // cranked, running
        waitFor(() -> AptivCarSettingFunction.SENT.size() == 1, 15000);
        assertEquals("setting 57=6", AptivCarSettingFunction.SENT.get(0));
        assertFalse("not called set before it held: " + Auto.last, Auto.last.startsWith("Drive mode set"));
        waitFor(() -> Auto.last.startsWith("Drive mode set to ECO"), 15000);
        // auto stop-start: the engine stops at a light, still started: nothing sent
        engine(2, 0, 1); pump(3000); engine(2, 2, 1); pump(3000);
        assertEquals(1, AptivCarSettingFunction.SENT.size());
        // switched off (too short to be seen as power off), power straight back without the engine: the car drops to Standard
        engine(2, 0, 0); AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 0);
        pump(6000);
        assertEquals("not while the engine is off", 1, AptivCarSettingFunction.SENT.size());
        engine(2, 2, 1);
        waitFor(() -> AptivCarSettingFunction.SENT.size() == 2, 15000);
        assertEquals("setting 57=6", AptivCarSettingFunction.SENT.get(1));
    }

    /** Already reading Eco from before the engine started: sent once more with the engine running. */
    @Test public void driveModeSentAgainWhenItAlreadyReadsEco() throws Exception {
        engine(2, 0, 0);
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 6);
        MainActivity a = start(true, false, 10);
        pump(4000);
        assertTrue(AptivCarSettingFunction.SENT.isEmpty());
        engine(2, 2, 1);
        waitFor(() -> AptivCarSettingFunction.SENT.size() == 1, 15000);
        pump(6000);
        assertEquals("[setting 57=6]", AptivCarSettingFunction.SENT.toString());
    }

    /** Driving off before the car took it: set at the next standstill; a mode the driver picked meanwhile stays. */
    @Test public void driveModeAtTheNextStandstill() throws Exception {
        engine(2, 0, 0);
        MainActivity a = start(true, false, 10);
        pump(3000);
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);
        engine(2, 2, 1);
        pump(5000);
        assertTrue("never while moving", AptivCarSettingFunction.SENT.isEmpty());
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        waitFor(() -> AptivCarSettingFunction.SENT.size() == 1, 15000);
        assertEquals("setting 57=6", AptivCarSettingFunction.SENT.get(0));
        // the next start: the driver picks Sport while driving off
        engine(2, 0, 0); AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 0); pump(3000);
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f); engine(2, 2, 1); pump(4000);
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 1); pump(3000);
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); pump(6000);
        assertEquals("Sport stays", 1, AptivCarSettingFunction.SENT.size());
    }

    /** No seat heat with the engine off (the power comes back on by itself after switching off). */
    @Test public void seatHeatWaitsForTheEngine() throws Exception {
        engine(2, 0, 0);
        start(false, true, 12);
        pump(6000);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.isEmpty());
        engine(2, 2, 1);
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting 64=3"), 20000);
    }

    @Test public void coldStartHeating() throws Exception {
        MainActivity a = start(false, true, 12);   // 10 °C outside, heat below 12
        Car car = carOf(a);
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting 64=3"), 20000);
        pump(3000);
        assertEquals("seat only: this H6 has no wheel heat", "[setting 64=3]", AptivCarSettingFunction.SENT.toString());
        assertTrue(Auto.last, Auto.last.startsWith("Cold start"));
        // the driver turns the seat off: it stays off
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_D, 0);
        pump(7000);
        assertEquals(AptivCarSettingFunction.SENT.toString(), 1, AptivCarSettingFunction.SENT.size());
    }

    /** Seat heat starts at 3, then 2, 1, off, also while driving (2026-12-22). */
    @Test public void seatHeatStepsDownToOff() throws Exception {
        Auto.heatStepMs = 1600;   // 5 "minutes" = 8 s a level
        try {
            MainActivity a = start(false, true, 12);
            waitFor(() -> AptivCarSettingFunction.SENT.contains("setting 64=3"), 20000);
            CarPropertyManager.put(Car.P_SPEED, 0, 1000f);   // driving off
            waitFor(() -> AptivCarSettingFunction.SENT.contains("setting 64=0"), 60000);
            assertEquals("[setting 64=3, setting 64=2, setting 64=1, setting 64=0]", AptivCarSettingFunction.SENT.toString());
            pump(12000);
            assertEquals("stays off", 4, AptivCarSettingFunction.SENT.size());
            assertTrue(Auto.last, Auto.last.contains("off"));
            CarPropertyManager.put(Car.P_SPEED, 0, 0f);
            render(a, "settings-heat.png");
        } finally { Auto.heatStepMs = 60000; }
    }

    @Test public void warmEnoughDoesNothing() throws Exception {
        start(false, true, 5);
        pump(9000);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.isEmpty());
    }

    /**
     * Driver, 2026-12-23: "its 30c and heat seat got switched on". A short stop with the A/C at 16 makes the cabin
     * estimate 16 °C, which is under a threshold of 18; the air outside is what counts.
     */
    @Test public void noSeatHeatOnAHotDayAfterAShortStop() throws Exception {
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 140);   // 30 °C
        java.io.File f = new java.io.File(RuntimeEnvironment.getApplication().getFilesDir(), ParkState.FILE);
        java.nio.file.Files.write(f.toPath(), ("{\"offAt\":" + (System.currentTimeMillis() - 60000) + ",\"ac\":true,\"outside\":30,\"held\":16}").getBytes("UTF-8"));
        try {
            start(false, true, 18);
            pump(12000);
            assertTrue("the case itself: " + Auto.startCabin, Auto.startCabin < 18);
            assertFalse(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 64=3"));
        } finally { f.delete(); }
    }

    /** The first readings after a restart: empty, then a wrong cold one, then the real 30 °C. No heat. */
    @Test public void noSeatHeatFromTheFirstReadings() throws Exception {
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 0);
        Auto.heatSureMs = 8000;
        try {
            start(false, true, 12);
            pump(4000);
            CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 82);   // 1 °C
            pump(4000);
            CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 140);
            pump(14000);
            assertFalse(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting 64=3"));
        } finally { Auto.heatSureMs = 5000; }
    }

    @Test public void openedMidDriveDoesNothing() throws Exception {
        CarPropertyManager.put(Car.P_SPEED, 0, 2000f);   // raw count: well over 3 km/h
        start(true, true, 30);
        pump(9000);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.isEmpty());
    }

    /** Arrive cool on a hot start whose fan reads 0 at first: the fan goes back to the driver's 2, not left at 6 (2026-12-21). */
    @Test public void coolDownHandsTheFanBack() throws Exception {
        coolStart();
        backFrom(false);
    }

    /** The hand-back presses don't take the first time: sent again until the fan reads the driver's speed. */
    @Test public void coolDownRetriesTheHandBack() throws Exception {
        coolStart();
        backFrom(true);
    }

    private void coolStart() throws Exception {
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 144);   // 32 °C
        AptivCarHvacFunction.VALUES.put(Car.H_POWER, 1);
        AptivCarHvacFunction.VALUES.put(Car.H_T10_DRIVER, 220);
        AptivCarHvacFunction.VALUES.put(Car.H_FAN8, 0);   // the climate not up yet: reads 0
        android.content.SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0);
        p.edit().clear().putBoolean("demo", false).putBoolean("controls.on", false)
                .putBoolean(Auto.K_LEAVE, true).putBoolean(Auto.K_HOT, true).putBoolean(ClimateAuto.K_COOL, true).putBoolean(ClimateAuto.K_SHADE, true).putInt(Auto.K_START_MODE, -1)
                .putBoolean(Auto.K_HEAT, false).putInt(ClimateAuto.K_OWN_T, 220).putInt(ClimateAuto.K_OWN_F, 2).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", 11)).setup();
        waitFor(() -> Integer.valueOf(6).equals(AptivCarHvacFunction.VALUES.get(Car.H_FAN8))
                && Integer.valueOf(160).equals(AptivCarHvacFunction.VALUES.get(Car.H_T10_DRIVER)), 20000);
        pump(6000);   // the car reads the cool-down back
    }

    private void backFrom(boolean firstIgnored) throws Exception {
        Field f = ClimateAuto.class.getDeclaredField("coolAt");
        f.setAccessible(true);
        AptivCarHvacFunction.ignore = firstIgnored;
        f.setLong(null, f.getLong(null) - ClimateAuto.COOL_MAX_MS);   // the cool-down's time is up
        if (firstIgnored) { pump(6000); AptivCarHvacFunction.ignore = false; assertEquals(6, (int) AptivCarHvacFunction.VALUES.get(Car.H_FAN8)); }
        waitFor(() -> Integer.valueOf(2).equals(AptivCarHvacFunction.VALUES.get(Car.H_FAN8))
                && Integer.valueOf(220).equals(AptivCarHvacFunction.VALUES.get(Car.H_T10_DRIVER)), 30000);
        assertTrue(ClimateAuto.lastCool, ClimateAuto.lastCool.startsWith("Cooled down"));
    }

    /** Hot start: the tilt opens a closed sunshade with it; once the sunroof is closed, the shade closes again (2026-12-21). */
    @Test public void hotTiltClosesTheShadeAgain() throws Exception {
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 144);   // 32 °C
        AptivCarSettingFunction.VALUES.put(Car.F_ROOF, Car.ROOF_CLOSE);
        AptivCarSettingFunction.VALUES.put(Car.F_SHADE, Car.ROOF_CLOSE);
        start(false, false, 5);
        String tilt = "setting " + Car.F_ROOF + "=" + Car.ROOF_TILT, roofShut = "setting " + Car.F_ROOF + "=" + Car.ROOF_CLOSE,
                shadeShut = "setting " + Car.F_SHADE + "=" + Car.ROOF_CLOSE;
        waitFor(() -> AptivCarSettingFunction.SENT.contains(tilt), 20000);
        AptivCarSettingFunction.VALUES.put(Car.F_SHADE, Car.ROOF_OPEN);   // the shade slides back with the tilt
        pump(3000);
        assertFalse("not while the sunroof is still tilted", AptivCarSettingFunction.SENT.contains(shadeShut));
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);   // about 56 km/h: driving off closes the sunroof early
        waitFor(() -> AptivCarSettingFunction.SENT.contains(roofShut), 15000);
        waitFor(() -> AptivCarSettingFunction.SENT.contains(shadeShut), 15000);
        assertTrue(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.indexOf(shadeShut) > AptivCarSettingFunction.SENT.indexOf(roofShut));
        assertTrue(Auto.last, Auto.last.contains("sunshade closed again"));
    }

    /** A shade that was open before the tilt stays open. */
    @Test public void hotTiltLeavesAnOpenShade() throws Exception {
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 144);
        AptivCarSettingFunction.VALUES.put(Car.F_ROOF, Car.ROOF_CLOSE);
        AptivCarSettingFunction.VALUES.put(Car.F_SHADE, Car.ROOF_OPEN);
        start(false, false, 5);
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting " + Car.F_ROOF + "=" + Car.ROOF_TILT), 20000);
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting " + Car.F_ROOF + "=" + Car.ROOF_CLOSE), 15000);
        pump(4000);
        assertFalse(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting " + Car.F_SHADE + "=" + Car.ROOF_CLOSE));
    }

    /** Engine off with a window down, and the window readings drop out at the same moment: still closed (2026-12-21). */
    @Test public void closesWhenReadingsDropAtEngineOff() throws Exception {
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.VALUES.put(Car.F_WIN[i], 0); AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[i], Car.POS_UP); }
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[0], Car.POS_DOWN);   // driver's window down
        AptivCarSettingFunction.VALUES.put(Car.F_ROOF, Car.ROOF_CLOSE);
        AptivCarSettingFunction.VALUES.put(Car.F_SHADE, Car.ROOF_CLOSE);
        start(false, false, 5);
        pump(7000);   // the cabin is read every 5 s
        for (int i = 0; i < 4; i++) AptivCarSettingFunction.VALUES.remove(Car.F_WIN_POS[i]);
        CarPropertyManager.put(Car.P_IGN, 0, 2);   // engine off
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting " + Car.F_WIN[0] + "=" + Car.WIN_CLOSE), 15000);
    }

    private void allShut() {
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.VALUES.put(Car.F_WIN[i], 0); AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[i], Car.POS_UP); }
        AptivCarSettingFunction.VALUES.put(Car.F_ROOF, Car.ROOF_CLOSE);
        AptivCarSettingFunction.VALUES.put(Car.F_SHADE, Car.ROOF_CLOSE);
    }
    private static String note() { return RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).getString(Auto.K_LEAVE_NOTE, ""); }

    /** A window opened right before switching off: the 5 s old reading still says closed (2026-12-21). */
    @Test public void closesAWindowOpenedJustBeforeSwitchOff() throws Exception {
        allShut();
        Car car = carOf(start(false, false, 5));
        pump(6000);
        Integer[] was = car.winPos;   // wait for a fresh "closed" reading, then open and switch off between readings
        was[0] = null;
        waitFor(() -> car.winPos[0] != null, 8000);
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[0], Car.POS_DOWN);
        CarPropertyManager.put(Car.P_IGN, 0, 2);
        waitFor(() -> Auto.leaveAt > 0, 3000);   // the countdown shows
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting " + Car.F_WIN[0] + "=" + Car.WIN_CLOSE), 8000);
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[0], Car.POS_UP);
        waitFor(() -> note().contains("car confirmed"), 10000);
    }

    /** After switching off the car calls the windows "not on this car": they are still closed. */
    @Test public void closesWhenWindowsReadNotFittedAtSwitchOff() throws Exception {
        allShut();
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[0], Car.POS_DOWN);
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.STATES.put(Car.F_WIN[i], 0x40); AptivCarSettingFunction.STATES.put(Car.F_WIN_POS[i], 0x40); }
        AptivCarSettingFunction.STATES.put(Car.F_ROOF, 0x40); AptivCarSettingFunction.STATES.put(Car.F_SHADE, 0x40);
        start(false, false, 5);
        pump(7000);
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.STATES.put(Car.F_WIN[i], 0); AptivCarSettingFunction.STATES.put(Car.F_WIN_POS[i], 0); }
        pump(1200);   // past the 1 s state cache
        CarPropertyManager.put(Car.P_IGN, 0, 2);
        waitFor(() -> AptivCarSettingFunction.SENT.contains("setting " + Car.F_WIN[0] + "=" + Car.WIN_CLOSE), 10000);
    }

    /** All closed at switch-off: nothing is sent, and a window opened later stays open. */
    @Test public void leavesAWindowOpenedLater() throws Exception {
        allShut();
        start(false, false, 5);
        pump(7000);
        CarPropertyManager.put(Car.P_IGN, 0, 2);
        pump(8500);
        assertTrue(note(), note().endsWith("everything read closed"));
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[0], Car.POS_DOWN);
        pump(9000);
        assertFalse(AptivCarSettingFunction.SENT.toString(), AptivCarSettingFunction.SENT.contains("setting " + Car.F_WIN[0] + "=" + Car.WIN_CLOSE));
    }

    /** The fill-up popup with H6 Dash's own number pad: keys go into the field, litres follow (2026-12-21). */
    @Test public void refuelPadDialog() throws Exception {
        MainActivity a = start(false, false, 5);
        pump(500);
        a.askRefuel(null);
        pump(500);
        android.app.Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertNotNull(d);
        View root = d.getWindow().getDecorView();
        java.util.List<android.widget.EditText> eds = new java.util.ArrayList<>();
        java.util.Map<String, View> keys = new java.util.HashMap<>();
        collect(root, eds, keys);
        assertEquals(2, eds.size());
        for (String k : new String[]{"3", "0", "0"}) keys.get(k).performClick();
        eds.get(1).requestFocus();
        eds.get(1).setText("");
        for (String k : new String[]{"2", "5", ".", "8", "5"}) keys.get(k).performClick();
        keys.get(".").performClick();   // a second dot is ignored
        assertEquals("300", eds.get(0).getText().toString());
        assertEquals("25.85", eds.get(1).getText().toString());
        pump(200);
        int w = 820, h = 720;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST));
        root.layout(0, 0, w, root.getMeasuredHeight());
        Bitmap bm = Bitmap.createBitmap(w, Math.max(1, root.getMeasuredHeight()), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bm));
        new File(OUT).mkdirs();
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, "dialog-refuel-pad.png"))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
    }

    private static void collect(View v, java.util.List<android.widget.EditText> eds, java.util.Map<String, View> keys) {
        if (v instanceof android.widget.EditText) eds.add((android.widget.EditText) v);
        else if (v instanceof android.widget.TextView && v.isClickable()) keys.put(((android.widget.TextView) v).getText().toString(), v);
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) collect(((android.view.ViewGroup) v).getChildAt(i), eds, keys);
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
