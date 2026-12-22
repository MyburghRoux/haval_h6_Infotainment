package com.haval.h6dash;
import android.car.hardware.property.CarPropertyManager;
import android.content.Intent;
import aptiv.support.car.AptivCarHvacFunction;
import aptiv.support.car.AptivCarSettingFunction;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowLooper;
import java.lang.reflect.Field;
import java.util.List;
import static org.junit.Assert.*;

/** Bugs found in the 1.10 check (2026-12-22), each reproduced here before it was fixed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RegressionTest {
    ActivityController<MainActivity> ac;
    @Before public void on() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear(); AptivCarSettingFunction.VALUES.clear(); AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.SENT.clear(); AptivCarSettingFunction.dead = false; AptivCarHvacFunction.VALUES.clear(); AptivCarHvacFunction.SENT.clear();
        AptivCarHvacFunction.ignore = AptivCarHvacFunction.noDirect = false;
        CarPropertyManager.put(Car.P_SPEED, 0, 0f); CarPropertyManager.put(Car.P_IGN, 0, 4); CarPropertyManager.put(Car.P_ODO, 0, 1000f);
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 100);
        AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_D, 0); AptivCarSettingFunction.VALUES.put(Car.F_SEAT_HEAT_P, 0);
        for (int i = 0; i < 4; i++) { AptivCarSettingFunction.VALUES.put(Car.F_WIN[i], 0); AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[i], Car.POS_UP); }
        AptivCarSettingFunction.VALUES.put(Car.F_ROOF, Car.ROOF_CLOSE); AptivCarSettingFunction.VALUES.put(Car.F_SHADE, Car.ROOF_CLOSE);
        AptivCarHvacFunction.VALUES.put(Car.H_POWER, 1); AptivCarHvacFunction.VALUES.put(Car.H_AC, 1);
        AptivCarHvacFunction.VALUES.put(Car.H_T10_DRIVER, 220); AptivCarHvacFunction.VALUES.put(Car.H_T10_PASS, 250); AptivCarHvacFunction.VALUES.put(Car.H_FAN8, 2); AptivCarHvacFunction.VALUES.put(Car.H_AUTO, 0); AptivCarHvacFunction.VALUES.put(Car.H_DUAL, 0);
        Auto.reset();
    }
    @After public void off() throws Exception { if (ac != null) ac.pause().stop().destroy(); pump(300); android.car.Car.available = false; AptivCarHvacFunction.ignore = false; Auto.reset(); }

    Car start(boolean cool) throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit().clear().putBoolean("demo", false)
            .putInt(Auto.K_START_MODE, -1).putBoolean(Auto.K_HOT, false).putBoolean(Auto.K_LEAVE, true).putBoolean(ClimateAuto.K_COOL, cool).putBoolean(ClimateAuto.K_SHADE, false).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", 3)).setup();
        Field f = MainActivity.class.getDeclaredField("car"); f.setAccessible(true);
        Car c = (Car) f.get(ac.get());
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end && (Double.isNaN(c.tDriver) || c.seatHeatD == null || c.winPos[0] == null || !c.aptiv.hvacReady())) pump(200);
        return c;
    }
    static void pump(long ms) throws Exception { for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); } }
    Page page(int i) throws Exception { Field f = MainActivity.class.getDeclaredField("pages"); f.setAccessible(true); return ((List<Page>) f.get(ac.get())).get(i); }

    static boolean is(int fn, int v) { return Integer.valueOf(v).equals(AptivCarHvacFunction.VALUES.get(fn)); }

    /** Close reaches the sunroof at once, not after the Open before it has finished travelling. */
    @Test public void closeDoesNotWaitForOpen() throws Exception {
        Car c = start(false);
        c.controls.setting("Sunroof open", Car.F_ROOF, Car.ROOF_OPEN);
        long t = System.currentTimeMillis();
        while (System.currentTimeMillis() - t < 1500) { AptivCarSettingFunction.VALUES.put(Car.F_ROOF, 50); Thread.sleep(5); }   // on its way
        c.controls.setting("Sunroof close", Car.F_ROOF, Car.ROOF_CLOSE);
        long asked = System.currentTimeMillis();
        while (System.currentTimeMillis() - asked < 20000 && !AptivCarSettingFunction.SENT.contains("setting 325=101")) { AptivCarSettingFunction.VALUES.put(Car.F_ROOF, 50); Thread.sleep(20); }
        long took = System.currentTimeMillis() - asked;
        assertTrue("Close waited " + took + " ms", took < 1000);
    }

    /** Switched off mid cool-down with the climate not answering: the windows still close about 3 s later. */
    @Test public void windowsDoNotWaitForTheClimate() throws Exception {
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 144);   // 32 °C
        AptivCarSettingFunction.VALUES.put(Car.F_WIN_POS[0], Car.POS_DOWN);
        start(true);
        coolRunning();
        AptivCarHvacFunction.ignore = true;
        CarPropertyManager.put(Car.P_IGN, 0, 2);
        long t = System.currentTimeMillis();
        while (System.currentTimeMillis() - t < 60000 && !AptivCarSettingFunction.SENT.contains("setting 321=1")) pump(100);
        long took = System.currentTimeMillis() - t;
        assertTrue("windows closed " + took + " ms after switch-off", took >= 2500 && took < 7000);
    }

    private void coolRunning() throws Exception {
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end && !(is(18, 6) && is(16, 160))) pump(200);
        assertTrue(AptivCarHvacFunction.SENT.toString(), is(18, 6) && is(16, 160));
        pump(6000);   // read back
    }
    private void coolOver() throws Exception {
        Field f = ClimateAuto.class.getDeclaredField("coolAt"); f.setAccessible(true); f.setLong(null, f.getLong(null) - ClimateAuto.COOL_MAX_MS);
    }

    /** Dual zone: after Arrive cool each side gets its own temperature back. */
    @Test public void coolDownGivesThePassengerTheirOwnBack() throws Exception {
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 144);
        AptivCarHvacFunction.VALUES.put(Car.H_DUAL, 1);
        start(true);
        coolRunning();
        assertTrue("both sides cooled", is(17, 160));
        coolOver();
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end && !(is(18, 2) && is(17, 250))) pump(200);
        assertTrue(AptivCarHvacFunction.SENT.toString(), is(16, 220) && is(17, 250) && is(18, 2));
    }

    /** AUTO was on: the cool-down's fan switches it off, so it goes back on, and the fan is left to it. */
    @Test public void coolDownPutsAutoBack() throws Exception {
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 144);
        AptivCarHvacFunction.VALUES.put(Car.H_AUTO, 1);
        Car c = start(true);
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end && !is(18, 6)) pump(50);
        AptivCarHvacFunction.VALUES.put(Car.H_AUTO, 0);   // as this H6 does when the fan is set
        coolRunning();
        int n = AptivCarHvacFunction.SENT.size();
        coolOver();
        end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end && !is(Car.H_AUTO, 1)) pump(200);
        pump(3000);
        List<String> sent = AptivCarHvacFunction.SENT.subList(n, AptivCarHvacFunction.SENT.size());
        assertTrue(sent.toString(), is(Car.H_AUTO, 1) && is(16, 220));
        assertFalse("no fan speed: that would switch AUTO off again: " + sent, sent.contains("value 40=2"));
    }

    /** Dual zone: the driver's side and then the passenger's within a second: both go out. */
    @Test public void bothSidesQuickly() throws Exception {
        AptivCarHvacFunction.VALUES.put(Car.H_DUAL, 1);
        start(false); pump(1500);
        ClimatePage p = (ClimatePage) page(3);
        java.lang.reflect.Method m = ClimatePage.class.getDeclaredMethod("queueTemp", int.class, int.class); m.setAccessible(true);
        m.invoke(p, 0, 230); pump(300); m.invoke(p, 1, 260); pump(6000);
        assertTrue(AptivCarHvacFunction.SENT.toString(), is(16, 230) && is(17, 260));
    }

    private static Car bare() {
        RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit().clear().commit();
        Car c = new Car(RuntimeEnvironment.getApplication());
        c.demo = false; c.ignition = -1; c.powerMode = 2; c.odoKm = 1000; c.speedKmh = 60; c.tankL = 61; fuel(c, 55);
        return c;
    }
    private static void fuel(Car c, double l) { c.fuelL = l; c.fuelPct = l / 61 * 100; }

    /** "This drive" starts again at the next start, on power mode alone; a stop under a minute doesn't count. */
    @Test public void thisDriveStartsAgain() {
        Car c = bare();
        long t = System.currentTimeMillis(); c.bornAt = t;
        for (int i = 0; i < 600; i++) { c.odoKm += 60 / 3600.0; c.stepTrips(t += 1000); }
        c.powerMode = 0; c.speedKmh = 0; for (int i = 0; i < 20; i++) c.stepTrips(t += 1000);
        c.powerMode = 2; for (int i = 0; i < 5; i++) c.stepTrips(t += 1000);
        assertEquals("20 s off: same drive", 10, c.trips[Car.TRIP_DRIVE].km(), 0.1);
        c.powerMode = 0; for (int i = 0; i < 30; i++) c.stepTrips(t += 1000);
        t += 8 * 3600000L;   // the head unit slept, the app still in memory
        c.powerMode = 2; for (int i = 0; i < 10; i++) c.stepTrips(t += 1000);
        assertEquals(0, c.trips[Car.TRIP_DRIVE].km(), 0.01);
        assertEquals("Trip A carries on", 10, c.trips[Car.TRIP_A].km(), 0.1);
    }

    /** 100 km with CarPlay in front: the background car counts it, and the screen's car carries on from there. */
    @Test public void tripsCountWithTheScreenAway() {
        Car screen = bare();
        long t = System.currentTimeMillis(); screen.bornAt = t - 200000;
        Auto.claim(screen);
        for (int i = 0; i < 60; i++) { screen.smoothFuel(t); screen.stepTrips(t += 1000); }
        double l0 = screen.trips[Car.TRIP_TANK].litres(61);
        Car back = new Car(RuntimeEnvironment.getApplication());
        back.quiet = true; back.demo = false; back.ignition = -1; back.powerMode = 2; back.odoKm = 1000; back.speedKmh = 100; back.tankL = 61; back.bornAt = t; fuel(back, 55);
        Auto.claim(back);
        for (int i = 0; i < 3600; i++) { back.odoKm += 100 / 3600.0; fuel(back, 55 - 12 * i / 3600.0); back.smoothFuel(t); back.stepTrips(t += 1000); }
        Auto.claim(screen);   // the screen is back
        back.stop();
        double kept = back.trips[Car.TRIP_TANK].km();
        screen.stop();   // destroyed much later, never restarted: its old figures must not be saved
        Trip saved = new Trip("tank"); saved.load(screen.prefs);
        assertEquals(kept, saved.km(), 0.1);
        Auto.claim(screen);
        for (Trip x : screen.trips) x.load(screen.prefs);   // as Car.start does
        screen.odoKm = back.odoKm; screen.speedKmh = 100;
        for (int i = 0; i < 300; i++) { screen.odoKm += 100 / 3600.0; fuel(screen, 43 - i / 300.0); screen.smoothFuel(t); screen.stepTrips(t += 1000); }
        Trip tank = screen.trips[Car.TRIP_TANK];
        assertEquals("km", 108.3, tank.km(), 1);
        assertEquals("litres", 13, tank.litres(61) - l0, 1.5);
        assertEquals("driving time", 3900, tank.driveSec, 90);
        Auto.release(screen);
    }

    /** New install: nothing moves by itself until switched on. One already in use keeps what it had. */
    @Test public void automationsStartOff() {
        android.content.SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0);
        p.edit().clear().commit();
        new Car(RuntimeEnvironment.getApplication());
        for (String k : Auto.OPT_IN) assertFalse(k, p.getBoolean(k, true));
        assertFalse(Auto.leaveOn(p) || Auto.hotOn(p) || ClimateAuto.on(p, ClimateAuto.K_COOL));
        p.edit().clear().putLong("trip.drive.started", 5).putBoolean(Auto.K_HOT, false).commit();
        new Car(RuntimeEnvironment.getApplication());
        assertTrue(Auto.leaveOn(p) && ClimateAuto.on(p, ClimateAuto.K_COOL) && ClimateAuto.on(p, ClimateAuto.K_SHADE));
        assertFalse("switched off by the driver: stays off", Auto.hotOn(p));
        p.edit().clear().commit();
    }
}
