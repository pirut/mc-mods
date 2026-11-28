package io.github.pirut.chunks3;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * A hold on a set of cubes of a {@link ServerCubeWorld}, from {@link ServerCubeWorld#lease}: the cubes are made or read
 * on the workers (never on the server thread), {@link #ready()} completes once every one is loaded, and none of them is
 * unloaded while the lease is held, whether or not a player is near. Release it with {@link #close()} when done; a
 * lease never released keeps its cubes in memory until the world closes.
 *
 * <p>A lease keeps cubes loaded; it doesn't make vanilla tick them (that follows the carrier chunks' tickets, as
 * anywhere). When the server stops, every lease not yet ready fails with a {@link java.util.concurrent.CancellationException}.
 */
public final class CubeLease implements AutoCloseable {
    final long[] keys;
    private final CompletableFuture<CubeLease> ready = new CompletableFuture<>();
    private final Consumer<CubeLease> release;
    private static final int WAITING = 0, READY = 1, FAILED = 2, RELEASED = 3;
    /** One transition decides each lease: readying, failing and releasing race for it from any thread. */
    private final java.util.concurrent.atomic.AtomicInteger state = new java.util.concurrent.atomic.AtomicInteger(WAITING);

    CubeLease(long[] keys, Consumer<CubeLease> release) {
        this.keys = keys;
        this.release = release;
    }

    /**
     * Completes, on the server thread, once every cube of the lease is loaded; fails if the server stops first. The
     * cubes stay loaded after that for as long as the lease is held.
     */
    public CompletableFuture<CubeLease> ready() { return ready; }

    public boolean isReady() { return ready.isDone() && !ready.isCompletedExceptionally(); }

    public boolean isReleased() { return state.get() == RELEASED; }

    /** The leased cubes' keys ({@link CubeKey#pack}). */
    public long[] keys() { return keys.clone(); }

    public int size() { return keys.length; }

    /**
     * Releases the hold, from any thread (off the server thread it takes effect on the next tick); the cubes then unload
     * as any others do. Releasing again does nothing. A lease released before it was ready fails its {@link #ready()}
     * with a {@link java.util.concurrent.CancellationException} at once, and is never completed after.
     */
    @Override public void close() {
        int was = state.getAndSet(RELEASED);
        if (was == RELEASED) return;
        if (was == WAITING) ready.completeExceptionally(new java.util.concurrent.CancellationException("The lease was released before its cubes were ready"));
        release.accept(this);
    }

    /** True when this made the lease ready; false when it was released or failed first. */
    boolean complete() {
        if (!state.compareAndSet(WAITING, READY)) return false;
        ready.complete(this);
        return true;
    }

    void fail(Throwable why) { if (state.compareAndSet(WAITING, FAILED)) ready.completeExceptionally(why); }
}
