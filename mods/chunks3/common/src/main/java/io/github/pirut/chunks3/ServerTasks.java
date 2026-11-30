package io.github.pirut.chunks3;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import net.minecraft.util.thread.BlockableEventLoop;

/**
 * The tasks a generator posts for the server thread ({@link ServerCubeWorld#serverExecutor}), and the server thread's
 * wait on a cube ({@link ServerCubeWorld#loadNow}). Tasks run on the server thread; once {@link #seal sealed} (as the
 * server stops), nothing more is taken: a late submission is rejected, so its future settles at once instead of waiting
 * on a thread that will never run it.
 */
final class ServerTasks implements Executor {
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    /** Asks the server thread to {@link #drain} soon; not called once closed. */
    private final Runnable wake;
    private boolean closed;
    /** Server-thread guard for wakes executed inline during a drain. */
    private boolean runningBudgeted;
    /** Server thread only. Nesting depth of {@link #awaitDraining} waits; while above zero the per-tick budget is bypassed. */
    private int awaiting;
    /** Server thread only. The tick the shared budget was last reset on, and the nanoseconds spent from it since. */
    private long budgetTick = Long.MIN_VALUE;
    private long spentNanos;

    ServerTasks(Runnable wake) { this.wake = wake; }

    /**
     * Server thread. Runs queued tasks from the budget shared by every wake within {@code tick}. While the server
     * thread is blocked in {@link #awaitDraining} the tick cannot advance, so the budget is bypassed then: otherwise a
     * budget spent before (or during) the wait would leave the very callbacks the wait needs undrained forever.
     */
    void runBudgeted(long tick, long budgetNanos, LongSupplier clock) {
        if (runningBudgeted) return; // The outer drain checks the queue after the callback returns.
        runningBudgeted = true;
        try {
            if (awaiting > 0) {
                drain();
                return;
            }
            boolean fresh = tick != budgetTick;
            if (fresh) {
                budgetTick = tick;
                spentNanos = 0L;
            }
            long spent = drainWithBudget(budgetNanos - spentNanos, clock, fresh);
            if (spent >= 0L) spentNanos += spent;
        } finally {
            runningBudgeted = false;
        }
    }

    /** Server thread. Whether a synchronous {@link #awaitDraining} wait is in progress. */
    boolean awaiting() { return awaiting > 0; }

    /**
     * Server thread. {@link #await} that also drains this queue without budget on every poll (so tasks queued before
     * the wait began run at once), and marks the wait so {@link #runBudgeted} wakes bypass the per-tick budget.
     */
    void awaitDraining(BlockableEventLoop<?> server, BooleanSupplier poll, BooleanSupplier done, BooleanSupplier stop) {
        try (var draining = draining(poll)) {
            await(server, draining, done, stop);
        }
    }

    /** Scope of a synchronous wait. Poll both queues, even if the first one made progress. */
    final class Draining implements BooleanSupplier, AutoCloseable {
        private final BooleanSupplier poll;

        private Draining(BooleanSupplier poll) {
            this.poll = poll;
            awaiting++;
        }

        @Override public boolean getAsBoolean() { return drain() | poll.getAsBoolean(); }
        @Override public void close() { awaiting--; }
    }

    Draining draining(BooleanSupplier poll) { return new Draining(poll); }

    /** Any thread. Queues a task for the server thread; rejected once closed. */
    @Override public void execute(Runnable task) {
        synchronized (queue) {
            if (closed) throw new RejectedExecutionException("The cubic world is closing");
            queue.add(task);
        }
        wake.run();
    }

    /** Server thread. Runs every queued task (used on shutdown); true when any ran. */
    boolean drain() {
        return drain(Long.MAX_VALUE, System::nanoTime);
    }

    /** Server thread. Runs queued tasks within {@code budgetNanos} (always at least one); re-wakes if more remain. */
    boolean drain(long budgetNanos) {
        return drain(budgetNanos, System::nanoTime);
    }

    /** Server thread. Runs queued tasks within {@code budgetNanos} measured by {@code clock} (always at least one). */
    boolean drain(long budgetNanos, LongSupplier clock) {
        return drainWithBudget(budgetNanos, clock, true) >= 0L;
    }

    /**
     * Server thread. Runs queued tasks while remaining budget {@code > 0}; returns elapsed nanoseconds ({@code >= 0})
     * when at least one task ran, or {@code -1L} when nothing ran (empty queue or exhausted budget with
     * {@code !runAtLeastOne}). Re-wakes if tasks remain when the budget expires.
     */
    long drainWithBudget(long remainingNanos, LongSupplier clock, boolean runAtLeastOne) {
        if (!runAtLeastOne && remainingNanos <= 0L) return -1L;
        long start = clock.getAsLong();
        boolean ran = false;
        while (true) {
            if (ran && remainingNanos < Long.MAX_VALUE && clock.getAsLong() - start >= remainingNanos) {
                if (hasMore()) wake.run();
                return Math.max(0L, clock.getAsLong() - start);
            }
            Runnable task = poll();
            if (task == null) return ran ? Math.max(0L, clock.getAsLong() - start) : -1L;
            ran = true;
            try { task.run(); }
            catch (RuntimeException failure) { Cubic.LOGGER.error("A cube generator's server task failed", failure); }
            if (remainingNanos < Long.MAX_VALUE && clock.getAsLong() - start >= remainingNanos) {
                if (hasMore()) wake.run();
                return Math.max(0L, clock.getAsLong() - start);
            }
        }
    }

    /** Any thread. Takes no more tasks; those already queued still run at the next {@link #drain}. */
    void seal() {
        synchronized (queue) { closed = true; }
    }

    boolean isClosed() { synchronized (queue) { return closed; } }

    int queued() { synchronized (queue) { return queue.size(); } }

    private Runnable poll() { synchronized (queue) { return queue.poll(); } }

    private boolean hasMore() { synchronized (queue) { return !queue.isEmpty() && !closed; } }

    /**
     * The server thread waiting until {@code done}, or until {@code stop} (the server asked to stop). Meanwhile it runs
     * the server's own task queue ({@code managedBlock}, where {@link ServerCubeWorld#serverExecutor} posts too) and,
     * through {@code poll} (one task a call, false when none), every level's chunk source: the Minecraft server's own
     * wait polls those only while its tick has time left, and what this waits for may be waiting on one of them.
     */
    static void await(BlockableEventLoop<?> server, BooleanSupplier poll, BooleanSupplier done, BooleanSupplier stop) {
        server.managedBlock(() -> {
            while (!done.getAsBoolean() && !stop.getAsBoolean()) {
                if (!poll.getAsBoolean()) return false;
            }
            return true;
        });
    }
}
