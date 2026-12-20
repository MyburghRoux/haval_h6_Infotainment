package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/** Trip meters: distance, time, fuel and economy, and when each starts again. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class TripTest {
    @Test public void distanceTimeAndFuel() {
        Trip t = new Trip("x");
        long now = 1_000_000;
        t.reset(now, 1000, 80);
        // 10 minutes at 60 km/h, odometer only ticking in whole km
        for (int s = 1; s <= 600; s++) t.step(now + s * 1000L, 1, 60, 1000 + Math.floor(s / 60.0), 80, Double.NaN);
        assertEquals("speed adds up before the odometer has moved 5 km", 10.0, t.km(), 0.05);
        assertEquals(600, t.driveSec, 0.01);
        assertEquals(60.0, t.avgKmh(), 0.1);
        // parked: no time, no distance; a 30 s gap in the data adds nothing
        t.step(now + 700_000, 1, 0, 1010, 80, Double.NaN);
        t.step(now + 730_000, 30, 60, 1010, 80, Double.NaN);
        assertEquals(600, t.driveSec, 0.01);
        // odometer takes over past 5 km
        t.step(now + 731_000, 1, 60, 1032, 80, Double.NaN);
        assertEquals(32.0, t.km(), 1e-9);
        // fuel: small wobble ignored, drops counted, a refill not counted
        t.step(now + 732_000, 1, 60, 1032, 79.7, Double.NaN);
        assertEquals(0, t.fuelUsedPct, 1e-9);
        t.step(now + 733_000, 1, 60, 1032, 77.5, Double.NaN);
        assertEquals(2.5, t.fuelUsedPct, 1e-9);
        t.step(now + 734_000, 1, 0, 1032, 95, Double.NaN);
        t.step(now + 735_000, 1, 60, 1032, 94, Double.NaN);
        assertEquals(3.5, t.fuelUsedPct, 1e-9);
        assertEquals(2.135, t.litres(61), 1e-9);
        // economy shows only past 20 km and 2 L
        assertEquals(2.135 / 32 * 100, t.perHundred(61), 1e-9);
        // a jump of more than 3 % in one step is the reading changing, not fuel burnt
        t.step(now + 736_000, 1, 60, 1032, 80, Double.NaN);
        assertEquals(3.5, t.fuelUsedPct, 1e-9);
        // with the engine's fuel flow, idling counts too (2 L/h for 30 min = 1 L), the gauge isn't counted twice
        Trip f = new Trip("z"); f.reset(now, 0, 50);
        for (int i = 1; i <= 1800; i++) f.step(now + i * 1000L, 1, 0, 0, i < 900 ? 50 : 49, 2.0);
        assertEquals(1.0, f.litres(61), 1e-6);
        Trip s = new Trip("y"); s.reset(now, 0, 50);
        s.step(now + 1000, 1, 60, 10, 45, Double.NaN);
        assertTrue("too short for the fuel gauge", Double.isNaN(s.perHundred(61)));
        assertTrue(Double.isNaN(t.perHundred(Double.NaN)));
    }

    @Test public void durations() {
        assertEquals("0 min", Trip.duration(10));
        assertEquals("41 min", Trip.duration(41 * 60));
        assertEquals("6 h 24 min", Trip.duration(6.4 * 3600));
        assertEquals(Draw.DASH, Trip.duration(Double.NaN));
    }

    @Test public void tankSize() {
        assertEquals(61.0, Car.tankLitres(61000), 1e-9);
        assertEquals(58.0, Car.tankLitres(58), 1e-9);
        assertTrue(Double.isNaN(Car.tankLitres(0)));
        assertTrue(Double.isNaN(Car.tankLitres(5)));
        assertTrue(Double.isNaN(Car.tankLitres(Double.NaN)));
    }

    @Test public void startsAgainAtTheRightTimes() {
        Context ctx = RuntimeEnvironment.getApplication();
        SharedPreferences p = ctx.getSharedPreferences("h6dash", 0);
        p.edit().clear().commit();
        Car car = new Car(ctx);
        long now = 50_000_000;
        car.bornAt = 0; car.fuelL = 36;   // fuel reading settled (Car.fuelSettled)
        car.odoKm = 2000; car.fuelPct = 60; car.speedKmh = 0; car.ignition = 4;
        car.stepTrips(now);
        Trip drive = car.trips[Car.TRIP_DRIVE], tank = car.trips[Car.TRIP_TANK], a = car.trips[Car.TRIP_A];
        assertEquals(now, drive.startedAt); assertEquals(now, tank.startedAt); assertEquals(now, a.startedAt);
        car.speedKmh = 80;
        for (int s = 1; s <= 30; s++) { car.odoKm = 2000 + s; car.stepTrips(now + s * 1000L); }
        assertEquals(30.0, drive.km(), 1e-9);
        // ignition off then on: this drive starts again, the others carry on
        car.speedKmh = 0; car.ignition = 2; car.stepTrips(now + 40_000);
        car.ignition = 4; car.stepTrips(now + 41_000);
        assertEquals(now + 41_000, drive.startedAt);
        assertEquals(30.0, a.km(), 1e-9);
        // fill up while parked: this tank starts again
        car.fuelPct = 95; car.stepTrips(now + 42_000);
        assertEquals(now + 42_000, tank.startedAt);
        assertEquals(30.0, a.km(), 1e-9);
        // the gauge rising while moving (slosh) doesn't count as a refill
        car.fuelPct = 90; car.speedKmh = 60; car.stepTrips(now + 43_000);
        car.fuelPct = 99; car.stepTrips(now + 44_000);
        assertEquals(now + 42_000, tank.startedAt);
        // kept across an app restart a moment later…
        car.saveTripsNow();
        Car again = new Car(ctx);
        again.odoKm = 2030; again.fuelPct = 99; again.speedKmh = 0; again.ignition = 4;
        again.stepTrips(now + 60_000);
        assertEquals(now + 41_000, again.trips[Car.TRIP_DRIVE].startedAt);
        assertEquals(30.0, again.trips[Car.TRIP_A].km(), 1e-6);
        // …but this drive starts again after 30 minutes away
        again.saveTripsNow();
        Car later = new Car(ctx);
        later.odoKm = 2030; later.fuelPct = 99; later.speedKmh = 0; later.ignition = 4;
        later.stepTrips(now + 60_000 + 31 * 60_000L);
        assertEquals(now + 60_000 + 31 * 60_000L, later.trips[Car.TRIP_DRIVE].startedAt);
        assertEquals(30.0, later.trips[Car.TRIP_A].km(), 1e-6);
        // reset Trip A by hand
        later.resetTrip(Car.TRIP_A);
        assertEquals(0, later.trips[Car.TRIP_A].km(), 1e-9);
        p.edit().clear().commit();
    }
}
