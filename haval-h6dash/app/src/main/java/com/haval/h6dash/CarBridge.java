package com.haval.h6dash;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * READ-ONLY bridge to android.car (CarPropertyManager) via reflection, so the
 * app builds with no car SDK and degrades cleanly when the service is missing.
 * Same connect/read path the haval-probe / haval-monitor verified on the unit.
 * There is deliberately no write method in this class.
 */
final class CarBridge {

    private final Context ctx;
    private volatile Object car, prop;
    private volatile boolean connected;
    private String status = "not connected";

    CarBridge(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    boolean isConnected() { return connected; }
    String status() { return status; }

    /** Blocking; call off the UI thread. */
    String connect() {
        try {
            Class<?> carCls = Class.forName("android.car.Car");
            final CountDownLatch latch = new CountDownLatch(1);
            ServiceConnection conn = new ServiceConnection() {
                public void onServiceConnected(ComponentName n, IBinder b) { latch.countDown(); }
                public void onServiceDisconnected(ComponentName n) { connected = false; }
            };
            Object c = null;
            try {
                c = carCls.getMethod("createCar", Context.class, ServiceConnection.class).invoke(null, ctx, conn);
                carCls.getMethod("connect").invoke(c);
                latch.await(5, TimeUnit.SECONDS);
            } catch (NoSuchMethodException nsme) {
                c = null;
            }
            if (c == null) c = carCls.getMethod("createCar", Context.class).invoke(null, ctx);
            car = c;
            prop = carCls.getMethod("getCarManager", String.class).invoke(c, "property");
            final Object carObj = c;
            final Class<?> cc = carCls;
            new Thread(new Runnable() { public void run() { probeObd2(cc, carObj); } }, "obd2-probe").start();
            if (prop == null) return status = "car service has no property manager";
            connected = true;
            return status = "car connected";
        } catch (ClassNotFoundException e) {
            return status = "android.car not on this device";
        } catch (Throwable t) {
            return status = "car bind failed: " + why(t);
        }
    }

    void disconnect() {
        try { if (car != null) car.getClass().getMethod("disconnect").invoke(car); } catch (Throwable ignore) {}
        connected = false;
    }

    final Backoff backoff = new Backoff();

    /** Raw value object (Float/Integer/Boolean/Integer[]/...) or null when unavailable. */
    Object get(int id, int area) {
        Object p = prop;
        if (p == null) return null;
        long k = Backoff.key(id, area), now = System.currentTimeMillis();
        if (backoff.skip(k, now)) return null;
        Object v = read(p, id, area);
        if (v == FAILED) return null;            // the call broke: not the car saying "no value"
        if (v == null) backoff.miss(k, now); else backoff.hit(k);
        return v;
    }
    private static final Object FAILED = new Object();

    private Object read(Object p, int id, int area) {
        try {
            Object cpv = null;
            Method m2 = mGet2;
            if (m2 == null && !noGet2) {
                try { m2 = mGet2 = p.getClass().getMethod("getProperty", int.class, int.class); }
                catch (NoSuchMethodException nsme) { noGet2 = true; }
            }
            if (m2 != null) {
                cpv = m2.invoke(p, id, area);
            } else {
                // Android 9's CarPropertyManager only has getProperty(Class, id, area), and it throws
                // unless the class matches the value's exact class, so ask for the type the id encodes.
                Method m3 = mGet3;
                if (m3 == null) m3 = mGet3 = p.getClass().getMethod("getProperty", Class.class, int.class, int.class);
                cpv = getTyped(m3, p, id, area);
            }
            if (cpv == null) return null;
            return cpv.getClass().getMethod("getValue").invoke(cpv);
        } catch (Throwable t) {
            return FAILED;
        }
    }

    private volatile Method mGet2, mGet3;
    // id -> class getProperty(Class, ..) accepted, and id -> time when no class did.
    private final Map<Integer, Class<?>> typeHit = new java.util.concurrent.ConcurrentHashMap<Integer, Class<?>>();
    private final Map<Integer, Long> typeMiss = new java.util.concurrent.ConcurrentHashMap<Integer, Long>();
    private static final Class<?>[] CANDIDATES = {
        Float.class, Integer.class, Boolean.class, Long.class, Integer[].class, Float[].class,
        Long[].class, String.class, byte[].class, Object[].class, Object.class };

    /**
     * Android 9 only has getProperty(Class, id, area) and throws IllegalArgumentException
     * unless the class is the value's exact class. Ask for the type the id encodes first;
     * if the vendor declared it differently, try the other value classes once and remember
     * which one worked. Ids nothing works for are left alone for 60 s.
     */
    private Object getTyped(Method m3, Object p, int id, int area) throws Exception {
        Class<?> known = typeHit.get(id);
        if (known != null) {
            try { return m3.invoke(p, known, id, area); }
            catch (java.lang.reflect.InvocationTargetException ite) {
                if (!(ite.getCause() instanceof IllegalArgumentException)) throw ite;
                typeHit.remove(id);
            }
        }
        Long miss = typeMiss.get(id);
        if (miss != null && System.currentTimeMillis() - miss < 60000) return null;
        Class<?> first = typeOf(id);
        for (int i = -1; i < CANDIDATES.length; i++) {
            Class<?> c = i < 0 ? first : CANDIDATES[i];
            if (i >= 0 && c == first) continue;
            try {
                Object v = m3.invoke(p, c, id, area);
                typeHit.put(id, c);
                typeMiss.remove(id);
                return v;
            } catch (java.lang.reflect.InvocationTargetException ite) {
                if (!(ite.getCause() instanceof IllegalArgumentException)) throw ite;
            }
        }
        typeMiss.put(id, System.currentTimeMillis());
        return null;
    }
    private volatile boolean noGet2;

    /** Java class CarPropertyValue holds for a VHAL property id (type bits 0x00ff0000). */
    static Class<?> typeOf(int id) {
        switch (id & 0x00ff0000) {
            case 0x00100000: return String.class;
            case 0x00200000: return Boolean.class;
            case 0x00400000: return Integer.class;
            case 0x00410000: return Integer[].class;
            case 0x00500000: return Long.class;
            case 0x00510000: return Long[].class;
            case 0x00600000: return Float.class;
            case 0x00610000: return Float[].class;
            case 0x00700000: return byte[].class;
            default: return Object[].class;   // MIXED
        }
    }

    /** Numeric read: Float/Integer/Long/Boolean -> double, else NaN. */
    double num(int id, int area) {
        return toNum(get(id, area));
    }

    static double toNum(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        if (v instanceof int[] && ((int[]) v).length == 1) return ((int[]) v)[0];
        if (v instanceof float[] && ((float[]) v).length == 1) return ((float[]) v)[0];
        if (v instanceof Object[] && ((Object[]) v).length == 1) return toNum(((Object[]) v)[0]);
        return Double.NaN;
    }

    /** Every property config the car service reports. */
    List<Prop> listProps() {
        List<Prop> out = new ArrayList<Prop>();
        Object p = prop;
        if (p == null) return out;
        try {
            Object list = p.getClass().getMethod("getPropertyList").invoke(p);
            if (list instanceof List) {
                for (Object c : (List<?>) list) {
                    try {
                        int id = (Integer) c.getClass().getMethod("getPropertyId").invoke(c);
                        int[] areas = null;
                        try { areas = (int[]) c.getClass().getMethod("getAreaIds").invoke(c); } catch (Throwable ignore) {}
                        if (areas == null || areas.length == 0) areas = new int[]{0};
                        for (int a : areas) out.add(new Prop(id, a, nameFor(id)));
                    } catch (Throwable ignore) { }
                }
            }
        } catch (Throwable t) {
            Log.w(Pal.TAG, "listProps: " + t);
        }
        Collections.sort(out, new Comparator<Prop>() {
            public int compare(Prop a, Prop b) {
                boolean ka = a.known(), kb = b.known();
                if (ka != kb) return ka ? -1 : 1;
                int c = a.name.compareToIgnoreCase(b.name);
                return c != 0 ? c : (a.area - b.area);
            }
        });
        return out;
    }

    static String render(Object v) {
        if (v == null) return "—";
        if (v instanceof Float || v instanceof Double) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) return String.valueOf(d);
            if (d == Math.rint(d) && Math.abs(d) < 1e12) return String.valueOf((long) d);
            return String.valueOf(Math.round(d * 100.0) / 100.0);
        }
        if (v instanceof int[]) {
            int[] a = (int[]) v; StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < a.length && i < 24; i++) { if (i > 0) b.append(','); b.append(a[i]); }
            if (a.length > 24) b.append(",…");
            return b.append(']').toString();
        }
        if (v instanceof float[]) {
            float[] a = (float[]) v; StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < a.length && i < 16; i++) { if (i > 0) b.append(','); b.append(a[i]); }
            if (a.length > 16) b.append(",…");
            return b.append(']').toString();
        }
        if (v instanceof byte[]) return "bytes(" + ((byte[]) v).length + ")";
        if (v instanceof Object[]) {
            Object[] a = (Object[]) v; StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < a.length && i < 16; i++) { if (i > 0) b.append(','); b.append(a[i]); }
            return b.append(']').toString();
        }
        String s = String.valueOf(v);
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    static String why(Throwable t) {
        Throwable c = t.getCause() != null ? t.getCause() : t;
        return c.getClass().getSimpleName() + (c.getMessage() != null ? " (" + c.getMessage() + ")" : "");
    }

    static final class Prop {
        final int id, area; final String name;
        Prop(int id, int area, String name) { this.id = id; this.area = area; this.name = name; }
        boolean known() { return !name.startsWith("0x"); }
        String key() { return "p:" + id + ":" + area; }
    }

    static String nameFor(int id) {
        String n = NAMES.get(id);
        return n != null ? n : ("0x" + Integer.toHexString(id));
    }

    private static final Map<Integer, String> NAMES = new HashMap<Integer, String>();
    private static void n(int id, String s) { NAMES.put(id, s); }
    static {
        n(286261504, "INFO_VIN"); n(286261505, "INFO_MAKE"); n(286261506, "INFO_MODEL");
        n(289407235, "INFO_MODEL_YEAR"); n(291504388, "INFO_FUEL_CAPACITY"); n(289472773, "INFO_FUEL_TYPE");
        n(291504390, "INFO_EV_BATTERY_CAPACITY"); n(356517120, "HVAC_FAN_SPEED"); n(356516106, "INFO_DRIVER_SEAT");
        n(291504644, "PERF_ODOMETER"); n(291504647, "PERF_VEHICLE_SPEED"); n(291504648, "PERF_VEHICLE_SPEED_DISPLAY");
        n(291504649, "PERF_STEERING_ANGLE"); n(291504897, "ENGINE_COOLANT_TEMP"); n(289407747, "ENGINE_OIL_LEVEL");
        n(291504900, "ENGINE_OIL_TEMP"); n(291504901, "ENGINE_RPM"); n(290521862, "WHEEL_TICK");
        n(291504903, "FUEL_LEVEL"); n(287310600, "FUEL_DOOR_OPEN"); n(291504905, "EV_BATTERY_LEVEL");
        n(291504904, "RANGE_REMAINING"); n(392168201, "TIRE_PRESSURE"); n(289408000, "GEAR_SELECTION");
        n(289408001, "CURRENT_GEAR"); n(287310850, "PARKING_BRAKE_ON"); n(287310851, "PARKING_BRAKE_AUTO_APPLY");
        n(287310853, "FUEL_LEVEL_LOW"); n(287310855, "NIGHT_MODE"); n(289408008, "TURN_SIGNAL_STATE");
        n(289408009, "IGNITION_STATE"); n(287310858, "ABS_ACTIVE"); n(287310859, "TRACTION_CONTROL_ACTIVE");
        n(356517135, "HVAC_ACTUAL_FAN_SPEED_RPM"); n(356517121, "HVAC_FAN_DIRECTION"); n(358614274, "HVAC_TEMPERATURE_CURRENT");
        n(358614275, "HVAC_TEMPERATURE_SET"); n(320865540, "HVAC_DEFROSTER"); n(354419973, "HVAC_AC_ON");
        n(354419974, "HVAC_MAX_AC_ON"); n(354419975, "HVAC_MAX_DEFROST_ON"); n(354419976, "HVAC_RECIRC_ON");
        n(354419977, "HVAC_DUAL_ON"); n(354419978, "HVAC_AUTO_ON"); n(356517131, "HVAC_SEAT_TEMPERATURE");
        n(339739916, "HVAC_SIDE_MIRROR_HEAT"); n(289408269, "HVAC_STEERING_WHEEL_HEAT");
        n(289408270, "HVAC_TEMPERATURE_DISPLAY_UNITS");
        n(354419984, "HVAC_POWER_ON"); n(354419986, "HVAC_AUTO_RECIRC_ON"); n(356517139, "HVAC_SEAT_VENTILATION");
        n(291505923, "ENV_OUTSIDE_TEMPERATURE"); n(289409539, "DISPLAY_BRIGHTNESS"); n(373295872, "DOOR_POS");
        n(371198722, "DOOR_LOCK"); n(322964416, "WINDOW_POS");
        // Named in yyn0210/haval-launcher for the same unit (float, engine torque):
        n(291507471, "VENDOR_EMS_NET_ENGINE_TORQUE"); n(291504877, "VENDOR_BCM_ESTIMATED_TORQUE");
        n(624959549, "VENDOR_HVAC_DRIVER_TEMP_INDEX"); n(624959550, "VENDOR_HVAC_PASSENGER_TEMP_INDEX");
        n(557850682, "VENDOR_HVAC_MODE"); n(557953032, "VENDOR_HVAC_STATE_ARRAY"); n(561028117, "VENDOR_HVAC_MESSAGE");
    }

    /**
     * PROBE (2026-12-16): the car declares OBD2_LIVE_FRAME (0x11e00d00). Read-only: logs what
     * CarDiagnosticManager's live frame holds (coolant, boost, fuel level...), a few times.
     */
    private static void probeObd2(Class<?> carCls, Object c) {
        for (int i = 0; i < 6; i++) {
            try {
                Thread.sleep(i == 0 ? 3000 : 10000);
                Object diag = carCls.getMethod("getCarManager", String.class).invoke(c, "diagnostic");
                if (diag == null) { android.util.Log.i(Pal.TAG, "obd2: no diagnostic manager"); return; }
                Object sup = diag.getClass().getMethod("isLiveFrameSupported").invoke(diag);
                Object f = diag.getClass().getMethod("getLatestLiveFrame").invoke(diag);
                android.util.Log.i(Pal.TAG, "obd2: live supported=" + sup + " frame=" + f);
            } catch (Throwable t) {
                android.util.Log.i(Pal.TAG, "obd2: " + (t.getCause() != null ? t.getCause() : t));
            }
        }
    }
}
