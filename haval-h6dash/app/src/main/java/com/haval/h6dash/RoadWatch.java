package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The road under the car (driver's asks, 2026-12-18), from the head unit's motion sensor read fast:
 *  - pothole memory: a sharp vertical jolt on an otherwise smooth road asks on Home whether it was a speed
 *    bump or a pothole (driver, 2026-12-26: no longer added by themselves). The answer saves its GPS spot and
 *    direction, no answer in 20 s saves nothing; a speed bump warns only above 30 km/h; driving towards a saved one warns "Pothole ahead". A pothole passed three times without a
 *    jolt (fixed) is forgotten.
 *  - surface: smooth (tar) or rough (gravel) from how much the body shakes; the last smooth spot before a
 *    rough stretch is the way back to tar.
 *  - loose-surface advice: rough road or wheels spinning in a road mode suggests OFFROAD (a tap switches).
 *  - snapshots: a hard brake or big jolt saves the 30 s before and 10 s after (speed, g, steering, revs,
 *    gear, mode, place) as a CSV. The 360 cameras can't be photographed on this unit (no frame API).
 * The head unit's sensor follows the car's push poorly (G-meter, 2026-12-17), so the limits here are first
 * guesses: the "road:" log lines while driving are there to tune them.
 */
final class RoadWatch {
    // m/s² of vertical shake (gravity removed)
    static final double ROUGH_RMS = 0.9, SMOOTH_RMS = 0.6, POTHOLE = 4.0, BIG_JOLT = 9.0;
    static final double HARD_BRAKE_G = 0.55;
    static final double WARN_AHEAD_M = 250, WARN_SIDE_M = 10, MERGE_M = 25;
    /** Speed bumps warn only above this (driver, 2026-12-26). */
    static final double BUMP_KMH = 30;
    static final int MAX_POTHOLES = 3000, KEEP_EVENTS = 20;
    static final String K_WARN = "road.warn", K_SOUND = "road.sound";

    static final class Pothole {
        double lat, lon, heading; int hits, misses; long at;
        /** A speed bump: only warned about above BUMP_KMH, and never forgotten by itself (taken slowly it gives no jolt). */
        boolean bump;
        /** Added by hand on Home (perhaps dodged every time), so never forgotten by itself either. */
        boolean own;
        String name() { return bump ? "Speed bump" : "Pothole"; }
        String line() { return String.format(Locale.US, "%.6f,%.6f,%.0f,%d,%d,%d,%d,%d", lat, lon, heading, hits, misses, at, bump ? 1 : 0, own ? 1 : 0); }
    }
    static final class Event { long t; String kind, file; double kmh, peak, lat = Double.NaN, lon = Double.NaN; }

    private static RoadWatch instance;
    static synchronized RoadWatch get(Context c) {
        if (instance == null) instance = new RoadWatch(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private RoadWatch(Context c) { ctx = c; load(); }
    SharedPreferences prefs() { return ctx.getSharedPreferences("h6dash", Context.MODE_PRIVATE); }
    boolean warnOn() { return prefs().getBoolean(K_WARN, true); }
    boolean soundOn() { return prefs().getBoolean(K_SOUND, true); }

    // ---------------------------------------------------------------- the sensor, read fast
    private SensorManager sm;
    private Car car;
    private double sumSq; private int n; private double peak;   // this second's shake
    private final SensorEventListener l = new SensorEventListener() {
        public void onSensorChanged(SensorEvent e) {
            Car c = car;
            if (c == null || !c.haveGrav) return;
            float[] g = c.grav;
            double gm = Math.sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]);
            if (gm < 5) return;
            double v = (e.values[0] * g[0] + e.values[1] * g[1] + e.values[2] * g[2]) / gm - gm;   // along gravity
            synchronized (RoadWatch.this) { sumSq += v * v; n++; peak = Math.max(peak, Math.abs(v)); }
        }
        public void onAccuracyChanged(Sensor s, int a) {}
    };

    synchronized void start(Car c) {
        car = c;
        if (c.demo || sm != null) return;
        try {
            sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
            Sensor a = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (a == null || !sm.registerListener(l, a, SensorManager.SENSOR_DELAY_GAME)) { sm = null; L.i("road: no accelerometer"); }
        } catch (Throwable t) { sm = null; L.w("road: " + t); }
    }

    /** Only the Car that started the sensor feeds the road watch (screen and background service hand over). */
    boolean owner(Car c) { return car == c; }

    synchronized void stop(Car c) {
        if (car != c) return;
        try { if (sm != null) sm.unregisterListener(l); } catch (Throwable ignore) {}
        sm = null; car = null;
    }

    // ---------------------------------------------------------------- state the pages and header read
    volatile double rms = Double.NaN, lastPeak = Double.NaN;
    volatile boolean rough;
    volatile double tarLat = Double.NaN, tarLon = Double.NaN;
    volatile String alert;          // header banner text, or null
    volatile boolean alertTapSwitches;   // the banner is the loose-surface advice: a tap picks OFFROAD
    volatile double aheadM = Double.NaN;
    /** The pothole being warned about (the map draws it red), or null. */
    volatile Pothole ahead;
    /** Goes up each time the saved potholes change, so the map knows to redraw them. */
    volatile int changes;
    final List<Pothole> potholes = new ArrayList<Pothole>();
    final List<Event> events = new ArrayList<Event>();

    private final double[] rmsHist = new double[5];
    private int rmsAt, rmsN;
    private long secAt, roughSince, smoothSince, lastLog, adviceAt, adviceHiddenUntil, lastEventAt;
    private double smoothLat = Double.NaN, smoothLon = Double.NaN;
    private boolean spinWas;
    private final List<Long> spins = new ArrayList<Long>();
    private Pothole warned;
    private long warnedAt;
    /** Since the warning: whether the car got near the pothole, and the biggest jolt while near it. */
    private boolean warnedNear;
    private double warnedPeak;
    static final double NEAR_M = 30, PASSED_M = 15;
    static final long WARNED_MAX_MS = 180000;

    /** 4 Hz from the car's poll loop. */
    void tick(Car c, long now) {
        if (c.demo) return;
        sample(c, now);
        double v = c.speedKmh;
        boolean moving = !Double.isNaN(v) && v > 15;
        boolean fix = !Double.isNaN(c.lat) && now - c.fixAt < 3000;
        if (now - secAt < 1000) { eventStep(c, now); return; }
        secAt = now;
        double r, p;
        synchronized (this) { r = n > 0 ? Math.sqrt(sumSq / n) : Double.NaN; p = n > 0 ? peak : Double.NaN; sumSq = 0; n = 0; peak = 0; }
        if (Double.isNaN(r)) {
            // no motion-sensor readings this second: the car's own warnings still have to show (and clear)
            boolean was = alertUrgent;
            if (!carAlert(c, now) && was) { alert = null; alertTapSwitches = false; }
            return;
        }
        double before = avgRms();   // the road just before this second
        rmsHist[rmsAt++ % rmsHist.length] = r; rmsN++;
        rms = avgRms(); lastPeak = p;
        if (moving && now - lastLog > 10000) {
            lastLog = now;
            L.i(String.format(Locale.US, "road: rms=%.2f peak=%.2f kmh=%.0f %s", rms, p, v, rough ? "rough" : "smooth"));
        }

        // surface, with patience both ways (one bad patch isn't gravel)
        // Each run has to be unbroken: one jolt then ordinary tar (or standing still) mustn't count as gravel.
        if (moving && rms > ROUGH_RMS) { if (roughSince == 0) roughSince = now; } else roughSince = 0;
        if (moving && rms < SMOOTH_RMS) { if (smoothSince == 0) smoothSince = now; } else smoothSince = 0;
        if (!rough && roughSince > 0 && now - roughSince > 20000) {
            rough = true;
            if (!Double.isNaN(smoothLat)) { tarLat = smoothLat; tarLon = smoothLon; saveTar(); }
            L.i("road: rough surface" + (Double.isNaN(tarLat) ? "" : ", tar left behind"));
        } else if (rough && smoothSince > 0 && now - smoothSince > 30000) {
            rough = false;
            L.i("road: smooth again");
        }
        if (!rough && smoothSince > 0 && now - smoothSince > 60000 && !Double.isNaN(tarLat)) { tarLat = tarLon = Double.NaN; saveTar(); }
        if (!rough && moving && fix && rms < SMOOTH_RMS) { smoothLat = c.lat; smoothLon = c.lon; }

        // a pothole: one sharp jolt on a smooth road
        if (moving && fix && p > POTHOLE && before < SMOOTH_RMS && !rough) notePothole(c, now, p);
        // the snapshot: a hard brake or a big jolt
        boolean brake = !Double.isNaN(c.gLon) && c.gLon < -HARD_BRAKE_G;
        if (!Double.isNaN(v) && v > 15 && (brake || p > BIG_JOLT) && now - lastEventAt > 30000 && capture == null) {
            lastEventAt = now;
            beginEvent(c, now, brake ? "Hard brake" : "Big jolt", brake ? -c.gLon : p / 9.81);
        }

        // wheels spinning: moments in the last minute
        boolean spin = false;
        try { for (double s : c.wheelSpin()) spin |= s > 0; } catch (Throwable ignore) {}
        if (spin && !spinWas) spins.add(now);
        spinWas = spin;
        while (!spins.isEmpty() && now - spins.get(0) > 60000) spins.remove(0);

        updateAlert(c, now, fix);
    }

    private double avgRms() {
        int k = Math.min(rmsN, rmsHist.length);
        if (k == 0) return Double.NaN;
        double s = 0; for (int i = 0; i < k; i++) s += rmsHist[i];
        return s / k;
    }

    int spinsLastMinute() { return spins.size(); }

    static boolean roadMode(int m) { return m == 0 || m == 1 || m == 6; }   // NORMAL, SPORT, ECO

    // Handbrake on while driving, and hot brakes (2026-12-18): above potholes in the header, one beep each time.
    /** The header shows the alert in red (handbrake, hot brakes). */
    volatile boolean alertUrgent;
    private volatile boolean alertLeave;
    private boolean hotWarned, hotHidden;

    static final double BELT_KMH = 10;
    static final long BELT_MS = 5000;
    private long beltAt;
    private int beltsHidden, beltShown;

    /** The warnings that outrank the rest; true when one is showing. */
    private boolean carAlert(Car c, long now) {
        long left = Auto.leaveAt - now;
        if (Auto.leaveAt > 0 && left > 0) {
            alert = "Closing windows and sunroof in " + (left / 1000 + 1) + " s · tap to keep them open";
            alertTapSwitches = false; alertUrgent = false; alertLeave = true;
            return true;
        }
        alertLeave = false;
        // Seat belts (driver's pick 56, 2026-12-22): driving with one off for 5 s; a tap hides it until the belts change.
        int off = c.beltsOff == null ? 0 : c.beltsOff;
        if (off != beltsHidden) beltsHidden = 0;
        if (off == 0 || off == beltsHidden || Double.isNaN(c.speedKmh) || c.speedKmh < BELT_KMH) beltAt = 0;
        else {
            if (beltAt == 0) beltAt = now;
            if (now - beltAt >= BELT_MS) {
                alert = (off == 3 ? "Seat belts: driver and passenger" : off == 1 ? "Seat belt: driver" : "Seat belt: passenger") + " not fastened";
                alertTapSwitches = false; alertUrgent = true; beltShown = off;
                return true;
            }
        }
        beltShown = 0;
        // (no handbrake warning: the car's electric handbrake releases itself on driving off; driver, 2026-12-19)
        double t = c.brakeC;
        if (!Double.isNaN(t) && t >= Car.BRAKES_HOT_C && !hotHidden) {
            if (!hotWarned) { hotWarned = true; if (soundOn()) beep(); L.i("road: brakes hot, about " + Math.round(t) + " C"); }
            alert = (t >= Car.BRAKES_VERY_HOT_C ? "Brakes very hot" : "Brakes hot") + " ≈" + Math.round(t / 10) * 10 + " °C · shift down, let the engine brake";
            alertTapSwitches = false; alertUrgent = true;
            return true;
        }
        if (Double.isNaN(t) || t < Car.BRAKES_HOT_C - 50) hotWarned = hotHidden = false;
        alertUrgent = false;
        return false;
    }

    private void updateAlert(Car c, long now, boolean fix) {
        ahead = null;
        if (carAlert(c, now)) return;
        // pothole ahead, in the direction of travel and on this side of the road
        Pothole best = null; double bestD = Double.NaN;
        double v = c.speedKmh, hd = c.headingDeg;
        if (warnOn() && fix && !Double.isNaN(v) && v > 20 && !Double.isNaN(hd)) {
            synchronized (potholes) {
                for (Pothole q : potholes) {
                    if (q.bump && v <= BUMP_KMH) continue;
                    double dist = TrackRecorder.metres(c.lat, c.lon, q.lat, q.lon);
                    if (dist > WARN_AHEAD_M || dist < 5) continue;
                    double off = wrap(TrackRecorder.bearing(c.lat, c.lon, q.lat, q.lon) - hd);
                    if (Math.abs(off) > 60 || Math.abs(dist * Math.sin(Math.toRadians(off))) > WARN_SIDE_M) continue;
                    if (Math.abs(wrap(q.heading - hd)) > 50) continue;   // the other lane's
                    if (best == null || dist < bestD) { best = q; bestD = dist; }
                }
            }
        }
        // The one we warned about: judged once it's clearly behind the car, on the biggest jolt while near it
        // (not the second before the wheel gets there). Passed without a jolt: one miss; three, and more
        // misses than hits, and it's forgotten (fixed). Turned off before reaching it: no verdict.
        if (warned != null) {
            if (fix) {
                double wd = TrackRecorder.metres(c.lat, c.lon, warned.lat, warned.lon);
                if (wd < NEAR_M) warnedNear = true;
                if (warnedNear && !Double.isNaN(lastPeak)) warnedPeak = Math.max(warnedPeak, lastPeak);
                boolean behind = !Double.isNaN(hd) && Math.abs(wrap(TrackRecorder.bearing(c.lat, c.lon, warned.lat, warned.lon) - hd)) > 100;
                if (warnedNear && behind && wd > PASSED_M) {
                    if (!warned.bump && !warned.own && !(warnedPeak > POTHOLE / 2)) {
                        warned.misses++;
                        if (warned.misses >= 3 && warned.misses > warned.hits) { synchronized (potholes) { potholes.remove(warned); } L.i("road: pothole forgotten (passed without a jolt)"); }
                        savePotholes();
                    }
                    warned = null;
                } else if (wd > WARN_AHEAD_M + 50 || now - warnedAt > WARNED_MAX_MS) warned = null;
            } else if (now - warnedAt > WARNED_MAX_MS) warned = null;
        }
        aheadM = bestD;
        ahead = best;
        if (best != null) {
            if (best != warned) { warned = best; warnedAt = now; warnedNear = false; warnedPeak = 0; if (soundOn()) beep(); }
            alert = best.name() + " ahead · " + (Math.round(bestD / 10) * 10) + " m" + (!best.bump && best.hits > 1 ? " (hit " + best.hits + " times)" : "");
            alertTapSwitches = false;
            return;
        }
        // loose surface in a road mode
        boolean loose = rough || spins.size() >= 3;
        int m = c.driveMode;
        if (loose && roadMode(m) && !Double.isNaN(v) && v > 10 && now > adviceHiddenUntil) {
            if (adviceAt == 0) adviceAt = now;
            if (now - adviceAt > 20000) { adviceHiddenUntil = now + 10 * 60000; adviceAt = 0; alert = null; return; }   // shown 20 s, then quiet 10 min
            alert = (spins.size() >= 3 ? "Wheels slipping" : "Loose surface") + ": tap for OFFROAD mode";
            alertTapSwitches = true;
            return;
        }
        adviceAt = 0;
        alert = null; alertTapSwitches = false;
    }

    /** The header banner was tapped. */
    void alertTapped(Car c) {
        if (alertLeave) { Auto.leaveCancel(); alert = null; alertLeave = false; return; }
        if (beltShown != 0) { beltsHidden = beltShown; beltShown = 0; beltAt = 0; alert = null; alertUrgent = false; return; }
        // hot brakes: a tap hides it until they've cooled (the handbrake warning comes back while it's on)
        if (alertUrgent && alert != null && alert.startsWith("Brakes")) { hotHidden = true; alert = null; alertUrgent = false; return; }
        if (alertTapSwitches) c.controls.setting("Drive mode OFFROAD", Car.F_DRIVE_MODE, 10);
        adviceHiddenUntil = System.currentTimeMillis() + 10 * 60000;
        alert = null; alertTapSwitches = false;
    }

    static double wrap(double a) { a %= 360; if (a > 180) a -= 360; if (a < -180) a += 360; return a; }

    private void beep() { Beep.warn(); }

    // ---------------------------------------------------------------- potholes
    private void notePothole(Car c, long now, double p) {
        Pothole hit = null;
        synchronized (potholes) {
            for (Pothole q : potholes) if (TrackRecorder.metres(c.lat, c.lon, q.lat, q.lon) < MERGE_M && (Double.isNaN(c.headingDeg) || Math.abs(wrap(q.heading - c.headingDeg)) < 50)) { hit = q; break; }
            if (hit == null) {
                // not a saved one: ask, unless it's being asked about now
                dropOld(now);
                if (near(asks, c)) return;
                hit = new Pothole(); hit.lat = c.lat; hit.lon = c.lon; hit.heading = Double.isNaN(c.headingDeg) ? 0 : c.headingDeg;
                hit.hits = 1; hit.at = now;
                asks.add(hit);
                while (asks.size() > MAX_ASKS) asks.remove(0);
                L.i(String.format(Locale.US, "road: jolt (%.1f m/s²), asking what it was", p));
                return;
            }
            hit.hits++; hit.at = now;
        }
        L.i(String.format(Locale.US, "road: %s (%.1f m/s², %d hits)", hit.name(), p, hit.hits));
        savePotholes();
    }

    // Jolts waiting for the driver to say what they were. Under potholes' lock.
    static final int MAX_ASKS = 3;
    static final long ASK_MS = 20000;
    private final List<Pothole> asks = new ArrayList<Pothole>();
    private void dropOld(long now) { while (!asks.isEmpty() && now - asks.get(0).at >= ASK_MS) asks.remove(0); }
    private static boolean near(List<Pothole> l, Car c) { return near(l, c.lat, c.lon, c.headingDeg); }
    private static boolean near(List<Pothole> l, double lat, double lon, double hd) {
        for (Pothole q : l) if (TrackRecorder.metres(lat, lon, q.lat, q.lon) < MERGE_M && (Double.isNaN(hd) || Math.abs(wrap(q.heading - hd)) < 50)) return true;
        return false;
    }
    /** How long ago the pothole was when the driver's finger gets to the card. */
    static final double REACT_S = 3;
    /**
     * The alerts card was tapped to add one by hand, dodged or not felt (driver, 2026-12-26): asked about like a jolt,
     * where the car was REACT_S ago. Returns why not, or null.
     */
    String addHere(Car c, long now) {
        if (Double.isNaN(c.lat) || !c.gpsFresh()) return "No GPS fix right now";
        if (Double.isNaN(c.headingDeg)) return "No direction yet: drive a little first";
        double v = c.speedOrGps(), back = Double.isNaN(v) ? 0 : v / 3.6 * REACT_S, h = Math.toRadians(c.headingDeg);
        Pothole q = new Pothole();
        q.lat = c.lat - back * Math.cos(h) / 111195; q.lon = c.lon - back * Math.sin(h) / (111195 * Math.cos(Math.toRadians(c.lat)));
        q.heading = c.headingDeg; q.at = now; q.own = true;
        synchronized (potholes) {
            if (near(potholes, q.lat, q.lon, q.heading)) return "This one is already saved";
            asks.add(q);
            while (asks.size() > MAX_ASKS) asks.remove(0);
        }
        return null;
    }
    /** Tapped away: nothing saved. */
    void dismiss(Pothole q) { synchronized (potholes) { asks.remove(q); } }
    /** The newest jolt to ask about, or null. Not answered in 20 s: dropped, nothing saved (driver, 2026-12-26). */
    Pothole asking(long now) {
        synchronized (potholes) { dropOld(now); return asks.isEmpty() ? null : asks.get(asks.size() - 1); }
    }
    void answer(Pothole q, boolean bump) {
        synchronized (potholes) {
            if (!asks.remove(q)) return;
            q.bump = bump;
            if (potholes.size() >= MAX_POTHOLES) potholes.remove(0);
            potholes.add(q);
        }
        L.i("road: " + (bump ? "a speed bump" : "a pothole") + ", saved");
        savePotholes();
    }

    /** One pothole off the list (Road page, or tapped on the map), and back again (Undo). */
    void forget(Pothole q) {
        synchronized (potholes) { if (!potholes.remove(q)) return; }
        if (ahead == q) { ahead = null; aheadM = Double.NaN; }
        L.i("road: pothole removed by the driver");
        savePotholes();
    }
    void restore(Pothole q) {
        synchronized (potholes) { if (potholes.contains(q)) return; potholes.add(q); }
        savePotholes();
    }

    void clearPotholes() { synchronized (potholes) { potholes.clear(); asks.clear(); } savePotholes(); }

    private File file(String name) { return new File(ctx.getFilesDir(), name); }

    private void savePotholes() {
        changes++;
        StringBuilder b = new StringBuilder();
        synchronized (potholes) { for (Pothole q : potholes) b.append(q.line()).append('\n'); }
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file("potholes.txt")), "UTF-8")) { w.write(b.toString()); }
        catch (Throwable t) { L.w("road: save " + t); }
    }

    private void load() {
        read();
        file("notpotholes.txt").delete();   // the spots answered No in 1.32 and 1.33: asked again, they may be speed bumps
        SharedPreferences p = prefs();
        tarLat = p.getFloat("road.tar.lat", Float.NaN); tarLon = p.getFloat("road.tar.lon", Float.NaN);
        loadEvents(p);
    }
    private void read() {
        try {
            File f = file("potholes.txt");
            if (f.exists()) for (String s : new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").split("\n")) {
                String[] a = s.split(",");
                if (a.length < 6) continue;
                Pothole q = new Pothole();
                q.lat = Double.parseDouble(a[0]); q.lon = Double.parseDouble(a[1]); q.heading = Double.parseDouble(a[2]);
                q.hits = Integer.parseInt(a[3]); q.misses = Integer.parseInt(a[4]); q.at = Long.parseLong(a[5]);
                q.bump = a.length > 6 && a[6].trim().equals("1");   // saved before 1.34: potholes
                q.own = a.length > 7 && a[7].trim().equals("1");
                potholes.add(q);
            }
        } catch (Throwable t) { L.w("road: load " + t); }
    }
    private void loadEvents(SharedPreferences p) {
        try {
            JSONArray a = new JSONArray(p.getString("road.events", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Event e = new Event();
                e.t = o.optLong("t"); e.kind = o.optString("k"); e.file = o.optString("f"); e.kmh = o.optDouble("v", Double.NaN);
                e.peak = o.optDouble("g", Double.NaN); e.lat = o.optDouble("la", Double.NaN); e.lon = o.optDouble("lo", Double.NaN);
                events.add(e);
            }
        } catch (Throwable t) { L.w("road: events " + t); }
    }

    private void saveTar() {
        prefs().edit().putFloat("road.tar.lat", (float) tarLat).putFloat("road.tar.lon", (float) tarLon).apply();
    }

    // ---------------------------------------------------------------- snapshots (the 30 s before, 10 s after)
    private static final int RING = 160;   // 40 s at 4 Hz
    private final String[] ring = new String[RING];
    private int ringAt;
    private long lastSample;
    private List<String> capture;
    private long captureEnd;
    private Event pending;
    static final String HEADER = "time,kmh,g_along,g_across,steer_deg,rpm,gear,mode,lat,lon,shake,brake,pedal_pct,torque_nm,handbrake";

    private void sample(Car c, long now) {
        if (now - lastSample < 230) return;
        lastSample = now;
        String row = String.format(Locale.US, "%s,%.1f,%.2f,%.2f,%.0f,%.0f,%d,%d,%.6f,%.6f,%.2f,%d,%.0f,%.0f,%d",
                new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date(now)), c.speedKmh, c.gLon, c.gLat, c.steerDeg,
                c.rpm, c.dctGear, c.driveMode, c.lat, c.lon, lastPeak, c.brakeOn, c.pedalPct, c.torqueNm, c.handbrake);
        ring[ringAt++ % RING] = row;
        if (capture != null) capture.add(row);
    }

    private void beginEvent(Car c, long now, String kind, double g) {
        List<String> pre = new ArrayList<String>();
        for (int i = Math.max(0, ringAt - 120); i < ringAt; i++) if (ring[i % RING] != null) pre.add(ring[i % RING]);
        capture = pre; captureEnd = now + 10000;
        Event e = new Event();
        e.t = now; e.kind = kind; e.kmh = c.speedKmh; e.peak = g;
        if (!Double.isNaN(c.lat) && now - c.fixAt < 5000) { e.lat = c.lat; e.lon = c.lon; }
        pending = e;
        L.i(String.format(Locale.US, "road: %s at %.0f km/h (%.2f g), saving the 40 s around it", kind, c.speedKmh, g));
    }

    private void eventStep(Car c, long now) {
        if (capture == null || now < captureEnd) return;
        Event e = pending;
        List<String> rows = capture;
        capture = null; pending = null;
        try {
            File dir = new File(baseDir(), "events");
            dir.mkdirs();
            File f = new File(dir, "event-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date(e.t)) + ".csv");
            try (Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8")) {
                w.write("# " + e.kind + String.format(Locale.US, " at %.0f km/h, %.2f g", e.kmh, e.peak) + "\n" + HEADER + "\n");
                for (String r : rows) w.write(r + "\n");
            }
            e.file = f.getName();
        } catch (Throwable t) { L.w("road: event file " + t); }
        synchronized (events) {
            events.add(0, e);
            // the snapshot files of dropped events go too, so the folder doesn't grow forever
            while (events.size() > KEEP_EVENTS) {
                Event old = events.remove(events.size() - 1);
                if (old.file != null && !old.file.isEmpty()) new File(new File(baseDir(), "events"), old.file).delete();
            }
        }
        saveEvents();
    }

    private File baseDir() {
        File b = null;
        try { b = ctx.getExternalFilesDir(null); } catch (Throwable ignore) {}
        return b == null ? ctx.getFilesDir() : b;
    }

    private void saveEvents() {
        try {
            JSONArray a = new JSONArray();
            synchronized (events) {
                for (Event e : events) {
                    JSONObject o = new JSONObject().put("t", e.t).put("k", e.kind).put("f", e.file == null ? "" : e.file);
                    if (!Double.isNaN(e.kmh)) o.put("v", e.kmh);
                    if (!Double.isNaN(e.peak)) o.put("g", e.peak);
                    if (!Double.isNaN(e.lat)) o.put("la", e.lat).put("lo", e.lon);
                    a.put(o);
                }
            }
            prefs().edit().putString("road.events", a.toString()).apply();
        } catch (Throwable t) { L.w("road: save events " + t); }
    }
}
