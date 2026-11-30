package io.github.pirut.chunks3.far;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * The one queue of far columns to make again because what they are made from changed: each column waits once, oldest
 * first, at most {@code budget} are handed out a tick, and a column is made one at a time: asked for again while it is
 * being made, it is queued again once that make is done. Server thread.
 */
final class FarRemakes {
    private final LongLinkedOpenHashSet waiting = new LongLinkedOpenHashSet();
    private final LongOpenHashSet making = new LongOpenHashSet(), again = new LongOpenHashSet();
    private final int budget;

    FarRemakes(int budget) { this.budget = Math.max(1, budget); }

    /** A column is to be made again. True when that queued it (false: already waiting, or noted for after its make). */
    boolean request(long key) {
        if (making.contains(key)) { again.add(key); return false; }
        return waiting.add(key);
    }

    /** Up to the budget of waiting columns, oldest first, now being made. */
    LongArrayList take() {
        LongArrayList taken = new LongArrayList();
        while (taken.size() < budget && !waiting.isEmpty()) {
            long key = waiting.removeFirstLong();
            making.add(key);
            taken.add(key);
        }
        return taken;
    }

    /** A column's make finished, failed or was dropped: if it was asked for meanwhile, it waits again. */
    void done(long key) {
        if (!making.remove(key)) return;
        if (again.remove(key)) waiting.add(key);
    }

    boolean making(long key) { return making.contains(key); }
    int waiting() { return waiting.size(); }
    int budget() { return budget; }
}
