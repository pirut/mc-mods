package io.github.pirut.clamorworks.core.choir;

/**
 * The sums of a Howler: how noise fills it, when a full one is worth a shout, which way, and what the shout does to whom. What it takes out of the
 * land it gives back, and a little more, in one moment.
 */
public final class Howl {
    /** Noise in its chunk below which it hears nothing worth keeping, and from which it can't fill any faster. */
    public static final double LEAST = 6, LOUD = 600;
    /** Seconds to fill at those two. */
    public static final double SLOWEST = 60, FASTEST = 5;
    /** Noise it takes out of the land for one full breath, and what one shout puts back. */
    public static final double DRINKS = 90, SHOUTS = 120;
    /** Power a tick while it fills or turns. */
    public static final double POWER = 8;
    /** Blocks it reaches, and half the width of its cone in degrees. */
    public static final double RANGE = 18, HALF = 32;
    /** Damage in front of the mouth, before research. */
    public static final double DAMAGE = 18;
    private static final double BEND = Math.log(SLOWEST / FASTEST) / Math.log(LOUD / LEAST);

    /** Seconds until an empty one is full where it is this loud; infinite where it is too quiet. Twice the noise is always the same step up. */
    public static double seconds(double din) {
        if (!(din >= LEAST)) return Double.POSITIVE_INFINITY;
        return din >= LOUD ? FASTEST : SLOWEST * Math.pow(din / LEAST, -BEND);
    }

    /** What part of a breath it draws in a tick, {@code power} 0..1 of what it wants. */
    public static double draws(double din, double power) {
        return din >= LEAST ? Math.max(0, Math.min(1, power)) / (seconds(din) * 20) : 0;
    }

    /** How a shout takes different bodies. Light ones break, heavy ones fall over, the giant hardly looks round. */
    public enum Body {
        //     harm  push  lies
        SMALL (1.6,  4.5,  50),
        THROWER(1.2, 4.0,  50),
        HEAVY (1.0,  3.5,  40),
        HUGE  (0.5,  0.6,  12),
        ROOTED(0.5,  0,    0),
        GIANT (0.35, 0,    0);

        /** What of the damage it takes; blocks it is thrown; ticks it lies there. */
        public final double harm, push;
        public final int lies;

        Body(double harm, double push, int lies) {
            this.harm = harm;
            this.push = push;
            this.lies = lies;
        }
    }

    /** What is left of a shout at a distance: all of it over the first half of its way, half of it at the end, 0 beyond. */
    public static double force(double distance, double range) {
        if (distance > range) return 0;
        double t = Math.max(0, distance / range * 2 - 1);
        return 1 - 0.5 * t;
    }

    /** Damage to a body, {@code bonus} being what research adds (0.1 for a tenth). */
    public static double damage(Body body, double distance, double range, double bonus) {
        return DAMAGE * body.harm * force(distance, range) * (1 + Math.max(0, bonus));
    }

    /** Ticks a body is thrown for, and how far it goes in each of them: never so far that it could pass through a wall. */
    public static final int THROWN = 6;

    public static double pace(Body body, double force) {
        return body.push * force / THROWN;
    }

    /** So many of them make a pack. */
    public static final int PACK = 6;
    /** Who comes so near is reason enough; who has stood in front of it for so many ticks as well. */
    public static final double CLOSE = 7;
    public static final int PATIENCE = 60;

    /**
     * Whether a full breath should go out now: at a pack, at stones in the air, at somebody close by, or because nobody better has come for a while.
     *
     * @param bodies  in its cone. @param shards flying, in its cone
     * @param nearest blocks to the nearest of them. @param waited ticks there has been anybody at all
     */
    public static boolean worth(int bodies, int shards, double nearest, int waited) {
        return bodies >= PACK || shards >= 3 || bodies > 0 && (nearest <= CLOSE || waited >= PATIENCE);
    }

    private static final int PARTS = 36;

    /**
     * The direction with most of them in one cone, near ones counting for more. Angles are degrees, any turn.
     *
     * @param angle where each one is. @param far how many blocks off. @param n how many there are
     * @return degrees, or NaN with nobody there
     */
    public static double aim(double[] angle, double[] far, int n) {
        double[] weight = new double[PARTS], x = new double[PARTS], z = new double[PARTS];
        for (int i = 0; i < n; i++) {
            int p = part(angle[i]);
            double w = 1 / (4 + Math.max(0, far[i]));
            weight[p] += w;
            x[p] += Math.cos(Math.toRadians(angle[i])) * w;
            z[p] += Math.sin(Math.toRadians(angle[i])) * w;
        }
        int wide = (int) (HALF / (360.0 / PARTS)), best = -1;
        double most = 0;
        for (int p = 0; p < PARTS; p++) {
            double sum = 0;
            for (int k = -wide; k <= wide; k++) sum += weight[Math.floorMod(p + k, PARTS)];
            if (sum <= most + 1e-12) continue;
            most = sum;
            best = p;
        }
        if (best < 0) return Double.NaN;
        // The middle of those in it, not of the part
        double sx = 0, sz = 0;
        for (int k = -wide; k <= wide; k++) {
            sx += x[Math.floorMod(best + k, PARTS)];
            sz += z[Math.floorMod(best + k, PARTS)];
        }
        return Math.toDegrees(Math.atan2(sz, sx));
    }

    private static int part(double angle) {
        return Math.floorMod((int) Math.floor(angle / (360.0 / PARTS)), PARTS);
    }

    /** Degrees between two directions, 0 to 180. */
    public static double apart(double a, double b) {
        double d = Math.abs(a - b) % 360;
        return d > 180 ? 360 - d : d;
    }

    /**
     * How far the shout gets each way: a few looks for walls do for everybody in the cone, however many there are.
     */
    public static final class Fan {
        /** Looks across and up. */
        public static final int ACROSS = 13, UP = 3;
        private final double[] far = new double[ACROSS * UP];

        /** The direction of a look: degrees aside of the middle, and up from it. */
        public static double aside(int i) {
            return -HALF + 2 * HALF * (i % ACROSS) / (ACROSS - 1);
        }

        public static double up(int i) {
            return (i / ACROSS - 1) * 14;
        }

        public void set(int i, double blocks) {
            far[i] = blocks;
        }

        /** Whether it gets to something {@code distance} blocks off in this direction. Sound comes round an edge a little. */
        public boolean reaches(double aside, double up, double distance) {
            int a = (int) Math.round((aside + HALF) / (2 * HALF) * (ACROSS - 1)), u = (int) Math.round(up / 14) + 1;
            a = Math.max(0, Math.min(ACROSS - 1, a));
            u = Math.max(0, Math.min(UP - 1, u));
            for (int k = Math.max(0, a - 1); k <= Math.min(ACROSS - 1, a + 1); k++) if (far[u * ACROSS + k] + 1.5 >= distance) return true;
            return false;
        }
    }

    private Howl() {}
}
