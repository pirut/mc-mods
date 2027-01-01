package io.github.pirut.clamorworks.core.belt;

import io.github.pirut.clamorworks.core.belt.BeltGraph.Shape;
import io.github.pirut.clamorworks.core.belt.BeltGraph.Slope;

/** Where an item on a belt is, inside its block. */
public final class BeltPath {
    /** Height of the belt surface. */
    public static final double SURFACE = 4 / 16.0;
    private static final double[] LANE_X = {5 / 16.0, 11 / 16.0};

    /**
     * The point at {@code t} on a lane's centre line, for a belt that faces north.
     *
     * <p>t runs from 0 (where items come in) to 1 (where they leave) and is usually pos / 256.0. Below 0 and above 1 the path
     * goes on straight, so a negative prevPos gives the right place in the block before.
     *
     * <p>out gets x, y, z in block units (0..1 inside the block, y up to 1.25 on a slope), then yaw and pitch in degrees: turn
     * the item by yaw about +y and then by pitch about +x, both right-handed (Axis.YP, then Axis.XP). Yaw 0 is north, 90 is west.
     */
    public static void sample(Shape shape, Slope slope, int lane, double t, float[] out) {
        double x = LANE_X[lane & 1], y = SURFACE, z = 1 - t, yaw = 0, pitch = 0;
        if (slope != Slope.FLAT) {
            double k = Math.max(0, Math.min(1, t));
            y += slope == Slope.UP ? k : 1 - k;
            if (t > 0 && t < 1) pitch = slope == Slope.UP ? 45 : -45;
        } else if (shape != Shape.STRAIGHT) {
            // A quarter circle round the corner between the way in and the way out. Worked out for LEFT, mirrored for RIGHT.
            boolean left = shape == Shape.LEFT;
            double r = left ? x : 1 - x;
            if (t <= 0) {
                x = t;
                z = r;
                yaw = -90;
            } else if (t < 1) {
                double a = t * Math.PI / 2;
                x = r * Math.sin(a);
                z = r * Math.cos(a);
                yaw = -90 * (1 - t);
            } else {
                x = r;
            }
            if (!left) {
                x = 1 - x;
                yaw = -yaw;
            }
        }
        out[0] = (float) x;
        out[1] = (float) y;
        out[2] = (float) z;
        out[3] = (float) yaw;
        out[4] = (float) pitch;
    }

    /** Turns a north-facing sample about the block's middle so it fits a belt that faces {@code dir}. */
    public static void turn(int dir, float[] out) {
        float x = out[0], z = out[2];
        switch (dir & 3) {
            case 1 -> { out[0] = 1 - z; out[2] = x; out[3] -= 90; }
            case 2 -> { out[0] = 1 - x; out[2] = 1 - z; out[3] += 180; }
            case 3 -> { out[0] = z; out[2] = 1 - x; out[3] += 90; }
            default -> { }
        }
    }

    private BeltPath() {}
}
