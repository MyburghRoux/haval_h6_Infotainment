package com.haval.h6dash;

import org.junit.Test;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** Following a recorded track either way round, reading its file, and saved places. */
public class RouteTest {
    static final double LA = -25.75, LO = 28.19, D = Math.toRadians(1) * 6371000, K = Math.cos(Math.toRadians(LA));
    static double[] p(double e, double n) { return new double[]{LA + n / D, LO + e / D / K}; }
    /** A leg from the last point, a point every 10 m, with the wander a GPS has. */
    static void leg(List<double[]> l, double e, double n) {
        double[] a = l.get(l.size() - 1);
        double ae = (a[1] - LO) * D * K, an = (a[0] - LA) * D, len = Math.hypot(e - ae, n - an);
        java.util.Random r = new java.util.Random(l.size());
        for (double m = 10; m < len; m += 10) l.add(p(ae + (e - ae) * m / len + r.nextGaussian() * 1.5, an + (n - an) * m / len + r.nextGaussian() * 1.5));
        l.add(p(e, n));
    }
    /** 500 m north, right, 400 m east, left, 300 m north. */
    static List<double[]> track() { List<double[]> l = new ArrayList<double[]>(); l.add(p(0, 0)); leg(l, 0, 500); leg(l, 400, 500); leg(l, 400, 800); return l; }
    private static Route.Cue cue(Route r, double e, double n, double hd) { double[] a = p(e, n); return r.cue(a[0], a[1], hd, true); }

    @Test public void turnsBothWays() {
        Route f = Route.of(track(), false), b = Route.of(track(), true);
        assertEquals(1200, f.total, 40);
        assertEquals("no turns made up on the straights", 2, f.turns.size());
        assertEquals(ClusterBridge.RIGHT, f.turns.get(0).arrow); assertEquals(500, f.turns.get(0).at, 20);
        assertEquals(ClusterBridge.LEFT, f.turns.get(1).arrow); assertEquals(900, f.turns.get(1).at, 25);
        assertEquals(2, b.turns.size());
        assertEquals("backwards the last left is a right", ClusterBridge.RIGHT, b.turns.get(0).arrow); assertEquals(300, b.turns.get(0).at, 20);
        assertEquals(ClusterBridge.LEFT, b.turns.get(1).arrow);
    }

    @Test public void drivingIt() {
        Route r = Route.of(track(), false);
        Route.Cue q = cue(r, 5, 300, 0);
        assertEquals(ClusterBridge.RIGHT, q.arrow); assertEquals(200, q.metres, 25); assertEquals("Track", q.text);
        q = cue(r, 100, 497, 90);
        assertEquals(ClusterBridge.LEFT, q.arrow); assertEquals(300, q.metres, 30);
        // 100 m off to the south-east: back to the track first
        q = cue(r, 250, 380, 90);
        assertEquals(ClusterBridge.LEFT, q.arrow); assertEquals(120, q.metres, 10);
        // on it, but facing back: turn round after a few seconds, not at once
        for (int i = 0; i < 3; i++) assertNotEquals(ClusterBridge.U_TURN, cue(r, 200 - i * 8, 500, 270).arrow);
        assertEquals(ClusterBridge.U_TURN, cue(r, 170, 500, 270).arrow);
        q = cue(r, 400, 650, 0);
        assertEquals("End", q.text); assertEquals(150, q.metres, 15); assertFalse(q.done);
        q = cue(r, 400, 790, 0);
        assertTrue(q.done); assertEquals(ClusterBridge.ARRIVE, q.arrow);
    }

    /** In and out on the same road: passing the same spot twice mustn't skip the camp at the end of it. */
    @Test public void sameRoadTwice() {
        List<double[]> l = new ArrayList<double[]>(); l.add(p(0, 0)); leg(l, 0, 600); leg(l, 4, 600); leg(l, 4, 0);
        Route r = Route.of(l, false);
        assertEquals(1, r.turns.size()); assertEquals(ClusterBridge.U_TURN, r.turns.get(0).arrow);
        for (int n = 0; n <= 560; n += 20) { Route.Cue q = cue(r, 2, n, 0); assertEquals("at " + n, ClusterBridge.U_TURN, q.arrow); assertEquals(600 - n, q.metres, 25); }
        for (int n = 580; n >= 300; n -= 20) cue(r, 2, n, 180);
        Route.Cue q = cue(r, 2, 280, 180);
        assertEquals("End", q.text); assertEquals(280, q.metres, 25);
    }

    @Test public void tooShort() {
        List<double[]> l = new ArrayList<double[]>();
        assertNull(Route.of(l, false)); l.add(p(0, 0)); assertNull(Route.of(l, true)); leg(l, 0, 60); assertNull(Route.of(l, false));
    }

    @Test public void readsACutOffFile() throws Exception {
        File f = File.createTempFile("track", ".gpx");
        Files.write(f.toPath(), ("<gpx><trk><trkseg>\n<trkpt lat=\"-25.750000\" lon=\"28.190000\"><ele>1400</ele><time>x</time></trkpt>\n"
                + "<trkpt lat=\"-25.751000\" lon=\"28.190500\"><time>x</time></trkpt>\n<trkpt lat=\"-25.752000\" lon=\"28.1").getBytes("UTF-8"));
        List<double[]> l = Guide.read(f);
        assertEquals(2, l.size()); assertEquals(28.1905, l.get(1)[1], 1e-9);
        assertTrue(f.delete());
    }

    @Test public void savedPlaces() throws Exception {
        File f = File.createTempFile("spots", ".txt"); assertTrue(f.delete());
        Spots s = new Spots(f);
        double[] g = p(0, 300), t = p(5, 900);
        s.add(Spots.GATE, g[0], g[1], 0, 1); s.add(Spots.LEFT, t[0], t[1], 0, 2);
        s = new Spots(f);   // as after a restart
        assertEquals(2, s.size());
        double[] me = p(0, 0);
        assertEquals("Gate", s.ahead(me[0], me[1], 0, 40).hud());
        assertNull("behind the car", s.ahead(me[0], me[1], 180, 40));
        assertNull("standing still", s.ahead(me[0], me[1], 0, 0));
        double[] side = p(60, 100);
        assertNull("on another road", s.ahead(side[0], side[1], 0, 40));
        me = p(0, 600);
        Spots.Spot turn = s.ahead(me[0], me[1], 0, 40);
        assertEquals("Turn", turn.hud()); assertEquals(ClusterBridge.LEFT, turn.arrow(0));
        assertEquals("from the other side it's on the right", ClusterBridge.RIGHT, turn.arrow(180));
        s.remove(turn); assertEquals(1, new Spots(f).size());
        for (Spots.Spot q : s.near(me[0], me[1])) assertTrue("fits the HUD", q.hud().length() <= 7);
        assertTrue(f.delete());
    }
}
