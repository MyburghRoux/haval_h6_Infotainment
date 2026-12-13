package android.car.hardware.property;

import android.car.hardware.CarPropertyConfig;
import android.car.hardware.CarPropertyValue;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Android 9 shape: only getProperty(Class, id, area), with the exact-class check P has. */
public class CarPropertyManager {
    public static final CarPropertyManager INSTANCE = new CarPropertyManager();
    public static final Map<String, Object> VALUES = new ConcurrentHashMap<String, Object>();
    public static volatile int reads;

    public static void put(int id, int area, Object v) { VALUES.put(id + ":" + area, v); }

    @SuppressWarnings("unchecked")
    public <E> CarPropertyValue<E> getProperty(Class<E> clazz, int propId, int area) {
        reads++;
        Object v = VALUES.get(propId + ":" + area);
        if (v == null) throw new IllegalArgumentException("Unsupported property: " + propId);
        if (v.getClass() != clazz) throw new IllegalArgumentException("Invalid property type. Expected: " + clazz + ", but was: " + v.getClass());
        return new CarPropertyValue<E>((E) v);
    }

    public List<CarPropertyConfig> getPropertyList() {
        List<CarPropertyConfig> out = new ArrayList<CarPropertyConfig>();
        for (String k : VALUES.keySet()) {
            String[] p = k.split(":");
            out.add(new CarPropertyConfig(Integer.parseInt(p[0]), new int[]{Integer.parseInt(p[1])}));
        }
        return out;
    }
}
