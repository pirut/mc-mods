package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.Cells.Cell;
import io.github.pirut.microcosm.gen.Cells.Kind;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block of water in the normal world is a sea to someone small: 128 small blocks deep, with a bed under it and a
 * shore wherever it meets land. Beside a full block the bed climbs out of the water as a beach that meets the block's
 * top, so the land runs down into the sea instead of ending at a ledge over a flat giant pool; further out it falls
 * away to deep water. Where the water lies on a floor the bed has its own hills, with sand, gravel and clay, seagrass
 * and kelp. The water itself is small blocks of water up to the water line. Lava gets shores of basalt and blackstone.
 *
 * <p>Everything here is worked out from the normal blocks and the terrain's seed alone, so client and server agree.
 */
public final class Seas {
    private Seas() {}

    /**
     * The highest row of small water blocks in a block of water with nothing over it, of 128. A block of water is 8/9
     * full, so the top of that row is at 113.9: the game's own water line, which is at 113.8, and what it goes by for who
     * is in the water, whose eyes are under it and where a splash is. (One row higher, a swimmer floated with their
     * head a small block under the water that was drawn.)
     */
    public static final int TOP = 113;
    private static final int SCALE = MicroSpace.SCALE, LAST = SCALE - 1;
    private static final long SEA = 0x5EA5EAL;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), SAND = Blocks.SAND.defaultBlockState(),
            GRAVEL = Blocks.GRAVEL.defaultBlockState(), CLAY = Blocks.CLAY.defaultBlockState(), SANDSTONE = Blocks.SANDSTONE.defaultBlockState(),
            STONE = Blocks.STONE.defaultBlockState(), SEAGRASS = Blocks.SEAGRASS.defaultBlockState(), KELP = Blocks.KELP.defaultBlockState(),
            KELP_PLANT = Blocks.KELP_PLANT.defaultBlockState(), BASALT = Blocks.BASALT.defaultBlockState(),
            BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState(), MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();

    /** What lies round one block of fluid: where its shores are, how far down its floor is, and how much fluid is over it. */
    public static final class Shore {
        private long seed;
        private int bx = Integer.MIN_VALUE, by, bz, epoch = -1;
        /** Whether each of the eight blocks round it at its own height is a full block: {@code (dz + 1) * 3 + (dx + 1)}. */
        private final boolean[] land = new boolean[9];
        private boolean anyLand;
        /** Blocks of fluid over this one, and blocks of fluid under it before the floor; -1 for no floor within reach. */
        private int above, below;
        /** Whether the fluid ends in this block, with none over it. */
        public boolean surface;
        public boolean lava;
        public BlockState fluid = AIR;
        /** The last column asked about. */
        private int memoX = Integer.MIN_VALUE, memoZ, memoBed;

        /**
         * The row of this block's region the top of the bed is in at a column of small blocks, counted from the bottom of
         * the region: under 0 where the bed lies under this block, and 127 at the most.
         */
        public int bed(int ix, int iz) {
            if (ix == memoX && iz == memoZ) return memoBed;
            int lx = ix & LAST, lz = iz & LAST;
            double broad = Noise.smooth(seed ^ SEA, ix / 23.0, iz / 23.0), fine = Noise.smooth(seed ^ SEA ^ 1, ix / 6.0, iz / 6.0);
            double bed = Double.NEGATIVE_INFINITY;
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
                double down = out < 26 ? out * 0.62 : 16.1 + (out - 26) * 1.5;
                down = Math.max(0, down + (fine - 0.5) * 2.5);
                bed = LAST + above * SCALE - Math.ceil(down);
            }
            if (below >= 0) {
                // The floor under the water has hills of its own.
                double hills = Noise.smooth(seed ^ SEA ^ 2, ix / 31.0, iz / 31.0);
                bed = Math.max(bed, -1 - below * SCALE + Math.round(4 + hills * 16 + fine * 3));
            }
            memoX = ix;
            memoZ = iz;
            return memoBed = (int) Math.max(-1_000_000, Math.min(LAST, bed));
        }

        /** The small block at a row of a column whose bed top is at {@code bed}: bed, water plant, fluid or air. */
        public BlockState block(int bed, int ix, int ly, int iz) {
            if (ly > bed) {
                int line = surface ? TOP : LAST;
                if (ly > line) return AIR;
                if (!lava && bed >= 0 && bed < line - 3) {
                    long roll = Noise.hash(seed ^ SEA ^ 3, ix, iz);
                    int chance = (int) (roll % 1000);
                    if (chance < 50) {
                        if (ly == bed + 1) return SEAGRASS;
                    } else if (chance < 62) {
                        int top = Math.min(bed + 2 + (int) ((roll >> 12) % 10), line - 2);
                        if (ly <= top) return ly == top ? KELP : KELP_PLANT;
                    }
                }
                return fluid;
            }
            int deep = bed - ly;
            if (lava) return deep > 0 ? BLACKSTONE : Noise.hash(seed ^ SEA ^ 4, ix, iz) % 7 == 0 ? MAGMA : BASALT;
            if (deep >= 12) return STONE;
            if (deep >= 4) return SANDSTONE;
            // Sand on the beach and in the shallows; patches of gravel and clay out in the deep.
            if (surface && bed >= TOP - 5) return SAND;
            double patch = Noise.smooth(seed ^ SEA ^ 5, ix / 13.0, iz / 13.0);
            return patch > 0.72 ? GRAVEL : patch < 0.14 ? CLAY : SAND;
        }
    }

    private static final ThreadLocal<Shore> LAST_SHORE = ThreadLocal.withInitial(Shore::new);

    /**
     * What lies round a block of fluid of the normal world. The answer is kept for the thread that asked, and is good
     * only until that thread asks about another block.
     */
    public static Shore shore(MicroTerrain terrain, int bx, int by, int bz) {
        Shore shore = LAST_SHORE.get();
        Cells cells = terrain.cells();
        int epoch = cells.epoch();
        if (shore.bx == bx && shore.by == by && shore.bz == bz && shore.epoch == epoch) return shore;
        Cell cell = cells.at(bx, by, bz);
        shore.seed = terrain.seed();
        shore.bx = bx;
        shore.by = by;
        shore.bz = bz;
        shore.epoch = epoch;
        shore.memoX = Integer.MIN_VALUE;
        shore.fluid = cell.kind() == Kind.FLUID ? cell.bulk() : AIR;
        // Still water, whatever way the block of the normal world is flowing: a sea is level.
        if (shore.fluid.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) shore.fluid = shore.fluid.getBlock().defaultBlockState();
        shore.lava = shore.fluid.is(Blocks.LAVA);
        shore.anyLand = false;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            boolean land = (dx != 0 || dz != 0) && cells.at(bx + dx, by, bz + dz).kind() == Kind.SOLID;
            shore.land[(dz + 1) * 3 + dx + 1] = land;
            shore.anyLand |= land;
        }
        int above = 0;
        while (above < 3 && cells.at(bx, by + above + 1, bz).kind() == Kind.FLUID) above++;
        shore.above = above;
        shore.surface = above == 0;
        int below = 0;
        while (below < 3 && cells.at(bx, by - below - 1, bz).kind() == Kind.FLUID) below++;
        shore.below = cells.at(bx, by - below - 1, bz).kind() == Kind.SOLID ? below : -1;
        return shore;
    }

    /** How far under the top of the fluid's own top block a row of this block's region is, in small blocks. */
    public static int under(Shore shore, int ly) { return shore.above * SCALE + LAST - ly; }
}
