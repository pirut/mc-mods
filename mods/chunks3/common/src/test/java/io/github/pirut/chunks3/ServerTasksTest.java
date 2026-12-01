package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.util.NamedThreads;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import net.minecraft.util.thread.BlockableEventLoop;
import org.junit.jupiter.api.Test;

/**
 * The server thread's wait in {@link ServerCubeWorld#loadNow}, and the generator's server task queue: work a generator
 * waits on runs while the server thread waits, from the server's own queue too (S1); the wait gives up when the server
 * is asked to stop, and the queue rejects work once stopping (S2).
 */
class ServerTasksTest {
    /** A stand-in for the Minecraft server's task loop, run by the test thread. */
    static final class Loop extends BlockableEventLoop<Runnable> {
        private final Thread thread = Thread.currentThread();
        Loop() { super("test server"); }
        @Override protected Runnable wrapRunnable(Runnable runnable) { return runnable; }
        @Override protected boolean shouldRun(Runnable runnable) { return true; }
        @Override protected Thread getRunningThread() { return thread; }
        /** Runs every task the loop has queued. */
        void runAll() { while (pollTask()) { /* keep going */ } }
    }

    @Test void aGeneratorWaitingOnTheServersOwnQueueFinishes() {
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            Loop server = new Loop();
            // The generator posts to the server's main queue (MinecraftServer.execute) and waits for the answer.
            Supplier<String> generate = () -> CompletableFuture.supplyAsync(() -> "chunk", server).join() + " made into a cube";
            // Every worker pool slot is taken by work that waits on the server too.
            ExecutorService workers = Executors.newFixedThreadPool(1, NamedThreads.daemon("test worker"));
            CountDownLatch busy = new CountDownLatch(1);
            CompletableFuture<String> stuck = CompletableFuture.supplyAsync(() -> { busy.countDown(); return generate.get(); }, workers);
            busy.await();
            ExecutorService sync = Executors.newCachedThreadPool(NamedThreads.daemon("test sync worker"));
            try {
                CompletableFuture<String> first = CompletableFuture.supplyAsync(generate, sync), second = CompletableFuture.supplyAsync(generate, sync);
                CompletableFuture<Void> both = CompletableFuture.allOf(first, second);
                ServerTasks.await(server, () -> false, both::isDone, () -> false);
                assertEquals("chunk made into a cube", first.join());
                assertEquals("chunk made into a cube", second.join());
                ServerTasks.await(server, () -> false, stuck::isDone, () -> false);
                assertEquals("chunk made into a cube", stuck.join());
            } finally {
                workers.shutdownNow();
                sync.shutdownNow();
            }
        });
    }

    /**
     * The server's own wait stops polling chunk sources once its tick has no time left; a generator waiting on a chunk
     * source (an off-thread ServerChunkCache.getChunk) still finishes, as the wait polls them itself.
     */
    @Test void aGeneratorWaitingOnAChunkSourceFinishes() {
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            Loop server = new Loop();
            java.util.concurrent.ConcurrentLinkedQueue<Runnable> chunkSource = new java.util.concurrent.ConcurrentLinkedQueue<>();
            ExecutorService sync = Executors.newCachedThreadPool(NamedThreads.daemon("test sync worker"));
            try {
                CompletableFuture<String> cube = CompletableFuture.supplyAsync(() -> {
                    CompletableFuture<String> chunk = new CompletableFuture<>();
                    chunkSource.add(() -> chunk.complete("chunk"));
                    return chunk.join() + " made into a cube";
                }, sync);
                ServerTasks.await(server, () -> { Runnable task = chunkSource.poll(); if (task != null) task.run(); return task != null; }, cube::isDone, () -> false);
                assertEquals("chunk made into a cube", cube.join());
            } finally {
                sync.shutdownNow();
            }
        });
    }

    @Test void theWaitEndsWhenTheServerIsAskedToStop() {
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            Loop server = new Loop();
            CompletableFuture<String> never = new CompletableFuture<>();
            AtomicBoolean stopRequested = new AtomicBoolean();
            Thread console = new Thread(() -> { try { Thread.sleep(200); } catch (InterruptedException ignored) {} stopRequested.set(true); });
            console.start();
            ServerTasks.await(server, () -> false, never::isDone, stopRequested::get);
            assertFalse(never.isDone(), "it gave up waiting rather than finishing");
        });
    }

    @Test void stoppingRunsWhatWasQueuedAndRejectsTheRest() {
        List<String> ran = new ArrayList<>();
        int[] wakes = {0};
        ServerTasks tasks = new ServerTasks(() -> wakes[0]++);
        tasks.execute(() -> ran.add("queued before"));
        assertEquals(1, wakes[0]);
        tasks.seal();
        // Sealed first, so the stop callbacks can't queue work; what was queued still runs before the levels save.
        assertThrows(RejectedExecutionException.class, () -> tasks.execute(() -> ran.add("from a stop callback")));
        assertTrue(tasks.drain());
        assertEquals(List.of("queued before"), ran, "queued work runs before the levels save");
        assertTrue(tasks.isClosed());
        assertThrows(RejectedExecutionException.class, () -> tasks.execute(() -> ran.add("too late")));
        // A generator's future on the queue settles at once instead of hanging through the save.
        assertThrows(RejectedExecutionException.class, () -> CompletableFuture.runAsync(() -> ran.add("too late"), tasks));
        assertFalse(tasks.drain());
        assertEquals(1, ran.size());
        assertEquals(1, wakes[0], "a rejected task doesn't wake the server");
    }

    @Test void budgetedDrainStopsAtBudgetAndRewakesUntilFinished() {
        long[] now = {1_000L};
        int[] wakes = {0};
        List<Integer> ran = new ArrayList<>();
        ServerTasks tasks = new ServerTasks(() -> wakes[0]++);
        for (int i = 0; i < 5; i++) {
            int id = i;
            tasks.execute(() -> {
                ran.add(id);
                now[0] += 1_000L; // each task takes 1000ns
            });
        }
        int wakesBefore = wakes[0];
        // Budget of 1500ns: runs task 0 (1000ns) and task 1 (2000ns >= 1500ns), then stops and re-wakes.
        assertTrue(tasks.drain(1_500L, () -> now[0]));
        assertEquals(List.of(0, 1), ran);
        assertEquals(3, tasks.queued());
        assertEquals(wakesBefore + 1, wakes[0], "re-wakes when more tasks remain");

        // Even with 0 budget, always makes forward progress (at least 1 task).
        assertTrue(tasks.drain(0L, () -> now[0]));
        assertEquals(List.of(0, 1, 2), ran);

        // Unbounded drain (shutdown) finishes all remaining tasks.
        assertTrue(tasks.drain());
        assertEquals(List.of(0, 1, 2, 3, 4), ran);
        assertEquals(0, tasks.queued());
    }

    @Test void inlineWakesCannotSpendTheSameBudgetRecursively() {
        long[] clock = {0};
        long[] tick = {1};
        ServerTasks[] queue = new ServerTasks[1];
        queue[0] = new ServerTasks(() -> queue[0].runBudgeted(tick[0], 2, () -> clock[0]));
        queue[0].execute(() -> {
            for (int i = 0; i < 10; i++) queue[0].execute(() -> clock[0]++);
        });
        assertEquals(2, clock[0]);
        assertEquals(8, queue[0].queued());
        queue[0].runBudgeted(++tick[0], 2, () -> clock[0]);
        assertEquals(4, clock[0]);
    }

    @Test void drainWithBudgetSharesOneTickBudgetAcrossMultipleWakes() {
        long[] now = {10_000L};
        int[] wakes = {0};
        List<Integer> ran = new ArrayList<>();
        ServerTasks tasks = new ServerTasks(() -> wakes[0]++);
        for (int i = 0; i < 6; i++) {
            int id = i;
            tasks.execute(() -> {
                ran.add(id);
                now[0] += 1_000L;
            });
        }
        long tickBudget = 2_500L;
        // First wake in tick: runs tasks 0, 1, 2 (3000ns >= 2500ns) -> uses up tick budget.
        long elapsed1 = tasks.drainWithBudget(tickBudget, () -> now[0], true);
        assertEquals(3_000L, elapsed1);
        assertEquals(List.of(0, 1, 2), ran);
        long remaining = Math.max(0L, tickBudget - elapsed1);
        assertEquals(0L, remaining);

        // Second wake in the SAME tick with runAtLeastOne=false and 0 remaining budget: runs 0 extra tasks!
        long elapsed2 = tasks.drainWithBudget(remaining, () -> now[0], false);
        assertEquals(-1L, elapsed2, "exhausted tick budget must not run additional tasks on same-tick re-wake");
        assertEquals(List.of(0, 1, 2), ran);

        // Next tick resets budget -> finishes remaining tasks.
        long elapsed3 = tasks.drainWithBudget(10_000L, () -> now[0], true);
        assertEquals(3_000L, elapsed3);
        assertEquals(List.of(0, 1, 2, 3, 4, 5), ran);
    }

    /**
     * Regression (Council R2 B1): the shared per-tick budget is spent before the server thread enters a synchronous
     * wait. The tick can't advance while it blocks, so a budgeted wake would never drain the callback the wait needs;
     * {@link ServerTasks#awaitDraining} must bypass the budget for tasks queued before and during the wait.
     */
    @Test void synchronousWaitFinishesWhenTheTicksBudgetIsAlreadySpent() {
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            Loop server = new Loop();
            long[] now = {100_000L};
            long tick = 7L, budget = 2_000L;
            ServerTasks[] holder = new ServerTasks[1];
            ServerTasks tasks = new ServerTasks(() -> server.execute(() -> holder[0].runBudgeted(tick, budget, () -> now[0])));
            holder[0] = tasks;

            // 1. Spend the whole tick's budget.
            tasks.execute(() -> now[0] += 3_000L);
            server.runAll();
            assertEquals(0, tasks.queued());
            // 2. A task queued now does not run on a same-tick wake: the budget really is spent.
            AtomicBoolean queuedBefore = new AtomicBoolean();
            tasks.execute(() -> queuedBefore.set(true));
            server.runAll();
            assertFalse(queuedBefore.get(), "a same-tick wake stays within the spent budget");
            assertEquals(1, tasks.queued());

            // 3. A synchronous wait on the SAME tick for a generator that posts its callback through the queue.
            ExecutorService worker = Executors.newSingleThreadExecutor(NamedThreads.daemon("test await worker"));
            try {
                CompletableFuture<String> cube = CompletableFuture.supplyAsync(() -> {
                    CompletableFuture<String> callback = new CompletableFuture<>();
                    tasks.execute(() -> callback.complete("made"));
                    return callback.join();
                }, worker);
                assertFalse(tasks.awaiting());
                tasks.awaitDraining(server, () -> false, cube::isDone, () -> false);
                assertFalse(tasks.awaiting(), "the wait mark is cleared when the wait ends");
                assertTrue(queuedBefore.get(), "a task queued before the wait drains during it");
                assertEquals("made", cube.join());
            } finally {
                worker.shutdownNow();
            }

            // 4. After the wait, the same tick's budget applies again.
            AtomicBoolean after = new AtomicBoolean();
            tasks.execute(() -> after.set(true));
            server.runAll();
            assertFalse(after.get(), "budget enforced again once no wait is in progress");
        });
    }
}
