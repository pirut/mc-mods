package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.MicroSpace;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.DeadBushBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.TallFlowerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * The plants of the normal world, seen from the micro-world: a tuft of grass is a stand of blades a hundred blocks
 * tall, a poppy a tower with a red crown. Each is worked out block by block from where it is in its normal block's
 * region, so no plant is ever stored. Heights run from a little under the region's floor (the ground on the block
 * below lies under its top, and a plant is rooted in it) to the top of a two-block plant's upper half.
 */
final class GiantPlants {
    private GiantPlants() {}

    /** How far under its region's floor a plant starts: the deepest the ground can lie, and a little. */
    static final int ROOT = Profile.DEEPEST + 2;
    private static final int SCALE = MicroSpace.SCALE, MIDDLE = SCALE / 2;

    private static BlockState state(Block block) { return block.defaultBlockState(); }
    private static final BlockState[] GREENS = {state(Blocks.MOSS_BLOCK), state(Blocks.MOSS_BLOCK), state(Blocks.MOSS_BLOCK),
            state(Blocks.LIME_TERRACOTTA), state(Blocks.GREEN_TERRACOTTA)};
    private static final BlockState[] FERN_GREENS = {state(Blocks.GREEN_TERRACOTTA), state(Blocks.MOSS_BLOCK), state(Blocks.GREEN_WOOL)};
    private static final BlockState[] DRY = {state(Blocks.OAK_WOOD), state(Blocks.SPRUCE_WOOD), state(Blocks.STRIPPED_SPRUCE_WOOD)};
    private static final BlockState[] CRIMSON = {state(Blocks.NETHER_WART_BLOCK), state(Blocks.RED_TERRACOTTA)};
    private static final BlockState[] WARPED = {state(Blocks.WARPED_WART_BLOCK), state(Blocks.CYAN_TERRACOTTA)};
    private static final BlockState STEM_GREEN = state(Blocks.MOSS_BLOCK), MUSHROOM_STEM = state(Blocks.MUSHROOM_STEM),
            RED_CAP = state(Blocks.RED_MUSHROOM_BLOCK), BROWN_CAP = state(Blocks.BROWN_MUSHROOM_BLOCK),
            CANE = state(Blocks.LIME_TERRACOTTA), CANE_RING = state(Blocks.GREEN_TERRACOTTA), YELLOW = state(Blocks.YELLOW_WOOL);

    /** A flower's head: its petals and its middle, how wide and how tall. */
    private record Head(BlockState petals, BlockState middle, int reach, int rise) {}
    private static Head head(Block petals, Block middle, int reach, int rise) { return new Head(state(petals), state(middle), reach, rise); }
    private static final Head PLAIN_HEAD = head(Blocks.WHITE_WOOL, Blocks.YELLOW_WOOL, 17, 6);
    private static final Map<Block, Head> HEADS = Map.ofEntries(
            Map.entry(Blocks.DANDELION, head(Blocks.YELLOW_WOOL, Blocks.YELLOW_WOOL, 14, 10)),
            Map.entry(Blocks.POPPY, head(Blocks.RED_WOOL, Blocks.BLACK_WOOL, 17, 7)),
            Map.entry(Blocks.BLUE_ORCHID, head(Blocks.LIGHT_BLUE_WOOL, Blocks.WHITE_WOOL, 15, 8)),
            Map.entry(Blocks.ALLIUM, head(Blocks.MAGENTA_WOOL, Blocks.MAGENTA_WOOL, 14, 14)),
            Map.entry(Blocks.AZURE_BLUET, head(Blocks.WHITE_WOOL, Blocks.YELLOW_WOOL, 15, 6)),
            Map.entry(Blocks.RED_TULIP, head(Blocks.RED_WOOL, Blocks.RED_WOOL, 10, 15)),
            Map.entry(Blocks.ORANGE_TULIP, head(Blocks.ORANGE_WOOL, Blocks.ORANGE_WOOL, 10, 15)),
            Map.entry(Blocks.WHITE_TULIP, head(Blocks.WHITE_WOOL, Blocks.WHITE_WOOL, 10, 15)),
            Map.entry(Blocks.PINK_TULIP, head(Blocks.PINK_WOOL, Blocks.PINK_WOOL, 10, 15)),
            Map.entry(Blocks.OXEYE_DAISY, head(Blocks.WHITE_WOOL, Blocks.YELLOW_WOOL, 18, 6)),
            Map.entry(Blocks.CORNFLOWER, head(Blocks.BLUE_WOOL, Blocks.LIGHT_BLUE_WOOL, 15, 8)),
            Map.entry(Blocks.LILY_OF_THE_VALLEY, head(Blocks.WHITE_WOOL, Blocks.WHITE_WOOL, 9, 12)),
            Map.entry(Blocks.WITHER_ROSE, head(Blocks.BLACK_WOOL, Blocks.GRAY_WOOL, 15, 9)),
            Map.entry(Blocks.TORCHFLOWER, head(Blocks.ORANGE_WOOL, Blocks.YELLOW_WOOL, 9, 16)),
            Map.entry(Blocks.SUNFLOWER, head(Blocks.YELLOW_WOOL, Blocks.BROWN_WOOL, 27, 7)),
            Map.entry(Blocks.LILAC, head(Blocks.MAGENTA_WOOL, Blocks.PINK_WOOL, 18, 30)),
            Map.entry(Blocks.ROSE_BUSH, head(Blocks.RED_WOOL, Blocks.RED_WOOL, 19, 14)),
            Map.entry(Blocks.PEONY, head(Blocks.PINK_WOOL, Blocks.WHITE_WOOL, 21, 16)));

