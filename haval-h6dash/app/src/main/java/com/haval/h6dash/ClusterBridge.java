package com.haval.h6dash;

import android.content.Context;
import android.content.Intent;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Locale;

/**
 * The car's own channel to the instrument cluster (aptiv.multidisplay in aptiv.core): the service its media and
 * Android Auto apps use for song titles and turn arrows. Decoded 2026-12-22. Seen in the car the same day: the cluster
 * draws left, right and straight on; the HUD draws right, but for left only the distance (sent once, code 104).
 *
 *  - Arrows: message 64 (navigating or not) and 65 (arrow, road name, metres), exactly as the unit's Android Auto
 *    app sends them (AptivCarManager.updateNaviFocus / updateNavi).
 *  - Tilt: not sent to the cluster directly, and this car's cluster has no page for it (coding OffroadInformationDisplay
 *    is 0). The car's own off-road screen on the head unit reads the same broadcast. The car's setting service passes on slope and roll it hears from the
 *    navigation app's broadcast; this car has no such app, so H6 Dash sends that broadcast. It goes stale by itself
 *    after 10 s.
 *
 * Only Controls calls the send methods (WriteGuardTest).
 */
final class ClusterBridge {
    static final int MSG_NAVI = 64, MSG_TURN = 65;
    /** Android Auto's number in the car's list of navigation apps. */
    static final int APP = 3;
    /** CarPlay's number, and its own number for a left turn (it passes on the phone's codes). Parked test only. */
    static final int APP_CARPLAY = 1, CARPLAY_LEFT = 1, UNIT_METRE = 2;
    /** Arrow numbers as Android Auto sends them; + 100 for the left-hand one of a pair. */
    static final int SLIGHT = 3, TURN = 4, SHARP = 5, U_TURN = 6, STRAIGHT = 14, ARRIVE = 19, LEFT = 100;

    static final String TILT_ACTION = "AUTONAVI_STANDARD_BROADCAST_SEND";
    static final int TILT_KEY = 10066;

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
    String sendNavigating(boolean on) { return sendNavigating(APP, on); }
    String sendNavigating(int app, boolean on) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object s = message("NaviCurrentNaviStatus");
            put(s, "setNaviApp", int.class, app);
            put(s, "setNaviStatus", int.class, on ? 1 : 0);
            send(m, MSG_NAVI, s);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** One arrow with a name and the metres to it. */
    String sendArrow(int arrow, String name, int metres) { return sendArrow(APP, arrow, name, metres); }
    String sendArrow(int app, int arrow, String name, int metres) {
        try {
            Object m = manager();
            if (m == null) return note.equals("connected") ? "cluster service not ready" : note;
            Object t = message("NaviTurnByTurnInformation");
            put(t, "setNaviApp", int.class, app);
            put(t, "setNextRoadName", String.class, name);
            put(t, "setNextArrowIcon", int.class, arrow);
            if (app == APP_CARPLAY) {   // CarPlay sends the distance as text and a unit
                put(t, "setDistanceToNextArrow", String.class, String.valueOf(metres));
                put(t, "setDistanceToNextArrowUnit", int.class, UNIT_METRE);
            } else put(t, "setDistanceToNextArrowNumber", int.class, metres);
            send(m, MSG_TURN, t);
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** Slope (nose up +) and roll in degrees, or "not valid" for NaN. */
    String sendTilt(double slope, double roll) {
        boolean ok = !Double.isNaN(slope) && !Double.isNaN(roll);
        try {
            ctx.sendBroadcast(new Intent(TILT_ACTION).putExtra("KEY_TYPE", TILT_KEY).putExtra("EXTRA_LOCATION_INFO", String.format(Locale.US,
                    "{\"slopeValid\":%b,\"slopeValue\":%.1f,\"rollValue\":%.1f}", ok, ok ? slope : 0, ok ? roll : 0)));
            return null;
        } catch (Throwable t) { return CarBridge.why(t); }
    }

    /** The arrow for something this many degrees off the car's nose (right +). */
    static int arrowFor(double off) {
        double a = Math.abs(RoadWatch.wrap(off));
        if (a < 20) return STRAIGHT;
        int k = a < 60 ? SLIGHT : a < 120 ? TURN : a < 160 ? SHARP : U_TURN;
        return RoadWatch.wrap(off) < 0 ? k + LEFT : k;
    }
}
