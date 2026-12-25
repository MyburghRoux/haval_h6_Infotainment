package com.haval.h6dash;

import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The amplifier's own sound tuning (driver, 2026-12-23): the equaliser, DTS and bass boost
 * inside the car's sound chip, so it works on every source, the radio included. All of it from our own recon:
 *  - the calls: aptiv.support.car.AptivCarAudio (setTuningCommand, ...)
 *  - the limits: GWM's Engineer Mode sound screen, whose labels carry name#min#max. The sound driver checks nothing
 *    itself, so nothing outside them may leave here (allowed(), and Controls asks it for every single command)
 *  - the stock values: vendor/aptiv/audio/B01G_*_Speaker_Calibration.xml, the same in all four B01 files, for DTS on.
 *    The equaliser's frequencies and widths aren't in it: 80, 800, 8000 Hz and 0.7 are ours, the factory's are unknown.
 * The car keeps its own bass/mid/treble, balance, fade, speed volume, seat and DTS switch; the tuning commands it
 * forgets when the head unit restarts, so H6 Dash sends them again at each start (tick).
 * Not here, on purpose: the levelling commands (ALE, auto leveler, limit, reference, input gain) drove the volume to
 * its maximum in the car, and the seat and speaker delays made no difference anyone could hear (driver, 2026-12-23).
 */
final class CarSound {
    private CarSound() {}
    static final String K_ON = "csnd.on", K_TUNE = "csnd.tune", K_PRESET = "csnd.preset", K_SLOT = "csnd.slot";

    // What a value belongs to, so a change sends only its own group.
    static final int EQ = 1, MODE = 2, STAGE = 4, BASS = 8, ALL = 15;

    // The values of a tune, by index. The equaliser's come in threes: frequency, width (Q), gain.
    static final int BASS_HZ = 0, BASS_Q = 1, BASS_DB = 2, MID_HZ = 3, MID_Q = 4, MID_DB = 5, TREB_HZ = 6, TREB_Q = 7, TREB_DB = 8,
            LISTEN = 9, FOCUS_F = 10, FOCUS_R = 11, FOCUS_C = 12, CENTRE = 13, PHANTOM = 14,
            BOOST_F = 15, BOOST_R = 16, BOOST_S = 17, BOOST_F_AMT = 18, BOOST_R_AMT = 19,
            N = 20;
    /** min, max, step, stock, group. */
    private static final float[][] T = {
            {20, 300, 5, 80, EQ}, {0.3f, 5, 0.1f, 0.7f, EQ}, {-10, 10, 0.5f, 0, EQ},
            {200, 2000, 50, 800, EQ}, {0.3f, 5, 0.1f, 0.7f, EQ}, {-10, 10, 0.5f, 0, EQ},
            {1000, 16000, 500, 8000, EQ}, {0.3f, 5, 0.1f, 0.7f, EQ}, {-10, 10, 0.5f, 0, EQ},
            {-1, 4, 1, -1, MODE},                              // -1: leave the car's own mode alone
            {0, 1, 1, 1, STAGE}, {0, 1, 1, 1, STAGE}, {0, 1, 1, 1, STAGE}, {0, 1, 0.05f, 0.5f, STAGE}, {0, 1, 1, 1, STAGE},
            {0, 1, 1, 1, BASS}, {0, 1, 1, 1, BASS}, {0, 1, 1, 0, BASS}, {0, 1, 0.05f, 0.42f, BASS}, {0, 1, 0.05f, 0.33f, BASS},
    };

    static float clamp(int i, float v) { return Float.isNaN(v) ? T[i][3] : Math.max(T[i][0], Math.min(T[i][1], v)); }
    static int group(int i) { return (int) T[i][4]; }
    /** One step up or down, on the step's own grid (0.42 goes to 0.45, then 0.5). */
    static float step(int i, float v, int dir) {
        float s = T[i][2];
        double k = v / s;
        double n = dir > 0 ? Math.floor(k + 1e-3) + 1 : Math.ceil(k - 1e-3) - 1;
        return clamp(i, Math.round(n * s * 1000) / 1000f);
    }

    // ---------------------------------------------------------------- stock, by the car's own seat setting
    static final int SEAT_ALL = 0;
    /** The factory table's centre, front boost and rear boost amounts for whole car, front and rear. */
    private static final float[][] SEAT_AMT = {{0.5f, 0.42f, 0.33f}, {0.47f, 0.38f, 0.33f}, {0.5f, 0.24f, 0.48f}};

