package com.haval.h6dash;

/**
 * Pitch and roll from the head unit's motion sensor, whatever way the sensor is mounted.
 *
 * The sensor reports "down" (gravity) in its own three axes. Which of those axes is up and
 * which is forward depends on how the board sits in the dash and on Aptiv's sensor driver, so
 * nothing here assumes them:
 *  - Up comes from the level reference: "Set level here" on flat ground, or, until that is
 *    pressed, the average direction of gravity over driving (roads average out level). With
 *    neither, the sensor axis closest to gravity is taken as up.
 *  - Forward is learned while driving: when the car speeds up or brakes in a straight line, the
 *    sensor feels a push along the car's length, and the direction of that push (sign from the
 *    car's speed) is forward. Until learned, a guess from the usual mountings is used.
 * Then pitch = lean of gravity along forward (nose up positive) and roll = lean along right
 * (left side down positive).
 */
final class Tilt {
    /** Seconds of straight-line speeding up or braking needed before the learned forward is used. */
    static final int FWD_MIN = 12;
    /** Seconds of driving above 15 km/h before the driving average is used as level. */
    static final int LEVEL_MIN = 120;

    private Tilt() {}

    static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    static double len(double[] a) { return Math.sqrt(dot(a, a)); }
    static double[] cross(double[] a, double[] b) {
        return new double[] { a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0] };
    }
    static double[] unit(double[] a) {
        double l = len(a);
        return l < 1e-9 ? null : new double[] { a[0] / l, a[1] / l, a[2] / l };
    }
    /** The part of a at right angles to the unit vector u. */
    static double[] reject(double[] a, double[] u) {
        double k = dot(a, u);
        return new double[] { a[0] - k * u[0], a[1] - k * u[1], a[2] - k * u[2] };
    }

    /** The sensor axis (with sign) closest to g: used as up when nothing better is known. */
    static double[] snap(double[] g) {
        int i = 0;
        for (int k = 1; k < 3; k++) if (Math.abs(g[k]) > Math.abs(g[i])) i = k;
        double[] u = new double[3];
        u[i] = g[i] >= 0 ? 1 : -1;
        return u;
    }

    /**
     * Forward before it is learned. Up near the sensor's y axis means the screen layout
     * (Android's: x right, y up, z out of the screen toward the driver, so forward is -z); up near
     * z means the car layout car sensor drivers use (x right, y forward, z up, so forward is +y).
     */
    static double[] guessForward(double[] up) {
        double[] f;
        if (Math.abs(up[2]) >= Math.abs(up[1]) && Math.abs(up[2]) >= Math.abs(up[0])) f = new double[] { 0, up[2] >= 0 ? 1 : -1, 0 };
        else f = new double[] { 0, 0, -1 };
        return unit(reject(f, up));
    }

    /** {pitch, roll} in degrees. g: gravity as the sensor reports it; up, forward: unit vectors. */
    static double[] angles(double[] g, double[] up, double[] forward) {
        double[] f = unit(reject(forward, up));
        if (f == null) f = guessForward(up);
        double[] r = cross(f, up);                       // right = forward x up
        double gu = dot(g, up), gf = dot(g, f), gr = dot(g, r);
        double pitch = Math.toDegrees(Math.atan2(gf, Math.sqrt(gr * gr + gu * gu)));
        double roll = Math.toDegrees(Math.atan2(gr, gu));
        return new double[] { pitch, roll };
    }

    /** Learns forward from straight-line speeding up and braking. */
    static final class ForwardLearner {
        final double[] sum = new double[3];
        double weight;
        int n;

        /**
         * One second of driving. acc: raw accelerometer (gravity plus the car's own push),
         * g: gravity from a gravity sensor, or null (then only the part of acc along up is taken
         * as gravity), up: unit up, carAccel: the car's change in speed in m/s^2.
         * Returns true when the sample was used.
         */
        boolean add(double[] acc, double[] g, double[] up, double carAccel) {
            if (acc == null || up == null || Math.abs(carAccel) < 1.0 || Math.abs(carAccel) > 8) return false;
            // The push is what the raw sensor feels beyond gravity, minus anything along up.
            double[] d = reject(g == null ? acc : new double[] { acc[0] - g[0], acc[1] - g[1], acc[2] - g[2] }, up);
            double m = len(d);
            if (m < 0.4 * Math.abs(carAccel) || m > 2.5 * Math.abs(carAccel)) return false;   // not this push
            double s = Math.signum(carAccel) / m;
            for (int i = 0; i < 3; i++) sum[i] += d[i] * s;
            weight += 1; n++;
            return true;
        }
        /** How well the samples agree, 0..1 (1 = all the same direction). */
        double agreement() { return weight == 0 ? 0 : len(sum) / weight; }
        /** Learned forward, or null until there are enough samples that agree. */
        double[] forward() { return n >= FWD_MIN && agreement() > 0.6 ? unit(sum) : null; }
    }

    /** Level from the average direction of gravity while driving. */
    static final class LevelLearner {
        final double[] sum = new double[3];
        int n;
        void add(double[] g) {
            double[] u = unit(g);
            if (u == null) return;
            for (int i = 0; i < 3; i++) sum[i] += u[i];
            n++;
        }
        double[] up() { return n >= LEVEL_MIN ? unit(sum) : null; }
    }
}
