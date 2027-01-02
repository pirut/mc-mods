package io.github.pirut.clamorworks.core.swarm;

/**
 * Keeps an attack broad. The flow field leads everybody along the same best way, which on its own makes one thick file and then a heap at a
 * single spot of the wall. Here each has a place abreast that it keeps to while the way is open, and whoever is squeezed goes round the
 * heap instead of into it.
 */
public final class Front {
    /** Blocks from the works at which places no longer matter: from there on each goes for something to wreck. */
    private static final double CLOSE = 10;

    /** Half the width of the front of a column of this many, in blocks: 8 for ten, 18 for a hundred, never more than 32. */
    public static double half(int size) {
        return Math.min(32, 3 + 1.5 * Math.sqrt(Math.max(0, size)));
    }

    /** A place in the front, -1 (one end) to 1. Numbers that follow each other are far apart, and any run of them is spread evenly. */
    public static double place(int number) {
        double v = number * 0.6180339887498949;
        return (v - Math.floor(v)) * 2 - 1;
    }

    /**
     * Bends a way sideways, towards the line on which someone keeps its place abreast. Leaves it alone where the field leads round something
     * or the works are near.
     *
     * @param way the field's answer, a unit vector; changed in place and still a unit vector
     * @param x where it is, seen from the works
     * @param homeX the side its column came from, seen from the works: a unit vector
     * @param lane its place in blocks: {@link #place} times {@link #half}
     */
    public static void abreast(float[] way, double x, double z, double homeX, double homeZ, double lane) {
        if (x * homeX + z * homeZ < CLOSE || way[0] * homeX + way[1] * homeZ > -0.7) return;
        double off = lane - (z * homeX - x * homeZ), by = Math.max(-0.6, Math.min(0.6, off / 8));
        turn(way, way[0] - homeZ * by, way[1] + homeX * by);
    }

    /**
     * Turns someone who is squeezed away from the thick of it: to the side the others push it to, the harder the more. On the march that
     * widens the column, at a wall it widens the heap.
     *
     * @param way where it wants to go, a unit vector; changed in place and still a unit vector
     * @param crush see {@link Crowd#crush}
     * @param left  the side it takes when it is pushed to neither
     */
    public static void spill(float[] way, float crush, float pushX, float pushZ, boolean left) {
        if (crush < 0.5f) return;
        float side = pushZ * way[0] - pushX * way[1], by = Math.min(1.6f, (crush - 0.5f) * 1.1f);
        if (side < -0.004f || side < 0.004f && left) by = -by;
        turn(way, way[0] - way[1] * by, way[1] + way[0] * by);
    }

    private static void turn(float[] way, double x, double z) {
        double d = Math.sqrt(x * x + z * z);
        if (d < 1e-6) return;
        way[0] = (float) (x / d);
        way[1] = (float) (z / d);
    }

    private Front() {}
}
