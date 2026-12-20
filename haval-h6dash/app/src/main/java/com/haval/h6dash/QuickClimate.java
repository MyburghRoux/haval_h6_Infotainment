package com.haval.h6dash;

import android.os.Handler;
import android.os.Looper;

import java.util.Locale;

/**
 * The header's quick climate: one temperature for both sides, and the fan. Taps add up on screen and
 * go to the car one second after the last one (the car is slow to answer, so stepping from its
 * read-back made quick taps fight it). What was sent stays on screen until the car reads it back.
 * One per Car, so the main header and the camera overlay's header share it.
 */
final class QuickClimate {
    static final long SETTLE_MS = 1000, HOLD_MS = 6000;

    private final Car car;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private int pendT = -1, sentT = -1, pendF = -1, sentF = -1;   // tenths of a degree; fan 1..7
    private long sentTUntil, sentFUntil;

    QuickClimate(Car car) { this.car = car; }

    /** Temperature to show, in °C (NaN when unknown). */
    double temp() {
        if (pendT >= 0) return pendT / 10.0;
        double t = car.tDriver;
        if (sentT >= 0 && System.currentTimeMillis() < sentTUntil && (Double.isNaN(t) || Math.abs(t - sentT / 10.0) > 0.01)) return sentT / 10.0;
        sentT = -1;
        return t;
    }

    /** Fan speed to show (0 = off, NaN when unknown). */
    double fan() {
        if (pendF >= 0) return pendF;
        double f = car.fan;
        if (sentF >= 0 && System.currentTimeMillis() < sentFUntil && (Double.isNaN(f) || Math.round(f) != sentF)) return sentF;
        sentF = -1;
        return f;
    }

    boolean waiting() { return pendT >= 0 || pendF >= 0; }

    /** True while a header temperature is waiting to go or waiting for the car to read it back. */
    boolean tempPending() { return pendT >= 0 || sentT >= 0 && System.currentTimeMillis() < sentTUntil; }

    /** Half a degree up or down, both sides. */
    void stepTemp(boolean up) {
        double cur = temp();
        if (Double.isNaN(cur)) return;
        int next = (int) Math.round(cur * 2) * 5 + (up ? 5 : -5);
        if (next < Controls.TEMP_MIN || next > Controls.TEMP_MAX) return;
        pendT = next;
        ui.removeCallbacks(sendTemp);
        ui.postDelayed(sendTemp, SETTLE_MS);
    }

    /** A temperature from a swipe (tenths): shown now, sent a second after the last change. */
    void setTemp(int tenths) {
        int next = Math.max(Controls.TEMP_MIN, Math.min(Controls.TEMP_MAX, Math.round(tenths / 5f) * 5));
        if (next == pendT) return;
        pendT = next;
        ui.removeCallbacks(sendTemp);
        ui.postDelayed(sendTemp, SETTLE_MS);
    }

    /** A fan speed from the Home slider (1..7): shown now, sent a second after the last change. */
    void setFan(int n) {
        int next = Math.max(1, Math.min(Controls.FAN_MAX, n));
        if (next == pendF) return;
        pendF = next;
        ui.removeCallbacks(sendFan);
        ui.postDelayed(sendFan, SETTLE_MS);
    }

    /** One fan step up or down (1..7; the fan isn't switched off from here). */
    void stepFan(boolean up) {
        double cur = fan();
        int base = Double.isNaN(cur) ? 0 : (int) Math.round(cur);
        int next = Math.max(1, Math.min(Controls.FAN_MAX, base + (up ? 1 : -1)));
        if (next == base) return;
        pendF = next;
        ui.removeCallbacks(sendFan);
        ui.postDelayed(sendFan, SETTLE_MS);
    }

    private final Runnable sendTemp = new Runnable() { public void run() {
        int v = pendT;
        if (v < 0) return;
        pendT = -1; sentT = v; sentTUntil = System.currentTimeMillis() + HOLD_MS;
        String t = String.format(Locale.US, "%.1f", v / 10.0) + " °C";
        if (car.dual != null && car.dual == 1) {
            car.controls.temp("Driver temperature " + t, Car.H_T_DRIVER, v);
            car.controls.temp("Passenger temperature " + t, Car.H_T_PASS, v);
        } else car.controls.temp("Temperature " + t, Car.H_T_DRIVER, v);   // dual off: the car follows the driver's side
    }};

    // ---- media volume (the car's VG_MEDIA group, 0..max, as the car's own volume bar): shown at once,
    // sent 300 ms after the last tap so a run of taps is one change.
    static final long VOL_SETTLE_MS = 300;
    private int pendV = -1, sentV = -1;
    private long sentVUntil;

    /** Media volume to show, or -1 when unknown. */
    int volume() {
        if (pendV >= 0) return pendV;
        Integer v = car.mediaVol;
        if (sentV >= 0 && System.currentTimeMillis() < sentVUntil && (v == null || v != sentV)) return sentV;
        sentV = -1;
        return v == null ? -1 : v;
    }

    void stepVolume(boolean up) {
        int cur = volume();
        if (cur < 0) return;
        int max = car.mediaVolMax > 0 ? car.mediaVolMax : 39;
        int next = Math.max(0, Math.min(max, cur + (up ? 1 : -1)));
        if (next == cur) return;
        pendV = next;
        ui.removeCallbacks(sendVol);
        ui.postDelayed(sendVol, VOL_SETTLE_MS);
    }

    private final Runnable sendVol = new Runnable() { public void run() {
        int v = pendV;
        if (v < 0) return;
        pendV = -1; sentV = v; sentVUntil = System.currentTimeMillis() + HOLD_MS;
        car.controls.volume(v);
    }};

    private final Runnable sendFan = new Runnable() { public void run() {
        int v = pendF;
        if (v < 0) return;
        pendF = -1; sentF = v; sentFUntil = System.currentTimeMillis() + HOLD_MS;
        car.controls.fan("Fan speed " + v, v);
    }};
}
