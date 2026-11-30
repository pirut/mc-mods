package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The far structures' layout queue: one worker, closing for good, cancelling between chunks, and forgetting on reload. */
class FarLayoutsTest {
    private static final long LONG = 60_000_000_000L;

    private static void waitFor(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > until) throw new AssertionError("timed out");
            Thread.sleep(5);
        }
    }

    @Test void aLayoutIsMadeOnceAndKept() throws Exception {
        AtomicInteger makes = new AtomicInteger(), heard = new AtomicInteger();
        FarLayouts<String> layouts = new FarLayouts<>("test", (key, cancelled) -> { makes.incrementAndGet(); return "v" + key; }, v -> heard.incrementAndGet(), LONG);
        try {
            assertNull(layouts.get(7));
            for (int i = 0; i < 50; i++) layouts.get(7);
            waitFor(() -> layouts.get(7) != null);
            assertEquals("v7", layouts.get(7));
            Thread.sleep(50);
            assertEquals(1, makes.get(), "asked many times, even while being made, made once");
            assertEquals(1, heard.get());
        } finally { layouts.close(); }
    }

    @Test void closingCancelsTheLayoutBeingMadeAndNothingRunsAfter() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        AtomicInteger heard = new AtomicInteger(), chunksAfterClose = new AtomicInteger();
        FarLayouts<String>[] holder = new FarLayouts[1];
        FarLayouts<String> layouts = new FarLayouts<>("test", (key, cancelled) -> {
            inside.countDown();
            for (int chunk = 0; chunk < 10_000; chunk++) {
                if (cancelled.getAsBoolean()) throw new CancellationException();
                if (holder[0].closed()) chunksAfterClose.incrementAndGet();
                try { Thread.sleep(1); } catch (InterruptedException e) { /* closing interrupts; the check above ends it */ }
            }
            return "done";
        }, v -> heard.incrementAndGet(), LONG);
        holder[0] = layouts;
        layouts.get(1);
        assertTrue(inside.await(10, TimeUnit.SECONDS));
        layouts.close();
        layouts.worker().join(10_000);
        assertFalse(layouts.worker().isAlive(), "the one daemon ends");
        assertEquals(0, heard.get(), "a cancelled layout is never published");
        assertTrue(chunksAfterClose.get() <= 1, "it stops at the next chunk: " + chunksAfterClose.get());
        assertNull(layouts.get(2), "nothing is queued after close");
        assertEquals(0, layouts.waiting());
        assertEquals(1, layouts.discarded.get());
    }

    @Test void reloadForgetsWhatWasMadeAndThrowsAwayALayoutBegunBefore() throws Exception {
        CountDownLatch inside = new CountDownLatch(1), go = new CountDownLatch(1);
        AtomicInteger fives = new AtomicInteger();
        FarLayouts<String> layouts = new FarLayouts<>("test", (key, cancelled) -> {
            int n = fives.incrementAndGet();
            if (n == 2) {
                inside.countDown();
                try { go.await(); } catch (InterruptedException e) { throw new CancellationException(); }
                if (cancelled.getAsBoolean()) throw new CancellationException();
            }
            return "v" + key + "#" + n;
        }, v -> {}, LONG);
        try {
            layouts.get(5);
            waitFor(() -> layouts.get(5) != null);
            assertEquals("v5#1", layouts.get(5));
            layouts.invalidate();
            assertNull(layouts.get(5), "a reload forgets every layout made");
            assertTrue(inside.await(10, TimeUnit.SECONDS));
            layouts.invalidate(); // reloaded again while that layout is being made
            assertNull(layouts.get(5), "still being made: not kept, and not queued beside itself");
            go.countDown();
            waitFor(() -> layouts.discarded.get() == 1);
            waitFor(() -> layouts.get(5) != null);
            assertEquals("v5#3", layouts.get(5), "the layout begun before the reload was thrown away and made again after it");
            assertEquals(3, fives.get(), "made exactly three times: never twice at once");
        } finally { layouts.close(); }
    }

    @Test void aFailedLayoutIsDiscardedWholeAndNotTriedAgainUntilReload() throws Exception {
        AtomicInteger makes = new AtomicInteger();
        FarLayouts<String> layouts = new FarLayouts<>("test", (key, cancelled) -> {
            if (makes.incrementAndGet() == 1) throw new IllegalStateException("a piece failed");
            return "ok";
        }, v -> {}, LONG);
        try {
            layouts.get(3);
            waitFor(() -> layouts.failed.get() == 1);
            for (int i = 0; i < 20; i++) assertNull(layouts.get(3));
            Thread.sleep(50);
            assertEquals(1, makes.get(), "not tried again");
            layouts.invalidate();
            layouts.get(3);
            waitFor(() -> "ok".equals(layouts.get(3)));
        } finally { layouts.close(); }
    }

    @Test void oneWorkerMakesEverything() throws Exception {
        ConcurrentHashMap<Thread, Boolean> threads = new ConcurrentHashMap<>();
        FarLayouts<String> layouts = new FarLayouts<>("test", (key, cancelled) -> { threads.put(Thread.currentThread(), true); return "v"; }, v -> {}, LONG);
        try {
            Thread[] askers = new Thread[8];
            for (int t = 0; t < askers.length; t++) {
                int base = t * 100;
                askers[t] = new Thread(() -> { for (int i = 0; i < 20; i++) layouts.get(base + i); });
                askers[t].start();
            }
            for (Thread asker : askers) asker.join();
            waitFor(() -> layouts.made.get() == 160);
            assertEquals(1, threads.size(), "one daemon per world");
            assertTrue(threads.keySet().iterator().next().isDaemon());
        } finally { layouts.close(); }
    }

    @Test void waitingIsBoundedAndUnaskedLayoutsAreDropped() throws Exception {
        CountDownLatch hold = new CountDownLatch(1);
        FarLayouts<String> layouts = new FarLayouts<>("test", (key, cancelled) -> {
            try { hold.await(); } catch (InterruptedException e) { throw new CancellationException(); }
            return "v";
        }, v -> {}, 1L);
        try {
            for (int i = 0; i < FarLayouts.QUEUE * 2; i++) layouts.get(i);
            assertTrue(layouts.waiting() <= FarLayouts.QUEUE);
            hold.countDown();
            waitFor(() -> layouts.waiting() == 0);
            assertTrue(layouts.dropped.get() >= FarLayouts.QUEUE, "the oldest and the unasked are dropped unmade: " + layouts.dropped.get());
        } finally { layouts.close(); }
    }
}
