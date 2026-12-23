package com.haval.h6dash;

import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Everything H6 Dash sends to the car goes through here, and only what is on this list:
 * the climate calls the car's own app makes (FINDINGS 2b), seat/wheel heat (2c), drive and
 * Expert Mode settings, the theme, and (2026-12-17) windows, roof, comfort switches and the
 * phone projection switches.
 * Off until the driver turns it on (kept across restarts). Each send is logged, then read
 * back for up to 4 seconds, so a test drive shows which calls the car really takes.
 */
final class Controls {
    // Climate toggles: the vendor climate action call (id, 1/0); the same id reads the state back.
    static final int[] ACTIONS = { Car.H_POWER, Car.H_AC, Car.H_AUTO, Car.H_RECIRC, Car.H_DUAL, Car.H_FRONT_DEF, Car.H_REAR_DEF };
    // Climate levels: the vendor climate value call (id, value), with the allowed range.
    // Temperatures go in tenths of a degree, 16.0 to 32.0 °C in half degrees, as the car's own
    // climate screen sends them. The fan and temperatures go to the direct functions (80-82) first; the
    // fan's up/down buttons and 38/39 are the fallback.
    static final int AIRFLOW_MAX = 3 /* the car's library drops 4 (screen only): that's the front defroster */, FAN_MAX = 7, TEMP_MIN = 160, TEMP_MAX = 320;
    /** What the car's climate widget sends to 38 / 39 when the finger lifts: "apply" (not a temperature). */
    static final int TEMP_RELEASE = -10;
    static final long PRESS_MS = 150, BETWEEN_MS = 500;
    // Seat and wheel heat: the vendor function value call (id, level).
    static final int[] SEAT_FNS = { Car.F_SEAT_HEAT_D, Car.F_SEAT_HEAT_P, Car.F_SEAT_VENT_D, Car.F_SEAT_VENT_P };

