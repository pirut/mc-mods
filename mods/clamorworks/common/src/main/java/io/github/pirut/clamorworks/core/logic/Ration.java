package io.github.pirut.clamorworks.core.logic;

/** How much of an ingredient a chest should ask for, so the machine beside it never waits for the next delivery. */
public final class Ration {
    /** Ticks a machine should be able to go on with what is there: a drone takes its time. */
    private static final int LASTS = 600;
    private static final int FEWEST = 3, MOST = 64;
    /** Stacks of one ingredient at most, whatever the recipe is. */
    private static final int STACKS = 4;

    /** Rounds of a recipe that takes {@code ticks} at speed 1, for a machine of that speed. */
    public static int rounds(int ticks, double speed) {
        double n = Math.ceil(LASTS * Math.max(0, speed) / Math.max(1, ticks));
        return (int) Math.max(FEWEST, Math.min(MOST, n));
    }

    /** What to ask for of an ingredient that takes {@code count} a round and stacks to {@code stack}: never less than one round. */
    public static int amount(int count, int rounds, int stack) {
        long all = (long) Math.max(1, count) * Math.max(1, rounds);
        return (int) Math.max(count, Math.min(all, (long) STACKS * Math.max(1, stack)));
    }

    private Ration() {}
}