    static float[] stock(int seat) {
        float[] v = new float[N];
        for (int i = 0; i < N; i++) v[i] = T[i][3];
        int s = seat < 0 || seat > 2 ? 0 : seat;
        v[CENTRE] = SEAT_AMT[s][0]; v[BOOST_F_AMT] = SEAT_AMT[s][1]; v[BOOST_R_AMT] = SEAT_AMT[s][2];
        return v;
    }

    // ---------------------------------------------------------------- presets (the equaliser only)
    static final String[] PRESETS = {"My tone", "Warm", "Punch", "Voices", "Motorway", "Night"};
    private static final float[][] PRESET = {
            {80, 0.7f, 0, 800, 0.7f, 0, 8000, 0.7f, 0},
            {90, 0.8f, 3, 500, 0.7f, 1, 9000, 0.7f, -1.5f},
            {65, 1.0f, 5, 350, 1.0f, -2, 7000, 0.8f, 2},
            {110, 0.8f, -2, 1800, 0.8f, 3, 6000, 0.9f, 1},     // podcasts, talk radio
            {120, 0.6f, 4, 700, 0.7f, 0, 5000, 0.6f, 3},       // road noise covers the lows and the detail first
            {80, 0.7f, -5, 1200, 0.7f, 1, 8000, 0.7f, -2},     // little bass for a sleeping back seat
    };
    /**
     * The driver's own bass, mid and treble in dB: the car's tone steps are whole decibels (BassDetentGain in the factory
     * file). Nothing while DTS is on, the driver drops the tone then, or while it hasn't been read.
     */
    private static float ownTone(int band) {
        Integer dts = own[DTS], t = own[TONE_BASS + band];
        return dts == null || dts != 0 || t == null ? 0 : Math.max(-10, Math.min(10, t));
    }
    /**
     * A preset on top of the driver's own tone. Up to 1.29 it took the tone's place, so with a tone of 7/5/6 every preset
     * sounded thin (driver, 2026-12-26). Past +10 dB all three come down together: the preset keeps its shape.
     */
    static float[] preset(float[] from, int i) {
        float[] v = from.clone();
        System.arraycopy(PRESET[i], 0, v, 0, 9);
        float over = 0;
        for (int b = 0; b < 3; b++) { v[b * 3 + 2] += ownTone(b); over = Math.max(over, v[b * 3 + 2] - 10); }
        for (int b = 0; b < 3; b++) v[b * 3 + 2] = clamp(b * 3 + 2, v[b * 3 + 2] - over);
        return v;
    }

    // ---------------------------------------------------------------- kept settings
    static boolean on(SharedPreferences p) { return p.getBoolean(K_ON, false); }
    static int presetNo(SharedPreferences p) { return p.getInt(K_PRESET, 0); }   // -1: set by hand
    /** The kept tune. With a preset chosen its equaliser is worked out afresh, so it follows the car's tone. */
    static float[] tune(SharedPreferences p) {
        float[] v = parse(p.getString(K_TUNE, null));
        if (v == null) { Integer s = own[SEAT]; v = stock(s == null ? SEAT_ALL : s); }
        int n = presetNo(p);
        return n >= 0 && n < PRESET.length ? preset(v, n) : v;
    }
    /** What the amplifier should play now: the kept tune, at speed with the Motorway equaliser (SoundAuto). */
    static float[] playing(SharedPreferences p) { float[] v = tune(p); return SoundAuto.motorway ? preset(v, 4) : v; }
    static float[] slot(SharedPreferences p, int s) { return parse(p.getString(K_SLOT + s, null)); }
    static void save(SharedPreferences p, float[] v, int preset) { p.edit().putString(K_TUNE, text(v)).putInt(K_PRESET, preset).putBoolean(K_ON, true).apply(); }
    static void saveSlot(SharedPreferences p, int s, float[] v) { p.edit().putString(K_SLOT + s, text(v)).apply(); }

    static String text(float[] v) {
        StringBuilder b = new StringBuilder("1");
        for (float f : v) b.append(',').append(f);
        return b.toString();
    }
    /** Null when it isn't a tune; anything out of range is pulled back in. Up to 1.22 a tune had 12 more values (levels, delays): left out. */
    static float[] parse(String s) {
        if (s == null) return null;
        String[] a = s.split(",");
        if ((a.length != N + 1 && a.length != N + 13) || !"1".equals(a[0])) return null;
        float[] v = new float[N];
        try { for (int i = 0; i < N; i++) v[i] = clamp(i, Float.parseFloat(a[i + 1])); } catch (NumberFormatException e) { return null; }
        return v;
    }

