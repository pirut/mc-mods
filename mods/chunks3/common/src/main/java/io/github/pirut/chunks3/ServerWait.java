package io.github.pirut.chunks3;

import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/**
 * The server thread waiting on work done elsewhere, as {@link ServerCubeWorld#loadNow} does for a cube: it keeps
 * running the tasks that work may itself wait on (see {@link io.github.pirut.chunks3.gen.CubeGenerator}) rather than
 * blocking, as vanilla's {@code ServerChunkCache.getChunk} pumps its main thread queue.
 */
final class ServerWait {
    private static final long IDLE_NANOS = 50_000L;

    private ServerWait() {}

    /** Runs {@code poll} (one task a call, false when none ran) until {@code done}; rests briefly when idle. */
    static void await(BooleanSupplier done, BooleanSupplier poll) {
        while (!done.getAsBoolean()) {
            if (!poll.getAsBoolean()) LockSupport.parkNanos(IDLE_NANOS);
        }
    }
}
