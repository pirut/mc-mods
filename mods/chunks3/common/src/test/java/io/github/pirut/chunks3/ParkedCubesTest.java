package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.CubePending;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * A generator that answers {@link CubePending} frees its worker; the cube is parked, let go as soon as its future
 * completes so the normal request pass asks for it again, and never counts as a failure. The engine has no server
 * harness, so this runs the same steps ServerCubeWorld does (a worker producing, {@code parkPending} on the owner
 * thread, {@code wake}, then a request pass for the cubes still wanted) over a one-thread worker pool.
 */
class ParkedCubesTest {
    private static final long A = CubeKey.pack(3, 40, -2), B = CubeKey.pack(4, 40, -2), C = CubeKey.pack(0, -9, 7);

    /** One worker, as the near pool is when it is busy; results come back to the owner as ServerCubeWorld's do. */
    private static final class Engine implements AutoCloseable {
        record Result(long key, String cube, RuntimeException failure) {}
        interface Gen { String generate(long key); }

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final ConcurrentLinkedQueue<Result> ready = new ConcurrentLinkedQueue<>();
        final ParkedCubes parked = new ParkedCubes();
        final FailureRetries retries = new FailureRetries(failure -> false);
        final List<String> made = new CopyOnWriteArrayList<>();
        final LongOpenHashSet loaded = new LongOpenHashSet(), out = new LongOpenHashSet();
        /** What the players want: the request pass asks for these, at most {@link #budget} a tick. */
        final LongArrayList wanted = new LongArrayList();
        int budget = Integer.MAX_VALUE, failures, requests;
        final Gen gen;

        Engine(Gen gen) { this.gen = gen; }

        boolean request(long key) {
            if (loaded.contains(key) || out.contains(key) || parked.contains(key)) return false;
            out.add(key);
            requests++;
            worker.execute(() -> {
                try { ready.add(new Result(key, gen.generate(key), null)); }
                catch (RuntimeException failure) { ready.add(new Result(key, null, failure)); }
            });
            return true;
        }

        /** The owner's tick: adopt results (parking pending ones), let go of woken cubes, then the budgeted request pass. */
        void tick() throws InterruptedException {
            drain();
            for (Result result; (result = ready.poll()) != null; ) {
                out.remove(result.key);
                if (ServerCubeWorld.parkPending(parked, result.key, result.failure, true)) continue;
                if (result.cube == null) { failures++; retries.recordFailure(result.key, 0, result.failure); continue; }
                retries.recordSuccess(result.key);
                loaded.add(result.key);
                made.add(result.cube);
            }
            parked.wake();
            int left = budget;
            for (int i = 0; i < wanted.size() && left > 0; i++) if (request(wanted.getLong(i))) left--;
            drain();
        }

        /** Waits for the worker to finish what was queued so far. */
        void drain() {
            CompletableFuture<Void> mark = new CompletableFuture<>();
            worker.execute(() -> mark.complete(null));
            try { mark.get(5, TimeUnit.SECONDS); } catch (Exception failure) { throw new AssertionError(failure); }
        }

        @Override public void close() { worker.shutdownNow(); }
    }

    @Test void aPendingCubeFreesItsWorkerAndIsMadeOnceItsDataIsIn() throws Exception {
        CompletableFuture<String> column = new CompletableFuture<>();
        AtomicInteger asked = new AtomicInteger();
        try (Engine engine = new Engine(key -> {
            if (key == A) {
                asked.incrementAndGet();
                if (!column.isDone()) throw CubePending.until(column);
                return "A from " + column.join();
            }
            return "B";
        })) {
            engine.wanted.addAll(LongArrayList.of(A, B));
            engine.tick();
            engine.tick();
            // The worker moved on: B was made while A's data is still out, and A is parked, not failed.
            assertEquals(List.of("B"), engine.made);
            assertTrue(engine.parked.contains(A));
            assertEquals(0, engine.failures);
            assertEquals(0, engine.retries.size());
            assertNull(engine.retries.state(A));

            // Ticks pass with the data still out: A is not asked for again.
            engine.tick();
            engine.tick();
            assertEquals(1, asked.get());

            // The data comes in: the very next tick's request pass asks for A again, with no wait.
            column.complete("the source level");
            engine.tick();
            engine.tick();
            assertEquals(List.of("B", "A from the source level"), engine.made);
            assertEquals(2, asked.get());
            assertFalse(engine.parked.contains(A));
            assertEquals(0, engine.failures, "pending data is never a failure");
            assertEquals(0, engine.retries.size());
        }
    }

