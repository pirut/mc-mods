package io.github.pirut.chunks3.far;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Each far column's revision: raised every time what it is made from changes (an edit, a build, a structure laid out
 * over it), so a column made from what stood before is recognised as stale wherever it is about to be kept or sent.
 * Revisions only grow. Columns never invalidated share a floor, which rises past every revision handed out when the
 * table is emptied to bound it, so emptying it can only make a column look stale, never fresh. Any thread.
 */
public final class FarRevisions {
    /** Columns whose revisions are kept before the table is emptied. */
    static final int MOST = 1 << 16;

    private final ConcurrentHashMap<Long, Long> revisions = new ConcurrentHashMap<>();
    private final AtomicLong counter = new AtomicLong();
    private volatile long floor;

    /** The column's current revision. */
    public long get(long key) {
        Long revision = revisions.get(key);
        return revision == null ? floor : revision;
    }

    /** What the column is made from changed: its revision rises past every one handed out so far. */
    public long bump(long key) {
        long revision = counter.incrementAndGet();
        revisions.put(key, revision);
        if (revisions.size() > MOST) {
            floor = counter.get();
            revisions.clear();
        }
        return revision;
    }

    /** Whether a column made at {@code revision} is still what it should be. */
    public boolean current(long key, long revision) { return get(key) == revision; }

    int size() { return revisions.size(); }
}
