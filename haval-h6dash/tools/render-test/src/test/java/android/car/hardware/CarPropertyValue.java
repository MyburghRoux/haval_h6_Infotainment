package android.car.hardware;
public class CarPropertyValue<T> {
    private final T v;
    public CarPropertyValue(T v) { this.v = v; }
    public T getValue() { return v; }
}
