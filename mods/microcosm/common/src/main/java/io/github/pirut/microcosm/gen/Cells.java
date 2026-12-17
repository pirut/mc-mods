package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.MicroSpace;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * What each block of the normal world is to the micro-world: a {@link Cell} saying how its 128-block region is filled.
 * Worked out once from the {@link Source} and kept. Any thread.
 */
public final class Cells {
    /** How a normal block's region is filled. */
    /** Whether a block that players walk through is a plant: seen from the small world as itself, 128 times the size. */
    public static boolean plant(BlockState state) {
        return state.getBlock() instanceof net.minecraft.world.level.block.BushBlock || state.getBlock() instanceof net.minecraft.world.level.block.SugarCaneBlock;
    }

    public enum Kind {
        /** Nothing, except what stands on open ground under or beside it. */
        AIR,
        /** Water or lava, to the brim or a little under it at a surface. */
        FLUID,
        /** A whole cube of rock; with a {@link Profile} and open air above, shaped ground on its top. */
        SOLID,
        /** The block's own shape (a slab, stairs, a fence, a torch), scaled up. */
        SHAPED,
        /** A plant players walk through: no block of the small world, but drawn there as it is, giant. {@code bulk} is the plant itself. */
        PLANT
    }

    /**
     * @param original the normal block, before substituting its bulk material, for the landscape name
     * @param bulk what a solid or shaped region is made of, or the fluid of a fluid one
     * @param profile the world that grows on a solid block, or null
     * @param openTop a solid block with a profile and open air above: its top is shaped ground
     * @param covered a solid block with another solid block on top: it has no top layer
     * @param hollow a solid block that is only a shell (leaves), so a crown is not a solid mass of leaf blocks
     * @param sparse a block scattered through the bulk (an ore), or null; for a fluid that flows or falls in the normal
     *     world, the fluid at the level it has there
     * @param surface a fluid with no fluid above it
     * @param boxes a shaped block's boxes, six numbers each from 0 to 128: min X, Y, Z then max X, Y, Z
     * @param waterlogged a shaped block standing in water
     * @param glowTop a shaped block whose top glows (a torch)
     */
    public record Cell(Kind kind, Block original, BlockState bulk, @Nullable Profile profile, boolean openTop, boolean covered, boolean hollow,
                       @Nullable BlockState sparse, boolean surface, int[] boxes, boolean waterlogged, boolean glowTop) {
        /** Whether a place inside the region (0 to 127 each way) is inside the block's shape. */
        public boolean inside(int x, int y, int z) {
            for (int i = 0; i < boxes.length; i += 6) {
                if (x >= boxes[i] && x < boxes[i + 3] && y >= boxes[i + 1] && y < boxes[i + 4] && z >= boxes[i + 2] && z < boxes[i + 5]) return true;
            }
            return false;
        }

        /** The top of the shape, 0 to 128. */
        public int shapeTop() {
            int top = 0;
            for (int i = 0; i < boxes.length; i += 6) top = Math.max(top, boxes[i + 4]);
            return top;
        }
    }

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final int[] NO_BOXES = {};
    static final Cell EMPTY = new Cell(Kind.AIR, Blocks.AIR, AIR, null, false, false, false, null, false, NO_BOXES, false, false);
    /** One ore block to this many blocks of rock in an ore's region. */
    static final int SPARSE_ONE_IN = 4096;
    private static final int KEPT = 1 << 19, MEMO = 64;

    private final Normal source;
    private final ConcurrentHashMap<Long, Cell> cells = new ConcurrentHashMap<>();
    /** Goes up whenever a block of the normal world changes, so each thread drops what it remembered. */
    private volatile int epoch;

    /** The cells a thread asked for last, so the hot loops don't go through the shared map. */
    private static final class Memo {
        final long[] keys = new long[MEMO];
        final Cell[] cells = new Cell[MEMO];
        int epoch = -1;
    }
    private final ThreadLocal<Memo> memo = ThreadLocal.withInitial(Memo::new);

    /** The normal world as cells are read from it: the generator's own view on a server, the loaded world on a client. */
    public interface Normal {
        BlockState block(int x, int y, int z);

        /** A block of this column changed: forget what was worked out about it. */
        default void changed(int x, int z) {}

        /**
         * Whether what {@link #block} says of a place is the last word on it. Where it is only a guess for now (a part
         * of the world not loaded yet, read from how it was first made), the cell is worked out but not kept, so that it
         * is read again from the world itself once that is there.
         */
        default boolean settled(int x, int y, int z) { return true; }
    }

