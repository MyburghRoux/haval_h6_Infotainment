package aptiv.support.car;
import java.util.Map; import java.util.concurrent.ConcurrentHashMap;
public class AptivCarHvacFunction {
    public static final Map<Integer, Integer> VALUES = new ConcurrentHashMap<Integer, Integer>();
    public AptivCarHvacFunction(AndroidCarClient a, AptivCarClient b) {}
    public void initFunction() {}
    public int getHvacFunctionValue(int id) { Integer v = VALUES.get(id); return v == null ? 0 : v; }
    public int getHvacFunctionState(int id) { return 1; }
    /** Writes, as the car's own app makes them. ignore: the car takes the call but nothing changes. */
    public static volatile boolean ignore;
    /** The direct functions 80-82 do nothing (untried on the car): H6 Dash must fall back. */
    public static volatile boolean noDirect;
    public static final java.util.List<String> SENT = new java.util.concurrent.CopyOnWriteArrayList<String>();
    // As this H6 does it (2026-12-16): actions are buttons, 1 = press (flips the setting), 0 = release;
    // 36/37 step the fan (read at 18); temperatures are written to 38/39 in tenths and read at 16/17.
    public void setHvacFunctionAction(int action, int onoff) {
        SENT.add("action " + action + "=" + onoff);
        if (ignore || onoff != 1) return;
        if (action == 36 || action == 37) {
            int f = getHvacFunctionValue(18);
            VALUES.put(18, Math.max(0, Math.min(7, f + (action == 36 ? 1 : -1))));
        } else VALUES.put(action, getHvacFunctionValue(action) == 0 ? 1 : 0);
    }
    public void setHvacFunctionValue(int fn, int value) {
        SENT.add("value " + fn + "=" + value);
        if (ignore) return;
        if (fn >= 80 && fn <= 82) { if (!noDirect) VALUES.put(fn == 80 ? 16 : fn == 81 ? 17 : 18, value); return; }
        if (fn == 19 && value > 3) return;   // the library drops it
        if ((fn == 38 || fn == 39) && value == -10) return;   // the "finger lifted" marker: the car keeps the value before it
        if (fn == 38) VALUES.put(16, value); else if (fn == 39) VALUES.put(17, value); else VALUES.put(fn, value);
    }
}
