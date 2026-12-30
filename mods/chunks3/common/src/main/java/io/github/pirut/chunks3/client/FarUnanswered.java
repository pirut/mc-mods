package io.github.pirut.chunks3.client;

import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.function.LongPredicate;

/**
 * Keys asked for that brought nothing back (no answer in time, or refused), longest untried first. They take turns at
 * no more than a share of the request window: a server whose data for them is down would otherwise have them fill the
 * whole window at every plan, and the keys behind them, those that would come among them, never be asked. Game thread.
 */
final class FarUnanswered {
    /** Most kept; past it the longest untried are forgotten, and asked for like any other. */
    private static final int MOST = 1 << 17;
    private final LongLinkedOpenHashSet keys = new LongLinkedOpenHashSet();

    /** A key asked for brought nothing: it waits its turn behind all the others. */
    void missed(long key) {
        keys.addAndMoveToLast(key);
        if (keys.size() > MOST) keys.removeFirstLong();
    }

    void answered(long key) { keys.remove(key); }
    boolean isEmpty() { return keys.isEmpty(); }
    int size() { return keys.size(); }

    /** Forgets the keys no longer wanted, so they take no turn. */
    void retain(LongPredicate wanted) { keys.removeIf((long key) -> !wanted.test(key)); }

    /**
     * {@code onItsWay}, but of these keys lets only the longest untried through: as many as leave no more than
     * {@code most} of them among those {@code requested}.
     */
    LongPredicate share(LongPredicate onItsWay, LongSet requested, int most) {
        if (keys.isEmpty()) return onItsWay;
        int slots = most;
        for (var it = requested.iterator(); it.hasNext(); ) if (keys.contains(it.nextLong())) slots--;
        LongOpenHashSet turn = new LongOpenHashSet();
        for (var it = keys.iterator(); turn.size() < slots && it.hasNext(); ) {
            long key = it.nextLong();
            if (!requested.contains(key) && !onItsWay.test(key)) turn.add(key);
        }
        return key -> onItsWay.test(key) || keys.contains(key) && !turn.contains(key);
    }
}
