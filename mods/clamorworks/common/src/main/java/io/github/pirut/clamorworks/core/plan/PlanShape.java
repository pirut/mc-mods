package io.github.pirut.clamorworks.core.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A copied piece of a factory: a box, and a block state (as the game writes it, "minecraft:oak_stairs[facing=east,half=bottom]") in some
 * of its cells, with the settings some of them have. Never changes; its name and picture belong to the item.
 */
public final class PlanShape {
    public static final int MAX_SIDE = 128, MAX_CELLS = 40_000, MAX_SETTINGS = 4_000;

    public final int sx, sy, sz;
    /** Each state once. */
    public final List<String> palette;
    private final int[] at, what;
    private final Map<Integer, String> settings;

    private PlanShape(int sx, int sy, int sz, List<String> palette, int[] at, int[] what, Map<Integer, String> settings) {
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        this.palette = Collections.unmodifiableList(palette);
        this.at = at;
        this.what = what;
        this.settings = settings;
    }

    public int size() {
        return at.length;
    }

    public int x(int i) {
        return at[i] % sx;
    }

    public int y(int i) {
        return at[i] / (sx * sz);
    }

    public int z(int i) {
        return at[i] / sx % sz;
    }

    /** Index into {@link #palette}. */
    public int state(int i) {
        return what[i];
    }

    /** Settings of a cell as text; null if it has none. */
    public String settings(int i) {
        return settings.get(i);
    }

    /** How many cells have each state. */
    public int[] counts() {
        int[] n = new int[palette.size()];
        for (int w : what) n[w]++;
        return n;
    }

    int cell(int i) {
        return at[i];
    }

    Map<Integer, String> settings() {
        return settings;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PlanShape p && p.sx == sx && p.sy == sy && p.sz == sz && p.palette.equals(palette)
                && java.util.Arrays.equals(p.at, at) && java.util.Arrays.equals(p.what, what) && p.settings.equals(settings);
    }

    @Override
    public int hashCode() {
        return java.util.Arrays.hashCode(at) * 31 + java.util.Arrays.hashCode(what) + palette.hashCode();
    }

    /** Collects cells in any order; the finished plan has them from the bottom up, row by row. */
    public static final class Maker {
        private final Map<String, Integer> index = new LinkedHashMap<>();
        private final TreeMap<Long, Integer> cells = new TreeMap<>();
        private final Map<Long, String> settings = new LinkedHashMap<>();

        /** Coordinates are any; only how they lie to each other counts. */
        public void put(int x, int y, int z, String state, String setting) {
            long k = key(x, y, z);
            cells.put(k, index.computeIfAbsent(state, s -> index.size()));
            if (setting != null && !setting.isEmpty()) settings.put(k, setting);
            else settings.remove(k);
        }

        public int size() {
            return cells.size();
        }

        private static long key(int x, int y, int z) {
            return (long) (y + 0x80000) << 42 | (long) (z + 0x100000) << 21 | x + 0x100000;
        }

        private static int x(long k) {
            return (int) (k & 0x1FFFFF) - 0x100000;
        }

        private static int y(long k) {
            return (int) (k >> 42) - 0x80000;
        }

        private static int z(long k) {
            return (int) (k >> 21 & 0x1FFFFF) - 0x100000;
        }

        /** Cut down to the cells in use. Null if there are none, or it is too big. */
        public PlanShape make() {
            if (cells.isEmpty() || cells.size() > MAX_CELLS) return null;
            int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
            for (long k : cells.keySet()) {
                x0 = Math.min(x0, x(k));
                x1 = Math.max(x1, x(k));
                y0 = Math.min(y0, y(k));
                y1 = Math.max(y1, y(k));
                z0 = Math.min(z0, z(k));
                z1 = Math.max(z1, z(k));
            }
            int sx = x1 - x0 + 1, sy = y1 - y0 + 1, sz = z1 - z0 + 1;
            if (sx > MAX_SIDE || sy > MAX_SIDE || sz > MAX_SIDE) return null;
            // States in the order they come up, so that the same build always gives the same plan
            List<String> names = new ArrayList<>(index.keySet()), palette = new ArrayList<>();
            int[] place = new int[names.size()];
            java.util.Arrays.fill(place, -1);
            int[] at = new int[cells.size()], what = new int[cells.size()];
            Map<Integer, String> set = new LinkedHashMap<>();
            int i = 0;
            for (Map.Entry<Long, Integer> e : cells.entrySet()) {
                long k = e.getKey();
                int w = e.getValue();
                if (place[w] < 0) {
                    place[w] = palette.size();
                    palette.add(names.get(w));
                }
                at[i] = ((y(k) - y0) * sz + z(k) - z0) * sx + x(k) - x0;
                what[i] = place[w];
                String s = settings.get(k);
                if (s != null && set.size() < MAX_SETTINGS) set.put(i, s);
                i++;
            }
            return new PlanShape(sx, sy, sz, palette, at, what, set);
        }
    }

    /** From parts that were read from somewhere; null if they don't make sense. */
    static PlanShape of(int sx, int sy, int sz, List<String> palette, int[] at, int[] what, Map<Integer, String> settings) {
        if (sx < 1 || sy < 1 || sz < 1 || sx > MAX_SIDE || sy > MAX_SIDE || sz > MAX_SIDE || at.length == 0 || at.length > MAX_CELLS) return null;
        int last = -1;
        for (int i = 0; i < at.length; i++) {
            if (at[i] <= last || at[i] >= sx * sy * sz || what[i] < 0 || what[i] >= palette.size()) return null;
            last = at[i];
        }
        return new PlanShape(sx, sy, sz, palette, at, what, settings);
    }
}
