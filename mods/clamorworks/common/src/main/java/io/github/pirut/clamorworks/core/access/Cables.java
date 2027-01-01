package io.github.pirut.clamorworks.core.access;

/** Our power and the energy of other mods' cables: one of ours is twenty of theirs, which only come in whole ones. */
public final class Cables {
    public static final int PER_UNIT = 20;

    /** How many of theirs an amount of ours makes, rounded down. */
    public static int theirs(double ours) {
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, Math.floor(ours * PER_UNIT + 1e-6)));
    }

    public static double ours(int theirs) {
        return theirs / (double) PER_UNIT;
    }

    /**
     * What hangs on a power pole from outside. What a cable brings waits here and counts as made by an engine, as far as it is needed; what a
     * cable wants is drawn from the network like the needs of a machine, but only while somebody keeps asking for it.
     */
    public static final class Plug implements Exchange.Port<String> {
        /** Most that waits, each way, and most that goes through in a tick, in our power. */
        public static final double ROOM = 400, FLOW = 200;
        /** Ticks after the last question that it goes on drawing. */
        private static final int PATIENCE = 40;

        private double in, out;
        private int asked;

        /** True if there is nothing in it and nobody asks: then it can be forgotten. */
        public boolean idle() {
            return in <= 0 && out <= 0 && asked <= 0;
        }

        public double supply() {
            return Math.min(in, FLOW);
        }

        public double demand() {
            return asked > 0 ? Math.min(ROOM - out, FLOW) : 0;
        }

        /** Each tick, with what came of {@link #demand} and {@link #supply}, 0..1 each, as they were before. */
        public void tick(double satisfaction, double used) {
            double came = demand() * satisfaction;
            in = Math.max(0, in - supply() * used);
            out = Math.min(ROOM, out + came);
            if (asked > 0) asked--;
        }

        @Override
        public int put(String kind, int n, boolean simulate) {
            int can = Math.min(n, theirs(ROOM - in));
            if (!simulate && can > 0) in = Math.min(ROOM, in + ours(can));
            return Math.max(0, can);
        }

        @Override
        public int take(String kind, int n, boolean simulate) {
            asked = PATIENCE;
            int can = Math.min(n, theirs(out));
            if (!simulate && can > 0) out = Math.max(0, out - ours(can));
            return Math.max(0, can);
        }

        /** What waits for their cables, in their energy; and what both ends can hold. */
        public int waiting() {
            return theirs(out);
        }

        public int room() {
            return theirs(ROOM);
        }

        public double in() {
            return in;
        }

        public double out() {
            return out;
        }

        public void load(double savedIn, double savedOut) {
            in = clean(savedIn);
            out = clean(savedOut);
        }

        private static double clean(double d) {
            return Double.isNaN(d) ? 0 : Math.max(0, Math.min(ROOM, d));
        }
    }

    private Cables() {}
}
