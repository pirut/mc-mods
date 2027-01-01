package io.github.pirut.clamorworks.core;

import java.util.Arrays;

/**
 * How loud it is, for each chunk of one level. Din goes in with {@link #add}, spreads to the four neighbours a bit at every
 * {@link #step}, and fades. Made for one step a second.
 *
 * <p>Every step a chunk loses {@link #FADE} of its Din, {@link #HUSH} on top, and what its blocks soak up. The flat loss is what
 * keeps the loud area bounded: Din dies out a few dozen chunks away at most, however long the works run.
 *
 * <p>In the Nether ({@link #DinField(boolean)}) there is an echo: Din fades slowly, goes much farther, and comes through the rock louder.
 */
public final class DinField {
    /** Share of the Din that fades each step. */
    public static final double FADE = 0.02;
    /** Din lost by each chunk each step, whatever it holds. */
    public static final double HUSH = 0.15;
    /** Share that goes to each of the four neighbours each step. */
    public static final double SPREAD = 0.18;
    /** Chunks with less than this keep it to themselves. */
    public static final double FAINT = 0.5;
    /** Through the rock sound goes much farther than through the air: how much of it, and at how many chunks that has fallen to half. */
    public static final double CARRY = 0.016, HALF = 5;
    /** The same in the Nether. As loud at the works themselves, near enough, but it lingers and travels. */
    public static final double ECHO_FADE = 0.005, ECHO_HUSH = 0.04, ECHO_SPREAD = 0.22, ECHO_CARRY = 0.03, ECHO_HALF = 9;
    /** No new chunks are reached beyond this many. */
    public static final int MAX_CHUNKS = 20_000;

    /** Gets one value of one chunk. */
    public interface Visitor {
        void visit(int cx, int cz, double value);
    }

    private final Map din = new Map();
    private final Map soak = new Map();
    private final Map next = new Map();
    private final double fade, hush, spread, carry, half;

    public DinField() {
        this(false);
    }

    /** @param nether for land that echoes */
    public DinField(boolean nether) {
        fade = nether ? ECHO_FADE : FADE;
        hush = nether ? ECHO_HUSH : HUSH;
        spread = nether ? ECHO_SPREAD : SPREAD;
        carry = nether ? ECHO_CARRY : CARRY;
        half = nether ? ECHO_HALF : HALF;
    }

    /** Makes noise in a chunk. */
    public void add(int cx, int cz, double amount) {
        if (amount > 0 && amount < Double.MAX_VALUE) din.add(cx, cz, amount);
    }

    public double at(int cx, int cz) {
        return din.get(cx, cz);
    }

    /**
     * What is heard at a chunk of all the noise in the land, near and far, through the ground. This is how nests that no noise reaches over
     * land know of large works all the same. What is soaked up at the works doesn't come through either.
     */
    public double rumble(int cx, int cz) {
        double sum = 0;
        for (int i = 0; i < din.cap; i++) {
            if (!din.used[i]) continue;
            double dx = din.xs[i] - cx, dz = din.zs[i] - cz;
            sum += din.values[i] / (1 + (dx * dx + dz * dz) / (half * half));
        }
        return sum * carry;
    }

    /** Replaces the Din of a chunk (load, sync). */
    public void set(int cx, int cz, double value) {
        din.put(cx, cz, Math.max(0, value));
    }

    /** Takes up to {@code max} Din out of a chunk and returns it: this is how a geode listens. */
    public double absorb(int cx, int cz, double max) {
        double had = din.get(cx, cz), took = Math.max(0, Math.min(had, max));
        if (took > 0) din.put(cx, cz, had - took);
        return took;
    }

    /** Sets how much the blocks of a chunk soak up each step (wool, leaves, snow, felt panels). Stays until it is set again. */
    public void soak(int cx, int cz, double perStep) {
        soak.put(cx, cz, Math.max(0, perStep));
    }

    public double soakAt(int cx, int cz) {
        return soak.get(cx, cz);
    }

