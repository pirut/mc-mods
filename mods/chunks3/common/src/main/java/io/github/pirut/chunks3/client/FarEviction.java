package io.github.pirut.chunks3.client;

import java.util.Collection;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Lets far columns no longer wanted go a few at a time, the longest unwanted first. A minute after a long trip every
 * column of the place left is due at once, and sorting and freeing 17,000 in one tick stopped the game for 10 to 50
 * ms before the driver had even heard of it. The list is made and sorted once; each {@link #slice} then goes on where
 * the last one stopped. A column wanted again, or sent again, since the list was made is passed over and stays.
 * Render thread only.
 */
final class FarEviction<T> {
    /** The columns, and their order: when each was last wanted, and its place in {@link #columns}. */
    private Object[] columns = new Object[0];
    private long[] order = new long[0];
    private int at, count, collected, oldest;

    boolean running() { return at < count; }

    /** Lists {@code held}'s {@code unwanted} columns by when they were last wanted, at tick {@code now}. */
    void collect(Collection<T> held, Predicate<T> unwanted, ToIntFunction<T> lastWanted, int now) {
        clear();
        collected = oldest = now;
        if (columns.length < held.size()) {
            columns = new Object[held.size()];
            order = new long[held.size()];
        }
        for (T column : held) {
            if (!unwanted.test(column)) continue;
            columns[count] = column;
            // The tick above and the place below, so equals keep the order they were found in.
            order[count] = (long) lastWanted.applyAsInt(column) << 32 | count;
            count++;
        }
        java.util.Arrays.sort(order, 0, count);
    }

    /**
     * Frees columns until {@code most} have gone or {@code nanos} have passed, the first always, or until the next was
     * last wanted at a tick that may not {@code go} yet, which ends the list. Returns how many went.
     */
    @SuppressWarnings("unchecked")
    int slice(int most, long nanos, LongSupplier clock, IntPredicate go, Predicate<T> unwanted, ToIntFunction<T> lastWanted, Consumer<T> free) {
        long start = clock.getAsLong();
        int gone = 0;
        for (boolean first = true; at < count; first = false) {
            if (!first && (gone >= most || clock.getAsLong() - start >= nanos)) return gone;
            int tick = (int) (order[at] >> 32);
            if (!go.test(tick)) {
                oldest = tick;
                clear();
                return gone;
            }
            int place = (int) order[at++];
            T column = (T) columns[place];
            columns[place] = null;
            // Wanted again and left again since, it was last wanted later than listed: its time has not come.
            if (!unwanted.test(column) || lastWanted.applyAsInt(column) != tick) continue;
            free.accept(column);
            gone++;
        }
        oldest = collected;
        clear();
        return gone;
    }

    /** Once a list has ended: no column still unwanted was last wanted before this tick. */
    int oldest() { return oldest; }

    /** Drops the list, and with it every column it held on to. */
    void clear() {
        java.util.Arrays.fill(columns, 0, count, null);
        at = count = 0;
    }
}
