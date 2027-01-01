package io.github.pirut.clamorworks.core;

import java.util.SplittableRandom;

/**
 * How awake the Skarn are, 0 to 1. Din that reaches geodes wakes them, and so do time and broken geodes; each bit counts for
 * less the more awake they already are, so the level creeps towards 1 and never gets there.
 */
public final class Waking {
    /** Levels at which the grades Ochre, Cobalt and Obsidian begin. Below the first it is Slate. */
    public static final double[] GRADES = {0.24, 0.52, 0.8};
    /** Din a geode has to take in for the smallest group. */
    public static final double WAVE_MIN = 40;

    private static final double PER_DIN = 1 / 260_000.0, PER_TICK = 1 / 9_000_000.0, PER_GEODE = 0.006;

    /** 0..1. Plain so it can be saved and set. */
    public double level;

    public Waking() {}

    public Waking(double level) {
        this.level = clamp(level);
    }

    /** Din that a geode took in (see {@link DinField#absorb}). */
    public void heard(double din) {
        rise(din * PER_DIN);
    }

    public void timePassed(double ticks) {
        rise(ticks * PER_TICK);
    }

    public void geodeBroken() {
        rise(PER_GEODE);
    }

    /** Solves dL = (1-L)^2 da exactly, so many small steps and one large one end at the same level. */
    private void rise(double by) {
        if (!(by > 0)) return;
        double left = 1 - clamp(level);
        level = clamp(1 - left / (1 + left * by));
    }

    /** 0 Slate, 1 Ochre, 2 Cobalt, 3 Obsidian. */
    public int grade() {
        return grade(level);
    }

    public static int grade(double level) {
        int g = 0;
        while (g < GRADES.length && level >= GRADES[g]) g++;
        return g;
    }

    /** Who comes, all of one grade. */
    public record Wave(int chippers, int rams, int lobbers, int monoliths, int grade) {
        public int size() {
            return chippers + rams + lobbers + monoliths;
        }

        /** Rough strength, to compare waves. */
        public double might() {
            return (chippers * CHIPPER + rams * RAM + lobbers * LOBBER + monoliths * MONOLITH) * (1 + 0.8 * grade);
        }
    }

    private static final double CHIPPER = 10, RAM = 34, LOBBER = 27, MONOLITH = 260;

    /**
     * The group a geode sends out after taking in {@code absorbed} Din. The same numbers always give the same group, and a higher
     * level or more Din never gives fewer of any kind. Empty below {@link #WAVE_MIN}.
     */
    public Wave wave(double absorbed, long seed) {
        return wave(level, absorbed, seed);
    }

    public static Wave wave(double level, double absorbed, long seed) {
        level = clamp(level);
        if (!(absorbed >= WAVE_MIN)) return new Wave(0, 0, 0, 0, grade(level));
        SplittableRandom r = new SplittableRandom(seed);
        // More Din than a geode's fill helps less and less.
        double budget = 90 * Math.pow(absorbed / 90, 0.8) * (0.7 + 2.3 * level);
        int chippers = 1 + some(0.55 * budget / CHIPPER, r, 26);
        int rams = some(0.34 * ramp(level, 0.14, 0.45) * budget / RAM, r, 12);
        int lobbers = some(0.3 * ramp(level, 0.34, 0.7) * budget / LOBBER, r, 12);
        int monoliths = some(0.5 * ramp(level, 0.68, 0.95) * budget / MONOLITH, r, 3);
        return new Wave(chippers, rams, lobbers, monoliths, grade(level));
    }

    /** Rounds up or down by chance, with a die that does not depend on the amount: that keeps waves from shrinking as the level grows. */
    private static int some(double want, SplittableRandom r, int max) {
        double die = r.nextDouble();
        return want <= 0 ? 0 : (int) Math.min(max, Math.floor(want + die * 0.999));
    }

    private static double ramp(double v, double from, double to) {
        return clamp((v - from) / (to - from));
    }

    private static double clamp(double v) {
        return v > 0 ? Math.min(1, v) : 0;
    }
}
