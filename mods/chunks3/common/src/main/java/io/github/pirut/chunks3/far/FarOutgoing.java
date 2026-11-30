package io.github.pirut.chunks3.far;

import io.github.pirut.chunks3.net.CubePayloads;
import java.util.ArrayDeque;
import java.util.function.LongConsumer;
import javax.annotation.Nullable;

/**
 * Far columns waiting to go to one player, each with the revision it was made at (see {@link FarRevisions}). The
 * revision is checked again as each is taken to be sent: one invalidated while it waited is dropped, never sent, and
 * reported so the player's request for it can be made again. Server thread.
 */
final class FarOutgoing {
    private record Entry(CubePayloads.FarColumnData column, long revision) {}

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private long dropped;

    void add(CubePayloads.FarColumnData column, long revision) { entries.add(new Entry(column, revision)); }

    boolean isEmpty() { return entries.isEmpty(); }

    int size() { return entries.size(); }

    /** Stale columns dropped so far, never sent. */
    long dropped() { return dropped; }

    /** The next column still current, or null when none is left; each stale one met is handed to {@code stale}. */
    @Nullable CubePayloads.FarColumnData poll(FarRevisions revisions, LongConsumer stale) {
        for (Entry entry; (entry = entries.poll()) != null; ) {
            long key = entry.column.key();
            if (revisions.current(key, entry.revision)) return entry.column;
            dropped++;
            stale.accept(key);
        }
        return null;
    }
}
