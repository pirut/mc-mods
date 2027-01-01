package io.github.pirut.clamorworks.core.drone;

/**
 * The way a drone flies from one place to another: up, across in a shallow arc, and down onto the spot. The server only needs to know how
 * long it takes; clients draw the same path from the same few numbers.
 */
public final class Flight {
    /** Ticks for getting up and down, on top of the way itself. */
    private static final double UP_AND_DOWN = 9;
    /** An empty battery still gets a drone home, at this share of its speed. */
    static final double CRAWL = 0.3;

    /** @param speed blocks a tick */
    public static int ticks(double dx, double dy, double dz, double speed) {
        double way = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return way < 0.05 ? 1 : (int) Math.ceil(way / Math.max(0.01, speed) + Math.min(UP_AND_DOWN, 2 + way));
    }

    /** How high above the straight line the middle of a flight is. */
    static double lift(double way) {
        return Math.min(5.5, 0.35 + way * 0.16);
    }

    /**
     * Where a drone is.
     *
     * @param id  tells drones apart, so that two on the same way don't fly inside each other
     * @param t   0 at the start, 1 at the end
     * @param out x, y, z from the start; then yaw and pitch in degrees (yaw 0 = towards -z, turning to +x; pitch above 0 = nose down)
     */
    public static void sample(int id, double dx, double dy, double dz, double t, double[] out) {
        sample(id, dx, dy, dz, t, 1, out);
    }

    /** What {@link #sample} can be told to keep out of rock, the likeliest first: the usual arc, flatter ones, and higher ones over what stands in between. */
    public static final double[] ARCS = {1, 0.6, 0.3, 0.05, 1.7, 2.4};

    /** @param arc how much of its usual height the way has over the straight line: for clients only, it takes as long either way */
    public static void sample(int id, double dx, double dy, double dz, double t, double arc, double[] out) {
        t = Math.max(0, Math.min(1, t));
        double flat = Math.sqrt(dx * dx + dz * dz), way = Math.sqrt(flat * flat + dy * dy);
        // Gets going and slows down over the first and last part only, so long ways are flown at an even pace
        double ramp = Math.min(0.5, 3.0 / Math.max(3, way) + 0.08), s = ease(t, ramp);
        double edge = 2 * t - 1, hump = 1 - edge * edge * edge * edge;
        double aside = ((id * 37 & 15) / 15.0 - 0.5) * Math.min(1.6, flat * 0.12) * hump * Math.min(1, arc), higher = ((id * 11 & 7) / 7.0) * Math.min(1, flat * 0.06) * hump;
        out[0] = dx * s;
        out[1] = dy * s + (lift(way) * hump + higher) * arc;
        out[2] = dz * s;
        if (flat > 1e-6) {
            out[0] += -dz / flat * aside;
            out[2] += dx / flat * aside;
            out[3] = Math.toDegrees(Math.atan2(dx, -dz));
        } else {
            out[3] = 0;
        }
        // Nose down while it speeds up, up while it brakes, a little down in between
        double pace = flat < 0.3 ? 0 : Math.min(1, flat / 4);
        double push = t < ramp ? 1 - t / ramp : t > 1 - ramp ? -(t - 1 + ramp) / ramp : 0;
        double cruise = Math.min(1, Math.min(t, 1 - t) / Math.max(0.02, ramp * 0.6));
        out[4] = pace * (16 * push * Math.min(1, t / 0.03) * Math.min(1, (1 - t) / 0.03) + 9 * cruise);
    }

    /** 0..1 to 0..1 with an even middle and soft ends, {@code r} of the time each. */
    private static double ease(double t, double r) {
        double v = 1 / (1 - r);
        if (t < r) return v * t * t / (2 * r);
        if (t > 1 - r) return 1 - v * (1 - t) * (1 - t) / (2 * r);
        return v * (t - r / 2);
    }

    private Flight() {}
}
