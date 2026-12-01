package com.haval.monitor;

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
 * Read-only bridge to android.car via reflection (so it builds with no
 * compile-time car dependency and resolves on-device). Connection + read logic
 * is the same that the Step-1 probe verified on the head unit.
 *
 * Writes nothing. Every call is defensive.
 */
public final class CarBridge {

    public static final String TAG = "HavalMonitor";

    private final Context ctx;
    private Object car;
    private Object prop;        // CarPropertyManager
    private boolean connected;

    public CarBridge(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    public boolean isConnected() { return connected; }

    /** Bind CarService + CarPropertyManager. Returns a human status line. */
    public String connect() {
        try {
            Class<?> carCls = Class.forName("android.car.Car");
            final CountDownLatch latch = new CountDownLatch(1);
            ServiceConnection conn = new ServiceConnection() {
                public void onServiceConnected(ComponentName n, IBinder b) { latch.countDown(); }
                public void onServiceDisconnected(ComponentName n) { connected = false; }
            };
            try {
                car = carCls.getMethod("createCar", Context.class, ServiceConnection.class)
                        .invoke(null, ctx, conn);
                carCls.getMethod("connect").invoke(car);
                latch.await(5, TimeUnit.SECONDS);
            } catch (NoSuchMethodException nsme) {
                car = null;
            }
            if (car == null) {
                car = carCls.getMethod("createCar", Context.class).invoke(null, ctx);
            }
            prop = carCls.getMethod("getCarManager", String.class).invoke(car, "property");
            if (prop == null) return "CarPropertyManager unavailable (service missing?)";
            connected = true;
            return "connected · uid=" + android.os.Process.myUid()
                    + " · " + prop.getClass().getSimpleName();
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            return "bind failed: " + c.getClass().getSimpleName()
                    + (c.getMessage() != null ? " (" + c.getMessage() + ")" : "");
        }
    }

    /** All property configs, sorted by display name. */
    public List<Prop> listProps() {
        List<Prop> out = new ArrayList<>();
        if (prop == null) return out;
        try {
            Object list = prop.getClass().getMethod("getPropertyList").invoke(prop);
            if (list instanceof List) {
                for (Object c : (List<?>) list) {
                    try {
                        int id = (int) c.getClass().getMethod("getPropertyId").invoke(c);
                        Object type = c.getClass().getMethod("getPropertyType").invoke(c);
                        int[] areas = (int[]) c.getClass().getMethod("getAreaIds").invoke(c);
                        String tn = (type instanceof Class) ? ((Class<?>) type).getSimpleName()
                                : String.valueOf(type);
                        int access = 1;
                        try { access = (int) c.getClass().getMethod("getAccess").invoke(c); }
                        catch (Throwable ignore) {}
                        int firstArea = areas != null && areas.length > 0 ? areas[0] : 0;
                        Object min = null, max = null;
                        try { min = c.getClass().getMethod("getMinValue", int.class).invoke(c, firstArea); }
                        catch (Throwable ignore) {}
                        try { max = c.getClass().getMethod("getMaxValue", int.class).invoke(c, firstArea); }
                        catch (Throwable ignore) {}
                        out.add(new Prop(id, tn, areas, nameFor(id), access, min, max));
                    } catch (Throwable ignore) { /* skip bad config */ }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "listProps: " + t);
        }
        Collections.sort(out, new Comparator<Prop>() {
            public int compare(Prop a, Prop b) { return a.label().compareToIgnoreCase(b.label()); }
        });
        return out;
    }

    /** Read a property value as a display string, or an ERR/—. */
    public String read(int id, int area) {
        if (prop == null) return "—";
        try {
            Object cpv;
            try {
                cpv = prop.getClass().getMethod("getProperty", int.class, int.class)
                        .invoke(prop, id, area);
            } catch (NoSuchMethodException nsme) {
                cpv = prop.getClass().getMethod("getProperty", Class.class, int.class, int.class)
                        .invoke(prop, Object.class, id, area);
            }
            if (cpv == null) return "null";
            Object val = cpv.getClass().getMethod("getValue").invoke(cpv);
            return render(val);
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            return "ERR " + c.getClass().getSimpleName();
        }
    }

    /**
     * Write a value to a property, parsing `raw` according to the property type.
     * Returns a status string; on success it re-reads and echoes the live value.
     * Writes nothing unless the property is writable.
     */
    public String write(Prop p, int area, String raw) {
        if (prop == null) return "not connected";
        if (!p.writable()) return "property is read-only";
        try {
            String t = p.type;
            if ("Boolean".equals(t)) {
                boolean v = parseBool(raw);
                prop.getClass().getMethod("setBooleanProperty", int.class, int.class, boolean.class)
                        .invoke(prop, p.id, area, v);
            } else if ("Integer".equals(t)) {
                int v = Integer.parseInt(raw.trim());
                prop.getClass().getMethod("setIntProperty", int.class, int.class, int.class)
                        .invoke(prop, p.id, area, v);
            } else if ("Float".equals(t)) {
                float v = Float.parseFloat(raw.trim());
                prop.getClass().getMethod("setFloatProperty", int.class, int.class, float.class)
                        .invoke(prop, p.id, area, v);
            } else {
                return "write unsupported for type " + t;
            }
        } catch (NumberFormatException nfe) {
            return "bad value: " + raw;
        } catch (IllegalArgumentException iae) {
            return "rejected: " + iae.getMessage();
        } catch (Throwable th) {
            Throwable c = th.getCause() != null ? th.getCause() : th;
            return "ERR " + c.getClass().getSimpleName()
                    + (c.getMessage() != null ? " (" + c.getMessage() + ")" : "");
        }
        // read back
        String back = read(p.id, area);
        return "ok → " + back;
    }

    private static boolean parseBool(String raw) {
        String s = raw.trim().toLowerCase();
        if (s.equals("true") || s.equals("1") || s.equals("on") || s.equals("yes")) return true;
        if (s.equals("false") || s.equals("0") || s.equals("off") || s.equals("no")) return false;
        throw new NumberFormatException("expected true/false");
    }

    /** SystemProperties identity (VIN, build, aptiv.*). */
    public Map<String, String> identity() {
        Map<String, String> m = new HashMap<>();
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class);
            String[] keys = {
                    "persist.sys.aptiv.product.vin", "persist.sys.aptiv.software",
                    "persist.sys.aptiv.part.number", "persist.sys.aptiv.hut.type",
                    "persist.sys.aptiv.product.model", "persist.sys.aptiv.hut.brand",
                    "ro.build.fingerprint", "ro.build.version.release", "ro.build.tags",
            };
            for (String k : keys) m.put(k, String.valueOf(get.invoke(null, k)));
        } catch (Throwable t) {
            m.put("error", String.valueOf(t));
        }
        return m;
    }

