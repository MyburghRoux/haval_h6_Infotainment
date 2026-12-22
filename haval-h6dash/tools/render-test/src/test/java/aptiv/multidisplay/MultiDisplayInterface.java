package aptiv.multidisplay;
import android.content.Context;
public class MultiDisplayInterface {
    public interface ConnectionCallback extends android.content.ServiceConnection {
        default void onConnected() {}
        default void onDisconnected() {}
        default void onServiceConnected(android.content.ComponentName n, android.os.IBinder b) {}
        default void onServiceDisconnected(android.content.ComponentName n) {}
    }
    private final ConnectionCallback cb; private AptivMultiDisplayManager m;
    public MultiDisplayInterface(Context c, ConnectionCallback cb) { this.cb = cb; }
    public void connect() { m = new AptivMultiDisplayManager(); cb.onConnected(); }
    public AptivMultiDisplayManager getManager() { return m; }
}
