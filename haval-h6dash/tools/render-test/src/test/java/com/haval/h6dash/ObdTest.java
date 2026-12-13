package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import android.content.Context;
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
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.*;

import static org.junit.Assert.*;

/** OBD backup: a fake ELM327 dongle answers like a real one; the app may only ask, never change anything. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1920dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class ObdTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    /** Answers like an ELM327 v1.5 clone on a CAN car with the engine running. */
    static final class FakeElm implements Obd.Link {
        final List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        final Map<Integer, String> pids = new HashMap<Integer, String>();
        volatile boolean carOn = true, dead, closed;
        private String pending = "";
        FakeElm() {
            pids.put(0x05, "7B");      // 83 °C
            pids.put(0x0B, "B4");      // 180 kPa
            pids.put(0x0F, "4B");      // 35 °C
            pids.put(0x42, "38 9C");   // 14.492 V
            // no 0x33 (baro) and no 0x5C (oil): many cars don't answer those
        }
        static String bits(int base, Collection<Integer> have) {
            int[] b = new int[4];
            for (int p : have) if (p > base && p <= base + 32) { int i = p - base - 1; b[i / 8] |= 1 << (7 - i % 8); }
            return String.format("%02X %02X %02X %02X", b[0], b[1], b[2], b[3]);
        }
        public void send(String cmd) throws IOException {
            if (dead) throw new IOException("link lost");
            String c = cmd.trim();
            sent.add(c);
            if (c.equals("ATZ")) pending = "\r\rELM327 v1.5";
            else if (c.equals("ATDPN")) pending = "A6";
            else if (c.startsWith("AT")) pending = "OK";
            else if (!carOn) pending = c.equals("0100") ? "SEARCHING...\rUNABLE TO CONNECT" : "NO DATA";
            else if (c.equals("0100") || c.equals("0120") || c.equals("0140")) {
                int base = Integer.parseInt(c.substring(2), 16);
                Set<Integer> have = new HashSet<Integer>(pids.keySet());
                have.add(0x20); have.add(0x40);
                pending = (c.equals("0100") ? "SEARCHING...\r" : "") + "41 " + c.substring(2) + " " + bits(base, have);
            } else if (c.startsWith("01")) {
                int pid = Integer.parseInt(c.substring(2), 16);
                pending = pids.containsKey(pid) ? "41 " + c.substring(2) + " " + pids.get(pid) : "NO DATA";
            } else pending = "?";
        }
        public String answer(long t) throws IOException { if (dead) throw new IOException("link lost"); return pending + "\r\r>"; }
        public void close() { closed = true; }
    }

    static final class FakeConnector implements Obd.Connector {
        volatile FakeElm elm = new FakeElm();
        volatile int opens;
        volatile boolean refuse;
        public Obd.Link open(String a) throws IOException {
            opens++;
            if (refuse) throw new IOException("read failed, socket might closed");
            if (elm.dead || elm.closed) { FakeElm n = new FakeElm(); n.carOn = elm.carOn; elm = n; }
            return elm;
        }
    }

    @After public void reset() { Car.obdForTests = null; android.car.Car.available = false; }

    @Test public void onlyReadCommands() {
        for (String ok : new String[]{"ATZ", "ATE0", "ATSP0", "ATDPN", "0100", "0105", "01 0C", "015C", "0142"}) assertTrue(ok, Elm.allowed(ok));
        for (String no : new String[]{"04", "0400", "03", "0300", "08", "0801", "09", "0902", "2E", "2EF190", "1003", "3101", "ATMA",
                "ATSH7E0", "ATWS", "AT PP 00 SV 01", "01051", "010", "", null, "ATZ\r0400"}) assertFalse(String.valueOf(no), Elm.allowed(no));
        assertEquals("0105", Elm.pidCmd(5));
        assertEquals("015C", Elm.pidCmd(0x5C));
    }

    @Test public void readsAnswers() {
        String a = Elm.clean("0105\rSEARCHING...\r41 05 7B \r\r>");
        assertEquals(83, Elm.decode(5, Elm.data(a, 5, 1)), 1e-9);
        // headers on, two control units: first with data wins
        assertEquals(35, Elm.decode(0x0F, Elm.data(Elm.clean("7E8 03 41 0F 4B\r7E9 03 41 0F 4C\r>"), 0x0F, 1)), 1e-9);
        assertNull(Elm.data(Elm.clean("NO DATA\r>"), 5, 1));
        assertNull(Elm.data(Elm.clean("41 05\r>"), 5, 1));
        assertNull("another pid's answer", Elm.data(Elm.clean("41 0C 1A F8\r>"), 5, 1));
        assertNull(Elm.data(Elm.clean("41 05 ZZ\r>"), 5, 1));
        assertEquals(14.492, Elm.decode(0x42, Elm.data(Elm.clean("41 42 38 9C"), 0x42, 2)), 1e-9);
        assertTrue(Double.isNaN(Elm.decode(0x42, new int[]{0x38})));
        boolean[] has = new boolean[0x61];
        Elm.supported(has, 0x00, Elm.data(Elm.clean("41 00 BE 3E B8 13"), 0, 4));
        assertTrue(has[0x01]); assertTrue(has[0x05]); assertFalse(has[0x02]); assertTrue(has[0x0B]); assertTrue(has[0x0F]); assertTrue(has[0x20]);
        // boost: gauge pressure against the air outside; Johannesburg sits near 84 kPa
        assertEquals(0.96, Elm.boostBar(180, 84), 1e-9);
        assertEquals(-0.5, Elm.boostBar(34, 84), 1e-9);
        assertEquals((180 - 101.3) / 100, Elm.boostBar(180, Double.NaN), 1e-9);
        assertTrue(Double.isNaN(Elm.boostBar(Double.NaN, 84)));
        // names
        assertTrue(ObdChooser.looksLikeObd("OBDII")); assertTrue(ObdChooser.looksLikeObd("V-LINK")); assertTrue(ObdChooser.looksLikeObd("Vgate iCar Pro"));
        assertFalse(ObdChooser.looksLikeObd("Myburgh's iPhone")); assertFalse(ObdChooser.looksLikeObd(null));
        List<String[]> o = ObdChooser.order(Arrays.asList(new String[]{"Phone", "A"}, new String[]{"OBDII", "B"}, new String[]{"Buds", "C"}));
        assertEquals("OBDII", o.get(0)[0]); assertEquals("Buds", o.get(1)[0]);
    }

    private static void waitFor(java.util.concurrent.Callable<Boolean> c, long ms) throws Exception {
        long until = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < until && !c.call()) Thread.sleep(50);
    }

    @Test public void dongleSession() throws Exception {
        final FakeConnector fc = new FakeConnector();
        final Obd obd = new Obd(fc);
        obd.use("00:1D:A5:68:98:8B");
        assertEquals(Obd.OFF, obd.state);
        obd.start();
        waitFor(() -> obd.state == Obd.LIVE && !Double.isNaN(obd.value(0x42)), 8000);
        assertEquals(Obd.LIVE, obd.state);
        assertEquals("A6", obd.protocol);
        assertEquals(83, obd.slot(0, Double.NaN), 1e-9);
        assertTrue("no oil pid on this car", Double.isNaN(obd.slot(1, Double.NaN)));
        assertEquals(35, obd.slot(2, Double.NaN), 1e-9);
        assertTrue(Double.isNaN(obd.slot(3, Double.NaN)));
        assertEquals("no baro pid: the car's own is used", (180 - 86.2) / 100, obd.slot(4, 86.2), 1e-9);
        assertEquals(14.492, obd.slot(5, Double.NaN), 1e-9);
        assertFalse("unsupported pids aren't asked for", fc.elm.sent.contains("015C"));
        // ignition off: the dongle stays, the values go
        fc.elm.carOn = false;
        waitFor(() -> obd.state == Obd.NO_CAR, 8000);
        assertEquals(Obd.NO_CAR, obd.state);
        assertTrue(Double.isNaN(obd.slot(0, Double.NaN)));
        assertTrue(obd.describe("OBDII").contains("ignition off"));
        fc.elm.carOn = true;
        waitFor(() -> obd.state == Obd.LIVE && !Double.isNaN(obd.value(5)), 12000);
        assertEquals("back when the ignition comes on", Obd.LIVE, obd.state);
        // the dongle is unplugged: it says so and tries again, then picks up
        fc.refuse = true;
        fc.elm.dead = true;
        waitFor(() -> obd.state == Obd.CANT_REACH, 6000);
        assertEquals(Obd.CANT_REACH, obd.state);
        assertTrue(Double.isNaN(obd.slot(0, Double.NaN)));
        fc.refuse = false;
        waitFor(() -> obd.state == Obd.LIVE && !Double.isNaN(obd.value(5)), 15000);
        assertEquals("connects again by itself", Obd.LIVE, obd.state);
        obd.stop();
        assertEquals(Obd.OFF, obd.state);
        int opens = fc.opens;
        Thread.sleep(600);
        assertEquals("nothing after stop", opens, fc.opens);
        // every command sent, across all of it, was a read
        List<String> all = new ArrayList<String>(fc.elm.sent);
        assertFalse(all.isEmpty());
        for (String c : all) assertTrue(c, Elm.allowed(c));
        // choosing no dongle stops it too
        obd.start();
        obd.use(null);
        assertEquals(Obd.OFF, obd.state);
    }

    private static Car carOf(MainActivity a) throws Exception {
        Field f = MainActivity.class.getDeclaredField("car");
        f.setAccessible(true);
        return (Car) f.get(a);
    }

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    private static View findText(View v, String part) {
        if (v instanceof android.widget.TextView && ((android.widget.TextView) v).getText().toString().contains(part)) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int k = 0; k < g.getChildCount(); k++) { View r = findText(g.getChildAt(k), part); if (r != null) return r; }
        }
        return null;
    }

    /** In the app: the dongle fills the gauges the car doesn't send, and the car's own values still win. */
    @Test public void fillsTheGaps() throws Exception {
        android.car.Car.available = true;
        CarPropertyManager.VALUES.clear();
        AptivCarSettingFunction.VALUES.clear();
        AptivCarHvacFunction.VALUES.clear();
        AptivCarSettingFunction.initFailures = 0;
        AptivCarSettingFunction.GEAR = null;
        AptivCarSettingFunction.STATES.clear();
        AptivCarSettingFunction.dead = false;
        CarPropertyManager.put(Car.P_SPEED, 0, 60f);
        CarPropertyManager.put(Car.P_RPM, 0, 2100f);
        CarPropertyManager.put(Car.P_GEAR_SEL, 0, 8);
        CarPropertyManager.put(Car.P_OUTSIDE, 0, 24);
        CarPropertyManager.put(Car.P_ODO, 0, 61234f);
        CarPropertyManager.put(Car.P_OIL, 0, 97f);              // the car's own oil temperature
        AptivCarSettingFunction.VALUES.put(Car.F_BARO, 842);    // 84.2 kPa
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_FRONT, 45);
        AptivCarSettingFunction.VALUES.put(Car.F_TQ_REAR, 55);

        FakeConnector fc = new FakeConnector();
        fc.elm.pids.put(0x5C, "8C");   // dongle says oil 100 °C: the car's 97 wins
        Car.obdForTests = fc;
        Context ctx = RuntimeEnvironment.getApplication();
        ctx.getSharedPreferences("h6dash", Context.MODE_PRIVATE).edit().putString("obd.addr", "00:1D:A5:68:98:8B").putString("obd.name", "OBDII").commit();
        Intent i = new Intent().putExtra("demo", false).putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Car car = carOf(a);
        long until = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < until && !(car.slotObd[0] && car.slotObd[4] && car.slotObd[5])) pump(200);
        assertTrue("coolant from the dongle", car.slotObd[0]);
        assertEquals(83, car.slot[0], 1e-9);
        assertFalse("oil from the car", car.slotObd[1]);
        assertEquals(97, car.slot[1], 1e-9);
        assertEquals(35, car.slot[2], 1e-9);
        assertEquals("boost against the car's baro", (180 - 84.2) / 100, car.slot[4], 1e-9);
        assertEquals(14.492, car.slot[5], 1e-9);
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1920, 720);
        Bitmap bm = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bm));
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, "live-obd.png"))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        // All data says where it comes from
        a.onTab(6);
        View hit = null;
        for (int k = 0; k < 30 && hit == null; k++) { pump(200); hit = findText(a.getWindow().getDecorView(), "reading the car through OBDII"); }
        assertNotNull("All data shows the dongle at work", hit);
        assertTrue(((android.widget.TextView) hit).getText().toString().contains("coolant"));
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1920, 720);
        bm = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bm));
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, "live-obd-alldata.png"))) { bm.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        // demo data turns it off; leaving the app stops it
        car.setDemo(true);
        pump(300);
        assertEquals(Obd.OFF, car.obd.state);
        car.setDemo(false);
        ac.pause().stop();
        assertEquals(Obd.OFF, car.obd.state);
        ac.destroy();
        for (String c : new ArrayList<String>(fc.elm.sent)) assertTrue(c, Elm.allowed(c));
    }
}
