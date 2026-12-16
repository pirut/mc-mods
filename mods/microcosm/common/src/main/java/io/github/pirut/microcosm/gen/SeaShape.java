package io.github.pirut.microcosm.gen;

/**
 * Where the water of a small sea is, and what holds it in. A block of water in the normal world is 128 small blocks
 * of real water each way, and real water moves: a block of it with air beside it runs out over the land, and one with
 * air under it falls. So the water a small world is made with has to be water that stays where it is until somebody
 * digs: this works out, for every small block of a block of water, whether it is water, bed or air, so that
 *
 * <ul>
 * <li>still water never has air beside it or under it: where the block beside is not water to at least the same height
 * (open air, a fence, leaves, lower water, the edge of the world), the bed comes up along that side as a bank to the
 * water line; where there is nothing firm underneath, the sea brings a floor of its own;</li>
 * <li>water that flows in the normal world (levels 1 to 7) is a pool as deep as that water is high, so a stream running
 * down a slope is a flight of pools, each banked against the next one down;</li>
 * <li>water that falls in the normal world is a column of the game's own falling water, with no walls: the game leaves
 * falling water alone as long as there is water under it and over it, which is why a waterfall stays a column. Only its
 * foot, where it lands on a floor, is kept from open air.</li>
 * </ul>
 *
 * <p>Everything here is plain arithmetic on what the blocks of the normal world round one block are, and a seed: the
 * same on a client and a server, on any thread, and whichever cube of the small world is being made. No Minecraft
 * classes, so it can be tested on its own.
 */
public final class SeaShape {
    private SeaShape() {}

    public static final int SCALE = 128, LAST = SCALE - 1;

    /** What a block of the normal world is to the water beside it: something water runs out into or through. */
    public static final int OPEN = 0;
    /** A whole firm block, which holds water in. */
    public static final int ROCK = 1;
    /** Falling water (or lava) of the same kind. */
    public static final int FALL = 2;
    /** Still water of the same kind: a source. */
    public static final int STILL = pool(8);

    /** Water of the same kind lying at one of the game's eight heights: 8 for a source, 7 down to 1 as it flows away from one. */
    public static int pool(int amount) { return 16 + Math.max(1, Math.min(8, amount)); }

    /** The blocks of the normal world, as water sees them: one of {@link #OPEN}, {@link #ROCK}, {@link #FALL} or {@link #pool}. */
    public interface World {
        int what(int bx, int by, int bz);
    }

    /** What a small block of a block of water is. */
    public static final int AIR = 0, BED = 1;
    /** A source block. */
    public static final int WATER = 2;
    /** Falling water: the game's level 8. */
    public static final int FALLING = 3;
    /** The top of a falling column where the bed of the pool over it roofs it in: flowing water, the game's level 1. */
    public static final int THIN = 4;

    /** How many falling blocks up a waterfall is followed to see whether anything feeds it. */
    private static final int FED = 8;

    private static boolean wet(int what) { return what >= FALL; }

    /**
     * Whether a block of the normal world has water in its small world at all. Falling water with nothing over it is
     * a waterfall whose spring is gone, running dry: it is left empty, since a column of falling water with open sky on
     * top drains away a layer at a time.
     */
    public static boolean watery(World world, int bx, int by, int bz) {
        int what = world.what(bx, by, bz);
        if (!wet(what)) return false;
        for (int up = 1; what == FALL; up++) {
            if (up > FED) return true;
            what = world.what(bx, by + up, bz);
            if (!wet(what)) return false;
        }
        return true;
    }

    /**
     * Whether a waterfall comes down into a block of still or flowing water: the water there lies at its own line, as
     * the lake round it does, and the falling water comes down through the top of the block on to it.
     */
    private static boolean plunge(World world, int bx, int by, int bz) {
        return world.what(bx, by, bz) > FALL && world.what(bx, by + 1, bz) == FALL && watery(world, bx, by + 1, bz);
    }

    /** The highest row of still water in a block with water in it, 0 to 127 (all of it where the water falls). */
    public static int line(World world, int bx, int by, int bz) {
        int what = world.what(bx, by, bz);
        if (what == FALL || world.what(bx, by + 1, bz) != FALL && watery(world, bx, by + 1, bz)) return LAST;
        // A source is 8/9 of a block high, and flowing water a ninth less for each step from one: the top small block
        // of water is itself 8/9 full, so its top is where the game's own water line is.
        return Math.max(0, (int) Math.round(SCALE * (what - 16) / 9.0) - 1);
    }

