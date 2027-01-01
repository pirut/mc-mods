package io.github.pirut.clamorworks.core.swarm;

import io.github.pirut.clamorworks.core.Waking.Wave;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Splits an attack into columns that come from different sides, one after the other. */
public final class Columns {
    /**
     * One column.
     *
     * @param wave who is in it
     * @param angle where it comes from, seen from the works: radians as in atan2(z, x), -pi to pi
     * @param arrives ticks after the first column gets there
     */
    public record Column(Wave wave, double angle, int arrives) {
        /** Where it should start, {@code distance} blocks from the works. */
        public double x(double worksX, double distance) {
            return worksX + Math.cos(angle) * distance;
        }

        public double z(double worksZ, double distance) {
            return worksZ + Math.sin(angle) * distance;
        }

        /**
         * When it has to set off, counted from when the first column does, if the first has {@code firstWay} blocks to walk and this one
         * {@code way}. Below 0: it would have to leave sooner than the first.
         */
        public int departs(double way, double firstWay, double blocksPerTick) {
            return (int) Math.round(arrives + (firstWay - way) / blocksPerTick);
        }
    }

    /** How many columns an attack of this size makes: 1 when small, up to 6. */
    public static int count(int size) {
        return size < 30 ? 1 : size < 60 ? 2 : size < 120 ? 3 : size < 200 ? 4 : size < 300 ? 5 : 6;
    }

    /**
     * Splits a wave. The first column is the largest and comes straight from the nests, the others fan out to its left and right, the last
     * ones from behind the works. Nobody is lost. The same numbers always give the same columns.
     *
     * @param home the side the nests are on, as an angle (see {@link Column#angle})
     */
    public static List<Column> split(Wave wave, double home, long seed) {
        return split(wave, home, count(wave.size()), seed);
    }

    /** The same with a given number of columns, for instance when only some sides can be reached. */
    public static List<Column> split(Wave wave, double home, int columns, long seed) {
        int n = Math.max(1, Math.min(columns, Math.max(1, wave.size())));
        SplittableRandom r = new SplittableRandom(seed);
        double[] share = new double[n];
        double all = 0;
        for (int i = 0; i < n; i++) all += share[i] = i == 0 ? 1.5 : 0.8 + 0.4 * r.nextDouble();
        for (int i = 0; i < n; i++) share[i] /= all;
        int[] chippers = deal(wave.chippers(), share, 0), rams = deal(wave.rams(), share, 1);
        int[] lobbers = deal(wave.lobbers(), share, 2), monoliths = deal(wave.monoliths(), share, 0);

        List<Column> out = new ArrayList<>(n);
        // Side by side, the columns cover more of the compass the more there are; the sixth comes from straight behind.
        double wide = Math.PI * 2 / Math.max(n, 3), turn = r.nextBoolean() ? 1 : -1;
        int arrives = 0;
        for (int i = 0; i < n; i++) {
            Wave w = new Wave(chippers[i], rams[i], lobbers[i], monoliths[i], wave.grade());
            if (i > 0) arrives += 140 + r.nextInt(160);
            if (w.size() == 0) continue;
            double a = home + turn * wide * ((i + 1) / 2) * (i % 2 == 1 ? 1 : -1) + (r.nextDouble() - 0.5) * 0.35;
            out.add(new Column(w, Math.atan2(Math.sin(a), Math.cos(a)), out.isEmpty() ? 0 : arrives));
        }
        return out;
    }

    /**
     * A column with a place to start from.
     *
     * @param field number of the nest field it is taken from
     * @param x where it gathers: the middle of that field or, if the field lies on another side than the column should come from, open land on that side
     * @param delay ticks to wait before it sets off; 0 for the first to go
     */
    public record Start(Wave wave, double x, double z, int field, int delay) {}

    /**
     * Plans an attack on the works at (x, z) from the nest fields around it. Large attacks come from several sides: a field that lies on the right
     * side sends its own column, and for sides without a field one from elsewhere goes round first.
     *
     * @param fieldX middles of the fields
     * @param free how many Skarn each field can spare; the attack is never larger than all of them together
     * @param blocksPerTick how fast a column walks, to make them arrive one after the other
     */
    public static List<Start> plan(double x, double z, double[] fieldX, double[] fieldZ, int[] free, Wave wave, double blocksPerTick, long seed) {
        int all = 0, home = -1;
        int[] left = new int[free.length];
        double best = 0;
        for (int i = 0; i < free.length; i++) {
            left[i] = Math.max(0, free[i]);
            all = (int) Math.min(Integer.MAX_VALUE, (long) all + left[i]);
            // Strong and near.
            double score = left[i] / (100 + Math.hypot(fieldX[i] - x, fieldZ[i] - z));
            if (score > best) {
                best = score;
                home = i;
            }
        }
        List<Start> out = new ArrayList<>();
        if (home < 0) return out;
        List<Column> columns = split(wave.capped(all), Math.atan2(fieldZ[home] - z, fieldX[home] - x), seed);
        double firstWay = 0;
        int soonest = Integer.MAX_VALUE;
        for (Column c : columns) {
            int n = c.wave().size(), pick = -1;
            double liked = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < left.length; i++) {
                if (left[i] <= 0) continue;
                // On the right side first, then whoever has enough to send.
                double like = Math.cos(Math.atan2(fieldZ[i] - z, fieldX[i] - x) - c.angle()) + Math.min(1, left[i] / (double) n);
                if (like > liked) {
                    liked = like;
                    pick = i;
                }
            }
            if (pick < 0) pick = home;
            left[pick] -= n;
            double dx = fieldX[pick] - x, dz = fieldZ[pick] - z, way = Math.hypot(dx, dz), sx = fieldX[pick], sz = fieldZ[pick];
            if (way > 1 && Math.cos(Math.atan2(dz, dx) - c.angle()) < 0.6) {
                way = Math.max(Math.min(way, 48), way * 0.8);
                sx = c.x(x, way);
                sz = c.z(z, way);
            }
            if (out.isEmpty()) firstWay = way;
            int delay = c.departs(way, firstWay, Math.max(0.01, blocksPerTick));
            soonest = Math.min(soonest, delay);
            out.add(new Start(c.wave(), sx, sz, pick, delay));
        }
        for (int i = 0; i < out.size(); i++) {
            Start s = out.get(i);
            out.set(i, new Start(s.wave, s.x, s.z, s.field, s.delay - soonest));
        }
        return out;
    }

    /** Deals n out by share, to the last one: largest remainder first, starting at {@code first} when they are equal. */
    private static int[] deal(int n, double[] share, int first) {
        int[] out = new int[share.length];
        double[] rest = new double[share.length];
        int left = n;
        for (int i = 0; i < out.length; i++) {
            out[i] = (int) Math.floor(n * share[i]);
            rest[i] = n * share[i] - out[i];
            left -= out[i];
        }
        for (; left > 0; left--) {
            int best = -1;
            for (int k = 0; k < out.length; k++) {
                int i = (k + first) % out.length;
                if (best < 0 || rest[i] > rest[best] + 1e-9) best = i;
            }
            out[best]++;
            rest[best] = -1;
        }
        return out;
    }

    private Columns() {}
}
