package aptiv.multidisplay;
public class AptivMultiDisplayManager {
    public static final java.util.List<String> SENT = new java.util.concurrent.CopyOnWriteArrayList<String>();
    public synchronized <T> void notifyValue(int id, T v) { SENT.add(id + " " + v); }
}
