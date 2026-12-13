package com.haval.h6dash;

import org.junit.Test;

import static org.junit.Assert.*;

/** The set-temperature table built from the vendor's converter, and when it is refused. */
public class TempTableTest {
    /** Behaves like the converter FINDINGS describes: 18.0 °C -> 4, half-degree steps from 16. */
    public static class Good {
        public static int toTemperatureValue(float c, int unit) {
            return Math.max(0, Math.min(32, Math.round((c - 16f) * 2f)));
        }
    }
    /** Instance method, half-degree steps from 17: disagrees with FINDINGS at 18 °C. */
    public static class Other {
        public int toTemperatureValue(float c, int unit) { return Math.max(0, Math.round((c - 17f) * 2f)); }
    }
    /** Falls as the temperature rises. */
    public static class Backwards {
        public static int toTemperatureValue(float c, int unit) { return 40 - Math.round(c); }
    }
    public static class None { }

    @Test public void goodConverterIsInverted() {
        double[] t = AptivBridge.buildTempTable(Good.class, null);
        assertNotNull(t);
        assertEquals(18.0, t[4], 1e-6);
        assertEquals(21.5, t[11], 1e-6);
        assertEquals(16.0, t[0], 1e-6);   // the bottom step is the warmest °C that lands on it (LO clamps below)
        assertEquals(32.0, t[32], 1e-6);
        assertTrue(Double.isNaN(t[33]));
    }

    @Test public void disagreeingOrMissingConvertersAreIgnored() {
        assertNull(AptivBridge.buildTempTable(Other.class, new Other()));
        assertNull(AptivBridge.buildTempTable(Backwards.class, null));
        assertNull(AptivBridge.buildTempTable(None.class, null));
    }
}
