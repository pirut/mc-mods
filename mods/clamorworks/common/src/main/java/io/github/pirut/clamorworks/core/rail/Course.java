package io.github.pirut.clamorworks.core.rail;

/**
 * The steps of a train's way, and where in the world its places are: for the server, which has the {@link Train} itself, and for the client, which was told
 * of it. Cars stand on two places each, and so get round bends and over hills.
 *
 * <p>Where a way goes through a portal it is cut: what is before the cut lies in another world than what is behind it, or far away in the same. A car is
 * where its middle is. Its other places then count as straight on from there, through the portal and out at the back of it, so it stays in one piece.
 */
public abstract class Course {
    /** In {@link #way}: this step is the half of a portal before the cut, or the one behind it. */
    public static final int INTO = 64, OUT_OF = 128;
    /** How far a car may reach past a cut, in blocks. */
    private static final double MOST = 2;
    private static final int[] DX = {0, 1, 0, -1}, DZ = {-1, 0, 1, 0};
    private final float[] inside = new float[3];

    /** Steps are numbered from here ... */
    protected abstract long first();

    /** ... up to before here. */
    protected abstract long end();

    /** Where a step begins, in {@link RailGraph#BLOCK}ths of a block along the way. */
    protected abstract long start(long step);

    /** in | out &lt;&lt; 2 | climb &lt;&lt; 4, and the two bits above. */
    protected abstract int way(long step);

    /** The world it lies in. */
    protected abstract int world(long step);

    protected abstract int x(long step);

    protected abstract int y(long step);

    protected abstract int z(long step);

    /** The way of a step over a cell. */
    public static int way(RailGraph.Cell c, int way) {
        return way & 63 | (c.mouth < 0 ? 0 : (way & 3) == c.mouth ? INTO : OUT_OF);
    }

    /** How long a step is. */
    public static long length(int way) {
        if ((way & (INTO | OUT_OF)) != 0) return RailGraph.HALF;
        return ((way ^ way >> 2) & 3) != 2 ? RailGraph.CURVE : (way >> 4 & 3) != 0 ? RailGraph.SLOPE : RailGraph.BLOCK;
    }

    /** The step a place is on: the first or the last for what lies before or behind all of them. */
    public final long step(long at) {
        long lo = first(), hi = end() - 1;
        while (lo < hi) {
            long mid = lo + hi + 1 >>> 1;
            if (start(mid) <= at) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    /** The step nearest to a place that lies in a world; -1 if there is none. */
    public final long step(long at, int world) {
        long i = step(at), last = end() - 1;
        for (long back = i, on = i; back >= first() || on <= last; back--, on++) {
            boolean b = back >= first() && world(back) == world, o = on <= last && world(on) == world;
            if (b && o) return at - start(back) - length(way(back)) < start(on) - at ? back : on;
            if (b) return back;
            if (o) return on;
        }
        return -1;
    }

    /**
     * Where a place is, as seen from a step near it: in that step's world, and straight on where there is a cut in between.
     *
     * @param to gets x, y, z
     */
    public final void point(long from, long at, double[] to) {
        long i = step(at);
        for (long k = from; k <= i; k++) {
            if ((way(k) & INTO) == 0 || at < start(k) + RailGraph.HALF) continue;
            on(k, way(k) & 3, at - start(k) - RailGraph.HALF, to);
            return;
        }
        for (long k = from; k >= i; k--) {
            if ((way(k) & OUT_OF) == 0 || at >= start(k)) continue;
            on(k, way(k) >> 2 & 3, start(k) - at, to);
            return;
        }
        int way = way(i), in = way & 3, out = way >> 2 & 3;
        float t = (float) Math.max(0, Math.min(1, (at - start(i)) / (double) length(way)));
        boolean into = (way & INTO) != 0;
        if (into || (way & OUT_OF) != 0) {
            // From the edge of the block to its middle, or back from there
            int mouth = into ? in : out;
            float off = (into ? 1 - t : t) / 2;
            inside[0] = 0.5f + DX[mouth] * off;
            inside[1] = RailCurve.TOP;
            inside[2] = 0.5f + DZ[mouth] * off;
        } else {
            RailCurve.sample(in, out, way >> 4 & 3, t, inside);
        }
        to[0] = x(i) + (double) inside[0];
        to[1] = y(i) + (double) inside[1];
        to[2] = z(i) + (double) inside[2];
    }

    /** Past the middle of a portal, away from the side it is entered by. */
    private void on(long step, int mouth, long by, double[] to) {
        double far = Math.min(MOST, by / (double) RailGraph.BLOCK);
        to[0] = x(step) + 0.5 - DX[mouth] * far;
        to[1] = y(step) + (double) RailCurve.TOP;
        to[2] = z(step) + 0.5 - DZ[mouth] * far;
    }

    /** Of a train on its track. */
    public static final class Of extends Course {
        private Train t;

        public Of on(Train t) {
            this.t = t;
            return this;
        }

        @Override
        protected long first() {
            return t.firstStep();
        }

        @Override
        protected long end() {
            return t.endStep();
        }

        @Override
        protected long start(long step) {
            return t.stepStart(step);
        }

        @Override
        protected int way(long step) {
            return way(t.stepCell(step), t.stepWay(step));
        }

        @Override
        public int world(long step) {
            return t.stepCell(step).w;
        }

        @Override
        protected int x(long step) {
            return t.stepCell(step).x;
        }

        @Override
        protected int y(long step) {
            return t.stepCell(step).y;
        }

        @Override
        protected int z(long step) {
            return t.stepCell(step).z;
        }
    }
}
