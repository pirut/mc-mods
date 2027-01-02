package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.HomeLodes;
import io.github.pirut.clamorworks.world.Lands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Finding and changing natural ground, in world generation and in a live level (demo, spreading geodes) alike. */
final class Ground {
    /** No natural ground here: water, a building, the void. */
    static final int NONE = HomeLodes.NONE;

    /** The height of the topmost natural ground block at a column, seen through plants, snow and trees; or {@link #NONE}. */
    static int find(WorldGenLevel level, int x, int z) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(x, top(level, Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.WORLD_SURFACE, x, z), z);
        for (int i = 0, low = low(level); i < 32 && at.getY() > low; i++) {
            BlockState s = level.getBlockState(at);
            if (!s.getFluidState().isEmpty()) return NONE;
            if (isGround(s)) return at.getY();
            if (!s.canBeReplaced() && !s.is(BlockTags.LEAVES) && !s.is(BlockTags.LOGS) && !s.is(BlockTags.FLOWERS) && !s.is(BlockTags.SAPLINGS)) return NONE;
            at.move(0, -1, 0);
        }
        return NONE;
    }

    /** The same under water: the bed of a lake or the sea. For columns that are known to be wet. */
    static int bed(WorldGenLevel level, int x, int z) {
        int y = top(level, Heightmap.Types.OCEAN_FLOOR_WG, Heightmap.Types.OCEAN_FLOOR, x, z);
        return y > low(level) && isGround(level.getBlockState(new BlockPos(x, y, z))) ? y : NONE;
    }

    private static int top(WorldGenLevel level, Heightmap.Types making, Heightmap.Types live, int x, int z) {
        if (level instanceof WorldGenRegion || !(level instanceof Level l)) return level.getHeight(making, x, z) - 1;
        return (Lands.cubic(l) ? Lands.surface(l, live, x, z, Lands.height(l, Lands.OPEN)) : level.getHeight(live, x, z)) - 1;
    }

    private static int low(WorldGenLevel level) {
        return level instanceof Level l ? Lands.bottom(l) : level.getMinBuildHeight();
    }

    /**
     * In caves: the floor of a column that is nearest to a height, with {@code room} free blocks over it; its topmost block, which is of the Nether's own
     * rock, or {@link #NONE}.
     */
    static int cave(WorldGenLevel level, int x, int z, int near, int reach, int room) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i <= 2 * reach; i++) {
            int y = near + ((i & 1) == 0 ? i / 2 : -(i + 1) / 2);
            if (y <= low(level) + 2 || y + room >= high(level) || !isSoft(level.getBlockState(at.set(x, y + 1, z))) || !isNether(level.getBlockState(at.set(x, y, z)))) continue;
            boolean free = true;
            for (int up = 1; up <= room && free; up++) {
                BlockState s = level.getBlockState(at.set(x, y + up, z));
                free = s.getFluidState().isEmpty() && (s.isAir() || s.canBeReplaced() || s.getBlock() instanceof BushBlock);
            }
            if (free) return y;
        }
        return NONE;
    }

    /** Whether nobody built what is there: the Nether's own rock and ore, lava, air and what grows. */
    static boolean isWild(BlockState s) {
        return isNether(s) || isSoft(s) || s.getBlock() instanceof LodeBlock;
    }

    /** Nothing to stand on, with the mushrooms and fungi, which the game doesn't count as something that gives way. */
    private static boolean isSoft(BlockState s) {
        return isOpen(s) || s.getBlock() instanceof BushBlock;
    }

    /** How deep a hole under a shelf is filled up; over a deeper one it hangs. */
    private static final int FILLED = 8;

    /**
     * Makes one column of a level floor in the Nether: firm at {@code pos}, {@code free} blocks over it cut out of the rock, and no lava that runs in from
     * the side. Under it rock down to the next ground, or {@code hang} blocks of it where that is far.
     */
    static void shelf(WorldGenLevel level, BlockPos pos, int free, int hang) {
        BlockState rock = Blocks.BLACKSTONE.defaultBlockState();
        if (!isNether(level.getBlockState(pos))) level.setBlock(pos, rock, Block.UPDATE_CLIENTS);
        int deep = 0;
        while (deep < FILLED && isSoft(level.getBlockState(pos.below(deep + 1)))) deep++;
        for (int i = 1; i <= (deep == FILLED ? hang : deep); i++) level.setBlock(pos.below(i), rock, Block.UPDATE_CLIENTS);
        for (int up = 1; up <= free; up++) {
            BlockPos p = pos.above(up);
            if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (!level.getFluidState(p.relative(side)).isEmpty()) level.setBlock(p.relative(side), rock, Block.UPDATE_CLIENTS);
            }
        }
    }

    /** The first height above all blocks. */
    static int high(WorldGenLevel level) {
        return level instanceof Level l ? Lands.top(l) : level.getMaxBuildHeight();
    }

    static boolean isGround(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.TERRACOTTA)
                || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.CALCITE) || s.is(Blocks.SANDSTONE)
                || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.STONE) || s.is(Blocks.COBBLESTONE);
    }

    /** What the Nether is made of, as the world makes it. */
    static boolean isNether(BlockState s) {
        return s.is(BlockTags.BASE_STONE_NETHER) || s.is(BlockTags.NYLIUM) || s.is(Blocks.SOUL_SAND) || s.is(Blocks.SOUL_SOIL) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.NETHER_QUARTZ_ORE) || s.is(Blocks.NETHER_GOLD_ORE) || s.is(Blocks.ANCIENT_DEBRIS) || s.is(Blocks.GLOWSTONE) || s.is(Blocks.BONE_BLOCK);
    }

    /** Air, water, lava, and what grows: nothing that anybody could stand on. */
    static boolean isOpen(BlockState s) {
        return s.isAir() || !s.getFluidState().isEmpty() || s.canBeReplaced() || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS);
    }

    /** What the land itself is made of, with the ore in it and what lava leaves behind; no part of a building. */
    static boolean isLand(BlockState s) {
        return isGround(s) || s.is(BlockTags.COAL_ORES) || s.is(BlockTags.IRON_ORES) || s.is(BlockTags.COPPER_ORES) || s.is(BlockTags.ICE) || s.is(Blocks.OBSIDIAN) || s.is(Blocks.MAGMA_BLOCK);
    }

    /**
     * Rock from just below a block down to the next thing that isn't open, so that it doesn't hang over a hole. Over a very deep one it is a bridge
     * of a few blocks.
     */
    static void prop(WorldGenLevel level, BlockPos pos) {
        prop(level, pos, Blocks.STONE.defaultBlockState());
    }

    static void prop(WorldGenLevel level, BlockPos pos, BlockState rock) {
        int deep = 1, low = low(level);
        while (deep < DEEP && pos.getY() - deep > low && isOpen(level.getBlockState(pos.below(deep)))) deep++;
        if (deep == DEEP) deep = BRIDGE + 1;
        for (int i = 1; i < deep; i++) level.setBlock(pos.below(i), rock, Block.UPDATE_CLIENTS);
    }

    private static final int DEEP = 48, BRIDGE = 3;

    /** Replaces the top of a column and takes away the plant standing on it. */
    static void surface(WorldGenLevel level, BlockPos pos, BlockState with) {
        BlockPos up = pos.above();
        BlockState above = level.getBlockState(up);
        if (!above.isAir() && above.canBeReplaced() && above.getFluidState().isEmpty()) {
            // Tall plants have a second half
            BlockPos up2 = up.above();
            if (level.getBlockState(up2).is(above.getBlock())) level.setBlock(up2, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(up, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(pos, with, Block.UPDATE_CLIENTS);
    }

    private Ground() {}
}
