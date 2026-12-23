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
    public void setVehicleFunctionValue(int id, int value) {
        SENT.add("setting " + id + "=" + value);
        if (id == 327) { Integer st = VALUES.get(id); if (st != null && st == 2 && value == gateOpens) VALUES.put(id, 3); else if (st != null && st == 1 && value != gateOpens) VALUES.put(id, 4); return; }
        VALUES.put(id, value);
    }
    public int getVehicleGear() { Integer g = GEAR; if (g == null) throw new UnsupportedOperationException(); return g; }
    public int getVehicleFunctionState(int id) { Integer st = STATES.get(id); return st != null ? st : (VALUES.containsKey(id) ? 0x40 : 0); }   // NORMAL / NOT_EXIST
}
