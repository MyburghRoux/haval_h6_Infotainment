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
    static final int PID_RPM = 0x0C, PID_LOAD = 0x04, PID_MAF = 0x10, PID_THROTTLE = 0x11, PID_FUEL_RATE = 0x5E;
    /** Ambient air temperature: this H6's engine ECU supports it (0140 bitmap 7EDC0400; dump read 24 °C). */
    static final int PID_AMBIENT = 0x46;
    /**
     * Engine health check (asked only while the Health page is open): monitor status / MIL (01), short and
     * long fuel trim (06, 07), ignition timing (0E), fuel rail pressure (23), catalyst temperature (3C).
     * All supported by this H6's engine ECU (dump 2026-12-16).
     */
    static final int PID_MONITOR = 0x01, PID_STFT = 0x06, PID_LTFT = 0x07, PID_TIMING = 0x0E, PID_RAIL = 0x23, PID_CAT = 0x3C;
    static final int[] HEALTH = {PID_MONITOR, PID_STFT, PID_LTFT, PID_TIMING, PID_RAIL, PID_CAT};
    /** PIDs read each round, gauges first. Baro is read now and then (it hardly changes). */
    /** Asked every round: they move fast. */
    static final int[] FAST = {PID_RPM, PID_MAP, PID_THROTTLE, PID_LOAD};
    /** One of these per round, in turn. -1 is the GWM oil temperature (mode 22). */
    static final int[] SLOW = {PID_COOLANT, -1, PID_INTAKE, -1, PID_VOLTS, -1, PID_MAF, PID_FUEL_RATE, PID_OIL, PID_AMBIENT};
    static final int[] POLL = {PID_RPM, PID_COOLANT, PID_MAP, PID_INTAKE, PID_VOLTS, PID_OIL, PID_LOAD, PID_THROTTLE, PID_MAF, PID_FUEL_RATE, PID_AMBIENT};
    /** Fault-code reads: stored codes (mode 03) and pending codes (mode 07). Nothing that clears them. */
    static final String STORED = "03", PENDING = "07";

    /** GWM mode-22 identifiers by ECU, as Car Scanner's Haval H6 gen.3 profile reads them (from its log). */
    static final String[][] GWM_22 = {
        // engine (OBDb generic Haval set, plus Car Scanner's; F500 from Car Scanner)
        {"7E0", "002F", "00A6", "0106", "0107", "010F", "0111", "0112", "0113", "0114", "0132", "0152", "0154", "016A",
                "016D", "0170", "0171", "0172", "0173", "0174", "0175", "0176", "0177", "017F", "0180", "0181", "0182",
                "0183", "11A0", "11A6", "1200", "1201", "1202", "1203", "1204", "1205", "1206", "1207", "1208", "121E",
                "12C5", "1469", "1602", "1603", "1611", "1612", "1702", "210C", "FD19", "F500"},
        // 7-speed DCT
        {"7E1", "6901", "6902", "6903", "690B", "690C", "690D", "6915", "6925", "6926", "6932", "6933", "6934", "69BC",
                "69BD", "6A0A", "6A1A", "D126"},
        {"76C", "0210"},           // tyre pressures and temperatures
        {"782", "6303"},           // wheel speeds
        {"763", "A012", "A019"},   // climate: evaporator, cabin
    };

    /** True for a command the app is allowed to send. */
    static boolean allowed(String cmd) {
        if (cmd == null) return false;
        String c = cmd.trim().toUpperCase(Locale.US).replace(" ", "");
        if (c.equals(HDR_ENGINE) || c.equals(HDR_ALL)) return true;   // address the engine ECU only (which ECU to read from)
        if (c.startsWith("AT")) {
            for (String a : AT_OK) if (a.equals(c)) return true;
            return false;
        }
        if (c.equals(STORED) || c.equals(PENDING)) return true;   // read fault codes; 04 (clear) is not here
        for (String r : READ_22) if (r.equals(c)) return true;   // GWM ReadDataByIdentifier, a fixed list
        // mode 01, one PID, optionally with "expect 1 answer" (1) so the ELM returns at once
        return c.matches("01[0-9A-F]{2}1?");
    }

    /**
     * The one-off dump's wider list, still reads only: headers on, picking which ECU to ask (ATSH 7xx),
     * vehicle info (mode 09) and ReadDataByIdentifier (mode 22). Never 04 (clear codes), 2E (write),
     * 2F (actuate), 31 (routines), 10 (session) or 27 (security).
     */
    static boolean allowedDump(String cmd) {
        if (allowed(cmd)) return true;
        if (cmd == null) return false;
        String c = cmd.trim().toUpperCase(Locale.US).replace(" ", "");
        return c.equals("ATH1") || c.matches("ATSH7[0-9A-F]{2}") || c.matches("01[0-9A-F]{2}") || c.matches("09[0-9A-F]{2}") || c.matches("22[0-9A-F]{4}");
    }

    static String pidCmd(int pid) { return String.format(Locale.US, "01%02X", pid & 0xFF); }

    /** The quick form: "expect one answer", so the ELM doesn't sit out its timeout waiting for more. */
    static String pidCmdFast(int pid) { return pidCmd(pid) + "1"; }

    static final String HDR_ENGINE = "ATSH7E0", HDR_ALL = "ATSH7DF";
    /**
     * GWM engine-ECU values (7E0, mode 22) H6 Dash reads, as the 2021 H6 2.0T answered them on 2026-12-16.
     * Scaling from OBDb's generic Haval set. Others it lists (odometer, oil pressure, 1602 oil) are refused
     * by this ECU (7F 22 31). The DCT (7E1) doesn't answer at all.
     */
    static final String G_OIL = "0107", G_FUEL_L = "0106", G_BOOST = "010F", G_BOOST_TGT = "0112", G_WASTEGATE = "1612",
            G_MISFIRES = "017F", G_AC = "210C";
    static final String[] G_KNOCK = {"0170", "0171", "0172", "0173"};
    /** Health-only GWM values: turbo inlet (exhaust side) temperature, intake cam timing actual / target. */
    static final String G_TURBO_C = "0114", G_VVT = "0152", G_VVT_TGT = "0154";
    static final String[] GWM = {G_OIL, G_FUEL_L, G_BOOST_TGT, G_WASTEGATE, G_BOOST, "0170", "0171", "0172", "0173", G_MISFIRES, G_AC,
            G_TURBO_C, G_VVT, G_VVT_TGT};
    static boolean healthOnly(String id) { return G_TURBO_C.equals(id) || G_VVT.equals(id) || G_VVT_TGT.equals(id); }
    static final String[] READ_22 = new String[GWM.length];
    static { for (int i = 0; i < GWM.length; i++) READ_22[i] = "22" + GWM[i]; }
    static final String OIL_22 = "22" + G_OIL;

    /** A GWM value from its answer ("62" + id + data), in its unit (°C, L, kPa, %, °, count), or NaN. */
    static double gwm(String id, String cleaned) {
        if (cleaned == null || id == null) return Double.NaN;
        String head = "62" + id;
        for (String l : cleaned.split("\\n")) {
            int at = l.indexOf(head);
            if (at < 0) continue;
            String hex = l.substring(at + head.length());
            try {
                if (id.startsWith("017") && id.compareTo("0173") <= 0) {   // knock retard, signed byte, x0.75°
                    if (hex.length() < 2) continue;
                    return (byte) Integer.parseInt(hex.substring(0, 2), 16) * 0.75;
                }
                if (hex.length() < 4) continue;
                int u = Integer.parseInt(hex.substring(0, 4), 16);
                switch (id) {
                    case G_OIL: case G_TURBO_C: return u * 0.023437 - 273.15;   // °C
                    case G_VVT: return (short) u * 0.0156;              // ° (signed)
                    case G_VVT_TGT: return (short) u * 0.0078;
                    case G_FUEL_L: return u / 10.0;                     // litres
                    case G_BOOST: case G_BOOST_TGT: return u / 128.0;   // kPa, absolute
                    case "1611": case G_WASTEGATE: return u * 1953 / 250000.0;   // % open
                    case G_MISFIRES: return u;                          // count
                    case G_AC: return u * 0.2;                          // kPa
                    default: return Double.NaN;
                }
            } catch (NumberFormatException e) { /* next line */ }
        }
        return Double.NaN;
    }

    /** Oil °C from a 22 0107 answer, or NaN. */
    static double oil22(String cleaned) { return gwm(G_OIL, cleaned); }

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
            case PID_RPM: case PID_VOLTS: case PID_MAF: case PID_FUEL_RATE: case PID_RAIL: case PID_CAT: return 2;
            case PID_MONITOR: return 4;
            default: return 1;
        }
    }

    /** Decoded value in its normal unit (°C, kPa, V), or NaN. */
    static double decode(int pid, int[] b) {
        if (b == null || b.length < len(pid)) return Double.NaN;
        switch (pid) {
            case PID_COOLANT: case PID_INTAKE: case PID_OIL: case PID_AMBIENT: return b[0] - 40;
            case PID_MAP: case PID_BARO: return b[0];
            case PID_RPM: return (256 * b[0] + b[1]) / 4.0;                   // rpm
            case PID_VOLTS: return (256 * b[0] + b[1]) / 1000.0;
            case PID_LOAD: case PID_THROTTLE: return b[0] * 100.0 / 255.0;   // %
            case PID_MAF: return (256 * b[0] + b[1]) / 100.0;                // g/s
            case PID_FUEL_RATE: return (256 * b[0] + b[1]) / 20.0;           // L/h
            case PID_STFT: case PID_LTFT: return (b[0] - 128) * 100.0 / 128.0;   // % (+ adding fuel)
            case PID_TIMING: return b[0] / 2.0 - 64;                          // ° before TDC
            case PID_RAIL: return (256 * b[0] + b[1]) * 10 / 1000.0;          // MPa
            case PID_CAT: return (256 * b[0] + b[1]) / 10.0 - 40;            // °C
            case PID_MONITOR: {
                // byte A: bit 7 MIL on, 0-6 stored codes; B/C/D: monitors supported and not yet complete
                int incomplete = Integer.bitCount((b[1] >> 4) & b[1] & 0x07) + Integer.bitCount(b[2] & b[3]);
                return b[0] * 256 + incomplete;
            }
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
    /** The H6's 2.0T (GW4C20): 1.967 L. */
    static final double DISPLACEMENT_L = 1.967;

    /**
     * Airflow in g/s worked out when the engine has no airflow sensor (this H6 measures boost pressure
     * instead): from the engine computer's calculated load (its own air model: load % of a full cylinder
     * of air at 25 °C, sea level), or else from boost pressure and intake air (speed-density, about 85 %
     * filling). An estimate, roughly within 15 %.
     */
    static double airFromEngine(double loadPct, double mapKpa, double intakeC, double rpm) {
        if (Double.isNaN(rpm) || rpm < 300) return Double.NaN;
        double cylPerSec = DISPLACEMENT_L * rpm / 120.0;                       // litres of swept volume per second
        if (!Double.isNaN(loadPct) && loadPct > 0) return loadPct / 100.0 * cylPerSec * 1.184;   // g/L of air at 25 °C
        if (!Double.isNaN(mapKpa) && mapKpa > 10) {
            double tK = (Double.isNaN(intakeC) ? 30 : intakeC) + 273.15;
            return mapKpa * 1000.0 * (cylPerSec / 1000.0) * 0.85 / (287.05 * tK) * 1000.0;
        }
        return Double.NaN;
    }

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
