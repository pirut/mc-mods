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

    /** The last frame's own time, for what wants it as it was (nothing that sets a budget). */
    long last() { return last; }

    /**
     * The meshes kept queued at the far meshers: {@code target}, but up from {@code previous} by at most
     * {@link #MESH_GROWTH} a tick. Down at once.
     */
    static int meshCap(int previous, int target) {
        return target <= previous ? target : Math.min(target, previous + MESH_GROWTH);
    }
}
