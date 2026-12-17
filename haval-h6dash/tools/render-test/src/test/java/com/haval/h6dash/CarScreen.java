package com.haval.h6dash;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

/**
 * The head unit's screen as the driver sees it: 1920 x 720, with the car's own side bar on the
 * left 100 px, so H6 Dash's window is 1820 x 720 from x 100 (measured on the car, 2026-12-17).
 * Screenshots made here line up with the car's own screenshots.
 */
final class CarScreen {
    static final int W = 1820, H = 720, X0 = 100;
    private CarScreen() {}

    /** Draws the laid-out window into a full-screen bitmap, the side bar black. */
    static void draw(View root, Bitmap full) {
        Canvas c = new Canvas(full);
        c.drawColor(0xFF000000);
        c.save();
        c.translate(X0, 0);
        c.clipRect(0, 0, W, H);
        root.draw(c);
        c.restore();
    }
}
