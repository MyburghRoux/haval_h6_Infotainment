package com.haval.h6dash;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** A failing worker thread must not take the whole app down; a failing screen thread still does. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class GuardTest {
    @Test public void workerFailureIsContained() throws Exception {
        final AtomicReference<Throwable> reached = new AtomicReference<Throwable>();
        Thread.UncaughtExceptionHandler rec = new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) { reached.set(e); }
        };
        MainActivity.WorkerGuard g = new MainActivity.WorkerGuard(rec);

        Thread worker = new Thread(new Runnable() { public void run() { throw new IllegalStateException("car read"); } }, "h6dash-read");
        worker.setUncaughtExceptionHandler(g);
        worker.start(); worker.join(2000);
        assertNull("a worker failure must stay inside that worker", reached.get());

        g.uncaughtException(android.os.Looper.getMainLooper().getThread(), new RuntimeException("screen"));
        assertNotNull("a screen-thread failure still goes to the normal handler", reached.get());
    }

    @Test public void installsOnce() {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        try {
            MainActivity.guardWorkers();
            Thread.UncaughtExceptionHandler first = Thread.getDefaultUncaughtExceptionHandler();
            MainActivity.guardWorkers();
            assertSame("opening the app twice must not stack guards", first, Thread.getDefaultUncaughtExceptionHandler());
            assertTrue(first instanceof MainActivity.WorkerGuard);
        } finally { Thread.setDefaultUncaughtExceptionHandler(before); }
    }
}
