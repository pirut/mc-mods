package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.Cells.Cell;
import io.github.pirut.microcosm.gen.Cells.Kind;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block of water in the normal world is a sea to someone small: 128 small blocks deep, with a bed under it and a
 * shore wherever it meets land. Beside a full block the bed climbs out of the water as a beach that meets the block's
 * top, so the land runs down into the sea instead of ending at a ledge over a flat giant pool; further out it falls
 * away to deep water. Where the water lies on a floor the bed has its own hills, with sand, gravel and clay, seagrass
 * and kelp. Lava gets shores of basalt and blackstone.
 *
 * <p>The water itself is real water, which runs and falls if it can: where it is, and what banks hold it in, is
 * {@link SeaShape}'s to say, so that a sea stays where it was made until somebody digs. Still water is source blocks;
 * water that falls in the normal world is the game's own falling water; water that flows there is a pool as deep as
 * that water is high.
 *
 * <p>Everything here is worked out from the normal blocks and the terrain's seed alone, so client and server agree.
 */
public final class Seas {
    private Seas() {}

    /**
     * The highest row of small water blocks in a block of still water with nothing over it, of 128. A block of water is
     * 8/9 full, so the top of that row is at 113.9: the game's own water line, which is at 113.8.
     */
    public static final int TOP = 113;
    private static final int SCALE = MicroSpace.SCALE, LAST = SCALE - 1;
    private static final long SEA = 0x5EA5EAL;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), SAND = Blocks.SAND.defaultBlockState(),
            GRAVEL = Blocks.GRAVEL.defaultBlockState(), CLAY = Blocks.CLAY.defaultBlockState(), SANDSTONE = Blocks.SANDSTONE.defaultBlockState(),
            STONE = Blocks.STONE.defaultBlockState(), SEAGRASS = Blocks.SEAGRASS.defaultBlockState(), KELP = Blocks.KELP.defaultBlockState(),
            KELP_PLANT = Blocks.KELP_PLANT.defaultBlockState(), BASALT = Blocks.BASALT.defaultBlockState(),
            BLACKSTONE = Blocks.BLACKSTONE.defaultBlockState(), MAGMA = Blocks.MAGMA_BLOCK.defaultBlockState();

    /**
     * Whether a waterlogged block of the normal world (a fence, a slab or stairs standing in water) is part of the sea
     * round it. For that its own small blocks outside its shape have to be what {@link #shore} says ({@code
     * shore.block(shore.bed(ix, iz), ix, ly, iz)}: water to the line, banks where it would run out), which is for
     * whoever makes the small blocks of shaped blocks to call. Off until they do: water made any other way there would
     * not be held in.
     */
    static final boolean SHAPED_SEAS = false;

    /** How a block of the normal world lies or flows, where it is water or lava: the game's level, 0 for still, 1 to 7 flowing, 8 and over falling. */
    private static int level(Cell cell) {
        BlockState flows = cell.sparse();
        return flows != null && flows.hasProperty(LiquidBlock.LEVEL) ? flows.getValue(LiquidBlock.LEVEL) : 0;
    }

    /** What a block of the normal world is to a sea of water (or of lava) beside it. */
    static int what(Cell cell, boolean lava) {
        switch (cell.kind()) {
            case FLUID -> {
                // Water beside lava is not more of the same: each keeps to its own banks, and they never meet.
                if (cell.bulk().is(Blocks.LAVA) != lava) return SeaShape.OPEN;
                int level = level(cell);
                return level >= 8 ? SeaShape.FALL : SeaShape.pool(8 - level);
            }
            // A fence or a slab standing in water: the water is all round it, once its own small blocks are made with
            // the sea's (see SHAPED_SEAS). Until then the sea keeps to its own banks beside it.
            case SHAPED -> { return SHAPED_SEAS && cell.waterlogged() && !lava ? SeaShape.STILL : SeaShape.OPEN; }
            // Leaves are a shell with air in it.
            case SOLID -> { return cell.hollow() ? SeaShape.OPEN : SeaShape.ROCK; }
            default -> { return SeaShape.OPEN; }
        }
    }

    /** What lies round one block of fluid: where its shores and banks are, how far down its floor is, and how much fluid is over it. */
    public static final class Shore {
        private long seed;
        private int bx = Integer.MIN_VALUE, by, bz, epoch = -1;
        private Cells cells;
        private final SeaShape.Shape shape = new SeaShape.Shape();
        private final SeaShape.World world = (x, y, z) -> what(this.cells.at(x, y, z), this.lava);
        /** Whether the fluid ends in this block, under the block's top. */
        public boolean surface;
        /** The highest row of fluid in this block, 0 to 127; -1 where there is none (a waterfall run dry). */
        public int line;
        public boolean lava;
        /** Whether the fluid here falls. */
        public boolean falls;
        /** The fluid, still. */
        public BlockState fluid = AIR;
        private BlockState falling = AIR, thin = AIR;

        /**
         * The row of this block's region the top of the bed is in at a column of small blocks, counted from the bottom of
         * the region: under 0 where the bed lies under this block, and 127 at the most.
         */
        public int bed(int ix, int iz) { return shape.bed(ix & LAST, iz & LAST); }

        /** The small block at a row of a column whose bed top is at {@code bed}: bed, water plant, fluid or air. */
        public BlockState block(int bed, int ix, int ly, int iz) {
            switch (shape.at(ix & LAST, ly, iz & LAST)) {
                case SeaShape.AIR: return AIR;
                case SeaShape.FALLING: return falling;
                case SeaShape.THIN: return thin;
                case SeaShape.WATER:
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
                default:
                    break;
            }
            int deep = bed - ly;
            // The lowest row of a block's bed is of what does not fall, whatever is under it: see SeaShape.firm.
            if (shape.firm(ly)) return lava ? BLACKSTONE : SANDSTONE;
            if (lava) return deep > 0 ? BLACKSTONE : Noise.hash(seed ^ SEA ^ 4, ix, iz) % 7 == 0 ? MAGMA : BASALT;
            if (deep >= 12) return STONE;
            if (deep >= 4) return SANDSTONE;
            // Sand on the beach, the banks and in the shallows; patches of gravel and clay out in the deep.
            if (bed >= line - 5) return SAND;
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
        if (shore.bx == bx && shore.by == by && shore.bz == bz && shore.epoch == epoch && shore.cells == cells) return shore;
        Cell cell = cells.at(bx, by, bz);
        shore.cells = cells;
        shore.seed = terrain.seed();
        shore.bx = bx;
        shore.by = by;
        shore.bz = bz;
        shore.epoch = epoch;
        boolean fluid = cell.kind() == Kind.FLUID;
        shore.lava = fluid && cell.bulk().is(Blocks.LAVA);
        // Still, whatever way the block of the normal world is flowing: a pool is level.
        shore.fluid = fluid ? cell.bulk().getBlock().defaultBlockState() : cell.kind() == Kind.SHAPED && cell.waterlogged() ? Blocks.WATER.defaultBlockState() : AIR;
        boolean flows = shore.fluid.hasProperty(LiquidBlock.LEVEL);
        shore.falling = flows ? shore.fluid.setValue(LiquidBlock.LEVEL, 8) : AIR;
        shore.thin = flows ? shore.fluid.setValue(LiquidBlock.LEVEL, 1) : AIR;
        shore.shape.of(shore.world, shore.seed, bx, by, bz);
        shore.line = shore.shape.line();
        shore.falls = shore.shape.falls();
        shore.surface = shore.shape.wet() && shore.line < LAST;
        return shore;
    }

    /** How far under the top of the fluid's own top block a row of this block's region is, in small blocks. */
    public static int under(Shore shore, int ly) { return shore.shape.above() * SCALE + LAST - ly; }
}
