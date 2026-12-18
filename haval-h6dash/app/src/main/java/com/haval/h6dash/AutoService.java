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
        try { c.startService(new Intent(c, AutoService.class)); } catch (Throwable t) { Log.w(Pal.TAG, "auto service: " + t); }
    }

    /** The logbook always wants every drive. */
    static boolean wanted(SharedPreferences p) { return true; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (!registered) {
            registerReceiver(wake, new IntentFilter(Intent.ACTION_SCREEN_ON));
            registered = true;
        }
        window(i != null && i.getBooleanExtra("boot", false) ? "boot" : "start");
        return START_STICKY;
    }

    private void window(String why) {
        SharedPreferences p = getSharedPreferences("h6dash", MODE_PRIVATE);
        if (!wanted(p) || screenUp) return;
        until = System.currentTimeMillis() + WINDOW_MS;
        if (car == null) {
            Log.i(Pal.TAG, "auto service: watching the start (" + why + ")");
            car = new Car(this);
            car.startQuiet();
            car.startSensors();   // GPS for the logbook and track
        }
        h.removeCallbacks(check);
        h.postDelayed(check, CHECK_MS);
    }

    private final Runnable check = new Runnable() { public void run() {
        if (car == null) return;
        if (screenUp || (System.currentTimeMillis() > until && !Auto.running(car))) { stopCar(); return; }
        if (Auto.running(car)) until = Math.max(until, System.currentTimeMillis() + 60000);   // engine off: one more minute
        h.postDelayed(this, CHECK_MS);
    }};

    private void stopCar() {
        if (car == null) return;
        Log.i(Pal.TAG, "auto service: done" + (Auto.last.isEmpty() ? "" : " (" + Auto.last + ")"));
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
            try { c.startService(new Intent(c, AutoService.class).putExtra("boot", true)); } catch (Throwable t) { Log.w(Pal.TAG, "auto boot: " + t); }
        }
    }
}
