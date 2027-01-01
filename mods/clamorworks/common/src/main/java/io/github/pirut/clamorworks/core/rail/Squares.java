package io.github.pirut.clamorworks.core.rail;

import java.util.HashSet;
import java.util.Set;

/** The chunks trains keep loaded in one world, counted as they are: each place they ask for takes those around it along. */
public final class Squares {
    /** Chunks each way round the one that is asked for: with two, creatures move in the middle one. */
    public static final int ROUND = 2;

    private final Set<Long> land = new HashSet<>();

    public void clear() {
        land.clear();
    }

    public int size() {
        return land.size();
    }

    /**
     * Takes the square around a chunk.
     *
     * @param most how many chunks there may be in all, these included
     * @param must take it even if that makes too many
     * @return false if there was no room for it: then nothing is taken
     */
    public boolean take(int x, int z, int most, boolean must) {
        int more = 0;
        for (int i = -ROUND; i <= ROUND; i++) for (int k = -ROUND; k <= ROUND; k++) if (!land.contains(key(x + i, z + k))) more++;
        if (!must && more > 0 && land.size() + more > most) return false;
        for (int i = -ROUND; i <= ROUND; i++) for (int k = -ROUND; k <= ROUND; k++) land.add(key(x + i, z + k));
        return true;
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
