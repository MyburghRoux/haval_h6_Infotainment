package com.haval.h6dash;

import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.Charset;
import java.util.Locale;

/**
 * The last park, kept in a file on the head unit (driver, 2026-12-19: "it doesn't have to run every time,
 * it needs to take into consideration outside temp of when we drove, how long we parked for etc").
 *
 * While the car is on, every minute and at switch-off: when, the outside temperature, the climate set
 * temperature and whether the A/C was on, and where (for the sun). At the next start the cabin's
 * temperature is estimated from that: it starts where the climate held it and heats (or cools) toward the
 * outside air plus the sun's heat, the sun worked out for each part of the park from the place and time.
 * Arrive cool, the hot-day sunroof tilt and cold-start seat heating go by this estimate instead of the
 * outside temperature alone. An estimate, not a measurement: the car sends no cabin temperature.
 */
final class ParkState {
    static final String FILE = "parked.json";
    static final long SAVE_EVERY_MS = 60000;
    /** How quickly a parked cabin follows the outside: about 63 % of the way in 25 minutes. */
    static final double TAU_MIN = 25;
    /** A closed car in full sun runs up to this far above the outside air (sun straight overhead). */
    static final double SUN_GAIN_C = 22;
    /** Past this, the drive's own figures don't matter any more: the cabin is wherever the day put it. */
    static final long MAX_PARK_MS = 48 * 3600000L;

    long offAt;
    double outside = Double.NaN, setC = Double.NaN, lat = Double.NaN, lon = Double.NaN;
    boolean ac;

    private static long savedAt;

    /** From Auto's tick while the car is on (every minute) and once at switch-off. */
    static void save(Car c, long now, boolean force) {
        if (c.demo || (!force && now - savedAt < SAVE_EVERY_MS)) return;
        savedAt = now;
        try {
            JSONObject o = new JSONObject().put("offAt", now).put("ac", c.ac != null && c.ac == 1);
            if (!Double.isNaN(c.outsideC)) o.put("outside", c.outsideC);
            if (!Double.isNaN(c.tDriver)) o.put("held", c.tDriver);
            if (!Double.isNaN(c.lat) && c.gpsFresh()) o.put("lat", c.lat).put("lon", c.lon);
            else { ParkState old = load(c); if (old != null && !Double.isNaN(old.lat)) o.put("lat", old.lat).put("lon", old.lon); }
            File f = new File(c.context().getFilesDir(), FILE), tmp = new File(f.getPath() + ".tmp");
            try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), Charset.forName("UTF-8"))) { w.write(o.toString()); }
            if (!tmp.renameTo(f)) L.w("parked: couldn't save");
        } catch (Throwable t) { L.w("parked: " + t); }
    }

    static ParkState load(Car c) {
        try {
            File f = new File(c.context().getFilesDir(), FILE);
            if (!f.exists()) return null;
            JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8"));
            ParkState s = new ParkState();
            s.offAt = o.optLong("offAt", 0);
            s.outside = o.optDouble("outside", Double.NaN);
            s.setC = o.optDouble("held", Double.NaN);
            s.lat = o.optDouble("lat", Double.NaN);
            s.lon = o.optDouble("lon", Double.NaN);
            s.ac = o.optBoolean("ac", false);
            return s.offAt > 0 ? s : null;
        } catch (Throwable t) { L.w("parked: " + t); return null; }
    }

    /** How long the car stood, ms (-1 unknown). */
    long parkedMs(long now) { return offAt > 0 && now >= offAt ? now - offAt : -1; }

    /**
     * The cabin now, ≈ °C, or NaN when there's nothing to go on. outsideNow: the outside air at the start.
     * Stepped in 5-minute pieces: each piece moves the cabin toward (outside air + the sun's heat then).
     */
    double cabinNow(double outsideNow, long now) {
        long parked = parkedMs(now);
        double out0 = Double.isNaN(outside) ? outsideNow : outside, out1 = Double.isNaN(outsideNow) ? out0 : outsideNow;
        if (parked < 0 || Double.isNaN(out0)) return Double.NaN;
        if (parked > MAX_PARK_MS) parked = MAX_PARK_MS;
        // where it started: what the climate held, if the A/C or heating was running, else the outside air
        double t = !Double.isNaN(setC) && setC >= 15 && setC <= 32 ? setC : out0;
        long step = 5 * 60000L;
        for (long s = 0; s < parked; s += step) {
            long dt = Math.min(step, parked - s);
            double f = (s + dt / 2.0) / Math.max(1, parked);
            double air = out0 + (out1 - out0) * f;
            double target = air + sunGain(offAt + s + dt / 2);
            t = target + (t - target) * Math.exp(-(dt / 60000.0) / TAU_MIN);
        }
        return t;
    }

    /** The sun's heat in a closed car at that moment, °C over the outside air (0 at night or with no place). */
    double sunGain(long when) {
        if (Double.isNaN(lat)) return 0;
        double el = TrailLog.sunElevation(when, lat, lon);
        return el <= 0 ? 0 : SUN_GAIN_C * Math.sin(Math.toRadians(el));
    }

    /** "2 h 10 min" */
    static String span(long ms) {
        long m = Math.max(0, ms / 60000);
        if (m < 60) return m + " min";
        if (m < 48 * 60) return (m / 60) + " h" + (m % 60 == 0 ? "" : " " + (m % 60) + " min");
        return (m / 1440) + " days";
    }

    String describe(double cabin, long now) {
        return String.format(Locale.US, "parked %s, cabin ≈%.0f °C", span(parkedMs(now)), cabin);
    }
}
