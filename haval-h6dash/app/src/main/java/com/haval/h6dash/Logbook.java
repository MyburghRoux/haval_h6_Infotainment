package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Logbook and fuel costs (driver's ask, 2026-12-17).
 *
 * A drive runs from engine on to engine off (off for 60 s, so a stall or a quick restart stays one
 * drive). Each records start and end time, distance (from the car's speed), fuel used (drops in the
 * tank's litres), where it started and ended (GPS, rounded to about 100 m) and a business/private
 * tag for a tax logbook. A rise of 3 L or more while standing is a refuel. Cost = litres x the price
 * per litre the driver enters. One per process: the screen's car and the background service's car
 * both feed it, and it does its own timing, so a drive is never counted twice.
 *
 * Stored in the app's private files (logbook.json); "Export" writes a CSV for SARS-style logbooks.
 */
final class Logbook {
    static final long OFF_MS = 60000, SAVE_MS = 30000;
    static final double MIN_KM = 0.2, REFUEL_L = 3;
    static final int MAX_DRIVES = 2000;
    static final String K_PRICE = "fuel.price";

    static final class Drive {
        long start, end;
        double km, litres = 0, maxKmh;
        double lat0 = Double.NaN, lon0 = Double.NaN, lat1 = Double.NaN, lon1 = Double.NaN;
        boolean business, open;
        double price;   // per litre when driven; 0 = not set

        double cost() { return price > 0 ? litres * price : Double.NaN; }
        double per100() { return km >= 5 && litres >= 0.3 ? litres / km * 100 : Double.NaN; }
        long minutes() { return Math.max(0, (end - start) / 60000); }

        JSONObject json() throws Exception {
            JSONObject o = new JSONObject();
            o.put("s", start).put("e", end).put("km", r3(km)).put("l", r3(litres)).put("max", Math.round(maxKmh))
             .put("b", business).put("open", open).put("p", price);
            if (!Double.isNaN(lat0)) o.put("la0", lat0).put("lo0", lon0);
            if (!Double.isNaN(lat1)) o.put("la1", lat1).put("lo1", lon1);
            return o;
        }
        static Drive of(JSONObject o) {
            Drive d = new Drive();
            d.start = o.optLong("s"); d.end = o.optLong("e"); d.km = o.optDouble("km", 0); d.litres = o.optDouble("l", 0);
            d.maxKmh = o.optDouble("max", 0); d.business = o.optBoolean("b"); d.open = o.optBoolean("open"); d.price = o.optDouble("p", 0);
            d.lat0 = o.optDouble("la0", Double.NaN); d.lon0 = o.optDouble("lo0", Double.NaN);
            d.lat1 = o.optDouble("la1", Double.NaN); d.lon1 = o.optDouble("lo1", Double.NaN);
            return d;
        }
    }

    static final class Refuel {
        long at; double litres, price;
        /** When the gauge last added to it (not saved): the pump-slip question waits for it to settle. */
        transient long grewAt;
        double cost() { return price > 0 ? litres * price : Double.NaN; }
    }

    private static Logbook instance;
    static synchronized Logbook get(Context c) {
        if (instance == null) instance = new Logbook(c.getApplicationContext());
        return instance;
    }
    /** For tests: start from an empty book in the given folder. */
    static synchronized Logbook fresh(Context c, File dir) { instance = new Logbook(c.getApplicationContext(), dir); return instance; }

    private final Context ctx;
    private final File file;
    final List<Drive> drives = new ArrayList<Drive>();
    final List<Refuel> refuels = new ArrayList<Refuel>();
    private Drive cur;
    private long lastStep, lastOn, lastSave;
    private double[] standSense;
    private double lastFuelL = Double.NaN, standFuelL = Double.NaN, lowFuelL = Double.NaN;
    /** Recent consumption for the car's range (refreshed after each drive and on load). */
    volatile double recent = Double.NaN;

    private Logbook(Context c) { this(c, c.getFilesDir()); }
    private Logbook(Context c, File dir) {
        ctx = c;
        file = new File(dir, "logbook.json");
        load();
    }

    SharedPreferences prefs() { return ctx.getSharedPreferences("h6dash", Context.MODE_PRIVATE); }
    double price() { return prefs().getFloat(K_PRICE, 0f); }
    void setPrice(double p) { prefs().edit().putFloat(K_PRICE, (float) Math.max(0, Math.min(100, p))).apply(); }

    /** Once a second or so from a car's poll loop. */
    /** The fill-up of the current stop, while the gauge is still settling. */
    private Refuel standRefuel;
    /**
     * A fill-up the gauge saw, not in the log yet (driver, 2026-12-21: "don't auto add, rather flash the trips
     * tab and ask"; the gauge said 18.9 L for a R300, 12 L fill). It goes in only when the driver says yes and
     * gives the rand amount and price from the pump. Not saved: a restart forgets it.
     */
    volatile Refuel seen;

    synchronized void step(Car c, long now) {
        if (c.demo || now - lastStep < 900) return;
        if (Double.isNaN(recent) && !drives.isEmpty()) recent = recentPer100();
        c.recentPer100 = recent;
        double dt = lastStep == 0 ? 0 : Math.min(5, (now - lastStep) / 1000.0);
        lastStep = now;
        boolean on = Auto.running(c);
        double v = c.speedKmh, fuel = c.fuelSettled(now) ? c.fuelLSmooth : Double.NaN;   // smoothed (Car.smoothFuel), and only once it can be trusted
        if (on) {
            lastOn = now;
            if (cur == null) {
                // carry on a drive that was cut off (app closed) less than OFF_MS ago
                Drive last = drives.isEmpty() ? null : drives.get(drives.size() - 1);
                if (last != null && last.open && now - last.end < OFF_MS) cur = last;
                else {
                    // Drives cut off without an engine-off pass (the unit shut down first) are closed now, so they
                    // count in the totals and economy again; too-short ones go, as finish() would have done.
                    for (int i = drives.size() - 1; i >= 0; i--) {
                        Drive o = drives.get(i);
                        if (!o.open) continue;
                        o.open = false;
                        if (o.km < MIN_KM) drives.remove(i);
                        L.i("logbook: closed a drive that was cut off");
                    }
                    recent = recentPer100();
                    cur = new Drive(); cur.start = now; cur.open = true; cur.price = price(); lowFuelL = Double.NaN;
                    drives.add(cur);
                    while (drives.size() > MAX_DRIVES) drives.remove(0);
                    L.i("logbook: drive started");
                }
            }
            cur.end = now;
            if (Double.isNaN(cur.lat0) && fixFresh(c, now)) { cur.lat0 = round(c.lat); cur.lon0 = round(c.lon); }
            if (fixFresh(c, now)) { cur.lat1 = round(c.lat); cur.lon1 = round(c.lon); }
            if (!Double.isNaN(v)) { cur.km += v * dt / 3600.0; cur.maxKmh = Math.max(cur.maxKmh, v); }
            // The engine's fuel flow (dongle) counts every drop, idling too; the tank level only moves a whole
            // litre at a time on this car. Without the flow: new lows of the tank level only, as before.
            double flow = !Double.isNaN(c.rpm) && c.rpm > 300 ? c.fuelLh : Double.NaN;
            if (!Double.isNaN(flow) && flow >= 0 && flow < 100) {
                cur.litres += flow * dt / 3600.0;
                if (!Double.isNaN(fuel)) lowFuelL = Double.isNaN(lowFuelL) ? fuel : Math.min(lowFuelL, fuel);
            } else if (!Double.isNaN(fuel)) {
                if (Double.isNaN(lowFuelL) || fuel > lowFuelL + REFUEL_L) lowFuelL = fuel;   // start, or a fill-up
                else if (fuel < lowFuelL) {
                    double drop = lowFuelL - fuel;
                    if (drop < 2) cur.litres += drop;   // bigger jumps are gauge noise
                    lowFuelL = fuel;
                }
            }
        } else if (cur != null && now - lastOn > OFF_MS) {
            finish(now);
        }
        // refuel: litres up by REFUEL_L or more while standing still (gauge settles over a minute or two)
        boolean standing = Double.isNaN(v) || v < 1;
        if (!Double.isNaN(fuel)) {
            if (!standing) { standFuelL = Double.NaN; standRefuel = null; }
            else if (Double.isNaN(standFuelL) || fuel < standFuelL) { standFuelL = fuel; standSense = c.fuelSense.now(); }
            // the gauge went up: fuel only if a sensor in the tank moved too (2026-12-22; it asked about fill-ups that never were)
            else if (fuel - standFuelL >= REFUEL_L && c.fuelSense.movedSince(standSense)) {
                // The gauge climbs in steps while it settles: every step of one stop adds to the same fill-up.
                Refuel r = standRefuel != null && now - standRefuel.grewAt < 15 * 60000L ? standRefuel : null;
                if (r == null) {
                    r = new Refuel(); r.at = now; r.price = price();
                    standRefuel = r;
                    if (loggedAround(now)) L.i("logbook: that fill-up is in the log already, not asking");
                    else seen = r;
                }
                r.litres += fuel - standFuelL;
                r.grewAt = now;
                L.i(String.format(Locale.US, "logbook: gauge saw about %.1f L go in (asking the driver)", r.litres));
                standFuelL = fuel; standSense = c.fuelSense.now();
            }
            lastFuelL = fuel;
        }
        if (now - lastSave > SAVE_MS) save();
    }

    /** L/100 km over the newest drives adding up to about 400 km (at least 50 km), or NaN. */
    synchronized double recentPer100() {
        double km = 0, l = 0;
        for (int i = drives.size() - 1; i >= 0 && km < 400; i--) {
            Drive d = drives.get(i);
            if (d.open) continue;
            km += d.km; l += d.litres;
        }
        return km >= 50 && l >= 3 ? Math.max(3, Math.min(40, l / km * 100)) : Double.NaN;
    }

    /** Distance and litres driven between two times (whole drives that started in it). */
    synchronized double[] between(long from, long to) {
        double km = 0, l = 0;
        for (Drive d : drives) if (d.start >= from && d.start < to) { km += d.km; l += d.litres; }
        return new double[]{km, l};
    }

    /** Correct a fill-up from the pump slip: litres and price per litre (0 keeps what's there). */
    synchronized void editRefuel(Refuel r, double litres, double price) {
        if (litres > 0) r.litres = litres;
        if (price > 0) r.price = price;
        save();
    }

    /** Take a fill-up out of the log (one the driver says is wrong). */
    synchronized void deleteRefuel(Refuel r) {
        if (refuels.remove(r)) save();
    }

    /** A fill-up this close to what the gauge saw is the same one. */
    static final long SAME_FILL_MS = 60 * 60000L;
    /** The driver put this fill-up in already, before or after the gauge saw it (driver, 2026-12-26: Trips still flashed). */
    synchronized boolean loggedAround(long at) {
        for (Refuel r : refuels) if (Math.abs(r.at - at) < SAME_FILL_MS) return true;
        return false;
    }

    /** Add a fill-up by hand (the car didn't see it, e.g. the screen was off). */
    synchronized Refuel addRefuel(long at, double litres, double price) {
        Refuel r = new Refuel(); r.at = at; r.litres = litres; r.price = price;
        int i = refuels.size();
        while (i > 0 && refuels.get(i - 1).at > at) i--;
        refuels.add(i, r);
        Refuel s = seen;
        if (s != null && loggedAround(s.at)) seen = null;   // nothing left to ask
        save();
        return r;
    }

    private void finish(long now) {
        Drive d = cur;
        cur = null;
        d.open = false;
        lowFuelL = Double.NaN;
        if (d.km < MIN_KM) { drives.remove(d); L.i("logbook: too short, not kept"); }
        else L.i(String.format(Locale.US, "logbook: drive %.1f km, %.2f L, %d min", d.km, d.litres, d.minutes()));
        recent = recentPer100();
        save();
    }

    static boolean fixFresh(Car c, long now) { return !Double.isNaN(c.lat) && now - c.fixAt < 10000; }
    /** About 100 m: enough for a logbook, no more. */
    static double round(double deg) { return Math.round(deg * 1000) / 1000.0; }
    static double r3(double v) { return Math.round(v * 1000) / 1000.0; }

    synchronized void tag(Drive d, boolean business) { d.business = business; save(); }

    /**
     * Short-trip check (driver's ask, 2026-12-18), over the last 7 days: {short drives (under 8 km or
     * 12 minutes), all drives, long drives (20 minutes and 15 km or more)}. Many short drives and no long
     * one leave the oil cold and wet and the battery undercharged.
     */
    static final double SHORT_KM = 8, LONG_KM = 15;
    static final long SHORT_MIN = 12, LONG_MIN = 20;
    static final int SHORT_WARN = 5;
    synchronized int[] shortTrips(long now) {
        int sh = 0, all = 0, lng = 0;
        for (Drive d : drives) {
            if (d.end < now - 7 * 86400000L || d.open) continue;
            all++;
            if (d.km < SHORT_KM || d.minutes() < SHORT_MIN) sh++;
            if (d.km >= LONG_KM && d.minutes() >= LONG_MIN) lng++;
        }
        return new int[]{sh, all, lng};
    }
    static boolean tooManyShort(int[] s) { return s[0] >= SHORT_WARN && s[2] == 0; }

    synchronized List<Drive> drivesNewestFirst() {
        List<Drive> out = new ArrayList<Drive>(drives);
        java.util.Collections.reverse(out);
        return out;
    }

    // ------------------------------------------------------------------ summaries
    static final class Sum { double km, litres, cost; int drives; boolean costKnown = true; }

    synchronized Sum since(long t) {
        Sum s = new Sum();
        for (Drive d : drives) {
            if (d.start < t) continue;
            s.drives++; s.km += d.km; s.litres += d.litres;
            double c = d.cost();
            if (Double.isNaN(c)) { if (d.litres > 0.05) s.costKnown = false; } else s.cost += c;
        }
        return s;
    }

    static long startOfWeek(long now) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        int dow = c.get(Calendar.DAY_OF_WEEK);   // Sunday 1
        c.add(Calendar.DAY_OF_MONTH, -((dow + 5) % 7));   // back to Monday
        return c.getTimeInMillis();
    }
    static long startOfMonth(long now) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(now);
        c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    // ------------------------------------------------------------------ storage
    private void load() {
        try {
            if (!file.exists()) return;
            byte[] b = new byte[(int) file.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(file);
            try { int n = 0; while (n < b.length) { int k = in.read(b, n, b.length - n); if (k < 0) break; n += k; } } finally { in.close(); }
            JSONObject o = new JSONObject(new String(b, "UTF-8"));
            JSONArray a = o.optJSONArray("drives");
            for (int i = 0; a != null && i < a.length(); i++) drives.add(Drive.of(a.getJSONObject(i)));
            JSONArray r = o.optJSONArray("refuels");
            for (int i = 0; r != null && i < r.length(); i++) {
                JSONObject x = r.getJSONObject(i);
                Refuel f = new Refuel(); f.at = x.optLong("at"); f.litres = x.optDouble("l", 0); f.price = x.optDouble("p", 0);
                refuels.add(f);
            }
        } catch (Throwable t) { L.w("logbook: load " + t); }
    }

    /**
     * Empty the logbook: every drive and fill-up (driver, 2026-12-19, with Reset all trips). The old file
     * is kept once as logbook-before-reset.json, so a mistaken reset can still be undone by hand.
     */
    synchronized void clear() {
        try {
            if (file.exists()) {
                java.io.File bak = new java.io.File(file.getParentFile(), "logbook-before-reset.json");
                java.nio.file.Files.copy(file.toPath(), bak.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Throwable t) { L.w("logbook: backup " + t); }
        drives.clear(); refuels.clear();
        cur = null; standRefuel = null;
        lastFuelL = standFuelL = lowFuelL = Double.NaN;
        recent = Double.NaN;
        save();
        L.i("logbook: cleared by the driver (old copy kept)");
    }

    synchronized void save() {
        lastSave = System.currentTimeMillis();
        try {
            JSONObject o = new JSONObject();
            JSONArray a = new JSONArray();
            for (Drive d : drives) a.put(d.json());
            JSONArray r = new JSONArray();
            for (Refuel f : refuels) r.put(new JSONObject().put("at", f.at).put("l", r3(f.litres)).put("p", f.price));
            o.put("drives", a).put("refuels", r);
            File tmp = new File(file.getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try { out.write(o.toString().getBytes("UTF-8")); out.getFD().sync(); } finally { out.close(); }
            if (!tmp.renameTo(file)) L.w("logbook: rename failed");
        } catch (Throwable t) { L.w("logbook: save " + t); }
    }

    /** CSV for a tax logbook, in the app's files folder (tools/car.sh pull fetches it). Returns the file. */
    synchronized File export() throws Exception {
        File base = null;
        try { base = ctx.getExternalFilesDir(null); } catch (Throwable ignore) {}
        if (base == null) base = ctx.getFilesDir();
        File dir = new File(base, "logbook");
        dir.mkdirs();
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd", Locale.US), hm = new SimpleDateFormat("HH:mm", Locale.US);
        File f = new File(dir, "logbook-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".csv");
        Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
        try {
            w.write("date,start,end,minutes,km,litres,price_per_litre,cost,purpose,start_lat,start_lon,end_lat,end_lon\n");
            for (Drive d : drives) {
                w.write(day.format(new Date(d.start)) + "," + hm.format(new Date(d.start)) + "," + hm.format(new Date(d.end)) + ","
                        + d.minutes() + "," + String.format(Locale.US, "%.1f,%.2f,%.2f,", d.km, d.litres, d.price)
                        + (Double.isNaN(d.cost()) ? "" : String.format(Locale.US, "%.2f", d.cost())) + ","
                        + (d.business ? "business" : "private") + "," + num(d.lat0) + "," + num(d.lon0) + "," + num(d.lat1) + "," + num(d.lon1) + "\n");
            }
        } finally { w.close(); }
        L.i("logbook: exported " + drives.size() + " drives to " + f);
        return f;
    }

    private static String num(double v) { return Double.isNaN(v) ? "" : String.format(Locale.US, "%.3f", v); }
}
