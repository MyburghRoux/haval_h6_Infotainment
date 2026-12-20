package com.haval.h6dash;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/**
 * OBD backup over a Bluetooth ELM327 dongle (the common cheap "OBD2 Bluetooth" plug).
 * Fills coolant, engine oil, intake air, boost and battery voltage when the car's own
 * head-unit data doesn't have them, and gives engine load, throttle and fuel flow to the Perf
 * tab. Only mode 01 "current data" requests are sent, plus the fault-code reads (modes 03 and
 * 07) when the driver asks for them; nothing that clears codes (see Elm).
 * Runs on its own thread, only while the app is on screen and a dongle has been chosen.
 */
final class Obd {
    /** One connection to a dongle. A fake one stands in for the dongle in tests. */
    interface Link {
        void send(String cmd) throws IOException;
        /** Everything up to the ELM's '>' prompt, or what came before the time ran out. */
        String answer(long timeoutMs) throws IOException;
        void close();
    }

    interface Connector { Link open(String address) throws IOException; }

    static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    /** A value older than this is no longer shown. */
    static final long STALE_MS = 15000;   // slow values come round every ~5 s

    static final int OFF = 0, CONNECTING = 1, NO_CAR = 2, LIVE = 3, CANT_REACH = 4;

    volatile int state = OFF;
    volatile String protocol = "";
    volatile String error = "";

    // ---- fault codes: read once when asked, on the dongle's own thread ----
    static final int DTC_NONE = 0, DTC_WAITING = 1, DTC_DONE = 2, DTC_FAILED = 3;
    volatile int dtcState = DTC_NONE;
    volatile java.util.List<String> dtcStored = java.util.Collections.emptyList(), dtcPending = java.util.Collections.emptyList();
    volatile long dtcAt;
    private volatile boolean dtcWanted;
    private volatile String dumpWanted;

    /** Log every value the car answers over OBD (read only), on the next round. */
    void requestDump(String label) { dumpWanted = label == null ? "obd" : label; }

    private String askDump(Link l, String cmd, long timeout) throws IOException {
        if (!Elm.allowedDump(cmd)) throw new IllegalArgumentException("not a read command: " + cmd);
        l.send(cmd + "\r");
        return Elm.clean(l.answer(timeout));
    }

    /** The dump: supported mode-01 PIDs, mode 09, and GWM mode-22 values, with ECU headers. Ends with ATZ. */
    private void dump(Link l, String label) throws IOException {
        String t = "obd dump " + label + " ";
        long t0 = System.currentTimeMillis();
        int n = 0;
        askDump(l, "ATSH7DF", 1500);   // mode 01 only answers on the functional address
        askDump(l, "ATH1", 1500);
        boolean[] sup = new boolean[0x100];
        sup[0] = true;
        for (int base = 0; base < 0x100; base += 0x20) {
            if (!sup[base]) break;
            String cmd = String.format(java.util.Locale.US, "01%02X", base);
            String a = askDump(l, cmd, 3000);
            L.i(t + "7DF " + cmd + " = " + a.replace("\n", " | "));
            n++;
            // Any ECU's bitmap counts: headers on, so find "41xx" anywhere in each line.
            for (String ln : a.split("\n")) {
                int at = ln.indexOf(String.format(java.util.Locale.US, "41%02X", base));
                if (at < 0 || ln.length() < at + 12) continue;
                try {
                    long bits = Long.parseLong(ln.substring(at + 4, at + 12), 16);
                    for (int i = 0; i < 32; i++) if (((bits >> (31 - i)) & 1) == 1 && base + i + 1 < 0x100) sup[base + i + 1] = true;
                } catch (NumberFormatException ignore) {}
            }
        }
        for (int pid = 1; pid < 0x100; pid++) {
            if (!sup[pid] || pid % 0x20 == 0) continue;
            String cmd = String.format(java.util.Locale.US, "01%02X", pid);
            L.i(t + "7DF " + cmd + " = " + askDump(l, cmd, 2000).replace("\n", " | "));
            n++;
        }
        for (String cmd : new String[]{"0900", "0902", "0904", "0906", "090A"}) {
            L.i(t + "7DF " + cmd + " = " + askDump(l, cmd, 3000).replace("\n", " | "));
            n++;
        }
        for (String[] ecu : Elm.GWM_22) {
            askDump(l, "ATSH" + ecu[0], 1500);
            for (int i = 1; i < ecu.length; i++) {
                L.i(t + ecu[0] + " 22" + ecu[i] + " = " + askDump(l, "22" + ecu[i], 2500).replace("\n", " | "));
                n++;
            }
        }
        // ATZ puts the header and everything else back; the next round starts over.
        for (String c : Elm.INIT) ask(l, c, c.equals("ATZ") ? 3000 : 1500);
        hasKnown = false;
        L.i(t + "done, " + n + " requests in " + (System.currentTimeMillis() - t0) + " ms");
    }

