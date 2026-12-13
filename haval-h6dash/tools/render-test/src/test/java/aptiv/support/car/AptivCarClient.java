package aptiv.support.car;
import android.content.Context; import android.os.Handler;
public class AptivCarClient { public AptivCarClient(Context c, Handler h) { if (!android.car.Car.available) throw new IllegalStateException("no car"); } }
