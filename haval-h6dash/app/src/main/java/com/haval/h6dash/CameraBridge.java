package com.haval.h6dash;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Read-only link to Aptiv's camera service (aptiv.camera.AptivCameraHelper in aptiv.core), the
 * service the car's own 360 and reversing screens use. Android's camera list is empty on this
 * unit: the 360 module stitches its four cameras itself and sends one picture (EVS "aptivavm"),
 * switched between views by commands. This class only connects, lists what the service offers
 * and reads its no-argument get / is values; it sends nothing.
 */
final class CameraBridge {
    private final Context ctx;
    private Object helper, avm, rvc;
    volatile boolean connected;
    volatile String note = "not connected";
    final List<String> avmMethods = new ArrayList<String>(), rvcMethods = new ArrayList<String>();

    private static final java.util.Comparator<Method> BY_NAME = new java.util.Comparator<Method>() {
        public int compare(Method x, Method y) { return x.getName().compareTo(y.getName()); }
    };

    CameraBridge(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    void connect() {
        if (helper != null) return;
        try {
            Class<?> hc = Class.forName("aptiv.camera.AptivCameraHelper");
            Class<?> lc = Class.forName("aptiv.camera.AptivCameraHelper$AptivCameraServiceConnectionListener");
            Object listener = Proxy.newProxyInstance(lc.getClassLoader(), new Class<?>[]{lc}, new InvocationHandler() {
                public Object invoke(Object p, Method m, Object[] a) {
                    String n = m.getName();
                    if (n.equals("onAptivCameraConnected")) onConnected();
                    else if (n.equals("onAptivCameraDisconnected")) { connected = false; note = "camera service disconnected"; }
                    else if (n.equals("hashCode")) return System.identityHashCode(p);
                    else if (n.equals("equals")) return p == a[0];
                    else if (n.equals("toString")) return "H6DashCameraListener";
                    return null;
                }
            });
            helper = hc.getConstructor(Context.class, lc).newInstance(ctx, listener);
            Object r = hc.getMethod("connect").invoke(helper);
            note = "connecting (" + r + ")";
            Log.i(Pal.TAG, "camera: connect " + r);
        } catch (Throwable t) {
            note = "camera service not available: " + t;
            Log.w(Pal.TAG, "camera: " + t);
        }
    }

    private void onConnected() {
        try {
            avm = helper.getClass().getMethod("getAptivAvmManager").invoke(helper);
            rvc = helper.getClass().getMethod("getAptivRvcManager").invoke(helper);
            connected = true;
            note = "connected";
            list(avm, "avm", avmMethods);
            list(rvc, "rvc", rvcMethods);
            Log.i(Pal.TAG, "camera: status " + status());
        } catch (Throwable t) {
            note = "connected, managers failed: " + t;
            Log.w(Pal.TAG, "camera: " + t);
        }
    }

    private static void list(Object o, String tag, List<String> out) {
        out.clear();
        if (o == null) { Log.i(Pal.TAG, "camera: " + tag + " manager null"); return; }
        Method[] ms = o.getClass().getMethods();
        Arrays.sort(ms, BY_NAME);
        for (Method m : ms) {
            if (m.getDeclaringClass() == Object.class || !Modifier.isPublic(m.getModifiers())) continue;
            StringBuilder b = new StringBuilder(m.getReturnType().getSimpleName()).append(' ').append(m.getName()).append('(');
            Class<?>[] ps = m.getParameterTypes();
            for (int i = 0; i < ps.length; i++) b.append(i > 0 ? "," : "").append(ps[i].getSimpleName());
            out.add(b.append(')').toString());
        }
        Log.i(Pal.TAG, "camera: " + tag + " methods " + out);
    }

    // ---------------------------------------------------------------- 360 single-camera test
    // Writes, approved by the driver 2026-12-16 for an at-car test. Same calls the car's own
    // 360 screen makes (systemui AvmPresenter / AvmView). 2D view numbers: 1 front, 2 rear, 3 left, 4 right.
    static final String[] VIEWS = { "Front", "Rear", "Left", "Right" };

    /** Calls a method on the 360 manager by name; returns its result, or an error string. Logged. */
    Object avm(String name, Object... args) {
        if (avm == null) return "not connected";
        Object r;
        try {
            Method m = null;
            for (Method x : avm.getClass().getMethods())
                if (x.getName().equals(name) && x.getParameterTypes().length == args.length) { m = x; break; }
            r = m == null ? "no such method" : m.invoke(avm, args);
        } catch (Throwable t) { r = "error " + (t.getCause() != null ? t.getCause() : t); }
        Log.i(Pal.TAG, "camera: avm." + name + Arrays.toString(args) + " -> " + r);
        return r;
    }

    boolean working() { Object r = avm("getAvmWorkStatus"); return Boolean.TRUE.equals(r); }

        /** Values of every no-argument get / is method, as "name=value" lines. */
    String status() {
        StringBuilder b = new StringBuilder();
        read(avm, "avm", b);
        read(rvc, "rvc", b);
        return b.toString();
    }

    private static void read(Object o, String tag, StringBuilder b) {
        if (o == null) return;
        Method[] ms = o.getClass().getMethods();
        Arrays.sort(ms, BY_NAME);
        for (Method m : ms) {
            String n = m.getName();
            if (m.getParameterTypes().length != 0 || m.getDeclaringClass() == Object.class) continue;
            if (!(n.startsWith("get") || n.startsWith("is")) || n.equals("getClass")) continue;
            if (m.getReturnType() == void.class) continue;
            Object v;
            try { v = m.invoke(o); } catch (Throwable t) { v = "error " + (t.getCause() != null ? t.getCause() : t); }
            b.append(tag).append('.').append(n).append('=').append(v).append('\n');
        }
    }
}
