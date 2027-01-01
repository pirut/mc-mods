package io.github.pirut.clamorworks.core.gear;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What the echo plug-in makes of everything that walks about farther out than one sees: a handful of groups, each with the way to it, how far it is, and how many
 * they are. Blocks, seen from the wearer.
 */
public final class Ear {
    /** How far it hears, and how near it says nothing any more: those one sees. */
    public static final double REACH = 160, NEAR = 36;
    /** Groups told of at most, and the fewest that are a group. */
    public static final int MOST = 5, FEWEST = 3;
    /** The circle is cut into so many ways to look. */
    private static final int WAYS = 16;
    /** In one way, so much farther off is another group. */
    private static final double[] RINGS = {60, 100, REACH};

    public record Group(double x, double z, int size) {
        public double far() {
            return Math.sqrt(x * x + z * z);
        }
    }

    private final double[] x = new double[WAYS * RINGS.length], z = new double[x.length];
    private final int[] n = new int[x.length];

    public void clear() {
        Arrays.fill(x, 0);
        Arrays.fill(z, 0);
        Arrays.fill(n, 0);
    }

    /** So many at a place. */
    public void add(double dx, double dz, int size) {
        double far = Math.sqrt(dx * dx + dz * dz);
        if (size <= 0 || !(far >= NEAR && far <= REACH)) return;
        int way = Math.floorMod((int) Math.floor(Math.atan2(dx, dz) / (2 * Math.PI) * WAYS), WAYS), ring = far < RINGS[0] ? 0 : far < RINGS[1] ? 1 : 2;
        int i = ring * WAYS + way;
        x[i] += dx * size;
        z[i] += dz * size;
        n[i] += size;
    }

    /** The largest first. Two that stand close together are one, wherever the circle is cut. */
    public List<Group> groups() {
        List<Group> all = new ArrayList<>();
        for (int i = 0; i < n.length; i++) if (n[i] > 0) all.add(new Group(x[i] / n[i], z[i] / n[i], n[i]));
        for (boolean again = true; again; ) {
            again = false;
            for (int i = 0; i < all.size() && !again; i++) {
                for (int k = i + 1; k < all.size() && !again; k++) {
                    Group a = all.get(i), b = all.get(k);
                    if (Math.hypot(a.x - b.x, a.z - b.z) > 14 + 0.16 * Math.min(a.far(), b.far())) continue;
                    int sum = a.size + b.size;
                    all.set(i, new Group((a.x * a.size + b.x * b.size) / sum, (a.z * a.size + b.z * b.size) / sum, sum));
                    all.remove(k);
                    again = true;
                }
            }
        }
        all.removeIf(g -> g.size < FEWEST);
        all.sort((a, b) -> b.size - a.size);
        return all.size() > MOST ? new ArrayList<>(all.subList(0, MOST)) : all;
    }
}
