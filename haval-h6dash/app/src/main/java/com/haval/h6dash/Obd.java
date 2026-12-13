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
    static final long STALE_MS = 6000;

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
        Log.i(Pal.TAG, "obd: fault codes stored " + dtcStored + " pending " + dtcPending);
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
                Log.w(Pal.TAG, "obd: " + e);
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
                Log.i(Pal.TAG, "obd: connected, protocol " + protocol + ", coolant " + has[0x05] + " map " + has[0x0B]
                        + " intake " + has[0x0F] + " volts " + has[0x42] + " oil " + has[0x5C]);
            }
            int got = 0;
            for (int pid : Elm.POLL) {
                if (!has[pid] || !alive(g)) continue;
                if (read(l, pid)) got++;
            }
            if (has[Elm.PID_BARO] && round - lastBaro > 30000) { if (read(l, Elm.PID_BARO)) lastBaro = round; }
            if (dtcWanted && alive(g)) readCodes(l);
            synchronized (this) {   // same lock as stop(): a stop mid-round can't be undone here
                if (!alive(g)) return;
                if (got > 0) { state = LIVE; quiet = 0; }
                else if (++quiet >= 3) { state = NO_CAR; hasKnown = false; clearValues(); }
            }
            long spent = System.currentTimeMillis() - round;
            Thread.sleep(Math.max(100, 1000 - spent));
        }
    }

    private boolean read(Link l, int pid) throws IOException {
        String a = ask(l, Elm.pidCmd(pid), 1500);
        double v = Elm.decode(pid, Elm.data(a, pid, Elm.len(pid)));
        if (Double.isNaN(v)) return false;
        synchronized (val) { val[pid] = v; at[pid] = System.currentTimeMillis(); }
        return true;
    }

    private void clearValues() {
        synchronized (val) { for (int i = 0; i < val.length; i++) { val[i] = Double.NaN; at[i] = 0; } }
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
            case 1: return Car.sane(value(Elm.PID_OIL), -40, 180);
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
            BluetoothSocket s;
            try {
                s = dev.createRfcommSocketToServiceRecord(SPP);
                s.connect();
            } catch (IOException first) {
                // Some cheap dongles only take the insecure socket.
                s = dev.createInsecureRfcommSocketToServiceRecord(SPP);
                s.connect();
            }
            return new SocketLink(s);
        }
    }

    static final class SocketLink implements Link {
        private final BluetoothSocket s;
        private final InputStream in;
        private final OutputStream out;
        SocketLink(BluetoothSocket s) throws IOException { this.s = s; in = s.getInputStream(); out = s.getOutputStream(); }
        public void send(String cmd) throws IOException {
            while (in.available() > 0) in.read();   // drop anything left over
            out.write(cmd.getBytes("US-ASCII"));
            out.flush();
        }
        public String answer(long timeoutMs) throws IOException {
            StringBuilder b = new StringBuilder();
            long end = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < end) {
                if (in.available() > 0) {
                    int c = in.read();
                    if (c < 0) throw new IOException("closed");
                    if (c == '>') return b.toString();
                    b.append((char) c);
                } else {
                    try { Thread.sleep(10); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("stopped"); }
                }
            }
            return b.toString();
        }
        public void close() { try { s.close(); } catch (Throwable ignore) {} }
    }
}
