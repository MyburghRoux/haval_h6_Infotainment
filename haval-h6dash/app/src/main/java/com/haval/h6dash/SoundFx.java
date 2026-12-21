package com.haval.h6dash;

import android.content.SharedPreferences;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.util.Log;

/**
 * Sound (driver, 2026-12-19: "1 yes, 3 yes (toggleable)"). Android's own sound effects on the head unit's
 * output mix, so they work on everything played through Android: CarPlay, Bluetooth music, USB. Nothing
 * on the head unit is changed: the effects live in H6 Dash and go away when switched off.
 *  - Equaliser: the head unit's 5-band equaliser (libbundlewrapper), presets or by hand, ±12 dB.
 *  - Loudness: raises quiet songs and podcasts and holds the peaks back (LoudnessEnhancer), three strengths.
 */
final class SoundFx {
    static final String K_EQ_ON = "snd.eq", K_BANDS = "snd.bands", K_PRESET = "snd.preset", K_LOUD = "snd.loud", K_LOUD_LVL = "snd.loudLvl";
    static final int BANDS = 5, STEP_MB = 100, MAX_MB = 1200;
    /** Presets in dB for the five bands (about 60 Hz, 230 Hz, 910 Hz, 3.6 kHz, 14 kHz). */
    static final String[] PRESETS = {"Flat", "Bass", "Vocal", "Bright", "Road"};
    static final int[][] PRESET_DB = {
            {0, 0, 0, 0, 0},
            {6, 3, 0, 0, 1},
            {-2, 0, 3, 3, 1},
            {0, 0, 0, 3, 5},
            {4, 1, -1, 2, 4},   // a gentle smile: road noise hides the lows and highs first
    };
    static final String[] LOUD_NAMES = {"Low", "Medium", "High"};
    static final int[] LOUD_MB = {300, 600, 900};

    private static Equalizer eq;
    private static LoudnessEnhancer loud;
    /** For the Sound page: what happened last ("" when fine). */
    static volatile String problem = "";
    static volatile int bandCount = BANDS;
    static volatile int[] centreHz = {60, 230, 910, 3600, 14000};

    static boolean eqOn(SharedPreferences p) { return p.getBoolean(K_EQ_ON, false); }
    static boolean loudOn(SharedPreferences p) { return p.getBoolean(K_LOUD, false); }
    static int loudLevel(SharedPreferences p) { return Math.max(0, Math.min(2, p.getInt(K_LOUD_LVL, 1))); }
    static int preset(SharedPreferences p) { return p.getInt(K_PRESET, 0); }   // -1: set by hand

    static int[] bands(SharedPreferences p) {
        int[] b = new int[BANDS];
        String s = p.getString(K_BANDS, null);
        if (s != null) {
            String[] parts = s.split(",");
            for (int i = 0; i < BANDS && i < parts.length; i++) try { b[i] = clampMb(Integer.parseInt(parts[i].trim())); } catch (NumberFormatException ignore) {}
        }
        return b;
    }
    static void saveBands(SharedPreferences p, int[] b, int preset) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length; i++) { if (i > 0) sb.append(','); sb.append(clampMb(b[i])); }
        p.edit().putString(K_BANDS, sb.toString()).putInt(K_PRESET, preset).apply();
    }
    static int clampMb(int mb) { return Math.max(-MAX_MB, Math.min(MAX_MB, mb)); }

    static void usePreset(SharedPreferences p, int i) {
        int[] b = new int[BANDS];
        for (int k = 0; k < BANDS; k++) b[k] = PRESET_DB[i][k] * 100;
        saveBands(p, b, i);
    }
    static void nudge(SharedPreferences p, int band, int dir) {
        int[] b = bands(p);
        b[band] = clampMb(b[band] + dir * STEP_MB);
        saveBands(p, b, -1);
    }

    /**
     * The curve as sent: the same shape, lowered so the highest band sits at 0 dB (driver, 2026-12-21: "when
     * it's on, audio volume fluctuates"). Boosts drove the output mix past full scale and the head unit's
     * effect pulled the level back and forth; cutting instead never clips. Turn the volume up a notch.
     */
    static int[] headroom(int[] b) {
        int max = 0;
        for (int v : b) max = Math.max(max, v);
        int[] out = new int[b.length];
        for (int i = 0; i < b.length; i++) out[i] = clampMb(b[i] - max);
        return out;
    }

    /** Put the saved settings on the output (from the screen, the background service, and after each change). */
    static synchronized void apply(SharedPreferences p) {
        try {
            if (eqOn(p)) {
                if (eq == null) {
                    eq = new Equalizer(1000, 0);   // session 0: the output mix
                    bandCount = Math.min(BANDS, eq.getNumberOfBands());
                    int[] hz = new int[bandCount];
                    for (short i = 0; i < bandCount; i++) hz[i] = eq.getCenterFreq(i) / 1000;
                    centreHz = hz;
                    L.i("sound: equaliser on, " + bandCount + " bands");
                    // Another app taking the output-mix equaliser and handing it back: put ours on again.
                    final SharedPreferences pp = p;
                    eq.setControlStatusListener(new android.media.audiofx.AudioEffect.OnControlStatusChangeListener() {
                        public void onControlStatusChange(android.media.audiofx.AudioEffect e, boolean control) {
                            L.i("sound: equaliser control " + (control ? "back" : "taken by another app"));
                            if (control) apply(pp);
                        }
                    });
                }
                short[] range = eq.getBandLevelRange();
                int[] lv = headroom(bands(p));
                for (short i = 0; i < bandCount; i++) eq.setBandLevel(i, (short) Math.max(range[0], Math.min(range[1], lv[i])));
                eq.setEnabled(true);
            } else if (eq != null) {
                eq.setEnabled(false); eq.release(); eq = null;
                L.i("sound: equaliser off");
            }
            if (loudOn(p)) {
                if (loud == null) { loud = new LoudnessEnhancer(0); L.i("sound: loudness on"); }
                loud.setTargetGain(LOUD_MB[loudLevel(p)]);
                loud.setEnabled(true);
            } else if (loud != null) {
                loud.setEnabled(false); loud.release(); loud = null;
                L.i("sound: loudness off");
            }
            problem = "";
        } catch (Throwable t) {
            problem = "The head unit refused: " + t.getClass().getSimpleName() + (t.getMessage() == null ? "" : " (" + t.getMessage() + ")");
            L.w("sound: " + t);
            if (eq != null) { try { eq.release(); } catch (Throwable ignore) {} eq = null; }
            if (loud != null) { try { loud.release(); } catch (Throwable ignore) {} loud = null; }
        }
    }
}
