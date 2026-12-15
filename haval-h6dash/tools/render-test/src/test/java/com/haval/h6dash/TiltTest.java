package com.haval.h6dash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Random;
import org.junit.Test;

/**
 * Pitch and roll whatever way the sensor is mounted. The car's frame here is x right, y forward,
 * z up; a mounting is a rotation from car to sensor axes, and the "sensor" reports what it would
 * feel: gravity (straight up, 9.81) plus the car's own push.
 */
public class TiltTest {
    static final double G = 9.81;

    /** Rotation matrix (rows = sensor axes in car coordinates). */
    static double[][] rot(double yawDeg, double pitchDeg, double rollDeg) {
        double a = Math.toRadians(yawDeg), b = Math.toRadians(pitchDeg), c = Math.toRadians(rollDeg);
        double[][] rz = {{Math.cos(a), -Math.sin(a), 0}, {Math.sin(a), Math.cos(a), 0}, {0, 0, 1}};
        double[][] rx = {{1, 0, 0}, {0, Math.cos(b), -Math.sin(b)}, {0, Math.sin(b), Math.cos(b)}};
        double[][] ry = {{Math.cos(c), 0, Math.sin(c)}, {0, 1, 0}, {-Math.sin(c), 0, Math.cos(c)}};
        return mul(mul(rz, rx), ry);
    }
    static double[][] mul(double[][] p, double[][] q) {
        double[][] r = new double[3][3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) r[i][j] += p[i][k] * q[k][j];
        return r;
    }
    static double[] apply(double[][] m, double[] v) {
        return new double[] { Tilt.dot(m[0], v), Tilt.dot(m[1], v), Tilt.dot(m[2], v) };
    }

    /**
     * What the sensor reads with the car at this pitch (nose up +) and roll (left down +), pushed
     * forward at accel m/s^2. mount: car axes to sensor axes.
     */
    static double[] reading(double[][] mount, double pitchDeg, double rollDeg, double accel) {
        double p = Math.toRadians(pitchDeg), r = Math.toRadians(rollDeg);
        // world up seen from the car: tilted by the car's pitch and roll
        double[] upInCar = { Math.cos(p) * Math.sin(r), Math.sin(p), Math.cos(p) * Math.cos(r) };
        double[] f = { upInCar[0] * G, upInCar[1] * G + accel, upInCar[2] * G };
        return apply(mount, f);
    }

    static double[] solve(double[][] mount, double pitch, double roll, double[] fwd) {
        double[] up = Tilt.unit(reading(mount, 0, 0, 0));          // "Set level here" on flat ground
        double[] g = reading(mount, pitch, roll, 0);
        return Tilt.angles(g, up, fwd != null ? fwd : Tilt.guessForward(up));
    }

    /** The head unit's screen frame (y up, z toward the driver): what the old code assumed. */
    @Test public void screenFrame() {
        double[][] screen = {{1, 0, 0}, {0, 0, 1}, {0, -1, 0}};   // sensor x = right, y = up, z = back
        double[] pr = solve(screen, 6, -3, null);
        assertEquals(6, pr[0], 0.05);
        assertEquals(-3, pr[1], 0.05);
    }

    /** A sensor in the car's own frame (z up, y forward): the old code read roll almost sideways-on here. */
    @Test public void carFrameWithoutLevel() {
        double[][] car = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        double[] g = reading(car, 5, 3, 0);
        double[] up = Tilt.snap(g);                                // no level pressed yet
        double[] pr = Tilt.angles(g, up, Tilt.guessForward(up));
        assertEquals(5, pr[0], 0.05);
        assertEquals(3, pr[1], 0.05);
    }

    /** The screen leaning back 25 degrees: once level is set, the lean doesn't show as pitch. */
    @Test public void leaningScreen() {
        double[][] screen = mul(new double[][] {{1, 0, 0}, {0, 0, 1}, {0, -1, 0}}, rot(0, 25, 0));
        double[] pr = solve(screen, 0, 0, null);
        assertEquals(0, pr[0], 0.05);
        assertEquals(0, pr[1], 0.05);
        pr = solve(screen, 10, 4, null);
        assertEquals(10, pr[0], 0.3);
        assertEquals(4, pr[1], 0.3);
    }

    /**
     * An awkward mounting (turned 70 degrees, leaning 25, tipped 8): the guessed forward is wrong,
     * so a simulated drive teaches it, with noise, cornering and small hills mixed in.
     */
    @Test public void learnsForwardFromDriving() {
        double[][] m = rot(70, 25, 8);
        double[] up = Tilt.unit(reading(m, 0, 0, 0));
        Random rnd = new Random(7);
        Tilt.ForwardLearner L = new Tilt.ForwardLearner();
        for (int s = 0; s < 200 && L.forward() == null; s++) {
            double a = (rnd.nextBoolean() ? 1 : -1) * (1.2 + 2 * rnd.nextDouble());   // speeding up or braking
            double hill = rnd.nextGaussian() * 2;
            double[] acc = reading(m, hill, 0, a);
            double[] lat = apply(m, new double[] { rnd.nextGaussian() * 0.5, 0, 0 });   // a little cornering
            for (int i = 0; i < 3; i++) acc[i] += lat[i] + rnd.nextGaussian() * 0.15;
            L.add(acc, null, up, a);
        }
        double[] f = L.forward();
        assertNotNull("forward learned", f);
        double[] pr = Tilt.angles(reading(m, 7, -5, 0), up, f);
        assertEquals(7, pr[0], 1.0);
        assertEquals(-5, pr[1], 1.0);
        // The guess alone gets this mounting wrong: that is what learning is for.
        double[] guess = Tilt.angles(reading(m, 7, -5, 0), up, Tilt.guessForward(up));
        assertEquals("guess is off", true, Math.abs(guess[0] - 7) > 2 || Math.abs(guess[1] + 5) > 2);
    }

    /** Samples that disagree (pushes in every direction) never set forward. */
    @Test public void noForwardFromNoise() {
        double[][] m = rot(0, 0, 0);
        double[] up = { 0, 0, 1 };
        Random rnd = new Random(3);
        Tilt.ForwardLearner L = new Tilt.ForwardLearner();
        for (int s = 0; s < 100; s++) {
            double ang = rnd.nextDouble() * 2 * Math.PI;
            double[] acc = { 2 * Math.cos(ang), 2 * Math.sin(ang), G };
            L.add(acc, null, up, 2);
        }
        assertNull(L.forward());
    }

    /** Level from the average of driving on rolling roads. */
    @Test public void levelFromDriving() {
        double[][] m = rot(15, 22, -6);
        Random rnd = new Random(11);
        Tilt.LevelLearner L = new Tilt.LevelLearner();
        for (int s = 0; s < Tilt.LEVEL_MIN; s++) L.add(reading(m, rnd.nextGaussian() * 3, rnd.nextGaussian() * 2, 0));
        double[] up = L.up();
        assertNotNull(up);
        double[] pr = Tilt.angles(reading(m, 0, 0, 0), up, Tilt.unit(apply(m, new double[] { 0, 1, 0 })));
        assertEquals(0, pr[0], 0.8);
        assertEquals(0, pr[1], 0.8);
    }
}
