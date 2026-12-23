package com.haval.h6dash;

import android.content.Context;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Locale;

/**
 * The car's own channel to the instrument cluster and HUD (aptiv.multidisplay in aptiv.core): the service its media,
 * CarPlay and Android Auto apps use for song titles and turn arrows. Decoded 2026-12-22.
 *
 * Message 64 says navigating or not, 65 carries the arrow, a name and the distance. They go out the way the unit's
 * CarPlay app sends them. Tried in the car the same day: sent Android Auto's way (app 3, left = 104) the cluster drew
 * left but the HUD only the distance; CarPlay's way (app 1, left = 1) the HUD drew it too.
 *
 * Only Controls calls the send methods (WriteGuardTest).
 */
final class ClusterBridge {
    static final int MSG_NAVI = 64, MSG_TURN = 65, MSG_THEME = 54;
    /**
     * GWM's cluster designs, as its theme service lists them (local_theme.xml, 2026-12-23): number, layout, theme pack.
     * The service offers this model only 1 and 2; the cluster has the other three too (Controls.clusterTheme).
     */
    static final int[] THEME = {1, 2, 3, 4, 8}, THEME_LAYOUT = {1, 2, 3, 4, 3};
    static final String[] THEME_PKG = {"com.gwmv3.skinsample", "com.gwmv3.theme0201", "com.gwmv3.theme0301", "com.gwmv3.theme0401", "com.gwmv3.theme0302"};
    static int themeAt(int id) { for (int i = 0; i < THEME.length; i++) if (THEME[i] == id) return i; return -1; }
    /** CarPlay's number in the car's list of navigation apps. */
    static final int APP = 1;
    /** Arrow numbers as the phone gives them to CarPlay. */
    static final int LEFT = 1, RIGHT = 2, STRAIGHT = 3, U_TURN = 4, ARRIVE = 12;
    /** CarPlay's "no turn": the words and distance only. For potholes; best of four ways tried in the car (driver, 2026-12-22). */
    static final int NONE = 0;
    static final int UNIT_KM = 0, UNIT_METRE = 2;

    private final Context ctx;
    private Object link;
    volatile String note = "not connected";

    ClusterBridge(Context ctx) { this.ctx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx; }

    synchronized void connect() {
        if (link != null) return;
        try {
            Class<?> ic = Class.forName("aptiv.multidisplay.MultiDisplayInterface");
            Class<?> cb = Class.forName("aptiv.multidisplay.MultiDisplayInterface$ConnectionCallback");
            Object listener = Proxy.newProxyInstance(cb.getClassLoader(), new Class<?>[]{cb}, new InvocationHandler() {
                public Object invoke(Object p, Method m, Object[] a) {
                    String n = m.getName();
                    if (n.equals("onConnected")) note = "connected";
                    else if (n.equals("onDisconnected")) note = "cluster service disconnected";
                    else if (n.equals("hashCode")) return System.identityHashCode(p);
                    else if (n.equals("equals")) return p == a[0];
                    else if (n.equals("toString")) return "H6DashClusterListener";
                    return null;
                }
            });
            link = ic.getConstructor(Context.class, cb).newInstance(ctx, listener);
            note = "connecting";
            ic.getMethod("connect").invoke(link);
        } catch (Throwable t) { note = "no cluster service (" + CarBridge.why(t) + ")"; L.w("cluster: " + note); }
    }

    private Object manager() throws Exception {
        connect();
        return link == null ? null : link.getClass().getMethod("getManager").invoke(link);
    }

    private static Object message(String type) throws Exception { return Class.forName("aptiv.multidisplay.MultiDisplayDataType$" + type).getConstructor().newInstance(); }
    private static void put(Object o, String setter, Class<?> c, Object v) throws Exception { o.getClass().getMethod(setter, c).invoke(o, v); }
    private static void send(Object manager, int id, Object msg) throws Exception { manager.getClass().getMethod("notifyValue", int.class, Object.class).invoke(manager, id, msg); }

    /** Tell the cluster that directions start or stop. Null when sent, else why not. */
    String sendNavigating(boolean on) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object s = message("NaviCurrentNaviStatus");
            put(s, "setNaviApp", int.class, APP);
            put(s, "setNaviStatus", int.class, on ? 1 : 0);
            send(m, MSG_NAVI, s);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** One arrow with a name and the metres to it. */
    String sendArrow(int arrow, String name, int metres) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object t = message("NaviTurnByTurnInformation");
            put(t, "setNaviApp", int.class, APP);
            put(t, "setNextRoadName", String.class, name);
            put(t, "setNextArrowIcon", int.class, arrow);
            boolean km = metres >= 1000;
            put(t, "setDistanceToNextArrow", String.class, km ? String.format(Locale.US, "%.1f", metres / 1000.0) : String.valueOf(metres));
            put(t, "setDistanceToNextArrowUnit", int.class, km ? UNIT_KM : UNIT_METRE);
            send(m, MSG_TURN, t);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** Show one of the built-in designs, as GWM's theme service asks for it. The answer comes on Car.P_V_CLUSTER_THEME. */
    String sendClusterTheme(int sequence, int id) {
        int k = themeAt(id);
        if (k < 0) return "not a cluster theme";
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object t = message("ThemeClusterSettingRequest");
            put(t, "setSequenceNO", int.class, sequence);
            put(t, "setThemeID", int.class, id);
            put(t, "setLayoutType", int.class, THEME_LAYOUT[k]);
            put(t, "setThemePackageName", String.class, THEME_PKG[k]);
            put(t, "setThemeVersion", int.class, 2);   // the installed theme service's version
            send(m, MSG_THEME, t);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** The arrow for something this many degrees off the car's nose (right +). */
    static int arrowFor(double off) {
        double a = RoadWatch.wrap(off);
        return Math.abs(a) < 20 ? STRAIGHT : Math.abs(a) >= 160 ? U_TURN : a < 0 ? LEFT : RIGHT;
    }
}
