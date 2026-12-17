package com.haval.h6dash;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Vendor property decoding against the parked dump of 2026-12-16, and the new controls' limits. */
public class VendorPropsTest {
    static byte[] hex(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        return b;
    }

    @Test public void fuelAndServiceFromTheDump() {
        assertEquals(16.0, Car.fuelLitres(Car.le(hex("0024f400"), 4)), 1e-9);   // the dongle read 16.0 L too
        assertEquals(14146, Car.le(hex("42370000"), 4));
        assertTrue(Double.isNaN(Car.fuelLitres(Car.le(new byte[0], 4))));
    }

    @Test public void gearboxEmptyWithEngineOff() {
        assertTrue(Double.isNaN(Car.gearboxTemp(hex("0000"))));
        assertEquals(70, Car.gearboxTemp(hex("6e00")), 1e-9);
    }

    @Test public void espOnlyTheExpertModeValues() {
        for (int v = 0; v <= 2; v++) assertTrue(Controls.allowedSetting(Car.F_ESP_MODE, v));
        assertFalse(Controls.allowedSetting(Car.F_ESP_MODE, 3));
        assertFalse(Controls.allowedSetting(Car.F_ESP_MODE, -1));
    }
}