    /** Whether a block that players walk through is a plant with a giant form. */
    static boolean known(BlockState plant) {
        Block block = plant.getBlock();
        return block instanceof BushBlock || block instanceof SugarCaneBlock;
    }

    /** The lower block of the plant a block belongs to: itself, or the block under the upper half of a two-block plant. */
    private static boolean upper(BlockState plant) {
        return plant.getBlock() instanceof DoublePlantBlock && plant.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
    }

    /**
     * The block of a giant plant at a place in its normal block's region, or null where the plant has none.
     *
     * @param nx the normal block's position; {@code ny} tells one plant from the one over it
     * @param lx where in the region, 0 to 127 across; {@code ly} runs from {@code -ROOT} up
     */
    static @Nullable BlockState at(BlockState plant, long seed, int nx, int ny, int nz, int lx, int ly, int lz) {
        Block block = plant.getBlock();
        int y = ly;
        if (upper(plant)) {
            y += SCALE;
            ny--;
        }
        boolean tall = block instanceof DoublePlantBlock;
        if (block instanceof SugarCaneBlock) return cane(Noise.hash(seed ^ 0x51CA, nx, nz), lx, y, lz);
        long roll = Noise.hash(seed ^ 0x9A17, nx, ny, nz);
        if (block instanceof FlowerBlock || block instanceof TallFlowerBlock) return flower(HEADS.getOrDefault(block, PLAIN_HEAD), roll, tall, lx, y, lz);
        if (block instanceof MushroomBlock) return mushroom(block == Blocks.RED_MUSHROOM, roll, lx, y, lz, MUSHROOM_STEM, block == Blocks.RED_MUSHROOM ? RED_CAP : BROWN_CAP);
        if (block instanceof FungusBlock) {
            boolean crimson = block == Blocks.CRIMSON_FUNGUS;
            return mushroom(true, roll, lx, y, lz, state(crimson ? Blocks.CRIMSON_HYPHAE : Blocks.WARPED_HYPHAE), crimson ? CRIMSON[0] : WARPED[0]);
        }
        if (block instanceof SaplingBlock) return sapling(block, roll, lx, y, lz);
        if (block instanceof DeadBushBlock) return blades(DRY, roll, 6, 70, 34, 2.4, false, lx, y, lz);
        String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
        if (path.startsWith("crimson")) return blades(CRIMSON, roll, 6, 70, 26, 4, true, lx, y, lz);
        if (path.startsWith("warped") || path.equals("nether_sprouts")) return blades(WARPED, roll, 7, path.equals("nether_sprouts") ? 40 : 70, 26, 4, true, lx, y, lz);
        if (path.contains("fern")) return blades(FERN_GREENS, roll, 9, tall ? 190 : 84, 40, 6, true, lx, y, lz);
        return blades(GREENS, roll, 6 + (int) (roll & 3), tall ? 215 : 104, 30, 5.5, true, lx, y, lz);
    }

    /**
     * A stand of blades. Each rises from near the middle of the block, leans further out the higher it gets, and
     * narrows to a point; a blade is flat, wide across its lean and thin along it.
     */
    private static @Nullable BlockState blades(BlockState[] colours, long roll, int count, int height, int lean, double width, boolean taper,
                                               int lx, int y, int lz) {
        if (y > height) return null;
        for (int blade = 0; blade < count; blade++) {
            long own = Noise.hash(roll, blade, 0x7F);
            double baseX = MIDDLE + (own % 57) - 28, baseZ = MIDDLE + ((own >> 8) % 57) - 28;
            double angle = ((own >> 16) % 628) / 100.0, cos = Math.cos(angle), sin = Math.sin(angle);
            double tallness = height * (0.55 + ((own >> 28) % 46) / 100.0);
            if (y > tallness) continue;
            double along = (y + ROOT) / (tallness + ROOT);
            double reach = Math.min(lean, 26) * along * along;
            double dx = lx + 0.5 - (baseX + cos * reach), dz = lz + 0.5 - (baseZ + sin * reach);
            double across = Math.abs(-dx * sin + dz * cos), through = Math.abs(dx * cos + dz * sin);
            double wide = taper ? width * Math.pow(1 - along, 0.8) + 0.9 : width, thin = Math.max(1.2, wide * 0.45);
            if (across * across / (wide * wide) + through * through / (thin * thin) <= 1) return colours[(int) ((own >> 40) % colours.length)];
        }
        return null;
    }

