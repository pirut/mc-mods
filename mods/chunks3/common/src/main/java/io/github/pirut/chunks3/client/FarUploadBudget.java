package io.github.pirut.chunks3.client;

import java.util.Queue;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.ToLongFunction;
import javax.annotation.Nullable;

/**
 * A frame's far mesh results taken off the queue. Every result taken counts against the deadline, whatever it is: a
 * real upload, an empty mesh, a failed one, or one thrown away because its column went or was sent again. Thrown-away
 * and empty ones cost little each, but after a zoom or an eviction hundreds of them came at once, and each still frees
 * buffers and may set the walk going again.
 *
 * <p>Each frame still makes progress: the first result taken always goes, and so does the first real upload (one with
 * bytes), however late, so a real mesh behind a backlog of empty results goes within a frame or two. A result with no
 * bytes never uses up that first upload. After it, an upload starts only while the deadline lasts and its bytes fit
 * in what is left of the frame's bytes: eight had to go up first whatever they took, and one big result started just
 * before the deadline ran on past it. A result too big for what is left waits for the next frame, where it goes first.
 */
final class FarUploadBudget {
    private final long deadline, bytes;
    private long spent;
    /** Whether anything was taken this frame, and whether a real upload (with bytes) went. */
    private boolean started, uploaded;

    /** Uploads for {@code nanos} from {@code start} (both from {@link System#nanoTime()}), of at most {@code bytes} after the first. */
    FarUploadBudget(long start, long nanos, long bytes) {
        this.deadline = start + nanos;
        this.bytes = bytes;
    }

    /** Whether a result of {@code next} bytes (0 for one with nothing to upload) may be taken at {@code now}. */
    boolean mayStart(long now, long next) {
        boolean inTime = now - deadline < 0;
        if (next <= 0) return !started || inTime;
        return !uploaded || inTime && spent + next <= bytes;
    }

    /** A result of {@code bytes} was taken: uploaded, or with 0, thrown away or empty. */
    void spend(long bytes) {
        started = true;
        if (bytes <= 0) return;
        spent += bytes;
        uploaded = true;
    }

    long spent() { return spent; }

    /**
     * Takes results off {@code queue} while {@code budget} lets them go, or all of them with no budget (a flawless
     * frame): {@code bytes} says what each would upload (0 for one to throw away or with nothing in it) and
     * {@code take} does it. Only the caller takes from the queue, so the one looked at is the one taken. Returns how
     * many were taken.
     */
    static <T> int drain(Queue<T> queue, @Nullable FarUploadBudget budget, LongSupplier clock, ToLongFunction<T> bytes, Consumer<T> take) {
        int n = 0;
        for (T result; (result = queue.peek()) != null; n++) {
            long size = bytes.applyAsLong(result);
            if (budget != null && !budget.mayStart(clock.getAsLong(), size)) break;
            queue.poll();
            take.accept(result);
            if (budget != null) budget.spend(size);
        }
        return n;
    }
    /** A fence can release hundreds of ranges at once. Resume at this cursor next frame
     * instead of draining them all ahead of the first upload. Only signaled batches enter. */
    static int release(java.util.List<Runnable> callbacks, int first, long deadline, LongSupplier clock) {
        while (first < callbacks.size() && clock.getAsLong() < deadline) callbacks.get(first++).run();
        return first;
    }

}