    // ---------------------------------------------------------------- what goes to the amplifier
    static final class Cmd {
        final String name; final float[] f;
        Cmd(String name, float... f) { this.name = name; this.f = f; }
        @Override public String toString() { return name + java.util.Arrays.toString(f); }
    }
    /** The tuning commands for the groups asked for. Names as the car's library has them. */
    static List<Cmd> commands(float[] v, int groups) {
        List<Cmd> l = new ArrayList<Cmd>();
        if ((groups & MODE) != 0 && v[LISTEN] >= 0) l.add(new Cmd("DTS_LISTEN_MODE", v[LISTEN]));
        if ((groups & STAGE) != 0) {
            l.add(new Cmd("ENABLE_DTS_FOCUS_POS", 0, v[FOCUS_F]));
            l.add(new Cmd("ENABLE_DTS_FOCUS_POS", 1, v[FOCUS_R]));
            l.add(new Cmd("ENABLE_DTS_FOCUS_POS", 2, v[FOCUS_C]));
            l.add(new Cmd("DTS_FOCUS_GAIN", 2, v[CENTRE]));
            l.add(new Cmd("ENABLE_DTS_PHANTOM_SPEAKER", v[PHANTOM]));
        }
        if ((groups & BASS) != 0) {
            l.add(new Cmd("DTS_TRUE_BASS_GAIN", 0, v[BOOST_F_AMT]));
            l.add(new Cmd("DTS_TRUE_BASS_GAIN", 1, v[BOOST_R_AMT]));
            l.add(new Cmd("ENABLE_DTS_TRUE_BASS_POS", 0, v[BOOST_F]));
            l.add(new Cmd("ENABLE_DTS_TRUE_BASS_POS", 1, v[BOOST_R]));
            l.add(new Cmd("ENABLE_DTS_TRUE_BASS_POS", 2, v[BOOST_S]));
        }
        if ((groups & EQ) != 0) for (int b = 0; b < 3; b++) l.add(new Cmd("AUDIO_EQ_PARAMS", b, v[b * 3], v[b * 3 + 1], v[b * 3 + 2]));
        return l;
    }

    /** What only does something while DTS is on (the driver switches those parts past the sound otherwise). */
    static final int DTS_ONLY = MODE | STAGE | BASS;
    /**
     * What the amplifier holds when H6 Dash has sent nothing: the factory table. The equaliser's NaN: its factory
     * frequencies are unknown, so it differs from every tune.
     */
    static float[] factory(int seat, boolean dts) {
        float[] v = stock(dts ? seat : SEAT_ALL);
        for (int i = 0; i < 9; i++) v[i] = Float.NaN;
        return v;
    }
    /**
     * Only the commands that change something from one state to the other. Sending all of it each time made the volume
     * climb after every change (driver, 2026-12-23), then because of the levelling values, which are gone now.
     */
    static List<Cmd> changes(float[] from, float[] to, boolean dts) {
        int groups = dts ? ALL : ALL & ~DTS_ONLY;
        java.util.Set<String> held = new java.util.HashSet<String>();
        for (Cmd k : commands(from, groups)) held.add(k.toString());
        List<Cmd> l = new ArrayList<Cmd>();
        for (Cmd k : commands(to, groups)) if (!held.contains(k.toString())) l.add(k);
        return l;
    }

    private static boolean in(float v, float lo, float hi) { return v >= lo && v <= hi; }   // false for NaN
    private static boolean sw(float v) { return v == 0 || v == 1; }
    /** The allow-list: these commands, with these values, and no others (the ranges of the factory's own sound screen; EQ gain as the car's tone control). */
    static boolean allowed(String n, float[] f) {
        if (f == null) return false;
        if (f.length == 1) {
            if ("DTS_LISTEN_MODE".equals(n)) return in(f[0], 0, 4) && f[0] == (int) f[0];
            return "ENABLE_DTS_PHANTOM_SPEAKER".equals(n) && sw(f[0]);
        }
        if (f.length == 2 && (f[0] == 0 || f[0] == 1 || f[0] == 2)) {
            if ("ENABLE_DTS_FOCUS_POS".equals(n) || "ENABLE_DTS_TRUE_BASS_POS".equals(n)) return sw(f[1]);
            return ("DTS_FOCUS_GAIN".equals(n) || "DTS_TRUE_BASS_GAIN".equals(n)) && in(f[1], 0, 1);
        }
        if (f.length == 4 && "AUDIO_EQ_PARAMS".equals(n)) {
            boolean hz = f[0] == 0 ? in(f[1], 20, 300) : f[0] == 1 ? in(f[1], 200, 2000) : f[0] == 2 && in(f[1], 1000, 20000);
            return hz && in(f[2], 0.1f, 10) && in(f[3], -10, 10);
        }
        return false;
    }

