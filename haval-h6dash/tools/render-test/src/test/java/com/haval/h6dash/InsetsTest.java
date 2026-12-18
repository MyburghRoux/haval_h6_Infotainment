package com.haval.h6dash;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** If the GWM status bar (80 px top) and rail (100 px left) stay visible, the dashboard fits the space left. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1920dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class InsetsTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    private static void layout(View root) {
        root.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1920, 720);
    }

    @Test public void fitsAroundCarBars() throws Exception {
        Intent i = new Intent();
        i.putExtra("demo", true);
        i.putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        ViewGroup content = a.findViewById(android.R.id.content);
        ViewGroup root = (ViewGroup) content.getChildAt(0);
        View dash = root.getChildAt(0);

        Constructor<WindowInsets> k = WindowInsets.class.getDeclaredConstructor(Rect.class);
        k.setAccessible(true);
        // the unit kept its bars: not full screen (in full screen the H6 still reports its hidden rail, ignored)
        a.getWindow().getDecorView().setSystemUiVisibility(0);
        root.dispatchApplyWindowInsets(k.newInstance(new Rect(100, 80, 0, 0)));
        layout(a.getWindow().getDecorView());
        ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS);
        layout(a.getWindow().getDecorView());
        int[] at = new int[2];
        dash.getLocationInWindow(at);
        assertTrue("dash left " + at[0], at[0] >= 100);
        assertTrue("dash top " + at[1], at[1] >= 80);
        assertTrue("dash right", at[0] + dash.getWidth() <= 1920);
        assertTrue("dash bottom", at[1] + dash.getHeight() <= 720);

        // the All data page's real views must sit inside the dash area too
        a.onTab(5);
        for (int n = 0; n < 6; n++) { Thread.sleep(80); ShadowLooper.idleMainLooper(120, java.util.concurrent.TimeUnit.MILLISECONDS); }
        layout(a.getWindow().getDecorView());
        View host = root.getChildAt(1);
        int[] h = new int[2];
        host.getLocationInWindow(h);
        assertTrue("host left " + h[0], h[0] >= 100);
        assertTrue("host top " + h[1], h[1] >= 80);

        new File(OUT).mkdirs();
        for (int tab : new int[]{0, 6}) {
            a.onTab(tab);
            for (int n = 0; n < 6; n++) { Thread.sleep(80); ShadowLooper.idleMainLooper(120, java.util.concurrent.TimeUnit.MILLISECONDS); }
            View d = a.getWindow().getDecorView();
            layout(d);
            Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.draw(c);
            android.graphics.Paint p = new android.graphics.Paint(); p.setColor(0x80FF0000);
            c.drawRect(0, 0, 1920, 80, p); c.drawRect(0, 80, 100, 720, p);   // where the car's bars would be
            try (FileOutputStream fo = new FileOutputStream(new File(OUT, "insets-" + tab + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, fo); }
        }

        // bars hidden again: back to full screen
        root.dispatchApplyWindowInsets(k.newInstance(new Rect(0, 0, 0, 0)));
        layout(a.getWindow().getDecorView());
        assertEquals(0, root.getPaddingLeft());
        assertEquals(0, root.getPaddingTop());
        ac.pause().stop().destroy();
    }
}
