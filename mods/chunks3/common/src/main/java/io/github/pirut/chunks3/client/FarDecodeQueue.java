package io.github.pirut.chunks3.client;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Far columns and stand-ins received and not yet read. A player in the same process is never held back (see
 * {@code Throttle}), so a zoom could bring a thousand stand-ins and dozens of columns in one tick, every one read on the
 * render thread as it came. They wait here, and a tick reads them while its share of time lasts (see
 * {@link CubeWorkBudget}; the first always goes).
 *
 * <p>Real columns and stand-ins wait in two lanes, each in the order they came, and the real lane is read first: a real
 * column holds one of the few requests the client keeps open (see {@code FarRenderer#request}), and behind a thousand
 * stand-ins it held it for seconds. Nothing is dropped. One sent again before it was read takes the place of the one
 * waiting, where that one stood; a real column takes its stand-in's out of the stand-in lane, and a stand-in never
 * takes the place of a real column. A real column waiting here still counts as asked for, so the plan does not ask for
 * it again; a stand-in waiting does not (see {@link #waitingReal}). Render thread only.
 */
final class FarDecodeQueue<T> {
    private final LinkedHashMap<Long, T> real = new LinkedHashMap<>(), previews = new LinkedHashMap<>();
    private int peak;

    /** Queues {@code payload} for {@code key}; false if it was left out, a stand-in for a key whose real column waits. */
    boolean offer(long key, T payload, boolean preview) {
        if (preview) {
            if (real.containsKey(key)) return false;
            previews.put(key, payload);
        } else {
            previews.remove(key);
            real.put(key, payload);
        }
        peak = Math.max(peak, size());
        return true;
    }

    /** Whether anything for {@code key} waits, a real column or a stand-in. */
    boolean contains(long key) { return real.containsKey(key) || previews.containsKey(key); }

    /** Whether the real column for {@code key} waits: it is on its way, and asking for it again would only make it twice. */
    boolean waitingReal(long key) { return real.containsKey(key); }

    int size() { return real.size() + previews.size(); }

    /** The most that waited at once since the last call. */
    int takePeak() {
        int most = peak;
        peak = size();
        return most;
    }

    /** Reads the waiting ones, real columns first, each lane in order, while {@code budget} lets another start; returns how many were read. */
    int drain(CubeWorkBudget budget, LongSupplier clock, Consumer<T> read) {
        int n = drain(real, budget, clock, read);
        // Only once every real column is read: a stand-in read after the time ran out would just be a later one's.
        return real.isEmpty() ? n + drain(previews, budget, clock, read) : n;
    }

    private static <T> int drain(LinkedHashMap<Long, T> lane, CubeWorkBudget budget, LongSupplier clock, Consumer<T> read) {
        int n = 0;
        for (Iterator<T> it = lane.values().iterator(); it.hasNext(); ) {
            if (!budget.take(clock.getAsLong())) break;
            T payload = it.next();
            it.remove();
            read.accept(payload);
            n++;
        }
        return n;
    }

    void clear() {
        real.clear();
        previews.clear();
    }
}
