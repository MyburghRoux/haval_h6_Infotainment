package com.haval.h6dash;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w1820dp-h720dp-land-mdpi", manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RenderTest {
    static final String OUT = System.getProperty("out.dir", "/tmp/work/renders");

    private void shoot(boolean demo, String prefix) throws Exception {
        new File(OUT).mkdirs();
        Intent i = new Intent();
        i.putExtra("demo", demo);
        i.putExtra("tab", 0);
        ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class, i).setup();
        MainActivity a = ac.get();
        for (int tab = 0; tab < 21; tab++) {   // 12 Health, 13 Fuel, 14 Trail log, 15 Road watch, 16 Service, 17 Auto climate, 18 Home
            a.onTab(tab);
            for (int k = 0; k < 12; k++) { Thread.sleep(120); ShadowLooper.idleMainLooper(120, java.util.concurrent.TimeUnit.MILLISECONDS); }
            View root = a.getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(CarScreen.W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, CarScreen.W, 720);
            ShadowLooper.idleMainLooper();
            Bitmap b = Bitmap.createBitmap(1920, 720, Bitmap.Config.ARGB_8888);
            CarScreen.draw(root, b);
            try (FileOutputStream fo = new FileOutputStream(new File(OUT, prefix + "-" + tab + ".png"))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, fo);
            }
        }
        ac.pause().stop().destroy();
    }

    @Test public void renderDemo() throws Exception { shoot(true, "demo"); }
    @Test public void renderNoCar() throws Exception { shoot(false, "nocar"); }
    /** The dark night look, every tab (the boards' Concept A colours). */
    @Test public void renderDemoNight() throws Exception {
        android.content.SharedPreferences p = org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("h6dash", 0);
        p.edit().putInt("theme", Car.THEME_NIGHT).commit();
        try { shoot(true, "night"); } finally { p.edit().remove("theme").commit(); Pal.apply(false); }
    }
}
