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

/** 1.13: tilt and arrows on the cluster, tailgate, seat belts, the tank's sensors, see-through ground. */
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
        Auto.reset(); ClusterGuide.back = false;
        RuntimeEnvironment.getApplication().registerReceiver(ear, new android.content.IntentFilter(ClusterBridge.TILT_ACTION));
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
    private volatile String tilt;
    private String lastTilt() { return tilt; }
    private final android.content.BroadcastReceiver ear = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) { if (i.getIntExtra("KEY_TYPE", 0) == ClusterBridge.TILT_KEY) tilt = i.getStringExtra("EXTRA_LOCATION_INFO"); }
    };

    @Test public void arrowDirections() {
        assertEquals(14, ClusterBridge.arrowFor(5)); assertEquals(14, ClusterBridge.arrowFor(-355));
        assertEquals(3, ClusterBridge.arrowFor(40)); assertEquals(103, ClusterBridge.arrowFor(-40));
        assertEquals(4, ClusterBridge.arrowFor(90)); assertEquals(104, ClusterBridge.arrowFor(270));
        assertEquals(5, ClusterBridge.arrowFor(140)); assertEquals(6, ClusterBridge.arrowFor(178));
    }

    @Test public void parkedTests() throws Exception {
        Car c = start();
        c.controls.clusterTest(0);
        waitFor(() -> AptivMultiDisplayManager.SENT.size() == 2);
        assertEquals("[64 status 3,1, 65 arrow 3,104,H6 Dash test,200]", AptivMultiDisplayManager.SENT.toString());
        waitFor(() -> AptivMultiDisplayManager.SENT.contains("64 status 3,0"));   // clears itself
        c.controls.clusterTest(3);
        waitFor(() -> "{\"slopeValid\":true,\"slopeValue\":15.0,\"rollValue\":0.0}".equals(lastTilt()));
        c.controls.clusterTest(5);
        waitFor(() -> lastTilt().contains("\"slopeValid\":false"));
        CarPropertyManager.put(Car.P_SPEED, 0, 1000f);
        waitFor(() -> c.speedKmh > 10);
        int n = AptivMultiDisplayManager.SENT.size();
        c.controls.clusterTest(1); pump(800);
        assertEquals(n, AptivMultiDisplayManager.SENT.size());
        assertTrue(c.controls.last, c.controls.last.contains("only while parked"));
    }

    @Test public void nothingUntilSwitchedOn() throws Exception {
        Car c = start();
        c.pitch = 9; c.roll = 3; pump(3000);
        assertTrue(AptivMultiDisplayManager.SENT.toString(), AptivMultiDisplayManager.SENT.isEmpty());
        assertNull(lastTilt());
    }

    /** The app's own loop does the sending (a second guide here once raced it: both said "navigating"). */
    @Test public void tiltAndTheWayBack() throws Exception {
        java.util.List<String> sent = AptivMultiDisplayManager.SENT;
        Car c = start();
        RoadWatch rw = RoadWatch.get(c.context());
        c.pitch = 12.4; c.roll = -6; c.lat = -25.0; c.lon = 28.0; c.fixAt = System.currentTimeMillis() + 60000; c.headingDeg = 0;
        rw.tarLat = -25.0; rw.tarLon = 27.99;   // about 1 km due west: a left turn
        ClusterGuide.back = true;
        c.prefs.edit().putBoolean(ClusterGuide.K_TILT, true).putBoolean(ClusterGuide.K_ARROWS, true).commit();
        waitFor(() -> lastTilt() != null && lastTilt().contains("12.4") && lastTilt().contains("-6.0"));
        waitFor(() -> sent.size() >= 2);
        assertEquals("64 status 3,1", sent.get(0));
        assertTrue(sent.toString(), sent.get(1).startsWith("65 arrow 3,104,Tar road,10"));
        pump(3500);
        assertEquals("directions switched on once: " + sent, 1, java.util.Collections.frequency(sent, "64 status 3,1"));
        // there: arrived once, then off
        rw.tarLon = 28.0001;
        waitFor(() -> sent.get(sent.size() - 1).equals("64 status 3,0"));
        assertTrue(sent.toString(), sent.get(sent.size() - 2).startsWith("65 arrow 3,19,Tar road"));
        assertFalse(ClusterGuide.back);
        // switched off: the tilt is called not valid
        c.prefs.edit().putBoolean(ClusterGuide.K_TILT, false).commit();
        waitFor(() -> lastTilt().contains("\"slopeValid\":false"));
        rw.tarLat = rw.tarLon = Double.NaN;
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
        ac.get().onTab(20); c.controls.clusterTest(1); pump(500); shot("cluster-live.png");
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

    /** The 360 module's switches: read, switched over only when needed, and back at the end. */
    public static class Avm {
        public int ground = 0, lines = 1; public final java.util.List<String> log = new java.util.ArrayList<String>();
        public boolean getAvmWorkStatus() { return true; }
        public int getCarBottomTransparencyStatus() { return ground; }
        public int getGuidelineStatus() { return lines; }
        public boolean setCarBottomTransparencyStatus() { ground ^= 1; log.add("ground"); return true; }
        public boolean setGuidelineStatus() { lines ^= 1; log.add("lines"); return true; }
        public boolean setAvmExit() { log.add("exit"); return true; }
    }
    @Test public void cameraExtrasGoBack() throws Exception {
        Car c = start(TrailCamera.K_GROUND, TrailCamera.K_LINES);
        Field tf = MainActivity.class.getDeclaredField("trailCam"); tf.setAccessible(true);
        TrailCamera cam = (TrailCamera) tf.get(ac.get());
        Avm avm = new Avm();
        Field af = CameraBridge.class.getDeclaredField("avm"); af.setAccessible(true); af.set(cam.bridge, avm); cam.bridge.connected = true;
        Field rf = TrailCamera.class.getDeclaredField("root"); rf.setAccessible(true); rf.set(cam, new android.widget.FrameLayout(ac.get()));
        cam.extras(); cam.extras();
        assertEquals("guide lines were on already", "[ground]", avm.log.toString());
        pump(900);
        assertTrue(cam.extrasNote, cam.extrasNote.contains("ground on"));
        rf.set(cam, new android.widget.FrameLayout(ac.get()));
        Field wf = TrailCamera.class.getDeclaredField("wm"); wf.setAccessible(true); wf.set(cam, ac.get().getSystemService(android.content.Context.WINDOW_SERVICE));
        cam.close("button");
        assertEquals("[ground, ground, exit]", avm.log.toString());
        assertEquals(0, avm.ground); assertEquals(1, avm.lines);
    }
}