    @Test void aFailedFutureStillWakesTheCube() throws Exception {
        CompletableFuture<Void> download = new CompletableFuture<>();
        AtomicInteger asked = new AtomicInteger();
        try (Engine engine = new Engine(key -> {
            if (asked.getAndIncrement() == 0) throw new IllegalStateException("wrapped", CubePending.until(download));
            return "made";
        })) {
            engine.wanted.add(C);
            engine.tick();
            engine.tick();
            assertTrue(engine.parked.contains(C), "a CubePending wrapped by the generator parks too");
            download.completeExceptionally(new RuntimeException("timed out"));
            engine.tick();
            engine.tick();
            assertEquals(List.of("made"), engine.made);
            assertEquals(0, engine.failures);
        }
    }

    /** S3: woken cubes go through the normal budgeted pass; a burst of completions requests nothing by itself. */
    @Test void wokenCubesWaitForTheBudgetedPass() throws Exception {
        CompletableFuture<Void> data = new CompletableFuture<>();
        try (Engine engine = new Engine(key -> {
            if (!data.isDone()) throw CubePending.until(data);
            return CubeKey.toString(key);
        })) {
            LongArrayList keys = new LongArrayList();
            for (int i = 0; i < 10; i++) keys.add(CubeKey.pack(i, 0, 0));
            engine.wanted.addAll(keys);
            engine.tick();
            engine.tick();
            assertEquals(10, engine.parked.size());
            int before = engine.requests;
            // All their data comes in at once, but the players now want only two of them, and the pass may ask for one a tick.
            data.complete(null);
            engine.wanted.clear();
            engine.wanted.addAll(LongArrayList.of(keys.getLong(7), keys.getLong(2)));
            engine.budget = 1;
            assertEquals(10, engine.parked.wake(), "woken: let go, not requested");
            assertEquals(before, engine.requests);
            engine.tick();
            assertEquals(before + 1, engine.requests, "the budget holds");
            engine.tick();
            engine.tick();
            assertEquals(before + 2, engine.requests, "cubes nobody wants now are never asked for");
            assertEquals(List.of(CubeKey.toString(keys.getLong(7)), CubeKey.toString(keys.getLong(2))), engine.made, "in the pass's order");
        }
    }

    @Test void aParkedCubeNobodyWantsIsLetGo() {
        ParkedCubes parked = new ParkedCubes();
        CompletableFuture<Void> a = new CompletableFuture<>(), b = new CompletableFuture<>();
        parked.park(A, a);
        parked.park(B, b);
        assertEquals(1, parked.dropUnwanted(key -> key == B));
        assertFalse(parked.contains(A));
        assertTrue(parked.contains(B));
        // Asked for again and parked anew on a new future: the old one completing wakes nothing.
        CompletableFuture<Void> again = new CompletableFuture<>();
        parked.park(A, again);
        a.complete(null);
        assertEquals(0, parked.wake());
        b.complete(null);
        assertEquals(1, parked.wake());
        assertTrue(parked.contains(A) && !parked.contains(B));
        again.complete(null);
        assertEquals(1, parked.wake());
        assertEquals(0, parked.size());
    }

    /** S2: a lease's parked cubes are held only while the lease holds them, as asked at each sweep. */
    @Test void aReleasedLeaseNoLongerHoldsItsParkedCubes() {
        CubeLeases leases = new CubeLeases();
        CubeLease lease = leases.add(new long[]{A}, key -> false);
        ParkedCubes parked = new ParkedCubes();
        CompletableFuture<Void> stalled = new CompletableFuture<>();
        parked.park(A, stalled);
        Long2IntOpenHashMap arrivals = new Long2IntOpenHashMap();
        assertEquals(0, parked.dropUnwanted(key -> ServerCubeWorld.parkedWanted(key, 0, arrivals, leases::holds, k -> false)), "held while leased");
        lease.close();
        assertEquals(1, parked.dropUnwanted(key -> ServerCubeWorld.parkedWanted(key, 0, arrivals, leases::holds, k -> false)), "let go once released");
        assertFalse(parked.contains(A));
    }

    /** S1: an arrival asking for a cube holds it parked even when the player it was parked for has left. */
    @Test void anArrivalHoldsAParkedCubeWhileItAsks() {
        Long2IntOpenHashMap arrivals = new Long2IntOpenHashMap();
        CubeLeases leases = new CubeLeases();
        ParkedCubes parked = new ParkedCubes();
        parked.park(A, new CompletableFuture<>());
        // Parked for a player who has since gone; readyAround asked at tick 100.
        arrivals.put(A, 100);
        assertEquals(0, parked.dropUnwanted(key -> ServerCubeWorld.parkedWanted(key, 120, arrivals, leases::holds, k -> false)));
        assertTrue(parked.contains(A));
        // The arrival stopped asking (it landed or gave up): let go after the hold.
        assertEquals(1, parked.dropUnwanted(key -> ServerCubeWorld.parkedWanted(key, 100 + ServerCubeWorld.ARRIVAL_HOLD + 1, arrivals, leases::holds, k -> false)));
    }

