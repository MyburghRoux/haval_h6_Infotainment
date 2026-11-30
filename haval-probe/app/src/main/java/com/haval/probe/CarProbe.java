package com.haval.probe;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * STEP 1 — read-only vehicle probe. No writes. Everything is wrapped so one
 * failure never stops the rest; each section reports what actually worked.
 *
 * Tiers (most reliable first):
 *   A. SystemProperties (aptiv.*)              -- should always work
 *   B. Settings.System (def_vehicle_* / audio) -- read, no car perms
 *   C. CarPropertyManager (android.car)        -- needs car perms; informative on denial
 *   D. AptivConfigurationManager getters       -- vendor API; exploratory
 */
public final class CarProbe {

    public static final String TAG = "HavalProbe";

    // CarProperty IDs seen in recon (recon/car_props.txt). area -> known meaning.
    private static final long[][] KNOWN = {
            // {propId, areaId}   (areaId 0 = global)
            {358614274L, 49},   // HVAC_TEMPERATURE_SET  driver/left   16..32
            {358614274L, 68},   // HVAC_TEMPERATURE_SET  passenger/right
            {358614275L, 49},
            {289472773L, 0},    // read-only int[]
            {291504388L, 0},    // read-only float
            {286261505L, 0},    // string
    };

    // def_vehicle_* / audio settings we decoded from GwmEngineerMode / GwmSetting.
    private static final String[] SETTINGS_INT = {
            "def_vehicle_hud_onoff", "def_vehicle_hud_hight", "def_vehicle_lane_support",
            "def_vehicle_side_assist", "def_vehicle_forward_assist_support",
            "def_vehicle_traffic_sign_onoff", "def_vehicle_smart_start_stop_onoff",
            "def_vehicle_steer_wheel_heat_onoff", "def_vehicle_wireless_power_charger_onoff",
            "def_vehicle_eps_steering_mode", "def_expert_esp_mode", "def_expert_driver_mode",
            "def_offroad_information_enable", "def_custom_tai_enable",
            "android.car.CLARIFI_STATUS", "android.car.NATURAL_SOUND_STATUS",
            "android.car.SPEED_COMPENSATION_LEVEL",
    };

    private static final String[] APTIV_PROPS = {
            "persist.sys.aptiv.product.vin", "persist.sys.aptiv.software",
            "persist.sys.aptiv.part.number", "persist.sys.aptiv.hut.type",
            "persist.sys.aptiv.product.model", "persist.sys.aptiv.hut.brand",
            "ro.build.fingerprint", "ro.build.tags",
    };

    public interface Sink { void line(String s); }

    private final Context ctx;
    private final Sink out;

    public CarProbe(Context ctx, Sink out) { this.ctx = ctx; this.out = out; }

    private void p(String s) { Log.i(TAG, s); out.line(s); }
    private void hdr(String s) { p(""); p("== " + s + " =="); }

    public void run() {
        p("Haval H6 vehicle probe — STEP 1 (read-only)");
        p("uid=" + android.os.Process.myUid() + "  pkg=" + ctx.getPackageName());
        tierA_systemProps();
        tierB_settings();
        tierC_carProperty();
        tierD_aptiv();
        p("");
        p("Probe complete. Full output also in: adb logcat -s " + TAG);
    }

