package aptiv.support.car;
import java.util.Map; import java.util.concurrent.ConcurrentHashMap;
public class AptivCarHvacFunction {
    public static final Map<Integer, Integer> VALUES = new ConcurrentHashMap<Integer, Integer>();
    public AptivCarHvacFunction(AndroidCarClient a, AptivCarClient b) {}
    public void initFunction() {}
    public int getHvacFunctionValue(int id) { Integer v = VALUES.get(id); return v == null ? 0 : v; }
    public int getHvacFunctionState(int id) { return 1; }
}