    /** The highest row up to which the block beside holds water in at its side: all of it for rock, its own water line for water, none for anything else. */
    private static int seal(World world, int bx, int by, int bz) {
        int what = world.what(bx, by, bz);
        if (what == ROCK) return LAST;
        if (!watery(world, bx, by, bz)) return -1;
        // Under a waterfall there is water to the top: still to the line, falling over that.
        return plunge(world, bx, by, bz) ? LAST : line(world, bx, by, bz);
    }

    /** The four sides: west, east, north, south. */
    private static final int[] SIDE_X = {-1, 1, 0, 0}, SIDE_Z = {0, 0, -1, 1};
    private static final long SEA = 0x5EA5EAL;
    private static final int NOTHING = -1_000_000;

    /** The shape of the sea in one block of the normal world. Not shared between threads. */
    public static final class Shape {
        private World world;
        private long seed;
        private int bx, by, bz;
        /** No water here, a pool of still water, or a column of falling water. */
        private int mode;
        private static final int NONE = 0, POOL = 1, FALLS = 2;
        private int line;
        /** A pool a waterfall comes down into: falling water over its line. */
        private boolean plunge;
        /** How high each side holds water in, and whether a pool needs a bank along it. */
        private final int[] seal = new int[4];
        private final boolean[] bank = new boolean[4];
        private boolean anyBank;
        /** Whether each of the eight blocks round it at its own height is rock: {@code (dz + 1) * 3 + (dx + 1)}. */
        private final boolean[] land = new boolean[9];
        private boolean anyLand;
        /** Blocks of water over this one (3 at the most), and blocks of water under it before the floor; whether there is a floor that near. */
        private int above, below;
        private boolean floor;
        private int memoX = Integer.MIN_VALUE, memoZ, memoBed;
        /** The block over this one, looked at only for the top row of a falling column. */
        private Shape over, under;
        private boolean overKnown, underKnown;

        /** Looks at one block of the normal world. */
        public Shape of(World world, long seed, int bx, int by, int bz) {
            this.world = world;
            this.seed = seed;
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            memoX = Integer.MIN_VALUE;
            overKnown = underKnown = false;
            int what = world.what(bx, by, bz);
            mode = !watery(world, bx, by, bz) ? NONE : what == FALL ? FALLS : POOL;
            anyBank = anyLand = floor = false;
            above = below = 0;
            line = -1;
            plunge = false;
            if (mode == NONE) return this;
            plunge = SeaShape.plunge(world, bx, by, bz);
            line = SeaShape.line(world, bx, by, bz);
            for (int side = 0; side < 4; side++) {
                seal[side] = SeaShape.seal(world, bx + SIDE_X[side], by, bz + SIDE_Z[side]);
                bank[side] = mode == POOL && seal[side] < line;
                anyBank |= bank[side];
            }
            for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                boolean rock = mode == POOL && (dx != 0 || dz != 0) && world.what(bx + dx, by, bz + dz) == ROCK;
                land[(dz + 1) * 3 + dx + 1] = rock;
                anyLand |= rock;
            }
            while (above < 3 && watery(world, bx, by + above + 1, bz)) above++;
            while (below < 3 && watery(world, bx, by - below - 1, bz)) below++;
            floor = !watery(world, bx, by - below - 1, bz);
            return this;
        }

        /** Whether there is water in this block at all. */
        public boolean wet() { return mode != NONE; }

        /** Whether the water here falls. */
        public boolean falls() { return mode == FALLS; }

        /** The highest row of water, 0 to 127; -1 where there is none. */
        public int line() { return line; }

        /** Blocks of water over this one, 3 at the most. */
        public int above() { return above; }

        /**
         * Whether a bed block in a row of this block must be one that does not fall: the lowest row, always. Under it
         * may be a whole firm block, but the small world of that block is made at another time than this one's (and
         * made again when the normal world changes), and for as long as it is not there a bed of sand or gravel would
         * drop out and the water after it.
         */
        public boolean firm(int ly) { return ly == 0; }

        private static double slope(double out) { return out < 26 ? out * 0.62 : 16.1 + (out - 26) * 1.5; }

