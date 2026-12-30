package io.github.pirut.chunks3.client;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import javax.annotation.Nullable;

/** Latest change per place since the last planning snapshot. Ownership passes to the
 * worker as a batch, so even a large eviction doesn't require a copy on the client. */
final class FarPlanColumns<T> {
    private final Long2ObjectOpenHashMap<T> changed = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet ready = new LongOpenHashSet();
    /** Columns sent, and the tick of the request each came for; and columns to be asked for again (see {@link FarUnsure}). */
    private final Long2IntOpenHashMap answered = new Long2IntOpenHashMap();
    private final LongOpenHashSet left = new LongOpenHashSet();
    private int doubt = FarAsks.NONE;
    /** By place, how many bytes more are held there, and how many columns, 1, 0 or -1. */
    private final Long2IntOpenHashMap bytes = new Long2IntOpenHashMap(), came = new Long2IntOpenHashMap();
    /** Columns laid by, or taken back into use. */
    private final Long2BooleanOpenHashMap kept = new Long2BooleanOpenHashMap();
    private boolean whole;

    /** Makes this batch the whole state: applying it first forgets every place the planner held,
     * so the caller then sets every column it has. Used after a plan that failed part way. */
    void whole() {
        whole = true;
        bytes.clear();
        came.clear();
        kept.clear();
    }

    void set(long key, @Nullable T column, boolean meshed) {
        changed.put(key, column);
        if (meshed) ready.add(key);
        else ready.remove(key);
    }

    /** What is held at a place takes so many bytes more, and is so many columns more. */
    void grew(long key, int more, int columns) {
        if (more != 0) bytes.addTo(key, more);
        if (columns != 0) came.addTo(key, columns);
    }

    void kept(long key, boolean laidBy) { kept.put(key, laidBy); }

    /** The server sent this column, for a request made at tick {@code asked}. */
    void answered(long key, int asked) { answered.put(key, asked); }

    /**
     * This column is to be asked for again when it is next wanted. An answer already here or on its way at tick
     * {@code now} does not do: nor for any other column, which costs those still open then one request more.
     */
    void left(long key, int now) {
        left.add(key);
        doubt = Math.max(doubt, now);
    }

    /** Whether the server sent this column since this batch was begun. Any thread, once the batch is handed over. */
    boolean hasAnswer(long key) { return answered.containsKey(key); }

    /** How many bytes more, or columns more, are held at the places {@code of} since this batch was begun. */
    long bytes(LongSet of) { return sum(bytes, of); }

    int columns(LongSet of) { return (int) sum(came, of); }

    private static long sum(Long2IntOpenHashMap map, LongSet of) {
        long sum = 0;
        for (var it = map.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
            var entry = it.next();
            if (of.contains(entry.getLongKey())) sum += entry.getIntValue();
        }
        return sum;
    }

    /**
     * The same as {@link #apply(Long2ObjectOpenHashMap, LongOpenHashSet)}, and brings up to date what the planner knows
     * of the columns, the player having {@code stood} where it says (see {@link FarUnsure#stood}) up to tick {@code now}.
     */
    void apply(Long2ObjectOpenHashMap<T> columns, LongOpenHashSet meshed, FarPlanHeld held, int[] stood, int now) {
        apply(columns, meshed);
        if (whole) {
            held.bytes.clear();
            held.kept.clear();
        }
        for (var it = bytes.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
            var entry = it.next();
            held.bytes.addTo(entry.getLongKey(), entry.getIntValue());
        }
        for (var it = kept.long2BooleanEntrySet().fastIterator(); it.hasNext(); ) {
            var entry = it.next();
            if (entry.getBooleanValue()) held.kept.add(entry.getLongKey());
            else held.kept.remove(entry.getLongKey());
        }
        held.unsure.stood(columns.keySet(), stood);
        held.unsure.doubt(doubt);
        left.forEach((long key) -> held.unsure.left(key));
        for (var it = answered.long2IntEntrySet().fastIterator(); it.hasNext(); ) {
            var entry = it.next();
            held.unsure.answered(entry.getLongKey(), entry.getIntValue());
        }
        // Answers may have been lost with the batches before.
        if (whole) held.unsure.all(columns.keySet(), now);
        Long2ObjectMaps.fastForEach(changed, entry -> {
            if (entry.getValue() != null) return;
            held.unsure.gone(entry.getLongKey());
            held.bytes.remove(entry.getLongKey());
            held.kept.remove(entry.getLongKey());
        });
    }

    void apply(Long2ObjectOpenHashMap<T> columns, LongOpenHashSet meshed) {
        if (whole) {
            columns.clear();
            meshed.clear();
        }
        Long2ObjectMaps.fastForEach(changed, entry -> {
            long key = entry.getLongKey();
            T column = entry.getValue();
            if (column == null) columns.remove(key);
            else columns.put(key, column);
            if (ready.contains(key)) meshed.add(key);
            else meshed.remove(key);
        });
    }
}
