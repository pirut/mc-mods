package io.github.pirut.microcosm.client;

/** One walking giant. All distances here are in the normal world's blocks. */
final class Footfalls {
    private static final double MIN_WALK = 0.008;
    private static final int REST_TICKS = 5;
    private double stride;
    private int idle, ticksSinceTarget, falling;
    private double descent;
    private boolean supported, landing;

    /** The server sends a position every two ticks. Never interpolate a teleport into a run. */
    static boolean discontinuity(double dx, double dy, double dz) {
        return dx * dx + dz * dz > 1.25 * 1.25 || Math.abs(dy) > 2.5;
    }

    void reset() {
        stride = descent = 0;
        falling = idle = ticksSinceTarget = 0;
        supported = landing = false;
    }

    /**
     * Stand-ins aren't ticked by the world, and the packet has no ground flag. Look for feet holding
     * still at a block, slab, snow layer etc. A single downward correction isn't a fall.
     */
    void target(double y, double dy, double walked, int ticks) {
        // Several targets can arrive together. Only measured stillness counts as rest.
        ticksSinceTarget = 0;
        idle = walked < MIN_WALK * ticks ? idle + ticks : 0;
        if (idle >= REST_TICKS) stride = 0;
        supported = Math.abs(dy) < 0.001 && Math.abs(y - Math.rint(y * 16) / 16) < 0.001;
        if (!supported) {
            landing = false;
            stride = 0;
            if (dy < -0.01) {
                falling++;
                descent -= dy;
            } else {
                falling = 0;
                descent = 0;
            }
        } else {
            landing |= falling >= 2 && descent >= 0.4;
            falling = 0;
            descent = 0;
        }
    }

    /** Called on each interpolated tick. Wait until the drawn feet have caught up with the ground. */
    float advance(double walked, double remainingY, double width) {
        // Forget the stride and any pending landing after a second without a target.
        if (++ticksSinceTarget > 20) {
            reset();
            return 0;
        }
        if (!supported || Math.abs(remainingY) > 0.04) return 0;
        if (landing) {
            landing = false;
            stride = 0;
            return 1.6F;
        }
        if (idle >= REST_TICKS || walked < MIN_WALK) return 0;
        stride += walked;
        double step = Math.max(1.0, width * 1.25);
        if (stride < step) return 0;
        stride %= step;
        return 1;
    }

    static float strength(double distance, float weight) {
        double near = Math.max(0, 1 - distance / 9);
        return (float) Math.min(1, near * near * weight);
    }

    /** Keep the sound inside Minecraft's audible radius even when the giant is hundreds of small blocks away. */
    static double projection(double distance) {
        return distance < 1.0e-6 ? 0 : Math.min(1, 4 / distance);
    }
}