    /** Fades and spreads everything once. */
    public void step() {
        next.clear();
        for (int i = 0; i < din.cap; i++) {
            if (!din.used[i]) continue;
            int x = din.xs[i], z = din.zs[i];
            double v = din.values[i];
            v -= v * fade + hush + (soak.size == 0 ? 0 : soak.get(x, z));
            if (v <= 0) continue;
            if (v > FAINT) {
                double share = v * spread;
                v -= flow(x + 1, z, share) + flow(x - 1, z, share) + flow(x, z + 1, share) + flow(x, z - 1, share);
            }
            next.add(x, z, v);
        }
        din.swap(next);
    }

    private double flow(int x, int z, double share) {
        if (next.size + din.size >= MAX_CHUNKS && !din.has(x, z) && !next.has(x, z)) return 0;
        next.add(x, z, share);
        return share;
    }

    /** How many chunks hold any Din. */
    public int size() {
        int n = 0;
        for (int i = 0; i < din.cap; i++) if (din.used[i] && din.values[i] > 0) n++;
        return n;
    }

    public double total() {
        double sum = 0;
        for (int i = 0; i < din.cap; i++) if (din.used[i]) sum += din.values[i];
        return sum;
    }

    public void clear() {
        din.clear();
    }

    /** Every chunk that holds Din (save, sync). */
    public void forEach(Visitor v) {
        din.each(v);
    }

    /** Every chunk that soaks. */
    public void forEachSoak(Visitor v) {
        soak.each(v);
    }

    /** Chunk to number, without boxing. Entries that fall to 0 go away when the field is next stepped. */
    private static final class Map {
        int cap = 64, size;
        boolean[] used = new boolean[cap];
        int[] xs = new int[cap], zs = new int[cap];
        double[] values = new double[cap];

        int find(int x, int z) {
            int h = x * 0x9E3779B1 ^ z * 0x85EBCA6B;
            h ^= h >>> 15;
            h *= 0x2C1B3C6D;
            h ^= h >>> 13;
            int i = h & cap - 1;
            while (used[i] && (xs[i] != x || zs[i] != z)) i = i + 1 & cap - 1;
            return i;
        }

        boolean has(int x, int z) {
            return used[find(x, z)];
        }

        double get(int x, int z) {
            int i = find(x, z);
            return used[i] ? values[i] : 0;
        }

        void add(int x, int z, double v) {
            int i = find(x, z);
            if (used[i]) values[i] += v;
            else create(i, x, z, v);
        }

        void put(int x, int z, double v) {
            int i = find(x, z);
            if (used[i]) values[i] = v;
            else if (v > 0) create(i, x, z, v);
        }

        void create(int i, int x, int z, double v) {
            used[i] = true;
            xs[i] = x;
            zs[i] = z;
            values[i] = v;
            if (++size * 2 > cap) grow();
        }

        void grow() {
            boolean[] u = used;
            int[] ox = xs, oz = zs;
            double[] ov = values;
            int old = cap;
            cap *= 2;
            used = new boolean[cap];
            xs = new int[cap];
            zs = new int[cap];
            values = new double[cap];
            for (int i = 0; i < old; i++) {
                if (!u[i]) continue;
                int k = find(ox[i], oz[i]);
                used[k] = true;
                xs[k] = ox[i];
                zs[k] = oz[i];
                values[k] = ov[i];
            }
        }

        void clear() {
            if (size > 0) Arrays.fill(used, false);
            size = 0;
        }

        void swap(Map o) {
            int c = cap, n = size;
            boolean[] u = used;
            int[] x = xs, z = zs;
            double[] v = values;
            cap = o.cap;
            size = o.size;
            used = o.used;
            xs = o.xs;
            zs = o.zs;
            values = o.values;
            o.cap = c;
            o.size = n;
            o.used = u;
            o.xs = x;
            o.zs = z;
            o.values = v;
        }

        void each(Visitor f) {
            for (int i = 0; i < cap; i++) if (used[i] && values[i] > 0) f.visit(xs[i], zs[i], values[i]);
        }
    }
}
