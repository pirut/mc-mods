package io.github.pirut.clamorworks.core.gear;

/**
 * Keeps the pace of a gun on both sides. The server fires by its own clock while it believes the trigger is held, so a late or lost message
 * costs nothing but a moment, and a client can't fire any faster by asking more often.
 */
public final class Trigger {
    /** Without news for this long the trigger counts as let go. */
    public static final int STALE = 30;

    private boolean held, owed;
    private double cool;
    private int quiet;

    /** Pulled, or still pulled: call it again now and then while it is held. */
    public void press() {
        if (!held) owed = true;
        held = true;
        quiet = 0;
    }

    /** A pull shorter than a tick still fires once. */
    public void release() {
        held = false;
    }

    public boolean held() {
        return held;
    }

    /** True while there is a shot to come. */
    public boolean wants() {
        return held || owed;
    }

    public void drop() {
        held = owed = false;
    }

    /**
     * One tick. Returns how many shots leave now (almost always 0 or 1).
     *
     * @param every ticks between shots
     * @param rate 1 is the plain pace, 1.5 half as fast again
     */
    public int tick(double every, double rate) {
        if (held && ++quiet > STALE) held = false;
        double gap = Math.max(0.25, every / Math.max(0.05, rate));
        if (cool > 0) cool -= 1;
        int n = 0;
        while (cool <= 1e-9 && (held || owed) && n < 4) {
            owed = false;
            cool += gap;
            n++;
        }
        // Time that was not used isn't saved up
        if (!held && !owed && cool < 0) cool = 0;
        return n;
    }

    /** There was nothing to fire: try again in a while. */
    public void dry(int ticks) {
        cool = Math.max(cool, ticks);
        owed = false;
    }
}