    public Cells(Normal source) { this.source = source; }

    public int epoch() { return epoch; }

    /** Rails, cave air, unloaded space and other passable cells are not an open planting site. */
    boolean clearAir(int x, int y, int z) { return source.block(x, y, z).is(Blocks.AIR); }

    private static long key(int x, int y, int z) {
        // 26 bits of X, 26 of Z, 12 of Y: every column of a world, each with a key of its own.
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y - MicroSpace.PLACE_MIN_Y);
    }

    /** What a normal block is to the micro-world; nothing outside the part of the world that has one. */
    public Cell at(int x, int y, int z) {
        if (!MicroSpace.covers(x, y, z)) return EMPTY;
        long key = key(x, y, z);
        Memo mine = memo.get();
        if (mine.epoch != epoch) {
            java.util.Arrays.fill(mine.cells, null);
            mine.epoch = epoch;
        }
        int slot = (int) ((key * 0x9E3779B97F4A7C15L) >>> 58);
        Cell cell = mine.cells[slot];
        if (cell != null && mine.keys[slot] == key) return cell;
        cell = cells.get(key);
        if (cell == null) {
            cell = classify(source.block(x, y, z), source.block(x, y + 1, z));
            if (!source.settled(x, y, z) || !source.settled(x, y + 1, z)) return cell;
            if (cells.size() >= KEPT) cells.clear();
            cells.put(key, cell);
        }
        mine.keys[slot] = key;
        mine.cells[slot] = cell;
        return cell;
    }

    /** A block of the normal world changed: it, the block under it (whose top it opens or closes) and the one above. */
    public void changed(int x, int y, int z) {
        for (int dy = -1; dy <= 1; dy++) if (MicroSpace.covers(x, y + dy, z)) cells.remove(key(x, y + dy, z));
        source.changed(x, z);
        epoch++;
    }

    static Cell classify(BlockState state, BlockState above) {
        try {
            return classifyUnsafe(state, above);
        } catch (RuntimeException failure) {
            // A block that cannot say its shape without a world around it: leave its region empty.
            return EMPTY;
        }
    }

    /** Whether the block on top of a block leaves its top open: air, a thing walked through, a thin thing (a fence), or one that does not reach down to it (a slab in the upper half). */
    private static boolean open(BlockState above) {
        if (above.isAir()) return true;
        if (!above.getFluidState().isEmpty() || above.is(Blocks.POWDER_SNOW)) return false;
        VoxelShape shape = above.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        return shape.isEmpty() || !wholeCube(shape) && !Ledges.floors(boxes(shape));
    }

    /** A whole cube, or as good as one: soul sand, mud and farmland stop a little short of the top. */
    static boolean wholeCube(VoxelShape shape) {
        if (shape == Shapes.block()) return true;
        if (shape.isEmpty()) return false;
        Boolean known = WHOLE.get(shape);
        if (known != null) return known;
        boolean whole = wholeCubeUncached(shape);
        // Blocks hand out the same shape objects again and again; the few that make a new one each time are not kept.
        if (WHOLE.size() < 4096) WHOLE.put(shape, whole);
        return whole;
    }

    /**
     * Asked once a shape: Minecraft's own answer comes from one cache behind one lock, which the terrain workers, the
     * cube workers and the server thread all queue for when it is asked for every cell.
     */
    private static final Map<VoxelShape, Boolean> WHOLE = new ConcurrentHashMap<>();

    private static boolean wholeCubeUncached(VoxelShape shape) {
        if (Block.isShapeFullBlock(shape)) return true;
        if (shape.toAabbs().size() != 1) return false;
        return shape.min(Direction.Axis.X) <= 0.001 && shape.max(Direction.Axis.X) >= 0.999 && shape.min(Direction.Axis.Z) <= 0.001
                && shape.max(Direction.Axis.Z) >= 0.999 && shape.min(Direction.Axis.Y) <= 0.001 && shape.max(Direction.Axis.Y) >= 0.85;
    }

    /** A full-size garden block keeps its shape, but its small blocks must never be harvestable copies. */
    private static @Nullable BlockState gardenBulk(ResourceLocation id) {
        if (!id.getNamespace().equals("microcosm")) return null;
        return switch (id.getPath()) {
            case "dewbell", "dewbell_stalk" -> Blocks.CYAN_TERRACOTTA.defaultBlockState();
            case "sunbell_stalk" -> Blocks.GREEN_TERRACOTTA.defaultBlockState();
            case "sunbell" -> Blocks.YELLOW_TERRACOTTA.defaultBlockState();
            case "field_lantern" -> Blocks.ORANGE_TERRACOTTA.defaultBlockState();
            default -> null;
        };
    }

    /** As {@link #classify}, but a block that cannot say its shape throws: for the test that walks every block. */
    static Cell classifyUnsafe(BlockState state, BlockState above) {
        if (state.isAir()) return EMPTY;
        return classifyUnsafe(state, above, BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    /** Accept the source ID separately so vanilla-only tests can exercise modded lights of either shape. */
    static Cell classifyUnsafe(BlockState state, BlockState above, ResourceLocation id) {
        boolean wet = !state.getFluidState().isEmpty();
        if (state.getBlock() instanceof LiquidBlock) return fluid(state, above);
        // Powder snow lets everything sink in, so it says it has no shape: to the small world it is a block of snow.
        VoxelShape shape = state.is(Blocks.POWDER_SNOW) ? Shapes.block() : state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (shape.isEmpty()) {
            if (state.getBlock() instanceof BaseTorchBlock) {
                // A torch is a post of wood with a glowing head, standing in open air: the land goes on round its foot.
                int[] boxes = boxes(state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
                return new Cell(Kind.AIR, state.getBlock(), Blocks.STRIPPED_OAK_WOOD.defaultBlockState(), null, false, false, false, null, false, boxes, false, true);
            }
            // Plants and other things you walk through: water plants leave their water, the rest leave nothing.
            if (wet) return fluid(state, above);
            return plant(state) ? new Cell(Kind.PLANT, state.getBlock(), state, null, false, false, false, null, false, NO_BOXES, false, false) : EMPTY;
        }
        BlockState standIn = gardenBulk(id);
        if (wholeCube(shape)) {
            if (standIn != null) {
                boolean open = open(above);
                return new Cell(Kind.SOLID, state.getBlock(), standIn, Profile.plain(standIn), open, !open, false, null, false, NO_BOXES, false, false);
            }
            Profile profile = Profile.of(state);
            boolean hollow = state.getBlock() instanceof LeavesBlock;
            BlockState bulk = hollow ? leaves(state) : profile != null ? profile.core() : Bulk.of(state);
            BlockState sparse = profile == null && !hollow ? Bulk.sparse(state) : null;
            // A block with no world of its own still gets gentle ground, made of whatever its region is made of.
            // Leaves and ores too: the top of a tree's crown is rolling ground of its own leaves, an ore's is its rock.
            // Every whole block in the game has ground to stand on when small, not a flat plane 128 blocks wide.
            if (profile == null) profile = Profile.plain(bulk);
            boolean aboveOpen = open(above);
            boolean covered = !aboveOpen && above.getFluidState().isEmpty() && wholeCube(above.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
            return new Cell(Kind.SOLID, state.getBlock(), bulk, profile, profile != null && aboveOpen, covered, hollow, sparse, false, NO_BOXES, false, false);
        }
        BlockState bulk = standIn != null ? standIn : state.getLightEmission() >= 10 ? Blocks.GLOWSTONE.defaultBlockState() : Bulk.substitute(state);
        int[] boxes = boxes(shape);
        boolean inWater = wet && state.getFluidState().is(Fluids.WATER);
        // A thin thing (a fence, a wall, a pane, a door) is no ground of its own: it stands in open air, and whatever
        // the block under it has for ground runs on round its foot, trees and all. In water it stays a thing in water.
        if (!inWater && !Ledges.ledge(boxes)) return new Cell(Kind.AIR, state.getBlock(), bulk, null, false, false, false, null, false, boxes, false, false);
        return new Cell(Kind.SHAPED, state.getBlock(), bulk, null, false, false, false, null, false, boxes, inWater, false);
    }

    private static Cell fluid(BlockState state, BlockState above) {
        boolean lava = state.getFluidState().is(Fluids.LAVA) || state.getFluidState().is(Fluids.FLOWING_LAVA);
        BlockState bulk = (lava ? Blocks.LAVA : Blocks.WATER).defaultBlockState();
        // How it lies or flows in the normal world (its level), kept beside the still fluid it is made of: see Seas.
        BlockState flows = state.getBlock() instanceof LiquidBlock && state.getValue(LiquidBlock.LEVEL) != 0 ? bulk.setValue(LiquidBlock.LEVEL, state.getValue(LiquidBlock.LEVEL)) : null;
        return new Cell(Kind.FLUID, state.getBlock(), bulk, null, false, false, false, flows, above.getFluidState().isEmpty(), NO_BOXES, false, false);
    }

    private static BlockState leaves(BlockState state) {
        BlockState kept = state.setValue(LeavesBlock.PERSISTENT, true);
        return kept.hasProperty(BlockStateProperties.WATERLOGGED) ? kept.setValue(BlockStateProperties.WATERLOGGED, false) : kept;
    }

    private static int[] boxes(VoxelShape shape) {
        List<AABB> list = shape.toAabbs();
        int[] boxes = new int[list.size() * 6];
        int i = 0;
        for (AABB box : list) {
            boxes[i++] = scaled(box.minX); boxes[i++] = scaled(box.minY); boxes[i++] = scaled(box.minZ);
            boxes[i++] = scaled(box.maxX); boxes[i++] = scaled(box.maxY); boxes[i++] = scaled(box.maxZ);
        }
        return boxes;
    }

    /** A fraction of a block as micro blocks, kept inside the block (a fence's collision box stands taller than it). */
    private static int scaled(double fraction) { return (int) Math.round(Math.clamp(fraction, 0.0, 1.0) * MicroSpace.SCALE); }

    /** What giant cubes and shapes are made of: the block itself where that is harmless, a plain stand-in where it is not. */
    static final class Bulk {
        private static final BlockState FALLBACK = Blocks.SMOOTH_STONE.defaultBlockState();
        /** Blocks never used as bulk: a region is two million blocks, so valuables and machines become look-alikes. */
        private static final Map<String, Block> STAND_INS = Map.ofEntries(
                Map.entry("diamond_block", Blocks.LIGHT_BLUE_CONCRETE), Map.entry("emerald_block", Blocks.LIME_CONCRETE),
                Map.entry("gold_block", Blocks.YELLOW_CONCRETE), Map.entry("iron_block", Blocks.LIGHT_GRAY_CONCRETE),
                Map.entry("netherite_block", Blocks.BLACK_CONCRETE), Map.entry("lapis_block", Blocks.BLUE_CONCRETE),
                Map.entry("redstone_block", Blocks.RED_CONCRETE), Map.entry("coal_block", Blocks.BLACK_CONCRETE),
                Map.entry("copper_block", Blocks.ORANGE_TERRACOTTA), Map.entry("raw_iron_block", Blocks.TERRACOTTA),
                Map.entry("raw_gold_block", Blocks.YELLOW_TERRACOTTA), Map.entry("raw_copper_block", Blocks.ORANGE_TERRACOTTA),
                Map.entry("amethyst_block", Blocks.PURPLE_CONCRETE), Map.entry("budding_amethyst", Blocks.PURPLE_CONCRETE),
                Map.entry("ancient_debris", Blocks.BROWN_TERRACOTTA), Map.entry("tnt", Blocks.RED_CONCRETE),
                Map.entry("farmland", Blocks.DIRT), Map.entry("dirt_path", Blocks.DIRT), Map.entry("snow", Blocks.SNOW_BLOCK),
                Map.entry("chest", Blocks.OAK_PLANKS), Map.entry("trapped_chest", Blocks.OAK_PLANKS), Map.entry("barrel", Blocks.SPRUCE_PLANKS),
                Map.entry("cactus", Blocks.GREEN_CONCRETE), Map.entry("bamboo", Blocks.LIME_TERRACOTTA),
                Map.entry("furnace", Blocks.COBBLESTONE), Map.entry("blast_furnace", Blocks.COBBLESTONE), Map.entry("smoker", Blocks.COBBLESTONE),
                Map.entry("dispenser", Blocks.COBBLESTONE), Map.entry("dropper", Blocks.COBBLESTONE), Map.entry("spawner", Blocks.COBBLED_DEEPSLATE));
        private static final String[] SUFFIXES = {"_slab", "_stairs", "_wall", "_fence_gate", "_fence", "_door", "_trapdoor",
                "_pressure_plate", "_button", "_carpet", "_pane", "_bars"};
        private static final String[] ENDINGS = {"", "s", "_planks", "_block", "_wool"};

        private static String path(BlockState state) { return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath(); }

        private static boolean plain(BlockState state) {
            return !state.hasBlockEntity() && state.getRenderShape() == RenderShape.MODEL
                    && wholeCube(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) && !(state.getBlock() instanceof LeavesBlock);
        }

        /** Plain whole blocks of every colour, to stand in for a block nothing else is known of. */
        private static final Block[] PALETTE = {
                Blocks.WHITE_CONCRETE, Blocks.ORANGE_CONCRETE, Blocks.MAGENTA_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE, Blocks.YELLOW_CONCRETE,
                Blocks.LIME_CONCRETE, Blocks.PINK_CONCRETE, Blocks.GRAY_CONCRETE, Blocks.LIGHT_GRAY_CONCRETE, Blocks.CYAN_CONCRETE,
                Blocks.PURPLE_CONCRETE, Blocks.BLUE_CONCRETE, Blocks.BROWN_CONCRETE, Blocks.GREEN_CONCRETE, Blocks.RED_CONCRETE,
                Blocks.BLACK_CONCRETE, Blocks.TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.MAGENTA_TERRACOTTA,
                Blocks.LIGHT_BLUE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA, Blocks.LIME_TERRACOTTA, Blocks.PINK_TERRACOTTA, Blocks.GRAY_TERRACOTTA,
                Blocks.LIGHT_GRAY_TERRACOTTA, Blocks.CYAN_TERRACOTTA, Blocks.PURPLE_TERRACOTTA, Blocks.BLUE_TERRACOTTA, Blocks.BROWN_TERRACOTTA,
                Blocks.GREEN_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.BLACK_TERRACOTTA, Blocks.SMOOTH_STONE, Blocks.OAK_PLANKS,
                Blocks.SPRUCE_PLANKS, Blocks.BIRCH_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.SMOOTH_SANDSTONE, Blocks.QUARTZ_BLOCK,
                Blocks.OBSIDIAN, Blocks.NETHERRACK, Blocks.END_STONE, Blocks.SNOW_BLOCK, Blocks.MOSS_BLOCK, Blocks.PRISMARINE_BRICKS};
        private static final Map<MapColor, BlockState> COLOURED = new ConcurrentHashMap<>();

        /**
         * A plain whole block of about the colour a block has on a map: what a bed, a chest of another mod's or any
         * block nothing else is known of is made of when it is 128 blocks wide. Smooth stone for a block with no colour.
         */
        static BlockState coloured(BlockState state) {
            MapColor colour = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (colour == MapColor.NONE) return FALLBACK;
            return COLOURED.computeIfAbsent(colour, Bulk::nearest);
        }

        private static BlockState nearest(MapColor colour) {
            BlockState best = FALLBACK;
            long least = Long.MAX_VALUE;
            for (Block block : PALETTE) {
                int have = block.defaultMapColor().col, want = colour.col;
                long red = (have >> 16 & 255) - (want >> 16 & 255), green = (have >> 8 & 255) - (want >> 8 & 255), blue = (have & 255) - (want & 255);
                long off = red * red + green * green + blue * blue;
                if (off < least) {
                    least = off;
                    best = block.defaultBlockState();
                }
            }
            return best;
        }

        /** What a whole-cube block's region is made of. */
        static BlockState of(BlockState state) {
            String path = path(state);
            if (path.endsWith("_ore")) return oreRock(path);
            Block standIn = STAND_INS.get(path);
            if (standIn != null) return standIn.defaultBlockState();
            if (path.contains("copper") && !path.endsWith("_ore")) return Blocks.ORANGE_TERRACOTTA.defaultBlockState();
            return plain(state) ? state : substitute(state);
        }

        /** The ore scattered through an ore block's region, or null for any other block. */
        static @Nullable BlockState sparse(BlockState state) { return path(state).endsWith("_ore") ? state : null; }

        private static BlockState oreRock(String path) {
            return (path.startsWith("deepslate_") ? Blocks.DEEPSLATE : path.startsWith("nether_") ? Blocks.NETHERRACK : Blocks.STONE).defaultBlockState();
        }

        /** A whole-cube block to build a shaped block (a slab, stairs, a chest) from: the block it is cut from, where there is one. */
        static BlockState substitute(BlockState state) {
            String path = path(state);
            Block standIn = STAND_INS.get(path);
            if (standIn != null && plain(standIn.defaultBlockState())) return standIn.defaultBlockState();
            for (String suffix : SUFFIXES) {
                if (!path.endsWith(suffix)) continue;
                String base = path.substring(0, path.length() - suffix.length());
                for (String ending : ENDINGS) {
                    ResourceLocation id = ResourceLocation.fromNamespaceAndPath(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace(), base + ending);
                    if (!BuiltInRegistries.BLOCK.containsKey(id)) continue;
                    BlockState found = BuiltInRegistries.BLOCK.get(id).defaultBlockState();
                    if (!plain(found)) continue;
                    Block again = STAND_INS.get(base + ending);
                    return again != null ? again.defaultBlockState() : found;
                }
            }
            return coloured(state);
        }
    }
}
