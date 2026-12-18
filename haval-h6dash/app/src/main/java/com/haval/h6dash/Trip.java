package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * One trip meter, worked out in the app from what the car already reports: odometer, speed and
 * fuel level. Nothing is read from or written to the car's own trip computer.
 *
 * Distance: the odometer once it has moved 5 km (it may only count whole km); before that, speed
 * added up second by second. Drive time counts seconds above walking pace. Fuel used comes from the
 * fuel gauge dropping (refills are not counted), so economy only shows once enough has been used
 * for the gauge's steps not to dominate.
 */
final class Trip {
    static final double MIN_KM_FOR_ECONOMY = 20, MIN_L_FOR_ECONOMY = 2;

    final String key;
    double startOdo = Double.NaN;      // km
    double odoKm;                      // distance by odometer
    double integKm;                    // distance by speed
    double driveSec;
    double fuelUsedPct;                // sum of drops in the fuel gauge, in % of the tank (while no fuel flow)
    double flowL;                      // litres added up from the engine's fuel flow (OBD dongle), when it gives one
    double lastFuel = Double.NaN;      // last fuel reading counted
    long startedAt;                    // wall clock, for "since …"
    long updatedAt;

    Trip(String key) { this.key = key; }

    void reset(long now, double odo, double fuel) {
        startOdo = odo; odoKm = 0; integKm = 0; driveSec = 0; fuelUsedPct = 0; flowL = 0;
        lastFuel = fuel; startedAt = now; updatedAt = now;
    }

    /** One step, dt seconds since the last. speed km/h, odo km, fuel %, engine fuel flow L/h (any may be NaN). */
    void step(long now, double dt, double speed, double odo, double fuel, double flowLh) {
        if (dt <= 0 || dt > 10) dt = 0;                       // app asleep or clock jump: don't invent distance
        if (!Double.isNaN(speed) && speed > 3 && speed < 260) {
            integKm += speed * dt / 3600.0;
            driveSec += dt;
        }
        if (!Double.isNaN(odo)) {
            if (Double.isNaN(startOdo)) startOdo = odo;
            double d = odo - startOdo;
            if (d >= 0 && d < 5000) odoKm = d;
        }
        // The engine's fuel flow, when the dongle gives it, counts every drop, idling included; the tank level
        // only moves a whole litre at a time on this car (2026-12-17: idling never added any). While the flow
        // counts, the gauge is only followed, so nothing is counted twice.
        boolean flow = !Double.isNaN(flowLh) && flowLh >= 0 && flowLh < 100;
        if (flow) flowL += flowLh * dt / 3600.0;
        if (flow && !Double.isNaN(fuel)) lastFuel = fuel;
        else if (!Double.isNaN(fuel)) {
            if (Double.isNaN(lastFuel)) lastFuel = fuel;
            double drop = lastFuel - fuel;
            // The gauge wobbles a step or two on slopes; count a drop once it holds, and never count a rise.
            // ... and a drop of more than 3 % in one step (a second or two) is a reading changing, not fuel burnt
            if (drop > 3) lastFuel = fuel;
            else if (drop >= 0.5) { fuelUsedPct += drop; lastFuel = fuel; }
            else if (drop < -0.5) lastFuel = fuel;
        }
        updatedAt = now;
    }

    double km() { return odoKm >= 5 ? odoKm : Math.max(integKm, odoKm); }

    double avgKmh() { return driveSec < 60 ? Double.NaN : km() / (driveSec / 3600.0); }

    double litres(double tankL) {
        if (Double.isNaN(tankL)) return flowL > 0 ? flowL : Double.NaN;
        return flowL + fuelUsedPct / 100.0 * tankL;
    }

    /** L/100 km, or NaN until there's enough distance and fuel for the gauge's steps not to dominate. */
    double perHundred(double tankL) {
        double l = litres(tankL), k = km();
        if (Double.isNaN(l) || k < MIN_KM_FOR_ECONOMY || l < MIN_L_FOR_ECONOMY) return Double.NaN;
        return l / k * 100.0;
    }

    void save(SharedPreferences.Editor e) {
        String p = "trip." + key + ".";
        e.putFloat(p + "startOdo", (float) startOdo).putFloat(p + "odo", (float) odoKm).putFloat(p + "integ", (float) integKm)
         .putFloat(p + "drive", (float) driveSec).putFloat(p + "fuel", (float) fuelUsedPct).putFloat(p + "lastFuel", (float) lastFuel)
         .putFloat(p + "flow", (float) flowL).putLong(p + "started", startedAt).putLong(p + "updated", updatedAt);
    }

    boolean load(SharedPreferences s) {
        String p = "trip." + key + ".";
        if (!s.contains(p + "started")) return false;
        startOdo = s.getFloat(p + "startOdo", Float.NaN); odoKm = s.getFloat(p + "odo", 0); integKm = s.getFloat(p + "integ", 0);
        driveSec = s.getFloat(p + "drive", 0); fuelUsedPct = s.getFloat(p + "fuel", 0); lastFuel = s.getFloat(p + "lastFuel", Float.NaN);
        flowL = s.getFloat(p + "flow", 0);
        startedAt = s.getLong(p + "started", 0); updatedAt = s.getLong(p + "updated", 0);
        return true;
    }

    static String duration(double sec) {
        if (Double.isNaN(sec) || sec < 0) return Draw.DASH;
        long m = Math.round(sec / 60.0);
        return m < 60 ? m + " min" : (m / 60) + " h " + String.format(java.util.Locale.US, "%02d", m % 60) + " min";
    }
}
