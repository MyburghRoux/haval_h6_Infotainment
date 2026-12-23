package com.haval.h6dash;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Updates over the phone's hotspot (driver, 2026-12-19). Settings › "Updates" looks at the GitHub
 * releases of the H6 Dash repo for a tag "h6dash-<versionCode>" with an .apk attached. A newer one is
 * offered; a second tap downloads it, checks it is H6 Dash, newer, and signed with the same key as the
 * installed app (Android would refuse anything else too), and installs it, parked only. The app restarts
 * by itself afterwards (Receiver, on MY_PACKAGE_REPLACED).
 */
final class Updater {
    static final String RELEASES = "https://api.github.com/repos/MyburghRoux/haval_h6_Infotainment/releases?per_page=30";
    static final String TAG_PREFIX = "h6dash-";
    static final String ACTION_DONE = "com.haval.h6dash.INSTALL_DONE";

    /** For Settings. */
    static volatile String status = "";
    static volatile boolean busy;
    /** A newer release found by check(), or null. */
    static volatile String offerUrl, offerName;
    static volatile int offerCode;

    static int myCode(Context ctx) {
        try { return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode; } catch (Throwable t) { return 0; }
    }
    static String myName(Context ctx) {
        try { return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; } catch (Throwable t) { return "?"; }
    }

    /** Settings' button: check, or install what check() found. */
    static void tap(final Car car) {
        if (busy) return;
        busy = true;
        final Context ctx = car.context();
        new Thread(new Runnable() { public void run() {
            try { if (offerUrl == null) check(ctx); else install(car, ctx); }
            catch (Throwable t) { status = failed("Update failed: ", t.getMessage()); L.w("update: " + t); }
            finally { busy = false; }
        }}, "h6dash-update").start();
    }

    private static void check(Context ctx) throws Exception {
        if (PhoneShare.wifiIp() == null) { status = "Not on Wi-Fi: connect the head unit to your phone's hotspot first."; return; }
        status = "Checking…";
        JSONArray a = new JSONArray(new String(get(RELEASES), "UTF-8"));
        int mine = myCode(ctx), best = 0;
        String url = null, name = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject r = a.getJSONObject(i);
            String tag = r.optString("tag_name", "");
            if (!tag.startsWith(TAG_PREFIX) || r.optBoolean("draft") || r.optBoolean("prerelease")) continue;
            int code;
            try { code = Integer.parseInt(tag.substring(tag.lastIndexOf('-') + 1)); } catch (NumberFormatException e) { continue; }
            if (code <= best) continue;
            JSONArray as = r.optJSONArray("assets");
            for (int j = 0; as != null && j < as.length(); j++) {
                JSONObject x = as.getJSONObject(j);
                if (x.optString("name").endsWith(".apk")) {
                    best = code; url = x.optString("browser_download_url"); name = r.optString("name", tag);
                    break;
                }
            }
        }
        if (url == null || best <= mine) { status = "Up to date (H6 Dash " + myName(ctx) + ")."; L.i("update: up to date, " + mine); return; }
        offerUrl = url; offerName = name; offerCode = best;
        status = name + " is available. Tap Install (parked).";
        L.i("update: " + name + " (" + best + ") available");
    }

    private static void install(Car car, Context ctx) throws Exception {
        if (!car.controls.parked()) { status = "Park first, then tap Install."; return; }
        status = "Downloading " + offerName + "…";
        File f = new File(ctx.getCacheDir(), "update.apk");
        try (OutputStream o = new FileOutputStream(f)) { o.write(get(offerUrl)); }
        PackageManager pm = ctx.getPackageManager();
        PackageInfo got = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        PackageInfo me = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNATURES);
        if (got == null || !ctx.getPackageName().equals(got.packageName)) { refuse(f, "the download isn't H6 Dash"); return; }
        if (got.versionCode <= me.versionCode) { refuse(f, "the download isn't newer"); return; }
        if (got.signatures == null || got.signatures.length == 0 || !got.signatures[0].equals(me.signatures[0])) { refuse(f, "the download isn't signed with your key"); return; }
        // the download takes a while: still parked? (the offer stays, so Install can be tapped again)
        if (!car.controls.parked()) { f.delete(); status = "Not installed: the car started moving. Park, then tap Install again."; L.i("update: moving, not installed"); return; }
        status = "Installing " + offerName + ": H6 Dash restarts by itself.";
        L.i("update: installing " + got.versionName + " (" + got.versionCode + ")");
        // through the head unit's own debug connection first: GWM's install whitelist doesn't apply there
        // (2026-12-20); if that isn't available, the normal installer (which the whitelist refuses today)
        String why = LocalAdb.install(f);
        if (why == null) { offerUrl = null; status = "Installed " + offerName + ": H6 Dash restarts by itself."; return; }
        L.w("update: local adb: " + why);
        if (why.startsWith("Failure")) { refuse(f, why); return; }
        viaAdb = why;
        status = "Installing " + offerName + " (" + why + "; trying the normal installer)…";
        PackageInstaller pi = pm.getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        sp.setAppPackageName(ctx.getPackageName());
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("h6dash.apk", 0, f.length())) {
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent done = new Intent(ACTION_DONE).setPackage(ctx.getPackageName());
            s.commit(PendingIntent.getBroadcast(ctx, id, done, PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
        }
        offerUrl = null;
    }

    /** Why the debug connection couldn't install, the last time. */
    private static volatile String viaAdb = "";
    /** GWM's whitelist only gets a say when the debug connection failed: that is what to fix (driver, 2026-12-23; the switch goes off at every restart). */
    static String failed(String what, String msg) {
        if (msg == null || !msg.contains("whitelist")) return what + msg;
        return "ADB is off: Engineer mode › Enable ADB, then Install" + (viaAdb.contains("is off") ? "." : " (" + viaAdb + ").");
    }

    private static void refuse(File f, String why) {
        f.delete(); offerUrl = null;
        status = "Not installed: " + why + ".";
        L.w("update: not installed, " + why);
    }

    private static byte[] get(String url) throws Exception {
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", "H6Dash-updater");
            c.setRequestProperty("Accept", url.contains("api.github.com") ? "application/vnd.github+json" : "application/octet-stream");
            c.setInstanceFollowRedirects(false);
            int rc = c.getResponseCode();
            if (rc / 100 == 3) { url = c.getHeaderField("Location"); c.disconnect(); if (url == null) break; continue; }
            if (rc != 200) { c.disconnect(); throw new Exception("GitHub answered " + rc); }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[65536]; int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                return b.toByteArray();
            } finally { c.disconnect(); }
        }
        throw new Exception("too many redirects");
    }

    /** The installer's answer, and the restart after H6 Dash was replaced. */
    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context ctx, Intent i) {
            String a = i.getAction();
            if (ACTION_DONE.equals(a)) {
                int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
                String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                if (st != PackageInstaller.STATUS_SUCCESS) { status = failed("Install failed: ", msg); L.w("update: install failed " + st + " " + msg); }
            } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
                L.i("update: installed, starting again");
                ctx.startActivity(new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        }
    }
}
