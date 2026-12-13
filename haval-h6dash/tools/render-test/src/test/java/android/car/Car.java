package android.car;

import android.car.hardware.property.CarPropertyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;

/** Test double with the Android 9 shape of android.car.Car. */
public class Car {
    public static volatile boolean available = false;   // LiveTest turns it on
    private final ServiceConnection conn;
    private Car(ServiceConnection c) { conn = c; }
    public static Car createCar(Context ctx, ServiceConnection c) {
        if (!available) throw new IllegalStateException("car service not present");
        return new Car(c);
    }
    public void connect() { if (conn != null) conn.onServiceConnected(new ComponentName("android.car", "Car"), null); }
    public void disconnect() {}
    public Object getCarManager(String name) { return "property".equals(name) ? CarPropertyManager.INSTANCE : null; }
}
