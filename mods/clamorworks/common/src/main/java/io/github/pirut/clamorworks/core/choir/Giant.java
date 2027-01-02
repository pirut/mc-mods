package io.github.pirut.clamorworks.core.choir;

import java.util.SplittableRandom;

/**
 * What the Colossus does next, and when its blows land. It knows nothing of the world but what an {@link Eye} tells it. Everything it does is
 * announced: a lifted foot, an arm drawn back, seven pipes that light up one after the other. And between two blows there is always time to answer.
 */
public final class Giant {
    /** Times in ticks, as the art has them: how long, and from when to when it hurts. */
    public enum Move {
        WALK(0, 0, 0),
        STOMP(56, 30, 30), SWEEP(64, 34, 42), RAIN(100, 32, 32), ROAR(80, 40, 68),
        /** Down on one knee: the moment to hit it. */
        STAGGER(80, 12, 68),
        /** Comes apart, and puts itself together somewhere else. */
        SINK(40, 40, 40), GATHER(60, 60, 60),
        RISE(120, 50, 90), DEATH(140, 72, 72);

        public final int length, from, to;

        Move(int length, int from, int to) {
            this.length = length;
            this.from = from;
            this.to = to;
        }

        public boolean strikes() {
            return this == STOMP || this == SWEEP || this == RAIN || this == ROAR;
        }
    }

    /** What it sees this moment. */
    public static final class Eye {
        /** Blocks from its side to whom it is after, flat; infinite if there is nobody. Degrees off the way it looks. */
        public double gap = Double.POSITIVE_INFINITY, aside;
        /** They are so far above or below that neither foot nor arm gets there. */
        public boolean high;
        /** It has been trying to get nearer, and isn't. */
        public boolean stuck;
        /** Turrets that could shoot at it. */
        public int turrets;
        /** Somebody hurts it from farther off than it can see. */
        public boolean shelled;
    }

    /** Blocks from its side: under its foot, within its arm, and as far as it rains. */
    public static final double STOMPS = 5, SWEEPS = 8, RAINS = 72;
    /** Blocks it walks in a tick, in each phase: the last is as fast as a person walks without running. */
    private static final double[] PACE = {0.094, 0.11, 0.135};
    /** Ticks between the end of one blow and the next. */
    private static final int[] REST = {28, 20, 14};
    private static final int[] RAIN_EVERY = {320, 220, 170}, ROAR_EVERY = {0, 640, 480};
    /** Ticks a roar turns turrets off, and so many of them make it want to. */
    public static final int DEAF = 120, TOO_MANY = 3;
    /** Ticks without getting any nearer after which it goes another way, and how long it then leaves that be. */
    private static final int GIVES_UP = 120, SINKS_EVERY = 400;

    private final SplittableRandom random;
    private Move move = Move.WALK, last = Move.WALK;
    private int at, rest, rainIn = 100, roarIn = 200, sinkIn = 200, stuck, again, phase = 1;

    public Giant(long seed) {
        random = new SplittableRandom(seed);
    }

    public Move move() {
        return move;
    }

    /** Ticks into it. */
    public int at() {
        return at;
    }

    public int phase() {
        return phase;
    }

    /** As it was saved: nobody kneels twice for the same phase. */
    public void phase(int phase) {
        this.phase = Math.max(1, Math.min(3, phase));
    }

    public double pace() {
        return PACE[phase - 1];
    }

    public boolean kneels() {
        return move == Move.STAGGER && at >= Move.STAGGER.from && at <= Move.STAGGER.to;
    }

    /** Whether the blow lands in this very tick; for those that last, in each of them. */
    public boolean lands() {
        return move.strikes() && at >= move.from && at <= move.to;
    }

    /** Starts something at once, whatever it was doing. */
    public void begin(Move m) {
        last = move == Move.WALK ? last : move;
        move = m;
        at = 0;
        // Rain or a roar in between doesn't bring it any nearer
        if (m != Move.WALK && m != Move.RAIN && m != Move.ROAR) stuck = 0;
    }

