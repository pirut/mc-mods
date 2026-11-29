package io.github.pirut.chunks3;

import java.util.function.IntSupplier;
import javax.annotation.Nullable;
import net.minecraft.util.RandomSource;

/**
 * Natural spawning by vertical band, for dimensions that set {@link CubicDimension#spawnBands}: which player a spawn
 * attempt samples round, and the heights it may pick. Pure, for testing; the server's {@code spawnCandidate} feeds it.
 */
final class SpawnBands {
    private SpawnBands() {}

    /** The band holding a height: 0 below the first boundary, {@code bounds.length} at or above the last. */
    static int band(int[] bounds, int y) {
        int band = 0;
        while (band < bounds.length && y >= bounds[band]) band++;
        return band;
    }

    static int min(int[] bounds, int band) { return band == 0 ? Integer.MIN_VALUE : bounds[band - 1]; }

    static int max(int[] bounds, int band) { return band == bounds.length ? Integer.MAX_VALUE : bounds[band] - 1; }

    /**
     * The player (an index into the position arrays) a spawn attempt at column {@code x, z} samples round, or -1 when
     * there is none. Among the players within {@code reach} blocks across (all of them when none is), one band they
     * stand in is picked at random, so players stacked at one X and Z each get attempts in their own band; then the
     * player of that band nearest, in 3D, a random height of the band near them.
     */
    static int pick(int[] bounds, double[] px, double[] py, double[] pz, int x, int z, double reach, int spread, RandomSource random) {
        int n = px.length;
        if (n == 0) return -1;
        boolean[] near = new boolean[n];
        boolean any = false;
        for (int i = 0; i < n; i++) {
            double dx = px[i] - x, dz = pz[i] - z;
            near[i] = dx * dx + dz * dz <= reach * reach;
            any |= near[i];
        }
        if (!any) java.util.Arrays.fill(near, true);
        // The bands the players stand in, each once, in a fixed order.
        int[] bands = new int[n];
        int count = 0;
        for (int i = 0; i < n; i++) {
            if (!near[i]) continue;
            int band = band(bounds, (int) Math.floor(py[i]));
            boolean seen = false;
            for (int j = 0; j < count && !seen; j++) seen = bands[j] == band;
            if (!seen) bands[count++] = band;
        }
        java.util.Arrays.sort(bands, 0, count);
        int band = bands[count == 1 ? 0 : random.nextInt(count)];
        // A random height of that band, within reach of its players, to measure them from.
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (!near[i] || band(bounds, (int) Math.floor(py[i])) != band) continue;
            low = Math.min(low, py[i]);
            high = Math.max(high, py[i]);
        }
        low = Math.max(min(bounds, band), low - spread);
        high = Math.min(max(bounds, band), high + spread);
        double y = low + random.nextDouble() * (high - low);
        int best = -1;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (!near[i] || band(bounds, (int) Math.floor(py[i])) != band) continue;
            double dx = px[i] - x, dy = py[i] - y, dz = pz[i] - z, distance = dx * dx + dy * dy + dz * dz;
            if (distance < bestDistance) { bestDistance = distance; best = i; }
        }
        return best;
    }

    /**
     * The heights {@code [low, high]} a spawn attempt may pick round a player at {@code playerY}: within {@code spread}
     * of them and inside their band, and, where the policy has skylight at their height, no higher than just above the
     * column's sky top (as vanilla picks below the surface). Null when there are none. {@code skyTop} is asked only in a
     * band with skylight.
     */
    @Nullable static int[] window(int[] bounds, int playerY, int spread, SkylightPolicy policy, IntSupplier skyTop) {
        int band = band(bounds, playerY);
        int low = (int) Math.max((long) min(bounds, band), (long) playerY - spread);
        int high = (int) Math.min((long) max(bounds, band), (long) playerY + spread);
        if (policy.hasSkylight(playerY)) high = Math.min(high, skyTop.getAsInt() + 1);
        return high < low ? null : new int[]{low, high};
    }
}
