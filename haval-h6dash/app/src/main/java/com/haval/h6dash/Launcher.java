package com.haval.h6dash;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.util.Log;
import android.widget.Toast;

/** Opens the car's own screens. Every launch is guarded; a miss shows a short note. */
final class Launcher {
    private final Activity a;
    Launcher(Activity a) { this.a = a; }

    void openClimate() {
        if (start(new Intent("com.gwmv3.vehicle.HVAC"))) return;
        if (start(comp("com.gwmv3.vehicle", "com.gwmv3.vehicle.screen.hvac.HvacActivity"))) return;
        toast("The climate screen isn't available on this unit");
    }

    /** action e.g. "com.gwmv3.vehicle.lightings" (vehicle settings deep links found in recon). */
    void openVehicle(String action) {
        if (action != null && start(new Intent(action))) return;
        if (start(comp("com.gwmv3.vehicle", "com.gwmv3.vehicle.screen.vehicle.VehicleActivity"))) return;
        toast("Vehicle settings aren't available on this unit");
    }

    /** The car's Engineer Mode (com.gwmv3.engineermode), as the hidden menu opens it. */
    void openEngineer() {
        if (start(comp("com.gwmv3.engineermode", "com.gwmv3.engineermode.screen.main.EngineerModeActivity"))) return;
        toast("Engineer Mode isn't available on this unit");
    }

    /** The car's own Expert Mode screen, where the three presets are edited. */
    void openExpert() {
        if (start(new Intent("com.gwmv3.vehicle.expertmode"))) return;
        if (start(comp("com.gwmv3.vehicle", "com.gwmv3.vehicle.screen.vehicle.expertmode.ExpertModeActivity"))) return;
        toast("Expert Mode isn't available on this unit");
    }

    void openDashcam() {
        Intent i = null;
        try { i = a.getPackageManager().getLaunchIntentForPackage("com.gwmv3.dvr"); } catch (Throwable ignore) {}
        if (i != null && start(i)) return;
        if (start(comp("com.gwmv3.dvr", "com.gwmv3.dvr.MainActivity"))) return;
        toast("The dashcam app isn't available on this unit");
    }

    private static Intent comp(String pkg, String cls) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(new ComponentName(pkg, cls));
        return i;
    }

    private boolean start(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.getComponent() == null && i.resolveActivity(a.getPackageManager()) == null) return false;
            a.startActivity(i);
            return true;
        } catch (Throwable t) {
            Log.w(Pal.TAG, "launch " + i + ": " + t);
            return false;
        }
    }

    void toast(String s) { try { Toast.makeText(a, s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignore) {} }
}
