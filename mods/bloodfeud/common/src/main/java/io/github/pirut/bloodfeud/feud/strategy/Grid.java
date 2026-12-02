package io.github.pirut.bloodfeud.feud.strategy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the packs near a point without looking at all of them: a hash grid with cells as wide as the search range,
 * so a query reads a handful of cells whatever the number of packs.
 */
public final class Grid {
    private final int cell;
    /** Per dimension, cell to packs. The cell key is exact, so two cells never share one. */
    private final Map<String, Map<Long, List<Strategist.PackView>>> cells = new HashMap<>();

    public Grid(int cell, List<Strategist.PackView> packs) {
        this.cell = Math.max(1, cell);
        for (Strategist.PackView p : packs) {
            cells.computeIfAbsent(p.dimension(), k -> new HashMap<>())
                    .computeIfAbsent(key(Math.floorDiv(p.x(), this.cell), Math.floorDiv(p.z(), this.cell)), k -> new ArrayList<>())
                    .add(p);
        }
    }

    private static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    /** Packs within {@code range} of {@code of} (not itself), in a stable order. */
    public List<Strategist.PackView> near(Strategist.PackView of, double range) {
        List<Strategist.PackView> out = new ArrayList<>();
        Map<Long, List<Strategist.PackView>> dim = cells.get(of.dimension());
        if (dim == null) return out;
        int cx = Math.floorDiv(of.x(), cell), cz = Math.floorDiv(of.z(), cell);
        int reach = (int) Math.ceil(range / cell);
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                List<Strategist.PackView> in = dim.get(key(cx + dx, cz + dz));
                if (in == null) continue;
                for (Strategist.PackView q : in) {
                    if (q != of && Math.hypot(q.x() - of.x(), q.z() - of.z()) <= range) out.add(q);
                }
            }
        }
        return out;
    }
}
