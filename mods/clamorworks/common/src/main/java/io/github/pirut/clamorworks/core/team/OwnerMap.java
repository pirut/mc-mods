package io.github.pirut.clamorworks.core.team;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntPredicate;

/**
 * Who put what where in one dimension: a player's number ({@link TeamBook}) for a place. Kept by chunks, each a short sorted list, so a place is found in
 * some tens of nanoseconds and a thing takes eight bytes.
 */
public final class OwnerMap {
    private static final class Plot {
        /** Places in the chunk, going up, and whose they are. */
        int[] at = new int[4], who = new int[4];
        int n;
        /** Who has most here; -1 until it is counted again. */
        int most = -1;
    }

    private final Map<Long, Plot> plots = new HashMap<>();
    /** The chunk asked for last: machines stand side by side. */
    private long lastKey = Long.MIN_VALUE;
    private Plot last;
    private int size;

    private static long key(int chunkX, int chunkZ) {
        return (long) chunkX << 32 | chunkZ & 0xFFFFFFFFL;
    }

    /** x and z in the chunk, and the height above those: any that the game can have. */
    private static int place(int x, int y, int z) {
        return y << 8 | (z & 15) << 4 | x & 15;
    }

    private Plot plot(int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        if (key != lastKey) {
            last = plots.get(key);
            lastKey = key;
        }
        return last;
    }

    /** 0 if nobody is known. */
    public int get(int x, int y, int z) {
        Plot p = plot(x >> 4, z >> 4);
        if (p == null) return 0;
        int i = Arrays.binarySearch(p.at, 0, p.n, place(x, y, z));
        return i < 0 ? 0 : p.who[i];
    }

    /** With 0 it is nobody's any more. True if that is something new. */
    public boolean put(int x, int y, int z, int who) {
        Plot p = plot(x >> 4, z >> 4);
        int place = place(x, y, z), i = p == null ? -1 : Arrays.binarySearch(p.at, 0, p.n, place);
        if (i >= 0) {
            if (p.who[i] == who) return false;
            p.most = -1;
            if (who == 0) cut(x >> 4, z >> 4, p, i);
            else p.who[i] = who;
            return true;
        }
        if (who == 0) return false;
        if (p == null) {
            plots.put(key(x >> 4, z >> 4), last = p = new Plot());
            i = -1;
        }
        i = -i - 1;
        if (p.n == p.at.length) {
            p.at = Arrays.copyOf(p.at, p.n * 2);
            p.who = Arrays.copyOf(p.who, p.n * 2);
        }
        System.arraycopy(p.at, i, p.at, i + 1, p.n - i);
        System.arraycopy(p.who, i, p.who, i + 1, p.n - i);
        p.at[i] = place;
        p.who[i] = who;
        p.n++;
        p.most = -1;
        size++;
        return true;
    }

    private void cut(int chunkX, int chunkZ, Plot p, int i) {
        p.n--;
        System.arraycopy(p.at, i + 1, p.at, i, p.n - i);
        System.arraycopy(p.who, i + 1, p.who, i, p.n - i);
        size--;
        if (p.n > 0) return;
        plots.remove(key(chunkX, chunkZ));
        lastKey = Long.MIN_VALUE;
        last = null;
    }

    /** Who has put most into a chunk; 0 if nobody has put anything there. */
    public int most(int chunkX, int chunkZ) {
        Plot p = plot(chunkX, chunkZ);
        if (p == null) return 0;
        if (p.most < 0) {
            Map<Integer, Integer> counts = new HashMap<>();
            int best = 0;
            for (int i = 0; i < p.n; i++) {
                int c = counts.merge(p.who[i], 1, Integer::sum);
                if (c > best) {
                    best = c;
                    p.most = p.who[i];
                }
            }
        }
        return p.most;
    }

    /** The same, looking further out chunk by chunk while there is nothing, up to this many. */
    public int near(int chunkX, int chunkZ, int reach) {
        for (int ring = 0; ring <= reach; ring++) {
            for (int dz = -ring; dz <= ring; dz++) {
                for (int dx = -ring; dx <= ring; dx += Math.abs(dz) == ring ? 1 : Math.max(1, 2 * ring)) {
                    int who = most(chunkX + dx, chunkZ + dz);
                    if (who != 0) return who;
                }
            }
        }
        return 0;
    }

    public int size() {
        return size;
    }

    /** All chunks with anything in them, x in the upper half. */
    public long[] chunks() {
        return plots.keySet().stream().mapToLong(Long::longValue).toArray();
    }

    /** Forgets what is no longer there. @param gone told the height and, as {@code x | z << 4}, the place in the chunk, as one number: see {@link #y} */
    public boolean tidy(int chunkX, int chunkZ, IntPredicate gone) {
        Plot p = plot(chunkX, chunkZ);
        if (p == null) return false;
        int n = 0;
        for (int i = 0; i < p.n; i++) {
            if (gone.test(p.at[i])) continue;
            p.at[n] = p.at[i];
            p.who[n++] = p.who[i];
        }
        if (n == p.n) return false;
        size -= p.n - n;
        p.n = n;
        p.most = -1;
        if (n == 0) {
            plots.remove(key(chunkX, chunkZ));
            lastKey = Long.MIN_VALUE;
            last = null;
        }
        return true;
    }

    public static int x(int place) {
        return place & 15;
    }

    public static int z(int place) {
        return place >> 4 & 15;
    }

    public static int y(int place) {
        return place >> 8;
    }

    // ------------------------------------------------------------------ saving

    /** Chunk by chunk: how many things, then for each its place and whose it is. Goes with {@link #chunks} called right before. */
    public int[] save(long[] chunks) {
        int n = 0;
        for (long c : chunks) n += 1 + 2 * plots.get(c).n;
        int[] out = new int[n];
        int at = 0;
        for (long c : chunks) {
            Plot p = plots.get(c);
            out[at++] = p.n;
            for (int i = 0; i < p.n; i++) {
                out[at++] = p.at[i];
                out[at++] = p.who[i];
            }
        }
        return out;
    }

    public void load(long[] chunks, int[] what) {
        plots.clear();
        lastKey = Long.MIN_VALUE;
        last = null;
        size = 0;
        int at = 0;
        for (long c : chunks) {
            if (at >= what.length) return;
            int n = what[at++];
            for (int i = 0; i < n && at + 1 < what.length; i++, at += 2) {
                int place = what[at];
                put(((int) (c >> 32) << 4) + x(place), y(place), ((int) c << 4) + z(place), what[at + 1]);
            }
        }
    }
}
