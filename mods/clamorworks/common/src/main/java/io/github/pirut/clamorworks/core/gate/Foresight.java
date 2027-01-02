package io.github.pirut.clamorworks.core.gate;

/**
 * How long a gate keeps the land on its other side loaded for somebody who only stands near it. It is there before they walk in, as a rule; but who
 * stays, or sends something round and round past the gate, must not get land that works on without anybody in it. So there are only so many ticks of it,
 * and they come back while nobody is near. Who does go through is never held up by this: then the land is loaded for the trip, which has its price.
 */
public final class Foresight {
    /** Ticks one call keeps the land for; the ticks there are; and how many come back in a tick without anybody near. */
    public static final int KEEP = 100;
    static final double MOST = 300, BACK = 0.2;

    private double left = MOST;
    private long until = Long.MIN_VALUE;

    /** Asks for {@link #KEEP} ticks from now. Only what comes on top of the last ones counts. False: no more for now. */
    public boolean use(long now) {
        double more = until <= now ? KEEP : now + KEEP - until;
        if (more > left) return false;
        left -= Math.max(0, more);
        until = Math.max(until, now + KEEP);
        return true;
    }

    /** Once a tick while nobody is near. */
    public void rest() {
        left = Math.min(MOST, left + BACK);
    }
}
