package com.haval.h6dash;

import android.content.Context;
import android.os.Handler;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Bridge to the APTIV vendor API (aptiv.support.car.*), the same objects the car's own
 * com.gwmv3.vehicle app builds. Reads are open; the three write calls at the bottom are
 * package-private and only Controls calls them, through its allow-list (FINDINGS 2b/2c).
 */
final class AptivBridge {

    private final Context ctx;
    private volatile Object setting, hvac;
    private Method mGetVal, mGetState, mHvacVal, mHvacState, mGear, mGetArr;
    private volatile String status = "vendor API not started";
    /** Set-temperature step index -> °C, built from the vendor's own converter when it has one. */
    private volatile double[] tempByIdx;

    AptivBridge(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    boolean ready() { return setting != null; }
    boolean hvacReady() { return hvac != null; }
    String status() { return status; }

    /** Blocking (up to ~5 s); call off the UI thread. */
    String connect() {
        try {
            Class<?> androidClientCls = Class.forName("aptiv.support.car.AndroidCarClient");
            Class<?> aptivClientCls = Class.forName("aptiv.support.car.AptivCarClient");
            final Class<?> settingCls = Class.forName("aptiv.support.car.AptivCarSettingFunction");
            Class<?> hvacCls = null;
            try { hvacCls = Class.forName("aptiv.support.car.AptivCarHvacFunction"); } catch (Throwable ignore) {}

            final Object androidClient = androidClientCls.getConstructor(Context.class, Handler.class).newInstance(ctx, null);
            final Object aptivClient = aptivClientCls.getConstructor(Context.class, Handler.class).newInstance(ctx, null);
            androidC = androidClient; aptivC = aptivClient;

            Constructor<?> sc = settingCls.getConstructor(androidClientCls, aptivClientCls);
            Throwable last = null;
            Object s = null;
            for (int attempt = 0; attempt < 12 && s == null; attempt++) {
                try { Thread.sleep(400); } catch (InterruptedException ignore) {}
                try {
                    Object o = sc.newInstance(androidClient, aptivClient);
                    settingCls.getMethod("initFunction").invoke(o);
                    s = o;
                } catch (Throwable t) { last = t; }
            }
            if (s == null) return status = "vendor API not ready" + (last != null ? ": " + CarBridge.why(last) : "");
            mGetVal = settingCls.getMethod("getVehicleFunctionValue", int.class);
            mGetState = settingCls.getMethod("getVehicleFunctionState", int.class);
            // Gear as the stock GWM launcher reads it (0 P, 1 R, 2 N, 3 D, 4 M); absent on some firmware.
            try { mGear = settingCls.getMethod("getVehicleGear"); } catch (Throwable ignore) { mGear = null; }
            // Array values (the car's energy statistics use 306-309, 312).
            try { mGetArr = settingCls.getMethod("getVehicleFunctionValueArray", int.class); } catch (Throwable ignore) { mGetArr = null; }
            setting = s;

            if (hvacCls != null) {
                final Class<?> hc = hvacCls;
                final Constructor<?> hcons = hc.getConstructor(androidClientCls, aptivClientCls);
                // HVAC init can block until the first CAN frame: background it.
                Thread th = new Thread(new Runnable() { public void run() {
                    try {
                        Object h = hcons.newInstance(androidClient, aptivClient);
                        hc.getMethod("initFunction").invoke(h);
                        mHvacVal = hc.getMethod("getHvacFunctionValue", int.class);
                        mHvacState = hc.getMethod("getHvacFunctionState", int.class);
                        hvac = h;
                        tempByIdx = buildTempTable(hc, h);
                    } catch (Throwable ignore) { }
                }}, "aptiv-hvac-init");
                th.setDaemon(true);
                th.start();
            }
            return status = "vendor API ready";
        } catch (ClassNotFoundException e) {
            return status = "vendor API not on this device";
        } catch (Throwable t) {
            return status = "vendor API failed: " + CarBridge.why(t);
        }
    }

    // ---- media volume: aptiv.support.car.AptivCarAudio, the class the car's own volume bar (systemui
    // VolumePresenter) uses, group VG_MEDIA (car-audio group 0, 0..39; the knob's volume).
    private volatile Object androidC, aptivC, audio, vgMedia;
    private Method mGetVol, mSetVol, mMaxVol;
    private long audioTriedAt;

    private synchronized boolean audioReady() {
        if (audio != null) return true;
        if (androidC == null || aptivC == null) return false;
        long now = System.currentTimeMillis();
        if (now - audioTriedAt < 30000) return false;   // a failed try isn't repeated every tick
        audioTriedAt = now;
        try {
            Class<?> ac = Class.forName("aptiv.support.car.AptivCarAudio");
            Class<?> vg = Class.forName("aptiv.support.car.AptivCarAudio$VolumeGroup");
            // This unit's library takes the connections themselves (android.car.Car first), not the client
            // wrappers the system UI's copy takes: pull whatever each parameter wants out of the wrappers.
            Object o = null;
            for (Constructor<?> k : ac.getConstructors()) {
                Class<?>[] pt = k.getParameterTypes();
                if (pt.length != 2) continue;
                Object a0 = adapt(pt[0]), a1 = adapt(pt[1]);
                if (a0 == null || a1 == null) continue;
                o = k.newInstance(a0, a1);
                break;
            }
            if (o == null) { L.w("volume: no matching AptivCarAudio constructor"); return false; }
            vgMedia = vg.getField("VG_MEDIA").get(null);
            mGetVol = ac.getMethod("getGroupVolume", vg);
            mSetVol = ac.getMethod("setGroupVolume", vg, int.class);
            mMaxVol = ac.getMethod("getGroupMaxVolume", vg);
            audio = o;
            return true;
        } catch (Throwable t) { L.w("volume: " + CarBridge.why(t)); return false; }
    }

    /** An object of the wanted type: one of the two clients, or what one of their getters returns. */
    private Object adapt(Class<?> want) {
        for (Object c : new Object[]{androidC, aptivC}) {
            if (c == null) continue;
            if (want.isInstance(c)) return c;
            for (Method m : c.getClass().getMethods()) {
                if (m.getParameterTypes().length != 0 || !want.isAssignableFrom(m.getReturnType())) continue;
                try { Object r = m.invoke(c); if (r != null) return r; } catch (Throwable ignore) {}
            }
        }
        return null;
    }

    /** Media volume, or null. */
    Integer mediaVolume() {
        if (!audioReady()) return null;
        try { int v = (Integer) mGetVol.invoke(audio, vgMedia); return v < 0 ? null : v; } catch (Throwable t) { return null; }
    }
    int mediaVolumeMax() {
        if (!audioReady()) return -1;
        try { return (Integer) mMaxVol.invoke(audio, vgMedia); } catch (Throwable t) { return -1; }
    }
    /** Null when sent, else why not. Only through Controls.volume. */
    String setMediaVolume(int v) {
        if (!audioReady()) return "volume control not available";
        try { mSetVol.invoke(audio, vgMedia, v); return null; } catch (Throwable t) { return CarBridge.why(t); }
    }

    // ---- the amplifier's sound (2026-12-23, CarSound): the same class's tuning commands, speaker delays and the
    // car's own sound settings. The library's "get" for a tuning command only repeats what this app sent, so those
    // aren't read; the delays come back from the sound driver and the car's settings from the car service.
    boolean soundReady() { return audioReady(); }

    /** The nth constant of one of the library's lists, or null. */
    private Object nth(String list, int i) throws ClassNotFoundException {
        Object[] all = Class.forName("aptiv.support.car.AptivCarAudio$" + list).getEnumConstants();
        return all != null && i >= 0 && i < all.length ? all[i] : null;
    }

    /** Null when sent, else why not. Only through Controls, which checks CarSound.allowed first. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    String sendTuning(String name, float[] f) {
        if (!audioReady()) return "the car's sound service isn't available";
        try {
            Class cmds = Class.forName("aptiv.support.car.AptivCarAudio$TuningCommands");
            float[] v = java.util.Arrays.copyOf(f, 8);
            Class<?> F = float.class;
            audio.getClass().getMethod("setTuningCommand", cmds, int.class, F, F, F, F, F, F, F, F)
                    .invoke(audio, Enum.valueOf(cmds, "TUNING_CMD_" + name), f.length, v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7]);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }
    /** Speaker 0 front left, 1 front right, 2 rear left, 3 rear right, 4 centre, 5 subwoofer. Null when sent. */
    String sendDelay(int speaker, float ms) {
        if (!audioReady()) return "the car's sound service isn't available";
        try {
            Object sp = nth("SpeakerPosition", speaker);
            audio.getClass().getMethod("setSpeakerDelay", sp.getClass(), float.class).invoke(audio, sp, ms);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }
    /** What the sound driver holds for a speaker, or null. */
    Float delay(int speaker) {
        if (!audioReady()) return null;
        try {
            Object sp = nth("SpeakerPosition", speaker);
            return (Float) audio.getClass().getMethod("getSpeakerDelay", sp.getClass()).invoke(audio, sp);
        } catch (Throwable t) { return null; }
    }
    /** One of the car's own sound settings (CarSound.BALANCE ...), or null. */
    Integer sound(int which) {
        if (!audioReady()) return null;
        try {
            Class<?> k = audio.getClass();
            switch (which) {
                case CarSound.BALANCE: return (Integer) k.getMethod("getAudioBalance").invoke(audio);
                case CarSound.FADE: return (Integer) k.getMethod("getAudioFade").invoke(audio);
                case CarSound.SPEED_VOL: return ((Enum<?>) k.getMethod("getSpeedCompensationLevel").invoke(audio)).ordinal();
                case CarSound.SEAT: return ((Enum<?>) k.getMethod("getAudioBestPosition").invoke(audio)).ordinal();
                case CarSound.DTS: return (Boolean) k.getMethod("isDTSForInternalAMPEnabled").invoke(audio) ? 1 : 0;
                default: {
                    Object t = nth("AudioEQType", which - CarSound.TONE_BASS);
                    return (Integer) k.getMethod("getAudioEQIndex", t.getClass()).invoke(audio, t);
                }
            }
        } catch (Throwable t) { return null; }
    }
    /** Null when sent, else why not. Only through Controls, which checks CarSound.allowedOwn first. */
    String sendSound(int which, int v) {
        if (!audioReady()) return "the car's sound service isn't available";
        try {
            Class<?> k = audio.getClass();
            switch (which) {
                case CarSound.BALANCE: k.getMethod("setAudioBalance", int.class).invoke(audio, v); break;
                case CarSound.FADE: k.getMethod("setAudioFade", int.class).invoke(audio, v); break;
                case CarSound.SPEED_VOL: { Object e = nth("SpeedCompensation", v); k.getMethod("setSpeedCompensationLevel", e.getClass()).invoke(audio, e); break; }
                case CarSound.DTS: k.getMethod("enableDTSForInternalAMP", boolean.class).invoke(audio, v == 1); break;
                case CarSound.TONE_BASS: case CarSound.TONE_MID: case CarSound.TONE_TREBLE:   // only Controls.soundStock, with the car's own value
                    { Object t = nth("AudioEQType", which - CarSound.TONE_BASS); k.getMethod("setAudioEQ", t.getClass(), int.class).invoke(audio, t, v); break; }
                default: return "not one H6 Dash sets";   // see CarSound.allowedOwn
            }
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    final Backoff backoff = new Backoff();
    static final long SLOW_MS = 800;

    /** The value, or null. -128 is the vendor's own "not valid" (it logs a failure for it). */
    Integer value(int fn) {
        if (setting == null) return null;
        long k = Backoff.key(fn, 0), now = System.currentTimeMillis();
        if (backoff.skip(k, now)) return null;
        Integer v = call(mGetVal, setting, fn);
        long took = System.currentTimeMillis() - now;
        // A slow answer (the car service took seconds, 2026-12-19: speed and rpm froze behind it) counts
        // as a miss too, so that one reading is left alone for a while instead of holding up the rest.
        if (took > SLOW_MS) { backoff.pause(k, now); L.w("aptiv: function " + fn + " took " + took + " ms, skipping it for a while"); return v == null || v == -128 ? null : v; }
        if (v == null) return null;              // the call broke, or no such method: no verdict
        if (v == -128) backoff.miss(k, now); else backoff.hit(k);
        return v;
    }
    /** An array-valued vendor function, or null. Read-only. */
    int[] valueArray(int fn) {
        Method m = mGetArr; Object s = setting;
        if (m == null || s == null) return null;
        try { Object v = m.invoke(s, fn); return v instanceof int[] ? (int[]) v : null; } catch (Throwable t) { return null; }
    }

    Integer state(int fn) { return call(mGetState, setting, fn); }
    Integer hvacValue(int fn) { return call(mHvacVal, hvac, fn); }

    // State word (packed & 0xF0): 0x40 NORMAL, 0x10 NOT_ACCESSIBLE, 0x00 NOT_EXIST, 0x30 INITIALIZE,
    // 0xF0 INVALID. Another H6 on this platform reads 0 with NOT_EXIST for diffs it doesn't have, and 0
    // with NOT_ACCESSIBLE for axle torque, so a bare 0 there is not a real reading.
    static final int ST_NORMAL = 0x40;
    private volatile boolean stateWorks;
    private final int[] stCache = new int[1024];
    private final long[] stAt = new long[1024];

    /**
     * The value, or null when the car says it isn't valid. The state word is only trusted once the car
     * has reported NORMAL for something, so firmware that leaves it at 0 or 1 everywhere still shows values.
     */
    Integer live(int fn) {
        Integer v = value(fn);
        if (v == null) return null;
        Integer st = cachedState(fn);
        if (st == null) return v;
        boolean normal = (st & 0xF0) == ST_NORMAL;
        if (normal) stateWorks = true;
        return !stateWorks || normal ? v : null;
    }

    boolean stateWorks() { return stateWorks; }

    /** Why a value isn't trusted, in words, or null when it is (or the car doesn't use state words). */
    String stateNote(int fn) {
        if (!stateWorks) return null;
        Integer st = cachedState(fn);
        if (st == null) return null;
        switch (st & 0xF0) {
            case ST_NORMAL: return null;
            case 0x00: return "not on this car";
            case 0x10: return "not available now";
            case 0x30: return "starting up";
            default: return "invalid";
        }
    }

    private Integer cachedState(int fn) {
        if (fn < 0 || fn >= stCache.length) return state(fn);
        long now = android.os.SystemClock.uptimeMillis();
        synchronized (stCache) {
            if (stAt[fn] != 0 && now - stAt[fn] < 1000) return stCache[fn] == Integer.MIN_VALUE ? null : stCache[fn];
        }
        Integer st = state(fn);
        synchronized (stCache) { stCache[fn] = st == null ? Integer.MIN_VALUE : st; stAt[fn] = now; }
        return st;
    }

    /** 0 P, 1 R, 2 N, 3 D, 4 M, or null when the firmware has no such call or gives something else. */
    Integer gear() {
        Method m = mGear; Object t = setting;
        if (m == null || t == null) return null;
        try {
            Object v = m.invoke(t);
            int g = v instanceof Number ? ((Number) v).intValue() : -1;
            return g >= 0 && g <= 4 ? g : null;
        } catch (Throwable e) { return null; }
    }
    Integer hvacState(int fn) { return call(mHvacState, hvac, fn); }

    /** °C for a set-temperature step index, from the vendor's converter; NaN when unknown. */
    double tempForIndex(Integer idx) {
        double[] t = tempByIdx;
        if (t == null || idx == null || idx < 0 || idx >= t.length) return Double.NaN;
        return t[idx];
    }

    boolean hasTempTable() { return tempByIdx != null; }

    /**
     * The step index setHvacFunctionValue(38 / 39) takes for a temperature in tenths: from the vendor's
     * converter table when there is one, else (°C - 16) x 2 (18.0 °C = step 4, as FINDINGS saw).
     * Sending tenths (205) did nothing on the car: "did not confirm" every time (2026-12-17).
     */
    int tempIndex(int tenths) {
        double c = tenths / 10.0;
        double[] t = tempByIdx;
        if (t != null) for (int i = 0; i < t.length; i++) if (!Double.isNaN(t[i]) && Math.abs(t[i] - c) < 0.01) return i;
        return (int) Math.round((c - 16.0) * 2);
    }

    /**
     * Asks AptivCarHvacFunction.toTemperatureValue(°C, unit) (a pure converter, it sends
     * nothing to the car) for every half degree from 15 to 33 and inverts the answers.
     * Kept only if it agrees with what FINDINGS saw on this car (18.0 °C = step 4) and
     * the steps rise with the temperature; otherwise the 16 + 0.5 x step formula stays.
     */
    static double[] buildTempTable(Class<?> hc, Object inst) {
        Method conv;
        try { conv = hc.getMethod("toTemperatureValue", float.class, int.class); }
        catch (Throwable t) { return null; }
        Object target = Modifier.isStatic(conv.getModifiers()) ? null : inst;
        for (int unit = 0; unit <= 1; unit++) {
            double[] table = invert(conv, target, unit);
            if (table != null) return table;
        }
        return null;
    }

    private static double[] invert(Method conv, Object target, int unit) {
        double[] t = new double[80];
        java.util.Arrays.fill(t, Double.NaN);
        int last = Integer.MIN_VALUE, distinct = 0, first = -1;
        Integer at18 = null;
        for (int h = 30; h <= 66; h++) {          // half degrees, 15.0 .. 33.0 °C
            float c = h / 2f;
            Integer i;
            try {
                Object v = conv.invoke(target, c, unit);
                i = v instanceof Number ? ((Number) v).intValue() : null;
            } catch (Throwable e) { return null; }
            if (i == null || i < 0 || i >= t.length) continue;
            if (i < last) return null;                  // must not fall as °C rises
            if (h == 36) at18 = i;
            if (Double.isNaN(t[i])) { t[i] = c; distinct++; }
            else if (i == first) t[i] = c;              // bottom step: the warmest °C that still lands on it
            if (first < 0) first = i;
            last = i;
        }
        return distinct >= 10 && at18 != null && at18 == 4 ? t : null;
    }

    // ------------------------------------------------------------------ writes (Controls only)
    private volatile Method mHvacAction, mHvacSet, mSettingSet;

    /** setHvacFunctionAction(action, onoff 1/0). Null when sent, else why not. */
    String sendHvacAction(int action, int onoff) {
        Object h = hvac;
        if (h == null) return "climate API not ready";
        try {
            Method m = mHvacAction;
            if (m == null) m = mHvacAction = h.getClass().getMethod("setHvacFunctionAction", int.class, int.class);
            m.invoke(h, action, onoff);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** setHvacFunctionValue(fn, value). Null when sent, else why not. */
    String sendHvacValue(int fn, int value) {
        Object h = hvac;
        if (h == null) return "climate API not ready";
        try {
            Method m = mHvacSet;
            if (m == null) m = mHvacSet = h.getClass().getMethod("setHvacFunctionValue", int.class, int.class);
            m.invoke(h, fn, value);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** setVehicleFunctionValue(fn, value). Null when sent, else why not. */
    String sendSetting(int fn, int value) {
        Object s = setting;
        if (s == null) return "vendor API not ready";
        try {
            Method m = mSettingSet;
            if (m == null) m = mSettingSet = s.getClass().getMethod("setVehicleFunctionValue", int.class, int.class);
            m.invoke(s, fn, value);
            backoff.hit(Backoff.key(fn, 0));
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    // If the vendor service dies, every call starts failing. Once nothing has worked for 15 s
    // (after something did), the car loop drops these objects and connects again.
    private volatile long lastOk, lastFail;

    boolean lost() { long ok = lastOk; return ok != 0 && lastFail - ok > 15000; }

    void drop() {
        setting = null; hvac = null; lastOk = 0; lastFail = 0;
        backoff.clear();
        status = "vendor API stopped answering, reconnecting";
    }

    private Integer call(Method m, Object target, int fn) {
        if (m == null || target == null) return null;
        try {
            Object v = m.invoke(target, fn);
            lastOk = android.os.SystemClock.uptimeMillis();
            if (v instanceof Integer) return (Integer) v;
            if (v instanceof Number) return ((Number) v).intValue();
            if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
            return null;
        } catch (Throwable t) { lastFail = android.os.SystemClock.uptimeMillis(); return null; }
    }
}
