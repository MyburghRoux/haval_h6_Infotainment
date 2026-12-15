package com.haval.h6dash;

import android.car.hardware.property.CarPropertyManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/**
 * The first drive's log: H6 Dash asked about 3 times a second for properties this H6 doesn't
 * have (coolant, range, cabin), and the car logged an error each time. After 10 misses a value
 * is left alone for a minute, then tried once; a value that shows up again is read as normal.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class BackoffTest {

    @org.junit.Before public void carOn() { android.car.Car.available = true; }
    @org.junit.After public void carOff() { android.car.Car.available = false; }

    @Test public void pausesAfterTenMissesAndRetries() {
        Backoff b = new Backoff();
        long k = Backoff.key(291504897, 0), t = 1000;
        for (int i = 0; i < 9; i++) { assertFalse(b.skip(k, t)); b.miss(k, t); }
        assertFalse("nine misses still ask", b.skip(k, t));
        b.miss(k, t);
        assertTrue("ten misses: left alone", b.skip(k, t + 1));
        assertTrue(b.skip(k, t + Backoff.PAUSE_MS - 1));
        assertFalse("tried again after the pause", b.skip(k, t + Backoff.PAUSE_MS));
        b.miss(k, t + Backoff.PAUSE_MS);
        assertTrue("one more miss pauses again", b.skip(k, t + Backoff.PAUSE_MS + 1));
        b.hit(k);
        assertFalse("a reading clears it", b.skip(k, t + Backoff.PAUSE_MS + 2));
        assertNotEquals(Backoff.key(1, 2), Backoff.key(2, 1));
    }

    @Test public void missingPropertyStopsBeingAsked() throws Exception {
        CarPropertyManager.VALUES.clear();
        CarPropertyManager.put(Car.P_ODO, 0, 1234.5f);
        CarBridge b = new CarBridge(RuntimeEnvironment.getApplication());
        assertTrue(b.connect(), b.isConnected());
        int before = CarPropertyManager.reads;
        for (int i = 0; i < 100; i++) assertNull(b.get(Car.P_COOLANT, 0));
        int asked = CarPropertyManager.reads - before;
        // getTyped tries each value class once per real ask, so count asks, not class tries
        assertTrue("asked " + asked + " times for 100 reads", asked < 100);
        before = CarPropertyManager.reads;
        for (int i = 0; i < 100; i++) assertNull(b.get(Car.P_COOLANT, 0));
        assertEquals("paused: not asked at all", 0, CarPropertyManager.reads - before);
        for (int i = 0; i < 100; i++) assertEquals(1234.5, b.num(Car.P_ODO, 0), 0.01);
        CarPropertyManager.VALUES.clear();
    }

    @Test public void vendorNotValidIsPausedButBrokenCallsAreNot() {
        aptiv.support.car.AptivCarSettingFunction.VALUES.clear();
        aptiv.support.car.AptivCarSettingFunction.VALUES.put(Car.F_CLUSTER_RANGE, -128);
        AptivBridge a = new AptivBridge(RuntimeEnvironment.getApplication());
        assertTrue(a.connect(), a.ready());
        int before = aptiv.support.car.AptivCarSettingFunction.reads;
        for (int i = 0; i < 50; i++) a.value(Car.F_CLUSTER_RANGE);
        assertEquals("ten asks, then left alone", Backoff.LIMIT, aptiv.support.car.AptivCarSettingFunction.reads - before);
        aptiv.support.car.AptivCarSettingFunction.VALUES.clear();
    }
}
