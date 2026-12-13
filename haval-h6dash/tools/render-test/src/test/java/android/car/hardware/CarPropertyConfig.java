package android.car.hardware;
public class CarPropertyConfig<T> {
    private final int id; private final int[] areas;
    public CarPropertyConfig(int id, int[] areas) { this.id = id; this.areas = areas; }
    public int getPropertyId() { return id; }
    public int[] getAreaIds() { return areas; }
}
