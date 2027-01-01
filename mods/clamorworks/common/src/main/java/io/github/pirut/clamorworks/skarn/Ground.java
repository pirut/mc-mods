package io.github.pirut.clamorworks.skarn;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Finding and changing natural ground, in world generation and in a live level (demo, spreading geodes) alike. */
final class Ground {
    /** No natural ground here: water, a building, the void. */
    static final int NONE = Integer.MIN_VALUE;

    /** The height of the topmost natural ground block at a column, seen through plants, snow and trees; or {@link #NONE}. */
    static int find(WorldGenLevel level, int x, int z) {
        Heightmap.Types type = level instanceof WorldGenRegion ? Heightmap.Types.WORLD_SURFACE_WG : Heightmap.Types.WORLD_SURFACE;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(x, level.getHeight(type, x, z) - 1, z);
        for (int i = 0; i < 32 && at.getY() > level.getMinBuildHeight(); i++) {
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
        Heightmap.Types type = level instanceof WorldGenRegion ? Heightmap.Types.OCEAN_FLOOR_WG : Heightmap.Types.OCEAN_FLOOR;
        int y = level.getHeight(type, x, z) - 1;
        return y > level.getMinBuildHeight() && isGround(level.getBlockState(new BlockPos(x, y, z))) ? y : NONE;
    }

    static boolean isGround(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.TERRACOTTA)
                || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.CALCITE) || s.is(Blocks.SANDSTONE)
                || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.STONE) || s.is(Blocks.COBBLESTONE);
    }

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
