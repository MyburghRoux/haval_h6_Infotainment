package com.haval.h6dash;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertTrue;

/** Rough software-render cost per tab (the car draws with the GPU, so this is an upper bound). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class PerfTest {
    @Test public void drawCost() throws Exception {
        Intent i = new Intent();
        i.putExtra("demo", true);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        for (int tab = 0; tab < 7; tab++) {
            a.onTab(tab);
            View root = a.getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, CarScreen.W, 720);
            for (int k = 0; k < 5; k++) { Thread.sleep(50); ShadowLooper.idleMainLooper(); root.draw(c); }
            long t0 = System.nanoTime();
            int n = 30;
            for (int k = 0; k < n; k++) root.draw(c);
            double ms = (System.nanoTime() - t0) / 1e6 / n;
            System.out.println(String.format("PerfTest: tab %d %.1f ms/frame", tab, ms));
            assertTrue("tab " + tab + " " + ms + " ms", ms < 250);
        }
        ac.pause().stop().destroy();
    }
}
