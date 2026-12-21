package com.haval.h6dash;

import android.app.Activity;
import android.widget.FrameLayout;

/**
 * The offline map (driver, 2026-12-21: the map and where you are, inside H6 Dash; directions stay with
 * CarPlay). The map engine (MapLibre, in src/main/map/java so the laptop render tests build without it)
 * draws underneath H6 Dash's own screen; Home clears its Map card there and draws the speed, buttons
 * and bar on top, like any other card.
 *
 * All calls on the main thread. Positions in the map view's own pixels.
 */
interface MapHost {
    /** The running map, or null (no engine: the laptop tests, or it failed to start). */
    MapHost[] CURRENT = new MapHost[1];

    /** Where to show it on screen, in pixels; an empty rect (r <= l) hides it. */
    void place(int l, int t, int r, int b);
    /** True once the style has loaded and the map file is there. */
    boolean ready();
    /** Why there's no map, for the card ("" when there's nothing to say). */
    String problem();
    void night(boolean night);
    /** Glide the camera to here over ms (0: jump). bearing 0 is north up; padTop moves the focus down. */
    void follow(double lat, double lon, double bearing, double zoom, float padTop, int ms);
    /** Zoom where the map is now (after a drag), quickly. */
    void zoomTo(double zoom);
    /** A finger drag on the map, in pixels. */
    void panBy(float dx, float dy);
    /** Where a place is in the view, or null before the map is ready. */
    float[] toView(double lat, double lon);
    /** The camera's bearing now (degrees). */
    double bearing();
    /** The name (or number) of the road at this point of the view, "" for an unnamed road, null for none. */
    String roadAt(float x, float y);
    /** The drive so far: lon, lat pairs. */
    void trail(double[] lonLat, int n);
    /** Road watch's saved potholes: lon, lat pairs and times hit; ahead is the index of the one coming up, or -1. */
    void potholes(double[] lonLat, int[] hits, int n, int ahead);
    /** The view's height in pixels (0 while hidden). */
    int heightPx();
    int widthPx();
    void start();
    void resume();
    void pause();
    void stop();
    void destroy();

    /** Starts the map in root, under everything else, or returns null when the engine isn't in this build. */
    static MapHost create(Activity a, FrameLayout root) {
        try {
            Class<?> k = Class.forName("com.haval.h6dash.MapPane");
            return (MapHost) k.getDeclaredConstructor(Activity.class, FrameLayout.class).newInstance(a, root);
        } catch (Throwable t) {
            L.w("map: no engine: " + t);
            return null;
        }
    }
}