    private static @Nullable BlockState flower(Head head, long roll, boolean tall, int lx, int y, int lz) {
        int height = (tall ? 172 : 74) + (int) (roll % 22);
        double angle = ((roll >> 8) % 628) / 100.0, lean = 6 + (roll >> 20) % 9;
        double baseX = MIDDLE + ((roll >> 28) % 21) - 10, baseZ = MIDDLE + ((roll >> 36) % 21) - 10;
        double along = Math.clamp((y + ROOT) / (double) (height + ROOT), 0, 1);
        double stemX = baseX + Math.cos(angle) * lean * along * along, stemZ = baseZ + Math.sin(angle) * lean * along * along;
        double dx = lx + 0.5 - stemX, dz = lz + 0.5 - stemZ;
        // The head, on the top of the stem.
        double topX = baseX + Math.cos(angle) * lean, topZ = baseZ + Math.sin(angle) * lean;
        double hx = lx + 0.5 - topX, hz = lz + 0.5 - topZ, hy = y - height;
        double flat = hx * hx + hz * hz;
        if (flat + (hy - 2) * (hy - 2) <= 36 && head.petals() != head.middle()) return head.middle();
        if (flat / (double) (head.reach() * head.reach()) + hy * hy / (double) (head.rise() * head.rise()) <= 1) return head.petals();
        if (y <= height && dx * dx + dz * dz <= 7.5) return STEM_GREEN;
        // Leaves low on the stem.
        return blades(GREENS, roll ^ 0x1EAF, 3, tall ? 80 : 38, 30, 5, true, lx, y, lz);
    }

    private static @Nullable BlockState mushroom(boolean domed, long roll, int lx, int y, int lz, BlockState stem, BlockState cap) {
        int height = 40 + (int) (roll % 12);
        double dx = lx + 0.5 - (MIDDLE + ((roll >> 8) % 17) - 8), dz = lz + 0.5 - (MIDDLE + ((roll >> 16) % 17) - 8);
        double flat = dx * dx + dz * dz;
        if (y <= height && flat <= 36) return stem;
        double up = y - height;
        if (!domed) return up >= 0 && up < 8 && flat <= (31 - up) * (31 - up) ? cap : null;
        if (up < 0) return null;
        double outer = flat / (27.0 * 27) + up * up / (23.0 * 23), inner = flat / (21.0 * 21) + up * up / (17.0 * 17);
        if (outer > 1 || inner < 1 && up > 0) return null;
        // White spots on the cap, where a coarse grid over it says so.
        boolean spot = Noise.hash(roll, (int) Math.floor(dx / 9), (int) Math.floor(dz / 9)) % 4 == 0 && outer > 0.72;
        return spot && cap == RED_CAP ? MUSHROOM_STEM : cap;
    }

    private static @Nullable BlockState sapling(Block sapling, long roll, int lx, int y, int lz) {
        String wood = BuiltInRegistries.BLOCK.getKey(sapling).getPath().replace("_sapling", "");
        Block log = named(wood + "_log", Blocks.OAK_LOG), leaves = named(wood + "_leaves", Blocks.OAK_LEAVES);
        double dx = lx + 0.5 - MIDDLE, dz = lz + 0.5 - MIDDLE, up = y - 74;
        if (y <= 62 && dx * dx + dz * dz <= 14) return log.defaultBlockState();
        double crown = (dx * dx + dz * dz) / (25.0 * 25) + up * up / (29.0 * 29);
        if (crown > 1 || crown < 0.62) return null;
        BlockState state = leaves.defaultBlockState();
        return state.hasProperty(LeavesBlock.PERSISTENT) ? state.setValue(LeavesBlock.PERSISTENT, true) : state;
    }

    private static Block named(String path, Block otherwise) {
        return BuiltInRegistries.BLOCK.getOptional(net.minecraft.resources.ResourceLocation.withDefaultNamespace(path)).orElse(otherwise);
    }

    /** Three canes, straight up through the whole block so that one cane stands on the next. */
    private static @Nullable BlockState cane(long roll, int lx, int y, int lz) {
        for (int cane = 0; cane < 3; cane++) {
            long own = Noise.hash(roll, cane, 0x3C);
            double dx = lx + 0.5 - (MIDDLE + (own % 61) - 30), dz = lz + 0.5 - (MIDDLE + ((own >> 8) % 61) - 30);
            if (dx * dx + dz * dz <= 30) return Math.floorMod(y, 40) < 3 ? CANE_RING : CANE;
        }
        return null;
    }
}
