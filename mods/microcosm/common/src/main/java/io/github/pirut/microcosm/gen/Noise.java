package io.github.pirut.microcosm.gen;

/** Seeded hashes and smooth value noise in plain arithmetic: the same answer on every thread and every run. */
public final class Noise {
    private Noise() {}

    private static long mix(long h) {
        h ^= h >>> 33; h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33; h *= 0xc4ceb9fe1a85ec53L;
        return h ^ (h >>> 33);
    }

    /** A hash of two coordinates: 63 random bits, never negative. */
    public static long hash(long seed, int x, int z) {
        return mix(seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL + 0x165667B19E3779F9L)) & Long.MAX_VALUE;
    }

    /** A hash of three coordinates: 63 random bits, never negative. */
    public static long hash(long seed, int x, int y, int z) {
        return mix(hash(seed, x, z) ^ (y * 0x27D4EB2F165667C5L)) & Long.MAX_VALUE;
    }

    private static double unit(long seed, int x, int z) { return (hash(seed, x, z) & 0xFFFFFF) / (double) 0x1000000; }

    /** Smooth noise from 0 to 1 that changes over about one unit of {@code x} and {@code z}. */
    public static double smooth(long seed, double x, double z) {
        int x0 = (int) Math.floor(x), z0 = (int) Math.floor(z);
        double fx = x - x0, fz = z - z0;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double a = unit(seed, x0, z0), b = unit(seed, x0 + 1, z0), c = unit(seed, x0, z0 + 1), d = unit(seed, x0 + 1, z0 + 1);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }
}