    // ---- Tier A: SystemProperties ----
    private void tierA_systemProps() {
        hdr("A. SystemProperties (identity / system access)");
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class);
            for (String k : APTIV_PROPS) {
                Object v = get.invoke(null, k);
                p(pad(k) + " = " + v);
            }
        } catch (Throwable t) { p("FAILED: " + t); }
    }

    // ---- Tier B: Settings.System ----
    private void tierB_settings() {
        hdr("B. Settings.System (decoded def_* / audio keys)");
        for (String k : SETTINGS_INT) {
            try {
                int v = Settings.System.getInt(ctx.getContentResolver(), k);
                p(pad(k) + " = " + v);
            } catch (Settings.SettingNotFoundException e) {
                p(pad(k) + " = <not set>");
            } catch (Throwable t) {
                p(pad(k) + " = ERR " + t.getClass().getSimpleName());
            }
        }
    }

    // ---- Tier C: CarPropertyManager (android.car) ----
    private void tierC_carProperty() {
        hdr("C. CarPropertyManager (android.car — needs car perms)");
        Object car = null, mgr = null;
        try {
            Class<?> carCls = Class.forName("android.car.Car");
            final CountDownLatch latch = new CountDownLatch(1);
            ServiceConnection conn = new ServiceConnection() {
                public void onServiceConnected(ComponentName n, IBinder b) { latch.countDown(); }
                public void onServiceDisconnected(ComponentName n) {}
            };
            // Android 9 car-lib: createCar(Context, ServiceConnection) + connect()
            try {
                car = carCls.getMethod("createCar", Context.class, ServiceConnection.class)
                        .invoke(null, ctx, conn);
                carCls.getMethod("connect").invoke(car);
                if (!latch.await(5, TimeUnit.SECONDS)) p("  (connect timed out — trying sync API)");
            } catch (NoSuchMethodException nsme) {
                car = null;
            }
            if (car == null) { // newer sync API fallback
                car = carCls.getMethod("createCar", Context.class).invoke(null, ctx);
            }
            mgr = carCls.getMethod("getCarManager", String.class).invoke(car, "property");
            if (mgr == null) { p("  property manager = null (service missing?)"); return; }
            p("  CarPropertyManager bound: " + mgr.getClass().getName());
        } catch (Throwable t) {
            p("  bind FAILED: " + t);
            return;
        }

        // list configs
        try {
            Object list = mgr.getClass().getMethod("getPropertyList").invoke(mgr);
            if (list instanceof List) {
                List<?> cfgs = (List<?>) list;
                p("  configs available: " + cfgs.size());
                int shown = 0;
                for (Object c : cfgs) {
                    if (shown++ >= 40) { p("  …(" + (cfgs.size() - 40) + " more)"); break; }
                    p("    " + describeConfig(c));
                }
            }
        } catch (Throwable t) { p("  getPropertyList FAILED: " + t); }

        // read curated known IDs
        p("  -- reads (recon IDs) --");
        for (long[] k : KNOWN) {
            readOne(mgr, (int) k[0], (int) k[1]);
        }
    }

    private String describeConfig(Object cfg) {
        try {
            int id = (int) cfg.getClass().getMethod("getPropertyId").invoke(cfg);
            Object type = cfg.getClass().getMethod("getPropertyType").invoke(cfg);
            int[] areas = (int[]) cfg.getClass().getMethod("getAreaIds").invoke(cfg);
            StringBuilder a = new StringBuilder();
            for (int x : areas) a.append(x).append(" ");
            String tn = (type instanceof Class) ? ((Class<?>) type).getSimpleName() : String.valueOf(type);
            return "id=" + id + " type=" + tn + " areas=[" + a.toString().trim() + "]";
        } catch (Throwable t) { return "cfg? " + t.getClass().getSimpleName(); }
    }

    private void readOne(Object mgr, int propId, int areaId) {
        try {
            Object val;
            try {
                Object cpv = mgr.getClass().getMethod("getProperty", int.class, int.class)
                        .invoke(mgr, propId, areaId);
                val = cpv.getClass().getMethod("getValue").invoke(cpv);
            } catch (NoSuchMethodException nsme) {
                Object cpv = mgr.getClass()
                        .getMethod("getProperty", Class.class, int.class, int.class)
                        .invoke(mgr, Object.class, propId, areaId);
                val = cpv.getClass().getMethod("getValue").invoke(cpv);
            }
            p("    read id=" + propId + " area=" + areaId + " -> " + render(val));
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            p("    read id=" + propId + " area=" + areaId + " -> ERR " + c.getClass().getSimpleName()
                    + (c.getMessage() != null ? " (" + c.getMessage() + ")" : ""));
        }
    }

    // ---- Tier D: AptivConfigurationManager getters ----
    private void tierD_aptiv() {
        hdr("D. AptivConfigurationManager getters (vendor API — exploratory)");
        Object acm = instantiate("aptiv.car.configuration.AptivConfigurationManager");
        if (acm == null) { p("  could not obtain AptivConfigurationManager (tried getInstance/ctor)"); }
        else {
            p("  got " + acm.getClass().getName());
            for (String m : new String[]{
                    "getConfigOmniviewSystem", "getConfigReverseVideo",
                    "getConfigSeatHeatingCoolingMassage", "getConfigSpeakerAmplifier",
                    "getConfigCarplayEnable", "getConfigCarplayWirelessEnable",
                    "getConfigAndroidAutoEnable", "getConfigVoiceRecognitionEnable",
                    "getConfigDriveHandleType", "getConfigProjectCode",
                    "getVehicleVin", "getSoftwareVersion", "getHardwareVersion", "getPartNumber"}) {
                callNoArg(acm, m);
            }
        }
    }

    private Object instantiate(String cls) {
        try {
            Class<?> c = Class.forName(cls);
            // try static getInstance(Context)
            try { return c.getMethod("getInstance", Context.class).invoke(null, ctx); } catch (Throwable ignore) {}
            // try static getInstance()
            try { return c.getMethod("getInstance").invoke(null); } catch (Throwable ignore) {}
            // try ctor(Context)
            try { return c.getConstructor(Context.class).newInstance(ctx); } catch (Throwable ignore) {}
            // try no-arg ctor
            try { return c.getConstructor().newInstance(); } catch (Throwable ignore) {}
        } catch (Throwable t) {
            p("  class not found: " + cls + " (" + t.getClass().getSimpleName() + ")");
        }
        return null;
    }

    private void callNoArg(Object obj, String method) {
        try {
            Method m = obj.getClass().getMethod(method);
            Object v = m.invoke(obj);
            p("    " + pad(method) + " -> " + render(v));
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            p("    " + pad(method) + " -> ERR " + c.getClass().getSimpleName());
        }
    }

    // ---- helpers ----
    private static String render(Object v) {
        if (v == null) return "null";
        if (v instanceof int[]) { int[] a = (int[]) v; StringBuilder b = new StringBuilder("["); for (int x : a) b.append(x).append(","); return b.append("]").toString(); }
        if (v instanceof byte[]) { byte[] a = (byte[]) v; return "byte[" + a.length + "]"; }
        return String.valueOf(v);
    }
    private static String pad(String s) {
        if (s.length() >= 44) return s;
        StringBuilder b = new StringBuilder(s);
        while (b.length() < 44) b.append(' ');
        return b.toString();
    }
}