        /**
         * The row the top of the bed is in at a column of small blocks (0 to 127 each way), counted from the bottom of
         * this block: under 0 where the bed lies under this block or there is none, and 127 at the most.
         */
        public int bed(int lx, int lz) {
            if (lx == memoX && lz == memoZ) return memoBed;
            memoX = lx;
            memoZ = lz;
            if (mode == NONE) return memoBed = NOTHING;
            int gx = bx * SCALE + lx, gz = bz * SCALE + lz;
            double broad = Noise.smooth(seed ^ SEA, gx / 23.0, gz / 23.0), fine = Noise.smooth(seed ^ SEA ^ 1, gx / 6.0, gz / 6.0);
            double bed = NOTHING;
            if (anyLand) {
                // How far out from the nearest land, with a shore line that wanders.
                double near = Double.MAX_VALUE;
                for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                    if (!land[(dz + 1) * 3 + dx + 1]) continue;
                    double outX = dx < 0 ? lx + 0.5 : dx > 0 ? SCALE - 0.5 - lx : 0, outZ = dz < 0 ? lz + 0.5 : dz > 0 ? SCALE - 0.5 - lz : 0;
                    near = Math.min(near, Math.sqrt(outX * outX + outZ * outZ));
                }
                double out = Math.max(0, near - 0.5 + (broad - 0.5) * 14);
                // A beach that slopes gently from the land's top to a little under the water line, then falls away.
                double down = Math.max(0, slope(out) + (fine - 0.5) * 2.5);
                bed = LAST + above * SCALE - Math.ceil(down);
            }
            if (anyBank) {
                // A bank along each side the water would run out of: a little over the water line at the side, sloping
                // down into the pool as a beach does.
                double near = Double.MAX_VALUE;
                if (bank[0]) near = Math.min(near, lx + 0.5);
                if (bank[1]) near = Math.min(near, SCALE - 0.5 - lx);
                if (bank[2]) near = Math.min(near, lz + 0.5);
                if (bank[3]) near = Math.min(near, SCALE - 0.5 - lz);
                double out = Math.max(0, near - 0.5 + (broad - 0.5) * 6);
                double down = Math.max(0, slope(out) + (fine - 0.5) * 2.5);
                bed = Math.max(bed, line + 2 - Math.ceil(down));
            }
            if (floor) {
                // The floor under the water has hills of its own.
                double hills = Noise.smooth(seed ^ SEA ^ 2, gx / 31.0, gz / 31.0);
                bed = Math.max(bed, -1 - below * SCALE + Math.round(4 + hills * 16 + fine * 3));
            }
            int top = (int) Math.max(NOTHING, Math.min(LAST, bed));
            boolean west = lx == 0, east = lx == LAST, north = lz == 0, south = lz == LAST;
            if (west || east || north || south) {
                // The rule itself, whatever the slopes and the wandering made of it: at a side that does not hold the
                // water in, the outermost column is bed to the water line.
                if (mode == POOL && !plunge) {
                    if (west && bank[0] || east && bank[1] || north && bank[2] || south && bank[3]) top = Math.max(top, line);
                } else if (mode == POOL) {
                    // Under a waterfall the falling water lands on any bed that stands over the pool: a bank at an open
                    // side would be a foot for it to spread from, so that side is walled, and at any other side the
                    // bed is kept under what the block beside holds.
                    if (west && bank[0] || east && bank[1] || north && bank[2] || south && bank[3]) top = LAST;
                    else {
                        int held = LAST;
                        if (west) held = Math.min(held, seal[0]);
                        if (east) held = Math.min(held, seal[1]);
                        if (north) held = Math.min(held, seal[2]);
                        if (south) held = Math.min(held, seal[3]);
                        if (top + 1 > held) top = held - 1;
                    }
                } else {
                    // Falling water needs no bank, but where it lands on a floor its lowest block would spread out of
                    // an open side: the floor is kept under what holds that side, or the side is walled.
                    int held = LAST;
                    if (west) held = Math.min(held, seal[0]);
                    if (east) held = Math.min(held, seal[1]);
                    if (north) held = Math.min(held, seal[2]);
                    if (south) held = Math.min(held, seal[3]);
                    if (top >= 0) {
                        if (top + 1 > held) top = held >= 1 ? held - 1 : LAST;
                    } else if (held < 0 && below > 0) {
                        // With no floor in this block, the column still lands where the bed of the water underneath
                        // comes right up to it: a bank, or the wall of the column below.
                        if (!underKnown) {
                            if (under == null) under = new Shape();
                            under.of(world, seed, bx, by - 1, bz);
                            underKnown = true;
                        }
                        if (under.bed(lx, lz) >= LAST) top = LAST;
                    }
                }
            }
            return memoBed = top;
        }

        /** What a small block of this block is: {@link #AIR}, {@link #BED}, {@link #WATER}, {@link #FALLING} or {@link #THIN}. */
        public int at(int lx, int ly, int lz) {
            if (mode == NONE) return AIR;
            if (ly <= bed(lx, lz)) return BED;
            if (mode == POOL) {
                if (ly <= line) return WATER;
                if (!plunge) return AIR;
            }
            if (ly < LAST) return FALLING;
            // The top row of a falling column falls only where there is water right over it.
            if (!overKnown) {
                if (over == null) over = new Shape();
                over.of(world, seed, bx, by + 1, bz);
                overKnown = true;
            }
            return over.at(lx, 0, lz) == BED ? THIN : FALLING;
        }
    }
}
