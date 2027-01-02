package io.github.pirut.clamorworks.core.gear;

/** Bursts and things that are thrown. */
public final class Blast {
    /** Gravity and drag of everything that flies an arc here, a tick at a time: move by v, then v *= DRAG, then v.y -= GRAVITY. */
    public static final double GRAVITY = 0.05, DRAG = 0.99;

    /** What an ember shell does to whoever fired it and stands too near: damage in the middle, and how far off is far enough. */
    public static final double SELF = 30, SELF_REACH = 7.5;

    /** 1 in the middle, 0.3 at the rim, 0 outside. */
    public static double falloff(double distance, double radius) {
        if (!(distance < radius)) return 0;
        double t = Math.max(0, distance) / radius;
        return 1 - 0.7 * t * Math.sqrt(t);
    }

    /**
     * The speed that carries something from here to a point {@code dx, dy, dz} away in {@code ticks} ticks.
     */
    public static double[] lob(double dx, double dy, double dz, double ticks) {
        double sum = (1 - Math.pow(DRAG, ticks)) / (1 - DRAG), fallen = GRAVITY * (ticks - sum) / (1 - DRAG);
        return new double[]{dx / sum, (dy + fallen) / sum, dz / sum};
    }

    /** Ticks a shell of the long gun is on its way. */
    public static int flight(double distance) {
        return (int) Math.round(40 + distance * 0.35);
    }

    /** How high above the straight line from gun to target a long shell is, {@code t} 0..1 of the way along. */
    public static double rise(double distance, double t) {
        return (12 + distance * 0.3) * 4 * t * (1 - t);
    }

    /** Degrees the long gun's barrel stands up for a shot that far: what the path of {@link #rise} starts with, never flatter than 30. */
    public static double elevation(double distance) {
        return Math.max(30, Math.min(76, Math.toDegrees(Math.atan2((12 + distance * 0.3) * 4, Math.max(1, distance)))));
    }

    private Blast() {}
}
