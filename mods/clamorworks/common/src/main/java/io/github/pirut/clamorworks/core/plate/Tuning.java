package io.github.pirut.clamorworks.core.plate;

import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * What the plates in a machine and the masts round it make of it: speed, power and noise are multipliers (1 = as built), {@code extra} is
 * the share of output that comes on top for nothing.
 */
public record Tuning(double speed, double power, double extra, double noise) {
    public static final Tuning NONE = new Tuning(1, 1, 0, 1);

    /** However many plates: never slower, thriftier or quieter than this, nor more generous. */
    public static final double LEAST_SPEED = 0.25, LEAST_POWER = 0.15, LEAST_NOISE = 0.10, MOST_EXTRA = 0.60;
    /** A mast's plates count for this much in the machines round it, the next mast's for half of that, and so on. */
    public static final double SHARE = 0.40, NEXT = 0.50;
    /** A mast reaches machines with any part this many blocks from its edge, straight or diagonal. */
    public static final int REACH = 6;

    /** Things an ember has already been through: nothing extra comes of a recipe with one of these, or a cell could be burnt for ever. */
    private static final Set<String> USED = Set.of("clamorworks:spent_cell", "clamorworks:glowing_cell", "clamorworks:bright_ember");

    /** Whether {@link #extra} counts for this recipe. */
    public static boolean stretches(Recipe r) {
        for (Ing i : r.in()) if (USED.contains(i.item())) return false;
        return true;
    }

    /** True if it changes anything. */
    public boolean any() {
        return !equals(NONE);
    }

    /**
     * @param own the plates in the machine itself
     * @param masts the plates of each mast in reach, in any order
     * @param finer research: plates are better by this much at what they are for; their price stays
     */
    public static Tuning of(List<Plate> own, List<List<Plate>> masts, double finer) {
        if (own.isEmpty() && masts.isEmpty()) return NONE;
        double[] sum = new double[4];
        add(sum, own, 1, finer);
        if (!masts.isEmpty()) {
            List<double[]> each = new ArrayList<>(masts.size());
            for (List<Plate> m : masts) {
                double[] s = new double[4];
                add(s, m, 1, finer);
                each.add(s);
            }
            // The strongest counts most, whichever was built first
            each.sort((a, b) -> Double.compare(weight(b), weight(a)));
            double share = SHARE;
            for (double[] s : each) {
                for (int i = 0; i < 4; i++) sum[i] += s[i] * share;
                share *= NEXT;
            }
        }
        return new Tuning(Math.max(LEAST_SPEED, 1 + sum[0]), Math.max(LEAST_POWER, 1 + sum[1]), Math.min(MOST_EXTRA, sum[2]), Math.max(LEAST_NOISE, 1 + sum[3]));
    }

    private static void add(double[] sum, List<Plate> plates, double share, double finer) {
        for (Plate p : plates) {
            double good = share * (1 + Math.max(0, finer));
            sum[0] += p.speed * (p.speed > 0 ? good : share);
            sum[1] += p.power * (p.power < 0 ? good : share);
            sum[2] += p.extra * good;
            sum[3] += p.noise * (p.noise < 0 ? good : share);
        }
    }

    private static double weight(double[] s) {
        return Math.abs(s[0]) + Math.abs(s[1]) + 4 * s[2] + Math.abs(s[3]);
    }
}