    /** Ask for the fault codes. They are read in the next round, if the car is answering. */
    void requestCodes() {
        if (address == null || !running) { dtcState = DTC_FAILED; return; }
        dtcWanted = true;
        dtcState = DTC_WAITING;
    }

    /** The fault-code result in words, for the All data tab. */
    String codesText() {
        switch (dtcState) {
            case DTC_WAITING: return state == LIVE ? "Reading fault codes…" : "Fault codes: waiting for the car to answer (ignition on?)";
            case DTC_FAILED: return "Fault codes: no answer. Choose a dongle and switch the ignition on, then try again.";
            case DTC_DONE: {
                java.util.List<String> st = dtcStored, pe = dtcPending;
                if (st.isEmpty() && pe.isEmpty()) return "No fault codes stored or pending.";
                StringBuilder b = new StringBuilder();
                if (!st.isEmpty()) b.append("Stored: ").append(list(st));
                if (!pe.isEmpty()) b.append(b.length() > 0 ? "\n" : "").append("Pending: ").append(list(pe));
                return b.toString();
            }
            default: return "";
        }
    }

    private static String list(java.util.List<String> codes) {
        StringBuilder b = new StringBuilder();
        for (String c : codes) b.append(b.length() > 0 ? "; " : "").append(c).append(" (").append(Elm.codeMeaning(c)).append(')');
        return b.toString();
    }

    /** One fault-code read on the open link (both stored and pending). Runs on the dongle thread. */
    private void readCodes(Link l) throws IOException {
        dtcWanted = false;
        boolean can = Elm.isCan(protocol);
        java.util.List<String> st = Elm.codes(ask(l, Elm.STORED, 6000), Elm.STORED, can);
        java.util.List<String> pe = Elm.codes(ask(l, Elm.PENDING, 6000), Elm.PENDING, can);
        if (st == null && pe == null) { dtcState = DTC_FAILED; return; }
        dtcStored = st == null ? java.util.Collections.<String>emptyList() : st;
        dtcPending = pe == null ? java.util.Collections.<String>emptyList() : pe;
        dtcAt = System.currentTimeMillis();
        dtcState = DTC_DONE;
        L.i("obd: fault codes stored " + dtcStored + " pending " + dtcPending);
    }
    private final double[] val = new double[0x60];
    private final long[] at = new long[0x60];
    final boolean[] has = new boolean[0x61];
    private volatile boolean hasKnown;

    private final Connector connector;
    private volatile String address;
    private volatile Thread worker;
    private volatile Link link;
    private volatile boolean running;
    private int generation;

    Obd(Connector c) {
        connector = c;
        for (int i = 0; i < val.length; i++) val[i] = Double.NaN;
    }

    static Obd bluetooth() { return new Obd(new BtConnector()); }

    String address() { return address; }

    /** Use this dongle (null: none). Starts or restarts the worker if the app is running. */
    synchronized void use(String addr) {
        address = addr == null || addr.isEmpty() ? null : addr;
        restart();
    }

    synchronized void start() { running = true; restart(); }

    synchronized void stop() {
        running = false;
        generation++;
        Thread w = worker; worker = null;
        Link l = link; link = null;
        if (l != null) l.close();
        if (w != null) w.interrupt();
        state = OFF;
    }

