package aptiv.support.car;
import android.content.Context; import android.os.Handler;
public class AndroidCarClient { public AndroidCarClient(Context c, Handler h) { if (!android.car.Car.available) throw new IllegalStateException("no car"); } }
