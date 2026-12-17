package com.haval.h6dash;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/** The climate popup guard: 2 while H6 Dash is in front, the car's own value back after, even after a crash. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class PopupGuardTest {
    @Test public void setsAndRestores() {
        Context ctx = RuntimeEnvironment.getApplication();
        ContentResolver cr = ctx.getContentResolver();
        SharedPreferences prefs = ctx.getSharedPreferences("popup-test", Context.MODE_PRIVATE);
        Settings.System.putInt(cr, PopupGuard.KEY, 1);
        PopupGuard g = new PopupGuard(ctx, prefs);
        g.engage();
        assertEquals(2, Settings.System.getInt(cr, PopupGuard.KEY, -1));
        g.release();
        assertEquals(1, Settings.System.getInt(cr, PopupGuard.KEY, -1));
        // a crash while in front: the next start keeps the car's value, not its own 2
        g.engage();
        PopupGuard after = new PopupGuard(ctx, prefs);
        after.engage();
        after.release();
        assertEquals(1, Settings.System.getInt(cr, PopupGuard.KEY, -1));
        // release without engage changes nothing
        Settings.System.putInt(cr, PopupGuard.KEY, 0);
        after.release();
        assertEquals(0, Settings.System.getInt(cr, PopupGuard.KEY, -1));
    }
}
