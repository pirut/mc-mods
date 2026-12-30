package io.github.pirut.chunks3.client;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import javax.annotation.Nullable;

/** Latest change per place since the last planning snapshot. Ownership passes to the
 * worker as a batch, so even a large eviction doesn't require a copy on the client. */
final class FarPlanColumns<T> {
    private final Long2ObjectOpenHashMap<T> changed = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet ready = new LongOpenHashSet();
    /** Columns sent: whether the server still counts on this player to have them (see {@link FarUnsure}). */
    private final Long2BooleanOpenHashMap answered = new Long2BooleanOpenHashMap();
    private boolean whole;

    /** Makes this batch the whole state: applying it first forgets every place the planner held,
     * so the caller then sets every column it has. Used after a plan that failed part way. */
    void whole() {
        whole = true;
    }

    void set(long key, @Nullable T column, boolean meshed) {
        changed.put(key, column);
        if (meshed) ready.add(key);
        else ready.remove(key);
    }

    /** The server sent this column, {@code current} unless the player has been elsewhere since. */
    void answered(long key, boolean current) { answered.put(key, current); }

    /** Whether the server sent this column since this batch was begun. Any thread, once the batch is handed over. */
    boolean hasAnswer(long key) { return answered.containsKey(key); }

    /** The same as {@link #apply(Long2ObjectOpenHashMap, LongOpenHashSet)}, and brings up to date which columns are unsure. */
    void apply(Long2ObjectOpenHashMap<T> columns, LongOpenHashSet meshed, FarUnsure unsure) {
        apply(columns, meshed);
        Long2ObjectMaps.fastForEach(changed, entry -> { if (entry.getValue() == null) unsure.sure(entry.getLongKey()); });
        for (var entry : answered.long2BooleanEntrySet()) {
            unsure.sure(entry.getLongKey());
            if (!entry.getBooleanValue() && columns.containsKey(entry.getLongKey())) unsure.left(entry.getLongKey());
        }
        // Answers may have been lost with the batches before.
        if (whole) unsure.all(columns.keySet());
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
