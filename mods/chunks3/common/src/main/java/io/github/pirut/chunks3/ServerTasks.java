package io.github.pirut.chunks3;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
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

    ServerTasks(Runnable wake) { this.wake = wake; }

    /** Any thread. Queues a task for the server thread; rejected once closed. */
    @Override public void execute(Runnable task) {
        synchronized (queue) {
            if (closed) throw new RejectedExecutionException("The cubic world is closing");
            queue.add(task);
        }
        wake.run();
    }

    /** Server thread. Runs every queued task; true when any ran. */
    boolean drain() {
        boolean ran = false;
        for (Runnable task; (task = poll()) != null; ) {
            ran = true;
            try { task.run(); }
            catch (RuntimeException failure) { Cubic.LOGGER.error("A cube generator's server task failed", failure); }
        }
        return ran;
    }

    /** Any thread. Takes no more tasks; those already queued still run at the next {@link #drain}. */
    void seal() {
        synchronized (queue) { closed = true; }
    }

    boolean isClosed() { synchronized (queue) { return closed; } }

    private Runnable poll() { synchronized (queue) { return queue.poll(); } }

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
