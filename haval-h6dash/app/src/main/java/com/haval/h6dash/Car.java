package com.haval.h6dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Everything the screens show, as one snapshot. A background thread polls the
 * car (read-only) and fills it in; NaN / null means "the car isn't reporting
 * this", and the screens show a dash instead of a number.
 */
final class Car {

    // ---- android.car property ids (verified on the H6 by haval-monitor) ----
    /** PERF_VEHICLE_SPEED_DISPLAY: listed by this unit (2026-12-01); recorded in the drive log to see if it's the cluster's figure. */
    static final int P_SPEED_DISPLAY = 291504648;
    static final int P_SPEED = 291504647, P_RPM = 291504901, P_COOLANT = 291504897, P_OIL = 291504900;
    static final int P_OUTSIDE = 291505923, P_FUEL = 291504903, P_FUEL_CAP = 291504388, P_RANGE = 291504904;
    static final int P_ODO = 291504644, P_GEAR_SEL = 289408000, P_GEAR_CUR = 289408001, P_IGN = 289408009;
    static final int P_PBRAKE = 287310850, P_NIGHT = 287310855, P_FUEL_LOW = 287310853;
    // HVAC ids as AOSP numbers them (VehiclePropertyIds): 358614275 is TEMPERATURE_SET, 358614274
    // TEMPERATURE_CURRENT, 356517120 FAN_SPEED. haval-monitor's labels were one off. On this unit the
    // AOSP layer is the sample ("Toy Vehicle") VHAL, so these are only a fallback after the Aptiv values.
    // 358614273 is not an AOSP id and the unit doesn't list it; kept in case cabin temperature shows up there.
    static final int P_CABIN = 358614273, P_TSET = 358614275, P_TCUR = 358614274, P_FAN_MIRROR = 356517120, P_FAN_DIR = 356517121;
    static final int P_HVAC_POWER = 354419984, P_AC = 354419973, P_AUTO = 354419978, P_RECIRC = 354419976;
    static final int P_DUAL = 354419977, P_DEFROST = 320865540, P_VT_DRIVER = 624959549, P_VT_PASS = 624959550;
    static final int A_HVAC = 117, A_DRIVER = 49, A_PASS = 68;

    // ---- vendor function ids (AptivCarSettingFunction, read) ----
    static final int F_TQ_FRONT = 193, F_TQ_REAR = 194, F_DIFF_FRONT = 191, F_DIFF_MID = 188, F_DIFF_REAR = 190;
    static final int F_BARO = 186, F_SOC = 225, F_DRIVE_MODE = 57, F_RE300_MODE = 294;
    /** 12 V battery: health % (226) and volts x10 (227), the car's battery sensor. */
    static final int F_BATT_SOH = 226, F_BATT_V = 227;
    // From the car's own drive settings screen (com.gwmv3.vehicle DrivingPresenter, 2026-12-16).
    static final int F_STOP_START = 52, F_STEERING = 58;
    /** This H6 (drive mode option 8): the car's mode numbers and names, in the car's screen order. */
    static final int[] MODES = { 0, 1, 6, 2, 4, 10 };
    static final String[] MODE_NAMES = { "NORMAL", "SPORT", "ECO", "SNOW", "SAND", "OFFROAD" };
    /** Steering: 2 light, 0 comfort, 1 sport (3: none picked). */
    static final int[] STEER = { 2, 0, 1 };
    static final String[] STEER_NAMES = { "Light", "Comfort", "Sport" };
    volatile Integer stopStart, steering, espMode;
    /** Stability control, as the car's Expert Mode sends it (ExpertModeActivity, function 213): 0 all on, 1 traction off, 2 all off. */
    static final int F_ESP_MODE = 213;
    static final int[] ESP = { 0, 1, 2 };
    static final String[] ESP_NAMES = { "All on", "Traction off", "All off" };
    /**
     * Expert Mode (decoded 2026-12-17 from com.gwmv3.vehicle ExpertModeActivity and systemui Vehicle):
     * the car's own Expert mode screen, after its warning, turns it on (210 = 1); only then do the
     * expert drive mode (212), steering (58) and ESP (213) take. The three presets live in
     * Settings.System, written by the car's Expert Mode screen; def_expert_mode_select is the one in use.
     */
    static final int F_EXPERT_ON = 210, F_EXPERT_DRIVE = 212;
    static final String[] EXPERT_DRIVE_NAMES = { "Standard", "Sport", "Eco" };
    static final String EXPERT_SELECT = "def_expert_mode_select";
    static String expertKey(int preset, String what) { return "def_expert_mode_" + (preset + 1) + "_" + what; }
    volatile boolean expertOn;
    volatile int expertSelect = -1;
    /** Per preset: drive (212 value), steering (58 value), ESP (213 value). */
    final int[][] expertPresets = new int[3][3];
    volatile boolean expertRead;
    static String steerName(int v) { return v == 0 ? "Comfort" : v == 1 ? "Sport" : v == 2 ? "Light" : "—"; }
    static String expertDriveName(int v) { return v >= 0 && v < 3 ? EXPERT_DRIVE_NAMES[v] : "—"; }
    static String espName(int v) { return v >= 0 && v < 3 ? ESP_NAMES[v] : "—"; }

    void readExpert() {
        if (demo) {
            expertOn = false; expertSelect = 0;
            int[][] d = {{1, 1, 1}, {0, 0, 0}, {2, 2, 0}};
            for (int i = 0; i < 3; i++) System.arraycopy(d[i], 0, expertPresets[i], 0, 3);
            expertRead = true; return;
        }
        Integer on = aptiv.live(F_EXPERT_ON);
        expertOn = on != null && on == 1;
        android.content.ContentResolver cr = ctx.getContentResolver();
        try {
            expertSelect = android.provider.Settings.System.getInt(cr, EXPERT_SELECT, 0);
            for (int i = 0; i < 3; i++) {
                expertPresets[i][0] = android.provider.Settings.System.getInt(cr, expertKey(i, "drive_mode"), 0);
                expertPresets[i][1] = android.provider.Settings.System.getInt(cr, expertKey(i, "steer_mode"), 0);
                expertPresets[i][2] = android.provider.Settings.System.getInt(cr, expertKey(i, "esp_setting"), 0);
            }
            expertRead = true;
        } catch (Throwable t) { L.w("expert presets: " + t); }
    }
    static int modeIndex(int m) { for (int i = 0; i < MODES.length; i++) if (MODES[i] == m) return i; return -1; }
    static String builtInModeName(int m) { for (int i = 0; i < MODES.length; i++) if (MODES[i] == m) return MODE_NAMES[i]; return null; }
    static String steeringName(Integer v) {
        if (v == null) return null;
        for (int i = 0; i < STEER.length; i++) if (STEER[i] == v) return STEER_NAMES[i];
        return v == 3 ? "not set" : null;
    }
    // Instrument-cluster functions GWM's own home screen reads (yyn0210/haval-launcher): fuel range in km
    // as the cluster shows it, and outside temperature as raw x 0.5 - 40.
    static final int F_CLUSTER_RANGE = 1800, F_CLUSTER_OUTSIDE = 1809;
    static final int[] F_TP = {160, 161, 162, 163}, F_TT = {164, 165, 166, 167};
    static final int F_SEAT_HEAT_D = 64, F_SEAT_HEAT_P = 65, F_SEAT_VENT_D = 66, F_SEAT_VENT_P = 67, F_WHEEL_HEAT = 149;
    // HVAC function ids (AptivCarHvacFunction, read)
    static final int H_AC = 2, H_AUTO = 3, H_RECIRC = 4, H_DUAL = 5, H_POWER = 7, H_FRONT_DEF = 10, H_REAR_DEF = 11;
    static final int H_T_DRIVER = 38, H_T_PASS = 39, H_FAN = 40;
    // Second set read by the stock GWM launcher on another H6 (yyn0210/haval-launcher):
    // 16/17 = setpoint x10 (160..320), 18 = fan 0..7. Used only when 38/39/40 give nothing.
    static final int H_T10_DRIVER = 16, H_T10_PASS = 17, H_FAN8 = 18;
    // Press/release buttons the car's own climate screen uses (2026-12-16, com.gwmv3.vehicle HvacPresenter).
    static final int H_FAN_UP = 36, H_FAN_DOWN = 37;
    // Exact temperature (tenths) in one call: FUNCTION_HVAC_VR_* in this car's library, the
    // functions its voice control uses. Read back at 16/17 (driver's yes, 2026-12-22).
    static final int H_VR_T_DRIVER = 80, H_VR_T_PASS = 81;
    static final int H_AIRFLOW = 19;   // FINDINGS: fan direction. Read back as 0 face, 1 face+feet, 2 feet, 3 feet+screen, 4 screen, 7 auto

