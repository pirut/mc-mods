package io.github.pirut.chunks3;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongConsumer;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The leases of one cube world: which cubes and columns are held, and which leases still wait for cubes. Owner thread
 * only, except {@link #release}, which any thread may call.
 */
final class CubeLeases {
    /** How many leases hold each cube, and each cube column (whose sky tops must stay known while its cubes do). */
    private final Long2IntOpenHashMap held = new Long2IntOpenHashMap(), heldColumns = new Long2IntOpenHashMap();
    /** Leases not ready yet, with the cubes each still waits for. */
    private final Map<CubeLease, LongOpenHashSet> waiting = new IdentityHashMap<>();
    private final ConcurrentLinkedQueue<CubeLease> released = new ConcurrentLinkedQueue<>();
    private final List<CubeLease> active = new ArrayList<>();
    private final Thread owner;

    CubeLeases() { this.owner = Thread.currentThread(); }

    /** Holds the cubes; the lease is ready at once when they are all {@code loaded}. */
    CubeLease add(long[] keys, LongPredicate loaded) {
        CubeLease lease = new CubeLease(keys, this::release);
        LongOpenHashSet missing = new LongOpenHashSet();
        for (long key : keys) {
            if (held.addTo(key, 1) == 0) heldColumns.addTo(column(key), 1);
            if (!loaded.test(key)) missing.add(key);
        }
        active.add(lease);
        if (missing.isEmpty()) lease.complete();
        else waiting.put(lease, missing);
        return lease;
    }

    /** Applies releases, completes leases whose cubes have all loaded and asks for the cubes the rest still wait for. */
    void tick(LongPredicate loaded, LongConsumer request) {
        tick(loaded, request, key -> null);
    }

    void tick(LongPredicate loaded, LongConsumer request, java.util.function.LongFunction<String> saveFailure) {
        for (CubeLease lease; (lease = released.poll()) != null; ) drop(lease);
        if (waiting.isEmpty()) return;
        List<CubeLease> done = new ArrayList<>();
        Map<CubeLease, String> failures = new IdentityHashMap<>();
        for (Map.Entry<CubeLease, LongOpenHashSet> entry : waiting.entrySet()) {
            for (LongIterator it = entry.getValue().iterator(); it.hasNext(); ) {
                long key = it.nextLong();
                if (loaded.test(key)) it.remove();
                else {
                    String reason = saveFailure.apply(key);
                    if (reason != null) {
                        failures.put(entry.getKey(), reason);
                        break;
                    }
                    request.accept(key);
                }
            }
            if (entry.getValue().isEmpty()) done.add(entry.getKey());
        }
        // Completing one lease runs its callbacks, which may release another: only those still waiting complete.
        failures.forEach((lease, reason) -> {
            if (waiting.remove(lease) != null) lease.fail(new IllegalStateException(reason));
        });
        for (CubeLease lease : done) if (waiting.remove(lease) != null) lease.complete();
        // (complete() loses to a release from any thread, however late.)
    }

    boolean holds(long key) { return !held.isEmpty() && held.containsKey(key); }

    boolean holdsColumn(long column) { return !heldColumns.isEmpty() && heldColumns.containsKey(column); }

    boolean isEmpty() { return active.isEmpty(); }

    int waiting() { return waiting.size(); }

    int heldCubes() { return held.size(); }

    /** Any thread. */
    void release(CubeLease lease) {
        if (Thread.currentThread() == owner) drop(lease);
        else released.add(lease);
    }

    /** Fails every lease not yet ready, as when the server stops; holds stay until released or the world closes. */
    void failWaiting(Throwable why) {
        List<CubeLease> failed = new ArrayList<>(waiting.keySet());
        waiting.clear();
        for (CubeLease lease : failed) lease.fail(why);
    }

    private void drop(CubeLease lease) {
        if (!active.remove(lease)) return;
        waiting.remove(lease);
        for (long key : lease.keys) {
            int count = held.addTo(key, -1);
            if (count <= 1) {
                held.remove(key);
                long column = column(key);
                if (heldColumns.addTo(column, -1) <= 1) heldColumns.remove(column);
            }
        }
    }

    private static long column(long key) { return CubeKey.column(CubeKey.x(key), CubeKey.z(key)); }
}
