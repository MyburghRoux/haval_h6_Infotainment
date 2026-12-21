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

    // ---- quick launch (the header's apps panel), as the car's own home screen opens them
    /**
     * CarPlay itself, full screen (driver, 2026-12-20: the button opened the car's music player). The car's
     * CarPlay service (com.aptiv.carplay, ICarPlayService) takes requestCarPlayUI(n), transaction 14, where
     * 1 is CarPlay's home screen (0 unknown, 2 phone, 3 navigation, 4 media, 5 now playing). If the service
     * can't be reached, the media app's CarPlay page as before.
     */
    void openCarPlay() { openCarPlay(1); }
    /** screen: 1 CarPlay's home, 3 its navigation (maps). */
    void openCarPlay(final int screen) {
        Intent i = new Intent("com.aptiv.carplay.action.CarPlayProjectionService").setPackage("com.aptiv.carplay");
        android.content.ServiceConnection conn = new android.content.ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, android.os.IBinder b) {
                android.os.Parcel d = android.os.Parcel.obtain();
                try {
                    d.writeInterfaceToken("com.aptiv.carplay.ICarPlayService");
                    d.writeInt(screen);   // 1 HOME, 3 NAVIGATION
                    b.transact(14, d, null, android.os.IBinder.FLAG_ONEWAY);
                    L.i("launch: CarPlay screen " + screen + " requested");
                } catch (Throwable t) {
                    L.w("launch: CarPlay request " + t);
                    if (!startMedia("START_CARPLAY")) toast("CarPlay isn't available right now");
                } finally {
                    d.recycle();
                    try { a.unbindService(this); } catch (Throwable ignore) {}
                }
            }
            @Override public void onServiceDisconnected(ComponentName n) {}
        };
        boolean bound = false;
        try { bound = a.bindService(i, conn, android.content.Context.BIND_AUTO_CREATE); } catch (Throwable t) { L.w("launch: CarPlay bind " + t); }
        if (!bound && !startMedia("START_CARPLAY")) toast("CarPlay isn't available right now");
    }
    void openBtAudio() { if (!startMedia("START_BTA")) toast("Bluetooth audio isn't available right now"); }
    void openRadio() {
        if (start(new Intent("com.gwmv3.radio.radio_base"))) return;
        if (startPkg("com.gwmv3.radio")) return;
        toast("The radio isn't available on this unit");
    }
    void openPhone() {
        if (startPkg("com.gwmv3.bluetooth")) return;
        if (start(new Intent("com.gwmv3.bluetooth.action.DIAL"))) return;
        toast("The phone app isn't available on this unit");
    }
    private boolean startMedia(String action) {
        Intent i = comp("com.gwmv3.media", "com.gwmv3.media.common.MediaMainActivity");
        i.setAction(action);
        return start(i);
    }
    private boolean startPkg(String pkg) {
        Intent i = null;
        try { i = a.getPackageManager().getLaunchIntentForPackage(pkg); } catch (Throwable ignore) {}
        return i != null && start(i);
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
            L.w("launch " + i + ": " + t);
            return false;
        }
    }

    void toast(String s) { H6Dialog.toast(a, s, false); }
}
