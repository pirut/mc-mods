package io.github.pirut.bloodfeud.feud.strategy;

/**
 * A made-up world for the lab and the tests: each resource rises and falls smoothly over the map (value noise on a
 * grid of {@code cell} blocks), so neighbours differ and a pack's ground can be rich in one thing and poor in another.
 * The same seed gives the same map.
 */
public final class NoiseTerrain implements Terrain {
    private final long seed;
    private final int cell;

    public NoiseTerrain(long seed, int cell) {
        this.seed = seed;
        this.cell = Math.max(16, cell);
    }

    @Override
    public double[] yields(String dimension, int x, int z) {
        double[] out = new double[Resource.COUNT];
        for (int r = 0; r < out.length; r++) {
            double n = noise(r * 7919L + dimension.hashCode(), x / (double) cell, z / (double) cell); // 0..1
            out[r] = Terrain.AVERAGE[r] * (0.3 + 2.4 * n * n); // about 1 on average, 0.3 to 2.7
        }
        return out;
    }

    private double noise(long salt, double fx, double fz) {
        int x0 = (int) Math.floor(fx), z0 = (int) Math.floor(fz);
        double tx = smooth(fx - x0), tz = smooth(fz - z0);
        double a = corner(salt, x0, z0), b = corner(salt, x0 + 1, z0);
        double c = corner(salt, x0, z0 + 1), d = corner(salt, x0 + 1, z0 + 1);
        return lerp(lerp(a, b, tx), lerp(c, d, tx), tz);
    }

    private double corner(long salt, int x, int z) {
        long h = seed ^ salt * 0x9E3779B97F4A7C15L ^ x * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return (h >>> 11) / (double) (1L << 53);
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