    // ---- snapshot (written by the poll thread, read by the UI) ----
    volatile double speedKmh = Double.NaN, rpm = Double.NaN, outsideC = Double.NaN, cabinC = Double.NaN;
    /** Outside temperature by source, to compare: the car's sensor value, the engine ECU (OBD), the standard property. */
    volatile double outsideCar = Double.NaN, outsideEcu = Double.NaN, outsideStd = Double.NaN;
    volatile double fuelPct = Double.NaN, rangeKm = Double.NaN, odoKm = Double.NaN;
    /** The car's speed number before scaling, and the display-speed property, both for the drive log. */
    volatile double speedRaw = Double.NaN, speedDisplayRaw = Double.NaN;
    volatile int airflow = -1;
    volatile double frontTq = Double.NaN, rearTq = Double.NaN, baroKpa = Double.NaN, soc = Double.NaN;
    /** Media volume (the car's knob volume) and its top, from the car's audio service. */
    volatile Integer mediaVol;
    volatile int mediaVolMax = -1;
    /** 12 V battery volts and health % from the car's battery sensor. */
    volatile double battV = Double.NaN, battSoh = Double.NaN;
    /** Steering wheel angle, degrees, + right / - left (STEER_WHEEL_ANGLE_VIP), NaN unknown. */
    volatile double steerDeg = Double.NaN;
    /** Set when the battery sagged with the engine off (volts, when); cleared once it's charging again. */
    volatile double battLowV = Double.NaN;
    volatile long battLowAt;
    final double[] slot = {Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    final boolean[] slotMapped = new boolean[6];
    private boolean coolantSeen;   // built-in coolant prop answered at least once
    final double[] tyreBar = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    final double[] tyreC = {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    final int[] tyreRaw = new int[4];
    volatile int gearSel = -1, gearCur = -1, ignition = -1, driveMode = -1, powerMode = -1;
    static final int P_V_POWER_MODE = 0x21403013;
    /** Bytes: power mode, the one before, engine state (0 off, 1 cranking, 2 running), start state (car logs, 2026-12-16..19). */
    static final int P_V_ENGINE_STATE = 0x2170385e;
    /** The cluster's answer to a theme request: sequence and theme (two bytes each, low first), then the result. */
    static final int P_V_CLUSTER_THEME = 0x21709c37;
    /**
     * Whether the engine has been started since the car was switched on (start state 1); null when unreadable. Stays
     * true while auto stop-start has it stopped. Power mode alone can't tell: it goes back to "on" about 2 s after
     * switching off, and is "on" for as long as the driver sits there before starting.
     */
    volatile Boolean engineStarted;
    static Boolean engineStarted(byte[] b) { return b == null || b.length < 4 || b[0] < 0 || b[0] > 7 ? null : b[3] == 1; }
    volatile Integer parkBrake, night, fuelLow, diffFront, diffMid, diffRear;
    // climate
    volatile Integer hvacPower, ac, auto, recirc, dual, frontDef, rearDef;
    volatile double tDriver = Double.NaN, tPass = Double.NaN, fan = Double.NaN;
    /** The car's own set-temperature steps (fn 38/39), which Controls steps up and down. */
    volatile Integer tIdxDriver, tIdxPass;
    final Controls controls = new Controls(this);
    final QuickClimate quick = new QuickClimate(this);   // the header's temperature and fan
    volatile NowPlaying music;                           // the header's now playing (set by MainActivity)
    DriveLog driveLog;
    private volatile boolean climateDirty;
    /** Read the climate again on the next tick (after a control, so the tab catches up at once). */
    void climateNow() { climateDirty = true; }
    volatile Integer seatHeatD, seatHeatP, seatVentD, seatVentP, wheelHeat;
    /** False once the car says the feature isn't fitted (its state word: NOT_EXIST). This H6 has
     *  neither seat ventilation nor a heated wheel (logs of 2026-12-01 and 2026-12-15). */
    volatile boolean ventFitted, wheelHeatFitted;
    /** Kept once the car has shown seat ventilation running: this car has it. */
    static final String K_VENT_SEEN = "seat.ventSeen";
    // phone-style sensors
    volatile double altM = Double.NaN, headingDeg = Double.NaN, gpsSpeedKmh = Double.NaN;
    volatile double pitch = Double.NaN, roll = Double.NaN;
    /** Engine detail from the OBD dongle only (the head unit doesn't share these): %, %, g/s, L/h. */
    volatile double engLoad = Double.NaN, throttle = Double.NaN, airGs = Double.NaN, fuelLh = Double.NaN;
    /** True when fuelLh is worked out from airflow rather than read from the engine's own fuel rate. */
    volatile boolean fuelFromAir;
    /** Largest pitch / roll seen since the last "Set level here" (either direction). */
    volatile double maxPitch = Double.NaN, maxRoll = Double.NaN;
    volatile boolean tiltSensor, gpsFix;
    /** GPS position (kept in memory; only the logbook, rounded, and the track recorder store it). */
    volatile double lat = Double.NaN, lon = Double.NaN;
    volatile long fixAt;

    // ------------------------------------------------------------------ G-meter (2026-12-17)
    /**
     * The car's acceleration in g: along (speeding up positive) from the change in speed over the last
     * second; across (turning right positive) from speed x how fast the GPS heading turns. Neither needs
     * to know how the head unit's sensor is mounted.
     */
    volatile double gLon = Double.NaN, gLat = Double.NaN;
    /** Peaks since Reset peaks: braking, speeding up, push to the left, push to the right (g). */
    final double[] gPeak = new double[4];
    private final double[] spV = new double[8];
    private final long[] spT = new long[8];
    private int spN;
    private double lastBearing = Double.NaN;
    private long lastBearingAt, latAt;

    void gStep(long now, double v) {
        if (Double.isNaN(v)) { gLon = Double.NaN; return; }
        spV[spN % 8] = v; spT[spN % 8] = now; spN++;
        int n = Math.min(spN, 8);
        int oldest = -1;
        for (int k = 0; k < n; k++) {
            int i = (spN - 1 - k) % 8;
            if (now - spT[i] >= 450 && now - spT[i] <= 1500) { oldest = i; break; }
        }
        if (oldest >= 0) {
            double a = (v - spV[oldest]) / 3.6 / ((now - spT[oldest]) / 1000.0) / 9.81;
            a = clamp(a, -1.5, 1.5);
            gLon = Double.isNaN(gLon) ? a : gLon + 0.6 * (a - gLon);
        }
        if (now - latAt > 3000 && now - wheelLatAt > 3000) gLat = v < 5 ? 0 : Double.NaN;
        if (!Double.isNaN(gLon) && v > 3) {
            gPeak[0] = Math.max(gPeak[0], -gLon); gPeak[1] = Math.max(gPeak[1], gLon);
        }
    }

    /** On each GPS fix with a heading: turning rate x speed. */
    void gTurn(long now, double bearing, double kmh) {
        // the rear wheel speeds give a better reading; GPS only stands in without them
        if (now - wheelLatAt < 3000) { lastBearing = bearing; lastBearingAt = now; return; }
        if (!Double.isNaN(lastBearing) && kmh > 10 && now - lastBearingAt < 3000 && now > lastBearingAt) {
            double rate = Math.toRadians(wrap(bearing - lastBearing)) / ((now - lastBearingAt) / 1000.0);
            double g = clamp(kmh / 3.6 * rate / 9.81, -1.5, 1.5);
            gLat = Double.isNaN(gLat) ? g : gLat + 0.6 * (g - gLat);
            latAt = now;
            if (g < 0) gPeak[2] = Math.max(gPeak[2], -g); else gPeak[3] = Math.max(gPeak[3], g);
        }
        lastBearing = bearing; lastBearingAt = now;
    }

    // ------------------------------------------------------------------ engine start, tilt alarm (2026-12-17)
    /** When the engine last started with the car standing (0: not this run), for the start-up card. */
    volatile long engineOnAt;
    private boolean engineWasOn;
    static final String K_TILT_ALARM = "tilt.alarm", K_TILT_SOUND = "tilt.sound", K_PITCH_LIMIT = "tilt.pitch", K_ROLL_LIMIT = "tilt.roll";
    static final int PITCH_DEF = 30, ROLL_DEF = 25, WARN_MARGIN = 5;
    /** 0 fine, 1 getting close (within 5 degrees), 2 at or past the limit. */
    volatile int tiltAlarm;
    volatile String tiltAlarmText = "";
    private int overTicks;

    boolean tiltAlarmOn() { return prefs.getBoolean(K_TILT_ALARM, true); }
    int pitchLimit() { return prefs.getInt(K_PITCH_LIMIT, PITCH_DEF); }
    int rollLimit() { return prefs.getInt(K_ROLL_LIMIT, ROLL_DEF); }

    /** Pitch or roll near or past the driver's limits, at crawling speeds, once level is known. */
    void tiltAlarmStep() {
        double p = pitch, r = roll, v = speedKmh;
        if (!tiltAlarmOn() || !tiltSensor || !levelKnown() || Double.isNaN(p) || Double.isNaN(r) || (!Double.isNaN(v) && v > 40)) {
            tiltAlarm = 0; overTicks = 0; return;
        }
        double ap = Math.abs(p), ar = Math.abs(r);
        int pl = pitchLimit(), rl = rollLimit();
        boolean over = ap >= pl || ar >= rl, near = ap >= pl - WARN_MARGIN || ar >= rl - WARN_MARGIN;
        overTicks = over ? overTicks + 1 : 0;
        int lvl = over && overTicks >= 2 ? 2 : near ? 1 : 0;   // past the limit for half a second
        boolean rollWorse = ar / rl >= ap / pl;
        tiltAlarmText = lvl == 0 ? "" : rollWorse
                ? String.format(Locale.US, "ROLL %.0f° %s (limit %d°)", ar, r > 0 ? "left side down" : "right side down", rl)
                : String.format(Locale.US, "PITCH %.0f° %s (limit %d°)", ap, p > 0 ? "nose up" : "nose down", pl);
        tiltAlarm = lvl;
    }
    /** GPS detail, read the same way the car's Engineering Mode does (gps provider + NMEA + GNSS status). */
    volatile boolean gpsProvider, gpsEnabled, altIsMsl, gpsDenied;
    volatile int satsUsed = -1, satsSeen = -1;
    volatile long lastFixMs;

    volatile boolean demo;
    final CarBridge bridge;
    /** OBD backup through a Bluetooth ELM327 dongle, when one has been chosen. */
    final Obd obd;
    private boolean oilObd;
    /** Tests put a fake dongle here before the app starts. */
    static Obd.Connector obdForTests;
    /** Which gauges currently come from the OBD dongle. */
    final boolean[] slotObd = new boolean[Slots.KEYS.length];
    final AptivBridge aptiv;
    final ThemeBridge themes;
    private final Context ctx;
    Context context() { return ctx; }
    final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Runnable> listeners = new ArrayList<Runnable>();
    private volatile boolean running;
    private Thread poller;
    private long tick;
    /** The tab on screen (MainActivity sets it). Values only that tab shows are read less often elsewhere. */
    volatile int tab = 0;
    static final int TAB_DRIVE = 0, TAB_TRAIL = 2, TAB_CLIMATE = 3, TAB_PERF = 6, TAB_CABIN = 7, TAB_HEALTH = 12, TAB_FUEL = 13, TAB_RUN = 14, TAB_ROAD = 15, TAB_SERVICE = 16, TAB_AUTOCLIM = 17, TAB_HOME = 18;
    private volatile long lastData;

    Car(Context c) {
        ctx = c.getApplicationContext();
        bridge = new CarBridge(ctx);
        aptiv = new AptivBridge(ctx);
        themes = new ThemeBridge(ctx);
        prefs = ctx.getSharedPreferences("h6dash", Context.MODE_PRIVATE);
        cluster = new ClusterBridge(ctx);
        fuelSense.load(prefs);
        Auto.defaults(prefs);
        autoNight.shown = prefs.getBoolean(K_NIGHT_LAST, false);   // start in the look shown last
        L.load(prefs);
        // "Invert pitch" was a switch on top of the learned forward direction. Since forward stopped flipping
        // between sessions (2026-12-17), the old switch just turned a right reading wrong: drop it once.
        if (!prefs.getBoolean("tilt.v2", false))
            prefs.edit().remove("invert.pitch").putBoolean("tilt.v2", true).apply();
        demo = prefs.getBoolean("demo", false);
        speedUnit = prefs.getInt("speed.unit", 0);
        rangeInM = prefs.getBoolean("range.m", false);
        for (Trip t : trips) t.load(prefs);
        demoTrips();
        sprint.load(prefs);
        driveLog = new DriveLog(ctx);
        peaks.since = System.currentTimeMillis();
        demoPerf();
        obd = new Obd(obdForTests != null ? obdForTests : new Obd.BtConnector());
        obd.use(prefs.getString("obd.addr", null));
    }

    String obdName() { return prefs.getString("obd.name", null); }

    /** Use this dongle from now on (null: none). */
    void setObd(String addr, String name) {
        SharedPreferences.Editor e = prefs.edit();
        if (addr == null) e.remove("obd.addr").remove("obd.name"); else e.putString("obd.addr", addr).putString("obd.name", name);
        e.apply();
        obd.use(addr);
    }

    // ------------------------------------------------------------------ trips
    // Worked out in the app from odometer, speed and fuel level (see Trip). "This drive" starts again when
    // the ignition comes on or after 30 minutes without the app running; "This tank" when the gauge jumps up
    // by 8% or more while parked; "Trip A" only when the driver resets it.
    static final int TRIP_DRIVE = 0, TRIP_TANK = 1, TRIP_A = 2;
    final Trip[] trips = {new Trip("drive"), new Trip("tank"), new Trip("a")};
    private final Trip[] demo3 = {new Trip("demo.drive"), new Trip("demo.tank"), new Trip("demo.a")};
    // From the engine ECU over the dongle (GWM mode 22). FUEL_LEVEL is a placeholder on this H6 (it reads
    // the tank capacity), and the car gives no range: litres from the ECU fill both.
    volatile double fuelL = Double.NaN, boostTgtBar = Double.NaN, wastegatePct = Double.NaN, knockMax = Double.NaN,
            misfires = Double.NaN, acKpa = Double.NaN, per100Used = Double.NaN;
    volatile boolean fuelObd, rangeEst;
    /** Used for range until this tank has enough driving to learn the car's own consumption. */
    static final double DEFAULT_PER100 = 13;
    /** L/100 km over the last few hundred km of logbook drives (set by the logbook), NaN until known. */
    volatile double recentPer100 = Double.NaN;

    private void readGwm() {
        if (demo) { fuelObd = false; return; }
        fuelL = sane(obd.gwm(Elm.G_FUEL_L), 0, 200);
        fuelObd = !Double.isNaN(fuelL);
        if (!fuelObd) fuelL = headFuelL;          // the head unit's own litres (vendor 0x21701819)
        boolean haveL = !Double.isNaN(fuelL);
        if (haveL) fuelPct = Math.min(100, fuelL / tankL * 100);
        Trip t = trips[TRIP_TANK];
        double km = t.km(), used = t.litres(tankL);
        per100Used = km >= 30 && used >= 2 ? sane(used / km * 100, 3, 40) : Double.NaN;
        if (haveL && Double.isNaN(clusterRangeKm(aptiv.live(F_CLUSTER_RANGE)))) {
            // this tank's own consumption once it has 30 km; before that, the last few hundred km of drives
            double recent = Double.isNaN(per100Used) ? recentPer100 : Double.NaN;
            rangeEst = Double.isNaN(per100Used) && Double.isNaN(recent);
            rangeKm = fuelL * 100 / (!Double.isNaN(per100Used) ? per100Used : !Double.isNaN(recent) ? recent : DEFAULT_PER100);
        } else rangeEst = false;
        double tg = obd.gwm(Elm.G_BOOST_TGT), baro = !Double.isNaN(baroKpa) ? baroKpa : obd.value(Elm.PID_BARO);
        if (Double.isNaN(baro)) baro = 100;
        boostTgtBar = Double.isNaN(tg) ? Double.NaN : sane((tg - baro) / 100, -1.2, 3.5);
        wastegatePct = sane(obd.gwm(Elm.G_WASTEGATE), 0, 110);
        double k = Double.NaN;
        for (String id : Elm.G_KNOCK) { double v = obd.gwm(id); if (!Double.isNaN(v) && (Double.isNaN(k) || Math.abs(v) > Math.abs(k))) k = v; }
        knockMax = k;
        misfires = obd.gwm(Elm.G_MISFIRES);
        acKpa = sane(obd.gwm(Elm.G_AC), 0, 4000);
    }

    // ---- vendor properties decoded from aptiv.support.car with baksmali (2026-12-17); bytes are little-endian.
    /** APTIV_OUTSIDE_TEMPERATURE (aptiv.support.car AptivCarHvac.getOutsideTemp): raw x 0.5 - 40, 254/255 invalid. */
    static final String K_FUEL_LITRES = "fuel.litresSeen";
    static final int P_V_OUTSIDE = 0x21402039, A_V_OUTSIDE = 0x1000000;
    static final int P_V_FUEL = 0x21701819, P_V_SERVICE = 0x2170181c, P_V_OVERDUE = 0x2170181d;
    /** Litres from the head unit (int x 1e-6), NaN when absent. */
    volatile double headFuelL = Double.NaN;
    /** Service due in km, and km past due; null when the car doesn't say. */
    volatile Integer serviceKm, overdueKm;

    static long le(byte[] b, int n) {
        if (b == null || b.length == 0) return Long.MIN_VALUE;
        long v = 0;
        for (int i = Math.min(n, b.length) - 1; i >= 0; i--) v = (v << 8) | (b[i] & 0xFF);
        return v;
    }
    static String hex(byte[] b) {
        if (b == null) return "-";
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.length() == 0 ? "-" : s.toString();
    }
    private byte[] bytes(int id) { Object o = bridge.get(id, 0); return o instanceof byte[] ? (byte[]) o : null; }

    /** Every 5 s: fuel and service distance. (Aptiv's "gearbox/engine oil" getters read RE300 hybrid frames: not on this car.) */
    /** Seat belts (0x2170181f), found in the recordings: byte 0 the driver's, byte 1 the front passenger's; 1 = not fastened. */
    static final int P_V_BELTS = 0x2170181f, P_V_TANK_MAIN = 0x21701817, P_V_TANK_SECOND = 0x21701818;
    /** Bit 0: driver not belted, bit 1: passenger (someone sits there) not belted; null when unread. */
    volatile Integer beltsOff;
    static Integer beltsOff(byte[] b) { return b == null || b.length < 2 || (b[0] | b[1]) >> 1 != 0 ? null : b[0] | b[1] << 1; }
    /** The tank's own two sensors (FuelSense). */
    final FuelSense fuelSense = new FuelSense();
    private double senseKmh = Double.NaN;
    /** Litres with tenths from the sensors, NaN until learned. */
    volatile double fuelFine = Double.NaN;
    private void readTank() {
        double v = speedKmh;
        boolean steady = !Double.isNaN(v) && (v < 1 || Math.abs(v - senseKmh) < 3);
        senseKmh = v;
        int had = fuelSense.pairs.size();
        fuelSense.add(FuelSense.raw(bytes(P_V_TANK_MAIN)), FuelSense.raw(bytes(P_V_TANK_SECOND)), headFuelL, steady);
        if (fuelSense.pairs.size() != had || had == FuelSense.KEEP) fuelSense.save(prefs);
        fuelFine = fuelSense.litres(headFuelL);
    }
    /** The instrument cluster and HUD (sends only through Controls). */
    final ClusterBridge cluster;
    private final ClusterGuide clusterGuide = new ClusterGuide();

    void readVendorProps() {
        if (demo) { headFuelL = 16.0; serviceKm = 14146; return; }
        byte[] f = bytes(P_V_FUEL), sv = bytes(P_V_SERVICE), od = bytes(P_V_OVERDUE);
        headFuelL = fuelLitres(le(f, 4));
        readTank();
        if (!Double.isNaN(headFuelL) && !prefs.getBoolean(K_FUEL_LITRES, false)) prefs.edit().putBoolean(K_FUEL_LITRES, true).apply();
        long s = le(sv, 4), d = le(od, 4);
        overdueKm = d <= 0 || d > 100000 ? null : Integer.valueOf((int) d);
        serviceKm = serviceFrom(s, overdueKm != null, odoKm);
    }

    static final String K_SVC_KM = "svc.km", K_SVC_ODO = "svc.odo";

    /**
     * The car sends its service countdown now and then (an on-change value): until it does after a start,
     * reading it gives 0 (driver, 2026-12-20: "km to service shows 0 now"). So the last real reading is kept
     * with the odometer at the time, and a 0 without "overdue" counts down from that instead.
     */
    Integer serviceFrom(long s, boolean overdue, double odo) {
        if (s < 0 || s > 100000) return null;
        if (s > 0) {
            if (!Double.isNaN(odo) && (prefs.getInt(K_SVC_KM, -1) != (int) s))
                prefs.edit().putInt(K_SVC_KM, (int) s).putFloat(K_SVC_ODO, (float) odo).apply();
            return (int) s;
        }
        if (overdue) return 0;
        int km = prefs.getInt(K_SVC_KM, -1);
        float at = prefs.getFloat(K_SVC_ODO, Float.NaN);
        if (km <= 0 || Float.isNaN(at) || Double.isNaN(odo)) return null;   // nothing known yet: "not reported"
        long left = Math.round(km - Math.max(0, odo - at));
        return left > 0 ? Integer.valueOf((int) left) : 0;
    }
    static double fuelLitres(long raw) { return raw == Long.MIN_VALUE || raw <= 0 ? Double.NaN : sane(raw * 1e-6, 0.5, 200); }

    volatile double tankL = 61;            // litres; INFO_FUEL_CAPACITY when the car gives it
    volatile boolean tankAssumed = true;   // true: the 61 L of a 2021 H6, not read from the car
    private long lastTripStep, lastTripSave;
    private int lastIgn = -1;

    Trip[] trips() { return demo ? demo3 : trips; }

    // ------------------------------------------------------------------ perf (acceleration timer, peaks)
    final Sprint sprint = new Sprint();
    final Sprint.Peaks peaks = new Sprint.Peaks();
    private final Sprint demoSprint = new Sprint();
    private final Sprint.Peaks demoPeaks = new Sprint.Peaks();
    Sprint sprint() { return demo ? demoSprint : sprint; }
    Sprint.Peaks peaks() { return demo ? demoPeaks : peaks; }

    private void demoPerf() {
        long now = System.currentTimeMillis();
        double[][] v = {{4.1, 3.9}, {8.3, 7.9}, {5.6, 5.6}};
        for (int i = 0; i < 3; i++) { demoSprint.last[i] = v[i][0]; demoSprint.best[i] = v[i][1]; demoSprint.lastAt[i] = now - 600000; }
        demoSprint.lastWasBest[2] = true;
        demoPeaks.note(147, 5420, 1.12, 96, 108, 52);
        demoPeaks.since = now - 41 * 60000L;
    }

    /** Start the peaks again (the driver's Reset button). */
    void resetPeaks() { java.util.Arrays.fill(gPeak, 0); if (!demo) peaks.reset(System.currentTimeMillis()); }
    void resetSprintBest() {
        if (demo) return;
        sprint.resetBest();
        SharedPreferences.Editor e = prefs.edit(); sprint.save(e); e.apply();
    }

    /** L/100 km from fuel flow (L/h) and speed, or NaN when too slow for it to mean anything. */
    static double litresPer100(double fuelLh, double kmh) {
        if (Double.isNaN(fuelLh) || Double.isNaN(kmh) || kmh < 5 || fuelLh < 0) return Double.NaN;
        return sane(fuelLh / kmh * 100.0, 0, 99);
    }

    private void readEngine() {
        engLoad = sane(obd.value(Elm.PID_LOAD), 0, 100);
        throttle = sane(obd.value(Elm.PID_THROTTLE), 0, 100);
        airGs = sane(obd.value(Elm.PID_MAF), 0, 655);
        double rate = sane(obd.value(Elm.PID_FUEL_RATE), 0, 100);
        fuelFromAir = Double.isNaN(rate);
        double air = airGs;
        // no airflow sensor on this H6: work the air out from the engine computer's load (or boost and intake air)
        if (Double.isNaN(air) && fuelFromAir)
            air = Elm.airFromEngine(engLoad, obd.value(Elm.PID_MAP), obd.value(Elm.PID_INTAKE), Double.isNaN(rpm) ? obd.value(Elm.PID_RPM) : rpm);
        fuelLh = fuelFromAir ? sane(Elm.litresPerHourFromAir(air), 0, 100) : rate;
    }

    private void demoTrips() {
        long now = System.currentTimeMillis();
        double[][] v = {{38.6, 41 * 60, 2.9}, {412, 6.4 * 3600, 47}, {1873, 31 * 3600, 205}};
        for (int i = 0; i < 3; i++) {
            Trip t = demo3[i];
            t.reset(now - (long) (v[i][1] * 1000 * 1.2), 38412 - v[i][0], 64 + v[i][2] / 0.61);
            t.odoKm = v[i][0]; t.integKm = v[i][0]; t.driveSec = v[i][1]; t.fuelUsedPct = v[i][2] / 0.61;
        }
    }

    /** Tank size in litres from INFO_FUEL_CAPACITY (ml in AOSP, litres on some firmware). */
    static double tankLitres(double cap) {
        if (Double.isNaN(cap) || cap <= 0) return Double.NaN;
        if (cap >= 20000 && cap <= 150000) return cap / 1000.0;
        if (cap >= 20 && cap <= 150) return cap;
        return Double.NaN;
    }

    void resetTrip(int i) {
        if (demo || i < 0 || i > 2) return;
        trips[i].reset(System.currentTimeMillis(), odoKm, fuelPct);
        saveTrips();
    }

    private void saveTrips() {
        SharedPreferences.Editor e = prefs.edit();
        for (Trip t : trips) t.save(e);
        e.apply();
        lastTripSave = System.currentTimeMillis();
    }

    // Fuel used, for trips and the logbook (2026-12-17): the tank sender swings with the fuel sloshing
    // (a 6 km drive read 3 L). Counting every drop counted the slosh again and again, so usage is
    // counted from the level smoothed over about two minutes while moving (20 s while standing, so a
    // fill-up still shows soon). Refuels are still spotted from the raw level.
    static final double FUEL_TAU_MOVING_S = 120, FUEL_TAU_STANDING_S = 20;
    volatile double fuelPctSmooth = Double.NaN, fuelLSmooth = Double.NaN;
    private long fuelSmoothAt;

    /**
     * After a break in the readings (the screen was away, CarPlay in front) the smoothed level is old: it starts again
     * from the average of FUEL_HOLD_MS of fresh readings, and nothing is counted until then (2026-12-22).
     */
    static final long FUEL_GAP_MS = 60000, FUEL_HOLD_MS = 20000;
    private long fuelHoldUntil;
    private double holdPct, holdL; private int holdN;
    private boolean fuelHeld(long now) { return now < fuelHoldUntil; }

    void smoothFuel(long now) {
        if (now - fuelSmoothAt < 500) return;
        if (fuelSmoothAt != 0 && now - fuelSmoothAt > FUEL_GAP_MS) { fuelHoldUntil = now + FUEL_HOLD_MS; holdPct = holdL = 0; holdN = 0; }
        if (fuelHeld(now) && !Double.isNaN(fuelPct) && !Double.isNaN(fuelL)) {
            holdPct += fuelPct; holdL += fuelL; holdN++;
            fuelPctSmooth = holdPct / holdN; fuelLSmooth = holdL / holdN; fuelSmoothAt = now;
            return;
        }
        double dt = fuelSmoothAt == 0 ? 0 : Math.min(10, (now - fuelSmoothAt) / 1000.0);
        fuelSmoothAt = now;
        boolean moving = !Double.isNaN(speedKmh) && speedKmh > 3;
        double k = 1 - Math.exp(-dt / (moving ? FUEL_TAU_MOVING_S : FUEL_TAU_STANDING_S));
        // A jump far bigger than slosh is a different reading or a fill-up, not fuel being used:
        // snap to it instead of drifting there (a drift from a wrong first reading of 96 % down to the
        // real 16 % was counted as 48 L used while parked, 2026-12-17).
        double gapPct = moving ? 10 : 4;
        if (!Double.isNaN(fuelPct) && !Double.isNaN(fuelPctSmooth) && Math.abs(fuelPct - fuelPctSmooth) > gapPct) fuelPctSmooth = fuelPct;
        else fuelPctSmooth = ema(fuelPctSmooth, fuelPct, k);
        if (!Double.isNaN(fuelL) && !Double.isNaN(fuelLSmooth) && Math.abs(fuelL - fuelLSmooth) > (moving ? 6 : 2.5)) fuelLSmooth = fuelL;
        else fuelLSmooth = ema(fuelLSmooth, fuelL, k);
    }
    static double ema(double cur, double v, double k) {
        if (Double.isNaN(v)) return cur;
        return Double.isNaN(cur) ? v : cur + k * (v - cur);
    }

    /**
     * The fuel reading can be trusted (driver, 2026-12-19: the fill-up prompt kept coming up, parked at
     * home). At each app start the first readings came from the standard fuel property (100 %) before the
     * head unit's own litres arrived (28 %): every restart looked like a fill-up. So fuel counts only from
     * 2 minutes after the app starts, with the litres reading in. A real fill-up while the screen was off
     * still shows then: the tank trip compares with the level saved before.
     */
    long bornAt = System.currentTimeMillis();   // tests move it back
    static final long FUEL_SETTLE_MS = 120000;
    private boolean fuelWasSettled;
    boolean fuelSettled(long now) { return demo || (fuelTrusted(now) && !fuelHeld(now)); }
    private boolean fuelTrusted(long now) { return now - bornAt >= FUEL_SETTLE_MS && !Double.isNaN(fuelL); }

    /**
     * When the drive now going began: engine on after a minute or more off (this car sends no ignition, so "This drive"
     * only started again with the app; 2026-12-22). Shared by the screen's car and the background one.
     */
    static final long DRIVE_OFF_MS = 60000;
    private static long offSince, driveFrom;
    static synchronized void resetDriveClock() { offSince = driveFrom = 0; }
    private static synchronized long driveClock(Car c, long now) {
        if (Auto.knownOff(c)) { if (offSince == 0) offSince = now; }
        else if (offSince != 0 && Auto.running(c)) { if (now - offSince >= DRIVE_OFF_MS) driveFrom = now; offSince = 0; }
        return driveFrom;
    }

    /** Once a second with live data. */
    void stepTrips(long now) {
        if (!Auto.owns(this)) return;   // one car at a time: the screen's, or the background one while it's away
        long from = driveClock(this, now);
        boolean trusted = fuelTrusted(now);
        if (trusted && !fuelWasSettled) { fuelLSmooth = fuelL; fuelPctSmooth = fuelPct; }   // start the smoothing from the trusted value
        fuelWasSettled = trusted;
        smoothFuel(now);
        boolean settled = fuelSettled(now);
        double odo = odoKm, fuel = settled ? fuelPctSmooth : Double.NaN, sp = speedKmh;
        boolean haveAny = !Double.isNaN(odo) || !Double.isNaN(sp);
        if (!haveAny) return;
        Trip drive = trips[TRIP_DRIVE], tank = trips[TRIP_TANK], a = trips[TRIP_A];
        int ign = ignition;
        boolean ignOn = ign >= 4, ignWasOff = lastIgn >= 0 && lastIgn <= 3;
        // first data since the app started: carry on only if this drive was still going a moment ago
        if (lastTripStep == 0 && (drive.startedAt == 0 || now - drive.updatedAt > 30 * 60000L || now < drive.updatedAt)) drive.reset(now, odo, fuel);
        else if (ignOn && ignWasOff) drive.reset(now, odo, fuel);
        else if (from > drive.startedAt) drive.reset(now, odo, fuel);
        if (tank.startedAt == 0) tank.reset(now, odo, fuel);
        else if (trusted && !Double.isNaN(fuelPct) && !Double.isNaN(tank.lastFuel) && fuelPct - tank.lastFuel >= 8 && (Double.isNaN(sp) || sp < 3)) {
            tank.reset(now, odo, fuelPct);
            fuelPctSmooth = fuelPct; fuel = fuelPct;   // start the smoothing again from the full tank
            L.i("trip: refuel seen, " + Math.round(fuel) + "% now");
        }
        if (a.startedAt == 0) a.reset(now, odo, fuel);
        if (ign >= 0) lastIgn = ign;
        double dt = lastTripStep == 0 ? 0 : (now - lastTripStep) / 1000.0;
        lastTripStep = now;
        double flowLh = !Double.isNaN(rpm) && rpm > 300 ? fuelLh : Double.NaN;   // engine running and the dongle reading
        for (Trip t : trips) t.step(now, dt, sp, odo, fuel, flowLh);
        if (now - lastTripSave > 10000) saveTrips();
    }

    /** Called when the screen stops: keep the trips. */
    void saveTripsNow() { if (lastTripStep != 0) saveTrips(); }

    void addListener(Runnable r) { listeners.add(r); }

    /** LIVE when the car service answered recently, DEMO when demo data is on, otherwise NO DATA. */
    String sourceLabel() {
        if (demo) return "DEMO";
        if (bridge.isConnected() || aptiv.ready()) return System.currentTimeMillis() - lastData < 5000 ? "LIVE" : "WAITING";
        return "NO DATA";
    }

    void setDemo(boolean on) {
        demo = on; prefs.edit().putBoolean("demo", on).apply();
        if (running) { if (on) obd.stop(); else obd.start(); }
    }

    // ------------------------------------------------------------------ polling
    private volatile int gen;

    void start() {
        Auto.claim(this);
        if (running) return;
        if (!demo) for (Trip t : trips) t.load(prefs);   // the background car counted while this one was away
        running = true;
        synchronized (this) {   // coming back to the screen gives a missing service three fresh tries
            if (bridgeTries >= 3 && !bridge.isConnected()) bridgeTries = 0;
            if (aptivTries >= 3 && !aptiv.ready()) aptivTries = 0;
            lastTry = 0;
        }
        final int g = ++gen;
        poller = new Thread(new Runnable() { public void run() { loop(g); } }, "h6dash-poll");
        poller.setDaemon(true);
        poller.start();
        if (!demo && !quiet) {
            Thread w = new Thread(new Runnable() { public void run() { watch(g); } }, "h6dash-watch"); w.setDaemon(true); w.start();
            Thread f = new Thread(new Runnable() { public void run() { fast(g); } }, "h6dash-fast"); f.setDaemon(true); f.start();
        }
        if (!demo && !quiet) obd.start();
    }

    void stop() {
        // Not when the other car has taken the trips over, nor on a second stop (screen destroyed later): old figures by then.
        if (running && Auto.owns(this)) saveTripsNow();
        Auto.release(this); running = false; if (poller != null) poller.interrupt(); obd.stop(); if (!quiet) driveLog.flush();
    }

    /**
     * The background automations' car (AutoService): reads, trips and the automations only. No OBD dongle,
     * no drive log, so it never competes with the screen's car.
     */
    volatile boolean quiet;
    void startQuiet() { quiet = true; start(); }

    /** Activity gone: let go of the car service binding (the vendor clients have no public release). */
    void release() { stop(); bridge.disconnect(); }

    // Connection attempts: the first runs at once; if the car service or the vendor
    // API didn't come up (e.g. the screen was left mid-bind, or the service was
    // still starting after ignition), try again every 10 s, at most 3 times each.
    private int bridgeTries, aptivTries;
    private long lastTry;

    private synchronized void ensureConnected() {
        long now = System.currentTimeMillis();
        if (aptiv.ready() && aptiv.lost()) {
            aptiv.drop();
            aptivTries = 0;
            lastTry = 0;
            L.i(aptiv.status());
        }
        boolean needBridge = !bridge.isConnected() && bridgeTries < 3;
        boolean needAptiv = !aptiv.ready() && aptivTries < 3;
        if (!needBridge && !needAptiv) return;
        if (lastTry != 0 && now - lastTry < 10000) return;
        lastTry = now;
        if (needBridge) {
            bridgeTries++;
            String st = bridge.connect();
            L.i(st);
            if (st.contains("not on this device")) bridgeTries = 3;   // nothing to retry
            notifyUi();
        }
        if (needAptiv) {
            aptivTries++;
            String st = aptiv.connect();
            if (!demo) themes.connect();
            L.i(st);
            if (st.contains("not on this device")) aptivTries = 3;
            notifyUi();
        }
    }

    /**
     * Watchdog (driver, 2026-12-19: "speed randomly freezes"). Logs, at most every 10 s, what stopped:
     * the reading loop stuck (with where it is stuck), the screen not drawing while in front, or the
     * car's speed holding still while the GPS says it changed.
     */
    private volatile long tickStart;
    private long speedSameSince, watchLogAt;
    private double speedLast = Double.NaN;
    private void watch(int g) {
        while (running && g == gen) {
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
            long now = System.currentTimeMillis(), ts = tickStart;
            if (now - watchLogAt < 10000) continue;
            String why = null;
            if (ts > 0 && now - ts > 1500) {
                StringBuilder sb = new StringBuilder("reading stuck " + (now - ts) + " ms at");
                Thread p = poller;
                StackTraceElement[] st = p == null ? new StackTraceElement[0] : p.getStackTrace();
                for (int i = 0; i < Math.min(16, st.length); i++) if (!st[i].getClassName().startsWith("java.lang.reflect")) sb.append(' ').append(st[i].getClassName().replace("com.haval.h6dash.", "")).append('.').append(st[i].getMethodName()).append(':').append(st[i].getLineNumber());
                why = sb.toString();
            } else if (DashView.shown && DashView.drawnAt > 0 && now - DashView.drawnAt > 3000) {
                why = "screen not drawn for " + (now - DashView.drawnAt) + " ms (reading fine)";
            } else {
                double sp = speedRaw;
                if (sp != speedLast) { speedLast = sp; speedSameSince = now; }
                else if (speedKmh > 5 && now - speedSameSince > 4000 && now - gpsSpeedAt < 3000 && Math.abs(gpsSpeedKmh - speedKmh) > 15)
                    why = String.format(java.util.Locale.US, "car speed held at %.0f km/h for %d s, GPS says %.0f", speedKmh, (now - speedSameSince) / 1000, gpsSpeedKmh);
            }
            if (why != null) { watchLogAt = now; L.w("watch: " + why); }
        }
    }

    private void loop(int g) {
        while (running && g == gen) {
            long t0 = System.currentTimeMillis();
            tickStart = t0;
            try {
                if (!demo) ensureConnected();
                if (demo) demoTick(); else readTick();
            } catch (Throwable t) {
                L.w("poll: " + t);
            }
            tickStart = 0;
            tick++;
            notifyUi();
            long dt = System.currentTimeMillis() - t0;
            try { Thread.sleep(Math.max(60, (quiet ? 1000 : 250) - dt)); } catch (InterruptedException e) { if (!running || g != gen) return; }
        }
    }

    private void notifyUi() {
        ui.post(new Runnable() { public void run() {
            for (Runnable r : listeners) { try { r.run(); } catch (Throwable t) { L.w("ui: " + t); } }
        }});
    }

    /** Speed and rpm: from the reading loop, and from the fast thread while that loop is busy. */
    private void readSpeedRpm() {
        CarBridge b = bridge;
        double sp = b.num(P_SPEED, 0);
        speedRaw = sp;
        // On this H6 (ZA, 2026-12-15 drive) PERF_VEHICLE_SPEED carries the raw CAN count, 0.05625 km/h a
        // step: the car said 409 while GPS said 22.7 km/h. Other firmware may give km/h or AOSP's m/s, so
        // a few seconds of GPS speed settle it (learnSpeedUnit) and the answer is kept.
        speedKmh = sane(Math.abs(sp) * speedScale(), 0, 300);
        double r = sane(b.num(P_RPM, 0), 0, 9000);
        // ENGINE_RPM reads 0 on this H6 (ZA, 2026-12-16) even with the engine running. The dongle's is real and
        // quick; without it, the vendor's engine speed (0x21701811, LE16 = rpm x 8; matched the dongle within
        // ~15 rpm on the 2026-12-17 and 12-19 drives) updates about once a second.
        if (Double.isNaN(r) || r == 0) {
            double obdRpm = sane(obd.value(Elm.PID_RPM), 0, 9000);
            if (!Double.isNaN(obdRpm)) r = obdRpm;
            else if (!demo) {
                double v = engineSpeed(bytes(P_V_ENGINE_SPEED));
                if (!Double.isNaN(v)) r = v;
            }
        }
        rpm = r;
    }

    /**
     * Speed and rpm keep moving (driver, 2026-12-19: on Drive, speed and rpm froze now and then). The reading
     * loop does everything in turn (car service and vendor calls, files, automations), so one slow step held
     * the dial up. While the loop is busy for more than 400 ms, this reads just those two and redraws.
     */
    private void fast(int g) {
        // Every 100 ms, always (driver, 2026-12-20: speed and rpm "laggy"); a redraw only when one moved.
        while (running && g == gen) {
            try { Thread.sleep(100); } catch (InterruptedException e) { return; }
            if (quiet || demo) continue;
            double s0 = speedKmh, r0 = rpm;
            try { readSpeedRpm(); } catch (Throwable t) { L.w("fast: " + t); continue; }
            if (moved(s0, speedKmh, 0.5) || moved(r0, rpm, 10)) notifyUi();
        }
    }

    private static boolean moved(double a, double b, double by) {
        if (Double.isNaN(a) || Double.isNaN(b)) return Double.isNaN(a) != Double.isNaN(b);
        return Math.abs(a - b) >= by;
    }

    private void readTick() {
        boolean slow = quiet || tick % 4 == 0;      // ~1 Hz for slow-moving values (the quiet car ticks once a second)
        readSpeedRpm();
        CarBridge b = bridge;
        double sp = speedRaw;
        // The stock GWM launcher takes the gear from the vendor API; the standard prop is the fallback.
        int ag = fromAptivGear(aptiv.gear());
        gearSel = ag != -1 ? ag : toInt(b.num(P_GEAR_SEL, 0));
        gearCur = toInt(b.num(P_GEAR_CUR, 0));
        // 193/194 are torque levels from 0 to 100 per axle (FINDINGS calls them shares; the other open
        // H6 app on this unit reads them as percent). Anything else (255, 0xFFFF, -128) is "no value".
        // Every vendor read puts two lines in the car's log, so the 4 Hz torque split is only read that
        // fast while the Drive tab shows it; elsewhere once a second is plenty.
        if (slow || tab == TAB_DRIVE) {
            frontTq = sane(intToD(aptiv.live(F_TQ_FRONT)), 0, 100);
            rearTq = sane(intToD(aptiv.live(F_TQ_REAR)), 0, 100);
        }
        if (!Double.isNaN(sp) || !Double.isNaN(rpm) || gearSel >= 0 || !Double.isNaN(frontTq)) lastData = System.currentTimeMillis();
        sprint.step(System.currentTimeMillis(), speedKmh);
        learnTilt(System.currentTimeMillis());
        readSlots(false);
        if (climateDirty && !demo) { climateDirty = false; readClimate(); try { readCabin(); } catch (Throwable t) { L.w("cabin: " + t); } }
        if (!slow) return;

        // Outside: the car's own sensor value first (half degrees; dump 2026-12-16: raw 128 = 24.0 °C while the
        // standard property said 25), then the standard property, then the cluster function.
        // The engine ECU's ambient sensor (OBD PID 46) agreed with the car's value in the dump (24 °C both).
        double ov = b.num(P_V_OUTSIDE, A_V_OUTSIDE);
        outsideCar = Double.isNaN(ov) ? Double.NaN : clusterOutsideC((int) Math.round(ov));
        outsideEcu = sane(obd.value(Elm.PID_AMBIENT), -50, 70);
        outsideStd = sane(b.num(P_OUTSIDE, 0), -50, 70);
        outsideC = !Double.isNaN(outsideCar) ? outsideCar : !Double.isNaN(outsideEcu) ? outsideEcu : outsideStd;
        if (Double.isNaN(outsideC)) outsideC = clusterOutsideC(aptiv.live(F_CLUSTER_OUTSIDE));
        // Inside: no cabin sensor reaches the head unit on this H6. HVAC_TEMPERATURE_CURRENT only repeats the
        // set temperature (16 / 20 in every dump, same as HVAC_TEMPERATURE_SET), so it isn't used.
        cabinC = sane(b.num(P_CABIN, A_DRIVER), -40, 80);
        double lvl = b.num(P_FUEL, 0), cap = b.num(P_FUEL_CAP, 0);
        // One source only (2026-12-17): when the car gives litres, readGwm sets the percentage from them.
        // Taking this reading too made the two take turns, and every swap counted as fuel used
        // (191 L "used" in 18 minutes parked).
        // ... and not at all on a car whose head unit gives litres (the standard property read 100 % here)
        if (Double.isNaN(fuelL) && !prefs.getBoolean(K_FUEL_LITRES, false)) fuelPct = fuelPercent(lvl, cap);
        double tl = tankLitres(cap);
        if (!Double.isNaN(tl)) { tankL = tl; tankAssumed = false; }
        double rng = b.num(P_RANGE, 0);
        // AOSP gives metres; some GWM firmware gives km. Any reading over 2500 settles it as metres;
        // until then a number too large for the fuel left is taken as metres too.
        if (!rangeInM && !Double.isNaN(rng) && rng > 2500 && rng < 3e6) { rangeInM = true; prefs.edit().putBoolean("range.m", true).apply(); }
        boolean inM = rangeInM || (!Double.isNaN(fuelPct) && rng > fuelPct * 15 + 60);
        rangeKm = sane(inM ? rng / 1000.0 : rng, 0, 2000);
        // The cluster's own range figure wins when the car offers it, so the app agrees with the dash.
        double cr = clusterRangeKm(aptiv.live(F_CLUSTER_RANGE));
        if (!Double.isNaN(cr)) rangeKm = cr;
        readGwm();
        if (!demo) learnSpeedUnit(sp);
        speedDisplayRaw = b.num(P_SPEED_DISPLAY, 0);
        odoKm = sane(b.num(P_ODO, 0), 0, 2000000);
        ignition = toInt(b.num(P_IGN, 0));
        // The car's power mode (vendor 0x21403013, seen 2026-12-17/19): 2 on, 0 off, 3 starting. It stays 2 while
        // auto stop-start has the engine stopped, unlike the engine state. This car sends no ignition, and the
        // dongle's last rpm stays behind after switching off, so "engine on" comes from here (2026-12-19).
        int pm = toInt(b.num(P_V_POWER_MODE, 0));
        powerMode = demo ? 2 : pm >= 0 && pm <= 7 ? pm : -1;
        engineStarted = demo ? null : engineStarted(bytes(P_V_ENGINE_STATE));
        parkBrake = toBool(b.num(P_PBRAKE, 0));
        night = toBool(b.num(P_NIGHT, 0));
        fuelLow = toBool(b.num(P_FUEL_LOW, 0));

        // Values only some tabs show: once a second there, every 5 s elsewhere (trips, peaks and the
        // report still see them).
        boolean every5 = tick % (quiet ? 5 : 20) == 0;
        boolean offRoad = every5 || tab == TAB_DRIVE || tab == TAB_TRAIL;
        if (offRoad) {
            diffFront = level(aptiv.live(F_DIFF_FRONT), 3); diffMid = level(aptiv.live(F_DIFF_MID), 3); diffRear = level(aptiv.live(F_DIFF_REAR), 3);
            baroKpa = sane(baroToKpa(aptiv.live(F_BARO)), 30, 110);
        }
        if (slow || tab == TAB_DRIVE || tab == TAB_TRAIL || tab == TAB_PERF) { try { readDriveline(); } catch (Throwable t) { L.w("driveline: " + t); } }
        if (every5 || Double.isNaN(headFuelL)) { try { readVendorProps(); } catch (Throwable t) { L.w("vendor props: " + t); } }
        try { telltales = demo ? 0 : telltaleWord(bytes(P_V_TELLTALE)); } catch (Throwable t) { telltales = -1; }
        if (every5 || tab == TAB_CABIN) { try { readCabin(); } catch (Throwable t) { L.w("cabin: " + t); } }
        soc = sane(intToD(aptiv.live(F_SOC)), 0, 100);
        mediaVol = aptiv.mediaVolume();
        if (mediaVolMax <= 0) mediaVolMax = aptiv.mediaVolumeMax();
        // 12 V battery from the car's own battery sensor (works without the dongle): 227 volts x10, 226 health %
        if (every5 || tab == TAB_HEALTH || tab == TAB_DRIVE) {
            double bv = intToD(aptiv.live(F_BATT_V));
            battV = sane(bv / 10.0, 6, 18);
            battSoh = sane(intToD(aptiv.live(F_BATT_SOH)), 0, 100);
            noteBattery(System.currentTimeMillis());
        }
        Integer dm = aptiv.live(F_DRIVE_MODE);
        if (dm == null) dm = aptiv.live(F_RE300_MODE);
        driveMode = dm == null || dm < 0 || dm >= 0xFF ? -1 : dm;   // 0xFF = signal invalid
        Integer ss = aptiv.live(F_STOP_START), st = aptiv.live(F_STEERING);
        stopStart = ss == null || ss < 0 || ss > 1 ? null : ss;
        steering = st == null || st < 0 || st > 3 ? null : st;
        Integer em = aptiv.live(F_ESP_MODE);
        espMode = em == null || em < 0 || em > 2 ? null : em;
        if (every5 || tab == TAB_DRIVE) { try { readExpert(); } catch (Throwable t) { L.w("expert: " + t); } }
        for (int i = 0; i < 4 && offRoad; i++) {
            Integer p = aptiv.live(F_TP[i]);
            tyreRaw[i] = p == null || p == 0xFFFF ? 0 : p;
            tyreBar[i] = sane(tyreToBar(p), 0, 6);
            Integer t = aptiv.live(F_TT[i]);
            tyreC[i] = t == null ? Double.NaN : sane(t > 150 ? t - 40 : t, -40, 150);
        }
        if (every5 || tab == TAB_CLIMATE) readClimate();
        // Remember drive mode / automatic heating, once a drive (2026-12-17)
        if (slow) { try { Auto.tick(this); } catch (Throwable t) { L.w("auto: " + t); } }
        // Comfort › Auto climate (2026-12-18): arrive cool, recirculate in tunnels / on dust, sunshade
        if (slow && Auto.owns(this)) { try { ClimateAuto.tick(this); } catch (Throwable t) { L.w("climate auto: " + t); } }
        if (slow && Auto.owns(this)) { try { controls.holdClusterTheme(); } catch (Throwable t) { L.w("cluster theme: " + t); } }
        if (slow && Auto.owns(this)) { try { CarSound.tick(this); } catch (Throwable t) { L.w("car sound: " + t); } }
        long nowT = System.currentTimeMillis();
        gStep(nowT, speedKmh);
        tiltAlarmStep();
        RoadWatch road = RoadWatch.get(ctx);
        if (slow) beltsOff = demo ? null : beltsOff(bytes(P_V_BELTS));
        if (road.owner(this)) { try { road.tick(this, nowT); } catch (Throwable t) { L.w("road: " + t); } }
        if (slow && road.owner(this)) { try { clusterGuide.step(this, nowT); } catch (Throwable t) { L.w("cluster: " + t); } }
        if (slow) {
            boolean on = Auto.running(this);
            if (on && !engineWasOn && !demo && (Double.isNaN(speedKmh) || speedKmh < 3)) engineOnAt = nowT;
            engineWasOn = on;
            // logbook and fuel costs, slow-puncture watch, track recorder (2026-12-17)
            smoothFuel(nowT);
            try { Logbook.get(ctx).step(this, nowT); } catch (Throwable t) { L.w("logbook: " + t); }
            try { TyreWatch.get(ctx).step(this, nowT); } catch (Throwable t) { L.w("tyres: " + t); }
            try { TrackRecorder.get(ctx).step(this, nowT); } catch (Throwable t) { L.w("track: " + t); }
            if (road.owner(this)) { try { TrailLog.get(ctx).step(this, nowT); } catch (Throwable t) { L.w("trail log: " + t); } }
        }
        readSlots(true);
        readEngine();
        peaks.note(speedKmh, rpm, slot[4], slot[0], slot[1], slot[2]);
        if (sprint.dirty) { SharedPreferences.Editor e = prefs.edit(); sprint.save(e); e.apply(); }
        if (!Double.isNaN(outsideC) || !Double.isNaN(odoKm)) lastData = System.currentTimeMillis();
        try { stepTrips(System.currentTimeMillis()); } catch (Throwable t) { L.w("trip: " + t); }
        if (!demo && !quiet && lastData != 0 && L.on) driveLog.write(this);   // the per-second drive file: Diagnostic logging only
    }

    private void readClimate() {
        CarBridge b = bridge;
        hvacPower = pick(level(aptiv.hvacValue(H_POWER), 1), toBool(b.num(P_HVAC_POWER, A_HVAC)));
        ac = pick(level(aptiv.hvacValue(H_AC), 1), toBool(b.num(P_AC, A_HVAC)));
        auto = pick(level(aptiv.hvacValue(H_AUTO), 1), toBool(b.num(P_AUTO, A_HVAC)));
        recirc = pick(recircOf(aptiv.hvacValue(H_RECIRC)), toBool(b.num(P_RECIRC, A_HVAC)));
        dual = pick(level(aptiv.hvacValue(H_DUAL), 1), toBool(b.num(P_DUAL, A_HVAC)));
        frontDef = pick(level(aptiv.hvacValue(H_FRONT_DEF), 1), toBool(b.num(P_DEFROST, 1)));
        rearDef = pick(level(aptiv.hvacValue(H_REAR_DEF), 1), toBool(b.num(P_DEFROST, 2)));
        // Temperatures: vendor step index (°C = 16 + 0.5 * idx) is the real setpoint;
        // the standard float prop is a decoupled layer, used only as a last resort.
        Integer iD = aptiv.hvacValue(H_T_DRIVER), iP = aptiv.hvacValue(H_T_PASS);
        tIdxDriver = iD; tIdxPass = iP;
        double cD = aptiv.tempForIndex(iD), cP = aptiv.tempForIndex(iP);
        // On this car the set temperatures read from 16/17 in tenths of a degree (the car's own
        // climate screen reads them there); 38/39/40 only take writes and read 0.
        double tD = setTenths(aptiv.hvacValue(H_T10_DRIVER)), tP = setTenths(aptiv.hvacValue(H_T10_PASS));
        tDriver = !Double.isNaN(tD) ? tD : !Double.isNaN(cD) ? cD : setpoint(iD, b.num(P_VT_DRIVER, A_DRIVER), stdSet(b, A_DRIVER));
        tPass = !Double.isNaN(tP) ? tP : !Double.isNaN(cP) ? cP : setpoint(iP, b.num(P_VT_PASS, A_PASS), stdSet(b, A_PASS));
        double f = sane(intToD(aptiv.hvacValue(H_FAN8)), 0, 7);
        if (Double.isNaN(f)) f = sane(intToD(aptiv.hvacValue(H_FAN)), 0, 10);
        if (Double.isNaN(f)) f = b.num(P_FAN_MIRROR, A_HVAC);
        fan = sane(f, 0, 10);
        Integer af = aptiv.hvacValue(H_AIRFLOW);
        if (af == null) { double d = b.num(P_FAN_DIR, A_HVAC); af = Double.isNaN(d) ? null : (int) Math.round(d); }
        airflow = airflowText(af) == null ? -1 : af;
        seatHeatD = level(aptiv.live(F_SEAT_HEAT_D), 3); seatHeatP = level(aptiv.live(F_SEAT_HEAT_P), 3);
        seatVentD = level(aptiv.live(F_SEAT_VENT_D), 3); seatVentP = level(aptiv.live(F_SEAT_VENT_P), 3);
        wheelHeat = level(aptiv.live(F_WHEEL_HEAT), 3);
        // This H6 has no seat ventilation (the driver, 2026-12-22), yet the car reads it as 0, not "missing". So it
        // only shows once a level of 1 to 3 has been read, i.e. someone switched it on with the car's own controls.
        if (((seatVentD != null && seatVentD > 0) || (seatVentP != null && seatVentP > 0)) && !prefs.getBoolean(K_VENT_SEEN, false))
            prefs.edit().putBoolean(K_VENT_SEEN, true).apply();
        ventFitted = prefs.getBoolean(K_VENT_SEEN, false) && (fitted(F_SEAT_VENT_D) || fitted(F_SEAT_VENT_P));
        // This H6 has no steering wheel heat (coding SteeringHeating 0; the driver confirmed 2026-12-17), so it
        // only shows when the car positively reports the function as working, not merely "not missing".
        wheelHeatFitted = aptiv.stateWorks() && aptiv.live(F_WHEEL_HEAT) != null;
    }

    // ------------------------------------------------------------------ cabin (Cabin tab)
    // Windows, roof and tailgate: the car's voice-control functions 321-345 (aptiv.support.car, decoded
    // 2026-12-17). Nothing on the head unit sends them; this H6's coding has them all (windows 3/4,
    // sunroof 1, tailgate 2). Windows take 1 close, 2 open, 3 half; the roof and its shade 0 tilt (roof
    // only), 13 stop, 100 open, 101 close: the car's library turns these into its own codes. Positions
    // 329-332 read 1 up (closed), 2 down (open), 0 part way, 3 other. Parked dump: all 1, tailgate 2.
    // The library calls 321/323 "driver" and "rear left": names below follow it (check at the car).
    // Checked on the car 2026-12-17: 323 moves the rear LEFT window, 324 the rear right.
    // The rear position read-backs come the other way round (332 = rear left, 331 = rear right).
    static final int[] F_WIN = {321, 322, 323, 324}, F_WIN_POS = {329, 330, 332, 331};
    static final String[] WIN_NAMES = {"Driver", "Passenger", "Rear left", "Rear right"};
    static final int WIN_CLOSE = 1, WIN_OPEN = 2, WIN_HALF = 3;
    static final int POS_PART = 0, POS_UP = 1, POS_DOWN = 2;
    static final int F_ROOF = 325, F_SHADE = 326, F_TAILGATE = 327;
    static final int ROOF_TILT = 0, ROOF_STOP = 13, ROOF_OPEN = 100, ROOF_CLOSE = 101;
    /** Standard door-lock property (DOOR_LOCK); the parked dump has it on areas 1 and 4. */
    static final int P_DOOR_LOCK = 0x16200b02;
    final Integer[] winPos = new Integer[4];
    volatile Integer roof, shade, tailgate, doorsLocked;
    volatile boolean winFitted = true, roofFitted = true, shadeFitted = true;
    private boolean winHad, roofHad, shadeHad;
    // Comfort switches the car's side menu sends (systemui PowerPresenter / VolumePresenter).
    static final int F_HUD = 128, F_HUD_HEIGHT = 130, F_HUD_BRIGHT = 131, F_WPC = 146, F_AMB_STATIC = 20, F_AMB_DYN = 21;
    static final int HUD_HEIGHT_MIN = 1, HUD_HEIGHT_MAX = 21, HUD_BRIGHT_MIN = 1, HUD_BRIGHT_MAX = 9;
    volatile Integer hud, hudHeight, hudBright, wpc, ambStatic, ambDyn;
    // Ambient light colour and brightness (driver's yes, 2026-12-19, "Add option to change colours. I approve").
    // This car reports a colour option of 0 ("not fitted": one fixed colour), so a colour may not take; the
    // read-back says so. Values: the car's own AMBIENT_COLOR_* names (0..63), brightness 1..10.
    static final int F_AMB_COLOR = 23, F_AMB_BRIGHT = 24, AMB_BRIGHT_MIN = 1, AMB_BRIGHT_MAX = 10, AMB_COLOR_MAX = 63;
    static final String[] AMB_NAMES = {"White", "Purple", "Red", "Blue", "Azure", "Green", "Yellow"};
    static final int[] AMB_VALUES = {2, 10, 19, 33, 41, 47, 50};
    static final int[] AMB_RGB = {0xFFF4F1EA, 0xFF8E44C8, 0xFFD0203A, 0xFF2A5BD7, 0xFF2AA8E0, 0xFF2EAA4A, 0xFFF2C522};
    volatile Integer ambColor, ambBright;
    volatile boolean hudFitted = true, wpcFitted = true, ambStaticFitted = true, ambDynFitted = true;

    static String windowText(Integer pos) {
        if (pos == null) return null;
        switch (pos) { case POS_UP: return "Closed"; case POS_DOWN: return "Open"; case POS_PART: return "Part open"; default: return "Moving"; }
    }
    /** Roof / shade position as the car reports it: 101 (or 0 for the shade) closed, 100 open, 102 vent. */
    static String roofText(Integer v, boolean shade) {
        if (v == null) return null;
        if (v == ROOF_CLOSE || (shade && v == 0)) return "Closed";
        if (v == ROOF_OPEN) return "Open";
        if (v == 102) return "Vent";
        if (v >= 0 && v < 100) return v + "% open";
        return "code " + v;
    }
    static String tailgateText(Integer v) {
        if (v == null) return null;
        switch (v) {
            case 1: return "open"; case 2: return "closed"; case 3: return "opening"; case 4: return "closing";
            case 5: return "stopped"; case 6: return "unlatching"; case 7: return "latching"; default: return null;
        }
    }

    /** Every 5 s, every tick while the Cabin tab shows, and after a control. */
    void readCabin() {
        if (demo) {
            for (int i = 0; i < 4; i++) winPos[i] = POS_UP;
            roof = ROOF_CLOSE; shade = ROOF_OPEN; tailgate = 2; doorsLocked = 0;
            hud = 1; hudHeight = 11; hudBright = 5; wpc = 0; ambStatic = 1; ambDyn = 0; ambColor = 19; ambBright = 5;
            return;
        }
        for (int i = 0; i < 4; i++) winPos[i] = level(aptiv.live(F_WIN_POS[i]), 3);
        // Once a real position was read this car has them, whatever the state word says after switching off
        // (driver, 2026-12-21: windows stayed open at engine off; "not on this car" would skip them).
        boolean sure = aptiv.stateWorks();
        if (sure) for (Integer w : winPos) if (w != null) winHad = true;
        winFitted = winHad || fitted(F_WIN[0]);
        Integer r = aptiv.live(F_ROOF), s = aptiv.live(F_SHADE);
        roof = r == null || r < 0 || r > 102 ? null : r;
        shade = s == null || s < 0 || s > 102 ? null : s;
        if (sure && roof != null) roofHad = true;
        if (sure && shade != null) shadeHad = true;
        roofFitted = roofHad || fitted(F_ROOF); shadeFitted = shadeHad || fitted(F_SHADE);
        tailgate = level(aptiv.live(F_TAILGATE), 7);
        hud = level(aptiv.live(F_HUD), 1); hudFitted = fitted(F_HUD);
        Integer hh = aptiv.live(F_HUD_HEIGHT), hb = aptiv.live(F_HUD_BRIGHT);
        hudHeight = hh == null || hh < HUD_HEIGHT_MIN || hh > HUD_HEIGHT_MAX ? null : hh;
        hudBright = hb == null || hb < HUD_BRIGHT_MIN || hb > HUD_BRIGHT_MAX ? null : hb;
        wpc = level(aptiv.live(F_WPC), 1); wpcFitted = fitted(F_WPC);
        ambStatic = level(aptiv.live(F_AMB_STATIC), 1); ambStaticFitted = fitted(F_AMB_STATIC);
        Integer ac = aptiv.live(F_AMB_COLOR), ab = aptiv.live(F_AMB_BRIGHT);
        ambColor = ac == null || ac < 0 || ac > AMB_COLOR_MAX ? null : ac;
        ambBright = ab == null || ab < AMB_BRIGHT_MIN || ab > AMB_BRIGHT_MAX ? null : ab;
        ambDyn = level(aptiv.live(F_AMB_DYN), 1); ambDynFitted = fitted(F_AMB_DYN);
        Integer l1 = toBool(bridge.num(P_DOOR_LOCK, 1)), l4 = toBool(bridge.num(P_DOOR_LOCK, 4));
        doorsLocked = l1 == null ? l4 : l4 == null ? l1 : Integer.valueOf(l1 == 1 && l4 == 1 ? 1 : 0);
        readProjection();
    }

    // Phone projection switches (aptiv.core AptivConfigurationManager): the CarPlay and Android Auto apps
    // read them when they start, so a change needs the head unit restarted.
    static final String K_CARPLAY_WIRELESS = "def_config_carplay_wireless_enable", K_ANDROID_AUTO = "def_config_android_auto_enable";
    volatile Integer carplayWireless, androidAuto;
    void readProjection() {
        if (demo) { carplayWireless = 0; androidAuto = 0; return; }
        android.content.ContentResolver cr = ctx.getContentResolver();
        carplayWireless = android.provider.Settings.System.getInt(cr, K_CARPLAY_WIRELESS, 0) != 0 ? 1 : 0;   // the library's defaults
        androidAuto = android.provider.Settings.System.getInt(cr, K_ANDROID_AUTO, 1) != 0 ? 1 : 0;
    }

    // Cluster warning lights: vendor prop APTIV_VEHICLE_TELLTALE_STATUS, a little-endian int, bit i = light i
    // (com.aptiv.aptivbean, which sends them to the car's smart manual). Parked dump: 0.
    static final int P_V_TELLTALE = 0x2170181a;

    // ------------------------------------------------------------------ driveline frames (decoded 2026-12-17)
    // From the first drive recording (12 min, against OBD speed): the ABS frames carry each wheel's
    // speed as 16-bit little-endian in the car's 0.05625 km/h steps (r 0.993), two wheels per frame,
    // each with a valid flag before it: [flag, lo, hi, flag, lo, hi]. In turns the second wheel of each
    // frame runs faster turning one way and slower the other, so each frame is an axle, left then right.
    // Positions confirmed from the fast recording the same evening: abs1 is the front axle (faster than
    // abs2 in tight turns) and the first wheel is the left (faster turning right, against the head
    // unit's motion sensor). DCT5 byte 1 is the gear the gearbox is in (0-7).
    // HALDEX1, the AWD coupling: bytes 0-1 little-endian, low 12 bits, 0 coasting or braking and up to
    // 4000 at full throttle (r 0.69 with acceleration): how hard the rear axle is being clutched in.
    static final int P_V_ABS1 = 561002690, P_V_ABS2 = 561002691, P_V_DCT5 = 561002703, P_V_HALDEX1 = 561002701;
    static final int P_V_STEER = 0x2170389a;
    /** The engine's speed as the car sends it: LE16, rpm x 8 (decoded 2026-12-21 against the dongle). */
    static final int P_V_ENGINE_SPEED = 0x21701811;
    static double engineSpeed(byte[] e) {
        if (e == null || e.length < 2) return Double.NaN;
        int raw = (e[0] & 0xff) | ((e[1] & 0xff) << 8);
        return raw == 0xffff ? Double.NaN : sane(raw / 8.0, 0, 8000);
    }
    // Decoded 2026-12-18 from the 2026-12-17 drive recordings (recon DECODED.md, "Raw CAN frames").
    static final int P_V_ECM1 = 0x217038c5, P_V_ECM2 = 0x217038c6, P_V_ECM4 = 0x217038c8, P_V_EPB1 = 0x217038cb;
    /** Torque fields: 0x8000 is 0 Nm. The scale is an estimate: the most seen (~21000) taken as the 2.0T's 385 Nm. */
    static final double TQ_ZERO = 0x8000, TQ_NM = 385.0 / 21000;
    /** Brake pedal: 1 pressed, 0 not, -1 unknown. Handbrake: 1 applied, 2 releasing, 0 released, -1 unknown. */
    volatile int brakeOn = -1, handbrake = -1;
    /** Accelerator pedal 0..100 %; engine torque, actual and what the engine was asked for, ≈ Nm. */
    volatile double pedalPct = Double.NaN, torqueNm = Double.NaN, torqueReqNm = Double.NaN;
    /** Front brake discs, ≈ °C (worked out: see brakeHeatStep). */
    volatile double brakeC = Double.NaN;
    /** Traction control taking torque away: how much of what was asked for, 0..1 (0 when it isn't). */
    volatile double tcCut;
    /** Wheel speeds, km/h: FL, FR, RL, RR (positions still to confirm, see above). */
    final double[] wheelKmh = { Double.NaN, Double.NaN, Double.NaN, Double.NaN };
    /** The gear the gearbox is in (1-7), or -1. */
    volatile int dctGear = -1;

    void readDriveline() {
        if (demo) return;
        byte[] a = bytes(P_V_ABS1), r = bytes(P_V_ABS2), g = bytes(P_V_DCT5);
        wheelPair(a, 0); wheelPair(r, 2);
        int gg = g != null && g.length >= 2 && g[0] == 1 ? g[1] & 0xFF : -1;
        dctGear = gg >= 1 && gg <= 7 ? gg : -1;
        // Steering wheel angle (decoded 2026-12-17 from both drives): bytes 0-1 little-endian, 0.1° steps,
        // byte 2 the side: 0 left (the right rear wheel ran 10 % faster there), 1 right. Up to ~465° at lock.
        byte[] sw = bytes(P_V_STEER);
        if (sw != null && sw.length >= 3) {
            double deg = (((sw[0] & 0xFF) | (sw[1] & 0xFF) << 8)) / 10.0;
            steerDeg = deg > 800 ? Double.NaN : (sw[2] & 0xFF) == 1 ? deg : -deg;
        } else steerDeg = Double.NaN;
        byte[] h = bytes(P_V_HALDEX1);
        coupling = h != null && h.length >= 2 ? Math.min(100, (((h[0] & 0xFF) | (h[1] & 0xFF) << 8) & 0xFFF) / 40.0) : Double.NaN;
        long now = System.currentTimeMillis();
        wheelLat(now);
        // brake pedal, accelerator, engine torque, handbrake (2026-12-18)
        byte[] e1 = bytes(P_V_ECM1), e2 = bytes(P_V_ECM2), e4 = bytes(P_V_ECM4), ep = bytes(P_V_EPB1);
        brakeOn = e1 != null && e1.length >= 1 && (e1[0] & 0xFF) <= 1 ? e1[0] : -1;
        int pr = e2 != null && e2.length >= 2 && e2[0] == 1 ? e2[1] & 0xFF : 255;
        pedalPct = pr == 255 ? Double.NaN : Math.min(100, pr / 2.54);
        if (e4 != null && e4.length >= 5 && e4[0] == 1) {
            // outside -200..600 Nm is a signal-invalid pattern (e.g. 0xFFFF), not torque
            torqueReqNm = sane((((e4[1] & 0xFF) | (e4[2] & 0xFF) << 8) - TQ_ZERO) * TQ_NM, -200, 600);
            torqueNm = sane((((e4[3] & 0xFF) | (e4[4] & 0xFF) << 8) - TQ_ZERO) * TQ_NM, -200, 600);
        } else torqueNm = torqueReqNm = Double.NaN;
        handbrake = ep != null && ep.length >= 1 && (ep[0] & 0xFF) <= 2 ? ep[0] : -1;
        brakeHeatStep(now);
        tcStep(now);
    }

    /** Power from torque and revs, ≈ kW (the rpm from the dongle, else the car's engine speed signal). */
    double powerKw() { return Double.isNaN(torqueNm) || Double.isNaN(rpm) || rpm < 300 ? Double.NaN : torqueNm * rpm / 9549; }

    // ---------------------------------------------------------------- brake heat (2026-12-18)
    // A rough model of the front discs: while the brake pedal is down, the speed lost (and the height lost,
    // on a descent at steady speed) turns into heat, 63 % of it in the front discs (~8.3 kJ/K for both);
    // they cool toward the outside air, faster the faster the car goes. An estimate to warn on long
    // descents, not a measurement. Engine braking isn't subtracted, so it errs hot.
    static final double CAR_KG = 1900, FRONT_SHARE = 0.63, FRONT_J_PER_K = 8300;
    static final double BRAKES_HOT_C = 300, BRAKES_VERY_HOT_C = 450;
    private long heatAt;
    private double heatV = Double.NaN, heatAlt = Double.NaN;

    void brakeHeatStep(long now) {
        double amb = Double.isNaN(outsideC) ? 25 : outsideC;
        double v = speedKmh;
        if (Double.isNaN(brakeC)) brakeC = amb;
        if (heatAt == 0 || now - heatAt > 5000 || Double.isNaN(v)) { heatAt = now; heatV = v; heatAlt = Double.NaN; return; }
        double dt = (now - heatAt) / 1000.0;
        if (dt < 0.2) return;
        heatAt = now;
        double ms = v / 3.6, ms0 = heatV / 3.6;
        // altitude, smoothed (GPS height jumps a few metres)
        double alt = gpsFresh() ? altM : Double.NaN;
        double altS = Double.isNaN(alt) ? Double.NaN : Double.isNaN(heatAlt) ? alt : heatAlt + Math.min(1, dt / 10) * (alt - heatAlt);
        if (brakeOn == 1 && ms > 1) {
            double e = Math.max(0, 0.5 * CAR_KG * (ms0 * ms0 - ms * ms));
            if (!Double.isNaN(altS) && !Double.isNaN(heatAlt)) e += Math.max(0, CAR_KG * 9.81 * (heatAlt - altS));
            brakeC += FRONT_SHARE * e / FRONT_J_PER_K;
        }
        double tau = 900 / (1 + v / 15);   // s: 15 min standing, ~2 min at 100 km/h
        brakeC = amb + (brakeC - amb) * Math.exp(-dt / tau);
        heatV = v; heatAlt = altS;
    }

    // ---------------------------------------------------------------- traction control (2026-12-18)
    // The engine asked for much more torque than it gives while a wheel spins: stability / traction control
    // is taking power away. (A big gap without wheelspin is just the turbo catching up, so that doesn't count.)
    private long spinSeenAt;
    void tcStep(long now) {
        double[] sp = wheelSpin();
        for (double s : sp) if (s > 0) spinSeenAt = now;
        double gap = torqueReqNm - torqueNm;
        boolean cut = now - spinSeenAt < 2000 && !Double.isNaN(gap) && torqueReqNm > 60 && gap > 70;
        tcCut = cut ? Math.min(1, gap / torqueReqNm) : 0;
    }

    /** The AWD coupling, 0 (front-wheel drive) to 100 % (rear axle clutched in hardest seen), or NaN. */
    volatile double coupling = Double.NaN;
    static final double REAR_TRACK_M = 1.62;
    private volatile long wheelLatAt;

    /**
     * Cornering g from the rear wheels (they don't steer): turning right, the left wheel runs faster;
     * the difference over the track width is how fast the car turns, times speed is the push across.
     */
    private void wheelLat(long now) {
        double l = wheelKmh[2], r = wheelKmh[3];
        if (Double.isNaN(l) || Double.isNaN(r)) return;
        double v = (l + r) / 2 / 3.6;
        double g = v < 2 ? 0 : clamp((l - r) / 3.6 / REAR_TRACK_M * v / 9.81, -1.5, 1.5);
        gLat = Double.isNaN(gLat) || now - wheelLatAt > 1500 ? g : gLat + 0.5 * (g - gLat);
        wheelLatAt = now; latAt = now;
        if (v * 3.6 > 10) { if (gLat < 0) gPeak[2] = Math.max(gPeak[2], -gLat); else gPeak[3] = Math.max(gPeak[3], gLat); }
    }
    /** True when cornering g comes from the wheel speeds. */
    boolean gFromWheels() { return System.currentTimeMillis() - wheelLatAt < 3000; }
    private void wheelPair(byte[] b, int at) {
        if (b == null || b.length < 6) { wheelKmh[at] = wheelKmh[at + 1] = Double.NaN; return; }
        wheelKmh[at] = b[0] == 1 ? ((b[1] & 0xFF) | (b[2] & 0xFF) << 8) * CAN_STEP_KMH : Double.NaN;
        wheelKmh[at + 1] = b[3] == 1 ? ((b[4] & 0xFF) | (b[5] & 0xFF) << 8) * CAN_STEP_KMH : Double.NaN;
    }

    /**
     * How much faster than the others each wheel turns, km/h (0 when it isn't spinning). A wheel
     * counts as spinning when it runs 40 % plus 2 km/h above the median of the other three: turning
     * at full lock alone makes the outside wheels up to about 30 % faster.
     */
    double[] wheelSpin() {
        double[] out = new double[4];
        for (int i = 0; i < 4; i++) {
            double w = wheelKmh[i];
            if (Double.isNaN(w)) continue;
            double[] o = new double[3]; int n = 0;
            for (int j = 0; j < 4; j++) if (j != i && !Double.isNaN(wheelKmh[j])) o[n++] = wheelKmh[j];
            if (n < 3) continue;
            java.util.Arrays.sort(o);
            double ref = o[1];
            if (w > 3 && w > ref * 1.4 + 2) out[i] = w - ref;
        }
        return out;
    }

    /** Gear for the speed dial: "D4" when the gearbox says which gear D is in. */
    String gearLabel() {
        String t = gearText(gearSel, gearCur);
        return "D".equals(t) && dctGear > 0 ? "D" + dctGear : t;
    }
    static final String[] TELLTALES = {
            "Coolant temperature", "Oil pressure", "Auto stop-start", "Check engine", "Engine service",
            "Tyre pressure", "Tyre temperature", "Brake system", "Electric handbrake", "ABS",
            "Gearbox overheating", "Airbag", "Power steering", "Power steering fault", "Lane departure warning",
            "Lane assist", "Adaptive cruise", "Intelligent cruise", "Forward collision warning", "Blind spot",
            "Blind spot sensor limited", "Highway assist", "Rear diff lock" };
    /** 2 red (stop), 1 amber (fault), 0 a status light. */
    static final int[] TELLTALE_LEVEL = { 2, 2, 0, 1, 1, 1, 1, 2, 1, 1, 2, 2, 1, 2, 0, 0, 0, 0, 0, 0, 1, 0, 0 };
    /** The bits, or -1 when the car doesn't say. */
    volatile int telltales = -1;
    static int telltaleWord(byte[] b) {
        long v = le(b, 4);
        return v == Long.MIN_VALUE ? -1 : (int) (v & ((1 << TELLTALES.length) - 1));
    }
    /** Red and amber lights on now (status lights such as cruise aren't counted). */
    static int warnings(int word, int minLevel) {
        if (word <= 0) return 0;
        int n = 0;
        for (int i = 0; i < TELLTALES.length; i++) if ((word >> i & 1) != 0 && TELLTALE_LEVEL[i] >= minLevel) n++;
        return n;
    }

    /** Fitted unless the car's own state word says the function doesn't exist on this car. */
    private boolean fitted(int fn) { return !"not on this car".equals(aptiv.stateNote(fn)); }

    private void readSlots(boolean slow) {
        for (int i = 0; i < Slots.KEYS.length; i++) {
            Slots.Map m = Slots.get(prefs, i);
            slotMapped[i] = m != null || i == 1 || (i == 0 && coolantSeen);
            double v;
            if (m != null) {
                double raw = "p".equals(m.src) ? bridge.num(m.id, m.area) : intToD(aptiv.value(m.id));
                v = Double.isNaN(raw) ? Double.NaN : raw * m.factor + m.offset;
            } else if (!slow) {
                continue;
            } else if (i == 0) {
                v = sane(bridge.num(P_COOLANT, 0), -40, 160);      // absent on the test unit, kept in case
                if (!Double.isNaN(v)) { coolantSeen = true; slotMapped[i] = true; }
            } else if (i == 1) {
                // ENGINE_OIL_TEMP is off on this H6 (ZA, 2026-12-16: 101 against the engine ECU's 93):
                // the dongle's reading goes first, the car's only when there's no dongle.
                v = demo ? Double.NaN : obd.slot(1, baroKpa);
                oilObd = !Double.isNaN(v);
                if (oilObd) slotMapped[i] = true;
                else v = sane(bridge.num(P_OIL, 0), -40, 180);
            } else {
                v = Double.NaN;
            }
            boolean fromObd = i == 1 && m == null && slow && oilObd;
            if (m == null && slow && Double.isNaN(v) && !demo) {   // the car's own value (or the driver's choice) wins; the dongle fills gaps
                double o = obd.slot(i, baroKpa);
                if (!Double.isNaN(o)) { v = o; fromObd = true; slotMapped[i] = true; }
            }
            if (i != 1 || m != null || slow) slotObd[i] = fromObd;
            slot[i] = v;
        }
    }

    // ------------------------------------------------------------------ decoding helpers
    /** AOSP set temperature, else the AOSP "current" one (the unit may fill either). */
    private static double stdSet(CarBridge b, int area) {
        double v = b.num(P_TSET, area);
        return Double.isNaN(v) ? b.num(P_TCUR, area) : v;
    }

    /** A set temperature in tenths of a degree (160 = 16.0 °C); 325 and the like mean "not available". */
    static double setTenths(Integer v) {
        if (v == null || v < 155 || v > 320) return Double.NaN;
        return v / 10.0;
    }

    static double setpoint(Integer hvacIdx, double vendorIdx, double stdC) {
        double idx = hvacIdx != null ? hvacIdx : vendorIdx;
        if (!Double.isNaN(idx) && idx >= 0 && idx <= 40) {
            return 16.0 + 0.5 * idx;
        }
        return sane(stdC, 10, 35);
    }

    /** Where the air goes, in words, or null for a value outside the known set. */
    static String airflowText(Integer v) {
        if (v == null) return null;
        switch (v) {
            case 0: return "to the face";
            case 1: return "to face and feet";
            case 2: return "to the feet";
            case 3: return "to feet and windscreen";
            case 4: return "to the windscreen";
            case 7: return "automatic";
            default: return null;
        }
    }

    /** Recirculation: 0 = outside air; 1 and 2 both mean recirculating (2 = auto recirc on some units). */
    /** Recirculation is on when the car reads 0 (its own climate screen: getAirRecirculationState is value == 0). */
    static Integer recircOf(Integer v) { return v == null || v < 0 || v > 2 ? null : (v == 0 ? 1 : 0); }

    /** A setpoint sent as tenths of a degree (160..320), else the fallback in °C. */
    static double tenths(Integer v, double fallbackC) {
        if (v != null && v >= 160 && v <= 320) return v / 10.0;
        return fallbackC;
    }

    static double fuelPercent(double lvl, double cap) {
        if (Double.isNaN(lvl) || lvl < 0) return Double.NaN;
        if (!Double.isNaN(cap) && cap > 0) return clamp(lvl / cap * 100.0, 0, 100);
        if (lvl <= 100) return clamp(lvl, 0, 100);         // already a percentage
        if (lvl > 1000) return clamp(lvl / 61000.0 * 100.0, 0, 100); // ml, H6 tank ~61 L
        return clamp(lvl / 61.0 * 100.0, 0, 100);           // litres
    }

    /** Tyre pressure raw -> bar. Pa (haval-monitor's reading; 225090 on another H6), 0.1 kPa, kPa, or bar*10.
     *  0xFFFF is the 16-bit channel's "no value". */
    static double tyreToBar(Integer raw) {
        if (raw == null || raw <= 0 || raw == 0xFFFF) return Double.NaN;
        double v = raw;
        if (v >= 10000) return v / 100000.0;
        if (v > 600) return v / 1000.0;      // tenths of a kPa (2450 = 245 kPa)
        if (v >= 100) return v / 100.0;
        if (v >= 10) return v / 10.0;
        return v;
    }

    static double baroToKpa(Integer raw) {
        if (raw == null || raw <= 0) return Double.NaN;
        double v = raw;
        if (v > 20000) return v / 1000.0;   // Pa
        if (v > 2000) return v / 100.0;     // Pa/10? treat as hPa*10
        if (v > 254) return v / 10.0;       // hPa
        // One-byte GWM channel, 0.59 kPa per step (the other open H6 app reads 171 as 100.9 kPa).
        // From 100 up that's 59 kPa or more; a plain kPa reading of 100+ would only happen at sea level.
        if (v >= 100) return v * 0.59;
        return v;                           // kPa
    }

    static double baroAltitude(double kpa) {
        if (Double.isNaN(kpa) || kpa < 30 || kpa > 110) return Double.NaN;
        return 44330.0 * (1.0 - Math.pow(kpa / 101.325, 1.0 / 5.255));
    }

    /** Share of torque on the front axle (0..100), or NaN when nothing is being sent. */
    double frontShare() {
        double f = frontTq, r = rearTq;
        if (Double.isNaN(f) || Double.isNaN(r)) return Double.NaN;
        f = Math.max(0, f); r = Math.max(0, r);
        if (f + r <= 0) return Double.NaN;
        return f / (f + r) * 100.0;
    }

    static final int GEAR_MANUAL = -2;

    /** The vendor's gear code (0 P, 1 R, 2 N, 3 D, 4 M) in the standard GEAR_SELECTION codes. */
    static int fromAptivGear(Integer g) {
        if (g == null) return -1;
        switch (g) { case 0: return 4; case 1: return 2; case 2: return 1; case 3: return 8; case 4: return GEAR_MANUAL; default: return -1; }
    }

    static String gearText(int sel, int cur) {
        switch (sel) {
            case GEAR_MANUAL: { int c = gearNumber(cur); return c > 0 ? "M" + c : "M"; }
            case 1: return "N";
            case 2: return "R";
            case 4: return "P";
            case 8: return "D";
            default:
                int g = gearNumber(sel);
                if (g > 0) return "M" + g;
                int c = gearNumber(cur);
                return c > 0 ? String.valueOf(c) : "—";
        }
    }

    static int gearNumber(int v) {
        if (v < 16) return -1;
        int n = 0;
        while (v > 16 && n < 12) { v >>= 1; n++; }
        return v == 16 ? n + 1 : -1;
    }

    static String ignitionText(int v) {
        switch (v) { case 1: return "Locked"; case 2: return "Off"; case 3: return "Accessory"; case 4: return "On"; case 5: return "Starting"; default: return "—"; }
    }

    static Integer pick(Integer a, Integer b) { return a != null ? a : b; }
    /** Tyre pressure as text: bar when the scale is known, else the car's raw number (if short), else a dash. */
    boolean tyreRaw(int i) { return Double.isNaN(tyreBar[i]) && tyreRaw[i] > 0 && tyreRaw[i] <= 99999; }
    String tyreText(int i) { return tyreRaw(i) ? String.valueOf(tyreRaw[i]) : Draw.f2(tyreBar[i]); }
    /** Speed from the car, else from GPS. */
    double speedOrGps() { return Double.isNaN(speedKmh) ? gpsSpeedKmh : speedKmh; }

    /** Drive mode as the driver named it on this unit (see the mode chip), else "Mode N". */
    String modeName(int m) {
        String n = userModeName(m);
        if (n == null) n = builtInModeName(m);
        return n != null ? n : "Mode " + m;
    }
    /** The name the driver gave this mode number, or null. */
    /**
     * True when this car's "driver" climate zone turned out to be the left seat (checked by the
     * driver against the car's own climate screen). Only changes which side of the app shows it.
     */
    // ------------------------------------------------------------------ day / night look
    static final int THEME_AUTO = 0, THEME_DAY = 1, THEME_NIGHT = 2;
    int theme() { int t = prefs.getInt("theme", THEME_AUTO); return t < 0 || t > 2 ? THEME_AUTO : t; }
    void setTheme(int t) { prefs.edit().putInt("theme", t).apply(); }
    final AutoNight autoNight = new AutoNight();
    { autoNight.fresh = true; }

    /** True when the night look should show now. Called on the screen thread. */
    boolean wantNight(long now) {
        int t = theme();
        if (t == THEME_DAY) return false;
        if (t == THEME_NIGHT) return true;
        // Sunset and sunrise where the car is (driver, 2026-12-19: the headlight flag doesn't work on this car).
        // The place: the GPS now, else where it was last seen; only with neither, the car's night flag.
        double la = lat, lo = lon;
        if (!Double.isNaN(la) && gpsFresh()) {
            if (now - locSavedAt > 600000) { locSavedAt = now; prefs.edit().putFloat("loc.lat", (float) la).putFloat("loc.lon", (float) lo).apply(); }
        } else if (prefs.contains("loc.lat")) { la = prefs.getFloat("loc.lat", 0); lo = prefs.getFloat("loc.lon", 0); }
        else return remember(autoNight.step(night, now));
        boolean dark = TrailLog.sunElevation(now, la, lo) < SUNSET_DEG;
        return remember(autoNight.step(dark ? 1 : 0, now));
    }
    /**
     * The look shown last is kept (driver, 2026-12-19): H6 Dash starts in it, so it doesn't open in day and
     * flick to night a few seconds later. The first answer after a start is taken at once.
     */
    private boolean remember(boolean shown) {
        if (shown != prefs.getBoolean(K_NIGHT_LAST, false)) prefs.edit().putBoolean(K_NIGHT_LAST, shown).apply();
        return shown;
    }
    static final String K_NIGHT_LAST = "night.last";
    /** The sun's centre this far below the horizon is sunset / sunrise (as the almanac gives them). */
    static final double SUNSET_DEG = -0.833;
    private long locSavedAt;

    /**
     * Follows sunset and sunrise (2026-12-19; before, the car's night flag, which doesn't come on here),
     * with a short wait each way so a tunnel or a bridge doesn't flick
     * the screen back and forth: 3 s of night before going dark, 20 s of day before going light.
     * With no flag from the car it stays as it is.
     */
    static final class AutoNight {
        static final long TO_NIGHT_MS = 3000, TO_DAY_MS = 20000;
        boolean shown;
        /** Just started: the first answer counts at once. */
        boolean fresh;
        private long since = -1;
        boolean step(Integer flag, long now) {
            if (flag == null) { since = -1; return shown; }
            boolean want = flag != 0;
            if (fresh) { fresh = false; shown = want; since = -1; return shown; }
            if (want == shown) { since = -1; return shown; }
            if (since < 0 || now < since) since = now;
            if (now - since >= (want ? TO_NIGHT_MS : TO_DAY_MS)) { shown = want; since = -1; }
            return shown;
        }
    }

    boolean climateSidesSwapped() { return prefs.getBoolean("climate.swap", false); }
    void setClimateSidesSwapped(boolean on) { prefs.edit().putBoolean("climate.swap", on).apply(); }

    /** The driver's name for a mode the app doesn't know (a stored name for a known mode is ignored). */
    String userModeName(int m) { return m < 0 || m >= 0xFF || builtInModeName(m) != null ? null : prefs.getString("mode.name." + m, null); }
    void setModeName(int m, String name) {
        if (m < 0) return;
        if (name == null) prefs.edit().remove("mode.name." + m).apply();
        else prefs.edit().putString("mode.name." + m, name).apply();
    }

    /** A small enum/level value, or null when it is out of range (e.g. 0xFF = invalid on the bus). */
    static Integer level(Integer v, int max) { return v == null || v < 0 || v > max ? null : v; }
    static Integer toBool(double d) { return Double.isNaN(d) ? null : (d != 0 ? 1 : 0); }
    static int toInt(double d) { return Double.isNaN(d) ? -1 : (int) Math.round(d); }
    /** The warmest any outside sensor says (the car's, the engine ECU's, Android's), for what must never run on a warm day. */
    double outsideWarmest() {
        double w = outsideC;
        for (double t : new double[]{outsideCar, outsideEcu, outsideStd}) if (!Double.isNaN(t) && !(t <= w)) w = t;
        return w;
    }
    /** The result the cluster gave for this theme request (0: done, 6: busy), or null while it hasn't answered it. */
    Integer clusterThemeAnswer(int sequence, int id) {
        byte[] b = bytes(P_V_CLUSTER_THEME);
        if (b == null || b.length < 5) return null;
        return ((b[0] & 0xFF) | (b[1] & 0xFF) << 8) == sequence && ((b[2] & 0xFF) | (b[3] & 0xFF) << 8) == id ? Integer.valueOf(b[4]) : null;
    }
    /** The design the cluster last said yes to since the head unit started (0: none yet), or -1 when it can't be read. */
    int clusterThemeShown() {
        byte[] b = bytes(P_V_CLUSTER_THEME);
        return b == null || b.length < 5 ? -1 : b[4] != 0 ? 0 : (b[2] & 0xFF) | (b[3] & 0xFF) << 8;
    }
    /**
     * The drive mode command (one byte, its own numbering) and the car's answer: byte 0 is the mode the car is really in
     * (numbered as function 57), byte 1 the command. Function 57 itself only repeats the command on this car.
     */
    static final int P_V_DRIVE_COMMAND = 0x21703811, P_V_DRIVE_STATE = 0x2170381b;
    /** The mode the car says it's in, or -1 when it doesn't say. */
    int driveModeReal() { byte[] b = bytes(P_V_DRIVE_STATE); return b == null || b.length < 2 ? -1 : b[0] & 0xFF; }
    int warningsNow() { try { return telltaleWord(bytes(P_V_TELLTALE)); } catch (Throwable t) { return -1; } }
    static double intToD(Integer i) { return i == null ? Double.NaN : i; }
    static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
    /** Cluster outside temperature: raw x 0.5 - 40 (GWM's home screen); 0 (nothing sent yet, it would be -40), 0xFF and out-of-range raw are no value. */
    static double clusterOutsideC(Integer raw) {
        if (raw == null || raw <= 0 || raw >= 0xFF) return Double.NaN;
        return sane(raw * 0.5 - 40, -50, 70);
    }
    /** Cluster fuel range in km; 0xFFFF / 0x7FF and other sentinels fall outside 0..2000. */
    static double clusterRangeKm(Integer raw) { return raw == null ? Double.NaN : sane(raw, 0, 2000); }

    static double sane(double v, double lo, double hi) { return (Double.isNaN(v) || v < lo || v > hi) ? Double.NaN : v; }

    // ------------------------------------------------------------------ demo data
    private void demoTick() {
        double t = tick * 0.25;
        speedKmh = 62 + 20 * Math.sin(t / 9.0);
        rpm = 2200 + 900 * Math.sin(t / 5.0);
        gearSel = 8; gearCur = 128;
        // only what this H6 really reports: no torque split, gearbox temperature or seat ventilation (2026-12-22)
        frontTq = rearTq = Double.NaN; ventFitted = false;
        gLon = 0.25 * Math.sin(t / 3.0); gLat = 0.35 * Math.sin(t / 4.3);
        for (int i = 0; i < 4; i++) wheelKmh[i] = speedKmh * (1 + 0.02 * i); dctGear = 4; coupling = 30 + 25 * Math.sin(t / 3.0);
        gPeak[0] = 0.62; gPeak[1] = 0.41; gPeak[2] = 0.55; gPeak[3] = 0.48;
        outsideC = 24; cabinC = 22.5; fuelPct = 64; rangeKm = 412; odoKm = 38412; ignition = 4;
        parkBrake = 0; night = 0; fuelLow = 0; diffFront = 0; diffMid = 0; diffRear = 0;
        baroKpa = 87.4; soc = 86; driveMode = 3; airflow = 1;
        mediaVol = 12; mediaVolMax = 39; battV = 14.1; battSoh = 78; steerDeg = 90 * Math.sin(t / 4.0);
        double[] tp = {2.31, 2.29, 2.36, 2.34}; double[] tt = {34, 35, 32, 33};
        for (int i = 0; i < 4; i++) { tyreBar[i] = tp[i]; tyreC[i] = tt[i]; tyreRaw[i] = (int) (tp[i] * 100000); }
        slot[0] = 92; slot[1] = 104; slot[2] = 47; slot[3] = Double.NaN;
        slot[4] = 0.8 + 0.4 * Math.sin(t / 3.0); slot[5] = 14.1;
        engLoad = 46 + 18 * Math.sin(t / 3.0); throttle = 31 + 15 * Math.sin(t / 3.0);
        airGs = 24 + 9 * Math.sin(t / 3.0); fuelLh = Elm.litresPerHourFromAir(airGs); fuelFromAir = true;
        hvacPower = 1; ac = 1; auto = 1; recirc = 0; dual = 1; frontDef = 0; rearDef = 0;
        brakeOn = 0; handbrake = 0; pedalPct = 34; torqueNm = 212; torqueReqNm = 226; brakeC = 165; tcCut = 0;
        tDriver = 21.5; tPass = 22.0; fan = 3; seatHeatD = 1; seatHeatP = 0; seatVentD = 0; seatVentP = 0; wheelHeat = 0;
        altM = 1386; altIsMsl = true; headingDeg = 38; gpsFix = true; gpsSpeedKmh = speedKmh;
        if (!tiltSensor) { pitch = 4.2 * Math.sin(t / 7.0) + 6; roll = 2.1 * Math.sin(t / 5.0) - 1; notePeaks(); }
        lastData = System.currentTimeMillis();
    }

    // ------------------------------------------------------------------ incline + GPS
    private SensorManager sm;
    final float[] grav = new float[3];          // smoothed gravity as the sensor reports it
    final float[] acc = new float[3];           // raw accelerometer, lightly smoothed (gravity + the car's push)
    boolean haveGrav, haveAcc, gravSensor;
    String tiltSensorName = "";
    private final Tilt.ForwardLearner fwdL = new Tilt.ForwardLearner();
    private final Tilt.LevelLearner levelL = new Tilt.LevelLearner();
    private double learnSpeed = Double.NaN, learnHeading = Double.NaN;
    private long learnAt, fwdSavedN;
    private final SensorEventListener tiltL = new SensorEventListener() {
        public void onSensorChanged(SensorEvent e) {
            boolean isGrav = e.sensor.getType() == Sensor.TYPE_GRAVITY;
            if (!isGrav) {
                if (!haveAcc) { System.arraycopy(e.values, 0, acc, 0, 3); haveAcc = true; }
                for (int i = 0; i < 3; i++) acc[i] += 0.3f * (e.values[i] - acc[i]);
                if (gravSensor) return;              // gravity comes from its own sensor
            }
            float a = isGrav ? 0.25f : 0.06f;   // low-pass harder on raw accel
            if (!haveGrav) { System.arraycopy(e.values, 0, grav, 0, 3); haveGrav = true; }
            for (int i = 0; i < 3; i++) grav[i] += a * (e.values[i] - grav[i]);
            computeTilt();
        }
        public void onAccuracyChanged(Sensor s, int a) {}
    };

    private double[] pref3(String k) {
        if (!prefs.contains(k + ".x")) return null;
        return Tilt.unit(new double[] { prefs.getFloat(k + ".x", 0f), prefs.getFloat(k + ".y", 0f), prefs.getFloat(k + ".z", 0f) });
    }
    private void put3(String k, double[] v) {
        prefs.edit().putFloat(k + ".x", (float) v[0]).putFloat(k + ".y", (float) v[1]).putFloat(k + ".z", (float) v[2]).apply();
    }
    private static double[] d3(float[] f) { return new double[] { f[0], f[1], f[2] }; }

    /** Up: "Set level here" (zero.*), else the driving average (auto.*), else the sensor axis nearest gravity. */
    double[] tiltUp() {
        double[] u = pref3("zero");
        if (u == null) u = pref3("auto");
        return u != null ? u : Tilt.snap(d3(grav));
    }
    double[] tiltForward(double[] up) {
        double[] f = pref3("fwd");
        if (f == null || Tilt.unit(Tilt.reject(f, up)) == null) f = Tilt.guessForward(up);
        // "Swap pitch/roll" turns forward a quarter turn about up, for a sensor turned 90 degrees.
        if (prefs.getBoolean("swap.tilt", false)) f = Tilt.cross(Tilt.unit(Tilt.reject(f, up)), up);
        return f;
    }

    private void computeTilt() {
        double[] up = tiltUp();
        double[] pr = Tilt.angles(d3(grav), up, tiltForward(up));
        double p = pr[0], r = pr[1];
        if (prefs.getBoolean("invert.roll", false)) r = -r;
        pitch = wrap(p); roll = wrap(r);
        notePeaks();
    }

    /** Where the level and forward came from, for the card, reports and the drive log. */
    String tiltNote() {
        if (!tiltSensor) return "no tilt sensor";
        String lv = prefs.contains("zero.x") ? "level set" : prefs.contains("auto.x") ? "level from driving" : "no level yet";
        String fw = prefs.contains("fwd.x") ? "forward learned" : "forward guessed";
        return lv + "; " + fw + "; " + (gravSensor ? "gravity" : "accelerometer") + " sensor " + tiltSensorName;
    }
    boolean levelKnown() { return prefs.contains("zero.x") || prefs.contains("auto.x"); }

    /** Once a second while driving: learn forward from speeding up / braking, and level from the average. */
    void learnTilt(long now) {
        if (!tiltSensor || !haveGrav || demo || now - learnAt < 1000) return;
        double dt = (now - learnAt) / 1000.0, v = speedKmh;
        boolean fresh = now - gpsSpeedAt < 3000;
        double hd = fresh ? headingDeg : Double.NaN;
        if (learnAt != 0 && dt < 1.6 && !Double.isNaN(v) && !Double.isNaN(learnSpeed) && v > 5 && learnSpeed > 5) {
            double turn = Double.isNaN(hd) || Double.isNaN(learnHeading) ? 0 : Math.abs(wrap(hd - learnHeading));
            double[] up = tiltUp();
            // not in reverse: the speed still reads positive there, so speeding up backwards taught "forward" the wrong way
            if (turn < 5 && haveAcc && gearSel != 2 && fwdL.add(d3(acc), gravSensor ? d3(grav) : null, up, (v - learnSpeed) / 3.6 / dt)) {
                double[] f = fwdL.forward();
                // Learning only sharpens the direction; it never turns it round. Each new session's learning could
                // come out backwards and flip pitch, so "Invert pitch" had to be pressed again and again (2026-12-17).
                if (f != null) {
                    double[] was = pref3("fwd");
                    if (was == null) was = Tilt.guessForward(up);
                    if (was != null && Tilt.dot(f, was) < -0.3) f = new double[]{-f[0], -f[1], -f[2]};
                }
                if (f != null && fwdL.n - fwdSavedN >= 10) {
                    boolean first = !prefs.contains("fwd.x");
                    put3("fwd", f); fwdSavedN = fwdL.n;
                    if (first) L.i(String.format(Locale.US, "tilt: forward learned (%.2f, %.2f, %.2f) from %d s, agreement %.2f",
                            f[0], f[1], f[2], fwdL.n, fwdL.agreement()));
                    computeTilt();
                }
            }
            if (v > 15 && !prefs.contains("zero.x")) {
                levelL.add(d3(grav));
                double[] u = levelL.up();
                if (u != null && levelL.n % 60 == 0) {
                    if (!prefs.contains("auto.x")) L.i(String.format(Locale.US, "tilt: level from driving (%.2f, %.2f, %.2f)", u[0], u[1], u[2]));
                    put3("auto", u); computeTilt();
                }
            }
        }
        learnAt = now; learnSpeed = v; learnHeading = hd;
    }

    /** Car speed units: 0 = not yet checked (taken as CAN steps), 1 = km/h, 2 = m/s, 3 = CAN steps. */
    static final int SPEED_UNSET = 0, SPEED_KMH = 1, SPEED_MS = 2, SPEED_STEPS = 3;
    static final double CAN_STEP_KMH = 0.05625;
    private int speedUnit;
    private boolean rangeInM;
    private int votesUnit, votes;
    volatile long gpsSpeedAt;

    static double scaleOf(int unit) {
        return unit == SPEED_KMH ? 1.0 : unit == SPEED_MS ? 3.6 : CAN_STEP_KMH;
    }
    double speedScale() { return scaleOf(speedUnit); }

    /** Once a second while moving with a fresh GPS speed: which unit makes the car's number agree with GPS? */
    void learnSpeedUnit(double raw) {
        double g = gpsSpeedKmh;
        if (Double.isNaN(raw) || raw < 3 || Double.isNaN(g) || g < 12 || System.currentTimeMillis() - gpsSpeedAt > 3000) return;
        int u = SPEED_UNSET;
        for (int c : new int[] { SPEED_KMH, SPEED_MS, SPEED_STEPS }) {
            double r = raw * scaleOf(c) / g;     // 1.0 when this unit matches GPS
            if (r > 0.75 && r < 1.3) u = c;
        }
        if (u == SPEED_UNSET) { votes = 0; votesUnit = SPEED_UNSET; return; }
        if (u != votesUnit) { votesUnit = u; votes = 0; }
        if (++votes >= 8 && u != speedUnit) {
            speedUnit = u;
            prefs.edit().putInt("speed.unit", u).apply();
            L.i("speed unit set from GPS: " + unitName(u) + " (car " + raw + ", GPS " + g + " km/h)");
        }
    }
    private static String unitName(int u) {
        return u == SPEED_KMH ? "km/h" : u == SPEED_MS ? "m/s" : "0.05625 km/h steps";
    }
    String speedUnitNote() {
        return speedUnit == SPEED_UNSET ? "0.05625 km/h steps, not yet checked against GPS"
                : unitName(speedUnit) + ", checked against GPS";
    }

    /** Rolling faster than walking pace (real data only): typing and list dialogs wait until parked. */
    boolean moving() { return !demo && !Double.isNaN(speedKmh) && speedKmh > 8; }

    void notePeaks() {
        if (!Double.isNaN(pitch) && (Double.isNaN(maxPitch) || Math.abs(pitch) > maxPitch)) maxPitch = Math.abs(pitch);
        if (!Double.isNaN(roll) && (Double.isNaN(maxRoll) || Math.abs(roll) > maxRoll)) maxRoll = Math.abs(roll);
    }

    static double wrap(double a) { while (a > 180) a -= 360; while (a < -180) a += 360; return a; }

    /** "Invert pitch": turns the stored forward direction round, so learning keeps it that way from then on. */
    void flipForward() {
        double[] up = tiltUp(), f = pref3("fwd");   // the stored direction, before any "Swap pitch/roll" turn
        if (f == null) f = Tilt.guessForward(up);
        if (f == null) return;
        put3("fwd", new double[]{-f[0], -f[1], -f[2]});
        L.i("tilt: forward turned round by Invert pitch");
        maxPitch = Double.NaN;
        computeTilt();
    }

    /**
     * Battery watch: with the engine off, a resting 12 V battery under 12.0 V is getting flat (the screen,
     * fans and lights drain it). Remembered so the header can warn; cleared once the engine charges it.
     */
    void noteBattery(long now) {
        double v = battV;
        if (Double.isNaN(v)) v = slot[5];
        if (Double.isNaN(v)) return;
        // Engine on/off from the ignition (Auto.running): this H6's own rpm reads 0, so without the dongle the
        // rpm alone said "off" for good, and the cranking dip stuck as a low battery. The dip while starting
        // (ignition START) and the first seconds after aren't resting volts either.
        boolean running = Auto.running(this);
        if (running || ignition == 5) engineActiveAt = now;
        if (running && v > 13.0) { battLowV = Double.NaN; return; }
        if (now - engineActiveAt < 10000) return;
        boolean engineOff = true;
        if (engineOff && v < BATT_LOW_V && (Double.isNaN(battLowV) || v < battLowV)) {
            if (Double.isNaN(battLowV)) L.i("battery: " + v + " V with the engine off");
            battLowV = v; battLowAt = now;
        }
    }
    static final double BATT_LOW_V = 12.0;
    private long engineActiveAt;

    /** The 12 V battery volts: the car's own sensor, else the dongle. */
    double batteryVolts() { return !Double.isNaN(battV) ? battV : slot[5]; }

    /** Engine warm-up: 0..1 from oil (or coolant) temperature; >= 1 warm. NaN when neither is known. */
    double warmth() {
        double oil = slot[1], cool = slot[0];
        if (!Double.isNaN(oil)) return Math.max(0, Math.min(1.2, (oil - 20) / (WARM_OIL_C - 20)));
        if (!Double.isNaN(cool)) return Math.max(0, Math.min(1.2, (cool - 20) / (WARM_COOLANT_C - 20)));
        return Double.NaN;
    }
    static final double WARM_OIL_C = 80, WARM_COOLANT_C = 80;

    /** Make the current attitude the new level reference. */
    void zeroTilt() {
        if (!haveGrav) return;
        prefs.edit().putFloat("zero.x", grav[0]).putFloat("zero.y", grav[1]).putFloat("zero.z", grav[2]).apply();
        L.i(String.format(Locale.US, "tilt: level set at (%.2f, %.2f, %.2f)", grav[0], grav[1], grav[2]));
        maxPitch = maxRoll = Double.NaN;
        computeTilt();
    }

    private LocationManager lm;
    private volatile long ggaAltMs;
    private final LocationListener locL = new LocationListener() {
        public void onLocationChanged(Location l) {
            gpsFix = true; lastFixMs = System.currentTimeMillis();
            // Location altitude is height above the WGS84 ellipsoid (what Engineering Mode shows).
            // Prefer the sea-level figure from the NMEA GGA sentence when we have a recent one.
            if (l.hasAltitude() && System.currentTimeMillis() - ggaAltMs > 5000 && !Double.isNaN(sane(l.getAltitude(), -500, 9000))) { altM = l.getAltitude(); altIsMsl = false; }
            if (l.hasSpeed()) { gpsSpeedKmh = l.getSpeed() * 3.6; gpsSpeedAt = System.currentTimeMillis(); }
            lat = l.getLatitude(); lon = l.getLongitude(); fixAt = System.currentTimeMillis();
            if (l.hasBearing() && l.hasSpeed()) gTurn(fixAt, l.getBearing(), l.getSpeed() * 3.6);
            if (l.hasBearing() && l.hasSpeed() && l.getSpeed() > 1.5f) headingDeg = l.getBearing();
        }
        public void onStatusChanged(String p, int s, Bundle b) {}
        public void onProviderEnabled(String p) { gpsEnabled = true; }
        public void onProviderDisabled(String p) { gpsEnabled = false; gpsFix = false; }
    };
    private Object gnssCb, nmeaL;   // typed as Object so the class still loads if the API is missing

    /** Parse one NMEA sentence. Only GGA is used: fix quality, satellites in use, altitude above sea level. */
    void onNmea(String msg) {
        if (msg == null) return;
        for (String line : msg.split("\\$")) {
            if (line.length() < 6) continue;
            int star = line.indexOf('*');
            String body = star > 0 ? line.substring(0, star) : line.trim();
            String[] f = body.split(",", -1);
            if (f.length < 12 || !f[0].endsWith("GGA")) continue;
            try {
                int q = f[6].isEmpty() ? 0 : Integer.parseInt(f[6].trim());
                if (!f[7].isEmpty()) satsUsed = Integer.parseInt(f[7].trim());
                double a = f[9].isEmpty() ? Double.NaN : sane(Double.parseDouble(f[9].trim()), -500, 9000);
                if (q > 0 && !Double.isNaN(a)) {
                    altM = a;
                    altIsMsl = true; ggaAltMs = System.currentTimeMillis();
                    gpsFix = true; lastFixMs = ggaAltMs;
                }
            } catch (NumberFormatException ignore) {}
        }
    }

    private void startGps() {
        lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        gpsProvider = lm.getAllProviders().contains(LocationManager.GPS_PROVIDER);
        if (!gpsProvider) return;
        gpsEnabled = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        Handler h = new Handler(Looper.getMainLooper());
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locL, Looper.getMainLooper());
        } catch (SecurityException e) {
            gpsDenied = true; L.w("gps: location permission denied: " + e.getMessage()); return;
        }
        try {
            android.location.GnssStatus.Callback cb = new android.location.GnssStatus.Callback() {
                @Override public void onSatelliteStatusChanged(android.location.GnssStatus st) {
                    int n = st.getSatelliteCount(), used = 0;
                    for (int i = 0; i < n; i++) if (st.usedInFix(i)) used++;
                    satsSeen = n; satsUsed = used;
                }
                @Override public void onStopped() { satsSeen = -1; }
            };
            if (lm.registerGnssStatusCallback(cb, h)) gnssCb = cb;
        } catch (Throwable t) { L.w("gnss status: " + t); }
        try {
            android.location.OnNmeaMessageListener nl = new android.location.OnNmeaMessageListener() {
                @Override public void onNmeaMessage(String message, long timestamp) { onNmea(message); }
            };
            if (lm.addNmeaListener(nl, h)) nmeaL = nl;
        } catch (Throwable t) { L.w("nmea: " + t); }
        Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        if (last == null) last = lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER);
        // A last-known fix only seeds the altitude if it is recent (the car may have moved since).
        if (last != null && last.hasAltitude() && Double.isNaN(altM)
                && Math.abs(System.currentTimeMillis() - last.getTime()) < 30 * 60_000L) {
            altM = last.getAltitude(); altIsMsl = false;
        }
    }

    /** True while the GPS has a fix from the last few seconds. */
    boolean gpsFresh() { return demo || System.currentTimeMillis() - lastFixMs < 5000; }

    /** Short GPS status for the Trail page. */
    String gpsText() {
        if (demo) return "GPS 9 satellites";
        if (!gpsProvider) return "no GPS on this unit";
        if (gpsDenied) return "no location permission";
        if (!gpsEnabled) return "GPS off in Android settings";
        boolean fresh = System.currentTimeMillis() - lastFixMs < 5000;
        if (fresh) return satsUsed > 0 ? "GPS " + satsUsed + " satellites" : "GPS fix";
        return satsSeen > 0 ? "GPS searching, " + satsSeen + " seen" : "GPS searching";
    }

    void startSensors() {
        try {
            sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
            Sensor gs = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
            Sensor as = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            gravSensor = gs != null && sm.registerListener(tiltL, gs, SensorManager.SENSOR_DELAY_UI);
            boolean accOn = as != null && sm.registerListener(tiltL, as, SensorManager.SENSOR_DELAY_UI);
            tiltSensor = gravSensor || accOn;
            Sensor s = gravSensor ? gs : as;
            tiltSensorName = s == null ? "" : s.getName() + " (" + s.getVendor() + ")";
            L.i("tilt: " + (gs == null ? "no gravity sensor" : "gravity " + gs.getName() + "/" + gs.getVendor())
                    + ", " + (as == null ? "no accelerometer" : "accelerometer " + as.getName() + "/" + as.getVendor() + " range " + as.getMaximumRange()));
        } catch (Throwable t) { tiltSensor = false; L.w("tilt: " + t); }
        try { startGps(); } catch (Throwable t) { L.w("gps: " + t); }
        RoadWatch.get(ctx).start(this);   // potholes, surface, snapshots (2026-12-18)
    }

    void stopSensors() {
        try { if (sm != null) sm.unregisterListener(tiltL); } catch (Throwable ignore) {}
        RoadWatch.get(ctx).stop(this);
        try { if (lm != null) lm.removeUpdates(locL); } catch (Throwable ignore) {}
        try { if (lm != null && gnssCb != null) lm.unregisterGnssStatusCallback((android.location.GnssStatus.Callback) gnssCb); } catch (Throwable ignore) {}
        try { if (lm != null && nmeaL != null) lm.removeNmeaListener((android.location.OnNmeaMessageListener) nmeaL); } catch (Throwable ignore) {}
        gnssCb = null; nmeaL = null;
        haveGrav = false; haveAcc = false;
    }

    /**
     * Read-only: logs every car property and vendor function value once, tagged with label, for
     * finding signals by comparing dumps (cold vs warm, idle vs revving). adb: am start -n
     * com.haval.h6dash/.MainActivity --es dumpall idle ; then logcat -s H6Dash | grep "dump idle".
     */
    /** Like CarBridge.render, but byte arrays in full hex (raw signal bytes). */
    static String dumpText(Object v) {
        if (v instanceof byte[]) {
            byte[] b = (byte[]) v; StringBuilder s = new StringBuilder("hex:");
            for (byte x : b) s.append(String.format(java.util.Locale.US, "%02x", x & 0xFF));
            return s.toString();
        }
        return CarBridge.render(v);
    }

    void dumpAll(final String label) {
        new Thread(new Runnable() { public void run() {
            String l = label == null ? "x" : label;
            int n = 0;
            try {
                for (CarBridge.Prop p : bridge.listProps()) {
                    L.i("dump " + l + " p 0x" + Integer.toHexString(p.id) + ":" + p.area + " " + p.name + " = " + dumpText(bridge.get(p.id, p.area)));
                    n++;
                }
                for (int fn = 0; fn <= 1830; fn = fn == 400 ? 1790 : fn + 1) {
                    Integer v = aptiv.value(fn);
                    if (v != null) { L.i("dump " + l + " f " + fn + " = " + v); n++; }
                }
                for (int fn = 0; fn <= 1830; fn = fn == 400 ? 1790 : fn + 1) {
                    int[] a = aptiv.valueArray(fn);
                    if (a != null && a.length > 0) { L.i("dump " + l + " a " + fn + " = " + java.util.Arrays.toString(a)); n++; }
                }
                for (int fn = 0; fn <= 80; fn++) {
                    Integer v = aptiv.hvacValue(fn);
                    if (v != null) { L.i("dump " + l + " h " + fn + " = " + v); n++; }
                }
            } catch (Throwable t) { L.w("dump " + l + ": " + t); }
            L.i("dump " + l + " done, " + n + " values");
        }}, "h6dash-dump").start();
    }
}
