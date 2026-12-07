package io.github.pirut.chunks3.gen;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;

/**
 * Thrown from {@link CubeGenerator#generate} when the cube's data is not at hand yet, with a future that completes
 * once it is (a download, a column a source level is still making). It is no failure: the engine parks the cube, frees
 * the worker for other cubes, and asks for the cube again as soon as {@link #ready()} completes, however it completes.
 * Nothing is logged or counted, and there is no fixed wait.
 *
 * <p>While parked, a cube still answers to the players' reach: one nobody is near any more is let go, and asked for
 * again from scratch if someone comes back. Once the server starts to stop, parked cubes are let go and never made.
 * When the server thread needs the cube at once ({@link io.github.pirut.chunks3.ServerCubeWorld#loadNow}), and in
 * {@code pregenerate}, the engine waits for the future instead and generates again.
 *
 * <p>A future already done when thrown wakes the cube on the next tick, so the generator must not answer pending again
 * once the data it waited on is in. Throw a fresh one per call: it carries no stack trace, so it is cheap. A generator that has no future to give
 * should throw an ordinary failure and answer {@link CubeGenerator#missingData} for it.
 */
public final class CubePending extends RuntimeException {
    private final CompletableFuture<?> ready;

    public CubePending(CompletableFuture<?> ready) {
        super("Cube data pending", null, false, false);
        this.ready = Objects.requireNonNull(ready, "ready");
    }

    /** As the constructor: {@code throw CubePending.until(extractor.request(x, z));}. */
    public static CubePending until(CompletableFuture<?> ready) { return new CubePending(ready); }

    /** Completes (normally or not) once generating the cube again may succeed. */
    public CompletableFuture<?> ready() { return ready; }

    /** The {@code CubePending} in a failure's cause chain (a generator's wrapper around it, say), or null. */
    public static @Nullable CubePending in(@Nullable Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cur = failure; cur != null && seen.add(cur); cur = cur.getCause()) {
            if (cur instanceof CubePending pending) return pending;
        }
        return null;
    }
}