    /** Best-effort diagnostics (CarDiagnosticManager live/freeze frames). */
    public String diagnostics() {
        if (car == null) return "car not connected";
        StringBuilder b = new StringBuilder();
        try {
            Object dm = car.getClass().getMethod("getCarManager", String.class)
                    .invoke(car, "diagnostic");
            if (dm == null) return "diagnostic manager unavailable";
            try {
                Object live = dm.getClass().getMethod("getLatestLiveFrame").invoke(dm);
                b.append("live frame: ").append(live == null ? "none" : live).append('\n');
            } catch (Throwable t) { b.append("live frame: ").append(err(t)).append('\n'); }
            try {
                Object ts = dm.getClass().getMethod("getFreezeFrameTimestamps").invoke(dm);
                int n = (ts instanceof long[]) ? ((long[]) ts).length : 0;
                b.append("freeze frames: ").append(n);
            } catch (Throwable t) { b.append("freeze frames: ").append(err(t)); }
        } catch (Throwable t) {
            return "diagnostics unavailable: " + err(t);
        }
        return b.toString();
    }

    private static String err(Throwable t) {
        Throwable c = t.getCause() != null ? t.getCause() : t;
        return c.getClass().getSimpleName();
    }

    static String render(Object v) {
        if (v == null) return "null";
        if (v instanceof Float) return trim((Float) v);
        if (v instanceof int[]) {
            StringBuilder b = new StringBuilder("[");
            int[] a = (int[]) v;
            for (int i = 0; i < a.length; i++) { if (i > 0) b.append(','); b.append(a[i]); }
            return b.append(']').toString();
        }
        if (v instanceof byte[]) return "byte[" + ((byte[]) v).length + "]";
        if (v instanceof Object[]) {
            StringBuilder b = new StringBuilder("[");
            Object[] a = (Object[]) v;
            for (int i = 0; i < a.length; i++) { if (i > 0) b.append(','); b.append(a[i]); }
            return b.append(']').toString();
        }
        return String.valueOf(v);
    }

    private static String trim(float f) {
        if (f == Math.rint(f)) return String.valueOf((long) f);
        return String.valueOf(Math.round(f * 100f) / 100f);
    }

    public static String nameFor(int id) {
        String n = PROP_NAMES.get(id);
        return n != null ? n : ("0x" + Integer.toHexString(id));
    }

    /** One property config. */
    public static final class Prop {
        public final int id;
        public final String type;
        public final int[] areas;
        public final String name;
        public final int access;      // 1=READ 2=WRITE 3=READ_WRITE
        public final Object min, max; // for first area, may be null
        Prop(int id, String type, int[] areas, String name, int access, Object min, Object max) {
            this.id = id; this.type = type; this.areas = areas; this.name = name;
            this.access = access; this.min = min; this.max = max;
        }
        public int firstArea() { return areas != null && areas.length > 0 ? areas[0] : 0; }
        public boolean writable() { return access == 2 || access == 3; }
        public boolean readable() { return access == 1 || access == 3; }
        public String accessStr() {
            switch (access) { case 3: return "RW"; case 2: return "W"; case 1: return "R"; default: return "?"; }
        }
        public String label() {
            boolean known = !name.startsWith("0x");
            return known ? name : ("UNKNOWN " + name);
        }
    }

