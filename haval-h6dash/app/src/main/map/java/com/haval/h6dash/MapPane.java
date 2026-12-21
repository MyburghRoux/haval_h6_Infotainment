package com.haval.h6dash;

import android.app.Activity;
import android.graphics.PointF;
import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;

import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapLibreMapOptions;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.FeatureCollection;
import org.maplibre.geojson.LineString;
import org.maplibre.geojson.Point;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * MapHost with MapLibre Native (BSD-2-Clause). The map file: the Western Cape from OpenStreetMap
 * (Protomaps basemap, PMTiles), copied to the head unit at
 * /sdcard/Android/data/com.haval.h6dash/files/maps/western-cape.pmtiles. The style and the Barlow
 * label glyphs come from the app's assets (tools/map-preview/export-style.mjs makes them).
 *
 * The view is a SurfaceView under H6 Dash's own screen (added first to the root); Home clears its Map
 * card so it shows through. No gestures of its own: H6 Dash takes the touches and pans it.
 */
final class MapPane implements MapHost {
    static final String FILE = "western-cape.pmtiles";
    /** The road layers in the style, most important first (for the road under the car). */
    private static final String[] ROADS = {"road-highway", "road-major", "road-minor", "road-track"};

    private final Activity a;
    private final MapView view;
    private final File file;
    private MapLibreMap map;
    private Style style;
    private boolean night, styleNight, loading;
    private String problem = "Starting the map…";
    private final int[] at = {0, 0, 0, 0};
    private boolean created, started, resumed;

    MapPane(Activity a, FrameLayout root) {
        this.a = a;
        MapLibre.getInstance(a);
        File dir = a.getExternalFilesDir("maps");
        file = new File(dir == null ? new File("/sdcard/Android/data/com.haval.h6dash/files/maps") : dir, FILE);
        MapLibreMapOptions o = MapLibreMapOptions.createFromAttributes(a)
                .textureMode(false).attributionEnabled(false).logoEnabled(false).compassEnabled(false);
        view = new MapView(a, o);
        view.setVisibility(View.GONE);
        root.addView(view, 0, new FrameLayout.LayoutParams(1, 1));   // first: under H6 Dash's screen
        view.onCreate(null);
        created = true;
        view.getMapAsync(m -> {
            map = m;
            m.getUiSettings().setAllGesturesEnabled(false);   // H6 Dash's own touch handling pans it
            m.getUiSettings().setAttributionEnabled(false);   // Home draws "© OpenStreetMap" itself
            m.getUiSettings().setLogoEnabled(false);
            m.setMinZoomPreference(5);
            m.setMaxZoomPreference(17.5);
            loadStyle();
        });
        L.i("map: file " + file + (file.isFile() ? " (" + file.length() / 1048576 + " MB)" : " missing"));
    }

    private void loadStyle() {
        if (map == null || loading) return;
        if (!file.isFile()) { problem = "No map on the head unit yet"; style = null; return; }
        String json = asset(night ? "map/style-night.json" : "map/style-day.json");
        if (json == null) { problem = "The map style is missing from the app"; return; }
        json = json.replace("{TILES}", "pmtiles://file://" + file.getAbsolutePath());
        loading = true;
        final boolean n = night;
        map.setStyle(new Style.Builder().fromJson(json), s -> {
            loading = false; style = s; styleNight = n; problem = "";
            L.i("map: style " + (n ? "night" : "day") + " loaded");
            if (trailN > 1) trail(trailPts, trailN);
            if (holeN > 0) potholes(holePts, holeHits, holeN, holeAhead);
            if (night != styleNight) loadStyle();   // switched again while it loaded
        });
    }

