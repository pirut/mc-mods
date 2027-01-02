package io.github.pirut.clamorworks.core;

import java.util.SplittableRandom;

/**
 * How awake the Skarn are, 0 to 1. Din that reaches nests wakes them, and so do time and broken geodes; each bit counts for
 * less the more awake they already are, so the level creeps towards 1 and never gets there.
 *
 * <p>A nest that hears works twice as well does not wake twice as fast, and what was heard stays in mind for hours. So a game goes much the
 * same way whether the nearest nests lie 300 blocks off or 450, on bare land or in woods, and a pause in building changes little. What these
 * numbers add up to over a day of play is written down, and checked, in {@link Growth}.
 */
public final class Waking {
    /** Levels at which the grades Clay, Chalk and Obsidian begin. Below the first it is Slate. */
    public static final double[] GRADES = {0.24, 0.52, 0.8};
    /** Din that has to be taken in for any attack at all. */
    public static final double WAVE_MIN = 40;

    private static final double PER_DIN = 1 / 400_000.0, PER_TICK = 1 / 9_000_000.0, PER_GEODE = 0.0015;
    /** What a nest takes in each second where it is this loud, and how that grows with the noise: sixteen times as loud, twice as much. */
    private static final double FEELS = 2.7, GROWS = 0.25;
    /** How much of what a nest takes in goes into its next attack. */
    private static final double FILLS = 0.18;
    /** Seconds after which noise that has stopped is half forgotten. */
    private static final double LINGERS = 3 * 3600;
    /** A nest stirs where it is at least this loud; in the first days of a world they sleep deeper. Ticks of those days. */
    private static final double WAKES_AT = 5, WAKES_AT_FIRST = 12, FIRST_DAYS = 12 * 24_000;

    /** 0..1. Plain so it can be saved and set. */
    public double level;
    /** The most any nest takes in, as they remember it. */
    public double unrest;

    public Waking() {}

    public Waking(double level) {
        this.level = clamp(level);
    }

    /** How loud it has to be at a nest for it to stir, {@code ticks} after the world began. */
    public static double wakesAt(double ticks) {
        return ticks < FIRST_DAYS ? WAKES_AT_FIRST : WAKES_AT;
    }

    /**
     * The same for the Cinder Skarn, for whom an echo is nothing new: they stir from so much on at any time, and take in only a part of what the others would.
     * Noise reaches them so well that they would be wide awake within an evening.
     */
    public static final double WAKES_AT_BELOW = 12, DULL = 0.5;

    public static double wakesAt(double ticks, boolean nether) {
        return nether ? WAKES_AT_BELOW : wakesAt(ticks);
    }

    public static double feels(double loud, boolean nether) {
        return nether ? DULL * feels(loud) : feels(loud);
    }

    /** What a nest takes in, in each second of this much noise, if it is loud enough for it to stir. */
    public static double feels(double loud) {
        return loud > 0 ? FEELS * Math.pow(loud, GROWS) : 0;
    }

    /** How much fuller a nest gets by what it took in; see {@link #fill}. */
    public static double fills(double felt) {
        return felt * FILLS;
    }

    /** Time goes by, in which the nest that heard most took in {@code felt} a second; 0 if all was quiet. */
    public void stir(double felt, double seconds) {
        unrest = Math.max(unrest * Math.pow(0.5, seconds / LINGERS), felt > 0 ? felt : 0);
        heard(unrest * seconds);
    }

    /** So much was taken in. */
    public void heard(double din) {
        rise(din * PER_DIN);
    }

    public void timePassed(double ticks) {
        rise(ticks * PER_TICK);
    }

    public void geodeBroken() {
        rise(PER_GEODE);
    }

    /** Solves dL = (1-L^2) da exactly, so many small steps and one large one end at the same level. */
    private void rise(double by) {
        if (!(by > 0)) return;
        double l = clamp(level), more = Math.tanh(by);
        level = clamp((l + more) / (1 + l * more));
    }

    /** 0 Slate, 1 Clay, 2 Chalk, 3 Obsidian. */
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
        double heads = (16 + 312 * Math.pow(level, 1.85)) * Math.max(0.9, Math.min(1.25, Math.pow(absorbed / 90, 0.2)));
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
        return 90 * (1 + clamp(level));
    }

    /** Ticks from one attack on the same works to the next: nine minutes at first, under two near the top. */
    public int pause(long seed) {
        return pause(level, seed);
    }

    public static int pause(double level, long seed) {
        double minutes = 9 - 7.4 * Math.pow(clamp(level), 0.6);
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
