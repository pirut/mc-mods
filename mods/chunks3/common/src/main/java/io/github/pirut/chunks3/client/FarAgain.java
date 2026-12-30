package io.github.pirut.chunks3.client;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.function.LongPredicate;

/**
 * Asks again for held columns that may have been built on since (see {@link FarUnsure}), behind all land still missing:
 * these are drawn already. They take a quarter of the request window at most, so that new land never waits for them; and
 * one that was asked for and never came goes behind all the others, or a few hundred the server cannot make now would
 * be asked for at every plan and no other ever. Render thread only.
 */
final class FarAgain {
    /** The share of the request window these may take. */
    private static final int SHARE = 4;
    private LongArrayList plan = new LongArrayList();
    private int at;
    /** Those asked for and not answered yet, and when those were let go of that never were. */
    private final LongOpenHashSet open = new LongOpenHashSet();
    private Long2IntOpenHashMap unanswered = new Long2IntOpenHashMap();

    /** Takes a new plan's keys, in its order: those never tried first, then the others, the longest ago first. */
    void plan(LongArrayList keys) {
        at = 0;
        plan = keys;
        if (unanswered.isEmpty()) return;
        LongArrayList untried = new LongArrayList(keys.size()), tried = new LongArrayList();
        var still = new Long2IntOpenHashMap();
        for (int i = 0; i < keys.size(); i++) {
            long key = keys.getLong(i);
            if (unanswered.containsKey(key)) {
                still.put(key, unanswered.get(key));
                tried.add(key);
            } else untried.add(key);
        }
        FarRequests.sortByRank(tried, still::get);
        untried.addAll(tried);
        plan = untried;
        unanswered = still;
    }

    /** How many more may be asked for in a request window of {@code window}. */
    private int room(int window) { return Math.max(1, window / SHARE) - open.size(); }

    /** Whether there is one to ask for now. */
    boolean waiting(int window) { return at < plan.size() && room(window) > 0; }

    /** Adds to {@code keys}, which is empty, the next ones not {@code onItsWay}, {@code most} at the most; they count as asked for. */
    void next(int most, int window, LongPredicate onItsWay, LongArrayList keys) {
        at = FarRequests.next(plan, at, Math.min(most, room(window)), onItsWay, keys);
        open.addAll(keys);
    }

    /** A request was let go of at tick {@code now}: {@code late} if it was not answered in time. */
    void letGo(long key, boolean late, int now) { if (open.remove(key) && late) unanswered.put(key, now); }

    void answered(long key) {
        open.remove(key);
        unanswered.remove(key);
    }
}
