package io.github.pirut.chunks3.client;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.function.LongPredicate;
import java.util.function.LongUnaryOperator;

/**
 * The pure parts of how the far renderer asks the server for columns (see {@code FarRenderer#plan} and
 * {@code FarRenderer#request}), kept apart so they can be tested without a game.
 */
final class FarRequests {
    private FarRequests() {}

    /**
     * The plan's order: what a zoomed view looks at first, in the order the view gave it, then the rest of the missing
     * columns by {@code priority}, lowest first. Sorts {@code missing} in place.
     */
    static void order(LongArrayList plan, LongArrayList zoomMissing, LongArrayList missing, LongUnaryOperator priority) {
        Long2LongOpenHashMap rank = new Long2LongOpenHashMap(missing.size());
        for (int i = 0; i < missing.size(); i++) rank.put(missing.getLong(i), priority.applyAsLong(missing.getLong(i)));
        missing.unstableSort((a, b) -> Long.compare(rank.get(a), rank.get(b)));
        plan.clear();
        plan.addAll(zoomMissing);
        plan.addAll(missing);
    }

    /**
     * Whether a key of the plan is on its way or here already, and not to be asked for: its real column is held, or
     * asked for, or received and waiting to be read. A stand-in held or waiting does not count: its real column is
     * still to come.
     */
    static LongPredicate onItsWay(LongPredicate heldReal, LongPredicate asked, FarDecodeQueue<?> decodes) {
        return key -> heldReal.test(key) || asked.test(key) || decodes.waitingReal(key);
    }

    /**
     * Adds to {@code keys}, in the plan's order from {@code planned}, up to {@code room} keys not {@code onItsWay},
     * each once: a key can be in the plan twice (flying fast while zoomed, both what the view looks at and what the
     * levels want ahead), and the batch is asked for before any of it counts as asked for. Returns where in the plan
     * it stopped.
     */
    static int next(LongList plan, int planned, int room, LongPredicate onItsWay, LongArrayList keys) {
        LongOpenHashSet batch = new LongOpenHashSet(keys);
        while (planned < plan.size() && keys.size() < room) {
            long key = plan.getLong(planned++);
            if (!onItsWay.test(key) && batch.add(key)) keys.add(key);
        }
        return planned;
    }

    /**
     * Whether a request is let go at a plan: no longer wanted or asked for too long ago, unless its real column has
     * come and waits to be read, which lets it go once read.
     */
    static boolean letGo(boolean unwanted, boolean tooOld, boolean waitingReal) {
        return !waitingReal && (unwanted || tooOld);
    }
}
