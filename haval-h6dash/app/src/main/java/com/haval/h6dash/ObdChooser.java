package com.haval.h6dash;

import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Picks the Bluetooth OBD dongle: paired ones first, or a short search for a new one. */
final class ObdChooser {
    private final Context ctx;
    private final Car car;
    private final Runnable changed;
    private final Handler h = new Handler(Looper.getMainLooper());

    ObdChooser(Context ctx, Car car, Runnable changed) { this.ctx = ctx; this.car = car; this.changed = changed; }

    /** Names the common ELM327 dongles go by. Anything else is still listed, just lower down. */
    static boolean looksLikeObd(String name) {
        if (name == null) return false;
        String n = name.toUpperCase(Locale.US).replace("-", "").replace(" ", "");
        String[] k = {"OBD", "ELM", "VLINK", "VGATE", "ICAR", "KONNWEI", "VIECAR", "VEEPEAK", "BAFX", "SCAN", "KW9"};
        for (String s : k) if (n.contains(s)) return true;
        return false;
    }

    /** {name, address} pairs, dongles first, then by name. */
    static List<String[]> order(List<String[]> in) {
        List<String[]> out = new ArrayList<String[]>(in);
        Collections.sort(out, new Comparator<String[]>() { public int compare(String[] a, String[] b) {
            boolean oa = looksLikeObd(a[0]), ob = looksLikeObd(b[0]);
            if (oa != ob) return oa ? -1 : 1;
            return String.valueOf(a[0]).compareToIgnoreCase(String.valueOf(b[0]));
        }});
        return out;
    }

    private static String nameOf(BluetoothDevice d) {
        String n = null;
        try { n = d.getName(); } catch (Throwable ignore) {}
        return n == null || n.trim().isEmpty() ? d.getAddress() : n.trim();
    }

    private void toast(String s) { try { Toast.makeText(ctx, s, Toast.LENGTH_LONG).show(); } catch (Throwable ignore) {} }

    void show() {
        if (car.moving()) { toast("You can do this once the car is parked"); return; }
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null) { toast("This unit has no Bluetooth the app can use."); return; }
        List<String[]> paired = new ArrayList<String[]>();
        try {
            for (BluetoothDevice d : ad.getBondedDevices()) paired.add(new String[]{nameOf(d), d.getAddress()});
        } catch (Throwable t) { Log.w(Pal.TAG, "obd: paired list: " + t); }
        pick(order(paired), "Paired Bluetooth devices", true);
    }

    private void pick(final List<String[]> devs, String title, final boolean offerSearch) {
        final List<String> items = new ArrayList<String>();
        String cur = car.obd.address();
        for (String[] d : devs) items.add(d[0] + (d[1].equals(cur) ? "  (in use)" : looksLikeObd(d[0]) ? "  (looks like an OBD dongle)" : ""));
        final int search = offerSearch ? items.size() : -1;
        if (offerSearch) items.add("Search for a new dongle…");
        final int none = items.size();
        items.add("Don't use a dongle");
        try {
            new AlertDialog.Builder(ctx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(title)
                    .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface di, int w) {
                            if (w == none) { car.setObd(null, null); changed.run(); }
                            else if (w == search) search();
                            else if (w >= 0 && w < devs.size()) { car.setObd(devs.get(w)[1], devs.get(w)[0]); changed.run(); }
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        } catch (Throwable t) { Log.w(Pal.TAG, "obd: chooser: " + t); }
    }

    /** About 12 s of looking for nearby devices. The dongle needs power, so the ignition should be on. */
    void search() {
        final BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad == null || !ad.isEnabled()) { toast("Turn Bluetooth on in the car's settings first."); return; }
        final List<String[]> found = new ArrayList<String[]>();
        final AlertDialog[] wait = new AlertDialog[1];
        final BroadcastReceiver rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (!BluetoothDevice.ACTION_FOUND.equals(i.getAction())) return;
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (d == null) return;
                for (String[] f : found) if (f[1].equals(d.getAddress())) return;
                found.add(new String[]{nameOf(d), d.getAddress()});
            }
        };
        final Runnable done = new Runnable() { public void run() {
            try { ad.cancelDiscovery(); } catch (Throwable ignore) {}
            try { ctx.unregisterReceiver(rx); } catch (Throwable ignore) {}
            if (wait[0] != null) try { wait[0].dismiss(); } catch (Throwable ignore) {}
            if (found.isEmpty()) { toast("No Bluetooth devices found nearby. Is the dongle plugged in, with the ignition on?"); return; }
            pick(order(found), "Found nearby (the car may ask for the dongle's PIN, usually 1234)", false);
        }};
        try {
            ctx.registerReceiver(rx, new IntentFilter(BluetoothDevice.ACTION_FOUND));
            ad.startDiscovery();
            wait[0] = new AlertDialog.Builder(ctx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Searching for 12 seconds…")
                    .setMessage("Plug the dongle into the OBD port under the dash, with the ignition on.")
                    .setNegativeButton("Stop", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface di, int w) { h.removeCallbacks(done); h.post(done); }
                    })
                    .show();
            h.postDelayed(done, 12000);
        } catch (Throwable t) {
            Log.w(Pal.TAG, "obd: search: " + t);
            try { ctx.unregisterReceiver(rx); } catch (Throwable ignore) {}
        }
    }
}