    private void restart() {
        generation++;
        Thread w = worker; worker = null;
        Link l = link; link = null;
        if (l != null) l.close();
        if (w != null) w.interrupt();
        clearValues();
        if (!running || address == null) { state = OFF; return; }
        final int g = generation;
        final String addr = address;
        Thread t = new Thread(new Runnable() { public void run() { loop(g, addr); } }, "h6dash-obd");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    private boolean alive(int g) { return running && g == generation && !Thread.currentThread().isInterrupted(); }

    private void loop(int g, String addr) {
        long wait = 5000;
        while (alive(g)) {
            state = CONNECTING;
            try {
                Link l = connector.open(addr);
                if (!alive(g)) { l.close(); return; }
                link = l;
                session(g, l);
                wait = 5000;
            } catch (InterruptedException e) {
                return;
            } catch (Throwable e) {
                if (!alive(g)) return;
                error = String.valueOf(e.getMessage());
                L.w("obd: " + e);
                state = CANT_REACH;
            } finally {
                Link l = link;
                if (l != null) { l.close(); link = null; }
                clearValues();
            }
            if (!alive(g)) return;
            if (state == LIVE || state == CONNECTING) state = CANT_REACH;
            try { Thread.sleep(wait); } catch (InterruptedException e) { return; }
            wait = Math.min(30000, wait * 2);
        }
    }

    private String ask(Link l, String cmd, long timeout) throws IOException {
        if (!Elm.allowed(cmd)) throw new IllegalArgumentException("not a read command: " + cmd);
        l.send(cmd + "\r");
        return Elm.clean(l.answer(timeout));
    }

    /** One connected session. Returns when the link fails; throws on a broken link. */
    private void session(int g, Link l) throws IOException, InterruptedException {
        for (String c : Elm.INIT) {
            String a = ask(l, c, c.equals("ATZ") ? 3000 : 1500);
            if (c.equals("ATZ") && a.isEmpty()) throw new IOException("the dongle didn't answer");
        }
        hasKnown = false;
        int quiet = 0;
        long lastBaro = 0;
        while (alive(g)) {
            long round = System.currentTimeMillis();
            if (!hasKnown) {
                String a = ask(l, "0100", 8000);   // the first request also finds the protocol
                int[] b = Elm.data(a, 0x00, 4);
                if (!alive(g)) return;   // stopped while that was on its way: leave the state as stop() set it
                if (b == null) {   // dongle fine, car quiet (ignition off): keep asking
                    if (a.isEmpty() && ++quiet > 3) throw new IOException("the dongle stopped answering");
                    if (!a.isEmpty()) quiet = 0;
                    state = NO_CAR;
                    Thread.sleep(4000);
                    continue;
                }
                quiet = 0;
                java.util.Arrays.fill(has, false);
                Elm.supported(has, 0x00, b);
                if (has[0x20]) { Elm.supported(has, 0x20, Elm.data(ask(l, "0120", 2000), 0x20, 4)); }
                if (has[0x40]) { Elm.supported(has, 0x40, Elm.data(ask(l, "0140", 2000), 0x40, 4)); }
                hasKnown = true;
                String p = ask(l, "ATDPN", 1500);
                protocol = p.split("\n")[0];
                // 11-bit CAN (6, A6 when found automatically): the GWM oil read works there. Mode 01 stays on
                // the functional address: the H6's engine ECU answers 7F 01 11 (not supported) to 01 sent to 7E0.
                gwmOn = protocol.equals("6") || protocol.equals("A6");
                gwmMiss = 0;
                L.i("obd: connected, protocol " + protocol + ", coolant " + has[0x05] + " map " + has[0x0B]
                        + " intake " + has[0x0F] + " volts " + has[0x42] + " oil " + has[0x5C]);
            }
            int got = 0;
            for (int pid : Elm.FAST) {
                if (!has[pid] || !alive(g)) continue;
                if (read(l, pid)) got++;
            }
            // one slow value per round; a full turn takes a couple of seconds, well inside STALE_MS
            for (int tries = 0; tries < Elm.SLOW.length && alive(g); tries++) {
                int pid = Elm.SLOW[slowAt++ % Elm.SLOW.length];
                if (pid == -1) {
                    if (!gwmOn) continue;
                    // two GWM values per turn, on the engine ECU's own address, then back to 7DF for mode 01
                    ask(l, Elm.HDR_ENGINE, 1000);
                    try {
                        for (int k = 0, guard = 0; k < 2 && guard < Elm.GWM.length * 2; guard++) {
                            int n = gwmAt++ % Elm.GWM.length;
                            String id = Elm.GWM[n];
                            if (!healthWanted && Elm.healthOnly(id)) continue;   // only while the Health page is open
                            k++;
                            double v = Elm.gwm(id, ask(l, "22" + id, 1000));
                            if (!Double.isNaN(v)) { synchronized (val) { gwmVal[n] = v; gwmTime[n] = System.currentTimeMillis(); } got++; gwmMiss = 0; }
                            else if (++gwmMiss > 3 * Elm.GWM.length) gwmOn = false;   // this car doesn't answer any of them
                        }
                    } finally { ask(l, Elm.HDR_ALL, 1000); }
                    break;
                }
                if (!has[pid]) continue;
                if (read(l, pid)) got++;
                break;
            }
            // rpm again after the slow step, so it refreshes twice a round (driver, 2026-12-20: "laggy rpm")
            if (has[Elm.PID_RPM] && alive(g) && read(l, Elm.PID_RPM)) got++;
            if (healthWanted && alive(g)) {   // one health-check value per round, while the Health page is open
                int hp = Elm.HEALTH[healthAt++ % Elm.HEALTH.length];
                if (has[hp] && read(l, hp)) got++;
            }
            if (has[Elm.PID_BARO] && round - lastBaro > 30000) { if (read(l, Elm.PID_BARO)) lastBaro = round; }
            if (dtcWanted && alive(g)) readCodes(l);
            String dw = dumpWanted;
            if (dw != null && alive(g)) { dumpWanted = null; dump(l, dw); }
            synchronized (this) {   // same lock as stop(): a stop mid-round can't be undone here
                if (!alive(g)) return;
                if (got > 0) { state = LIVE; quiet = 0; }
                else if (++quiet >= 3) { state = NO_CAR; hasKnown = false; clearValues(); }
            }
            Thread.sleep(30);   // straight into the next round: the rounds themselves are the pace
        }
    }

    /**
     * "Expect one answer" (01 0C 1): the ELM replies as soon as the engine ECU has, instead of waiting out
     * its timeout for other ECUs (2026-12-20). Dongles that don't understand it fall back to the plain form.
     */
    private boolean quick = true;
    private int quickMiss;

    private boolean read(Link l, int pid) throws IOException {
        String a = ask(l, quick ? Elm.pidCmdFast(pid) : Elm.pidCmd(pid), 1000);
        double v = Elm.decode(pid, Elm.data(a, pid, Elm.len(pid)));
        if (Double.isNaN(v) && quick && ++quickMiss >= 4) {
            quick = false;
            L.i("obd: the dongle doesn't take the quick form, using the plain one");
            a = ask(l, Elm.pidCmd(pid), 1000);
            v = Elm.decode(pid, Elm.data(a, pid, Elm.len(pid)));
        } else if (!Double.isNaN(v)) quickMiss = 0;
        if (Double.isNaN(v)) return false;
        synchronized (val) { val[pid] = v; at[pid] = System.currentTimeMillis(); }
        return true;
    }

    private int slowAt, gwmAt, gwmMiss, healthAt;
    /** Set while the Health page is open: the engine health values are asked for too. */
    volatile boolean healthWanted;
    private boolean gwmOn;
    private final double[] gwmVal = new double[Elm.GWM.length];
    private final long[] gwmTime = new long[Elm.GWM.length];

    /** A GWM engine value (Elm.G_*), or NaN when there's none or it's stale. */
    double gwm(String id) {
        for (int n = 0; n < Elm.GWM.length; n++) {
            if (!Elm.GWM[n].equals(id)) continue;
            synchronized (val) { return gwmTime[n] == 0 || System.currentTimeMillis() - gwmTime[n] > STALE_MS * 2 ? Double.NaN : gwmVal[n]; }
        }
        return Double.NaN;
    }

    /** Engine oil °C from the GWM read, or NaN. */
    double oilTemp() { return gwm(Elm.G_OIL); }

    private void clearValues() {
        synchronized (val) { java.util.Arrays.fill(gwmTime, 0); for (int i = 0; i < val.length; i++) { val[i] = Double.NaN; at[i] = 0; } }
    }

    /** Latest value of a PID, or NaN when there's none or it's stale. */
    double value(int pid) {
        synchronized (val) {
            if (pid < 0 || pid >= val.length || at[pid] == 0) return Double.NaN;
            return System.currentTimeMillis() - at[pid] > STALE_MS ? Double.NaN : val[pid];
        }
    }

    /** The value for one of the app's gauges (Slots index), or NaN. baroKpa: the car's own, as a fallback. */
    double slot(int i, double carBaroKpa) {
        switch (i) {
            case 0: return Car.sane(value(Elm.PID_COOLANT), -40, 160);
            case 1: { double g = oilTemp(); return Car.sane(Double.isNaN(g) ? value(Elm.PID_OIL) : g, -40, 180); }
            case 2: return Car.sane(value(Elm.PID_INTAKE), -40, 120);
            case 4: {
                double baro = value(Elm.PID_BARO);
                return Car.sane(Elm.boostBar(value(Elm.PID_MAP), Double.isNaN(baro) ? carBaroKpa : baro), -1.2, 3.5);
            }
            case 5: return Car.sane(value(Elm.PID_VOLTS), 5, 20);
            default: return Double.NaN;
        }
    }

    /** Short words for the settings line. */
    String describe(String name) {
        String who = name == null ? "the dongle" : name;
        switch (state) {
            case CONNECTING: return "connecting to " + who + "…";
            case NO_CAR: return who + " is connected, the car isn't answering (ignition off?)";
            case LIVE: return "reading the car through " + who;
            case CANT_REACH: return "can't reach " + who + " (plugged in? paired?), trying again";
            default: return address == null ? "off" : "waiting";
        }
    }

    // ------------------------------------------------------------------ Bluetooth
    static final class BtConnector implements Connector {
        public Link open(String address) throws IOException {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null) throw new IOException("no Bluetooth on this unit");
            if (!ad.isEnabled()) throw new IOException("Bluetooth is off");
            BluetoothDevice dev = ad.getRemoteDevice(address);
            try { ad.cancelDiscovery(); } catch (Throwable ignore) {}
            // Unpaired first: these dongles work without pairing, and a secure socket makes the head
            // unit try to pair, which hangs ~35 s with no PIN prompt and then fails.
            IOException last = null;
            for (int m = 0; m < 3; m++) {
                BluetoothSocket s = null;
                long t0 = System.currentTimeMillis();
                try {
                    if (m == 0) s = (BluetoothSocket) dev.getClass().getMethod("createInsecureRfcommSocket", int.class).invoke(dev, 1);
                    else if (m == 1) s = dev.createInsecureRfcommSocketToServiceRecord(SPP);
                    else s = dev.createRfcommSocketToServiceRecord(SPP);
                    s.connect();
                    L.i("obd: connected by method " + m + " in " + (System.currentTimeMillis() - t0) + " ms");
                    return new SocketLink(s);
                } catch (Throwable e) {
                    Throwable c = e instanceof java.lang.reflect.InvocationTargetException ? e.getCause() : e;
                    L.w("obd: method " + m + " failed after " + (System.currentTimeMillis() - t0) + " ms: " + c);
                    last = c instanceof IOException ? (IOException) c : new IOException(String.valueOf(c));
                    if (s != null) try { s.close(); } catch (Throwable ignore) {}
                }
            }
            throw last;
        }
    }

