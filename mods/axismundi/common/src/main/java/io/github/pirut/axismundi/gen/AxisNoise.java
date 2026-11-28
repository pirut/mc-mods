package io.github.pirut.axismundi.gen;

/**
 * Thread-safe, immutable, deterministic seeded gradient noise and coordinate-hashing utilities
 * for Axis Mundi's procedural transition bands.
 *
 * <p>Uses Perlin's improved gradient noise with C2 quintic fade and SplitMix64 permutation seeding.
 * Holds zero mutable state after construction so parallel Chunks3 cube workers share instances
 * without synchronization or allocation.
 */
public final class AxisNoise {
    private static final int[][] GRAD3 = {
            {1, 1, 0}, {-1, 1, 0}, {1, -1, 0}, {-1, -1, 0},
            {1, 0, 1}, {-1, 0, 1}, {1, 0, -1}, {-1, 0, -1},
            {0, 1, 1}, {0, -1, 1}, {0, 1, -1}, {0, -1, -1},
            {1, 1, 0}, {-1, 1, 0}, {0, -1, 1}, {0, -1, -1}
    };

    private final short[] perm = new short[512];

    public AxisNoise(long seed) {
        short[] p = new short[256];
        for (int i = 0; i < 256; i++) {
            p[i] = (short) i;
        }
        long state = seed;
        for (int i = 255; i > 0; i--) {
            state = mix64(state + 0x9E3779B97F4A7C15L);
            int j = (int) Long.remainderUnsigned(state, i + 1L);
            short tmp = p[i];
            p[i] = p[j];
            p[j] = tmp;
        }
        for (int i = 0; i < 512; i++) {
            perm[i] = p[i & 255];
        }
    }

    /** Improved 3D gradient noise in approximately {@code [-1.0, 1.0]}. */
    public double noise3(double x, double y, double z) {
        int xi = fastFloor(x);
        int yi = fastFloor(y);
        int zi = fastFloor(z);

        double xf = x - xi;
        double yf = y - yi;
        double zf = z - zi;

        double u = fade(xf);
        double v = fade(yf);
        double w = fade(zf);

        int X = xi & 255;
        int Y = yi & 255;
        int Z = zi & 255;

        int a = perm[X] + Y;
        int aa = perm[a] + Z;
        int ab = perm[a + 1] + Z;
        int b = perm[X + 1] + Y;
        int ba = perm[b] + Z;
        int bb = perm[b + 1] + Z;

        double x1 = lerp(u, grad3(perm[aa], xf, yf, zf), grad3(perm[ba], xf - 1.0, yf, zf));
        double x2 = lerp(u, grad3(perm[ab], xf, yf - 1.0, zf), grad3(perm[bb], xf - 1.0, yf - 1.0, zf));
        double y1 = lerp(v, x1, x2);

        double x3 = lerp(u, grad3(perm[aa + 1], xf, yf, zf - 1.0), grad3(perm[ba + 1], xf - 1.0, yf, zf - 1.0));
        double x4 = lerp(u, grad3(perm[ab + 1], xf, yf - 1.0, zf - 1.0), grad3(perm[bb + 1], xf - 1.0, yf - 1.0, zf - 1.0));
        double y2 = lerp(v, x3, x4);

        return lerp(w, y1, y2);
    }

    /** Improved 2D gradient noise in approximately {@code [-1.0, 1.0]}. */
    public double noise2(double x, double y) {
        return noise3(x, y, 0.37129);
    }

    /** Normalized 3D fractional Brownian motion in approximately {@code [-1.0, 1.0]}. */
    public double fbm3(double x, double y, double z, int octaves) {
        double sum = 0.0;
        double amp = 1.0;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * noise3(x * freq, y * freq, z * freq);
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        return sum / norm;
    }

    /** Normalized 2D fractional Brownian motion in approximately {@code [-1.0, 1.0]}. */
    public double fbm2(double x, double y, int octaves) {
        double sum = 0.0;
        double amp = 1.0;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * noise2(x * freq, y * freq);
            norm += amp;
            amp *= 0.5;
            freq *= 2.03;
        }
        return sum / norm;
    }

    private static int fastFloor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    private static double fade(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    private static double lerp(double t, double a, double b) {
        return a + t * (b - a);
    }

    private static double grad3(int hash, double x, double y, double z) {
        int[] g = GRAD3[hash & 15];
        return g[0] * x + g[1] * y + g[2] * z;
    }

    /** SplitMix64 finalizer for deterministic coordinate hashing. */
    public static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static long hash2(long seed, int x, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L);
        h = mix64(h ^ (z * 0xC2B2AE3D27D4EB4FL));
        return h;
    }

    public static long hash3(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L);
        h = mix64(h ^ (y * 0xBF58476D1CE4E5B9L));
        h = mix64(h ^ (z * 0xC2B2AE3D27D4EB4FL));
        return h;
    }

    /** Deterministic uniform double in {@code [0.0, 1.0)} from a 64-bit hash. */
    public static double unitDouble(long hash) {
        return ((hash >>> 11) * 0x1.0p-53);
    }

    /** Deterministic uniform integer in {@code [0, bound)} from a 64-bit hash. */
    public static int boundedInt(long hash, int bound) {
        return (int) Long.remainderUnsigned(hash, bound);
    }
}