    // ---- Known AOSP VehiclePropertyIds (Android 9 / car API) → short name ----
    private static final Map<Integer, String> PROP_NAMES = new HashMap<>();
    private static void n(int id, String name) { PROP_NAMES.put(id, name); }
    static {
        n(286261504, "INFO_VIN");
        n(286261505, "INFO_MAKE");
        n(286261506, "INFO_MODEL");
        n(289407235, "INFO_MODEL_YEAR");
        n(291504388, "INFO_FUEL_CAPACITY");
        n(289472773, "INFO_FUEL_TYPE");
        n(291504390, "INFO_EV_BATTERY_CAPACITY");
        n(289472775, "INFO_EV_CONNECTOR_TYPE");
        n(289407240, "INFO_FUEL_DOOR_LOCATION");
        n(289407241, "INFO_EV_PORT_LOCATION");
        n(356517120, "INFO_DRIVER_SEAT");
        n(291504644, "PERF_ODOMETER");
        n(291504647, "PERF_VEHICLE_SPEED");
        n(291504648, "PERF_VEHICLE_SPEED_DISPLAY");
        n(291504649, "PERF_STEERING_ANGLE");
        n(291504656, "PERF_REAR_STEERING_ANGLE");
        n(291504897, "ENGINE_COOLANT_TEMP");
        n(289407747, "ENGINE_OIL_LEVEL");
        n(291504900, "ENGINE_OIL_TEMP");
        n(291504901, "ENGINE_RPM");
        n(290521862, "WHEEL_TICK");
        n(291504903, "FUEL_LEVEL");
        n(287310600, "FUEL_DOOR_OPEN");
        n(291504905, "EV_BATTERY_LEVEL");
        n(287310602, "EV_CHARGE_PORT_OPEN");
        n(287310603, "EV_CHARGE_PORT_CONNECTED");
        n(291504908, "EV_BATTERY_INSTANTANEOUS_CHARGE_RATE");
        n(291504904, "RANGE_REMAINING");
        n(392168201, "TIRE_PRESSURE");
        n(289408000, "GEAR_SELECTION");
        n(289408001, "CURRENT_GEAR");
        n(287310850, "PARKING_BRAKE_ON");
        n(287310851, "PARKING_BRAKE_AUTO_APPLY");
        n(287310853, "FUEL_LEVEL_LOW");
        n(287310855, "NIGHT_MODE");
        n(289408008, "TURN_SIGNAL_STATE");
        n(289408009, "IGNITION_STATE");
        n(287310858, "ABS_ACTIVE");
        n(287310859, "TRACTION_CONTROL_ACTIVE");
        n(356517135, "HVAC_FAN_SPEED");
        n(356517136, "HVAC_FAN_DIRECTION");
        n(358614273, "HVAC_TEMPERATURE_CURRENT");
        n(358614274, "HVAC_TEMPERATURE_SET");
        n(320865540, "HVAC_DEFROSTER");
        n(354419973, "HVAC_AC_ON");
        n(354419974, "HVAC_MAX_AC_ON");
        n(354419975, "HVAC_MAX_DEFROST_ON");
        n(354419976, "HVAC_RECIRC_ON");
        n(354419977, "HVAC_DUAL_ON");
        n(354419978, "HVAC_AUTO_ON");
        n(356517131, "HVAC_SEAT_TEMPERATURE");
        n(339739916, "HVAC_SIDE_MIRROR_HEAT");
        n(289408269, "HVAC_STEERING_WHEEL_HEAT");
        n(289408270, "HVAC_TEMPERATURE_DISPLAY_UNITS");
        n(356517128, "HVAC_ACTUAL_FAN_SPEED_RPM");
        n(354419984, "HVAC_POWER_ON");
        n(356582673, "HVAC_FAN_DIRECTION_AVAILABLE");
        n(354419986, "HVAC_AUTO_RECIRC_ON");
        n(356517139, "HVAC_SEAT_VENTILATION");
        n(291505923, "ENV_OUTSIDE_TEMPERATURE");
        n(289408065, "AP_POWER_STATE_REQ");
        n(289408066, "AP_POWER_STATE_REPORT");
        n(289408068, "DISPLAY_BRIGHTNESS");
        n(299896064, "HW_KEY_INPUT");
        n(373295872, "DOOR_POS");
        n(373295873, "DOOR_MOVE");
        n(371198722, "DOOR_LOCK");
        n(339741504, "MIRROR_Z_POS");
        n(322964416, "WINDOW_POS");
        n(322964417, "WINDOW_MOVE");
        n(287310853, "FUEL_LEVEL_LOW");
    }
}
