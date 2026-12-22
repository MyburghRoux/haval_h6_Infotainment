package com.haval.h6dash;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Logs to the phone, no laptop (driver, 2026-12-19). Settings › "Send logs" opens a small page on the
 * head unit for 15 minutes, on the phone's hotspot only. The phone opens the address shown, enters the
 * 4-digit code from the screen and downloads one zip: the app's files (drives, logbook, road watch,
 * trail log, recordings, park file), its settings and the system log. Nothing is sent anywhere: the phone
 * fetches it. Ten wrong codes close the page.
 */
final class PhoneShare {
    static final int PORT = 8080;
    static final long OPEN_MS = 15 * 60000L;

    private static ServerSocket server;
    private static volatile String code = "", address = "";
    private static volatile long until;
    private static volatile int wrong;
    /** For Settings: what to show, "" when closed. */
    static volatile String status = "";

    static boolean open() { return server != null && System.currentTimeMillis() < until; }

    static synchronized void start(final Context ctx) {
        stop();
        String ip = wifiIp();
        if (ip == null) { status = "Not on Wi-Fi: connect the head unit to your phone's hotspot first."; return; }
        try {
            final ServerSocket s = new ServerSocket(PORT, 8, InetAddress.getByName(ip));   // on the hotspot's address only
            server = s;
            code = String.format(Locale.US, "%04d", new SecureRandom().nextInt(10000));
            address = "http://" + ip + ":" + PORT;
            until = System.currentTimeMillis() + OPEN_MS;
            wrong = 0;
            status = "On your phone open " + address + "  ·  code " + code + "  ·  open for 15 min";
            L.i("share: open at " + address);
            Thread t = new Thread(new Runnable() { public void run() { serve(ctx.getApplicationContext(), s); } }, "h6dash-share");
            t.setDaemon(true); t.start();
        } catch (Throwable t) {
            status = "Couldn't open the page: " + t.getMessage();
            L.w("share: " + t);
        }
    }

    static synchronized void stop() {
        if (server != null) { try { server.close(); } catch (Throwable ignore) {} L.i("share: closed"); }
        server = null; until = 0; status = "";
    }

    private static void serve(Context ctx, ServerSocket s) {
        try {
            s.setSoTimeout(5000);
            while (!s.isClosed() && System.currentTimeMillis() < until) {
                Socket c;
                try { c = s.accept(); } catch (java.net.SocketTimeoutException e) { continue; }
                try { handle(ctx, c); } catch (Throwable t) { L.w("share: " + t); }
                finally { try { c.close(); } catch (Throwable ignore) {} }
                if (wrong >= 10) { L.w("share: ten wrong codes, closing"); break; }
            }
        } catch (Throwable t) { L.w("share: " + t); }
        synchronized (PhoneShare.class) { if (server == s) stop(); }
    }

    private static void handle(Context ctx, Socket c) throws Exception {
        c.setSoTimeout(10000);
        BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), Charset.forName("UTF-8")));
        String line = in.readLine();
        if (line == null) return;
        String[] parts = line.split(" ");
        String target = parts.length > 1 ? parts[1] : "/";
        String path = target, given = "";
        int q = target.indexOf('?');
        if (q >= 0) {
            path = target.substring(0, q);
            for (String kv : target.substring(q + 1).split("&")) if (kv.startsWith("c=")) given = kv.substring(2);
        }
        OutputStream out = c.getOutputStream();
        boolean ok = given.equals(code);
        if (!ok && !given.isEmpty()) wrong++;
        if (ok && path.equals("/logs.zip")) { zip(ctx, out); return; }
        String body = ok
                ? "<h2>H6 Dash logs</h2><p><a style='font-size:22px' href='/logs.zip?c=" + code + "'>Download logs (zip)</a></p>"
                  + "<p>Drives, logbook, road watch, trail log, recordings, settings and the system log. They include where the car went and the VIN: keep the file private.</p>"
                : "<h2>H6 Dash</h2>" + (given.isEmpty() ? "" : "<p style='color:#c33'>Wrong code.</p>")
                  + "<form><p>Code on the head unit screen:</p><input name='c' inputmode='numeric' style='font-size:24px;width:120px'> <button style='font-size:22px'>Open</button></form>";
        byte[] b = ("<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><title>H6 Dash</title></head>"
                + "<body style='font-family:sans-serif;padding:20px'>" + body + "</body></html>").getBytes("UTF-8");
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        out.write(b);
        out.flush();
    }

    private static void zip(Context ctx, OutputStream raw) throws Exception {
        String name = "h6dash-logs-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".zip";
        raw.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Disposition: attachment; filename=\"" + name
                + "\"\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        ZipOutputStream z = new ZipOutputStream(raw);
        add(z, ctx.getFilesDir(), "files/");
        File ext = null;
        try { ext = ctx.getExternalFilesDir(null); } catch (Throwable ignore) {}
        if (ext != null) add(z, ext, "external/");
        add(z, new File(ctx.getApplicationInfo().dataDir, "shared_prefs"), "settings/");
        // the system log (the app runs as the system user, so it may read it)
        try {
            Process p = new ProcessBuilder("logcat", "-d", "-v", "threadtime").redirectErrorStream(true).start();
            z.putNextEntry(new ZipEntry("logcat.txt"));
            copy(p.getInputStream(), z);
            z.closeEntry();
            p.destroy();
        } catch (Throwable t) { L.w("share: logcat " + t); }
        z.finish();
        z.flush();
        L.i("share: logs downloaded");
    }

    private static void add(ZipOutputStream z, File f, String as) throws Exception {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] list = f.listFiles();
            if (list != null) for (File k : list) add(z, k, as + k.getName() + (k.isDirectory() ? "/" : ""));
            return;
        }
        if (f.getName().endsWith(".tmp")) return;
        z.putNextEntry(new ZipEntry(as));
        try (InputStream in = new FileInputStream(f)) { copy(in, z); }
        z.closeEntry();
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    /** The head unit's address on Wi-Fi (the phone's hotspot), or null. */
    static String wifiIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || !ni.getName().startsWith("wlan")) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) if (a instanceof Inet4Address) return a.getHostAddress();
            }
        } catch (Throwable ignore) {}
        return null;
    }
}
