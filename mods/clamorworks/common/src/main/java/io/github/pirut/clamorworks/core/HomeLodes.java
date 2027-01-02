package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Where the four lodes lie that every world has near its start: one each of iron, coal, stone and copper, within {@link #FAR} blocks, on dry
 * and level land if there is any. Worked out from the seed and the height of the land as the world's noise has it, not from finished land, so
 * every chunk comes to the same answer whichever is made first. What is done to the land after that (a ravine that runs through the place, a
 * cave that breaks open, a lake) can't be known beforehand, and {@link #lay} makes up for it.
 */
public final class HomeLodes {
    public static final int IRON = 0, COPPER = 1, COAL = 2, STONE = 3, KINDS = 4;
    /** Blocks from the start to the middle of a lode. */
    public static final int NEAR = 44, FAR = 165;
    /** The widest a lode gets, from its middle. */
    public static final int WIDE = 9;
    /** Middles of two lodes: this far from each other, and at the very least, where there is hardly any land. */
    private static final int APART = 46, CROWDED = 24;
    private static final int GRID = 20;
    /** The first is looked for first, and so has the nearest good place. */
    private static final int[] ORDER = {IRON, STONE, COAL, COPPER};

    /** The land as it will be, before plants and caves. */
    public interface Land {
        /** The lowest free block over solid ground; water doesn't count as ground. */
        int height(int x, int z);

        /** Ground lower than this is under water. */
        int sea();

        /** Whether a village or the like will probably stand there. */
        default boolean built(int x, int z) {
            return false;
        }
    }

    /** The topmost block of something in a column; {@link #NONE} if there is none of it. */
    public interface Column {
        int top(int x, int z);
    }

    /**
     * Land of tall worlds, such as the real Earth's: there dry land may lie below the sea and a lake high above it, so a column is under water where
     * it has some, whatever its height.
     */
    public static Land tall(Column ground, Column water) {
        return new Land() {
            @Override
            public int height(int x, int z) {
                int g = ground.top(x, z), w = water.top(x, z);
                if (g == NONE) throw new IllegalStateException("No land yet");
                return w > g ? ABYSS - 1 - Math.min(w - g, 500) : g + 1;
            }

            @Override
            public int sea() {
                return ABYSS;
            }
        };
    }

    /** Lower than any world goes. */
    private static final int ABYSS = -30_000;
    /** What looks like ground so much higher than the ground planned is the roof of a house. */
    private static final int ROOF = 6;

    /** {@link #lay} for such land. {@code planned} and {@code water}: what the world has made there; {@link #NONE} if that isn't known, or if it is dry. */
    public static int layTall(Spot s, int planned, int water, int found) {
        if (planned == NONE) return found;
        return lay(s, planned, found != NONE && found > planned + ROOF ? NONE : found, water == NONE ? ABYSS : water + 1);
    }

    /**
     * @param kind {@link #IRON}, ...
     * @param dry  false: there was no land at all, it lies on the bed of the sea
     */
    public record Spot(int kind, int x, int z, int radius, boolean dry) {}

    /** All four, by kind. */
    public static List<Spot> plan(long seed, int startX, int startZ, Land land) {
        SplittableRandom r = new SplittableRandom(seed * 0x9E3779B97F4A7C15L ^ 0x10de5L);
        List<double[]> places = new ArrayList<>();
        for (int gz = -FAR; gz <= FAR; gz += GRID) {
            for (int gx = -FAR; gx <= FAR; gx += GRID) {
                int x = gx + r.nextInt(GRID) - GRID / 2, z = gz + r.nextInt(GRID) - GRID / 2;
                double d = Math.hypot(x, z), luck = r.nextDouble();
                // Near ones first, but not always the same way round
                if (d >= NEAR && d <= FAR) places.add(new double[] {d + luck * 50, startX + x, startZ + z});
            }
        }
        places.sort(Comparator.comparingDouble(p -> p[0]));
        Map<double[], Double> known = new HashMap<>();
        Spot[] out = new Spot[KINDS];
        for (int kind : ORDER) {
            double[] best = null;
            double bestFault = Double.MAX_VALUE;
            for (int apart : new int[] {APART, CROWDED}) {
                for (double[] p : places) {
                    if (!free(out, p, apart)) continue;
                    double fault = known.computeIfAbsent(p, k -> fault(land, (int) k[1], (int) k[2]));
                    if (fault < bestFault) {
                        best = p;
                        bestFault = fault;
                    }
                    if (fault == 0) break;
                }
                // Better close together than in the water
                if (bestFault < WET) break;
            }
            if (best != null) out[kind] = new Spot(kind, (int) best[1], (int) best[2], kind == IRON ? WIDE : WIDE - 1, bestFault < WET);
        }
        List<Spot> all = new ArrayList<>(Arrays.asList(out));
        all.removeIf(s -> s == null);
        return List.copyOf(all);
    }

    private static boolean free(Spot[] taken, double[] p, int apart) {
        for (Spot s : taken) if (s != null && Math.hypot(s.x - p[1], s.z - p[2]) < apart) return false;
        return true;
    }

    /** From here on a place is under water in its middle. */
    private static final double WET = 1000;

    /** What is wrong with a place: 0 for dry and level. */
    private static double fault(Land land, int x, int z) {
        int middle = land.height(x, z), sea = land.sea();
        if (middle < sea) return WET + (sea - middle) * 5;
        int wet = 0, low = middle, high = middle;
        for (int i = 0; i < 6; i++) {
            double a = i * Math.PI / 3;
            int h = land.height(x + (int) Math.round(Math.cos(a) * (WIDE - 2)), z + (int) Math.round(Math.sin(a) * (WIDE - 2)));
            if (h < sea) {
                wet++;
                continue;
            }
            low = Math.min(low, h);
            high = Math.max(high, h);
        }
        return wet * 30 + Math.max(0, high - low - 6) * 4 + (land.built(x, z) ? BUILT : 0);
    }

    /** Next to a village is worse than a steep slope, and better than a wet foot. */
    private static final double BUILT = 25;

    /** No ground at all, for {@link #lay}. */
    public static final int NONE = Integer.MIN_VALUE;
    /** Ground that lies this many blocks lower than planned has been cut open. */
    private static final int SUNK = 4;

    /**
     * The height of a lode's block in one column. Where the land is as it was planned this is its topmost block. Where it has been opened since,
     * the lode closes the hole at the height the land had, and on land it never lies below the water.
     *
     * @param planned the topmost ground block as {@link Land} has it
     * @param found   the topmost one that is there now; {@link #NONE} for water, lava or a hole
     */
    public static int lay(Spot s, int planned, int found, int sea) {
        if (found != NONE && found >= planned - SUNK) return found;
        return s.dry ? Math.max(planned, sea - 1) : planned;
    }

    /**
     * How rich a lode is at a column, 0 to {@link #RICHEST}, or -1 where there is none: most in the middle, a ragged rim, no two alike. The same
     * for every chunk that asks.
     */
    public static int rich(long seed, Spot s, int x, int z) {
        int dx = x - s.x, dz = z - s.z;
        if (Math.abs(dx) > s.radius || Math.abs(dz) > s.radius) return -1;
        SplittableRandom shape = new SplittableRandom(seed ^ s.kind * 0x632BE59BD9B4E019L);
        double a = shape.nextDouble() * 2 * Math.PI, b = shape.nextDouble() * 2 * Math.PI, angle = Math.atan2(dz, dx);
        double rim = s.radius * (0.86 + 0.09 * Math.sin(2 * angle + a) + 0.05 * Math.sin(5 * angle + b)), d = Math.hypot(dx, dz) / rim;
        SplittableRandom here = new SplittableRandom(seed ^ x * 0xD1B54A32D192ED03L ^ z * 0x9E3779B97F4A7C15L);
        if (d > 1 || d > 0.82 && here.nextInt(3) == 0) return -1;
        return Math.max(0, Math.min(RICHEST, (int) Math.round(4 * (1.05 - 0.85 * d) + here.nextDouble() * 1.6 - 0.8)));
    }

    private static final int RICHEST = 7;

    private HomeLodes() {}
}
