package io.github.pirut.chunks3.client;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Far columns and stand-ins received and not yet read. A player in the same process is never held back (see
 * {@code Throttle}), so a zoom could bring a thousand stand-ins and dozens of columns in one tick, every one read on the
 * render thread as it came. They wait here, in the order they came, and a tick reads them while its share of time lasts
 * (see {@link CubeWorkBudget}; the first always goes). Nothing is dropped: one sent again before it was read takes the
 * place of the one waiting, where that one stood, and a stand-in never takes the place of a real column. A key waiting
 * here still counts as asked for, so the plan does not ask for it again. Render thread only.
 */
final class FarDecodeQueue<T> {
    private record Waiting<T>(T payload, boolean preview) {}

    private final LinkedHashMap<Long, Waiting<T>> waiting = new LinkedHashMap<>();
    private int peak;

    /** Queues {@code payload} for {@code key}; false if it was left out, a stand-in for a key whose real column waits. */
    boolean offer(long key, T payload, boolean preview) {
        Waiting<T> there = waiting.get(key);
        if (there != null && preview && !there.preview()) return false;
        waiting.put(key, new Waiting<>(payload, preview));
        peak = Math.max(peak, waiting.size());
        return true;
    }

    boolean contains(long key) { return waiting.containsKey(key); }

    int size() { return waiting.size(); }

    /** The most that waited at once since the last call. */
    int takePeak() {
        int most = peak;
        peak = waiting.size();
        return most;
    }

    /** Reads the waiting ones in order while {@code budget} lets another start; returns how many were read. */
    int drain(CubeWorkBudget budget, LongSupplier clock, Consumer<T> read) {
        int n = 0;
        for (Iterator<Map.Entry<Long, Waiting<T>>> it = waiting.entrySet().iterator(); it.hasNext(); ) {
            if (!budget.take(clock.getAsLong())) break;
            T payload = it.next().getValue().payload();
            it.remove();
            read.accept(payload);
            n++;
        }
        return n;
    }

    void clear() { waiting.clear(); }
}
