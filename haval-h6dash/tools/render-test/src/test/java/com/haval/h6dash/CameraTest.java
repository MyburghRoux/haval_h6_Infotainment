package com.haval.h6dash;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowCameraCharacteristics;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** The Camera tab when the unit does share cameras: list, open, switch, close, leave the tab. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1920dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class CameraTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    private static void pump(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); }
    }

    private static void clickables(View v, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v.isClickable() && v instanceof TextView) out.add(v);
        if (v instanceof ViewGroup) { ViewGroup g = (ViewGroup) v; for (int k = 0; k < g.getChildCount(); k++) clickables(g.getChildAt(k), out); }
    }

    @Test public void withCameras() throws Exception {
        CameraManager cm = (CameraManager) RuntimeEnvironment.getApplication().getSystemService(Context.CAMERA_SERVICE);
        for (String id : new String[]{"0", "1"}) {
            CameraCharacteristics ch = ShadowCameraCharacteristics.newCameraCharacteristics();
            ((ShadowCameraCharacteristics) org.robolectric.shadow.api.Shadow.extract(ch)).set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK);
            ((org.robolectric.shadows.ShadowCameraManager) org.robolectric.shadow.api.Shadow.extract(cm)).addCamera(id, ch);
        }
        Intent i = new Intent();
        i.putExtra("demo", true);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        a.onTab(4);
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1920, 720);
        pump(1000);
        List<View> cl = new ArrayList<View>();
        clickables(root, cl);
        StringBuilder names = new StringBuilder();
        for (View v : cl) names.append('[').append(((TextView) v).getText()).append(']');
        System.out.println("CameraTest clickables: " + names);
        for (int round = 0; round < 2; round++) {
            for (View v : cl) {
                String t = String.valueOf(((TextView) v).getText());
                if (t.startsWith("Open dashcam")) continue;
                v.performClick();
                pump(400);
            }
        }
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1920, 720);
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(b));
        new File(OUT).mkdirs();
        try (FileOutputStream fo = new FileOutputStream(new File(OUT, "camera-list.png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        a.onTab(0); pump(300); a.onTab(4); pump(300);
        ac.pause().stop().destroy();
        for (ShadowLog.LogItem it : ShadowLog.getLogs()) {
            if (!"H6Dash".equals(it.tag)) continue;
            System.out.println("CameraTest log: " + it.msg);
            assertFalse(it.msg, it.msg.startsWith("ui: ") || it.msg.startsWith("draw ") || it.msg.startsWith("poll: "));
        }
        assertTrue("camera rows listed: " + names, cl.size() >= 3);
    }
}
