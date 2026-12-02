package io.github.pirut.chunks3;

import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.LongFunction;

/**
 * A batch of cubes made on request for {@link ServerCubeWorld#generateFresh}: at most {@code parallel} attempts at once,
 * each run through {@link ServerCubeWorld#untilReady} (pending data waited out, admission checked before every attempt).
 * The batch is over when every cube is made, at the first failure (the rest are cancelled), or once {@link #cancel}led;
 * nothing new starts after that, an attempt waiting on pending data gives up, and a cube still being generated then is
 * dropped when it comes back: {@link #result} holds only what was made while the batch was open.
 */
final class FreshBatch<T> {
    private final long[] keys;
    private final LongFunction<T> make;
    private final BooleanSupplier admitting;
    private final AtomicInteger next = new AtomicInteger(), left;
    private final Map<Long, T> made = new ConcurrentHashMap<>();
    private final CompletableFuture<Void> over = new CompletableFuture<>();

    FreshBatch(long[] keys, LongFunction<T> make, BooleanSupplier admitting) {
        this.keys = new LongLinkedOpenHashSet(keys).toLongArray();
        this.make = make;
        this.admitting = admitting;
        this.left = new AtomicInteger(this.keys.length);
        if (this.keys.length == 0) over.complete(null);
    }

    /** Starts at most {@code parallel} runners on {@code pool}, each making cubes one after another. */
    FreshBatch<T> start(int parallel, Executor pool) {
        for (int i = 0; i < Math.min(Math.max(1, parallel), keys.length); i++) {
            try { pool.execute(this::run); }
            catch (RejectedExecutionException closing) { cancel(); break; }
        }
        return this;
    }

    private void run() {
        BooleanSupplier going = () -> !over.isDone() && admitting.getAsBoolean();
        while (going.getAsBoolean()) {
            int i = next.getAndIncrement();
            if (i >= keys.length) return;
            long key = keys[i];
            T cube;
            try { cube = ServerCubeWorld.untilReady(() -> make.apply(key), going); }
            catch (Throwable failure) {
                fail(failure);
                return;
            }
            // Null: the batch ended, or the server is stopping, while this one waited.
            if (cube == null) { if (!admitting.getAsBoolean()) cancel(); return; }
            // A cube that comes back after the batch ended (a generate() already running can't be stopped) is dropped.
            if (!keep(key, cube)) return;
        }
    }

    /** Keeps a made cube while the batch is open; false (the cube dropped) once it is over. */
    private synchronized boolean keep(long key, T cube) {
        if (over.isDone()) return false;
        made.put(key, cube);
        if (left.decrementAndGet() == 0) over.complete(null);
        return true;
    }

    /** Whether the batch is over: all made, failed or cancelled. */
    boolean isOver() { return over.isDone(); }

    /** Ends the batch: no attempt starts after this, and attempts waiting on pending data give up. */
    synchronized void cancel() { over.complete(null); }

    /** Ends the batch at a failure: under the same lock as {@link #keep}, so no cube is kept once it has failed. */
    private synchronized void fail(Throwable failure) { over.completeExceptionally(failure); }

    /** How many cubes were kept. */
    synchronized int kept() { return made.size(); }

    /** Off the server thread: waits until the batch is over or {@code admitting} ends. */
    void await() {
        while (!over.isDone() && admitting.getAsBoolean()) {
            try { over.get(50, TimeUnit.MILLISECONDS); }
            catch (java.util.concurrent.TimeoutException notYet) { /* checks admission again */ }
            catch (java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException failed) { return; }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
        }
    }

    /**
     * The cubes made, once over (call {@link #cancel} first when giving up the wait): all of them, or fewer when it was
     * cancelled or the server stopped. The first failure is thrown instead.
     */
    Map<Long, T> result() {
        if (over.isCompletedExceptionally()) {
            Throwable failure = over.handle((ok, error) -> error).join();
            if (failure instanceof java.util.concurrent.CompletionException wrapped && wrapped.getCause() != null) failure = wrapped.getCause();
            if (failure instanceof RuntimeException runtime) throw runtime;
            if (failure instanceof Error error) throw error;
            throw new IllegalStateException(failure);
        }
        return new HashMap<>(made);
    }
}
