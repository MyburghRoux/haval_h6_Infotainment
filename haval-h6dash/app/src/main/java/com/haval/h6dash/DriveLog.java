package com.haval.h6dash;

import android.content.Context;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * Once a second, one CSV line of what the car reported, kept on the head unit so a drive
 * can be checked afterwards (tools/car.sh pulls them). No position is recorded: only speeds,
 * engine and climate values. One file per app start, at most KEEP files.
 * Lives in the app's external files folder (Android/data/com.haval.h6dash/files/drive), which
 * adb can pull without root and which goes away with the app.
 */
final class DriveLog {
    static final int KEEP = 20;
    static final long MAX_BYTES = 4L * 1024 * 1024;
    static final String HEADER = "time,speed_raw,speed_kmh,speed_display_raw,gps_kmh,speed_unit,rpm,gear_sel,gear_cur,"
            + "torque_front,torque_rear,torque_state,drive_mode,drive_mode_state,outside_c,fuel_pct,odo_km,"
            + "hvac_power,ac,auto,recirc,fan,t_driver,t_pass,airflow,seat_heat_d,seat_heat_p,"
            + "controls_on,last_control,pitch,roll,grav_x,grav_y,grav_z,acc_x,acc_y,acc_z,tilt";

    private final File dir;
    private BufferedWriter w;
    private File file;
    private int lines;
    volatile boolean enabled = true;

    DriveLog(Context ctx) {
        File base = null;
        try { base = ctx.getExternalFilesDir(null); } catch (Throwable ignore) {}
        if (base == null) base = ctx.getFilesDir();
        dir = new File(base, "drive");
    }

    File dir() { return dir; }
    File file() { return file; }

    synchronized void write(Car c) {
        if (!enabled || c.demo) return;
        try {
            if (w == null) open();
            if (file.length() > MAX_BYTES) { close(); open(); }
            StringBuilder b = new StringBuilder(256);
            b.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
            n(b, c.speedRaw); n(b, c.speedKmh); n(b, c.speedDisplayRaw); n(b, c.gpsSpeedKmh);
            s(b, c.speedUnitNote()); n(b, c.rpm); i(b, c.gearSel); i(b, c.gearCur);
            n(b, c.frontTq); n(b, c.rearTq); s(b, c.aptiv.stateNote(Car.F_TQ_FRONT));
            i(b, c.driveMode); s(b, c.aptiv.stateNote(Car.F_DRIVE_MODE));
            n(b, c.outsideC); n(b, c.fuelPct); n(b, c.odoKm);
            o(b, c.hvacPower); o(b, c.ac); o(b, c.auto); o(b, c.recirc); n(b, c.fan); n(b, c.tDriver); n(b, c.tPass);
            i(b, c.airflow); o(b, c.seatHeatD); o(b, c.seatHeatP);
            i(b, c.controls.enabled() ? 1 : 0);
            s(b, c.controls.lastAt != 0 && System.currentTimeMillis() - c.controls.lastAt < 1500 ? c.controls.last : "");
            n(b, c.pitch); n(b, c.roll);
            for (int k = 0; k < 3; k++) n(b, c.haveGrav ? c.grav[k] : Double.NaN);
            for (int k = 0; k < 3; k++) n(b, c.haveAcc ? c.acc[k] : Double.NaN);
            s(b, c.tiltNote());
            w.write(b.append('\n').toString());
            if (++lines % 10 == 0) w.flush();
        } catch (Throwable t) {
            Log.w(Pal.TAG, "drive log: " + t);
            enabled = false;        // one failure (full storage, no folder) stops it rather than retrying every second
            close();
        }
    }

    synchronized void flush() { try { if (w != null) w.flush(); } catch (Throwable ignore) {} }

    synchronized void close() {
        try { if (w != null) w.close(); } catch (Throwable ignore) {}
        w = null;
    }

    private void open() throws Exception {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("can't make " + dir);
        prune();
        file = new File(dir, "drive-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".csv");
        w = new BufferedWriter(new FileWriter(file, true));
        w.write(HEADER + "\n");
        lines = 0;
        Log.i(Pal.TAG, "drive log: " + file);
    }

    private void prune() {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length < KEEP) return;
        Arrays.sort(fs);
        for (int k = 0; k <= fs.length - KEEP; k++) fs[k].delete();
    }

    private static void n(StringBuilder b, double v) {
        b.append(',');
        if (!Double.isNaN(v) && !Double.isInfinite(v)) b.append(Math.round(v * 100) / 100.0);
    }
    private static void i(StringBuilder b, int v) { b.append(',').append(v); }
    private static void o(StringBuilder b, Integer v) { b.append(','); if (v != null) b.append(v); }
    private static void s(StringBuilder b, String v) {
        b.append(',');
        if (v != null && !v.isEmpty()) b.append(v.replace(",", ";").replace("\"", "'").replace("\n", " "));   // no commas: plain split works
    }
}
