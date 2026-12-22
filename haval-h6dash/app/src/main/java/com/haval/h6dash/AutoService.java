package com.haval.h6dash;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * Keeps H6 Dash's background jobs going when its screen isn't open: the automations (Auto) at the start,
 * and for the whole drive the logbook, fuel costs, slow-puncture watch and track recorder. It starts
 * when the head unit boots or its screen comes on, runs while the engine is on (at least 4 minutes),
 * and steps aside as soon as the H6 Dash screen opens. Reads, plus the automations' once-a-drive writes.
 */
public class AutoService extends Service {
    static final long WINDOW_MS = 4 * 60 * 1000L, CHECK_MS = 2000;
    /** True while the H6 Dash screen's own car runs. */
    static volatile boolean screenUp;

    private final Handler h = new Handler(Looper.getMainLooper());
    private Car car;
    private long until;
    private boolean registered;

    private final BroadcastReceiver wake = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { window("screen on"); }
    };

    static void kick(Context c) {
        try { c.startService(new Intent(c, AutoService.class)); } catch (Throwable t) { L.w("auto service: " + t); }
    }

    /** The logbook always wants every drive. */
    static boolean wanted(SharedPreferences p) { return true; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (!registered) {
            registerReceiver(wake, new IntentFilter(Intent.ACTION_SCREEN_ON));
            registered = true;
        }
        SoundFx.apply(getSharedPreferences("h6dash", MODE_PRIVATE));   // the equaliser and loudness from boot too
        window(i != null && i.getBooleanExtra("boot", false) ? "boot" : "start");
        return START_STICKY;
    }

    private void window(String why) {
        SharedPreferences p = getSharedPreferences("h6dash", MODE_PRIVATE);
        if (!wanted(p) || screenUp) return;
        until = System.currentTimeMillis() + WINDOW_MS;
        if (car == null) {
            L.i("auto service: watching the start (" + why + ")");
            car = new Car(this);
            car.startQuiet();
            car.startSensors();   // GPS for the logbook and track
        }
        h.removeCallbacks(check);
        h.postDelayed(check, CHECK_MS);
    }

    /**
     * Open H6 Dash when the car starts, like the car's own home screen (driver, 2026-12-19). Once each time
     * the engine goes on (or the head unit wakes with it on), after a few seconds so the car's own start-up
     * screens finish first; never in reverse (the camera is up then). Settings › "Open H6 Dash at start".
     */
    static final String K_OPEN = "open.atStart";
    static final long OPEN_AFTER_MS = 6000;
    static boolean openOn(SharedPreferences p) { return p.getBoolean(K_OPEN, true); }
    /**
     * This start of the car has had its opening: H6 Dash opened, or was on screen anyway. Kept in the settings, because
     * Android can restart the service mid-drive. It came back by itself after being left (driver, 2026-12-22): the app
     * on screen when the car started wasn't counted, and a dip of the power mode counted as a new start.
     */
    static final String K_OPEN_DONE = "open.done";
    static final long OFF_MS = 10000;
    static void openDone(SharedPreferences p, boolean done) { if (p.getBoolean(K_OPEN_DONE, false) != done) p.edit().putBoolean(K_OPEN_DONE, done).apply(); }
    private boolean wasRunning;
    private long runningSince, offSince;
    /** Already opened by the boot receiver: this start of the car needs no second open. */
    static volatile boolean openedAtBoot;

    private void openStep() {
        boolean on = Auto.running(car);
        long now = System.currentTimeMillis();
        if (!on) {
            wasRunning = false;
            if (offSince == 0) offSince = now;
            if (now - offSince >= OFF_MS) openDone(car.prefs, false);   // really off: the next start opens it again
            return;
        }
        offSince = 0;
        if (!wasRunning) { wasRunning = true; runningSince = now; if (openedAtBoot) { openedAtBoot = false; openDone(car.prefs, true); } }
        if (car.prefs.getBoolean(K_OPEN_DONE, false) || now - runningSince < OPEN_AFTER_MS) return;
        openDone(car.prefs, true);
        if (!openOn(car.prefs) || screenUp || "R".equals(car.gearLabel())) return;
        L.i("auto service: car on, opening H6 Dash");
        try { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("tab", Car.TAB_HOME)); }   // opens on Home
        catch (Throwable t) { L.w("auto service: open " + t); }
    }

    private final Runnable check = new Runnable() { public void run() {
        if (car == null) return;
        if (!car.demo) openStep();
        if (screenUp || (System.currentTimeMillis() > until && !Auto.running(car))) { stopCar(); return; }
        if (Auto.running(car)) until = Math.max(until, System.currentTimeMillis() + 60000);   // engine off: one more minute
        h.postDelayed(this, CHECK_MS);
    }};

    private void stopCar() {
        if (car == null) return;
        L.i("auto service: done" + (Auto.last.isEmpty() ? "" : " (" + Auto.last + ")"));
        car.stopSensors();
        car.release();   // stop and let go of the car service: a new Car binds again each time the screen closes
        car = null;
    }

    @Override public void onDestroy() {
        h.removeCallbacks(check);
        stopCar();
        if (registered) { try { unregisterReceiver(wake); } catch (Throwable ignore) {} }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    /** Head unit booted: start watching. */
    public static class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
            // The head unit boots when the car starts: open straight away, right after the boot logo
            // (driver, 2026-12-20), instead of waiting for the car's power mode and 6 s more.
            openDone(c.getSharedPreferences("h6dash", MODE_PRIVATE), false);
            if (openOn(c.getSharedPreferences("h6dash", MODE_PRIVATE))) {
                try {
                    c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("tab", Car.TAB_HOME));
                    openedAtBoot = true;
                    L.i("auto boot: opened H6 Dash");
                } catch (Throwable t) { L.w("auto boot: open " + t); }
            }
            try { c.startService(new Intent(c, AutoService.class).putExtra("boot", true)); } catch (Throwable t) { L.w("auto boot: " + t); }
        }
    }
}
