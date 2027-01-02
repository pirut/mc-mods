package io.github.pirut.clamorworks.core;

/** How much a loader arm takes at a swing, and when it stops waiting for more. */
public final class Hand {
    /** No arm stands over what it takes from for longer than this, however steadily things trickle in. In ticks. */
    public static final int LONGEST = 30;

    /** @param base what it takes without research. @param more what every step of {@link TechTree#ARM_LOAD} adds */
    public static int size(int base, int more, double steps) {
        return base + more * (int) Math.max(0, Math.round(steps));
    }

    /**
     * Whether an arm with something in its hand swings now.
     *
     * @param goal  the most it wants: its hand, a full stack or the room there is, whichever is least
     * @param quiet ticks since something last came
     * @param patience how long that may be
     * @param waited ticks since it took the first piece
     */
    public static boolean full(int has, int goal, int quiet, int patience, int waited) {
        return has >= goal || quiet >= patience || waited >= LONGEST;
    }

    private Hand() {}
}