    /** S4: parking leaves nothing on the future, so leaving and coming back to a stalled column piles nothing up. */
    @Test void aStalledFutureCollectsNothing() {
        ParkedCubes parked = new ParkedCubes();
        CompletableFuture<Void> stalled = new CompletableFuture<>();
        for (int visit = 0; visit < 1000; visit++) {
            parked.park(A, stalled);
            parked.dropUnwanted(key -> false);
        }
        assertEquals(0, stalled.getNumberOfDependents());
        assertEquals(0, parked.size());
    }

    @Test void stoppingSettlesParkedCubes() {
        ParkedCubes parked = new ParkedCubes();
        CompletableFuture<Void> a = new CompletableFuture<>();
        parked.park(A, a);
        parked.park(B, CompletableFuture.completedFuture(null));
        parked.settle();
        assertTrue(parked.isSettled());
        assertEquals(0, parked.size());
        assertFalse(parked.contains(A) || parked.contains(B));
        a.complete(null);
        assertEquals(0, parked.wake(), "nothing parked before the stop is woken");
        assertFalse(parked.park(C, CompletableFuture.completedFuture(null)), "nothing parks once stopping");
        // A worker result answering pending once stopping is still no failure, and parks nothing.
        assertTrue(ServerCubeWorld.parkPending(parked, C, CubePending.until(new CompletableFuture<>()), false));
        assertEquals(0, parked.size());
    }

    @Test void onlyPendingDataParks() {
        ParkedCubes parked = new ParkedCubes();
        assertFalse(ServerCubeWorld.parkPending(parked, A, null, true));
        assertFalse(ServerCubeWorld.parkPending(parked, A, new RuntimeException("broken"), true));
        assertEquals(0, parked.size());
        CubePending pending = CubePending.until(new CompletableFuture<>());
        RuntimeException wrapped = new RuntimeException("outer", new RuntimeException("middle", pending));
        assertSame(pending, CubePending.in(wrapped));
        assertNull(CubePending.in(new RuntimeException("no pending")));
        assertTrue(ServerCubeWorld.parkPending(parked, A, wrapped, true));
        assertTrue(parked.contains(A));
    }

    @Test void loadNowWaitsForPendingDataUntilTheStop() {
        // Data that comes in: the wait ends and generation is tried again.
        CompletableFuture<Void> data = new CompletableFuture<>();
        CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS).execute(() -> data.complete(null));
        assertTrue(ServerCubeWorld.awaitData(data, () -> true));
        // A stop while waiting: the wait ends without the data, and the cube is not made.
        AtomicBoolean admitting = new AtomicBoolean(true);
        CompletableFuture<Void> never = new CompletableFuture<>();
        CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS).execute(() -> admitting.set(false));
        long start = System.nanoTime();
        assertFalse(ServerCubeWorld.awaitData(never, admitting::get));
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5));
        // A failed future ends the wait too: generating again gives the real answer.
        assertTrue(ServerCubeWorld.awaitData(CompletableFuture.failedFuture(new RuntimeException("gone")), () -> true));
    }

    /** S5: regen and pregeneration generate through untilReady, which waits out pending data instead of failing. */
    @Test void untilReadyWaitsOutPendingDataAndRethrowsTheRest() {
        CompletableFuture<Void> data = new CompletableFuture<>();
        AtomicInteger calls = new AtomicInteger();
        CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS).execute(() -> data.complete(null));
        assertEquals("cube", ServerCubeWorld.untilReady(() -> {
            calls.incrementAndGet();
            if (!data.isDone()) throw CubePending.until(data);
            return "cube";
        }, () -> true));
        assertEquals(2, calls.get());
        // The stop while waiting: nothing made.
        assertNull(ServerCubeWorld.untilReady(() -> { throw CubePending.until(new CompletableFuture<>()); }, () -> false));
        // Other failures are thrown as before.
        assertThrows(ArithmeticException.class, () -> ServerCubeWorld.untilReady(() -> { throw new ArithmeticException(); }, () -> true));
        // A generator answering pending forever with data already in is a failure, not a spin.
        CubePending spin = CubePending.until(CompletableFuture.completedFuture(null));
        assertSame(spin, assertThrows(CubePending.class, () -> ServerCubeWorld.untilReady(() -> { throw spin; }, () -> true)));
    }
}
