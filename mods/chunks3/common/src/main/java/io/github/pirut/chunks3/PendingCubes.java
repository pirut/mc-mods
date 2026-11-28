package io.github.pirut.chunks3;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * The cubes asked of the workers and not yet back. A request stays pending until its own result (or its drop) comes
 * back, even when {@link ServerCubeWorld#loadNow} loads the cube meanwhile: that result is then stale (the cube may have
 * been changed, saved and unloaded since) and is dropped, and no newer request for the cube can start, and finish
 * first, while it is out. Owner thread only.
 */
final class PendingCubes {
    private final LongOpenHashSet pending = new LongOpenHashSet(), superseded = new LongOpenHashSet();

    /** Starts a request; false when one is already out. */
    boolean add(long key) { return pending.add(key); }

    boolean contains(long key) { return pending.contains(key); }

    int size() { return pending.size(); }

    boolean isEmpty() { return pending.isEmpty(); }

    /** The cube was loaded another way while its request is out: the request's result will be stale. */
    void supersede(long key) { if (pending.contains(key)) superseded.add(key); }

    /** A request's result came back: true to adopt it, false when it is stale. The request is over either way. */
    boolean result(long key) {
        pending.remove(key);
        return !superseded.remove(key);
    }

    /** A worker dropped the request unstarted. */
    void dropped(long key) {
        pending.remove(key);
        superseded.remove(key);
    }
}
