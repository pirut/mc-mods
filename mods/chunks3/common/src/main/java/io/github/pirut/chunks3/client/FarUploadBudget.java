package io.github.pirut.chunks3.client;

/**
 * A frame's far mesh uploads: the first always goes, however big, so uploads never stop; after it, another starts only
 * while the deadline lasts and its bytes fit in what is left of the frame's bytes. Eight had to go up first whatever
 * they took, and one big result started just before the deadline ran on past it; a result too big for what is left
 * now waits for the next frame, where it goes first.
 */
final class FarUploadBudget {
    private final long deadline, bytes;
    private long spent;
    private boolean uploaded;

    /** Uploads for {@code nanos} from {@code start} (both from {@link System#nanoTime()}), of at most {@code bytes} after the first. */
    FarUploadBudget(long start, long nanos, long bytes) {
        this.deadline = start + nanos;
        this.bytes = bytes;
    }

    /** Whether an upload of {@code next} bytes may start at {@code now}. */
    boolean mayStart(long now, long next) {
        return !uploaded || now - deadline < 0 && spent + next <= bytes;
    }

    /** An upload of {@code bytes} went up. */
    void spend(long bytes) {
        spent += bytes;
        uploaded = true;
    }

    long spent() { return spent; }
}
