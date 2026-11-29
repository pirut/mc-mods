package io.github.pirut.chunks3;

/**
 * How many lease cubes a world may ask the workers for this tick, shared by every lease, whether newly made or waiting:
 * up to {@link #PER_TICK}, less as the pending requests fill, and never past the pending cap. The players' own pass
 * stops {@link #RESERVED} short of the cap, so those slots are the leases' however busy players keep the workers, and
 * the total never passes the cap. Owner thread.
 */
final class LeaseAllowance {
    /** Most lease cubes asked for in one tick. */
    static final int PER_TICK = 64;
    /** Pending slots the players' pass leaves to leases. */
    static final int RESERVED = 16;

    private final int maxPending;
    private int left;

    LeaseAllowance(int maxPending) {
        this.maxPending = maxPending;
        this.left = PER_TICK;
    }

    /** A new tick, with {@code pending} requests out. */
    void reset(int pending) { left = Math.min(PER_TICK, Math.max(0, maxPending - pending)); }

    /** Whether one more lease cube may go out with {@code pending} requests out: from the allowance, and under the cap. */
    boolean mayAsk(int pending) { return left > 0 && pending < maxPending; }

    /** Takes one request from this tick's allowance; false when it is spent. */
    boolean take() {
        if (left <= 0) return false;
        left--;
        return true;
    }

    /** Pending requests the players' pass may fill up to. */
    static int playerCap(int maxPending) { return maxPending - RESERVED; }

    int left() { return left; }
}
