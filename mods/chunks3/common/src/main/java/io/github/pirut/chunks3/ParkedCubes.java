package io.github.pirut.chunks3;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongPredicate;

/**
 * Cubes whose generator answered {@link io.github.pirut.chunks3.gen.CubePending}: off the workers, waiting on a future.
 * A parked cube is no failure and no pending request: the request that parked it is over. {@link #wake} lets go of the
 * cubes whose futures have completed, so the engine's normal request passes (budgeted, nearest first, only for cubes
 * still wanted) ask for them again; nothing is requested from here. Nothing is registered on the futures either, so a
 * cube let go leaves nothing behind on a future that never completes. Owner thread only.
 */
final class ParkedCubes {
    private final Long2ObjectOpenHashMap<CompletableFuture<?>> parked = new Long2ObjectOpenHashMap<>();
    private boolean settled;

    /** Parks a cube until {@code ready} completes. False once {@link #settle}d: not parked. */
    boolean park(long key, CompletableFuture<?> ready) {
        if (settled) return false;
        parked.put(key, ready);
        return true;
    }

    boolean contains(long key) { return parked.containsKey(key); }

    int size() { return parked.size(); }

    /** Lets go of each cube whose future has completed (however), so it may be asked for again; the number let go. */
    int wake() {
        int woke = 0;
        for (ObjectIterator<Long2ObjectMap.Entry<CompletableFuture<?>>> it = parked.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
            if (!it.next().getValue().isDone()) continue;
            it.remove();
            woke++;
        }
        return woke;
    }

    /** Lets go of the cubes nothing wants any more, as asked now (a player near, a lease, an arrival); the number let go. */
    int dropUnwanted(LongPredicate wanted) {
        int dropped = 0;
        for (ObjectIterator<Long2ObjectMap.Entry<CompletableFuture<?>>> it = parked.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
            if (wanted.test(it.next().getLongKey())) continue;
            it.remove();
            dropped++;
        }
        return dropped;
    }

    /** Lets go of a cube, as when it was loaded another way. */
    void remove(long key) { parked.remove(key); }

    /** The server is stopping: every parked cube is let go and nothing more parks. */
    void settle() {
        settled = true;
        parked.clear();
    }

    boolean isSettled() { return settled; }
}
