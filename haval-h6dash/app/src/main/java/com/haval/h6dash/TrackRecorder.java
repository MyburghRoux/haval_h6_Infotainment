package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Track recorder (driver's ask, 2026-12-17): the route by GPS with altitude, a point every 10 m or
 * 30 s, written as GPX (opens in Google Earth, Gaia, OsmAnd, ...) in the app's files/tracks folder.
 * Recording stays on across restarts until switched off. While recording, it gives the way back:
 * distance and direction to where the track started.
 */
final class TrackRecorder {
    static final double MIN_STEP_M = 10;
    static final long MAX_GAP_MS = 30000;
    static final int MAX_POINTS = 50000;
    static final String K_ON = "track.on";

    static final class Pt { final double lat, lon, alt; final long t; Pt(double la, double lo, double a, long t) { lat = la; lon = lo; alt = a; this.t = t; } }

    private static TrackRecorder instance;
    static synchronized TrackRecorder get(Context c) {
        if (instance == null) instance = new TrackRecorder(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    final List<Pt> pts = new ArrayList<Pt>();
    /** Metres along the track to each point (for the way back along the path). */
    private final List<Double> cum = new ArrayList<Double>();
    double km;
    private File file;
    private Writer w;
    private long lastStep;

    private TrackRecorder(Context c) { ctx = c; }

    SharedPreferences prefs() { return ctx.getSharedPreferences("h6dash", Context.MODE_PRIVATE); }
    boolean on() { return prefs().getBoolean(K_ON, false); }

    synchronized void setOn(boolean on) {
        prefs().edit().putBoolean(K_ON, on).apply();
        if (!on) close();
        else { pts.clear(); cum.clear(); km = 0; tail = null; }
        L.i("track: recording " + (on ? "on" : "off"));
    }

    private Pt tail;

    synchronized void step(Car c, long now) {
        if (c.demo || !on() || now - lastStep < 900) return;
        lastStep = now;
        if (Double.isNaN(c.lat) || now - c.fixAt > 5000) return;
        // The last point written, kept apart from pts: past MAX_POINTS the list stops growing, but distance
        // must still be measured from where the car last was, not from the last point kept.
        Pt last = tail != null ? tail : pts.isEmpty() ? null : pts.get(pts.size() - 1);
        double d = last == null ? 0 : metres(last.lat, last.lon, c.lat, c.lon);
        if (last != null && d < MIN_STEP_M && now - last.t < MAX_GAP_MS) return;
        Pt p = new Pt(c.lat, c.lon, c.altM, now);
        if (pts.size() < MAX_POINTS) { pts.add(p); cum.add(cum.isEmpty() ? 0 : cum.get(cum.size() - 1) + d); }
        tail = p;
        km += d / 1000;
        write(p);
    }

    /** Metres between two points (haversine). */
    static double metres(double la1, double lo1, double la2, double lo2) {
        double r = 6371000, p1 = Math.toRadians(la1), p2 = Math.toRadians(la2);
        double dp = p2 - p1, dl = Math.toRadians(lo2 - lo1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** Compass bearing from the first point to the second, degrees 0..360. */
    static double bearing(double la1, double lo1, double la2, double lo2) {
        double p1 = Math.toRadians(la1), p2 = Math.toRadians(la2), dl = Math.toRadians(lo2 - lo1);
        double y = Math.sin(dl) * Math.cos(p2), x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    /**
     * The way back along the recorded path (driver's ask, 2026-12-18): the point to steer for (about 40 m
     * back along the track from the nearest point, or the nearest point itself when more than 60 m off the
     * path) and, in out[0], the metres left to the start along the path.
     */
    static final double LOOK_BACK_M = 40, OFF_PATH_M = 60;
    synchronized Pt backTarget(double lat, double lon, double[] out) {
        if (pts.size() < 2) return null;
        int best = 0; double bd = Double.MAX_VALUE;
        for (int i = 0; i < pts.size(); i++) {
            double d = metres(lat, lon, pts.get(i).lat, pts.get(i).lon);
            if (d < bd) { bd = d; best = i; }
        }
        out[0] = cum.get(best) + bd;
        if (bd > OFF_PATH_M) return pts.get(best);   // off the path: back to it first
        int j = best;
        while (j > 0 && cum.get(best) - cum.get(j) < LOOK_BACK_M) j--;
        return pts.get(j);
    }

    /** The file being written now, or null. */
    synchronized File recording() { return w == null ? null : file; }
    synchronized Pt start() { return pts.isEmpty() ? null : pts.get(0); }
    synchronized List<Pt> snapshot() { return new ArrayList<Pt>(pts); }

    private void write(Pt p) {
        try {
            if (w == null) {
                File base = null;
                try { base = ctx.getExternalFilesDir(null); } catch (Throwable ignore) {}
                if (base == null) base = ctx.getFilesDir();
                File dir = new File(base, "tracks");
                dir.mkdirs();
                file = new File(dir, "track-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".gpx");
                w = new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
                w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"H6 Dash\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>"
                        + file.getName() + "</name><trkseg>\n");
            }
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            w.write(String.format(Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\">%s<time>%s</time></trkpt>\n", p.lat, p.lon,
                    Double.isNaN(p.alt) ? "" : String.format(Locale.US, "<ele>%.0f</ele>", p.alt), iso.format(new Date(p.t))));
            w.flush();
        } catch (Throwable t) { L.w("track: " + t); }
    }

    /** Ends the GPX file (a file cut off by a crash still opens in most apps). */
    private void close() {
        try { if (w != null) { w.write("</trkseg></trk>\n</gpx>\n"); w.close(); L.i("track: saved " + pts.size() + " points to " + file); } }
        catch (Throwable t) { L.w("track: close " + t); }
        w = null;
    }

    /** Saved tracks, newest first. */
    File[] files() {
        File base = null;
        try { base = ctx.getExternalFilesDir(null); } catch (Throwable ignore) {}
        if (base == null) base = ctx.getFilesDir();
        File[] f = new File(base, "tracks").listFiles();
        if (f == null) return new File[0];
        java.util.Arrays.sort(f, new java.util.Comparator<File>() { public int compare(File a, File b) { return b.getName().compareTo(a.getName()); } });
        return f;
    }
}
