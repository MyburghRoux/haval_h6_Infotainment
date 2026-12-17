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
 * Runs the automations (Auto) when H6 Dash isn't on screen: for a few minutes after the head unit boots
 * or its screen comes on, and only if an automation is switched on. Reads and once-a-drive writes only;
 * it steps aside as soon as the H6 Dash screen opens.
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

    static boolean wanted(SharedPreferences p) { return Auto.modeOn(p) || Auto.heatOn(p); }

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
        }
        h.removeCallbacks(check);
        h.postDelayed(check, CHECK_MS);
    }

    private final Runnable check = new Runnable() { public void run() {
        if (car == null) return;
        if (screenUp || System.currentTimeMillis() > until) { stopCar(); return; }
        h.postDelayed(this, CHECK_MS);
    }};

    private void stopCar() {
        if (car == null) return;
        Log.i(Pal.TAG, "auto service: done" + (Auto.last.isEmpty() ? "" : " (" + Auto.last + ")"));
        car.stop();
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
