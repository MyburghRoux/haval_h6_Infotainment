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
import java.nio.file.Files;
import java.util.Calendar;
import java.util.List;
import static org.junit.Assert.*;

/** Logbook and fuel costs, puncture watch, G-meter, track, tilt alarm, start-up card, air-down helper. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class FeaturesTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");
    static final long DAY = 24 * 3600 * 1000L;
    static final int PERF = 6, OFFROAD = 8, LOG = 9;

    // ------------------------------------------------------------------ pure logic
    @Test public void punctureWatchFindsOneTyreLosingAir() throws Exception {
        TyreWatch w = TyreWatch.fresh(Files.createTempDirectory("tw").toFile());
        long t0 = 1_800_000_000_000L;
        for (int d = 0; d < 3; d++) w.addCold(t0 + d * DAY, 2.40, 2.42, 2.38, 2.40);
        // the whole set drops with the weather: not a leak
        for (int d = 3; d < 6; d++) w.addCold(t0 + d * DAY, 2.30, 2.32, 2.28, 2.30);
        w.check(t0 + 6 * DAY);
        assertNull("all four together is weather", w.worst());
        // front left falls behind the others
        for (int d = 6; d < 9; d++) w.addCold(t0 + d * DAY, 2.12, 2.32, 2.28, 2.30);
        w.check(t0 + 9 * DAY);
        assertNotNull(w.alert[0]);
        assertTrue(w.alert[0], w.alert[0].startsWith("Front left losing air"));
        for (int i = 1; i < 4; i++) assertNull(w.alert[i]);
        // pumped up on purpose: compare from then on
        w.tyresSet(t0 + 9 * DAY + 1);
        w.check(t0 + 9 * DAY + 2);
        assertNull(w.worst());
        assertEquals(0, w.samplesSinceSet());
    }

    /** Fuel slosh (2026-12-17: a 6 km drive logged 3 L): counted from the smoothed level, it's the real use. */
    @Test public void fuelSloshIsNotCounted() {
        double k = 1 - Math.exp(-1 / Car.FUEL_TAU_MOVING_S);
        double smooth = Double.NaN, lastS = Double.NaN, lastR = Double.NaN, usedSmooth = 0, usedRaw = 0;
        for (int t = 0; t <= 600; t++) {                       // 10 minutes, one reading a second
            double real = 16 - 0.6 * t / 600.0;                 // 0.6 L really used
            double raw = real + 1.5 * Math.sin(t / 4.0);        // the sender swinging +-1.5 L
            smooth = Car.ema(smooth, raw, k);
            if (Double.isNaN(lastS)) lastS = smooth;                   // the logbook's way: only new lows count
            else if (smooth < lastS) { if (lastS - smooth < 2) usedSmooth += lastS - smooth; lastS = smooth; }
            if (!Double.isNaN(lastR)) { double d = lastR - raw; if (d > 0 && d < 2) usedRaw += d; }
            lastR = raw;
        }
        assertTrue("raw counting runs away: " + usedRaw, usedRaw > 20);
        assertEquals("smoothed is close to the 0.6 L used", 0.6, usedSmooth, 0.25);
    }

    @Test public void pressureAt20Degrees() {
        assertEquals(2.4, TyreWatch.at20(2.4, 20), 1e-9);
        assertTrue("hot tyre reads high, brought down", TyreWatch.at20(2.6, 50) < 2.4);
        assertEquals(2.6, TyreWatch.at20(2.6, Double.NaN), 1e-9);
        double[] l = TyreWatch.lead(new double[]{2.0, 2.3, 2.3, 2.3});
        assertEquals(-0.3, l[0], 1e-9);
        assertEquals(0.1, l[1], 1e-9);
    }

    @Test public void trackMaths() {
        double m = TrackRecorder.metres(-26.0, 28.0, -26.0, 28.01);
        assertEquals(999.6, m, 2);
        assertEquals(90, TrackRecorder.bearing(-26.0, 28.0, -26.0, 28.01), 0.1);
        assertEquals(0, TrackRecorder.bearing(-26.0, 28.0, -25.99, 28.0), 0.1);
        assertEquals("SW", OffRoadPage.compass(225));
    }

    @Test public void airDownNeeds() {
        assertEquals(0, OffRoadPage.need(1.62, 1.6));
        assertEquals(1, OffRoadPage.need(2.4, 1.6));
        assertEquals(-1, OffRoadPage.need(1.2, 1.6));
        assertEquals(0, OffRoadPage.need(Double.NaN, 1.6));
    }

    @Test public void weekStartsMonday() {
        Calendar c = Calendar.getInstance();
        c.set(2026, Calendar.DECEMBER, 17, 15, 30);   // a Thursday
        Calendar m = Calendar.getInstance();
        m.setTimeInMillis(Logbook.startOfWeek(c.getTimeInMillis()));
        assertEquals(Calendar.MONDAY, m.get(Calendar.DAY_OF_WEEK));
        assertEquals(14, m.get(Calendar.DAY_OF_MONTH));
        assertEquals(0, m.get(Calendar.HOUR_OF_DAY));
        m.setTimeInMillis(Logbook.startOfMonth(c.getTimeInMillis()));
        assertEquals(1, m.get(Calendar.DAY_OF_MONTH));
    }

    // ------------------------------------------------------------------ live
    private ActivityController<MainActivity> ac;

    @Before public void carOn() throws Exception {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.SENT.clear();
        AptivCarSettingFunction.dead = false;
        AptivCarSettingFunction.GEAR = null;
        AptivCarHvacFunction.VALUES.clear();
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        CarPropertyManager.put(Car.P_V_OUTSIDE, Car.A_V_OUTSIDE, 66);   // 33 - 40 = -7 °C
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 0);
        for (int i = 0; i < 4; i++) {
            AptivCarSettingFunction.VALUES.put(Car.F_TP[i], i == 1 ? 160000 : 240000 + i * 1000);
            AptivCarSettingFunction.VALUES.put(Car.F_TT[i], 20);
        }
        Auto.reset();
        Logbook.fresh(RuntimeEnvironment.getApplication(), Files.createTempDirectory("lb").toFile());
        TyreWatch.fresh(Files.createTempDirectory("tw").toFile());
    }

    @After public void carOff() throws Exception {
        if (ac != null) { ac.pause().stop().destroy(); ac = null; }
        pump(500);
        android.car.Car.available = false; Auto.reset();
    }

    private MainActivity start(int tab) {
        android.content.SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0);
        p.edit().clear().putBoolean("demo", false).putBoolean(Auto.K_LEAVE, true).putBoolean(Auto.K_HOT, true)
                .putBoolean(ClimateAuto.K_COOL, true).putBoolean(ClimateAuto.K_TUNNEL, true).putBoolean(ClimateAuto.K_DUST, true).putBoolean(ClimateAuto.K_SHADE, true).putFloat(Logbook.K_PRICE, 23.5f).commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", tab)).setup();
        return ac.get();
    }

    /** Wheel speeds, spin and the actual gear from the car's driveline frames (decoded 2026-12-17). */
    @Test public void drivelineFrames() throws Exception {
        // FL 18.0, FR 18.6 (abs1); RL 18.3, RR 30.0 km/h (abs2): RR spins. In D, gearbox in 3rd.
        CarPropertyManager.put(Car.P_V_ABS1, 0, new byte[]{1, (byte) 0x40, 0x01, 1, (byte) 0x4b, 0x01});
        CarPropertyManager.put(Car.P_V_ABS2, 0, new byte[]{1, (byte) 0x45, 0x01, 1, (byte) 0x15, 0x02});
        CarPropertyManager.put(Car.P_V_DCT5, 0, new byte[]{1, 3, 1, 0});
        CarPropertyManager.put(Car.P_V_HALDEX1, 0, new byte[]{(byte) 0xd0, 0x07, 0});   // 2000 of 4000
        MainActivity a = start(2);
        Car car = carOf(a);
        startCard(a).dismiss();
        waitFor(() -> !Double.isNaN(car.wheelKmh[3]), 5000);
        assertEquals(18.0, car.wheelKmh[0], 0.01);
        assertEquals(30.0, car.wheelKmh[3], 0.05);
        double[] spin = car.wheelSpin();
        assertEquals(0, spin[0], 0); assertEquals(0, spin[1], 0); assertEquals(0, spin[2], 0);
        assertTrue("RR spinning: " + spin[3], spin[3] > 11);
        assertEquals(3, car.dctGear);
        car.gearSel = 8;
        assertEquals("D3", car.gearLabel());
        car.gearSel = 4;
        assertEquals("P", car.gearLabel());
        render(a, "live-trail-spin.png");
        // a gentle turn is not spin: outside wheels 25 % faster
        CarPropertyManager.put(Car.P_V_ABS2, 0, new byte[]{1, (byte) 0x45, 0x01, 1, (byte) 0x90, 0x01});
        CarPropertyManager.put(Car.P_V_ABS1, 0, new byte[]{1, (byte) 0x40, 0x01, 1, (byte) 0x90, 0x01});
        waitFor(() -> car.wheelKmh[3] < 25, 5000);
        for (double v : car.wheelSpin()) assertEquals(0, v, 0);
        assertEquals(50, car.coupling, 0.01);
        // the right rear runs faster: turning left, so the push is to the left (negative)
        waitFor(() -> car.gLat < -0.05, 5000);
        assertTrue(car.gFromWheels());
    }

    @Test public void startCardThenDriveIsLogged() throws Exception {
        MainActivity a = start(LOG);
        Car car = carOf(a);
        waitFor(() -> car.engineOnAt > 0, 5000);
        StartCard sc = startCard(a);
        pump(600);
        assertEquals("shows after the start", View.VISIBLE, sc.getVisibility());
        String all = "";
        for (Object[] l : sc.lines()) all += l[0] + "=" + l[1] + "; ";
        assertTrue(all, all.contains("Outside=-7 °C"));
        assertTrue(all, all.contains("Tyres=2.4 20° · 1.6 20° · 2.4 20° · 2.4 20°"));
        render(a, "live-startcard.png");
        // a tap closes it
        long t = android.os.SystemClock.uptimeMillis();
        sc.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 900, 300, 0));
        sc.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, 900, 300, 0));
        pump(300);
        assertEquals(View.GONE, sc.getVisibility());

        // drive for a few seconds at 72 km/h (20 m/s)
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (72 / Car.CAN_STEP_KMH));
        pump(6000);
        Logbook lb = Logbook.get(a);
        List<Logbook.Drive> ds = lb.drivesNewestFirst();
        assertEquals(1, ds.size());
        Logbook.Drive d = ds.get(0);
        assertTrue(d.open);
        assertEquals(23.5, d.price, 0.01);
        assertTrue("km " + d.km, d.km > 0.06 && d.km < 0.2);
        assertEquals(72, d.maxKmh, 0.5);
        // G-meter: steady speed is about 0 g along
        assertTrue("gLon " + car.gLon, Math.abs(car.gLon) < 0.05);
        // fake a longer drive with fuel for the summaries and chart, and an older business drive
        synchronized (lb) {
            d.km = 18.4; d.litres = 1.7;
            Logbook.Drive o = new Logbook.Drive();
            o.start = System.currentTimeMillis() - 2 * DAY; o.end = o.start + 40 * 60000; o.km = 32; o.litres = 3.1; o.price = 23.5; o.business = true;
            lb.drives.add(0, o);
        }
        LogPage lp = (LogPage) pagesOf(a).get(LOG);
        a.runOnUiThread(lp::refresh);
        pump(300);
        render(a, "live-log.png");
        File csv = lb.export();
        String text = new String(Files.readAllBytes(csv.toPath()), "UTF-8");
        assertTrue(text, text.startsWith("date,start,end,minutes,km,litres,price_per_litre,cost,purpose"));
        assertTrue(text, text.contains(",32.0,3.10,23.50,72.85,business,"));
        Logbook.Sum s = lb.since(0);
        assertEquals(2, s.drives);
        assertEquals((3.1 + 1.7) * 23.5, s.cost, 0.01);
    }

    @Test public void offRoadTab() throws Exception {
        MainActivity a = start(OFFROAD);
        Car car = carOf(a);
        waitFor(() -> !Double.isNaN(car.tyreBar[3]), 6000);
        car.prefs.edit().putInt("air.preset", 1).commit();   // Gravel 1.6
        waitFor(() -> car.engineOnAt > 0, 5000);
        startCard(a).dismiss();
        render(a, "live-offroad.png");
        // tilt alarm: level known, 32 degrees nose up, limit 30
        car.prefs.edit().putFloat("zero.x", 0f).putFloat("zero.y", 0f).putFloat("zero.z", 1f).commit();
        car.tiltSensor = true;
        car.pitch = 27; car.roll = 3;
        waitFor(() -> car.tiltAlarm == 1, 3000);
        car.pitch = 32;
        waitFor(() -> car.tiltAlarm == 2, 3000);
        assertTrue(car.tiltAlarmText, car.tiltAlarmText.startsWith("PITCH 32° nose up"));
        render(a, "live-tilt-alarm.png");
        car.pitch = 5;
        waitFor(() -> car.tiltAlarm == 0, 3000);
    }

    @Test public void gMeterOnPerf() throws Exception {
        MainActivity a = start(PERF);
        Car car = carOf(a);
        pump(1500);
        startCard(a).dismiss();
        CarPropertyManager.put(Car.P_SPEED, 0, (float) (36 / Car.CAN_STEP_KMH));   // 0 to 36 km/h (10 m/s) in about a second: about 1 g
        waitFor(() -> car.gPeak[1] > 0.3, 4000);
        assertTrue("accel peak " + car.gPeak[1], car.gPeak[1] < 1.6);
        render(a, "live-perf-g.png");
    }

    // ------------------------------------------------------------------ helpers
    interface Cond { boolean ok() throws Exception; }
    private static void waitFor(Cond c, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!c.ok()) { if (System.currentTimeMillis() > end) fail("timed out"); pump(100); }
    }

    private static void render(MainActivity a, String name) throws Exception {
        pump(300);
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        Bitmap bm = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, bm);
        new File(OUT).mkdirs();
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, name))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
    }

    /** The gauge asks about a fill-up only when the driver hasn't put it in already (driver, 2026-12-26). */
    @Test public void fillUpAskedOnlyOnce() throws Exception {
        MainActivity a = start(0);
        Car car = carOf(a);
        car.stop(); pump(500);
        Logbook b = Logbook.get(a);
        long t = System.currentTimeMillis();
        car.bornAt = t - 600000;
        gauge(b, car, t += 2000, 10); gauge(b, car, t += 2000, 25);
        assertNotNull("nothing put in: ask", b.seen);
        b.addRefuel(t, 15, 23.5);
        assertNull("put in after the gauge saw it: nothing to ask", b.seen);
        // the other way round: put in at the pump first, the gauge follows
        b = Logbook.fresh(RuntimeEnvironment.getApplication(), Files.createTempDirectory("lb").toFile());
        gauge(b, car, t += 2000, 10);
        b.addRefuel(t, 15, 23.5);
        gauge(b, car, t += 5 * 60000L, 25);
        assertNull("put in before the gauge saw it", b.seen);
        // another one hours later still asks
        gauge(b, car, t += 3 * 3600000L, 12); gauge(b, car, t += 2000, 30);
        assertNotNull("a new fill-up", b.seen);
        // and the flashing stops when it's put in by hand meanwhile
        DashView dash = (DashView) get(a, "dash");
        Field f = MainActivity.class.getDeclaredField("pendingRefuel"); f.setAccessible(true);
        f.set(a, b.seen); dash.flashSection = DashView.sectionIndex("Trips");
        b.addRefuel(b.seen.at, 18, 23.5);
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("checkNewRefuel"); m.setAccessible(true);
        car.speedKmh = 0; m.invoke(a);
        assertEquals(-1, dash.flashSection); assertNull(f.get(a));
    }
    /** A felt jolt is asked about on Home, speed bump or pothole, never saved by itself (driver, 2026-12-26). */
    @Test public void potholeAskedOnHome() throws Exception {
        java.lang.reflect.Field one = RoadWatch.class.getDeclaredField("instance"); one.setAccessible(true); one.set(null, null);   // not an earlier test's, whose folder is gone
        MainActivity a = start(Car.TAB_HOME);
        Car car = carOf(a);
        car.stop(); pump(13000);   // the start card closes by itself
        car.prefs.edit().putBoolean(HomePage.K_MAP_ON, false).commit();
        RoadWatch rw = RoadWatch.get(a);
        rw.clearPotholes();
        java.lang.reflect.Method note = RoadWatch.class.getDeclaredMethod("notePothole", Car.class, long.class, double.class); note.setAccessible(true);
        HomePage home = (HomePage) ((List<?>) get(a, "pages")).get(Car.TAB_HOME);
        long now = System.currentTimeMillis();
        car.lat = -33.9; car.lon = 18.5; car.headingDeg = 90;
        note.invoke(rw, car, now, 6.0);
        assertEquals("not saved by itself", 0, rw.potholes.size());
        assertNotNull(rw.asking(now));
        shoot(a, "home-ask.png");
        assertTrue(home.tap(612 + 640 - 32 - 100, 350 + 262 - 134 + 80));   // Pothole
        assertNull(rw.asking(now)); assertEquals(1, rw.potholes.size()); assertEquals(1, rw.potholes.get(0).hits); assertFalse(rw.potholes.get(0).bump);
        note.invoke(rw, car, now, 6.0);
        assertNull("a saved one only counts the hit", rw.asking(now)); assertEquals(2, rw.potholes.get(0).hits);
        car.lon = 18.6; now = System.currentTimeMillis();
        note.invoke(rw, car, now, 6.0);
        shoot(a, null);
        assertTrue(home.tap(612 + 32 + 100, 350 + 262 - 134 + 80));   // Speed bump
        assertEquals(2, rw.potholes.size()); assertTrue(rw.potholes.get(1).bump);
        car.lon = 18.7;
        note.invoke(rw, car, now, 6.0);
        assertNotNull(rw.asking(now + 19000));
        assertNull("20 s without an answer: gone", rw.asking(now + 20000)); assertEquals(2, rw.potholes.size());
        note.invoke(rw, car, now + 60000, 6.0);
        assertNotNull("asked again the next time", rw.asking(now + 60000));
        // both kept over a restart, with what they are
        java.lang.reflect.Constructor<RoadWatch> mk = RoadWatch.class.getDeclaredConstructor(android.content.Context.class); mk.setAccessible(true);
        RoadWatch again = mk.newInstance(RuntimeEnvironment.getApplication());
        assertEquals(2, again.potholes.size()); assertFalse(again.potholes.get(0).bump); assertTrue(again.potholes.get(1).bump);
        rw.clearPotholes();
        // the countdown to close the windows, with its time and a tap to stop it; an automation's result
        car.controls.autoCloseRoof("Hot day: sunroof closed");
        Auto.leaveAt = System.currentTimeMillis() + 3000;
        List<Alerts.Item> l = Alerts.now(car, System.currentTimeMillis());
        assertEquals("Closing windows and sunroof", l.get(0).text); assertEquals(Auto.leaveAt, l.get(0).until);
        shoot(a, "home-closing.png");
        assertTrue(home.tap(700, 350 + 80));
        assertEquals("stopped", 0, Auto.leaveAt);
        assertEquals("1:20", Alerts.left(80000)); assertEquals("42 s", Alerts.left(41500));
    }
    /** A tap on the alerts card adds one by hand, a little back along the road, and it stays saved (driver, 2026-12-26). */
    @Test public void addPotholeByHand() throws Exception {
        java.lang.reflect.Field one = RoadWatch.class.getDeclaredField("instance"); one.setAccessible(true); one.set(null, null);
        MainActivity a = start(Car.TAB_HOME);
        Car car = carOf(a);
        car.stop(); pump(13000);
        car.prefs.edit().putBoolean(HomePage.K_MAP_ON, false).commit();
        RoadWatch rw = RoadWatch.get(a);
        rw.clearPotholes();
        HomePage home = (HomePage) ((List<?>) get(a, "pages")).get(Car.TAB_HOME);
        float cx = 612 + 320, top = 350 + 25;
        car.lat = car.lon = Double.NaN;
        shoot(a, "home-quiet.png");
        assertTrue(home.tap(cx, top));
        assertNull("no GPS: nothing to add", rw.asking(System.currentTimeMillis()));
        shoot(a, "home-cant.png");
        car.lat = -33.9; car.lon = 18.5; car.headingDeg = 90; car.speedKmh = 60; car.gpsFix = true; car.fixAt = car.lastFixMs = System.currentTimeMillis();
        assertTrue(home.tap(cx, top));
        RoadWatch.Pothole q = rw.asking(System.currentTimeMillis());
        assertNotNull(q);
        assertEquals("3 s back at 60 km/h", 50, TrackRecorder.metres(car.lat, car.lon, q.lat, q.lon), 1); assertTrue(q.lon < car.lon);
        shoot(a, "home-add.png");
        assertTrue(home.tap(cx, top));   // never mind
        assertNull(rw.asking(System.currentTimeMillis())); assertEquals(0, rw.potholes.size());
        shoot(a, null);
        car.fixAt = car.lastFixMs = System.currentTimeMillis();
        assertTrue(home.tap(cx, top));
        shoot(a, null);
        assertTrue(home.tap(612 + 640 - 32 - 100, 350 + 262 - 134 + 80));   // Pothole
        assertEquals(1, rw.potholes.size()); q = rw.potholes.get(0); assertTrue(q.own); assertFalse(q.bump); assertEquals(0, q.hits);
        car.fixAt = car.lastFixMs = System.currentTimeMillis();
        assertEquals("This one is already saved", rw.addHere(car, System.currentTimeMillis()));
        // dodged every time: still saved
        java.lang.reflect.Method up = RoadWatch.class.getDeclaredMethod("updateAlert", Car.class, long.class, boolean.class); up.setAccessible(true);
        car.beltsOff = 0; car.brakeC = Double.NaN; rw.lastPeak = 0.1;
        double at = q.lon;
        for (int i = 0; i < 5; i++) for (double off : new double[]{-0.002, 0, 0.0005}) { car.lon = at + off; up.invoke(rw, car, System.currentTimeMillis(), true); }
        assertEquals(1, rw.potholes.size()); assertEquals(0, q.misses);
        java.lang.reflect.Constructor<RoadWatch> mk = RoadWatch.class.getDeclaredConstructor(android.content.Context.class); mk.setAccessible(true);
        assertTrue("kept over a restart", mk.newInstance(RuntimeEnvironment.getApplication()).potholes.get(0).own);
        rw.clearPotholes();
    }

    /** A speed bump warns only above 30 km/h; a pothole at any speed it always did (driver, 2026-12-26). */
    @Test public void speedBumpOnlyAbove30() throws Exception {
        java.lang.reflect.Field one = RoadWatch.class.getDeclaredField("instance"); one.setAccessible(true); one.set(null, null);
        MainActivity a = start(Car.TAB_HOME);
        Car car = carOf(a);
        car.stop(); pump(500);
        RoadWatch rw = RoadWatch.get(a);
        rw.clearPotholes();
        car.beltsOff = 0; car.brakeC = Double.NaN;
        java.lang.reflect.Method up = RoadWatch.class.getDeclaredMethod("updateAlert", Car.class, long.class, boolean.class); up.setAccessible(true);
        car.lat = -33.9; car.lon = 18.5; car.headingDeg = 90;
        RoadWatch.Pothole q = new RoadWatch.Pothole(); q.lat = -33.9; q.lon = 18.502; q.heading = 90; q.hits = 1; q.bump = true; rw.restore(q);
        long now = System.currentTimeMillis();
        car.speedKmh = 30; up.invoke(rw, car, now, true);
        assertNull(rw.alert); assertNull(rw.ahead);
        car.speedKmh = 31; up.invoke(rw, car, now, true);
        assertTrue(rw.alert, rw.alert.startsWith("Speed bump ahead")); assertSame(q, rw.ahead);
        assertEquals("Speed bump ahead", Alerts.now(car, now).get(0).text);
        car.speedKmh = 28; up.invoke(rw, car, now, true);
        assertNull("slowed down: gone", rw.alert);
        q.bump = false; up.invoke(rw, car, now, true);
        assertTrue(rw.alert, rw.alert.startsWith("Pothole ahead"));
        // speed bumps taken slowly, without a jolt, stay saved
        q.bump = true;
        for (int i = 0; i < 5; i++) {
            car.lon = 18.5; car.speedKmh = 40; up.invoke(rw, car, now, true);
            car.speedKmh = 20; rw.lastPeak = 0.1;
            car.lon = 18.502; up.invoke(rw, car, now, true);
            car.lon = 18.5025; up.invoke(rw, car, now, true);
        }
        assertEquals(1, rw.potholes.size()); assertEquals(0, q.misses);
        rw.clearPotholes();
    }

    /** The pothole list: remove one, undo it, and tap one on the map to remove it (driver, 2026-12-26). */
    @Test public void potholeListRemovesOne() throws Exception {
        java.lang.reflect.Field one = RoadWatch.class.getDeclaredField("instance"); one.setAccessible(true); one.set(null, null);
        MainActivity a = start(15);
        Car car = carOf(a);
        car.stop(); pump(13000);
        RoadWatch rw = RoadWatch.get(a);
        rw.clearPotholes();
        car.lat = -33.9; car.lon = 18.5;
        for (int i = 0; i < 7; i++) {   // the nearest is the last one saved
            RoadWatch.Pothole q = new RoadWatch.Pothole(); q.lat = -33.9; q.lon = 18.5 + 0.01 * (7 - i); q.hits = 7 - i; q.at = 1000L * i; rw.restore(q);
        }
        RoadPage page = (RoadPage) ((List<?>) get(a, "pages")).get(15);
        page.onShow();
        shoot(a, "road-list.png");
        float bx = 656 + 1224 - 24 - 80, by = 80 + 98 + 6 + 29;
        assertTrue(page.tap(bx, by));   // the first row: the nearest, hit once
        assertEquals(6, rw.potholes.size());
        for (RoadWatch.Pothole q : rw.potholes) assertTrue(q.hits > 1);
        shoot(a, "road-undo.png");
        assertTrue(page.tap(656 + 270 + 75, 80 + 532 - 72 + 29));   // Undo
        assertEquals(7, rw.potholes.size());
        shoot(a, null);
        assertTrue(page.tap(bx, 80 + 532 - 72 + 29));   // Next
        shoot(a, null);
        assertTrue(page.tap(bx, by));   // the sixth
        assertEquals(6, rw.potholes.size());
        for (RoadWatch.Pothole q : rw.potholes) assertTrue(q.hits != 6);

        // on the map: a pretend map, 1000 px to a hundredth of a degree
        HomePage home = (HomePage) ((List<?>) get(a, "pages")).get(Car.TAB_HOME);
        MapHost map = (MapHost) java.lang.reflect.Proxy.newProxyInstance(MapHost.class.getClassLoader(), new Class<?>[]{MapHost.class}, (p, m, v) -> {
            switch (m.getName()) {
                case "ready": return true;
                case "problem": case "roadAt": return "";
                case "heightPx": case "widthPx": return 458;
                case "bearing": return 0.0;
                case "toView": return new float[]{(float) (((Double) v[1] - 18.5) * 20000), 230};
                default: return null;
            }
        });
        MapHost.CURRENT[0] = map;
        try {
            car.prefs.edit().putBoolean(HomePage.K_MAP_ON, true).commit();
            android.graphics.Canvas cv = new android.graphics.Canvas(Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888));
            Draw dr = (Draw) get(get(a, "dash"), "d");
            home.draw(cv, dr, car);
            float mx = 32 + 16, my = 80 + 58;
            assertTrue(home.tap(mx + 200 + 10, my + 230));   // the one at 18.51
            assertEquals("a tap only picks it", 6, rw.potholes.size());
            home.draw(cv, dr, car);
            float px = mx + 88, pw = Math.min(520, 528 - 100), py = my + 458 - 168;
            assertTrue(home.tap(px + pw - 8 - 110 - 12 - 70, py + 37));   // Remove
            assertEquals(5, rw.potholes.size());
            for (RoadWatch.Pothole q : rw.potholes) assertTrue(q.hits != 1);
        } finally { MapHost.CURRENT[0] = null; rw.clearPotholes(); }
    }

    private static void shoot(MainActivity a, String name) throws Exception {
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        ShadowLooper.idleMainLooper();
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, b);
        File dir = new File(System.getProperty("out.dir", "/tmp/work/renders")); dir.mkdirs();
        if (name != null) try (FileOutputStream fo = new FileOutputStream(new File(dir, name))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
    }
    private static void gauge(Logbook b, Car car, long now, double litres) { car.speedKmh = 0; car.fuelL = car.fuelLSmooth = litres; b.step(car, now); }
    private static Object get(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }

    private static Car carOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("car"); f.setAccessible(true); return (Car) f.get(a);
    }
    private static StartCard startCard(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("startCard"); f.setAccessible(true); return (StartCard) f.get(a);
    }
    @SuppressWarnings("unchecked")
    private static List<Page> pagesOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("pages"); f.setAccessible(true); return (List<Page>) f.get(a);
    }
    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }
}
