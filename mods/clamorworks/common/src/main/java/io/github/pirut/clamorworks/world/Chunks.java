package io.github.pirut.clamorworks.world;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * Looks at the world only where it really is there, and never waits for it. {@link Level#isLoaded} is true on a server as soon as a chunk
 * is on its way; {@link Level#getBlockState} then stops the whole game until it has come, and the block entities that come along may change
 * the very list one is going through. So outside of a block's own chunk: these instead. Main thread only, on either side.
 *
 * <p>In worlds whose land is kept in cubes ({@link Lands#cubic}) a chunk is an empty stand-in and a place may be loaded while the one above it
 * isn't. These know that; whoever asks a {@link LevelChunk} itself for blocks, heights or block entities doesn't.
 */
public final class Chunks {
    /** The chunk, or null if it isn't there now. Where land is kept in cubes it has nothing in it. */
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
        if (Lands.cubic(level)) return level.isLoaded(pos) || Lands.outside(level, pos);
        return now(level, pos) != null;
    }

    /**
     * The same for all land within {@code around} blocks (15 at most) to every side. For what has an effect on its neighbours, or asks them: a
     * double chest, redstone, a block that changes.
     */
    public static boolean there(Level level, BlockPos pos, int around) {
        int x0 = pos.getX() - around >> 4, x1 = pos.getX() + around >> 4, z0 = pos.getZ() - around >> 4, z1 = pos.getZ() + around >> 4;
        if (Lands.cubic(level)) {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int i = 0; i < 8; i++) if (!there(level, p.setWithOffset(pos, (i & 1) == 0 ? -around : around, (i & 2) == 0 ? -around : around, (i & 4) == 0 ? -around : around))) return false;
            return true;
        }
        return now(level, x0, z0) != null && (x0 == x1 || now(level, x1, z0) != null) && (z0 == z1 || now(level, x0, z1) != null)
                && (x0 == x1 || z0 == z1 || now(level, x1, z1) != null);
    }

    /** The block at a position, or null if its chunk isn't there now. Above and below the world there is air. */
    @Nullable
    public static BlockState state(Level level, BlockPos pos) {
        if (Lands.cubic(level)) return there(level, pos) ? level.getBlockState(pos) : null;
        LevelChunk chunk = now(level, pos);
        if (chunk == null) return null;
        return level.isOutsideBuildHeight(pos) ? Blocks.VOID_AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    /** The block entity at a position, or null if there is none or its chunk isn't there now. */
    @Nullable
    public static BlockEntity entity(Level level, BlockPos pos) {
        if (Lands.cubic(level)) return level.isLoaded(pos) ? level.getBlockEntity(pos) : null;
        LevelChunk chunk = now(level, pos);
        return chunk == null || level.isOutsideBuildHeight(pos) ? null : chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE);
    }

    /** How far up and down {@link #things} looks for all there is at a place. */
    public static final int ALL = 128;

    /**
     * The block entities of a column of 16 x 16 blocks that are there now: all of them, or where land is kept in cubes those of the cubes within
     * {@code reach} blocks of the height {@code y}. A list of its own, so the land may change while one goes through it.
     */
    public static List<BlockEntity> things(Level level, int chunkX, int chunkZ, int y, int reach) {
        CubeLand cubes = Lands.engine(level);
        if (cubes == null) {
            LevelChunk chunk = now(level, chunkX, chunkZ);
            return chunk == null || chunk.getBlockEntities().isEmpty() ? List.of() : new ArrayList<>(chunk.getBlockEntities().values());
        }
        List<BlockEntity> out = new ArrayList<>();
        for (int cy = y - reach >> 4; cy <= y + reach >> 4; cy++) cubes.things(level, chunkX, cy, chunkZ, out::add);
        return out;
    }

    /** The same for blocks, in pieces of 16 x 16 x 16: to count through many of them. Empty if nothing of it is there. */
    public static List<LevelChunkSection> sections(Level level, int chunkX, int chunkZ, int y, int reach) {
        CubeLand cubes = Lands.engine(level);
        if (cubes == null) {
            LevelChunk chunk = now(level, chunkX, chunkZ);
            return chunk == null ? List.of() : List.of(chunk.getSections());
        }
        List<LevelChunkSection> out = new ArrayList<>();
        for (int cy = y - reach >> 4; cy <= y + reach >> 4; cy++) {
            LevelChunkSection s = cubes.section(level, chunkX, cy, chunkZ);
            if (s != null) out.add(s);
        }
        return out;
    }

    /** The piece of land that is loaded and saved as one, as a number: a chunk, or a cube. */
    public static long piece(Level level, BlockPos pos) {
        return Lands.cubic(level) ? SectionPos.asLong(pos) : ChunkPos.asLong(pos);
    }

    /** Has the land at a position saved, if it is there: what one of its block entities would be saved with has changed. */
    public static boolean changed(Level level, BlockPos pos) {
        if (Lands.cubic(level)) {
            if (!level.isLoaded(pos)) return false;
            level.blockEntityChanged(pos);
            return true;
        }
        LevelChunk chunk = now(level, pos);
        if (chunk != null) chunk.setUnsaved(true);
        return chunk != null;
    }

    /**
     * Whether creatures move at the ground of a column, near the height {@code y}: in place of {@code isPositionEntityTicking}, which doesn't know
     * that the ground may be missing in land kept in cubes.
     */
    public static boolean alive(ServerLevel level, double x, double y, double z) {
        BlockPos at = BlockPos.containing(x, y, z);
        if (!level.isPositionEntityTicking(at)) return false;
        return !Lands.cubic(level) || level.isLoaded(at.atY(Lands.surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ(), y) - 1));
    }

    /**
     * Keeps the land round a position loaded for a while, where tickets on chunks don't do that: {@code reach} chunks to each side, and as many cubes
     * up and down. Call it again in time, with an equal {@code holder}, to keep it longer or to move on. Does nothing in other worlds.
     */
    public static void keep(ServerLevel level, Object holder, int ticks, BlockPos pos, int reach) {
        CubeLand cubes = Lands.engine(level);
        int x = pos.getX() >> 4, y = pos.getY() >> 4, z = pos.getZ() >> 4;
        if (cubes != null) cubes.keep(level, holder, ticks, x - reach, y - reach, z - reach, x + reach, y + reach, z + reach);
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
