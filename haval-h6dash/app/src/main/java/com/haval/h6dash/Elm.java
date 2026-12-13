package com.haval.h6dash;

import java.util.Locale;

/**
 * The ELM327 side of the OBD backup: which commands may be sent, and how answers are read.
 *
 * Read-only by construction. The only commands that can leave the app are the ELM's own
 * set-up commands below (they change the dongle, not the car) and OBD mode 01 "show current
 * data" requests. Mode 04 (clear fault codes), mode 08 (run a test) and every other mode are
 * refused here, before anything is written to the dongle.
 */
final class Elm {
    private Elm() {}

    /** Set-up sent after connecting: reset, echo off, linefeeds off, spaces off, headers off, automatic protocol. */
    static final String[] INIT = {"ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0"};
    /** Set-up commands the app may send; nothing else starting with AT. */
    private static final String[] AT_OK = {"ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0", "ATDPN", "ATRV", "ATI", "ATAT1", "ATST64"};

    static final int PID_COOLANT = 0x05, PID_MAP = 0x0B, PID_INTAKE = 0x0F, PID_BARO = 0x33, PID_VOLTS = 0x42, PID_OIL = 0x5C;
    /** PIDs read each round, cheapest first. Baro is read now and then (it hardly changes). */
    static final int[] POLL = {PID_COOLANT, PID_MAP, PID_INTAKE, PID_VOLTS, PID_OIL};

    /** True for a command the app is allowed to send. */
    static boolean allowed(String cmd) {
        if (cmd == null) return false;
        String c = cmd.trim().toUpperCase(Locale.US).replace(" ", "");
        if (c.startsWith("AT")) {
            for (String a : AT_OK) if (a.equals(c)) return true;
            return false;
        }
        return c.matches("01[0-9A-F]{2}");   // mode 01, one PID
    }

    static String pidCmd(int pid) { return String.format(Locale.US, "01%02X", pid & 0xFF); }

    /** An answer with the prompt, echo, "SEARCHING..." and spacing taken out; lines kept apart by \n. */
    static String clean(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        for (String line : raw.replace('>', '\n').replace('\r', '\n').split("\n")) {
            String l = line.trim().toUpperCase(Locale.US);
            if (l.isEmpty() || l.startsWith("SEARCHING") || l.startsWith("BUS INIT")) continue;
            if (out.length() > 0) out.append('\n');
            out.append(l.replace(" ", ""));
        }
        return out.toString();
    }


    /**
     * The data bytes of a mode 01 answer for pid ("41 05 7B" gives {0x7B}), or null when the car
     * gave no such answer. With several control units answering, the first one with data wins.
     */
    static int[] data(String cleaned, int pid, int n) {
        if (cleaned == null) return null;
        String head = String.format(Locale.US, "41%02X", pid & 0xFF);
        for (String l : cleaned.split("\n")) {
            int at = l.indexOf(head);
            if (at < 0) continue;
            String hex = l.substring(at + 4);
            if (hex.length() < n * 2) continue;
            int[] b = new int[n];
            try {
                for (int i = 0; i < n; i++) b[i] = Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            } catch (NumberFormatException e) { continue; }
            return b;
        }
        return null;
    }

    /** Bytes each PID answers with. */
    static int len(int pid) {
        switch (pid) {
            case 0x00: case 0x20: case 0x40: return 4;
            case PID_VOLTS: return 2;
            default: return 1;
        }
    }

    /** Decoded value in its normal unit (°C, kPa, V), or NaN. */
    static double decode(int pid, int[] b) {
        if (b == null || b.length < len(pid)) return Double.NaN;
        switch (pid) {
            case PID_COOLANT: case PID_INTAKE: case PID_OIL: return b[0] - 40;
            case PID_MAP: case PID_BARO: return b[0];
            case PID_VOLTS: return (256 * b[0] + b[1]) / 1000.0;
            default: return Double.NaN;
        }
    }

    /** Applies a "which PIDs do you have" answer (base 0x00, 0x20 or 0x40) to the flags. */
    static void supported(boolean[] has, int base, int[] b) {
        if (b == null || b.length < 4) return;
        for (int i = 0; i < 32; i++) {
            int pid = base + i + 1;
            if (pid < has.length) has[pid] = ((b[i / 8] >> (7 - i % 8)) & 1) == 1;
        }
    }

    /** Boost in bar from manifold and outside pressure (kPa). Below zero is vacuum, shown as such. */
    static double boostBar(double mapKpa, double baroKpa) {
        if (Double.isNaN(mapKpa)) return Double.NaN;
        double base = Double.isNaN(baroKpa) || baroKpa < 50 || baroKpa > 110 ? 101.3 : baroKpa;
        return (mapKpa - base) / 100.0;
    }
}
