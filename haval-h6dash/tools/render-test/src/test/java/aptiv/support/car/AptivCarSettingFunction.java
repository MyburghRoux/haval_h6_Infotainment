package aptiv.support.car;
import java.util.Map; import java.util.concurrent.ConcurrentHashMap;
public class AptivCarSettingFunction {
    public static final Map<Integer, Integer> VALUES = new ConcurrentHashMap<Integer, Integer>();
    public static final Map<Integer, Integer> STATES = new ConcurrentHashMap<Integer, Integer>();  // overrides; default 0x40 NORMAL when a value is set, else 0
    public static volatile Integer GEAR;       // null: this firmware has no gear call
    public static volatile int initFailures;
    public static volatile boolean dead;       // service process gone: every call throws
    public static volatile int reads;
    public static volatile int created;   // first N initFunction calls throw, like a cold service
    public AptivCarSettingFunction(AndroidCarClient a, AptivCarClient b) { created++; }
    public void initFunction() { if (initFailures > 0) { initFailures--; throw new IllegalStateException("not connected"); } }
    public int getVehicleFunctionValue(int id) { reads++; if (dead) throw new IllegalStateException("DeadObjectException"); Integer v = VALUES.get(id); if (v == null) throw new IllegalArgumentException("no fn " + id); return v; }
    public static final java.util.List<String> SENT = new java.util.concurrent.CopyOnWriteArrayList<String>();
    /** The value that opens the power tailgate (0 or 1; the library doesn't say which). It reads its state back, never the command. */
    public static volatile int gateOpens = 1;
    /** Raw drive mode command (0x21703811) to the mode the car goes to; null: this car doesn't answer. */
    public static volatile Map<Integer, Integer> raw;
    public void setPropertyValue(int id, int value) {
        SENT.add("raw " + id + "=" + value);
        Map<Integer, Integer> r = raw;
        if (r != null && id == 0x21703811) state(r.containsKey(value) ? r.get(value) : 0, value);
    }
    private static void state(int mode, int command) { android.car.hardware.property.CarPropertyManager.put(0x2170381b, 0, new byte[]{(byte) mode, (byte) command, 0}); }
    public void setVehicleFunctionValue(int id, int value) {
        SENT.add("setting " + id + "=" + value);
        if (id == 57 && raw != null && value == 0) state(raw.containsKey(-1) ? raw.get(-1) : 0, 0);   // -1: stuck in this mode
        if (id == 327) { Integer st = VALUES.get(id); if (st != null && st == 2 && value == gateOpens) VALUES.put(id, 3); else if (st != null && st == 1 && value != gateOpens) VALUES.put(id, 4); return; }
        VALUES.put(id, value);
    }
    public int getVehicleGear() { Integer g = GEAR; if (g == null) throw new UnsupportedOperationException(); return g; }
    public int getVehicleFunctionState(int id) { Integer st = STATES.get(id); return st != null ? st : (VALUES.containsKey(id) ? 0x40 : 0); }   // NORMAL / NOT_EXIST
}
