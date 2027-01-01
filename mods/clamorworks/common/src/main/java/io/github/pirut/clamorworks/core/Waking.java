package io.github.pirut.clamorworks.core;

import java.util.SplittableRandom;

/**
 * How awake the Skarn are, 0 to 1. Din that reaches geodes wakes them, and so do time and broken geodes; each bit counts for
 * less the more awake they already are, so the level creeps towards 1 and never gets there.
 */
public final class Waking {
    /** Levels at which the grades Ochre, Cobalt and Obsidian begin. Below the first it is Slate. */
    public static final double[] GRADES = {0.24, 0.52, 0.8};
    /** Din that has to be taken in for any attack at all. */
    public static final double WAVE_MIN = 40;

    private static final double PER_DIN = 1 / 400_000.0, PER_TICK = 1 / 9_000_000.0, PER_GEODE = 0.0015;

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

        /** The same mix, {@code by} times as many (a config setting). A kind that is there stays there, unless {@code by} is 0. */
        public Wave times(double by) {
            return by <= 0 ? new Wave(0, 0, 0, 0, grade) : new Wave(scale(chippers, by), scale(rams, by), scale(lobbers, by), scale(monoliths, by), grade);
        }

        /** At most this many. Chippers stay behind first, then the rest, and the big ones last. */
        public Wave capped(int most) {
            int over = Math.max(0, size() - Math.max(0, most));
            int c = Math.min(chippers, over), l = Math.min(lobbers, over - c), r = Math.min(rams, over - c - l);
            return new Wave(chippers - c, rams - r, lobbers - l, monoliths - Math.min(monoliths, over - c - l - r), grade);
        }

        private static int scale(int n, double by) {
            return n == 0 ? 0 : (int) Math.max(1, Math.round(n * by));
        }
    }

    private static final double CHIPPER = 10, RAM = 34, LOBBER = 27, MONOLITH = 260;

    /**
     * The attack that comes once the nests have taken in {@code absorbed} Din. The level decides the size: 15 to 35 while it is Slate, 90 to
     * 220 half way up, 300 to 600 near the top; more Din than {@link #fill} adds a little. The same numbers always give the same attack, and a
     * higher level or more Din never gives fewer of any kind. Empty below {@link #WAVE_MIN}.
     */
    public Wave wave(double absorbed, long seed) {
        return wave(level, absorbed, seed);
    }

    public static Wave wave(double level, double absorbed, long seed) {
        level = clamp(level);
        if (!(absorbed >= WAVE_MIN)) return new Wave(0, 0, 0, 0, grade(level));
        double heads = (16 + 312 * Math.pow(level, 2.05)) * Math.max(0.9, Math.min(1.25, Math.pow(absorbed / 90, 0.2)));
        return mix(level, heads, new SplittableRandom(seed));
    }

    /** Those that stand idle round a field of {@code geodes} geodes: 50 to 120 for the usual 6 to 20. */
    public static Wave guard(double level, int geodes, long seed) {
        level = clamp(level);
        if (geodes <= 0) return new Wave(0, 0, 0, 0, grade(level));
        return mix(level, Math.min(20, geodes) * 2.1 + Math.min(38.5, 7 * geodes), new SplittableRandom(seed));
    }

    /**
     * Spires of a field of {@code geodes} geodes that has been there for {@code days} days: none in a small young one, up to {@link #SPIRES} in a
     * large old one. More of anything never means fewer.
     */
    public static int spires(double level, int geodes, double days, long seed) {
        if (geodes <= 3) return 0;
        double want = Math.min(20, geodes) * (0.06 + 0.2 * clamp(level)) + Math.min(2.5, Math.max(0, days) / 6);
        return Math.min(SPIRES, some(want * 0.95, new SplittableRandom(seed ^ 0x5917eL)));
    }

    /** The most spires of one field. */
    public static final int SPIRES = 8;

    /** Chippers, and the more awake they are, the more big ones among them (those come on top of {@code heads}): at the end three in ten of all. */
    private static Wave mix(double level, double heads, SplittableRandom r) {
        double rams = 0.22 * ramp(level, 0.12, 0.85), lobbers = 0.17 * ramp(level, 0.3, 0.9), monoliths = 0.035 * ramp(level, 0.55, 1);
        return new Wave(some(heads, r), some(heads * rams, r), some(heads * lobbers, r),
                some(heads * monoliths, r), grade(level));
    }

    /** Din that one attack costs the nests that send it: what they gather before they set out. Grows slower than the attacks do. */
    public double fill() {
        return fill(level);
    }

    public static double fill(double level) {
        return 90 * (1 + 1.5 * clamp(level));
    }

    /** Ticks between two attacks on the same works: about a quarter of an hour at first, under four minutes near the top. */
    public int pause(long seed) {
        return pause(level, seed);
    }

    public static int pause(double level, long seed) {
        double minutes = 15 - 11.5 * Math.pow(clamp(level), 0.7);
        return (int) (minutes * 1200 * (0.85 + 0.3 * new SplittableRandom(seed).nextDouble()));
    }

    /** Rounds up or down by chance, with a die that does not depend on the amount: that keeps waves from shrinking as the level grows. */
    private static int some(double want, SplittableRandom r) {
        double die = r.nextDouble();
        return want <= 0 ? 0 : (int) Math.floor(want + die * 0.999);
    }

    private static double ramp(double v, double from, double to) {
        return clamp((v - from) / (to - from));
    }

    private static double clamp(double v) {
        return v > 0 ? Math.min(1, v) : 0;
    }
}