    private final Car car;
    private final ExecutorService ex = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "h6dash-controls"); t.setDaemon(true); return t; }
    });
    /**
     * Windows, sunroof and sunshade go out on their own thread (2026-12-22): they take up to 15 s to read back, and
     * behind each other or behind the climate a Close waited that long. A newer one ends the wait for the last.
     */
    private final ExecutorService bodyEx = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "h6dash-body"); t.setDaemon(true); return t; }
    });
    private final java.util.concurrent.atomic.AtomicInteger bodyWaiting = new java.util.concurrent.atomic.AtomicInteger();
    /** The last result of a close-all when leaving, kept apart from the climate's results (Auto's note reads it). */
    volatile String lastClose = "";
    volatile long lastCloseAt;
    /** Last result, for the Climate tab: text, when, and whether the car confirmed it. */
    volatile String last = "";
    volatile long lastAt;
    volatile int lastOk;   // 1 confirmed, 0 sent but not confirmed (yet), -1 not sent
    volatile int sent;     // count, for tests
    long verifyMs = 4000, stepMs = 250;

    Controls(Car car) { this.car = car; }

    // On unless switched off on Data > Test bench: the Comfort tabs' on/off button was removed by request
    // (2026-12-17). The allow-list, the read-back, and the second tap on Open all / Close all still apply.
    boolean enabled() { return car.prefs.getBoolean("controls.on", true); }
    void setEnabled(boolean on) {
        car.prefs.edit().putBoolean("controls.on", on).apply();
        L.i("control: controls turned " + (on ? "on" : "off"));
        report(on ? "Controls on: taps on this tab now change the car" : "Controls off", on ? 1 : 0);
    }

    static boolean allowedAction(int id) { for (int a : ACTIONS) if (a == id) return true; return false; }
    static boolean allowedValue(int fn, int v) {
        switch (fn) {
            case Car.H_FAN: return v >= 1 && v <= FAN_MAX;
            case Car.H_VR_T_DRIVER: case Car.H_VR_T_PASS:
            case Car.H_T_DRIVER: case Car.H_T_PASS: return v >= TEMP_MIN && v <= TEMP_MAX && v % 5 == 0;
            case Car.H_AIRFLOW: return v >= 0 && v <= AIRFLOW_MAX;
            default: return false;
        }
    }
    /** The car's Expert Mode values; they only take while Expert Mode is on. */
    static boolean expertOnly(int fn) { return fn == Car.F_ESP_MODE || fn == Car.F_EXPERT_DRIVE; }

    /** Not sent when the car says the feature isn't fitted. */
    boolean fitted(int fn) {
        if (fn == Car.F_WHEEL_HEAT) return car.wheelHeatFitted;
        if (isWindow(fn)) return car.winFitted;
        if (fn == Car.F_ROOF) return car.roofFitted;
        if (fn == Car.F_SHADE) return car.shadeFitted;
        if (fn == Car.F_HUD || fn == Car.F_HUD_HEIGHT || fn == Car.F_HUD_BRIGHT) return car.hudFitted;
        if (fn == Car.F_WPC) return car.wpcFitted;
        if (fn == Car.F_AMB_STATIC) return car.ambStaticFitted;
        if (fn == Car.F_AMB_DYN) return car.ambDynFitted;
        if (fn == Car.F_SEAT_VENT_D || fn == Car.F_SEAT_VENT_P) return car.ventFitted;
        return true;
    }

    static boolean allowedSetting(int fn, int v) {
        for (int s : SEAT_FNS) if (s == fn) return v >= 0 && v <= 3;
        // Drive settings the driver asked for (2026-12-16): drive mode, steering weight, auto stop-start,
        // with only the values the car's own drive settings screen sends on this H6.
        if (fn == Car.F_DRIVE_MODE) { for (int m : Car.MODES) if (m == v) return true; return false; }
        if (fn == Car.F_STEERING) { for (int m : Car.STEER) if (m == v) return true; return false; }
        if (fn == Car.F_STOP_START) return v == 0 || v == 1;
        // Stability control (driver's yes, 2026-12-17): the three values the car's Expert Mode sends.
        if (fn == Car.F_ESP_MODE) return v >= 0 && v <= 2;
        if (fn == Car.F_EXPERT_DRIVE) return v >= 0 && v <= 2;   // Expert Mode drive: standard, sport, eco
        // Expert Mode itself (driver's yes, 2026-12-17: "Yes, no notice"): on as the car's notice Confirm
        // sends it (systemui Vehicle: 210 = 1), off as its Exit does (210 = 0). Never in 4L (see expertOnNow).
        if (fn == Car.F_EXPERT_ON) return v == 0 || v == 1;
        // Cabin (driver's yes, 2026-12-17: windows and sunroof at any time, plus open all / close all),
        // with only the values the car's library takes for them.
        if (isWindow(fn)) return v == Car.WIN_CLOSE || v == Car.WIN_OPEN || v == Car.WIN_HALF;
        if (fn == Car.F_ROOF) return v == Car.ROOF_TILT || v == Car.ROOF_STOP || v == Car.ROOF_OPEN || v == Car.ROOF_CLOSE;
        if (fn == Car.F_SHADE) return v == Car.ROOF_STOP || v == Car.ROOF_OPEN || v == Car.ROOF_CLOSE;
        // Comfort switches from the car's side menu (same day): head-up display, phone charger, ambient light.
        if (fn == Car.F_HUD || fn == Car.F_WPC || fn == Car.F_AMB_STATIC || fn == Car.F_AMB_DYN) return v == 0 || v == 1;
        if (fn == Car.F_HUD_HEIGHT) return v >= Car.HUD_HEIGHT_MIN && v <= Car.HUD_HEIGHT_MAX;
        // Ambient light colour and brightness (driver's yes, 2026-12-19): the ranges the car's own lighting screen uses.
        if (fn == Car.F_AMB_COLOR) return v >= 0 && v <= Car.AMB_COLOR_MAX;
        if (fn == Car.F_AMB_BRIGHT) return v >= Car.AMB_BRIGHT_MIN && v <= Car.AMB_BRIGHT_MAX;
        if (fn == Car.F_HUD_BRIGHT) return v >= Car.HUD_BRIGHT_MIN && v <= Car.HUD_BRIGHT_MAX;
        return fn == Car.F_WHEEL_HEAT && (v == 0 || v == 1);
    }

    static boolean isWindow(int fn) { for (int w : Car.F_WIN) if (w == fn) return true; return false; }
    static boolean isBody(int fn) { return isWindow(fn) || fn == Car.F_ROOF || fn == Car.F_SHADE; }
    /** Glass and roof take seconds to travel, so they're read back for longer. */
    long bodyMs = 15000;

    /** Whether the car shows a body command done: windows by their position, the rest by the value. */
    static boolean bodyTook(AptivBridge a, int fn, int v) {
        for (int i = 0; i < 4; i++) {
            if (Car.F_WIN[i] != fn) continue;
            Integer p = a.value(Car.F_WIN_POS[i]);
            int want = v == Car.WIN_OPEN ? Car.POS_DOWN : v == Car.WIN_CLOSE ? Car.POS_UP : Car.POS_PART;
            if (p != null && p == want) return true;
            Integer r = a.value(fn);
            return r != null && r == v;
        }
        Integer r = a.value(fn);
        if (r == null) return false;
        if (v == Car.ROOF_STOP) return true;
        return r == v || (v == Car.ROOF_CLOSE && fn == Car.F_SHADE && r == 0);
    }

    /**
     * Turn a climate toggle on or off. The car's climate actions are buttons: 1 is the press and
     * 0 the release, and each press flips the setting (the car's own screen does the same). So
     * it presses only when the setting isn't already where it was asked to be.
     *
     * Power (7) is the exception: the car's library calls it "HVAC off", and on the car it only ever switched
     * the climate off (driver, 2026-12-22; logs of 2026-12-16 and 19). Fan up switches it on, as it was: same
     * fan speed, A/C and air direction (2026-12-17 17:50:05).
     */
    void toggle(final String name, final int action, final boolean on) { toggle(name, action, on, false); }
    void toggle(final String name, final int action, final boolean on, boolean auto) {
        if (!allowedAction(action)) { refuse(name); return; }
        send(name + (on ? " on" : " off"), new Op() {
            public String go(AptivBridge a) {
                Integer v = a.hvacValue(action);
                if (v != null && isOn(action, v) == on) return null;   // already there
                if (action == Car.H_POWER && on) return v == null ? "climate state unreadable" : press(a, Car.H_FAN_UP);
                return press(a, action);
            }
            public boolean took(AptivBridge a) { Integer v = a.hvacValue(action); return v != null && isOn(action, v) == on; }
        }, verifyMs, auto);
    }

    /** What "on" reads as: recirculation is on at 0 on this car, everything else at non-zero. */
    static boolean isOn(int action, int v) { return action == Car.H_RECIRC ? v == 0 : v != 0; }

    /** One press and release of a climate button. */
    private static String press(AptivBridge a, int action) {
        String e = a.sendHvacAction(action, 1);
        if (e != null) return e;
        sleep(PRESS_MS);
        return a.sendHvacAction(action, 0);
    }
    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignore) { Thread.currentThread().interrupt(); } }

    /** How long a direct value gets to show before the fallback, and how many misses in a row stop it being tried. */
    long directMs = 2000, fanMs = 1000;
    static final int DIRECT_MISSES = 2;
    private int fanMisses, tempMisses;   // controls thread only; forgotten when the app restarts

    /** Send one direct climate value and wait for it to read back. False: use the fallback. */
    private boolean direct(AptivBridge a, int fn, int v, int readFn) {
        if (!allowedValue(fn, v)) return false;
        String e = a.sendHvacValue(fn, v);
        long end = System.currentTimeMillis() + directMs;
        while (e == null && System.currentTimeMillis() < end) {
            sleep(100);
            Integer r = a.hvacValue(readFn);
            if (r != null && r == v) { L.i("control: direct " + fn + " = " + v + " taken"); return true; }
        }
        L.w("control: direct " + fn + " = " + v + (e != null ? " not sent: " + e : " not taken") + ", using the fallback");
        return false;
    }

    /** Set a temperature, in tenths of a degree; the car reads it back from 16 (driver) / 17 (passenger). */
    void temp(final String name, final int fn, final int tenths) { temp(name, fn, tenths, false); }
    void temp(final String name, final int fn, final int tenths, boolean auto) {
        if (!allowedValue(fn, tenths)) { refuse(name); return; }
        final int readFn = fn == Car.H_T_DRIVER ? Car.H_T10_DRIVER : Car.H_T10_PASS;
        send(name, new Op() {
            // Exactly as the car's own climate widget does it (its log, 2026-12-17): the temperature in tenths to
            // 38 / 39 while the finger is down, then -10 when it lifts; the car applies the temperature ~0.1 s after
            // the -10. Without the -10 the car ignored the value (sent alone, it only ever "took" by chance).
            // -10 is that release marker, never a temperature; it goes out only here, right after an allowed value.
            public String go(AptivBridge a) {
                if (took(a)) return null;   // already there
                if (tempMisses < DIRECT_MISSES) {
                    if (direct(a, fn == Car.H_T_DRIVER ? Car.H_VR_T_DRIVER : Car.H_VR_T_PASS, tenths, readFn)) { tempMisses = 0; return null; }
                    tempMisses++;
                }
                for (int i = 0; i < 2; i++) {
                    String e = a.sendHvacValue(fn, tenths);
                    if (e == null) e = a.sendHvacValue(fn, TEMP_RELEASE);
                    if (e != null) return e;
                    for (int w = 0; w < 6; w++) { sleep(200); if (took(a)) return null; }
                    L.i("control: temp " + tenths + " not read back after send " + (i + 1));
                }
                return null;
            }
            public boolean took(AptivBridge a) { Integer r = a.hvacValue(readFn); return r != null && r == tenths; }
        }, verifyMs, auto);
    }

    /** The car's own slider sends this when the finger lifts; never a speed. */
    static final int FAN_RELEASE = -1;
    /** A command that a newer one of its kind has overtaken: nothing more to do or report. */
    private static final String OVERTAKEN = "overtaken";
    private final java.util.concurrent.atomic.AtomicInteger fanAsked = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Fan to a speed, 1..7, as the car's own fan slider does it (function 40, then -1): the fan follows in about
     * 0.1 s, also from off (car logs, 2026-12-16; driver, 2026-12-22: the car's own screen was instant, H6 Dash took a
     * second). Read back from 18. If the car doesn't take it: the fan up/down buttons, one press at a time. Only the
     * latest speed asked for counts.
     */
    void fan(final String name, final int target) { fan(name, target, false); }
    void fan(final String name, final int target, boolean auto) {
        if (!allowedValue(Car.H_FAN, target)) { refuse(name); return; }
        final int my = fanAsked.incrementAndGet();
        send(name, new Op() {
            public String go(AptivBridge a) {
                if (fanAsked.get() != my) return OVERTAKEN;
                if (took(a)) return null;   // already there
                if (fanMisses < DIRECT_MISSES) {
                    String e = a.sendHvacValue(Car.H_FAN, target);
                    boolean ok = false;
                    long end = System.currentTimeMillis() + fanMs;
                    while (e == null && !ok && fanAsked.get() == my && System.currentTimeMillis() < end) { sleep(40); ok = took(a); }
                    if (e == null) a.sendHvacValue(Car.H_FAN, FAN_RELEASE);
                    if (ok) { fanMisses = 0; return null; }
                    if (fanAsked.get() != my) return OVERTAKEN;
                    fanMisses++;
                    L.w("control: fan " + target + (e != null ? " not sent: " + e : " not taken") + ", using the buttons");
                }
                for (int i = 0; i <= FAN_MAX; i++) {
                    if (fanAsked.get() != my) return OVERTAKEN;
                    Integer cur = a.hvacValue(Car.H_FAN8);
                    if (cur == null) return "fan speed unreadable";
                    if (cur == target) return null;
                    String e = press(a, cur < target ? Car.H_FAN_UP : Car.H_FAN_DOWN);
                    if (e != null) return e;
                    sleep(BETWEEN_MS);
                }
                return null;
            }
            public boolean took(AptivBridge a) { Integer r = a.hvacValue(Car.H_FAN8); return r != null && r == target; }
        }, verifyMs, auto);
    }

    /** Set a climate level (air direction; temperatures go through temp()). */
    void value(final String name, final int fn, final int v) {
        if (!allowedValue(fn, v)) { refuse(name); return; }
        send(name, new Op() {
            public String go(AptivBridge a) { return a.sendHvacValue(fn, v); }
            public boolean took(AptivBridge a) { Integer r = a.hvacValue(fn); return r != null && r == v; }
        });
    }

    /** Media volume (driver's yes, 2026-12-17: volume in the top bar), through the car's own audio service. */
    void volume(final int v) {
        int max = car.mediaVolMax > 0 ? car.mediaVolMax : 39;
        if (v < 0 || v > max) { refuse("Volume " + v); return; }
        send("Volume " + v, new Op() {
            public String go(AptivBridge a) { quietVolume(); return a.setMediaVolume(v); }
            public boolean took(AptivBridge a) { Integer r = a.mediaVolume(); return r != null && r == v; }
        });
    }

    /** The same as an automation the driver switched on (SoundAuto: in reverse, with a window open). */
    void autoVolume(final String name, final int v) {
        if (v < 0 || v > (car.mediaVolMax > 0 ? car.mediaVolMax : 39)) { refuse(name); return; }
        send(name, new Op() {
            public String go(AptivBridge a) { quietVolume(); return a.setMediaVolume(v); }
            public boolean took(AptivBridge a) { Integer r = a.mediaVolume(); return r != null && r == v; }
        }, verifyMs, true);
    }

    // ------------------------------------------------------------------ the amplifier's sound (driver, 2026-12-23)
    private static final long SOUND_GAP_MS = 15;
    /** What H6 Dash has sent to the amplifier, on top of the factory table; null: nothing, or the driver loaded its table since. Only on the ex thread. */
    private float[] inAmp;
    private final java.util.concurrent.atomic.AtomicBoolean soundWaiting = new java.util.concurrent.atomic.AtomicBoolean();

    /** Send what changed in the kept tune. Several quick changes go out as one, with the latest values. */
    void sound() { sound(false, "Sound: sent to the amplifier"); }
    /** The tune again after a start or a new sound source: the tuning switch on the Sound page is the driver's yes. */
    void autoSound() { ex.execute(new Runnable() { public void run() { inAmp = null; } }); sound(true, "Sound: your tuning is back on"); }
    /** The Motorway equaliser at speed, or the driver's own again (SoundAuto). */
    void roadSound(boolean on) { sound(true, on ? "Sound: Motorway at speed" : "Sound: your own again"); }

    private void sound(final boolean auto, final String done) {
        if (!auto && !enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report("Sound: demo mode, nothing sent", -1); return; }
        if (!auto && !soundWaiting.compareAndSet(false, true)) return;   // one is already waiting to go: it takes this along
        ex.execute(new Runnable() { public void run() {
            if (!auto) soundWaiting.set(false);
            if (!CarSound.on(car.prefs)) return;
            String e = sendTune(car.aptiv, CarSound.playing(car.prefs));
            soundDone(e == null ? done : "Sound: not sent (" + e + ")", e == null);
        }});
    }
    private void soundDone(String s, boolean ok) { if (ok) sent++; report(s, ok ? 1 : -1); }

    /** From what the amplifier holds to this tune, only what differs. Every command is checked against the allow-list on its own. Null when all went out. */
    private String sendTune(AptivBridge a, float[] v) {
        if (!a.soundReady()) return "the car's sound service isn't available";
        Integer dts = a.sound(CarSound.DTS), seat = a.sound(CarSound.SEAT);
        if (dts == null) return "the car's sound settings can't be read";
        boolean on = dts == 1;
        float[] from = inAmp != null ? inAmp : CarSound.factory(seat == null ? CarSound.SEAT_ALL : seat, on);
        for (CarSound.Cmd k : CarSound.changes(from, v, on)) {
            if (!CarSound.allowed(k.name, k.f)) { L.w("control: refused (not on the list): " + k); return "not allowed: " + k.name; }
            String e = a.sendTuning(k.name, k.f);
            if (e != null) return e;
            sleep(SOUND_GAP_MS);
        }
        float[] now = v.clone();
        for (int i = 0; i < CarSound.N; i++) if (!on && (CarSound.group(i) & CarSound.DTS_ONLY) != 0) now[i] = from[i];   // not sent
        inAmp = now;
        return null;
    }

    /**
     * One of the car's own sound settings (balance, fade, speed volume, DTS). The car keeps it, and shows it in its own
     * sound screen. DTS is the one call the car's own switch makes (driver, 2026-12-23: "do the same way the car does").
     */
    void soundOwn(final String name, final int which, final int v) {
        if (!CarSound.allowedOwn(which, v)) { refuse(name); return; }
        send(name, new Op() {
            public String go(AptivBridge a) {
                String e = a.sendSound(which, v);
                if (e != null || which != CarSound.DTS) return e;
                inAmp = null;   // the driver loads the factory table for this: the tune goes on top again
                if (!CarSound.on(car.prefs)) return null;
                sleep(300);
                return sendTune(a, CarSound.playing(car.prefs));
            }
            public boolean took(AptivBridge a) { Integer r = a.sound(which); CarSound.own[which] = r; return r != null && r == v; }
        });
    }

    /**
     * Back to the car's own sound: only what the tune changed goes back to the factory's value and the equaliser flat;
     * then, with DTS off, the car's own bass, mid and treble by the car's own tone call, as its sound screen does (with
     * DTS on the driver drops those). No table load and nothing that wasn't changed: see CarSound.changes. The
     * listening mode isn't in the table: a head unit restart brings the car's own back.
     */
    void soundStock() {
        if (!enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report("Sound: demo mode, nothing sent", -1); return; }
        ex.execute(new Runnable() { public void run() {
            AptivBridge a = car.aptiv;
            Integer s = a.sound(CarSound.SEAT), dts = a.sound(CarSound.DTS);
            float[] was = inAmp != null ? inAmp : CarSound.tune(car.prefs), v = CarSound.stock(s == null || (dts != null && dts == 0) ? CarSound.SEAT_ALL : s);
            inAmp = was.clone();
            for (int i = 0; i < 9; i++) inAmp[i] = Float.NaN;   // the equaliser always goes flat
            String e = sendTune(a, v);
            for (int t = CarSound.TONE_BASS; e == null && dts != null && dts == 0 && t <= CarSound.TONE_TREBLE; t++) {
                Integer own = a.sound(t);
                if (own != null && own >= -10 && own <= 10) { sleep(SOUND_GAP_MS); e = a.sendSound(t, own); }   // its own value, unchanged
            }
            if (e == null) inAmp = null;
            soundDone(e == null ? "Sound: the car's own sound is back" : "Sound: not sent (" + e + ")", e == null);
        }});
    }

    /**
     * The car's volume popup (systemui GwmStatusBarWindow.onGroupVolumeChange) stays away while
     * Settings.System def_audio_focused_hmi is 1, which the car's own audio settings screen sets while
     * it is open. Set for a moment around H6 Dash's own volume change (user, 2026-12-17: "dont show the
     * cars popup for volume changes"), then put back as it was; the knob still shows the popup.
     */
    static final String AUDIO_HMI = "def_audio_focused_hmi";
    static final long QUIET_MS = 1500;
    private final android.os.Handler quietH = new android.os.Handler(android.os.Looper.getMainLooper());
    private int quietWas = -1;

    private synchronized void quietVolume() {
        try {
            android.content.ContentResolver cr = car.context().getContentResolver();
            if (quietWas < 0) {
                quietWas = android.provider.Settings.System.getInt(cr, AUDIO_HMI, 0);
                if (quietWas != 1) android.provider.Settings.System.putInt(cr, AUDIO_HMI, 1);
            }
            quietH.removeCallbacks(unquiet);
            quietH.postDelayed(unquiet, QUIET_MS);
        } catch (Throwable t) { L.w("volume popup: " + t); }
    }

    private final Runnable unquiet = new Runnable() { public void run() {
        synchronized (Controls.this) {
            if (quietWas < 0) return;
            try {
                if (quietWas != 1) android.provider.Settings.System.putInt(car.context().getContentResolver(), AUDIO_HMI, quietWas);
            } catch (Throwable t) { L.w("volume popup: " + t); }
            quietWas = -1;
        }
    }};

    // ---------------------------------------------------------------- the instrument cluster (driver's picks, 2026-12-22)
    // Pictures only: nothing here changes how the car drives. The live arrows go out while driving, as the
    // car's own navigation would; the made-up test ones only while parked.
    void clusterNavigating(final boolean on) {
        if (!car.demo) ex.execute(new Runnable() { public void run() { note("directions " + (on ? "on" : "off"), car.cluster.sendNavigating(on)); } });
    }
    void clusterArrow(final int arrow, final String name, final int metres) {
        if (!car.demo) ex.execute(new Runnable() { public void run() { note("arrow", car.cluster.sendArrow(arrow, name, metres)); } });
    }
    private String clusterErr = "";
    private void note(String what, String err) {
        String e = err == null ? "" : what + ": " + err;
        if (!e.equals(clusterErr)) { clusterErr = e; if (err != null) L.w("cluster: " + e); }
    }

    static final long TEST_MS = 10000, TEST_AGAIN_MS = 2000;
    private volatile int testNo;
    /**
     * One of CLUSTER_TESTS, with the words real use sends (the HUD has room for about seven letters). Sent again
     * every 2 s, as in real use. Clears itself.
     */
    void clusterTest(final int i) {
        final String what = "HUD test, " + (i >= 0 && i < CLUSTER_TESTS.length ? CLUSTER_TESTS[i] : "?");
        if (i < 0 || i >= CLUSTER_TESTS.length) { refuse(what); return; }
        if (!enabled()) { report("HUD test: Controls are off", -1); return; }
        if (car.demo) { report("HUD test: demo mode", -1); return; }
        final int clear = CLUSTER_TESTS.length - 1;
        if (i != clear && !parked()) { report("HUD test: only while parked", -1); return; }
        final int my = ++testNo;
        ex.execute(new Runnable() { public void run() {
            String e = null;
            if (i == clear) e = clearTest();
            else {
                e = car.cluster.sendNavigating(true);
                if (e == null) e = testArrow(i);
            }
            report(what + (e == null ? i == clear ? ": cleared" : ": look at the HUD" : ": not sent (" + e + ")"), e == null ? 1 : -1);
        }});
        if (i == clear) return;
        for (long t = TEST_AGAIN_MS; t < TEST_MS; t += TEST_AGAIN_MS) quietH.postDelayed(new Runnable() { public void run() {
            if (testNo == my) ex.execute(new Runnable() { public void run() { if (testNo == my) testArrow(i); } });
        }}, t);
        quietH.postDelayed(new Runnable() { public void run() {
            if (testNo == my) ex.execute(new Runnable() { public void run() { if (testNo == my) clearTest(); } });
        }}, TEST_MS);
    }
    static final String[] CLUSTER_TESTS = {"left", "right", "straight on", "U-turn", "arrived", "pothole", "clear"};
    private static final String[] TEST_WORDS = {"Track", "Gate", "Camp", "Turn", "Arrived", "Pothole"};
    private static final int[] TEST_ARROWS = {ClusterBridge.LEFT, ClusterBridge.RIGHT, ClusterBridge.STRAIGHT, ClusterBridge.U_TURN, ClusterBridge.ARRIVE, ClusterBridge.NONE};
    private String testArrow(int i) { return car.cluster.sendArrow(TEST_ARROWS[i], TEST_WORDS[i], 200); }
    private String clearTest() { return car.cluster.sendNavigating(false); }

    // ---------------------------------------------------------------- GWM's other cluster designs (driver's yes, 2026-12-23)
    /**
     * The designs this model's theme service leaves out; the driver's cluster has all three ("they all work",
     * 2026-12-23, each answered 0). Asked for directly, standing still only. The car's own theme number isn't touched,
     * so its service sends that one at a start and the choice is put back after it (holdClusterTheme). A cluster that
     * says no, or nothing, gets the car's own theme again and the choice isn't kept.
     */
    static final int[] MORE_THEMES = {3, 4, 8};
    static final String K_CLUSTER = "cluster.theme";
    static long answerMs = 8000, holdMs = 15000;   // shorter in tests
    static final int HOLD_TRIES = 5;
    private int themeSeq = (int) (System.currentTimeMillis() % 9000) + 20000;
    private volatile boolean clusterBusy;
    private long holdAt; private int holdNo;
    static String clusterName(int id) { switch (id) { case 1: return "Planet"; case 2: return "Orange"; case 3: return "Sand"; case 4: return "Dials"; case 8: return "Blue"; default: return "theme " + id; } }
    static boolean moreTheme(int id) { for (int t : MORE_THEMES) if (t == id) return true; return false; }
    /** The cluster design chosen beyond the car's own two, or 0. */
    static int clusterTheme(android.content.SharedPreferences p) { int v = p.getInt(K_CLUSTER, 0); return moreTheme(v) ? v : 0; }

    /**
     * The centre screen's theme pack, by package name: GWM's apps all follow this one setting (driver's yes,
     * 2026-12-23). The packs for the three designs are on the head unit already. The car's own theme number next to it
     * stays, so its Planet and Orange still know the way back: its service writes this setting again when one of those
     * is chosen. Only one of the three packs, and only when it's installed.
     */
    static final String THEME_PACK = "def_aptiv_config_current_theme_package_name";
    private String centreTheme(int id) {
        if (!moreTheme(id)) return "not allowed";
        String pack = ClusterBridge.THEME_PKG[ClusterBridge.themeAt(id)];
        try {
            car.context().getPackageManager().getPackageInfo(pack, 0);
            android.content.ContentResolver cr = car.context().getContentResolver();
            if (pack.equals(android.provider.Settings.System.getString(cr, THEME_PACK))) return null;
            boolean ok = android.provider.Settings.System.putString(cr, THEME_PACK, pack);
            L.i("control: centre screen theme " + pack + (ok ? "" : " not set"));
            return ok ? null : "the head unit didn't take it";
        } catch (android.content.pm.PackageManager.NameNotFoundException e) { return "its pack isn't on this head unit"; }
        catch (Throwable t) { return CarBridge.why(t); }
    }
    private boolean centreIs(int id) {
        try { return ClusterBridge.THEME_PKG[ClusterBridge.themeAt(id)].equals(android.provider.Settings.System.getString(car.context().getContentResolver(), THEME_PACK)); }
        catch (Throwable t) { return true; }   // unreadable: leave it alone
    }

    void clusterTheme(final int id) {
        final String what = "Theme " + clusterName(id);
        if (!moreTheme(id)) { refuse(what); return; }
        if (!enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report(what + ": demo mode, nothing sent", -1); return; }
        if (!parked()) { report(what + ": only while standing still", -1); return; }
        if (clusterBusy) return;
        clusterBusy = true;
        report(what + ": asking the cluster", 0);
        new Thread(new Runnable() { public void run() {
            try {
                int own = car.themes.current();
                if (own != 1 && own != 2) { report(what + ": the car's own theme can't be read, so there's no way back", -1); return; }
                String e = askCluster(id);
                if (e == null) {
                    car.prefs.edit().putInt(K_CLUSTER, id).apply();
                    holdNo = 0;
                    String c = centreTheme(id);
                    report(what + (c == null ? ": on the cluster and the centre screen" : ": on the cluster; centre screen: " + c), 1);
                    return;
                }
                car.prefs.edit().remove(K_CLUSTER).apply();
                String back = askCluster(own);
                report(what + ": " + e + (back == null ? ", yours is back" : ". If the cluster looks wrong, restart the head unit"), -1);
            } finally { clusterBusy = false; }
        }}, "h6dash-cluster-theme").start();
    }
    /** Null when the cluster took it. */
    private synchronized String askCluster(int id) {
        int seq = ++themeSeq;
        String e = car.cluster.sendClusterTheme(seq, id);
        if (e != null) return "not sent (" + e + ")";
        long end = System.currentTimeMillis() + answerMs;
        while (System.currentTimeMillis() < end) {
            Integer r = car.clusterThemeAnswer(seq, id);
            if (r != null && r != 6) { L.i("cluster theme " + id + ": answer " + r); return r == 0 ? null : "the cluster refused it (" + r + ")"; }
            sleep(150);
        }
        return "the cluster didn't answer";
    }
    /**
     * From the car loop: the chosen design again after a start, or whenever the car's own service sent its own. Goes
     * by the design the cluster last answered to; standing still only, and not for ever when there's no answer.
     */
    void holdClusterTheme() {
        final int id = clusterTheme(car.prefs);
        if (id == 0 || car.demo || clusterBusy || !parked()) return;
        final boolean shown = car.clusterThemeShown() == id, centre = centreIs(id);
        if (shown && centre) { holdNo = 0; return; }
        long now = android.os.SystemClock.elapsedRealtime();
        if (holdNo >= HOLD_TRIES || (holdAt != 0 && now - holdAt < holdMs)) return;
        holdAt = now; holdNo++;
        clusterBusy = true;
        new Thread(new Runnable() { public void run() {
            try {
                String e = shown ? null : askCluster(id), c = centre ? null : centreTheme(id);
                L.i("theme " + id + " put back" + (e == null ? "" : ", cluster: " + e) + (c == null ? "" : ", centre screen: " + c));
            }
            finally { clusterBusy = false; }
        }}, "h6dash-cluster-theme").start();
    }

    // ---------------------------------------------------------------- looking for Race (driver's ask, 2026-12-23)
    /**
     * The H6 GT, same engine and gearbox, has a Race mode; this car's library has no command for one. The command goes
     * up to 14 and these are the numbers in it without a name. Each goes out once, in P with the engine running, and the
     * car's own answer says whether it changed mode; Normal again after every one. Stops at a new warning light, when
     * the car is taken out of P, or when Normal doesn't come back.
     */
    static final int[] RACE_TRY = {5, 6, 7, 8, 12, 14};
    static final String K_RACE = "race.result";
    static boolean raceNumber(int n) { for (int r : RACE_TRY) if (r == n) return true; return false; }
    long raceWatchMs = 3000, raceBackMs = 6000;
    volatile boolean raceBusy, raceStop;
    static String raceName(int m) {
        String s = Car.builtInModeName(m);
        if (s != null) return s;
        switch (m) { case 3: return "MUD"; case 9: return "SPORT PLUS"; case 12: return "EXPERT"; case 33: return "AUTO"; default: return "mode " + m; }
    }
    /** Why the test can't run now, or null. */
    String raceNot() {
        if (!enabled()) return "Controls are off";
        if (car.demo) return "demo mode, nothing sent";
        if (!parked() || !"P".equals(car.gearLabel())) return "only standing still in P";
        if (!Boolean.TRUE.equals(car.engineStarted)) return "start the engine first";
        if (car.expertOn) return "switch Expert Mode off first";
        return null;
    }
    void raceTest() {
        final String what = "Race test";
        if (raceBusy) { raceStop = true; return; }
        String no = raceNot();
        if (no != null) { report(what + ": " + no, -1); return; }
        raceBusy = true; raceStop = false;
        report(what + ": starting from Normal", 0);
        new Thread(new Runnable() { public void run() {
            StringBuilder out = new StringBuilder();
            String end = null; boolean found = false;
            try {
                if (!raceNormal()) end = "the car didn't confirm Normal, so nothing was tried";
                for (int i = 0; end == null && i < RACE_TRY.length; i++) {
                    int n = RACE_TRY[i];
                    if (raceStop) { end = "stopped by you"; break; }
                    if ((end = raceNot()) != null) break;
                    report(what + ": number " + n + " (" + (i + 1) + " of " + RACE_TRY.length + ")", 0);
                    int lights = car.warningsNow();
                    String e = car.aptiv.sendDriveCommand(n);
                    if (e != null) { end = "number " + n + " not sent (" + e + ")"; break; }
                    sent++;
                    int got = 0; boolean light = false;
                    long until = System.currentTimeMillis() + raceWatchMs;
                    while (System.currentTimeMillis() < until && !raceStop) {
                        sleep(100);
                        int m = car.driveModeReal();
                        if (m > 0 && m != 7) got = m;   // 7: the car doesn't know its mode
                        int l = car.warningsNow();
                        if (lights >= 0 && l > 0 && Car.warnings(l & ~lights, 1) > 0) { light = true; break; }
                        if (raceNot() != null) break;
                    }
                    boolean fault = got == 14 || got == 15, isNew = got != 0 && !fault && Car.modeIndex(got) < 0;
                    found |= isNew;
                    out.append(n).append(": ").append(got == 0 ? "ignored" : fault ? "the car reported a drive mode fault" : isNew ? "NEW, the car went to " + raceName(got) : "the car went to " + raceName(got)).append('\n');
                    end = raceStop ? "stopped by you" : raceNot();   // taken out of P meanwhile
                    boolean back = raceNormal();
                    if (light) end = "a warning light came on at number " + n + (back ? ", Normal is back" : "");
                    if (!back) end = (light ? end + "; " : "") + "Normal didn't come back. Switch the car off and on";
                }
            } catch (Throwable t) { end = CarBridge.why(t); raceNormal(); }
            finally {
                String head = found ? "The car took a mode it doesn't list" : end != null ? "Not finished" : "No Race mode found: the car took no new mode";
                car.prefs.edit().putString(K_RACE, head + (end == null ? "" : " (" + end + ")") + (out.length() == 0 ? "" : "\n" + out.toString().trim())).apply();
                raceBusy = false;
                report(what + ": " + head + (end == null ? "" : " (" + end + ")"), found ? 1 : end != null ? -1 : 0);
            }
        }}, "h6dash-race").start();
    }
    /** Normal, and the car says it's really in it. */
    private boolean raceNormal() {
        for (int t = 0; t < 2; t++) {
            if (car.aptiv.sendSetting(Car.F_DRIVE_MODE, 0) != null) { sleep(500); continue; }
            long until = System.currentTimeMillis() + raceBackMs / 2;
            sleep(400);   // the answer to the last command is still there at first
            while (System.currentTimeMillis() < until) { if (car.driveModeReal() == 0) return true; sleep(100); }
        }
        return false;
    }

    // ---------------------------------------------------------------- tailgate (driver's pick 61, 2026-12-22)
    /**
     * The car's library takes 0 or 1 for the power tailgate and doesn't say which opens it. So the first time, from
     * fully closed only (nothing can happen but opening), 1 is tried and then 0, and the one that opened it is kept.
     * Close is the other one, and stays locked until then. Standing still in P, never by an automation; the page asks
     * for a second tap, because the tailgate needs room behind and above the car.
     */
    static final String K_GATE_OPEN = "tailgate.openValue";
    static final int GATE_OPENED = 1, GATE_CLOSED = 2, GATE_OPENING = 3, GATE_CLOSING = 4, GATE_RELEASING = 6, GATE_LATCHING = 7;
    long gateMs = 4000;
    static boolean gateKnown(android.content.SharedPreferences p) { int v = p.getInt(K_GATE_OPEN, -1); return v == 0 || v == 1; }

    void tailgate(final boolean open) {
        final String what = open ? "Tailgate open" : "Tailgate close";
        if (!enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report(what + ": demo mode, nothing sent", -1); return; }
        if (car.tailgate == null) { report(what + ": the car doesn't report a tailgate", -1); return; }
        if (!parked() || !"P".equals(car.gearLabel())) { report(what + ": only standing still in P", -1); return; }
        if (!open && !gateKnown(car.prefs)) { report(what + ": open it from here once first", -1); return; }
        report(what + ": sending", 0);
        bodyEx.execute(new Runnable() { public void run() {
            AptivBridge a = car.aptiv;
            Integer st = a.value(Car.F_TAILGATE);
            if (st == null || st != (open ? GATE_CLOSED : GATE_OPENED)) { report(what + ": it isn't fully " + (open ? "closed" : "open"), -1); return; }
            int known = car.prefs.getInt(K_GATE_OPEN, -1);
            int[] tries = gateKnown(car.prefs) ? new int[]{open ? known : 1 - known} : new int[]{1, 0};
            for (int v : tries) {
                if (!parked()) { report(what + ": stopped, the car is moving", -1); return; }
                String e = a.sendSetting(Car.F_TAILGATE, v);
                if (e != null) { report(what + ": not sent (" + e + ")", -1); return; }
                sent++;
                L.i("control: sent " + what + " (" + v + ")");
                long end = System.currentTimeMillis() + gateMs;
                while (System.currentTimeMillis() < end) {
                    sleep(stepMs);
                    Integer r = a.value(Car.F_TAILGATE);
                    if (r == null || r.equals(st)) continue;
                    boolean right = open ? r == GATE_OPENING || r == GATE_OPENED || r == GATE_RELEASING : r == GATE_CLOSING || r == GATE_CLOSED || r == GATE_LATCHING;
                    if (right && open && !gateKnown(car.prefs)) car.prefs.edit().putInt(K_GATE_OPEN, v).apply();
                    report(what + (right ? ": car confirmed" : ": the car says " + Car.tailgateText(r)), right ? 1 : 0);
                    car.climateNow();
                    return;
                }
            }
            report(what + ": sent, the tailgate didn't move", 0);
        }});
    }

    /** Set a seat heat/ventilation level or the steering wheel heat. */
    void setting(final String name, final int fn, final int v) {
        if (!allowedSetting(fn, v)) { refuse(name); return; }
        if (fn == Car.F_DRIVE_MODE && raceBusy) { raceStop = true; return; }   // picking a mode ends the race test, in Normal
        if (!fitted(fn)) { report(name + ": not fitted to this car", -1); return; }
        final boolean turnOn = expertOnly(fn) && !car.expertOn && !car.demo;   // switched on first (driver's yes)
        send(name, new Op() {
            public String go(AptivBridge a) {
                if (turnOn) { String why = expertOnNow(a); if (why != null) return why; }
                return a.sendSetting(fn, v);
            }
            public boolean took(AptivBridge a) {
                if (isBody(fn)) return bodyTook(a, fn, v);
                Integer r = a.value(fn); return r != null && (fn == Car.F_WHEEL_HEAT ? (r != 0) == (v != 0) : r == v);
            }
        }, isBody(fn) ? bodyMs : verifyMs, false, isBody(fn));
    }

    /**
     * Open all / close all: every window, then the sunroof (driver's ask, 2026-12-17). One command after
     * another, as the car's voice skill would send them; fitted ones only.
     */
    void allOpenings(final boolean open) {
        final String what = open ? "Open all" : "Close all";
        final java.util.List<int[]> steps = new java.util.ArrayList<int[]>();
        if (car.winFitted) for (int fn : Car.F_WIN) steps.add(new int[]{fn, open ? Car.WIN_OPEN : Car.WIN_CLOSE});
        // the sunshade with them (2026-12-20): out of the way before the roof opens, closed after it shuts
        if (open && car.shadeFitted) steps.add(new int[]{Car.F_SHADE, Car.ROOF_OPEN});
        if (car.roofFitted) steps.add(new int[]{Car.F_ROOF, open ? Car.ROOF_OPEN : Car.ROOF_CLOSE});
        if (!open && car.shadeFitted) steps.add(new int[]{Car.F_SHADE, Car.ROOF_CLOSE});
        if (steps.isEmpty()) { report(what + ": no windows or roof reported by the car", -1); return; }
        for (int[] st : steps) if (!allowedSetting(st[0], st[1])) { refuse(what); return; }
        send(what, new Op() {
            public String go(AptivBridge a) {
                for (int[] st : steps) {
                    String e = a.sendSetting(st[0], st[1]);
                    if (e != null) return e;
                    sleep(PRESS_MS);
                }
                return null;
            }
            public boolean took(AptivBridge a) {
                for (int[] st : steps) if (!bodyTook(a, st[0], st[1])) return false;
                return true;
            }
        }, bodyMs, false, true);
    }

    /** The phone projection switches the CarPlay and Android Auto apps read (driver's yes, 2026-12-17). */
    static final String[] PROJECTION_KEYS = { Car.K_CARPLAY_WIRELESS, Car.K_ANDROID_AUTO };
    static String projectionName(String key) { return Car.K_CARPLAY_WIRELESS.equals(key) ? "Wireless CarPlay" : Car.K_ANDROID_AUTO.equals(key) ? "Android Auto" : key; }

    void projection(final String key, final boolean on) {
        boolean listed = false;
        for (String k : PROJECTION_KEYS) if (k.equals(key)) listed = true;
        if (!listed) { refuse(projectionName(key) + (on ? " on" : " off")); return; }
        systemSwitch(key, on, projectionName(key), ": set. Restart the head unit (car off and on) to apply");
    }

    /**
     * Set a head-unit 0/1 switch in Settings.System: the projection keys, or a key the Test tab lists as
     * writable (TestFns, from the car's apps). Nothing else.
     */
    private void systemSwitch(final String key, final boolean on, String name, String okNote) {
        TestTable.Row r = TestTable.key(key);
        boolean listed = r != null && r.writable(on ? 1 : 0);
        for (String k : PROJECTION_KEYS) if (k.equals(key)) listed = true;
        final String what = name + (on ? " on" : " off");
        if (!listed) { refuse(what); return; }
        if (!enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report(what + ": demo mode, nothing sent", -1); return; }
        try {
            android.content.ContentResolver cr = car.context().getContentResolver();
            android.provider.Settings.System.putInt(cr, key, on ? 1 : 0);
            boolean ok = android.provider.Settings.System.getInt(cr, key, -1) == (on ? 1 : 0);
            sent++;
            L.i("control: " + what + (ok ? " set" : " not kept"));
            car.readProjection();
            report(what + (ok ? okNote : ": the setting didn't keep"), ok ? 1 : -1);
        } catch (Throwable t) {
            report(what + ": not set (" + CarBridge.why(t) + ")", -1);
        }
    }

    /**
     * Switch the car's theme (driver's yes, 2026-12-17), only to a theme installed on the unit, through
     * the theme service the car's Settings app uses; the service switches the cluster with it.
     */
    void theme(final ThemeBridge.Theme t) {
        final String what = "Theme " + (t.id == 1 || t.id == 2 ? clusterName(t.id) : ThemeBridge.label(t));
        if (!enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report(what + ": demo mode, nothing sent", -1); return; }
        report(what + ": sending", 0);
        ex.execute(new Runnable() { public void run() {
            ThemeBridge tb = car.themes;
            boolean installed = false;
            for (ThemeBridge.Theme x : tb.themes()) if (x.id == t.id) installed = true;
            if (!installed) { refuse(what); return; }
            car.prefs.edit().remove(K_CLUSTER).apply();   // the car's own theme, on the cluster too
            String err = tb.switchTo(t);
            if (err != null) { L.w("control: " + what + " not sent: " + err); report(what + ": not sent (" + err + ")", -1); return; }
            sent++;
            L.i("control: sent " + what);
            long end = System.currentTimeMillis() + THEME_MS;
            boolean ok = false;
            while (!ok && System.currentTimeMillis() < end) {
                try { Thread.sleep(500); } catch (InterruptedException e) { return; }
                ok = tb.current() == t.id;
            }
            L.i("control: " + what + (ok ? " confirmed by the car" : " sent, not confirmed in " + THEME_MS / 1000 + " s"));
            report(what + (ok ? ": car confirmed" : ": sent, car didn't confirm"), ok ? 1 : 0);
        }});
    }
    /**
     * Apply one of the car's three Expert Mode presets, as the car's Expert Mode screen does: mark it
     * as the one in use (else the car's system UI files the new values under the old preset), then
     * drive mode, steering (value, then 3, as the car sends it) and ESP. Only while Expert Mode is on.
     */
    void expertPreset(final int preset) {
        final String what = "Expert preset " + (preset + 1);
        if (preset < 0 || preset > 2) { refuse(what); return; }
        if (!enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report(what + ": demo mode, nothing sent", -1); return; }
        final boolean turnOn = !car.expertOn;
        final int[] p = car.expertPresets[preset].clone();
        if (!allowedSetting(Car.F_EXPERT_DRIVE, p[0]) || !allowedSetting(Car.F_STEERING, p[1]) || !allowedSetting(Car.F_ESP_MODE, p[2])) { refuse(what); return; }
        report(what + ": sending", 0);
        ex.execute(new Runnable() { public void run() {
            AptivBridge a = car.aptiv;
            if (turnOn) { String why = expertOnNow(a); if (why != null) { report(what + ": " + why, -1); return; } }
            try {
                android.provider.Settings.System.putInt(car.context().getContentResolver(), Car.EXPERT_SELECT, preset);
            } catch (Throwable t) { report(what + ": not sent (" + CarBridge.why(t) + ")", -1); return; }
            String err = a.sendSetting(Car.F_EXPERT_DRIVE, p[0]);
            if (err == null) err = a.sendSetting(Car.F_STEERING, p[1]);
            if (err == null) err = a.sendSetting(Car.F_STEERING, 3);
            if (err == null) err = a.sendSetting(Car.F_ESP_MODE, p[2]);
            if (err != null) { L.w("control: " + what + " not sent: " + err); report(what + ": not sent (" + err + ")", -1); return; }
            sent++;
            L.i("control: sent " + what + " drive " + p[0] + " steer " + p[1] + " esp " + p[2]);
            long end = System.currentTimeMillis() + verifyMs;
            boolean ok = false;
            while (!ok && System.currentTimeMillis() < end) {
                try { Thread.sleep(stepMs); } catch (InterruptedException e) { return; }
                Integer d = a.value(Car.F_EXPERT_DRIVE), e = a.value(Car.F_ESP_MODE);
                ok = d != null && d == p[0] && e != null && e == p[2];
            }
            L.i("control: " + what + (ok ? " confirmed by the car" : " sent, car did not confirm"));
            report(what + (ok ? ": car confirmed" : ": sent, car didn't confirm"), ok ? 1 : 0);
        }});
    }

    /**
     * Expert Mode on, as the car's notice Confirm does (210 = 1), then waits up to 4 s for the car to
     * show it on. Refused in 4L, as the car refuses (systemui: 211 reads 6 in 4L). Null when on.
     */
    static final int F_EXPERT_SYS = 211, EXPERT_SYS_4L = 6;
    String expertOnNow(AptivBridge a) {
        Integer sys = a.value(F_EXPERT_SYS);
        if (sys != null && sys == EXPERT_SYS_4L) return "exit 4L first (the car allows Expert Mode only outside 4L)";
        String err = a.sendSetting(Car.F_EXPERT_ON, 1);
        if (err != null) return "Expert Mode not switched on (" + err + ")";
        L.i("control: Expert Mode on (210 = 1)");
        for (int i = 0; i < 20; i++) {
            try { Thread.sleep(200); } catch (InterruptedException e) { return "stopped"; }
            Integer on = a.value(Car.F_EXPERT_ON);
            if (on != null && on == 1) { car.expertOn = true; return null; }
        }
        car.expertOn = true;   // sent; the car may still be switching: carry on, it reads back below
        return null;
    }

    /** Expert Mode on or off from H6 Dash (on: 210 = 1 unless in 4L; off: 210 = 0, the car's Exit). */
    void expert(final boolean on) {
        if (!enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report("Expert Mode: demo mode, nothing sent", -1); return; }
        send(on ? "Expert Mode on" : "Expert Mode off", new Op() {
            public String go(AptivBridge a) { return on ? expertOnNow(a) : a.sendSetting(Car.F_EXPERT_ON, 0); }
            public boolean took(AptivBridge a) { Integer r = a.value(Car.F_EXPERT_ON); return r != null && r == (on ? 1 : 0); }
        });
    }

    /** The car's own switch can take tens of seconds (the service allows 40). */
    // ------------------------------------------------------------------ Test tab (driver's ask, 2026-12-17)
    /** Test writes need their own switch on the Test tab as well as Controls; off whenever the app starts. */
    volatile boolean testArmed;

    /** Parked: the car reports a speed, and it's under 1 km/h. */
    boolean parked() { double v = car.speedKmh; return !Double.isNaN(v) && v < 1; }

    /**
     * Send a value from the Test tab: only a value the generated table marks writable for that function
     * (names from the car's own library), only while parked (windows and roof any time, as on the Cabin
     * tab), never to a function the car says isn't fitted. Read back like every other control.
     */
    void test(final TestTable.Row r, final int v) {
        if (r == null) return;
        final String what = r.label + " = " + r.name(v);
        if (!r.writable(v)) { refuse(what); return; }
        if (!testArmed) { report("Test writes are off (switch on the right of the Test tab)", -1); return; }
        final boolean body = r.kind == TestTable.SETTING && isBody(r.id);
        if (!enabled()) { report(what + ": Controls are off", -1); return; }
        if (!body && !parked() && !car.demo) { report(what + ": only while parked", -1); return; }
        if (r.kind == TestTable.KEY) { systemSwitch(r.key, v == 1, r.label, ": set"); return; }
        // What the other pages already do goes the same way they do it (driver, 2026-12-22: nothing on Test worked).
        // The car's climate takes a press for these and ignores the plain value (log of 2026-12-17 18:05: "AC = Off"
        // sent here was ignored, the Climate page's press 8 s later worked).
        if (r.kind == TestTable.HVAC && testClimate(r, what, v)) return;
        if (r.kind == TestTable.SETTING && !body && !expertOnly(r.id) && allowedSetting(r.id, v)) { setting(what, r.id, v); return; }
        if (r.kind == TestTable.SETTING && car.aptiv != null && "not on this car".equals(car.aptiv.stateNote(r.id))) {
            report(what + ": not on this car", -1); return;
        }
        send(what, new Op() {
            public String go(AptivBridge a) { return r.kind == TestTable.HVAC ? a.sendHvacValue(r.id, v) : a.sendSetting(r.id, v); }
            public boolean took(AptivBridge a) {
                if (body) return bodyTook(a, r.id, v);
                Integer got = r.kind == TestTable.HVAC ? a.hvacValue(r.id) : a.value(r.id);
                return got != null && got == v;
            }
        }, body ? bodyMs : verifyMs, false, body);
    }

    /** The climate rows that need more than a plain value; false for the rest. */
    private boolean testClimate(TestTable.Row r, String what, final int v) {
        switch (r.id) {
            case Car.H_AC: case Car.H_AUTO: case Car.H_FRONT_DEF: case Car.H_REAR_DEF: case Car.H_POWER: toggle(r.label, r.id, v == 1); return true;
            case 4: if (v > 1) return false; toggle("Recirculation", Car.H_RECIRC, v == 0); return true;
            case 5: if (v > 1) return false; toggle("Dual zone", Car.H_DUAL, v == 1); return true;
            case Car.H_T10_DRIVER: temp(what, Car.H_T_DRIVER, v); return true;
            case Car.H_T10_PASS: temp(what, Car.H_T_PASS, v); return true;
            case Car.H_FAN8: fan(what, v); return true;
            case 8: case 9: case 12: case 21: {   // air quality, ionizer, windscreen heat, auto defrost: pressed by the car's own app too
                final int id = r.id;
                send(what, new Op() {
                    public String go(AptivBridge a) { Integer n = a.hvacValue(id); return n != null && n == v ? null : press(a, id); }
                    public boolean took(AptivBridge a) { Integer n = a.hvacValue(id); return n != null && n == v; }
                });
                return true;
            }
            default: return false;
        }
    }

    static final long THEME_MS = 45000;

    private interface Op { String go(AptivBridge a); boolean took(AptivBridge a); }

    private void refuse(String name) {
        L.w("control: refused (not on the list): " + name);
        report(name + ": not allowed", -1);
    }

    private void send(final String what, final Op op) { send(what, op, verifyMs, false); }

    private void send(String what, Op op, long verify, boolean auto) { send(what, op, verify, auto, false); }

    /**
     * An automation the driver switched on (Auto: remembered drive mode, automatic heating): the same
     * allow-list and read-back as a tap, without needing the Controls switch, since the automation's own
     * toggle is the driver's yes. Never while moving.
     */
    void auto(final String name, final int fn, final int v) {
        if (!allowedSetting(fn, v)) { refuse(name); return; }
        if (!fitted(fn)) { report(name + ": not fitted to this car", -1); return; }
        if (!parked()) { report(name + ": not while moving", -1); return; }
        L.i("control: auto " + name);
        send(name, new Op() {
            public String go(AptivBridge a) { return a.sendSetting(fn, v); }
            public boolean took(AptivBridge a) {
                Integer r = a.value(fn); return r != null && (fn == Car.F_WHEEL_HEAT ? (r != 0) == (v != 0) : r == v);
            }
        }, verifyMs, true, isBody(fn));
    }

    /**
     * The hot-day air dump's close (2026-12-18): closing the sunroof it tilted, at any speed (closing is the
     * safe direction), without the Controls switch, as an automation the driver switched on.
     */
    void autoCloseRoof(final String name) {
        if (!car.roofFitted) return;
        L.i("control: auto " + name);
        send(name, new Op() {
            public String go(AptivBridge a) { return a.sendSetting(Car.F_ROOF, Car.ROOF_CLOSE); }
            public boolean took(AptivBridge a) { Integer r = a.value(Car.F_ROOF); return r != null && r == Car.ROOF_CLOSE; }
        }, bodyMs, true, true);
    }

    /** Close all when leaving (2026-12-19): the open windows, the sunroof and (2026-12-20) the sunshade, closing only, as an automation. */
    void autoCloseAll(final String name) {
        final java.util.List<int[]> steps = new java.util.ArrayList<int[]>();
        if (car.winFitted) for (int i = 0; i < 4; i++) if (car.winPos[i] == null || car.winPos[i] != Car.POS_UP) steps.add(new int[]{Car.F_WIN[i], Car.WIN_CLOSE});
        // unread (the body readings can drop out at engine off) counts as open, like the windows: closing a closed one does nothing
        if (car.roofFitted && (car.roof == null || !"Closed".equals(Car.roofText(car.roof, false)))) steps.add(new int[]{Car.F_ROOF, Car.ROOF_CLOSE});
        if (car.shadeFitted && (car.shade == null || !"Closed".equals(Car.roofText(car.shade, true)))) steps.add(new int[]{Car.F_SHADE, Car.ROOF_CLOSE});
        if (steps.isEmpty()) return;
        for (int[] st : steps) if (!allowedSetting(st[0], st[1])) { refuse(name); return; }
        L.i("control: auto " + name);
        send(name, new Op() {
            public String go(AptivBridge a) {
                for (int[] st : steps) { String e = a.sendSetting(st[0], st[1]); if (e != null) return e; sleep(PRESS_MS); }
                return null;
            }
            public boolean took(AptivBridge a) { for (int[] st : steps) if (!bodyTook(a, st[0], st[1])) return false; return true; }
        }, bodyMs, true, true);
    }

    /** Automatic seat heating stepping down (driver, 2026-12-22): the driver's seat to 2, 1 or off, at any speed; never up to 3. */
    void autoSeatLower(final String name, final int lvl) {
        if (lvl < 0 || lvl > 2 || !allowedSetting(Car.F_SEAT_HEAT_D, lvl)) { refuse(name); return; }
        L.i("control: auto " + name);
        send(name, new Op() {
            public String go(AptivBridge a) { return a.sendSetting(Car.F_SEAT_HEAT_D, lvl); }
            public boolean took(AptivBridge a) { Integer r = a.value(Car.F_SEAT_HEAT_D); return r != null && r == lvl; }
        }, verifyMs, true);
    }

    /** Auto climate's sunshade (driver's pick, 2026-12-18): closing only, at any speed (the safe direction). */
    void autoCloseShade(final String name) {
        if (!car.shadeFitted) return;
        L.i("control: auto " + name);
        send(name, new Op() {
            public String go(AptivBridge a) { return a.sendSetting(Car.F_SHADE, Car.ROOF_CLOSE); }
            public boolean took(AptivBridge a) { Integer r = a.value(Car.F_SHADE); return r != null && r == Car.ROOF_CLOSE; }
        }, bodyMs, true, true);
    }

    private void send(final String what, final Op op, final long verify, boolean auto, final boolean body) {
        if (!auto && !enabled()) { report("Controls are off", -1); return; }
        if (car.demo) { report(what + ": demo mode, nothing sent", -1); return; }
        report(what + ": sending", 0);
        if (body) bodyWaiting.incrementAndGet();
        (body ? bodyEx : ex).execute(new Runnable() { public void run() {
            if (body) bodyWaiting.decrementAndGet();
            AptivBridge a = car.aptiv;
            String err = op.go(a);
            if (err == OVERTAKEN) return;
            if (err != null) {
                L.w("control: " + what + " not sent: " + err);
                report(what + ": not sent (" + err + ")", -1);
                return;
            }
            sent++;
            L.i("control: sent " + what);
            long end = System.currentTimeMillis() + verify;
            boolean ok = op.took(a);   // often there already
            while (!ok && System.currentTimeMillis() < end) {
                try { Thread.sleep(stepMs); } catch (InterruptedException e) { return; }
                ok = op.took(a);
                if (!ok && body && bodyWaiting.get() > 0) { L.i("control: " + what + " sent, a newer one follows"); return; }
            }
            L.i("control: " + what + (ok ? " confirmed by the car" : " sent, car did not confirm in " + verify / 1000 + " s"));
            report(what + (ok ? ": car confirmed" : ": sent, car didn't confirm"), ok ? 1 : 0);
            car.climateNow();
        }});
    }

    private synchronized void report(String s, int ok) {
        if (s.contains(": close all: ")) { lastClose = s; lastCloseAt = System.currentTimeMillis(); }
        last = s; lastOk = ok; lastAt = System.currentTimeMillis(); L.i("control: " + s);
    }
}
