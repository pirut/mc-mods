package io.github.pirut.clamorworks.core.gear;

/**
 * How far a driver's own client may have moved a vehicle. Time earns as much way as the vehicle can go in it, and what is not used is kept for a
 * while: so a line that stutters, and squeezes three seconds into one, is believed, and one that is always a little faster is not. The time is that
 * of a clock on the wall: a server that falls behind doesn't slow its players down.
 */
public final class Leash {
    /** What is believed over the top speed, and how many seconds are kept. */
    public static final double SLACK = 1.2, KEEPS = 3;

    private double left = -1;

    /**
     * Some time has gone by.
     *
     * @param seconds how much, about one
     * @param went    how far it came in that time, in blocks
     * @param top     its top speed, in blocks per second
     * @return false if it can't have gone that far. Then put it back to where it was the last time
     */
    public boolean passes(double seconds, double went, double top) {
        double most = top * SLACK * KEEPS + 2;
        left = left < 0 ? most : Math.min(most, left + top * SLACK * seconds);
        if (went > left) return false;
        left -= went;
        return true;
    }

    /** Somebody else drives now. */
    public void reset() {
        left = -1;
    }
}
