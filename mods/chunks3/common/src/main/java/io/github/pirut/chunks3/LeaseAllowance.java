package io.github.pirut.chunks3;

/**
 * How many lease cubes a world may ask the workers for this tick, shared by every lease, whether newly made or waiting:
 * up to {@link #PER_TICK}, less as the pending requests fill, but never under {@link #MINIMUM}, so a lease keeps moving
 * however busy the players keep the workers. The players' own pass takes the rest, up to the pending cap. Owner thread.
 */
final class LeaseAllowance {
    /** Most lease cubes asked for in one tick. */
    static final int PER_TICK = 64;
    /** Lease cubes asked for each tick however full the pending requests are. */
    static final int MINIMUM = 16;

    private final int maxPending;
    private int left;

    LeaseAllowance(int maxPending) {
        this.maxPending = maxPending;
        this.left = PER_TICK;
    }

    /** A new tick, with {@code pending} requests out. */
    void reset(int pending) { left = Math.max(MINIMUM, Math.min(PER_TICK, maxPending - pending)); }

    /** Takes one request from this tick's allowance; false when it is spent. */
    boolean take() {
        if (left <= 0) return false;
        left--;
        return true;
    }

    int left() { return left; }
}
