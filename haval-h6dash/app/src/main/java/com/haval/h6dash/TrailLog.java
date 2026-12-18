package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Off-road runs (driver's ask, 2026-12-18). A run is on while a track is recording or an off-road mode
 * (SNOW, SAND, OFFROAD) is picked, and ends five minutes after both stop or when the engine goes off. It
 * keeps distance, climb and descent, highest and lowest point, steepest pitch and roll, wheel-spin moments
 * and the hardest the rear axle was clutched in. The last ten runs are kept.
 * Also the sun: sunrise, sunset and the end of usable light at the car's position, worked out offline.
 */
final class TrailLog {
    static final long END_AFTER_MS = 5 * 60000;
    static final double CLIMB_STEP_M = 3;
    static final int KEEP = 10;

    static final class Run {
        long start, end;
        double km, climb, descent, maxAlt = Double.NaN, minAlt = Double.NaN, maxPitch, maxRoll, maxCoupling;
        int spins;
        long minutes() { return Math.max(0, ((end > 0 ? end : System.currentTimeMillis()) - start) / 60000); }
        JSONObject json() throws Exception {
            JSONObject o = new JSONObject().put("s", start).put("e", end).put("km", km).put("up", climb).put("dn", descent)
                    .put("pi", maxPitch).put("ro", maxRoll).put("sp", spins).put("cp", maxCoupling);
            if (!Double.isNaN(maxAlt)) o.put("hi", maxAlt).put("lo", minAlt);
            return o;
        }
        static Run of(JSONObject o) {
            Run r = new Run();
            r.start = o.optLong("s"); r.end = o.optLong("e"); r.km = o.optDouble("km", 0); r.climb = o.optDouble("up", 0);
            r.descent = o.optDouble("dn", 0); r.maxAlt = o.optDouble("hi", Double.NaN); r.minAlt = o.optDouble("lo", Double.NaN);
            r.maxPitch = o.optDouble("pi", 0); r.maxRoll = o.optDouble("ro", 0); r.spins = o.optInt("sp"); r.maxCoupling = o.optDouble("cp", 0);
            return r;
        }
    }

    private static TrailLog instance;
    static synchronized TrailLog get(Context c) {
        if (instance == null) instance = new TrailLog(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    volatile Run run;
    final List<Run> past = new ArrayList<Run>();
    private long lastActive;
    private double altRef = Double.NaN, lastLat = Double.NaN, lastLon = Double.NaN;
    private boolean spinWas;

    private TrailLog(Context c) {
        ctx = c;
        try {
            JSONArray a = new JSONArray(prefs().getString("trail.runs", "[]"));
            for (int i = 0; i < a.length(); i++) past.add(Run.of(a.getJSONObject(i)));
        } catch (Throwable t) { Log.w(Pal.TAG, "trail log: " + t); }
    }

    SharedPreferences prefs() { return ctx.getSharedPreferences("h6dash", Context.MODE_PRIVATE); }

    static boolean offRoadMode(int m) { return m == 2 || m == 4 || m == 10; }   // SNOW, SAND, OFFROAD

    /** Once a second from the car's poll loop. */
    synchronized void step(Car c, long now) {
        if (c.demo) return;
        boolean engine = Auto.running(c);
        boolean active = engine && (TrackRecorder.get(ctx).on() || offRoadMode(c.driveMode));
        if (active) lastActive = now;
        if (run == null) {
            if (!active) return;
            run = new Run(); run.start = now;
            altRef = c.altM; lastLat = lastLon = Double.NaN;
            Log.i(Pal.TAG, "trail log: run started");
        }
        if (!engine || now - lastActive > END_AFTER_MS) { finish(now); return; }
        Run r = run;
        boolean fix = !Double.isNaN(c.lat) && now - c.fixAt < 3000;
        if (fix) {
            if (!Double.isNaN(lastLat)) {
                double d = TrackRecorder.metres(lastLat, lastLon, c.lat, c.lon);
                if (d >= 5) { r.km += d / 1000; lastLat = c.lat; lastLon = c.lon; }
            } else { lastLat = c.lat; lastLon = c.lon; }
            double a = c.altM;
            if (!Double.isNaN(a)) {
                r.maxAlt = Double.isNaN(r.maxAlt) ? a : Math.max(r.maxAlt, a);
                r.minAlt = Double.isNaN(r.minAlt) ? a : Math.min(r.minAlt, a);
                if (Double.isNaN(altRef)) altRef = a;
                if (a - altRef >= CLIMB_STEP_M) { r.climb += a - altRef; altRef = a; }
                else if (altRef - a >= CLIMB_STEP_M) { r.descent += altRef - a; altRef = a; }
            }
        }
        if (!Double.isNaN(c.pitch)) r.maxPitch = Math.max(r.maxPitch, Math.abs(c.pitch));
        if (!Double.isNaN(c.roll)) r.maxRoll = Math.max(r.maxRoll, Math.abs(c.roll));
        if (!Double.isNaN(c.coupling)) r.maxCoupling = Math.max(r.maxCoupling, c.coupling);
        boolean spin = false;
        try { for (double s : c.wheelSpin()) spin |= s > 0; } catch (Throwable ignore) {}
        if (spin && !spinWas) r.spins++;
        spinWas = spin;
    }

    private void finish(long now) {
        Run r = run;
        run = null;
        if (r == null) return;
        r.end = now;
        if (r.km < 0.2 && r.minutes() < 3) return;   // nothing worth keeping
        past.add(0, r);
        while (past.size() > KEEP) past.remove(past.size() - 1);
        try {
            JSONArray a = new JSONArray();
            for (Run q : past) a.put(q.json());
            prefs().edit().putString("trail.runs", a.toString()).apply();
        } catch (Throwable t) { Log.w(Pal.TAG, "trail log: save " + t); }
        Log.i(Pal.TAG, String.format(java.util.Locale.US, "trail log: run saved, %.1f km, %.0f m up", r.km, r.climb));
    }

    // ---------------------------------------------------------------- the sun (NOAA's simplified equations)
    /**
     * Times (epoch ms) the sun crosses `elevDeg` on the day of `when`, rising and setting: {rise, set}.
     * NaN when it never does that day (polar day or night). -0.833° is sunrise/sunset, -6° civil dusk.
     */
    static double[] sun(long when, double lat, double lon, double elevDeg) {
        double jd = when / 86400000.0 + 2440587.5;
        double n = Math.round(jd - 2451545.0 + lon / 360.0);   // the local solar day: the noon nearest `when`
        double jStar = n - lon / 360.0;
        double m = (357.5291 + 0.98560028 * jStar) % 360;
        double mr = Math.toRadians(m);
        double cc = 1.9148 * Math.sin(mr) + 0.02 * Math.sin(2 * mr) + 0.0003 * Math.sin(3 * mr);
        double lam = Math.toRadians((m + cc + 180 + 102.9372) % 360);
        double transit = 2451545.0 + jStar + 0.0053 * Math.sin(mr) - 0.0069 * Math.sin(2 * lam);
        double dec = Math.asin(Math.sin(lam) * Math.sin(Math.toRadians(23.44)));
        double phi = Math.toRadians(lat);
        double cosW = (Math.sin(Math.toRadians(elevDeg)) - Math.sin(phi) * Math.sin(dec)) / (Math.cos(phi) * Math.cos(dec));
        if (cosW < -1 || cosW > 1) return new double[]{Double.NaN, Double.NaN};
        double w = Math.toDegrees(Math.acos(cosW));
        return new double[]{toMs(transit - w / 360), toMs(transit + w / 360)};
    }

    /** The sun's height above the horizon now, in degrees (same simplified NOAA sums as sun()). */
    static double sunElevation(long when, double lat, double lon) {
        if (Double.isNaN(lat) || Double.isNaN(lon)) return Double.NaN;
        double jd = when / 86400000.0 + 2440587.5;
        double n = Math.round(jd - 2451545.0 + lon / 360.0);
        double jStar = n - lon / 360.0;
        double m = (357.5291 + 0.98560028 * jStar) % 360;
        double mr = Math.toRadians(m);
        double cc = 1.9148 * Math.sin(mr) + 0.02 * Math.sin(2 * mr) + 0.0003 * Math.sin(3 * mr);
        double lam = Math.toRadians((m + cc + 180 + 102.9372) % 360);
        double transit = 2451545.0 + jStar + 0.0053 * Math.sin(mr) - 0.0069 * Math.sin(2 * lam);
        double dec = Math.asin(Math.sin(lam) * Math.sin(Math.toRadians(23.44)));
        double hour = Math.toRadians((jd - transit) * 360);   // hour angle: 0 at solar noon
        double phi = Math.toRadians(lat);
        return Math.toDegrees(Math.asin(Math.sin(phi) * Math.sin(dec) + Math.cos(phi) * Math.cos(dec) * Math.cos(hour)));
    }

    private static double toMs(double jd) { return (jd - 2440587.5) * 86400000.0; }
}
