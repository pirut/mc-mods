package io.github.pirut.clamorworks.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Looks at the world only where it really is there, and never waits for it. {@link Level#isLoaded} is true on a server as soon as a chunk
 * is on its way; {@link Level#getBlockState} then stops the whole game until it has come, and the block entities that come along may change
 * the very list one is going through. So outside of a block's own chunk: these instead. Main thread only, on either side.
 */
public final class Chunks {
    /** The chunk, or null if it isn't there now. */
    @Nullable
    public static LevelChunk now(Level level, int chunkX, int chunkZ) {
        return level.getChunkSource().getChunkNow(chunkX, chunkZ);
    }

    /** The chunk a position is in, or null if it isn't there now. */
    @Nullable
    public static LevelChunk now(Level level, BlockPos pos) {
        return now(level, SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    /** Whether its chunk is there now: in place of {@link Level#isLoaded}. True also above and below the world. */
    public static boolean there(Level level, BlockPos pos) {
        return now(level, pos) != null;
    }

    /**
     * The same for all land within {@code around} blocks (15 at most) to every side. For what has an effect on its neighbours, or asks them: a
     * double chest, redstone, a block that changes.
     */
    public static boolean there(Level level, BlockPos pos, int around) {
        int x0 = pos.getX() - around >> 4, x1 = pos.getX() + around >> 4, z0 = pos.getZ() - around >> 4, z1 = pos.getZ() + around >> 4;
        return now(level, x0, z0) != null && (x0 == x1 || now(level, x1, z0) != null) && (z0 == z1 || now(level, x0, z1) != null)
                && (x0 == x1 || z0 == z1 || now(level, x1, z1) != null);
    }

    /** The block at a position, or null if its chunk isn't there now. Above and below the world there is air. */
    @Nullable
    public static BlockState state(Level level, BlockPos pos) {
        LevelChunk chunk = now(level, pos);
        if (chunk == null) return null;
        return level.isOutsideBuildHeight(pos) ? Blocks.VOID_AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    /** The block entity at a position, or null if there is none or its chunk isn't there now. */
    @Nullable
    public static BlockEntity entity(Level level, BlockPos pos) {
        LevelChunk chunk = now(level, pos);
        return chunk == null || level.isOutsideBuildHeight(pos) ? null : chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE);
    }

    /**
     * Whether blocks run there: machines, arms and turrets in land that is loaded but too far from everybody stand still. What works on
     * their behalf, like the power grid, has to leave them out.
     */
    public static boolean ticks(Level level, BlockPos pos) {
        return level.shouldTickBlocksAt(pos);
    }

    private Chunks() {}
}