    /**
     * One tick.
     *
     * @param phase what its health says: see {@link Hide#phase}
     * @return true in the tick in which something new begins
     */
    public boolean tick(Eye eye, int phase) {
        if (rainIn > 0) rainIn--;
        if (roarIn > 0) roarIn--;
        if (sinkIn > 0) sinkIn--;
        if (move == Move.DEATH) {
            at = Math.min(at + 1, move.length);
            return false;
        }
        if (phase > this.phase && move != Move.SINK && move != Move.GATHER && move != Move.RISE) {
            // Not in the middle of something: the blow it was at is never struck
            this.phase = phase;
            rainIn = Math.min(rainIn, 30);
            roarIn = Math.min(roarIn, 90);
            begin(Move.STAGGER);
            return true;
        }
        if (move != Move.WALK) {
            if (++at < move.length) return false;
            Move done = move;
            begin(done == Move.SINK ? Move.GATHER : Move.WALK);
            rest = done == Move.SINK ? 0 : done.strikes() ? REST[this.phase - 1] : 10;
            return true;
        }
        at++;
        stuck = eye.stuck ? stuck + 1 : Math.max(0, stuck - 2);
        if (rest > 0) {
            rest--;
            return false;
        }
        Move m = choose(eye);
        if (m == Move.WALK) return false;
        again = m == last ? again + 1 : 0;
        begin(m);
        last = m;
        if (m == Move.RAIN) rainIn = RAIN_EVERY[this.phase - 1];
        if (m == Move.ROAR) roarIn = ROAR_EVERY[this.phase - 1];
        if (m == Move.SINK) sinkIn = SINKS_EVERY;
        return true;
    }

    private Move choose(Eye eye) {
        if (phase > 1 && roarIn <= 0 && (eye.turrets >= TOO_MANY || phase == 3 && eye.gap < 24)) return Move.ROAR;
        if (Double.isInfinite(eye.gap)) return Move.WALK;
        boolean reaches = !eye.high && eye.gap <= SWEEPS;
        // Whom it can't get at it gets at from above, from the start; and it doesn't stand before a wall for ever
        if (stuck >= GIVES_UP && sinkIn <= 0) return Move.SINK;
        if (rainIn <= 0 && eye.gap <= RAINS && last != Move.RAIN && (!reaches || phase > 1 && random.nextInt(3) == 0)) return Move.RAIN;
        if (rainIn <= 0 && eye.gap <= RAINS && !reaches) return Move.RAIN;
        if (!reaches) return Move.WALK;
        boolean front = Math.abs(eye.aside) < 80, near = eye.gap <= STOMPS;
        if (near && front) {
            // Never three times the same
            Move m = random.nextInt(10) < (eye.gap < 2.5 ? 7 : 5) ? Move.STOMP : Move.SWEEP;
            return m == last && again > 0 ? m == Move.STOMP ? Move.SWEEP : Move.STOMP : m;
        }
        if (near) return Move.STOMP;
        // Who keeps just within its arm is followed after the second time
        return front && (last != Move.SWEEP || again == 0) ? Move.SWEEP : Move.WALK;
    }

    // ------------------------------------------------------------------ where its blows are

    /** The ring a stomp sends through the ground: how far it has got so many ticks after the foot came down, and the end of it. Jump, and it passes below. */
    public static final double RING_PACE = 0.55, RING_REACH = 13, RING_WIDE = 1.1;
    /** So close to the foot jumping doesn't help. */
    public static final double FOOT = 3.2;

    public static double ring(int ticks) {
        return 2 + ticks * RING_PACE;
    }

    public static int ringTicks() {
        return (int) Math.ceil((RING_REACH - 2) / RING_PACE);
    }