    private String asset(String name) {
        try (InputStream in = a.getAssets().open(name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return b.toString("UTF-8");
        } catch (Exception e) { L.w("map: asset " + name + ": " + e); return null; }
    }

    @Override public void place(int l, int t, int r, int b) {
        boolean show = r > l && b > t;
        if (!show) { if (view.getVisibility() != View.GONE) view.setVisibility(View.GONE); return; }
        if (at[0] != l || at[1] != t || at[2] != r || at[3] != b || view.getVisibility() != View.VISIBLE) {
            at[0] = l; at[1] = t; at[2] = r; at[3] = b;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(r - l, b - t);
            lp.leftMargin = l; lp.topMargin = t;
            view.setLayoutParams(lp);
            view.setVisibility(View.VISIBLE);
        }
        if (style == null && !loading && map != null && file.isFile()) loadStyle();   // the file arrived since
    }

    @Override public boolean ready() { return style != null && view.getVisibility() == View.VISIBLE && view.getHeight() > 0; }
    @Override public String problem() { return style != null ? "" : file.isFile() ? problem : "No map on the head unit yet"; }

    @Override public void night(boolean n) {
        if (n == night) return;
        night = n;
        if (style != null && styleNight != n) loadStyle();
    }

    @Override public void follow(double lat, double lon, double bearing, double zoom, float padTop, int ms) {
        if (map == null) return;
        CameraPosition p = new CameraPosition.Builder().target(new LatLng(lat, lon)).zoom(zoom).bearing(bearing)
                .padding(0, padTop, 0, 0).build();
        if (ms <= 0) map.moveCamera(CameraUpdateFactory.newCameraPosition(p));
        else map.easeCamera(CameraUpdateFactory.newCameraPosition(p), ms, false);   // even speed: the next fix comes in a second
    }

    @Override public void zoomTo(double zoom) {
        if (map != null) map.easeCamera(CameraUpdateFactory.zoomTo(zoom), 250);
    }

    @Override public void panBy(float dx, float dy) {
        if (map == null) return;
        map.cancelTransitions();
        map.scrollBy(dx, dy);
    }

    @Override public float[] toView(double lat, double lon) {
        if (map == null || style == null) return null;
        PointF p = map.getProjection().toScreenLocation(new LatLng(lat, lon));
        return new float[]{p.x, p.y};
    }

    @Override public double bearing() { return map == null ? 0 : map.getCameraPosition().bearing; }

    @Override public String roadAt(float x, float y) {
        if (map == null || style == null) return null;
        List<Feature> fs = map.queryRenderedFeatures(new RectF(x - 14, y - 14, x + 14, y + 14), ROADS);
        if (fs.isEmpty()) return null;
        for (String layer : ROADS) {
            for (Feature f : fs) {
                String n = name(f);
                if (n != null && layer.equals(layerOf(f, fs))) return n;
            }
        }
        for (Feature f : fs) { String n = name(f); if (n != null) return n; }
        return "";
    }
    private static String name(Feature f) {
        for (String k : new String[]{"name:en", "name", "ref"})
            if (f.hasNonNullValueForProperty(k)) { String s = f.getStringProperty(k); if (s != null && !s.isEmpty()) return s; }
        return null;
    }
    /** Features don't say their layer; the kind says enough to rank them like ROADS. */
    private static String layerOf(Feature f, List<Feature> all) {
        String k = f.hasNonNullValueForProperty("kind") ? f.getStringProperty("kind") : "";
        String d = f.hasNonNullValueForProperty("kind_detail") ? f.getStringProperty("kind_detail") : "";
        if ("track".equals(d)) return "road-track";
        if ("highway".equals(k)) return "road-highway";
        if ("major_road".equals(k)) return "road-major";
        return "road-minor";
    }

    private double[] trailPts = new double[0];
    private int trailN;
    @Override public void trail(double[] lonLat, int n) {
        trailPts = lonLat; trailN = n;
        if (style == null || n < 2) return;
        GeoJsonSource s = style.getSourceAs("trail");
        if (s == null) return;
        List<Point> pts = new ArrayList<>(n);
        for (int i = 0; i < n; i++) pts.add(Point.fromLngLat(lonLat[i * 2], lonLat[i * 2 + 1]));
        s.setGeoJson(LineString.fromLngLats(pts));
    }

    private double[] holePts = new double[0];
    private int[] holeHits = new int[0];
    private int holeN, holeAhead = -1;
    @Override public void potholes(double[] lonLat, int[] hits, int n, int ahead) {
        holePts = lonLat; holeHits = hits; holeN = n; holeAhead = ahead;
        if (style == null) return;
        GeoJsonSource s = style.getSourceAs("potholes");
        if (s == null) return;
        List<Feature> fs = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Feature f = Feature.fromGeometry(Point.fromLngLat(lonLat[i * 2], lonLat[i * 2 + 1]));
            f.addNumberProperty("hits", hits[i]);
            f.addNumberProperty("ahead", i == ahead ? 1 : 0);
            fs.add(f);
        }
        s.setGeoJson(FeatureCollection.fromFeatures(fs));
    }

    @Override public int heightPx() { return view.getVisibility() == View.VISIBLE ? view.getHeight() : 0; }
    @Override public int widthPx() { return view.getVisibility() == View.VISIBLE ? view.getWidth() : 0; }

    @Override public void start() { if (created && !started) { started = true; view.onStart(); } }
    @Override public void resume() { if (started && !resumed) { resumed = true; view.onResume(); } }
    @Override public void pause() { if (resumed) { resumed = false; view.onPause(); } }
    @Override public void stop() { if (started) { started = false; view.onStop(); } }
    @Override public void destroy() { if (created) { created = false; view.onDestroy(); } }
}