    // ---------------------------------------------------------------- the car's own sound settings (it keeps and reports these)
    static final int BALANCE = 0, FADE = 1, SPEED_VOL = 2, SEAT = 3, DTS = 4, TONE_BASS = 5, TONE_MID = 6, TONE_TREBLE = 7, OWN = 8;
    /** What H6 Dash may set of these. The seat, bass, mid and treble are only read. */
    static boolean allowedOwn(int which, int v) {
        switch (which) {
            case BALANCE: case FADE: return v >= -10 && v <= 10;
            case SPEED_VOL: return v >= 0 && v <= 3;
            case DTS: return v == 0 || v == 1;
            default: return false;
        }
    }
    /** As last read from the car, null: not read. Kept up to date while the Sound page shows, and after each change. */
    static final Integer[] own = new Integer[OWN];
    static volatile boolean pageShown;
    static void readOwn(AptivBridge a) { for (int i = 0; i < OWN; i++) own[i] = a.sound(i); }

    // ---------------------------------------------------------------- the curve, for the picture
    /** What the three bands do together at a frequency, in dB (bell filters). */
    static double curve(float[] v, double hz) {
        double db = 0;
        for (int b = 0; b < 3; b++) {
            double g = v[b * 3 + 2];
            if (g == 0) continue;
            double w = hz / v[b * 3], q = v[b * 3 + 1], A = Math.pow(10, g / 40), k = (1 - w * w) * (1 - w * w);
            db += 10 * Math.log10((k + Math.pow(A * w / q, 2)) / (k + Math.pow(w / (A * q), 2)));
        }
        return db;
    }

    // ---------------------------------------------------------------- putting it back
    static final long AGAIN_MS = 8000, START_MS = 2000, ROUTE_MS = 1500;
    private static int passes;
    private static long due;
    private static boolean started, wasRunning, watching;

    static synchronized void again(int times, long inMs) { passes = Math.max(passes, times); due = android.os.SystemClock.elapsedRealtime() + inMs; }
    static synchronized void forget() { passes = 0; started = wasRunning = false; }   // tests

    /**
     * From the car loop: the tune goes out when H6 Dash first reaches the amplifier, each time the car starts (the
     * sound driver loads the factory table then, so once more 8 s later), and when a sound source comes or goes.
     */
    static void tick(Car c) {
        AptivBridge a = c.aptiv;
        if (c.demo || a == null) return;
        SoundAuto.tick(c);
        if (pageShown && a.soundReady()) readOwn(a);
        boolean run = Auto.running(c), send = false;
        if (!on(c.prefs)) {   // switched on later, the page sends it; nothing to put back
            synchronized (CarSound.class) { started = true; wasRunning = run; passes = 0; }
            return;
        }
        watch(c.context());
        synchronized (CarSound.class) {
            if (run && !wasRunning) { passes = 2; due = android.os.SystemClock.elapsedRealtime() + (started ? START_MS : 0); }
            wasRunning = run;
            if (!started) { started = true; passes = 2; due = 0; }
            if (passes > 0 && android.os.SystemClock.elapsedRealtime() >= due && a.soundReady()) {
                passes--; due = android.os.SystemClock.elapsedRealtime() + AGAIN_MS; send = true;
            }
        }
        if (send) c.controls.autoSound();
    }

    private static void watch(android.content.Context ctx) {
        if (watching) return;
        watching = true;
        try {
            android.media.AudioManager m = (android.media.AudioManager) ctx.getSystemService(android.content.Context.AUDIO_SERVICE);
            m.registerAudioDeviceCallback(new android.media.AudioDeviceCallback() {
                private boolean first = true;   // Android starts by listing what's there already
                @Override public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] d) { if (first) first = false; else again(1, ROUTE_MS); }
                @Override public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] d) { again(1, ROUTE_MS); }
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (Throwable t) { L.w("car sound: " + t); }
    }

    // ---------------------------------------------------------------- words
    static String show(int i, float v) {
        switch (i) {
            case BASS_HZ: case MID_HZ: case TREB_HZ: return v >= 1000 ? trim(v / 1000, 2) + " kHz" : Math.round(v) + " Hz";
            case BASS_Q: case MID_Q: case TREB_Q: return String.format(Locale.US, "%.1f", v);
            case BASS_DB: case MID_DB: case TREB_DB: return (v > 0 ? "+" : "") + trim(v, 1) + " dB";
            case CENTRE: case BOOST_F_AMT: case BOOST_R_AMT: return Math.round(v * 100) + "%";
            default: return String.valueOf(Math.round(v));
        }
    }
    private static String trim(float v, int places) {
        String s = String.format(Locale.US, "%." + places + "f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s.equals("-0") ? "0" : s;
    }
}
