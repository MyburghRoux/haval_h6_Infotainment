package com.haval.h6dash;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.View;
import aptiv.support.car.AptivCarAudio;
import aptiv.support.car.AptivCarSettingFunction;
import android.car.hardware.property.CarPropertyManager;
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

/** Comfort › Sound on the amplifier (2026-12-23): limits, stock values, what is sent, and that it comes back after a start. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class SoundTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    @Before public void carOn() {
        android.car.Car.available = true;
        AptivCarAudio.reset();
        CarSound.forget();
        java.util.Arrays.fill(CarSound.own, null);
        AptivCarSettingFunction.VALUES.clear(); AptivCarSettingFunction.STATES.clear(); AptivCarSettingFunction.dead = false;
        CarPropertyManager.VALUES.clear();
        CarPropertyManager.put(Car.P_SPEED, 0, 0f);
        AptivCarSettingFunction.VALUES.put(Car.F_DRIVE_MODE, 0);
    }
    @After public void carOff() { android.car.Car.available = false; AptivCarAudio.reset(); AptivCarAudio.fitted = false; CarSound.forget(); CarSound.pageShown = false; java.util.Arrays.fill(CarSound.own, null); }

    /** Every value at both ends of its range and at stock makes only allowed commands. */
    @Test public void everyValueStaysInsideTheFactoryLimits() {
        for (int i = 0; i < CarSound.N; i++) for (float x : new float[]{-1e6f, 1e6f, Float.NaN}) {
            float[] v = CarSound.stock(0);
            v[i] = CarSound.clamp(i, x);
            check(v);
        }
        for (int s = 0; s < 3; s++) check(CarSound.stock(s));
        check(CarSound.driver(CarSound.stock(0)));
        for (int p = 0; p < CarSound.PRESETS.length; p++) {
            float[] v = CarSound.preset(CarSound.stock(0), p);
            check(v);
            for (int i = 0; i < 9; i++) assertEquals("preset " + p + " value " + i, CarSound.clamp(i, v[i]), v[i], 0);
        }
        assertFalse(CarSound.allowed("AUDIO_EQ_PARAMS", new float[]{0, 80, 1, 11}));
        assertFalse(CarSound.allowed("AUDIO_EQ_PARAMS", new float[]{0, 400, 1, 3}));
        assertFalse(CarSound.allowed("AUDIO_EQ_PARAMS", new float[]{0, 80, Float.NaN, 3}));
        assertFalse(CarSound.allowed("DTS_LISTEN_MODE", new float[]{5}));
        assertFalse(CarSound.allowed("DTS_FOCUS_GAIN", new float[]{3, 0.5f}));
        assertFalse("not one of ours", CarSound.allowed("VOLUME_TABLE_RANGE", new float[]{0}));
        assertFalse("not one of ours", CarSound.allowed("BEEP_CONTROL", new float[]{0, 0}));
        assertFalse(CarSound.allowedDelay(0, 10.5f)); assertFalse(CarSound.allowedDelay(6, 1)); assertFalse(CarSound.allowedDelay(0, Float.NaN));
        assertFalse(CarSound.allowedOwn(CarSound.BALANCE, 11)); assertFalse(CarSound.allowedOwn(CarSound.SPEED_VOL, 4)); assertFalse(CarSound.allowedOwn(CarSound.OWN, 0));
    }
    private static void check(float[] v) {
        for (CarSound.Cmd k : CarSound.commands(v, CarSound.ALL)) assertTrue(k.toString(), CarSound.allowed(k.name, k.f));
        for (int i = 0; i < 6; i++) assertTrue(CarSound.allowedDelay(i, v[CarSound.D_FL + i]));
    }

    @Test public void tunesSurviveBeingKept() {
        float[] v = CarSound.driver(CarSound.preset(CarSound.stock(0), 2));
        assertArrayEquals(v, CarSound.parse(CarSound.text(v)), 0);
        assertNull(CarSound.parse(null)); assertNull(CarSound.parse("1,2,3")); assertNull(CarSound.parse("nonsense"));
        float[] odd = v.clone(); odd[CarSound.BASS_DB] = 40;
        assertEquals("pulled back in", 10, CarSound.parse(CarSound.text(odd))[CarSound.BASS_DB], 0);
        assertEquals(0.45f, CarSound.step(CarSound.BOOST_F_AMT, 0.42f, 1), 1e-4);
        assertEquals(0.4f, CarSound.step(CarSound.BOOST_F_AMT, 0.42f, -1), 1e-4);
        assertEquals(1.8f, CarSound.step(CarSound.D_FR, 1.7f, 1), 1e-4);
        assertEquals(1.6f, CarSound.step(CarSound.D_FR, 1.7f, -1), 1e-4);
        assertEquals(10f, CarSound.step(CarSound.BASS_DB, 10, 1), 0);
        // the curve: the gain at the band's own frequency, nothing far away
        float[] e = CarSound.stock(0); e[CarSound.MID_DB] = 6; e[CarSound.MID_Q] = 2;
        assertEquals(6, CarSound.curve(e, 800), 0.01);
        assertEquals(0, CarSound.curve(e, 20), 0.1);
    }

    @Test public void onTheCar() throws Exception {
        ActivityController<MainActivity> ac = open(false);
        MainActivity a = ac.get(); Car car = carOf(a); SoundPage p = (SoundPage) pagesOf(a).get(19);
        waitReady(car);
        long until = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < until && CarSound.own[CarSound.SEAT] == null) pump(200);
        assertEquals("tuning off: nothing goes out by itself", "[]", AptivCarAudio.SENT.toString());

        // a preset: the first change sends the whole tune
        shot(a, "sound-eq");
        p.tap(1248 + 24 + 280 + 40 + 100, 152 + 56 + 28);   // Warm
        done(car, "sent to the amplifier");
        String s = AptivCarAudio.SENT.toString();
        assertTrue(s, s.contains("AUDIO_EQ_PARAMS[0.0, 90.0, 0.8, 3.0]") && s.contains("AUDIO_EQ_PARAMS[2.0, 9000.0, 0.7, -1.5]"));
        assertEquals("only the equaliser changed, so nothing else: " + s, 3, AptivCarAudio.SENT.size());
        assertFalse("the car's own listening mode is left alone", s.contains("LISTEN_MODE"));

        // then only what changed
        shot(a, null);
        AptivCarAudio.SENT.clear();
        assertTrue(p.dragStart(300, 330)); p.dragMove(300, 260); p.dragEnd(300, 250);
        done(car, "sent to the amplifier");
        for (String x : AptivCarAudio.SENT) assertTrue(x, x.startsWith("AUDIO_EQ_PARAMS"));
        assertEquals(-1, CarSound.presetNo(car.prefs));
        assertTrue(CarSound.tune(car.prefs)[CarSound.BASS_DB] > 0);

        // the driver's seat: the right speakers wait; the car's own seat setting is left alone
        p.view = SoundPage.V_SPEAKERS; shot(a, "sound-speakers");
        AptivCarAudio.SENT.clear();
        p.tap(32 + 24 + 250 + 12 + 100, 152 + 60 + 32);
        done(car, "sent to the amplifier");
        noLoad();
        assertArrayEquals(new float[]{0.1f, 1.7f, 0, 1.4f, 0, 0, 0}, AptivCarAudio.DELAY, 0.001f);
        shot(a, "sound-driver");

        // the car's own balance, confirmed; one step at a time, from where the car says it is
        AptivCarAudio.SENT.clear();
        car.controls.soundOwn("Sound balance", CarSound.BALANCE, 12);
        assertTrue(car.controls.last, car.controls.last.contains("not allowed"));
        p.tap(1304 + 584 - 24 - 28, 152 + 100);
        done(car, "car confirmed");
        assertEquals("[balance 1]", AptivCarAudio.SENT.toString());

        // the front seat: the factory's values for it, as part of the tune
        AptivCarAudio.SENT.clear();
        p.tap(32 + 24 + 100, 152 + 60 + 76 + 32);
        done(car, "sent to the amplifier");
        noLoad();
        assertArrayEquals(new float[]{1.7f, 0.1f, 1.4f, 0, 0, 0, 0}, AptivCarAudio.DELAY, 0.001f);
        assertEquals(1, CarSound.seatOf(CarSound.tune(car.prefs)));

        // surround: the DTS switch loads the factory table, so the tune follows (without the levelling, which wasn't changed)
        p.view = SoundPage.V_SURROUND; shot(a, "sound-surround");
        AptivCarAudio.SENT.clear();
        p.tap(32 + 452 - 24 - 36, 152 + 36);
        done(car, "car confirmed");
        assertEquals("dts false", AptivCarAudio.SENT.get(0));
        assertTrue(AptivCarAudio.SENT.toString().contains("AUDIO_EQ_PARAMS"));
        levelsLeftAlone();
        assertFalse("DTS is off: its effects aren't sent", AptivCarAudio.SENT.toString().contains("TRUE_BASS") || AptivCarAudio.SENT.toString().contains("FOCUS"));
        shot(a, null);   // the switch goes by what the page last drew
        p.tap(32 + 452 - 24 - 36, 152 + 36);   // and on again
        done(car, "car confirmed");
        assertTrue(AptivCarAudio.dts);
        p.tap(32 + 24 + 196 + 12 + 60, 152 + 80 + 28);   // Music
        done(car, "sent to the amplifier");
        assertEquals("DTS_LISTEN_MODE[2.0]", AptivCarAudio.SENT.get(AptivCarAudio.SENT.size() - 1));

        // off: the factory's values and the car's own bass, mid and treble again
        shot(a, null);
        AptivCarAudio.SENT.clear();
        p.tap(1840, 112);
        done(car, "own sound is back");
        s = AptivCarAudio.SENT.toString();
        assertTrue(s, s.contains("AUDIO_EQ_PARAMS[0.0, 80.0, 0.7, 0.0]"));
        noLoad();
        levelsLeftAlone();
        assertArrayEquals(new float[7], AptivCarAudio.DELAY, 0);
        assertFalse(CarSound.on(car.prefs));
        p.view = SoundPage.V_APP; shot(a, "sound-app");
        ac.pause().stop().destroy();
    }

    /**
     * As in the driver's car (2026-12-23): DTS off, own tone 7/5/6. On, off and changes send only what differs, so the
     * levelling is never started over ("changing anything makes volume slowly raise").
     */
    @Test public void onlyWhatChangedIsSent() throws Exception {
        for (int v = -10; v <= 10; v++) for (int k : new int[]{CarSound.SEAT, CarSound.TONE_BASS, CarSound.TONE_MID, CarSound.TONE_TREBLE}) assertFalse(CarSound.allowedOwn(k, v));
        assertFalse(CarSound.allowedOwn(CarSound.DTS, 2));
        AptivCarAudio.dts = false; AptivCarAudio.TONE[0] = 7; AptivCarAudio.TONE[1] = 5; AptivCarAudio.TONE[2] = 6;
        ActivityController<MainActivity> ac = open(false);
        Car car = carOf(ac.get());
        waitReady(car);
        float[] v = CarSound.preset(CarSound.stock(0), 2);
        v[CarSound.BOOST_F_AMT] = 0.5f;   // a DTS effect: not while DTS is off
        for (int round = 0; round < 2; round++) {
            AptivCarAudio.SENT.clear();
            CarSound.save(car.prefs, v, 2);
            car.controls.sound();
            done(car, "sent to the amplifier");
            assertEquals("[AUDIO_EQ_PARAMS[0.0, 65.0, 1.0, 5.0], AUDIO_EQ_PARAMS[1.0, 350.0, 1.0, -2.0], AUDIO_EQ_PARAMS[2.0, 7000.0, 0.8, 2.0]]", AptivCarAudio.SENT.toString());
            AptivCarAudio.SENT.clear();
            car.controls.sound();
            done(car, "sent to the amplifier");
            assertEquals("nothing changed", "[]", AptivCarAudio.SENT.toString());
            car.prefs.edit().putBoolean(CarSound.K_ON, false).commit();
            car.controls.soundStock();
            done(car, "own sound is back");
            assertEquals("[AUDIO_EQ_PARAMS[0.0, 80.0, 0.7, 0.0], AUDIO_EQ_PARAMS[1.0, 800.0, 0.7, 0.0], AUDIO_EQ_PARAMS[2.0, 8000.0, 0.7, 0.0], tone 0=7, tone 1=5, tone 2=6]", AptivCarAudio.SENT.toString());
        }
        // a level the driver did change goes out alone, and off undoes it
        float[] w = v.clone(); w[CarSound.LEVELER] = 0;
        CarSound.save(car.prefs, v, 2); car.controls.sound(); done(car, "sent to the amplifier");
        AptivCarAudio.SENT.clear();
        CarSound.save(car.prefs, w, 2); car.controls.sound(); done(car, "sent to the amplifier");
        assertEquals("[ENABLE_AUTO_LEVELER[0.0]]", AptivCarAudio.SENT.toString());
        car.prefs.edit().putBoolean(CarSound.K_ON, false).commit();
        car.controls.soundStock(); done(car, "own sound is back");
        assertTrue(AptivCarAudio.SENT.toString(), AptivCarAudio.SENT.contains("ENABLE_AUTO_LEVELER[1.0]"));
        // the DTS switch with the tuning off: the car's one call and nothing else
        AptivCarAudio.SENT.clear();
        car.controls.soundOwn("Sound DTS on", CarSound.DTS, 1);
        done(car, "car confirmed");
        assertEquals("[dts true]", AptivCarAudio.SENT.toString());
        // on with DTS on: now the effect goes along
        CarSound.save(car.prefs, v, 2); car.controls.sound(); done(car, "sent to the amplifier");
        assertTrue(AptivCarAudio.SENT.toString(), AptivCarAudio.SENT.contains("DTS_TRUE_BASS_GAIN[0.0, 0.5]"));
        levelsLeftAlone();
        ac.pause().stop().destroy();
    }
    private static void levelsLeftAlone() { for (String x : AptivCarAudio.SENT) assertFalse(x, x.contains("ALE") || x.contains("LEVELER") || x.contains("INPUT_GAIN")); }
    private static void noLoad() { for (String x : AptivCarAudio.SENT) assertFalse(x, x.startsWith("seat") || x.startsWith("dts ") || x.startsWith("tone")); }

    /** A kept tune goes out by itself at the start, twice, and not when Controls refuse nothing else. */
    @Test public void comesBackAfterAStart() throws Exception {
        SharedPreferences sp = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0);
        CarSound.save(sp, CarSound.preset(CarSound.stock(0), 2), 2);
        sp.edit().commit();
        ActivityController<MainActivity> ac = open(false);
        Car car = carOf(ac.get());
        waitReady(car);
        long until = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < until && count("AUDIO_EQ_PARAMS[0.0, 65.0, 1.0, 5.0]") < 2) pump(500);
        assertEquals("at once and again 8 s later", 2, count("AUDIO_EQ_PARAMS[0.0, 65.0, 1.0, 5.0]"));
        pump(3000);
        assertEquals(2, count("AUDIO_EQ_PARAMS[0.0, 65.0, 1.0, 5.0]"));
        ac.pause().stop().destroy();
    }

    /** A head unit without this sound service says so and nothing breaks. */
    @Test public void withoutTheSoundService() throws Exception {
        AptivCarAudio.fitted = false;
        ActivityController<MainActivity> ac = open(false);
        MainActivity a = ac.get(); Car car = carOf(a); SoundPage p = (SoundPage) pagesOf(a).get(19);
        pump(4000);
        for (int v = 0; v < 4; v++) { p.view = v; shot(a, null); }
        p.view = SoundPage.V_SPEAKERS; shot(a, null);
        p.tap(1304 + 584 - 24 - 28, 152 + 100);   // balance unread: no guess
        p.view = SoundPage.V_EQ; shot(a, null);
        p.tap(1400, 152 + 56 + 28);
        done(car, "isn't available");
        assertEquals("[]", AptivCarAudio.SENT.toString());
        ac.pause().stop().destroy();
    }

    @Test public void dayAndNightLooks() throws Exception { looks(Car.THEME_DAY, "day"); looks(Car.THEME_NIGHT, "night"); }
    private void looks(int theme, String name) throws Exception {
        SharedPreferences sp = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0);
        CarSound.save(sp, CarSound.driver(CarSound.preset(CarSound.stock(0), 4)), 4);
        CarSound.saveSlot(sp, 0, CarSound.tune(sp));
        sp.edit().putInt("theme", theme).commit();
        try {
            ActivityController<MainActivity> ac = open(true);
            SoundPage p = (SoundPage) pagesOf(ac.get()).get(19);
            pump(1500);
            for (int v = 0; v < 4; v++) { p.view = v; shot(ac.get(), "sound-" + name + "-" + v); }
            ac.pause().stop().destroy();
        } finally { sp.edit().clear().commit(); Pal.apply(false); }
    }

    // ---------------------------------------------------------------- helpers
    private static int count(String s) { int n = 0; for (String x : AptivCarAudio.SENT) if (x.equals(s)) n++; return n; }
    private static ActivityController<MainActivity> open(boolean demo) {
        return Robolectric.buildActivity(MainActivity.class, new Intent().putExtra("demo", demo).putExtra("tab", 19)).setup();
    }
    private static void pump(long ms) throws Exception { long end = System.currentTimeMillis() + ms; do { Thread.sleep(50); ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS); } while (System.currentTimeMillis() < end); }
    private static void waitReady(Car car) throws Exception {
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end && !(car.aptiv != null && car.aptiv.ready() && car.aptiv.soundReady())) pump(200);
        assertTrue("the sound service is reached", car.aptiv.soundReady());
    }
    private static void done(Car car, String want) throws Exception {
        long end = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < end && !car.controls.last.contains(want)) pump(50);
        assertTrue(car.controls.last, car.controls.last.contains(want));
        pump(300);
        car.controls.last = "";
    }
    private static Object field(Object o, String n) throws Exception { Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    private static Car carOf(MainActivity a) throws Exception { return (Car) field(a, "car"); }
    @SuppressWarnings("unchecked") private static List<Page> pagesOf(MainActivity a) throws Exception { return (List<Page>) field(a, "pages"); }
    private static void shot(MainActivity a, String name) throws Exception {
        new File(OUT).mkdirs();
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, CarScreen.W, 720);
        ShadowLooper.idleMainLooper();
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        CarScreen.draw(root, b);
        if (name != null) try (FileOutputStream fo = new FileOutputStream(new File(OUT, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
    }
}