    /**
     * The Bluetooth socket as a Link. A reader thread drains the socket into a queue, because
     * InputStream.available() is an ioctl the head unit's SELinux denies to system apps
     * on Bluetooth sockets: the blocking read() is allowed.
     */
    static final class SocketLink implements Link {
        private final BluetoothSocket s;
        private final OutputStream out;
        private final java.util.concurrent.LinkedBlockingQueue<Integer> q = new java.util.concurrent.LinkedBlockingQueue<Integer>();
        private volatile boolean closed;
        SocketLink(BluetoothSocket sock) throws IOException {
            s = sock; out = s.getOutputStream();
            final InputStream in = s.getInputStream();
            Thread t = new Thread(new Runnable() { public void run() {
                try {
                    byte[] buf = new byte[256];
                    while (!closed) {
                        int n = in.read(buf);
                        if (n < 0) break;
                        for (int i = 0; i < n; i++) q.offer(buf[i] & 0xFF);
                    }
                } catch (IOException ignore) {
                } finally { closed = true; q.offer(-1); }
            } }, "obd-read");
            t.setDaemon(true);
            t.start();
        }
        public void send(String cmd) throws IOException {
            if (closed) throw new IOException("closed");
            q.clear();   // drop anything left over
            // No flush(): on a Bluetooth socket it's an ioctl (TIOCOUTQ) SELinux denies to system
            // apps here, and the stream is unbuffered, so the bytes have already gone.
            out.write(cmd.getBytes("US-ASCII"));
        }
        public String answer(long timeoutMs) throws IOException {
            StringBuilder b = new StringBuilder();
            long end = System.currentTimeMillis() + timeoutMs;
            try {
                while (true) {
                    long left = end - System.currentTimeMillis();
                    if (left <= 0) return b.toString();
                    Integer c = q.poll(left, java.util.concurrent.TimeUnit.MILLISECONDS);
                    if (c == null) return b.toString();
                    if (c < 0) throw new IOException("closed");
                    if (c == '>') return b.toString();
                    b.append((char) (int) c);
                }
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("stopped"); }
        }
        public void close() { closed = true; try { s.close(); } catch (Throwable ignore) {} }
    }
}
