package com.haval.h6dash;

import java.util.Locale;

/**
 * The ELM327 side of the OBD backup: which commands may be sent, and how answers are read.
 *
 * Read-only by construction. The only commands that can leave the app are the ELM's own
 * set-up commands below (they change the dongle, not the car), OBD mode 01 "show current
 * data" requests, and the two fault-code reads: mode 03 (stored codes) and mode 07 (pending
 * codes), which only report. Mode 04 (clear fault codes), mode 08 (run a test) and every other
 * mode are refused here, before anything is written to the dongle.
 */
final class Elm {
    private Elm() {}

    /** Set-up sent after connecting: reset, echo off, linefeeds off, spaces off, headers off, automatic protocol. */
    static final String[] INIT = {"ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0"};
    /** Set-up commands the app may send; nothing else starting with AT. */
    private static final String[] AT_OK = {"ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0", "ATDPN", "ATRV", "ATI", "ATAT1", "ATST64"};

    static final int PID_COOLANT = 0x05, PID_MAP = 0x0B, PID_INTAKE = 0x0F, PID_BARO = 0x33, PID_VOLTS = 0x42, PID_OIL = 0x5C;
    /** Engine detail for the Perf tab: calculated load, airflow, throttle position, fuel rate. */
    static final int PID_LOAD = 0x04, PID_MAF = 0x10, PID_THROTTLE = 0x11, PID_FUEL_RATE = 0x5E;
    /** PIDs read each round, gauges first. Baro is read now and then (it hardly changes). */
    static final int[] POLL = {PID_COOLANT, PID_MAP, PID_INTAKE, PID_VOLTS, PID_OIL, PID_LOAD, PID_THROTTLE, PID_MAF, PID_FUEL_RATE};
    /** Fault-code reads: stored codes (mode 03) and pending codes (mode 07). Nothing that clears them. */
    static final String STORED = "03", PENDING = "07";

