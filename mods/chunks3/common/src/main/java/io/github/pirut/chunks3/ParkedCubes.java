package io.github.pirut.chunks3;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongPredicate;

/**
 * Cubes whose generator answered {@link io.github.pirut.chunks3.gen.CubePending}: off the workers, waiting on a future.
 * When it completes (on any thread) the cube is woken, and the next {@link #wake} hands it back to be requested again.
 * A parked cube is no failure and no pending request: the request that parked it is over. Owner thread only, but for
 * the futures' completions.
 */
final class ParkedCubes {
    /** Wakes a cube by asking for it again. */
    interface Requeue { void request(long key, boolean always); }

    private static final class Entry {
        final long key;
        final boolean always;
        Entry(long key, boolean always) { this.key = key; this.always = always; }
    }

    private final Long2ObjectOpenHashMap<Entry> parked = new Long2ObjectOpenHashMap<>();
    private final ConcurrentLinkedQueue<Entry> woken = new ConcurrentLinkedQueue<>();
    private volatile boolean settled;

    /**
     * Parks a cube until {@code ready} completes. {@code always} is the request's own: a cube asked for whether or not
     * a player wants it (a lease's, an arrival's) is never let go as unwanted. False once {@link #settle}d: not parked.
     */
    boolean park(long key, boolean always, CompletableFuture<?> ready) {
        if (settled) return false;
        Entry entry = new Entry(key, always);
        parked.put(key, entry);
        // A future already done wakes it at once, for the next tick.
        ready.whenComplete((value, failure) -> { if (!settled) woken.add(entry); });
        return true;
    }

    boolean contains(long key) { return parked.containsKey(key); }

    int size() { return parked.size(); }

    /**
     * Requests again each cube whose future has completed since the last call. A cube let go or parked again since its
     * future was given is not woken by that future.
     */
    int wake(Requeue requeue) {
        int woke = 0;
        for (Entry entry; (entry = woken.poll()) != null; ) {
            if (parked.get(entry.key) != entry) continue;
            parked.remove(entry.key);
            requeue.request(entry.key, entry.always);
            woke++;
        }
        return woke;
    }

    /** Lets go of the cubes nobody wants any more (but those asked for {@code always}); the number let go. */
    int dropUnwanted(LongPredicate wanted) {
        int dropped = 0;
        for (ObjectIterator<Entry> it = parked.values().iterator(); it.hasNext(); ) {
            Entry entry = it.next();
            if (entry.always || wanted.test(entry.key)) continue;
            it.remove();
            dropped++;
        }
        return dropped;
    }

    /** Lets go of a cube, as when it was loaded another way. */
    void remove(long key) { parked.remove(key); }

    /** The server is stopping: every parked cube is let go, none is woken again and nothing more parks. */
    void settle() {
        settled = true;
        parked.clear();
        woken.clear();
    }

    boolean isSettled() { return settled; }
}
