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
    public static final java.util.List<String> SENT = new java.util.concurrent.CopyOnWriteArrayList<String>();
    public void setHvacFunctionAction(int action, int onoff) { SENT.add("action " + action + "=" + onoff); if (!ignore) VALUES.put(action, onoff); }
    public void setHvacFunctionValue(int fn, int value) { SENT.add("value " + fn + "=" + value); if (!ignore) VALUES.put(fn, value); }
}