    /** True for a command the app is allowed to send. */
    static boolean allowed(String cmd) {
        if (cmd == null) return false;
        String c = cmd.trim().toUpperCase(Locale.US).replace(" ", "");
        if (c.startsWith("AT")) {
            for (String a : AT_OK) if (a.equals(c)) return true;
            return false;
        }
        if (c.equals(STORED) || c.equals(PENDING)) return true;   // read fault codes; 04 (clear) is not here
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
            case PID_VOLTS: case PID_MAF: case PID_FUEL_RATE: return 2;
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
            case PID_LOAD: case PID_THROTTLE: return b[0] * 100.0 / 255.0;   // %
            case PID_MAF: return (256 * b[0] + b[1]) / 100.0;                // g/s
            case PID_FUEL_RATE: return (256 * b[0] + b[1]) / 20.0;           // L/h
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

    /**
     * Fuel flow in L/h from intake airflow (g/s), for a petrol engine burning at the chemically
     * correct mix (14.7 g of air per g of fuel, 745 g per litre). A guide: under full load the
     * engine runs richer than this, so it reads a little low there.
     */
    static double litresPerHourFromAir(double mafGs) {
        if (Double.isNaN(mafGs) || mafGs < 0) return Double.NaN;
        return mafGs * 3600.0 / (14.7 * 745.0);
    }

    /**
     * Fault codes from a mode 03 or 07 answer ("P0301", "U0100"…), in the order the car gave them.
     * can: true on a CAN car (ATDPN 6 to 9 or A6 to A9), where each answer starts with a count byte.
     * Handles headers off with one or several control units, and multi-frame answers ("0:", "1:").
     * Returns null when no control unit answered with this mode (NO DATA, garbage).
     */
    static java.util.List<String> codes(String cleaned, String mode, boolean can) {
        if (cleaned == null || mode == null) return null;
        String head = String.format(Locale.US, "%02X", Integer.parseInt(mode, 16) + 0x40);   // 03 -> 43, 07 -> 47
        java.util.List<String> frames = new java.util.ArrayList<String>();
        StringBuilder multi = null;
        for (String l : cleaned.split("\n")) {
            if (l.matches("[0-9A-F]:[0-9A-F]*")) {           // one frame of a multi-frame answer
                if (l.startsWith("0:") || multi == null) { if (multi != null) frames.add(multi.toString()); multi = new StringBuilder(); }
                multi.append(l.substring(2));
            } else if (l.matches("[0-9A-F]{3}")) {           // byte count line before the frames
                if (multi != null) { frames.add(multi.toString()); multi = null; }
            } else if (l.matches("[0-9A-F]+")) {
                if (multi != null) { frames.add(multi.toString()); multi = null; }
                frames.add(l);
            }
        }
        if (multi != null) frames.add(multi.toString());
        java.util.List<String> out = new java.util.ArrayList<String>();
        boolean any = false;
        for (String f : frames) {
            if (!f.startsWith(head)) continue;   // headers are off, so an answer starts with 43 / 47
            String hex = f.substring(2);
            int n = Integer.MAX_VALUE;
            if (can) {
                if (hex.length() < 2) continue;
                n = Integer.parseInt(hex.substring(0, 2), 16);
                hex = hex.substring(2);
            }
            any = true;
            for (int i = 0; i + 4 <= hex.length() && out.size() < 64 && n > 0; i += 4, n--) {
                int a = Integer.parseInt(hex.substring(i, i + 2), 16), b = Integer.parseInt(hex.substring(i + 2, i + 4), 16);
                if (a == 0 && b == 0) continue;               // padding
                String code = codeText(a, b);
                if (!out.contains(code)) out.add(code);
            }
        }
        return any ? out : null;
    }

    /** Two bytes of a fault code as its usual name (0x03 0x01 is P0301). */
    static String codeText(int a, int b) {
        char sys = "PCBU".charAt((a >> 6) & 3);
        return String.format(Locale.US, "%c%d%X%02X", sys, (a >> 4) & 3, a & 0xF, b & 0xFF);
    }

    /** True for the CAN protocols (ATDPN "6" to "C", with an "A" in front when chosen automatically), whose fault-code answers start with a count byte. */
    static boolean isCan(String dpn) {
        if (dpn == null) return false;
        String p = dpn.trim().toUpperCase(Locale.US);
        if (p.startsWith("A")) p = p.substring(1);
        return p.length() == 1 && "6789ABC".indexOf(p.charAt(0)) >= 0;
    }

    /** What a code is about, in words: the common generic ones by name, the rest by system. */
    static String codeMeaning(String code) {
        if (code == null || code.length() != 5) return "";
        String known = COMMON.get(code);
        if (known != null) return known;
        char s = code.charAt(0), d = code.charAt(1);
        String sys = s == 'P' ? "engine or gearbox" : s == 'C' ? "chassis" : s == 'B' ? "body" : "network between modules";
        return sys + (d == '0' || (s == 'P' && d == '2') ? ", standard code" : ", GWM's own code");
    }

    /** Generic SAE J2012 codes that come up most, worded plainly. */
    private static final java.util.Map<String, String> COMMON = new java.util.HashMap<String, String>();
    static {
        String[][] c = {
            {"P0016", "crank and cam timing don't agree (bank 1)"},
            {"P0101", "airflow sensor reading out of range"},
            {"P0113", "intake air temperature sensor reads too high"},
            {"P0117", "coolant temperature sensor reads too low"},
            {"P0118", "coolant temperature sensor reads too high"},
            {"P0128", "engine slow to warm up (thermostat)"},
            {"P0171", "fuel mix too lean (bank 1)"},
            {"P0172", "fuel mix too rich (bank 1)"},
            {"P0234", "turbo overboost"},
            {"P0299", "turbo underboost"},
            {"P0300", "misfires on several cylinders"},
            {"P0301", "misfire on cylinder 1"},
            {"P0302", "misfire on cylinder 2"},
            {"P0303", "misfire on cylinder 3"},
            {"P0304", "misfire on cylinder 4"},
            {"P0420", "catalytic converter below threshold (bank 1)"},
            {"P0442", "small evaporative (fuel vapour) leak"},
            {"P0455", "large evaporative (fuel vapour) leak"},
            {"P0456", "very small evaporative (fuel vapour) leak"},
            {"P0562", "system voltage low"},
            {"P0563", "system voltage high"},
            {"P0700", "gearbox control fault (the gearbox module has its own code)"},
            {"U0100", "lost contact with the engine computer"},
        };
        for (String[] e : c) COMMON.put(e[0], e[1]);
    }
}
