package io.github.pirut.clamorworks.core.echo;

/**
 * The numbers of the Nether, where sound comes back. An echo chamber lives on it: the louder it is around it, the faster it works, and the
 * more the rock hears of it.
 */
public final class Echo {
    /** Slowest and fastest a chamber goes, against its recipes' own time. */
    public static final double SLOWEST = 0.25, FASTEST = 4;
    /** Noise of a chunk up to which it is as good as silent, and from which a chamber can't go any faster. */
    public static final double SILENT = 8, FULL = 1000;
    private static final double STEPS = Math.log(FASTEST / SLOWEST), SPAN = Math.log(FULL / SILENT);

    /** Lava a pump gets out of a lake each tick: in the Nether, and anywhere else, where it is cooler and thicker. */
    public static final double LAVA_NETHER = 12, LAVA_ELSEWHERE = 2;
    /** So many blocks of still lava near the pump make a lake, which never runs dry. */
    public static final int LAKE = 12;
    /** Ancient lodes give one piece where others give this many. */
    public static final int ANCIENT_TOIL = 16;

    /** Noise a hush post swallows for one crystal. */
    public static final double DIN_PER_CRYSTAL = 16_000;
    /** Chunks a hush post reaches to each side of its own. */
    public static final int HUSH_REACH = 1;

    /**
     * How fast a chamber works with this much noise around it, times its own speed. Every doubling of the noise is the same step up, so the
     * first drill does more for it than the tenth. Only the Nether echoes: anywhere else it is as slow as in silence.
     */
    public static double pace(double din, boolean nether) {
        if (!nether || din <= SILENT) return SLOWEST;
        return din >= FULL ? FASTEST : SLOWEST * Math.exp(STEPS * Math.log(din / SILENT) / SPAN);
    }

    /** The noise it takes for a pace: the other way round. */
    public static double din(double pace) {
        if (pace <= SLOWEST) return 0;
        return SILENT * Math.exp(SPAN * Math.log(Math.min(FASTEST, pace) / SLOWEST) / STEPS);
    }

    /** Blocks around a dynamo in which another one listens to the same noise: then they share it. */
    public static final int DYNAMO_APART = 24;

    /**
     * How much of its full output a dynamo makes with this much noise around it, 0 to 1, in any land: less than the noise grows, so that a second
     * loud yard is worth more than one twice as loud. {@code listeners} is how many dynamos there are close together, itself among them.
     */
    public static double hum(double din, int listeners) {
        return din <= 0 ? 0 : Math.pow(Math.min(1, din / FULL), 0.6) / Math.max(1, listeners);
    }

    /** The noise one dynamo alone needs for this much of its output: the other way round. */
    public static double hums(double share) {
        return FULL * Math.pow(Math.max(0, Math.min(1, share)), 1 / 0.6);
    }

    private Echo() {}
}
