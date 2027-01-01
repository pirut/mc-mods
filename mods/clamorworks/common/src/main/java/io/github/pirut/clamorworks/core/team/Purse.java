package io.github.pirut.clamorworks.core.team;

/** How often somebody may do something: a few times at once, and from then on once every so many ticks. */
public final class Purse {
    private final int most, every;
    /** When all of it is there again. */
    private long full = Long.MIN_VALUE;

    /** @param most how often in a row. @param every ticks until there is one more */
    public Purse(int most, int every) {
        this.most = most;
        this.every = every;
    }

    /** Ticks until it may be done again; 0 if it may be now. */
    public long until(long now) {
        return full(now) ? 0 : Math.max(0, full - now - (long) (most - 1) * every);
    }

    /** Does it once, if it may be done now. */
    public boolean take(long now) {
        if (until(now) > 0) return false;
        full = (full(now) ? now : full) + every;
        return true;
    }

    /** Nothing has been done for so long that it is as good as new. */
    public boolean full(long now) {
        return full <= now;
    }
}
