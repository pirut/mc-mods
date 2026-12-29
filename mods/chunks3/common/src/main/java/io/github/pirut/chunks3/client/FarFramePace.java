package io.github.pirut.chunks3.client;

/**
 * The frame time far terrain's budgets go by. The last frame alone was what they read, so one slow frame (a hitch, a
 * stall while a zoom asked for thousands of columns) gave the next an upload deadline of an eighth of it, up to 125
 * ms, and let the meshers' queue jump to 2,048 at once; their results then landed in a few frames, which were slow in
 * turn. Here each frame counts as the shorter of it and the one before ({@link CubeWorkBudget#pace}), at most
 * {@link #MOST}, and goes into an average that moves an {@value #SMOOTHING}th of the way to it a frame: a frame rate
 * that stays low is followed within a second or two, a hitch hardly at all. Render thread only.
 */
final class FarFramePace {
    /** Where the average starts, about 60 frames a second, and the most one frame counts as. */
    static final long START = 16_000_000L, MOST = 250_000_000L;
    static final int SMOOTHING = 8;
    /** The most the meshers' queue (see {@link #meshCap}) grows by in a tick. */
    static final int MESH_GROWTH = 128;

    private long last = START, previous = START, smoothed = START;

    /** Counts a frame that took {@code nanos}. */
    void frame(long nanos) {
        previous = last;
        last = Math.clamp(nanos, 0, 1_000_000_000L);
        long paced = Math.min(CubeWorkBudget.pace(last, previous), MOST);
        smoothed += (paced - smoothed) / SMOOTHING;
    }

    /** The smoothed frame time, in nanoseconds. */
    long smoothed() { return smoothed; }

    /**
     * A slow driver can spend the whole normal deadline synchronizing the first
     * write, then leave hundreds of completed meshes waiting. Allow up to 1/8 of
     * sustained slow frames while the queue is at least half full. A single hitch
     * cannot engage it and one fast frame immediately restores the normal budget.
     * The byte limit and the deadlines between upload slices still apply.
     */
    long uploadNanos(long normal, int pending, int capacity) {
        if (pending < capacity / 2 || capacity <= 0) return normal;
        long sustained = Math.min(smoothed, Math.min(last, previous));
        if (sustained < 48_000_000L) return normal;
        return Math.max(normal, sustained / 8);
    }

    /** The frame time the far upload bytes are given for, 60 frames a second (see {@link #uploadBytes}). */
    static final long FRAME_60 = 16_666_667L;

    /**
     * A frame's far upload bytes after its first: {@code per60} for a frame at 60 frames a second, as many more as the
     * smoothed frame time is longer, so the bytes a second stay the same at a lower frame rate (a fixed share was
     * a third as many at 20 frames a second as at 60); never under a sixteenth of {@code per60}.
     */
    static long uploadBytes(long per60, long smoothed) {
        return Math.max(per60 / 16, (long) (per60 * (double) smoothed / FRAME_60));
    }

    /**
     * The meshes kept queued at the far meshers: {@code target}, but up from {@code previous} by at most
     * {@link #MESH_GROWTH} a tick. Down at once.
     */
    static int meshCap(int previous, int target) {
        return target <= previous ? target : Math.min(target, previous + MESH_GROWTH);
    }

    /** The meshes {@link #meshCap} grows toward: one a mesher thread a smoothed millisecond, {@code floor} to 2,048. */
    static int meshTarget(long smoothed, int threads, int floor) {
        return Math.max(floor, (int) Math.min(2048, smoothed / 1_000_000L * threads));
    }
}
