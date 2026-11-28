package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.CubePending;
import it.unimi.dsi.fastutil.longs.LongArrayList;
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
 * A generator that answers {@link CubePending} frees its worker; the cube is parked, asked for again as soon as its
 * future completes, and never counts as a failure. The engine has no server harness, so this runs the same steps
 * ServerCubeWorld does (a worker producing, {@code parkPending} on the owner thread, {@code wake} each tick) over a
 * one-thread worker pool.
 */
class ParkedCubesTest {
    private static final long A = CubeKey.pack(3, 40, -2), B = CubeKey.pack(4, 40, -2), C = CubeKey.pack(0, -9, 7);

    /** One worker, as the near pool is when it is busy; results come back to the owner as ServerCubeWorld's do. */
    private static final class Engine implements AutoCloseable {
        record Result(long key, boolean always, String cube, RuntimeException failure) {}
        interface Gen { String generate(long key); }

        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final ConcurrentLinkedQueue<Result> ready = new ConcurrentLinkedQueue<>();
        final ParkedCubes parked = new ParkedCubes();
        final FailureRetries retries = new FailureRetries(failure -> false);
        final List<String> made = new CopyOnWriteArrayList<>();
        final Gen gen;
        int failures;

        Engine(Gen gen) { this.gen = gen; }

        void request(long key, boolean always) {
            worker.execute(() -> {
                try { ready.add(new Result(key, always, gen.generate(key), null)); }
                catch (RuntimeException failure) { ready.add(new Result(key, always, null, failure)); }
            });
        }

        /** The owner's tick: adopt results (parking pending ones), then wake cubes whose data came in. */
        void tick() throws InterruptedException {
            drain();
            for (Result result; (result = ready.poll()) != null; ) {
                if (ServerCubeWorld.parkPending(parked, result.key, result.always, result.failure, true)) continue;
                if (result.cube == null) { failures++; retries.recordFailure(result.key, 0, result.failure); continue; }
                retries.recordSuccess(result.key);
                made.add(result.cube);
            }
            parked.wake(this::request);
            drain();
        }

        /** Waits for the worker to finish what was queued so far. */
        void drain() throws InterruptedException {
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
            engine.request(A, false);
            engine.request(B, false);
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

            // The data comes in: the very next tick asks for A again, with no wait.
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
            engine.request(C, false);
            engine.tick();
            assertTrue(engine.parked.contains(C), "a CubePending wrapped by the generator parks too");
            download.completeExceptionally(new RuntimeException("timed out"));
            engine.tick();
            engine.tick();
            assertEquals(List.of("made"), engine.made);
            assertEquals(0, engine.failures);
        }
    }

    @Test void aParkedCubeNobodyWantsIsLetGo() {
        ParkedCubes parked = new ParkedCubes();
        CompletableFuture<Void> a = new CompletableFuture<>(), b = new CompletableFuture<>(), c = new CompletableFuture<>();
        parked.park(A, false, a);
        parked.park(B, false, b);
        parked.park(C, true, c);
        // Only B is still near a player; C was asked for whether or not anyone wants it (a lease, an arrival).
        assertEquals(1, parked.dropUnwanted(key -> key == B));
        assertFalse(parked.contains(A));
        assertTrue(parked.contains(B) && parked.contains(C));

        LongArrayList woken = new LongArrayList();
        a.complete(null);
        assertEquals(0, parked.wake((key, always) -> woken.add(key)), "a cube let go is not woken by its old future");
        // Asked for again and parked anew: only the new future wakes it.
        CompletableFuture<Void> again = new CompletableFuture<>();
        parked.park(A, false, again);
        b.complete(null);
        c.complete(null);
        List<Boolean> always = new CopyOnWriteArrayList<>();
        assertEquals(2, parked.wake((key, wasAlways) -> { woken.add(key); always.add(wasAlways); }));
        assertEquals(LongArrayList.of(B, C), woken);
        assertEquals(List.of(false, true), always, "a woken cube is asked for as it was first");
        assertTrue(parked.contains(A));
        again.complete(null);
        assertEquals(1, parked.wake((key, wasAlways) -> woken.add(key)));
        assertEquals(0, parked.size());
    }

    @Test void stoppingSettlesParkedCubes() {
        ParkedCubes parked = new ParkedCubes();
        CompletableFuture<Void> a = new CompletableFuture<>();
        parked.park(A, true, a);
        parked.park(B, false, CompletableFuture.completedFuture(null));
        parked.settle();
        assertTrue(parked.isSettled());
        assertEquals(0, parked.size());
        assertFalse(parked.contains(A) || parked.contains(B));
        a.complete(null);
        LongArrayList woken = new LongArrayList();
        assertEquals(0, parked.wake((key, always) -> woken.add(key)), "nothing parked before the stop is woken");
        assertFalse(parked.park(C, false, CompletableFuture.completedFuture(null)), "nothing parks once stopping");
        assertEquals(0, parked.wake((key, always) -> woken.add(key)));
        assertTrue(woken.isEmpty());
        // A worker result answering pending once stopping is still no failure, and parks nothing.
        assertTrue(ServerCubeWorld.parkPending(parked, C, false, CubePending.until(new CompletableFuture<>()), false));
        assertEquals(0, parked.size());
    }

    @Test void onlyPendingDataParks() {
        ParkedCubes parked = new ParkedCubes();
        assertFalse(ServerCubeWorld.parkPending(parked, A, false, null, true));
        assertFalse(ServerCubeWorld.parkPending(parked, A, false, new RuntimeException("broken"), true));
        assertEquals(0, parked.size());
        CubePending pending = CubePending.until(new CompletableFuture<>());
        RuntimeException wrapped = new RuntimeException("outer", new RuntimeException("middle", pending));
        assertSame(pending, CubePending.in(wrapped));
        assertNull(CubePending.in(new RuntimeException("no pending")));
        assertTrue(ServerCubeWorld.parkPending(parked, A, false, wrapped, true));
        assertTrue(parked.contains(A));
    }

    @Test void loadNowWaitsForPendingDataUntilTheStop() throws Exception {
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
}
