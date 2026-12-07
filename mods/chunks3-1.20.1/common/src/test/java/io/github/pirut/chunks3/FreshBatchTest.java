package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.CubePending;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** {@code generateFresh}'s batch (WorldEdit's //regen): bounded, ends at the first failure, and stops with the server. */
class FreshBatchTest {
    private static long[] keys(int n) {
        long[] keys = new long[n];
        for (int i = 0; i < n; i++) keys[i] = CubeKey.pack(i, 0, 0);
        return keys;
    }

    /** N2: never more attempts at once than asked for, whatever the batch's size. */
    @Test void attemptsAreBounded() throws Exception {
        ExecutorService pool = Executors.newCachedThreadPool();
        try {
            AtomicInteger running = new AtomicInteger(), most = new AtomicInteger();
            FreshBatch<String> batch = new FreshBatch<String>(keys(12), key -> {
                most.accumulateAndGet(running.incrementAndGet(), Math::max);
                try { Thread.sleep(20); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                running.decrementAndGet();
                return CubeKey.toString(key);
            }, () -> true).start(3, pool);
            batch.await();
            assertTrue(batch.isOver());
            assertEquals(12, batch.result().size());
            assertTrue(most.get() <= 3, "at most 3 at once, was " + most.get());
        } finally { pool.shutdownNow(); }
    }

    /** N3: one failure ends the batch at once, though another cube is stalled on data that never comes. */
    @Test void theFirstFailureEndsTheBatchAndCancelsTheRest() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        long[] keys = keys(4);
        AtomicInteger calls = new AtomicInteger();
        java.util.Set<Long> attempted = java.util.concurrent.ConcurrentHashMap.newKeySet();
        CompletableFuture<Void> never = new CompletableFuture<>();
        FreshBatch<String> batch = new FreshBatch<String>(keys, key -> {
            calls.incrementAndGet();
            attempted.add(key);
            if (key == keys[0]) throw CubePending.until(never);
            if (key == keys[1]) throw new ArithmeticException("broken generator");
            return "made";
        }, () -> true).start(2, pool);
        long start = System.nanoTime();
        batch.await();
        assertTrue(batch.isOver(), "over at the failure, not held by the stalled cube");
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5));
        batch.cancel();
        assertThrows(ArithmeticException.class, batch::result);
        // The stalled attempt gives up its wait and its runner ends; the cubes after are never attempted.
        pool.shutdown();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS), "no runner left waiting on the stalled data");
        // A runner may legitimately take one more cube in the instant before the failure closes the batch,
        // so allow one extra attempt per runner (2 + 2 would be everything); the last cube is never reached.
        // The failing cube was tried. The stalled one usually was too, but a runner that took it and was descheduled
        // before entering the generator finds the batch over and rightly never starts it, so it is not required.
        assertTrue(attempted.contains(keys[1]), "the failing cube was attempted");
        assertTrue(calls.get() <= 3, "at most one extra attempt slipped in before the failure closed the batch, was " + calls.get());
        assertTrue(!attempted.contains(keys[3]), "the batch ended before the remaining cubes were all attempted");
    }

    /** S5: admission is checked before every attempt; once the server stops nothing enters the generator again. */
    @Test void nothingEntersTheGeneratorOnceTheServerStops() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            AtomicBoolean admitting = new AtomicBoolean(true);
            AtomicInteger calls = new AtomicInteger();
            FreshBatch<String> batch = new FreshBatch<String>(keys(5), key -> {
                calls.incrementAndGet();
                admitting.set(false); // the stop comes while this cube is made
                return "made";
            }, admitting::get).start(1, pool);
            batch.await();
            batch.cancel();
            assertEquals(1, batch.result().size(), "what was made before the stop");
            pool.submit(() -> {}).get(5, TimeUnit.SECONDS);
            assertEquals(1, calls.get(), "no attempt after the stop");
        } finally { pool.shutdownNow(); }
    }

    /** S5: a cube waiting on pending data when the server stops gives up, and is not generated again. */
    @Test void aCubeWaitingOnDataGivesUpAtTheStop() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        AtomicBoolean admitting = new AtomicBoolean(true);
        AtomicInteger calls = new AtomicInteger();
        CompletableFuture<Void> data = new CompletableFuture<>();
        FreshBatch<String> batch = new FreshBatch<String>(keys(1), key -> {
            calls.incrementAndGet();
            throw CubePending.until(data);
        }, admitting::get).start(1, pool);
        CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS).execute(() -> admitting.set(false));
        batch.await();
        // The data comes after the stop: nothing is tried again.
        data.complete(null);
        batch.cancel();
        assertTrue(batch.result().isEmpty());
        pool.shutdown();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        assertEquals(1, calls.get());
        // And untilReady itself makes no attempt at all once not admitted.
        assertNull(ServerCubeWorld.untilReady(() -> { calls.incrementAndGet(); return "x"; }, () -> false));
        assertEquals(1, calls.get());
    }

    /** N3: a generate() already running when the batch ends can't be stopped; what it makes is dropped, never kept. */
    @Test void aCubeThatComesBackAfterTheBatchEndedIsDropped() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1), release = new java.util.concurrent.CountDownLatch(1);
        FreshBatch<String> batch = new FreshBatch<String>(keys(2), key -> {
            entered.countDown();
            try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return "late";
        }, () -> true).start(1, pool);
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        batch.cancel();
        assertTrue(batch.result().isEmpty());
        release.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        assertTrue(batch.result().isEmpty(), "the late cube was dropped, and the next one never started");
    }

    /** N7: once a failure has ended the batch, a cube still being made is not kept (the failure and keep share a lock). */
    @Test void noCubeIsKeptAfterAFailure() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        long[] keys = keys(2);
        java.util.concurrent.CountDownLatch slowEntered = new java.util.concurrent.CountDownLatch(1), release = new java.util.concurrent.CountDownLatch(1);
        FreshBatch<String> batch = new FreshBatch<String>(keys, key -> {
            if (key == keys[0]) {
                slowEntered.countDown();
                // Released by the test only once the batch is over, so the failure has certainly closed it.
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return "late";
            }
            try { slowEntered.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            throw new ArithmeticException("broken generator");
        }, () -> true).start(2, pool);
        batch.await();
        assertTrue(batch.isOver(), "the failure ended the batch while the slow cube is still being made");
        release.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        assertEquals(0, batch.kept(), "the slow cube came back after the failure and was dropped");
        assertThrows(ArithmeticException.class, batch::result);
    }

    @Test void aClosedPoolEndsTheBatch() {
        FreshBatch<String> batch = new FreshBatch<String>(keys(3), key -> "made", () -> true)
                .start(2, command -> { throw new RejectedExecutionException("closing"); });
        assertTrue(batch.isOver());
        Map<Long, String> made = batch.result();
        assertTrue(made.isEmpty());
        assertTrue(new FreshBatch<String>(new long[0], key -> "x", () -> true).isOver(), "an empty batch is over at once");
    }
}
