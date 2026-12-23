package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Intent;
import aptiv.multidisplay.AptivMultiDisplayManager;
import aptiv.support.car.AptivCarHvacFunction;
import aptiv.support.car.AptivCarSettingFunction;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;
import java.lang.reflect.Field;
import static org.junit.Assert.*;

/** Arrows on the cluster, tailgate, seat belts, the tank's sensors. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ClusterTest {
    private ActivityController<MainActivity> ac;

    @Before public void carOn() {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear(); AptivCarSettingFunction.STATES.clear(); AptivCarSettingFunction.SENT.clear();
        AptivCarSettingFunction.dead = false; AptivCarSettingFunction.gateOpens = 1;
        AptivCarSettingFunction.GEAR = 0;   // P
        AptivCarHvacFunction.VALUES.clear(); AptivCarHvacFunction.SENT.clear();
        AptivMultiDisplayManager.SENT.clear();
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        Auto.reset(); Guide.stop();
    }
    @After public void carOff() throws Exception {
        if (ac != null) { ac.pause().stop().destroy(); ac = null; }
        pump(300);
        AptivCarSettingFunction.GEAR = null; android.car.Car.available = false; Auto.reset(); ClusterGuide.back = false;
    }

    private Car start(String... on) throws Exception {
        android.content.SharedPreferences.Editor e = RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0).edit().clear()
                .putBoolean("demo", false).putBoolean("controls.on", true).putInt(Auto.K_DEFAULTS, 1);
        for (String k : on) e.putBoolean(k, true);
        e.commit();
        ac = Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", false).putExtra("tab", 7)).setup();
        Field f = MainActivity.class.getDeclaredField("car"); f.setAccessible(true);
        Car c = (Car) f.get(ac.get());
        waitFor(() -> !Double.isNaN(c.speedKmh) && "P".equals(c.gearLabel()));
        return c;
    }
    /** GWM's other designs: chosen, put back after a restart, and the car's own when the cluster says no (2026-12-23). */
    @Test public void clusterDesigns() throws Exception {
        aptiv.thememanager.AptivThemeManager.current = 2;
        Controls.answerMs = 1500; Controls.holdMs = 1500;
        try {
            Car c = start();
            waitFor(() -> c.themes.current() == 2);
            String own = "54 theme 2,2,com.gwmv3.theme0201", dials = "54 theme 4,4,com.gwmv3.theme0401";
            java.util.List<String> sent = AptivMultiDisplayManager.SENT;
            android.content.ContentResolver cr = RuntimeEnvironment.getApplication().getContentResolver();
            android.provider.Settings.System.putString(cr, Controls.THEME_PACK, "com.gwmv3.theme0201");
            android.content.pm.PackageInfo pi = new android.content.pm.PackageInfo(); pi.packageName = "com.gwmv3.theme0401";
            ((org.robolectric.shadows.ShadowPackageManager) org.robolectric.shadow.api.Shadow.extract(RuntimeEnvironment.getApplication().getPackageManager())).installPackage(pi);
            sent.clear(); c.controls.clusterTheme(4);
            waitFor(() -> c.controls.last.contains("on the cluster and the centre screen"));
            assertEquals("com.gwmv3.theme0401", android.provider.Settings.System.getString(cr, Controls.THEME_PACK));
            // the car's service put its own pack back: ours again, without asking the cluster
            android.provider.Settings.System.putString(cr, Controls.THEME_PACK, "com.gwmv3.theme0201"); pump(3500);
            assertEquals("com.gwmv3.theme0401", android.provider.Settings.System.getString(cr, Controls.THEME_PACK));
            assertEquals(4, Controls.clusterTheme(c.prefs));
            pump(4000);
            assertEquals("once is enough", "[" + dials + "]", sent.toString());
            // the head unit restarted: the cluster's answer is empty again, the choice goes out once more
            sent.clear(); CarPropertyManager.put(Car.P_V_CLUSTER_THEME, 0, new byte[5]);
            waitFor(() -> sent.size() == 1); pump(3000);
            assertEquals("[" + dials + "]", sent.toString());
            // moving: not then, but at the next standstill
            CarPropertyManager.put(Car.P_SPEED, 0, 1000f); pump(2500);
            sent.clear(); CarPropertyManager.put(Car.P_V_CLUSTER_THEME, 0, new byte[5]);
            c.controls.clusterTheme(3); pump(4000);
            assertEquals("[]", sent.toString());
            CarPropertyManager.put(Car.P_SPEED, 0, 0f);
            waitFor(() -> sent.size() == 1); assertEquals(dials, sent.get(0));
            waitFor(() -> c.clusterThemeShown() == 4);
            // refused, and no answer: the car's own again, and the choice isn't kept
            for (Integer a : new Integer[]{1, null}) {
                AptivMultiDisplayManager.answer = a; sent.clear();
                c.controls.last = ""; pump(300); c.controls.clusterTheme(8);
                waitFor(() -> sent.size() == 2);
                assertEquals(own, sent.get(1));
                assertEquals(0, Controls.clusterTheme(c.prefs));
                pump(2500);
            }
            // no answer to a kept one: a few tries, then left alone
            sent.clear(); c.prefs.edit().putInt(Controls.K_CLUSTER, 4).commit();
            pump(16000);
            assertTrue("" + sent.size(), sent.size() >= 1 && sent.size() <= Controls.HOLD_TRIES);
            sent.clear(); c.controls.clusterTheme(11); pump(300);
            assertEquals("[]", sent.toString());
        } finally { aptiv.thememanager.AptivThemeManager.current = 0; Controls.answerMs = 8000; Controls.holdMs = 15000; AptivMultiDisplayManager.answer = 0; }
    }

    /** The race test: six unnamed numbers, one at a time, Normal after each; only in P with the engine running (2026-12-23). */
    @Test public void raceTest() throws Exception {
        java.util.List<String> sent = AptivCarSettingFunction.SENT;
        java.util.Map<Integer, Integer> car = new java.util.concurrent.ConcurrentHashMap<>();
        try {
            // both there from the start: a signal the car didn't have is only asked again after a while
            CarPropertyManager.put(Car.P_V_ENGINE_STATE, 0, new byte[]{2, 0, 0, 0});
            CarPropertyManager.put(Car.P_V_DRIVE_STATE, 0, new byte[]{0, 0, 0});
            CarPropertyManager.put(Car.P_V_TELLTALE, 0, new byte[4]);
            Car c = start(); Controls k = c.controls;
            k.raceWatchMs = 500; k.raceBackMs = 1600;
            AptivCarSettingFunction.raw = car;
            // engine off: nothing goes out
            waitFor(() -> !Boolean.TRUE.equals(c.engineStarted));
            sent.clear(); k.raceTest(); assertTrue(k.last, k.last.contains("start the engine")); assertEquals("[]", sent.toString());
            CarPropertyManager.put(Car.P_V_ENGINE_STATE, 0, new byte[]{2, 0, 0, 1});
            waitFor(() -> Boolean.TRUE.equals(c.engineStarted));
            // a car that ignores them all
            k.raceTest(); waitFor(() -> !k.raceBusy);
            StringBuilder want = new StringBuilder("setting 57=0");
            for (int n : new int[]{5, 6, 7, 8, 12, 14}) want.append(", raw ").append(0x21703811).append('=').append(n).append(", setting 57=0");
            assertEquals("[" + want + "]", sent.toString());
            String r = c.prefs.getString(Controls.K_RACE, "");
            assertTrue(r, r.startsWith("No Race mode found") && r.contains("5: ignored") && r.contains("14: ignored"));
            // one that knows number 7 as mode 9, and has 6 as another name for Eco
            car.put(7, 9); car.put(6, 6); car.put(14, 14);
            k.raceTest(); waitFor(() -> !k.raceBusy);
            r = c.prefs.getString(Controls.K_RACE, "");
            assertTrue(r, r.startsWith("The car took a mode it doesn't list") && r.contains("7: NEW, the car went to SPORT PLUS") && r.contains("6: the car went to ECO") && r.contains("14: the car reported a drive mode fault"));
            // a warning light: Normal, and no more numbers
            car.clear(); sent.clear(); k.raceWatchMs = 4000; k.raceTest();
            waitFor(() -> sent.size() == 2);
            CarPropertyManager.put(Car.P_V_TELLTALE, 0, new byte[]{8, 0, 0, 0});   // check engine
            waitFor(() -> !k.raceBusy);
            assertEquals("[setting 57=0, raw " + 0x21703811 + "=5, setting 57=0]", sent.toString());
            assertTrue(k.last, k.last.contains("a warning light came on at number 5, Normal is back"));
            CarPropertyManager.put(Car.P_V_TELLTALE, 0, new byte[4]);
            // out of P, and a mode picked by hand: the same
            for (int way = 0; way < 2; way++) {
                sent.clear(); k.raceTest(); waitFor(() -> sent.size() == 2);
                if (way == 0) AptivCarSettingFunction.GEAR = 1; else k.setting("Drive mode SPORT", Car.F_DRIVE_MODE, 1);
                waitFor(() -> !k.raceBusy);
                assertEquals("[setting 57=0, raw " + 0x21703811 + "=5, setting 57=0]", sent.toString());
                assertTrue(k.last, k.last.contains("Not finished"));
                AptivCarSettingFunction.GEAR = 0; waitFor(() -> "P".equals(c.gearLabel()));
            }
            // Normal doesn't come back: said so, and no more numbers
            k.raceWatchMs = 1500; sent.clear(); k.raceTest(); waitFor(() -> sent.size() == 2); car.put(-1, 9);
            waitFor(() -> !k.raceBusy);
            assertTrue(k.last, k.last.contains("Switch the car off and on"));
            assertEquals(1, sent.stream().filter(s -> s.startsWith("raw")).count());
            assertEquals("not on the list", c.aptiv.sendDriveCommand(4));
        } finally { AptivCarSettingFunction.raw = null; }
    }

    private static void pump(long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(20); }   // delayed tasks need the clock moved on
    }
    interface Check { boolean ok() throws Exception; }
    private static void waitFor(Check c) throws Exception {
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end && !c.ok()) pump(50);
        assertTrue("timed out; cluster " + AptivMultiDisplayManager.SENT + ", settings " + AptivCarSettingFunction.SENT, c.ok());
    }
    @Test public void arrowDirections() {
        assertEquals(3, ClusterBridge.arrowFor(5)); assertEquals(3, ClusterBridge.arrowFor(-355));
        assertEquals(2, ClusterBridge.arrowFor(40)); assertEquals(1, ClusterBridge.arrowFor(-40));
        assertEquals(2, ClusterBridge.arrowFor(140)); assertEquals(1, ClusterBridge.arrowFor(270));
        assertEquals(4, ClusterBridge.arrowFor(178)); assertEquals(4, ClusterBridge.arrowFor(-170));
    }

    @Test public void parkedTests() throws Exception {
        Car c = start();
        c.controls.clusterTest(0);
        waitFor(() -> AptivMultiDisplayManager.SENT.size() == 2);
        assertEquals("[64 status 1,1, 65 arrow 1,1,Track,200 unit 2]", AptivMultiDisplayManager.SENT.toString());
        waitFor(() -> AptivMultiDisplayManager.SENT.size() == 3);   // sent again, for the HUD
        assertEquals("65 arrow 1,1,Track,200 unit 2", AptivMultiDisplayManager.SENT.get(2));
        waitFor(() -> AptivMultiDisplayManager.SENT.contains("64 status 1,0"));   // clears itself
        AptivMultiDisplayManager.SENT.clear();
        c.controls.clusterTest(3);
        waitFor(() -> AptivMultiDisplayManager.SENT.contains("65 arrow 1,4,Turn,200 unit 2"));
        c.controls.clusterTest(5);
        waitFor(() -> AptivMultiDisplayManager.SENT.contains("65 arrow 1,0,Pothole,200 unit 2"));
        c.controls.clusterTest(Controls.CLUSTER_TESTS.length - 1);
        waitFor(() -> c.controls.last.contains("cleared"));
        int k = AptivMultiDisplayManager.SENT.size();
        assertEquals("64 status 1,0", AptivMultiDisplayManager.SENT.get(k - 1));
        pump(2500);
        assertEquals("nothing after Clear", k, AptivMultiDisplayManager.SENT.size());
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);
        waitFor(() -> c.speedKmh > 10);
        int n = AptivMultiDisplayManager.SENT.size();
        c.controls.clusterTest(1); pump(800);
        assertEquals(n, AptivMultiDisplayManager.SENT.size());
        assertTrue(c.controls.last, c.controls.last.contains("only while parked"));
    }

    @Test public void nothingUntilSwitchedOn() throws Exception {
        Car c = start();
        pump(3000);
        assertTrue(AptivMultiDisplayManager.SENT.toString(), AptivMultiDisplayManager.SENT.isEmpty());
    }

    /** The app's own loop does the sending (a second guide here once raced it: both said "navigating"). */
    @Test public void theWayBack() throws Exception {
        java.util.List<String> sent = AptivMultiDisplayManager.SENT;
        Car c = start();
        RoadWatch rw = RoadWatch.get(c.context());
        c.lat = -25.0; c.lon = 28.0; c.fixAt = System.currentTimeMillis() + 60000; c.headingDeg = 0;
        rw.tarLat = -25.0; rw.tarLon = 27.99;   // about 1 km due west: a left turn
        ClusterGuide.back = true;
        c.prefs.edit().putBoolean(ClusterGuide.K_ARROWS, true).commit();
        waitFor(() -> sent.size() >= 2);
        assertEquals("64 status 1,1", sent.get(0));
        assertTrue(sent.toString(), sent.get(1).startsWith("65 arrow 1,1,Tar,1.0 unit 0"));
        pump(3500);
        assertEquals("directions switched on once: " + sent, 1, java.util.Collections.frequency(sent, "64 status 1,1"));
        // there: arrived once, then off
        rw.tarLon = 28.0001;
        waitFor(() -> sent.get(sent.size() - 1).equals("64 status 1,0"));
        assertTrue(sent.toString(), sent.get(sent.size() - 2).startsWith("65 arrow 1,12,Tar"));
        assertFalse(ClusterGuide.back);
        rw.tarLat = rw.tarLon = Double.NaN;
    }

    /** The way out along the track being recorded, sent while the page is up and after leaving it; nothing needs the switch. */
    @Test public void wayOutOnTheHud() throws Exception {
        java.util.List<String> sent = AptivMultiDisplayManager.SENT;
        Car c = start();
        TrackRecorder tr = TrackRecorder.get(c.context());
        java.util.List<double[]> t = RouteTest.track();
        double[] end = t.get(t.size() - 1);
        c.lat = end[0]; c.lon = end[1]; c.fixAt = System.currentTimeMillis() + 60000; c.headingDeg = 0;
        synchronized (tr) { tr.pts.clear(); for (double[] p : t) tr.pts.add(new TrackRecorder.Pt(p[0], p[1], 1400, 0)); }
        Guide.wayOut(tr);
        waitFor(() -> sent.size() >= 2);
        assertEquals("64 status 1,1", sent.get(0));
        assertTrue(sent.toString(), sent.get(1).startsWith("65 arrow 1,2,Track,"));   // the last left, now a right
        ac.get().onTab(20); shot("guide-live.png");
        double[] home = t.get(0); c.lat = home[0]; c.lon = home[1];
        waitFor(() -> sent.get(sent.size() - 1).startsWith("65 arrow 1,12,Arrived"));
        waitFor(() -> sent.get(sent.size() - 1).equals("64 status 1,0"));
        assertFalse(Guide.on());
        synchronized (tr) { tr.pts.clear(); }
    }

    /** A saved pothole goes out as words only, and only with the switch on. */
    @Test public void potholeIsWordsOnly() throws Exception {
        java.util.List<String> sent = AptivMultiDisplayManager.SENT;
        Car c = start(ClusterGuide.K_ARROWS);
        RoadWatch rw = RoadWatch.get(c.context());
        ClusterGuide g = new ClusterGuide();
        rw.ahead = new RoadWatch.Pothole(); rw.aheadM = 180;
        g.step(c, System.currentTimeMillis());
        waitFor(() -> sent.contains("65 arrow 1,0,Pothole,180 unit 2"));
        rw.ahead = null; rw.aheadM = Double.NaN;
        g.step(c, System.currentTimeMillis());
        waitFor(() -> sent.contains("64 status 1,0"));
    }

    /** Left while the car is on, H6 Dash stays away until the next start (driver, 2026-12-22). */
    @Test public void staysAwayOnceLeft() throws Exception {
        android.content.SharedPreferences p = start().prefs;
        AutoService.openDone(p, false);
        CarPropertyManager.put(Car.P_IGN, 0, 4);
        ac.pause().stop();
        assertTrue(p.getBoolean(AutoService.K_OPEN_DONE, false));
        ac.start().resume();
    }

    @Test public void tailgateLearnsWhichWayOpens() throws Exception {
        for (int opens = 0; opens < 2; opens++) {
            AptivCarSettingFunction.gateOpens = opens; AptivCarSettingFunction.SENT.clear();
            AptivCarSettingFunction.VALUES.put(Car.F_TAILGATE, 1);   // open: closing isn't known yet
            Car c = start();
            c.controls.gateMs = 700; c.controls.stepMs = 50;
            waitFor(() -> c.tailgate != null && c.tailgate == 1);
            c.controls.tailgate(false); pump(300);
            assertTrue(c.controls.last, c.controls.last.contains("open it from here once first"));
            c.controls.tailgate(true); pump(500);
            assertTrue("only from closed: " + c.controls.last, c.controls.last.contains("isn't fully closed"));
            assertTrue(AptivCarSettingFunction.SENT.isEmpty());
            AptivCarSettingFunction.VALUES.put(Car.F_TAILGATE, 2);
            c.controls.tailgate(true);
            waitFor(() -> c.controls.last.equals("Tailgate open: car confirmed"));
            assertEquals(opens, c.prefs.getInt(Controls.K_GATE_OPEN, -1));
            assertEquals(opens == 1 ? "[setting 327=1]" : "[setting 327=1, setting 327=0]", AptivCarSettingFunction.SENT.toString());
            AptivCarSettingFunction.VALUES.put(Car.F_TAILGATE, 1); AptivCarSettingFunction.SENT.clear();
            c.controls.tailgate(false);
            waitFor(() -> c.controls.last.equals("Tailgate close: car confirmed"));
            assertEquals("[setting 327=" + (1 - opens) + "]", AptivCarSettingFunction.SENT.toString());
            // never out of P
            AptivCarSettingFunction.GEAR = 3; AptivCarSettingFunction.VALUES.put(Car.F_TAILGATE, 2); AptivCarSettingFunction.SENT.clear();
            waitFor(() -> !"P".equals(c.gearLabel()));
            c.controls.tailgate(true); pump(500);
            assertTrue(c.controls.last, c.controls.last.contains("only standing still in P"));
            assertTrue(AptivCarSettingFunction.SENT.isEmpty());
            ac.pause().stop().destroy(); ac = null; AptivCarSettingFunction.GEAR = 0;
        }
    }

    /** Pictures of the new parts with a car behind them (looked at by hand). */
    @Test public void pictures() throws Exception {
        AptivCarSettingFunction.VALUES.put(Car.F_TAILGATE, 2);
        CarPropertyManager.put(Car.P_V_FUEL, 0, new byte[]{(byte) 0xc0, (byte) 0xd8, (byte) 0xa7, 0});
        CarPropertyManager.put(Car.P_V_TANK_MAIN, 0, new byte[]{0x3c, 0x0a}); CarPropertyManager.put(Car.P_V_TANK_SECOND, 0, new byte[]{(byte) 0xc0, 0x0d});
        Car c = start(ClusterGuide.K_ARROWS);
        waitFor(() -> c.tailgate != null && c.fuelSense.secondText() != null);
        pump(13500);   // the start card goes by itself
        c.fuelFine = 11.4;
        shot("cabin-gate.png");
        RoadWatch rw = RoadWatch.get(c.context());
        ac.get().onTab(14); c.lat = -25; c.lon = 28; c.fixAt = System.currentTimeMillis(); rw.tarLat = -25; rw.tarLon = 27.99; ClusterGuide.back = true;
        shot("trail-guide.png");
        rw.tarLat = rw.tarLon = Double.NaN;
        ac.get().onTab(13); c.fuelFine = 11.4; shot("fuel-sense.png");
        ac.get().onTab(20); shot("cluster-live.png");   // drawn, so the buttons have their places
        c.controls.clusterTest(5);
        pump(500); shot("cluster-live.png");
    }
    private void shot(String name) throws Exception {
        pump(400);
        android.view.View root = ac.get().getWindow().getDecorView();
        root.measure(android.view.View.MeasureSpec.makeMeasureSpec(CarScreen.W, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(720, android.view.View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(1920, 720, android.graphics.Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, b);
        new java.io.File(RenderTest.OUT).mkdirs();
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(RenderTest.OUT, name))) { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); }
    }

    @Test public void seatBelts() throws Exception {
        assertEquals(Integer.valueOf(1), Car.beltsOff(new byte[]{1, 0, 0, 0, 0}));
        assertEquals(Integer.valueOf(2), Car.beltsOff(new byte[]{0, 1, 0, 0, 0}));
        assertEquals(Integer.valueOf(3), Car.beltsOff(new byte[]{1, 1, 0, 0, 0}));
        assertNull(Car.beltsOff(null)); assertNull(Car.beltsOff(new byte[]{(byte) 0xff, 0}));
        CarPropertyManager.put(Car.P_V_BELTS, 0, new byte[]{1, 0, 0, 0, 0});
        Car c = start();
        RoadWatch rw = RoadWatch.get(c.context());
        pump(6500);
        assertNull("parked: nothing", rw.alert);
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);
        waitFor(() -> rw.alert != null);
        assertEquals("Seat belt: driver not fastened", rw.alert);
        rw.alertTapped(c); pump(7000);
        assertNull("hidden by the tap", rw.alert);
        CarPropertyManager.put(Car.P_V_BELTS, 0, new byte[]{0, 1, 0, 0, 0});
        waitFor(() -> "Seat belt: passenger not fastened".equals(rw.alert));
        CarPropertyManager.put(Car.P_V_BELTS, 0, new byte[]{0, 0, 0, 0, 0});
        waitFor(() -> rw.alert == null);
    }

    @Test public void tankSensors() {
        assertEquals(2620, FuelSense.raw(new byte[]{0x3c, 0x0a}), 0);
        assertTrue(Double.isNaN(FuelSense.raw(null))); assertTrue(Double.isNaN(FuelSense.raw(new byte[]{0, 0})));
        FuelSense f = new FuelSense();
        double[] from = {2620, 3520};
        // 17, 15, 14, 12 L as recorded (about 176 counts a litre), with slosh while pulling away left out
        for (double l : new double[]{17, 15, 14, 12}) for (int i = 0; i < 12; i++) f.add(1740 + (17 - l) * 176, 3520, l, true);
        f.add(900, 3520, 12, false);
        for (int i = 0; i < 11; i++) f.add(2708, 3520, 12, true);   // between 11 and 12
        double l = f.litres(12);
        assertEquals(11.5, l, 0.3);
        assertEquals("never more than a litre from the car", 13, f.litres(14), 0.01);
        f.add(2650, 3520, 12, true);
        assertFalse("the gauge jumped, the tank didn't", f.movedSince(from));
        f.add(1700, 3520, 17, true);
        assertTrue(f.movedSince(from));
        f.add(2650, 2900, 30, true);
        assertTrue("the second side filled", f.movedSince(from));
        assertTrue("can't tell: let the gauge speak", f.movedSince(null));
        assertTrue(Double.isNaN(new FuelSense().litres(12)));
    }
}
