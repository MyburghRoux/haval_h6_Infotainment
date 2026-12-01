package com.haval.monitor;

import android.content.Context;
import android.os.Handler;
import android.util.Log;

import java.lang.reflect.Constructor;

/**
 * Reflection bridge to the APTIV vendor control APIs (aptiv.support.car.*) —
 * the REAL control path the car's own com.gwmv3.vehicle app uses. The standard
 * android.car HVAC properties are a decoupled "Toy Vehicle" layer whose writes
 * are ignored; these APIs actually drive the car.
 *
 * Construction mirrors VehicleApplication:
 *   new AndroidCarClient(ctx, null); new AptivCarClient(ctx, null);
 *   new AptivCarSettingFunction(androidClient, aptivClient).initFunction();
 *   new AptivCarHvacFunction(androidClient, aptivClient).initFunction();
 */
public final class AptivBridge {

    public static final String TAG = "HavalMonitor";

    private final Context ctx;
    private Object androidClient, aptivClient, setting, hvac;
    private Class<?> settingCls, hvacCls;
    private boolean ready;

    public AptivBridge(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    public boolean isReady() { return ready; }

    /** Build clients + function objects. Returns a status line. */
    public String connect() {
        try {
            Class<?> androidClientCls = Class.forName("aptiv.support.car.AndroidCarClient");
            Class<?> aptivClientCls = Class.forName("aptiv.support.car.AptivCarClient");
            settingCls = Class.forName("aptiv.support.car.AptivCarSettingFunction");
            hvacCls = Class.forName("aptiv.support.car.AptivCarHvacFunction");

            Constructor<?> ac = androidClientCls.getConstructor(Context.class, Handler.class);
            Constructor<?> pc = aptivClientCls.getConstructor(Context.class, Handler.class);
            androidClient = ac.newInstance(ctx, null);
            aptivClient = pc.newInstance(ctx, null);

            // clients connect asynchronously; give them a moment, then build the
            // SETTING function (telemetry + most controls). This inits in ~1s.
            final Constructor<?> sc = settingCls.getConstructor(androidClientCls, aptivClientCls);
            final Constructor<?> hc = hvacCls.getConstructor(androidClientCls, aptivClientCls);
            Throwable last = null;
            for (int attempt = 0; attempt < 12; attempt++) {
                try { Thread.sleep(400); } catch (InterruptedException ignore) {}
                try {
                    setting = sc.newInstance(androidClient, aptivClient);
                    settingCls.getMethod("initFunction").invoke(setting);
                    ready = true;
                    break;
                } catch (Throwable t) {
                    last = t.getCause() != null ? t.getCause() : t;
                    setting = null;
                }
            }
            if (!ready) return "aptiv not ready: "
                    + (last != null ? last.getClass().getSimpleName() : "timeout");
            // HVAC initFunction can block until the first CAN frame — do it in the
            // background so telemetry/controls are usable immediately.
            new Thread(new Runnable() { public void run() {
                try {
                    Object h = hc.newInstance(androidClient, aptivClient);
                    hvacCls.getMethod("initFunction").invoke(h);
                    hvac = h;
                } catch (Throwable ignore) {}
            }}).start();
            return "aptiv ready (setting; hvac loading)";
        } catch (ClassNotFoundException cnf) {
            return "aptiv classes not found: " + cnf.getMessage();
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            return "aptiv init failed: " + c.getClass().getSimpleName()
                    + (c.getMessage() != null ? " (" + c.getMessage() + ")" : "");
        }
    }

    // ---- HVAC (AptivCarHvacFunction) ----

    /** Toggle: A/C=2, Auto=3, Recirc=4, Dual=5, Power=7, FrontDefrost=10, RearDefrost=11.
     *  Real signature is setHvacFunctionAction(int action, int onoff). */
    public String hvacAction(int action, boolean on) {
        if (hvac == null) return "aptiv hvac not ready";
        try {
            hvacCls.getMethod("setHvacFunctionAction", int.class, int.class)
                    .invoke(hvac, action, on ? 1 : 0);
            return "ok";
        } catch (Throwable t) { return err(t); }
    }

    /** Read an HVAC function value directly (getHvacFunctionValue(id)). */
    public Integer hvacGetValue(int fn) {
        if (hvac == null) return null;
        try {
            Object v = hvacCls.getMethod("getHvacFunctionValue", int.class).invoke(hvac, fn);
            return (v instanceof Integer) ? (Integer) v : null;
        } catch (Throwable t) { return null; }
    }

    /** Read an HVAC function state word (getHvacFunctionState(id)). */
    public Integer hvacGetState(int fn) {
        if (hvac == null) return null;
        try {
            Object v = hvacCls.getMethod("getHvacFunctionState", int.class).invoke(hvac, fn);
            return (v instanceof Integer) ? (Integer) v : null;
        } catch (Throwable t) { return null; }
    }

    /** Value: DriverTemp=38, PassTemp=39, FanSpeed=40, FanDir=19 (value is a step index). */
    public String hvacValue(int fn, int value) {
        if (hvac == null) return "aptiv hvac not ready";
        try {
            hvacCls.getMethod("setHvacFunctionValue", int.class, int.class)
                    .invoke(hvac, fn, value);
            return "ok";
        } catch (Throwable t) { return err(t); }
    }

    /** °C -> vendor temp step index, via AptivCarHvacFunction.toTemperatureValue. */
    public Integer toTemperatureValue(float tempC, int unit) {
        try {
            Object v = hvacCls.getMethod("toTemperatureValue", float.class, int.class)
                    .invoke(null, tempC, unit);
            return (v instanceof Integer) ? (Integer) v : null;
        } catch (Throwable t) { Log.w(TAG, "toTemperatureValue: " + t); return null; }
    }

    // ---- everything else (AptivCarSettingFunction) ----

    public String setVehicleFunctionValue(int id, int value) {
        if (setting == null) return "aptiv setting not ready";
        try {
            settingCls.getMethod("setVehicleFunctionValue", int.class, int.class)
                    .invoke(setting, id, value);
            return "ok";
        } catch (Throwable t) { return err(t); }
    }

    public Integer getVehicleFunctionValue(int id) {
        if (setting == null) return null;
        try {
            Object v = settingCls.getMethod("getVehicleFunctionValue", int.class).invoke(setting, id);
            return (v instanceof Integer) ? (Integer) v : null;
        } catch (Throwable t) { return null; }
    }

    public Integer getVehicleFunctionState(int id) {
        if (setting == null) return null;
        try {
            Object v = settingCls.getMethod("getVehicleFunctionState", int.class).invoke(setting, id);
            return (v instanceof Integer) ? (Integer) v : null;
        } catch (Throwable t) { return null; }
    }

    private static String err(Throwable t) {
        Throwable c = t.getCause() != null ? t.getCause() : t;
        return "ERR " + c.getClass().getSimpleName()
                + (c.getMessage() != null ? " (" + c.getMessage() + ")" : "");
    }
}
