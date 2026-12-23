package com.haval.h6dash;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class DecodeTest {
    static final double E = 1e-6;

    @Test public void setpointFromIndex() {
        assertEquals(18.0, Car.setpoint(4, Double.NaN, Double.NaN), E);       // FINDINGS: 18 C -> 4
        assertEquals(20.0, Car.setpoint(null, 8, Double.NaN), E);              // vendor prop fallback
        assertEquals(22.5, Car.setpoint(null, Double.NaN, 22.5), E);           // std prop last
        assertTrue(Double.isNaN(Car.setpoint(null, Double.NaN, 99)));          // nonsense rejected
        // stock launcher's second channel: setpoint in tenths, used only when 38/39 are silent
        assertEquals(21.5, Car.setpoint(null, Double.NaN, Car.tenths(215, Double.NaN)), E);
        assertEquals(18.0, Car.setpoint(4, Double.NaN, Car.tenths(250, Double.NaN)), E); // index wins
        assertEquals(22.0, Car.tenths(400, 22.0), E);                         // out of range -> fallback
        assertTrue(Double.isNaN(Car.tenths(null, Double.NaN)));
    }

    @Test public void vendorGear() {
        assertEquals("P", Car.gearText(Car.fromAptivGear(0), -1));
        assertEquals("R", Car.gearText(Car.fromAptivGear(1), -1));
        assertEquals("N", Car.gearText(Car.fromAptivGear(2), -1));
        assertEquals("D", Car.gearText(Car.fromAptivGear(3), -1));
        assertEquals("M", Car.gearText(Car.fromAptivGear(4), -1));
        assertEquals("M3", Car.gearText(Car.fromAptivGear(4), 64));   // GEAR_3 = 64
        assertEquals(-1, Car.fromAptivGear(7));
        assertEquals(-1, Car.fromAptivGear(null));
        assertEquals(2, Car.fromAptivGear(1));                          // reverse, so the camera page yields
    }

    @Test public void airflow() {
        assertEquals("to face and feet", Car.airflowText(1));
        assertEquals("automatic", Car.airflowText(7));
        assertNull(Car.airflowText(5));
        assertNull(Car.airflowText(-128));
        assertNull(Car.airflowText(null));
    }

    @Test public void recirc() {
        // the car's own climate screen: recirculating when the value is 0 (checked at the car 2026-12-16)
        assertEquals(Integer.valueOf(1), Car.recircOf(0));
        assertEquals(Integer.valueOf(0), Car.recircOf(1));
        assertEquals(Integer.valueOf(0), Car.recircOf(2));
        assertNull(Car.recircOf(-128));
        assertNull(Car.recircOf(null));
    }

    @Test public void fuel() {
        assertEquals(50, Car.fuelPercent(30.5, 61), E);
        assertEquals(64, Car.fuelPercent(64, Double.NaN), E);                  // already %
        assertEquals(50, Car.fuelPercent(30500, Double.NaN), E);               // ml
        assertTrue(Double.isNaN(Car.fuelPercent(Double.NaN, 61)));
    }

    @Test public void tyres() {
        assertEquals(2.3, Car.tyreToBar(230000), E);   // Pa
        assertEquals(2.3, Car.tyreToBar(230), E);      // kPa
        assertEquals(2.3, Car.tyreToBar(23), E);       // bar*10
        assertEquals(2.25090, Car.tyreToBar(225090), E); // Pa, as another H6 reports it
        assertEquals(2.45, Car.tyreToBar(2450), E);    // tenths of a kPa
        assertTrue(Double.isNaN(Car.tyreToBar(0xFFFF))); // 16-bit "no value"
        assertTrue(Double.isNaN(Car.tyreToBar(0)));
        assertTrue(Double.isNaN(Car.tyreToBar(null)));
    }

    @Test public void baro() {
        assertEquals(87.4, Car.baroToKpa(87400), E);
        assertEquals(87.4, Car.baroToKpa(874), E);
        assertEquals(87.4, Car.baroToKpa(8740), E);
        assertEquals(87.0, Car.baroToKpa(87), E);
        assertEquals(100.89, Car.baroToKpa(171), 0.01);   // byte channel, sea level
        assertEquals(82.6, Car.baroToKpa(140), 0.01);     // byte channel, about Johannesburg's height
        double alt = Car.baroAltitude(101.325);
        assertEquals(0, alt, 1);
        assertEquals(1300, Car.baroAltitude(87.4), 100);
    }

    @Test public void gears() {
        assertEquals("P", Car.gearText(4, -1));
        assertEquals("R", Car.gearText(2, -1));
        assertEquals("D", Car.gearText(8, -1));
        assertEquals("M1", Car.gearText(16, -1));
        assertEquals("M3", Car.gearText(64, -1));
        assertEquals("—", Car.gearText(-1, -1));
    }

    @Test public void split() {
        Car c = new Car(RuntimeEnvironment.getApplication());
        c.frontTq = 35; c.rearTq = 64;
        assertEquals(35.4, c.frontShare(), 0.1);
        c.frontTq = 0; c.rearTq = 0;
        assertTrue(Double.isNaN(c.frontShare()));
        c.frontTq = -5; c.rearTq = 100;
        assertEquals(0, c.frontShare(), E);
    }

    @Test public void nmeaGga() {
        Car c = new Car(RuntimeEnvironment.getApplication());
        c.onNmea("$GPGGA,123519,3355.000,S,01828.000,E,1,08,0.9,42.5,M,31.2,M,,*47\r\n");
        assertEquals(42.5, c.altM, E);
        assertTrue(c.altIsMsl);
        assertEquals(8, c.satsUsed);
        assertTrue(c.gpsFresh());
        // impossible altitude is ignored
        c.onNmea("$GPGGA,123520,3355.000,S,01828.000,E,1,08,0.9,99999.0,M,31.2,M,,*47");
        assertEquals(42.5, c.altM, E);
        // no fix: altitude untouched
        Car d = new Car(RuntimeEnvironment.getApplication());
        d.onNmea("$GNGGA,123519,,,,,0,00,,,M,,M,,*66");
        assertTrue(Double.isNaN(d.altM));
        org.junit.Assert.assertFalse(d.gpsFresh());
        // junk must not throw
        d.onNmea("$GPGGA,,,,,,x,y,z,a,b,c,d,e,f*00");
        d.onNmea("$GPRMC,1,2,3");
        d.onNmea("");
        d.onNmea(null);
    }

    @Test public void aospHvacNames() {
        // AOSP VehiclePropertyIds numbers; haval-monitor had these one off
        org.junit.Assert.assertEquals("HVAC_TEMPERATURE_SET", CarBridge.nameFor(358614275));
        org.junit.Assert.assertEquals("HVAC_TEMPERATURE_CURRENT", CarBridge.nameFor(358614274));
        org.junit.Assert.assertEquals("HVAC_FAN_SPEED", CarBridge.nameFor(356517120));
        org.junit.Assert.assertEquals("HVAC_ACTUAL_FAN_SPEED_RPM", CarBridge.nameFor(356517135));
        org.junit.Assert.assertEquals("HVAC_FAN_DIRECTION", CarBridge.nameFor(356517121));
        org.junit.Assert.assertEquals("INFO_DRIVER_SEAT", CarBridge.nameFor(356516106));
        org.junit.Assert.assertEquals("DISPLAY_BRIGHTNESS", CarBridge.nameFor(289409539));
    }

    @Test public void renderOddNumbers() {
        org.junit.Assert.assertEquals("NaN", CarBridge.render(Float.NaN));
        org.junit.Assert.assertEquals("Infinity", CarBridge.render(Float.POSITIVE_INFINITY));
        org.junit.Assert.assertEquals("24", CarBridge.render(24f));
        org.junit.Assert.assertEquals("—", CarBridge.render(null));
        org.junit.Assert.assertEquals(null, Car.level(255, 3));
        org.junit.Assert.assertEquals(Integer.valueOf(2), Car.level(2, 3));
        org.junit.Assert.assertTrue(Double.isNaN(Car.fuelPercent(-1, 0)));
        org.junit.Assert.assertEquals(Float.class, CarBridge.typeOf(Car.P_SPEED));
        org.junit.Assert.assertEquals(Integer.class, CarBridge.typeOf(Car.P_GEAR_SEL));
        org.junit.Assert.assertEquals(Boolean.class, CarBridge.typeOf(Car.P_PBRAKE));
    }

    /** The car's speed number is taken as km/h until GPS shows otherwise, and the answer is kept. */
    @Test public void clusterValues() {
        org.junit.Assert.assertEquals(23.0, Car.clusterOutsideC(126), 1e-9);
        org.junit.Assert.assertTrue("0 is nothing sent yet, not -40", Double.isNaN(Car.clusterOutsideC(0)));
        org.junit.Assert.assertTrue(Double.isNaN(Car.clusterOutsideC(0xFF)));
        org.junit.Assert.assertTrue(Double.isNaN(Car.clusterOutsideC(-128)));
        org.junit.Assert.assertTrue(Double.isNaN(Car.clusterOutsideC(null)));
        org.junit.Assert.assertEquals(548.0, Car.clusterRangeKm(548), 1e-9);
        org.junit.Assert.assertTrue(Double.isNaN(Car.clusterRangeKm(0xFFFF)));
        org.junit.Assert.assertTrue(Double.isNaN(Car.clusterRangeKm(0x7FF)));
        org.junit.Assert.assertTrue(Double.isNaN(Car.clusterRangeKm(null)));
        org.junit.Assert.assertEquals("names line up with ids", FnNames.IDS.length, FnNames.NAMES.length);
        org.junit.Assert.assertEquals("FUNCTION_CLUSTER_RANGE_FUEL", FnNames.name(Car.F_CLUSTER_RANGE));
    }

    @Test public void speedUnitFromGps() throws Exception {
        android.content.Context ctx = RuntimeEnvironment.getApplication();
        ctx.getSharedPreferences("h6dash", 0).edit().clear().commit();
        Car c = new Car(ctx);
        org.junit.Assert.assertEquals("0.05625 km/h steps, not yet checked against GPS", c.speedUnitNote());
        // Real numbers from the 2026-12-15 drive: the car said 409 while GPS said 22.7 km/h.
        org.junit.Assert.assertEquals(23.0, 409 * c.speedScale(), 0.1);
        for (int k = 0; k < 8; k++) { c.gpsSpeedKmh = 22.7; c.gpsSpeedAt = System.currentTimeMillis(); c.learnSpeedUnit(409); }
        org.junit.Assert.assertEquals("0.05625 km/h steps, checked against GPS", c.speedUnitNote());
        // GPS 60 km/h, car says 16.7: m/s
        for (int k = 0; k < 7; k++) { c.gpsSpeedKmh = 60; c.gpsSpeedAt = System.currentTimeMillis(); c.learnSpeedUnit(16.7); }
        org.junit.Assert.assertEquals("seven agreeing seconds aren't enough", "0.05625 km/h steps, checked against GPS", c.speedUnitNote());
        c.learnSpeedUnit(16.7);
        org.junit.Assert.assertEquals("m/s, checked against GPS", c.speedUnitNote());
        org.junit.Assert.assertEquals("kept for the next start", "m/s, checked against GPS", new Car(ctx).speedUnitNote());
        // stale GPS or slow driving never votes
        Car d = new Car(ctx);
        for (int k = 0; k < 20; k++) { d.gpsSpeedKmh = 61; d.gpsSpeedAt = 0; d.learnSpeedUnit(61); }
        org.junit.Assert.assertEquals("m/s, checked against GPS", d.speedUnitNote());
        for (int k = 0; k < 20; k++) { d.gpsSpeedKmh = 10; d.gpsSpeedAt = System.currentTimeMillis(); d.learnSpeedUnit(10); }
        org.junit.Assert.assertEquals("m/s, checked against GPS", d.speedUnitNote());
        // a disagreeing sample resets the count
        for (int k = 0; k < 7; k++) { d.gpsSpeedKmh = 61; d.gpsSpeedAt = System.currentTimeMillis(); d.learnSpeedUnit(60); }
        d.gpsSpeedKmh = 61; d.learnSpeedUnit(5);
        for (int k = 0; k < 7; k++) { d.gpsSpeedKmh = 61; d.gpsSpeedAt = System.currentTimeMillis(); d.learnSpeedUnit(60); }
        org.junit.Assert.assertEquals("m/s, checked against GPS", d.speedUnitNote());
        d.learnSpeedUnit(60);
        org.junit.Assert.assertEquals("km/h, checked against GPS", d.speedUnitNote());
        ctx.getSharedPreferences("h6dash", 0).edit().clear().commit();
    }
}
