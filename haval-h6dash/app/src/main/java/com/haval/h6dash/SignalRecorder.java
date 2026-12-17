package com.haval.h6dash;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * "Record all signals" on the Test tab: every car function and vendor signal, written when it changes,
 * next to speed, rpm, gear and the OBD dongle's engine values once a pass. A drive recorded like this
 * is what decodes the raw CAN frames (gearbox, AWD coupling, ABS, engine) against values we already
 * know. Tab-separated: ms since start, id, name, value; "obd" lines carry the reference values.
 * Holds GPS-free data only. Stops itself at 60 minutes or 50 MB.
 */
final class SignalRecorder {
    static final long MAX_MS = 60 * 60 * 1000L, MAX_BYTES = 50L * 1024 * 1024, PASS_MS = 1000;

    private final Context ctx;
    private final Car car;
    private final TestPage page;
    private volatile Thread thread;
    private volatile long started, bytes;
    private volatile int passes, changes;
    volatile File file;

    SignalRecorder(Context ctx, Car car, TestPage page) { this.ctx = ctx; this.car = car; this.page = page; }

    boolean running() { return thread != null; }

    String status() {
        long s = (System.currentTimeMillis() - started) / 1000;
        return String.format(Locale.US, "%d:%02d, %d changes", s / 60, s % 60, changes);
    }

    /** Fast mode: only the drivetrain frames and the car's speed and steering, ten times a second. */
    private volatile boolean fast;
    boolean fast() { return fast; }
    static boolean fastRow(TestTable.Row r) {
        String l = r.label;
        return l.startsWith("Offroad ") || l.equals("Vehicle speed, km/h") || l.startsWith("Steer wheel angle")
                || l.equals("Vehicle engine rotate speed") || l.equals("Vehicle gear");
    }

    synchronized void start() { start(false); }

    synchronized void start(boolean fastMode) {
        if (thread != null) return;
        fast = fastMode;
        File base = null;
        try { base = ctx.getExternalFilesDir(null); } catch (Throwable ignore) {}
        if (base == null) base = ctx.getFilesDir();
        File dir = new File(base, "signals");
        dir.mkdirs();
        file = new File(dir, (fast ? "fast-" : "signals-") + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".tsv");
        started = System.currentTimeMillis(); bytes = 0; passes = 0; changes = 0;
        Thread t = new Thread(new Runnable() { public void run() { loop(); } }, "h6dash-signals");
        t.setDaemon(true);
        thread = t;
        t.start();
        Log.i(Pal.TAG, "signals: recording to " + file);
    }

    synchronized void stop() {
        Thread t = thread;
        thread = null;
        if (t != null) t.interrupt();
    }

    private void loop() {
        Map<TestTable.Row, String> last = new HashMap<TestTable.Row, String>();
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
            write(w, "# H6 Dash signal recording " + new Date() + "\n# ms\tid\tname\tvalue\n");
            while (thread == Thread.currentThread()) {
                long t0 = System.currentTimeMillis(), ms = t0 - started;
                if (ms > MAX_MS || bytes > MAX_BYTES) break;
                Obd o = car.obd;
                write(w, ms + "\tobd\tspeed rpm gear coolant intake oil map throttle load outside\t"
                        + f(car.speedKmh) + " " + f(car.rpm) + " " + car.gearCur + " " + f(o.value(Elm.PID_COOLANT)) + " "
                        + f(o.value(Elm.PID_INTAKE)) + " " + f(o.value(Elm.PID_OIL)) + " " + f(o.value(Elm.PID_MAP)) + " "
                        + f(o.value(Elm.PID_THROTTLE)) + " " + f(o.value(Elm.PID_LOAD)) + " " + f(car.outsideC) + "\n");
                // fast mode: the head unit's own G (motion sensor) to line up against the car's frames
                if (fast) write(w, ms + "\timu\tg along across\t" + String.format(Locale.US, "%.3f %.3f", car.gLon, car.gLat) + "\n");
                for (TestTable.Row r : TestTable.ROWS) {
                    if (r.kind == TestTable.KEY) continue;
                    if (fast && !fastRow(r)) continue;
                    page.read(r);
                    String v = page.text(r);
                    if (v == null || v.equals(last.get(r))) continue;
                    last.put(r, v);
                    changes++;
                    write(w, (System.currentTimeMillis() - started) + "\t" + r.id() + "\t" + r.label + "\t" + v + "\n");
                }
                w.flush();
                passes++;
                long sleep = (fast ? 100 : PASS_MS) - (System.currentTimeMillis() - t0);
                if (sleep > 0) Thread.sleep(sleep);
            }
        } catch (InterruptedException ignore) {
        } catch (Throwable t) {
            Log.w(Pal.TAG, "signals: " + t);
        } finally {
            try { if (w != null) w.close(); } catch (Throwable ignore) {}
            Log.i(Pal.TAG, "signals: stopped, " + passes + " passes, " + changes + " changes, " + bytes / 1024 + " kB in " + file);
            synchronized (this) { if (thread == Thread.currentThread()) thread = null; }
        }
    }

    private void write(Writer w, String s) throws java.io.IOException { w.write(s); bytes += s.length(); }

    private static String f(double v) { return Double.isNaN(v) ? "-" : String.format(Locale.US, "%.1f", v); }
}