    /** Where the fist is in a tick of the sweep: degrees off the way it looks, from its right (positive) round to its left. */
    public static double fist(int at) {
        double t = Math.max(0, Math.min(1, (at - Move.SWEEP.from) / (double) (Move.SWEEP.to - Move.SWEEP.from)));
        return RIGHT - (RIGHT - LEFT) * t;
    }

    /** From straight to its right to a good way past the middle: as the art swings it. Its left side is the safe one. */
    private static final double RIGHT = 92, LEFT = -58;

    /** So near its middle the arm passes over people's heads: who dares to stand at its legs is safe from that, though not from its foot. */
    public static final double UNDER = 6.2;

    /** Whether the fist or the arm hits somebody in this tick. From the middle of the giant; {@code above}: their feet over its own. */
    public static boolean swept(int at, double distance, double aside, double above) {
        if (at < Move.SWEEP.from || at > Move.SWEEP.to || distance < UNDER || distance > SWEEPS + 2.4 || above > 3.8 || above < -3) return false;
        double step = (RIGHT - LEFT) / (Move.SWEEP.to - Move.SWEEP.from);
        return Math.abs(fist(at) - aside) <= step / 2 + 1e-6 + Math.toDegrees(0.4 / distance);
    }

    /** Damage, before what people wear takes its part; {@code strength} is the setting. */
    public static final double HURT_STOMP = 30, HURT_RING = 16, HURT_SWEEP = 24, HURT_PIPE = 20, HURT_ROAR = 4;

    public double hurts(double base, double strength) {
        return base * (1 + 0.15 * (phase - 1)) * (0.5 + 0.5 * Math.max(0, strength));
    }

    // ------------------------------------------------------------------ the rain

    /** Pipes of one rain: all seven, and more of them when there are more people to throw at. */
    public static int pipes(int targets) {
        return Math.max(7, Math.min(21, targets * 4));
    }

    /** Blocks round the place a pipe comes down in which it hurts, and half as much in the outer half. */
    public static final double PIPE_WIDE = 2.6;
    /** Ticks a pipe is on its way, of which the last so many it falls. The place is marked all that time. */
    public static final int PIPE_FLIES = 40, PIPE_FALLS = 11, PIPE_HIGH = 18;
    /** One after the other. */
    public static final int PIPE_AFTER = 4;

    /**
     * Where the i-th pipe is meant to come down, aside of its target: the first ones right where somebody stands, the others round them where they
     * might step. {@code round} counts the pipes for one person.
     */
    public void spot(int round, double[] out) {
        if (round == 0) {
            out[0] = out[1] = 0;
            return;
        }
        double a = random.nextDouble() * Math.PI * 2, d = 2.8 + random.nextDouble() * 3.4;
        out[0] = Math.cos(a) * d;
        out[1] = Math.sin(a) * d;
    }

    /**
     * A pipe's way: up from its back, over, and straight down.
     *
     * @param from its back. @param to where it comes down. @param high how far above that it begins to fall
     */
    public static void pipe(double[] from, double[] to, double high, double ticks, double[] out) {
        double over = PIPE_FLIES - PIPE_FALLS, t = Math.max(0, Math.min(PIPE_FLIES, ticks));
        if (t >= over) {
            // Faster and faster
            double f = (t - over) / PIPE_FALLS;
            out[0] = to[0];
            out[1] = to[1] + high * (1 - f * f);
            out[2] = to[2];
            return;
        }
        double k = t / over, s = k * k * (3 - 2 * k), top = Math.max(from[1] + 6, to[1] + high);
        out[0] = from[0] + (to[0] - from[0]) * s;
        out[2] = from[2] + (to[2] - from[2]) * s;
        // Up in the first half, then level at the height it falls from
        double up = Math.min(1, k * 2);
        out[1] = k < 0.5 ? from[1] + (top - from[1]) * up * (2 - up) : top + (to[1] + high - top) * (k - 0.5) * 2;
    }
}
