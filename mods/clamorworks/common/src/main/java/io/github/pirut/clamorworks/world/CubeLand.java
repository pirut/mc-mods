package io.github.pirut.clamorworks.world;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * What Clamorworks has to ask an engine that keeps a level's land in cubes of 16 x 16 x 16 instead of chunks: Chunks3, with Axis Mundi and its
 * own Cubic worlds, and Earth Platform. Such a level's blocks, light and heights come through {@link Level} as ever, but its chunks are empty
 * and 16 blocks high, so whatever asks a chunk, or a level for its lowest and highest block, goes wrong. Everybody else uses {@link Lands} and
 * {@link Chunks}, which ask here only where there is such a level. See {@link CubeEngine}.
 */
interface CubeLand {
    /** For {@link #ground} and {@link #water}: not worked out yet, or there is none. */
    int NONE = Integer.MIN_VALUE;

    /** The lowest and the highest block such a level can have. */
    int LOWEST = -16384, HIGHEST = 16383;

    /** Whether this engine keeps the level's land. Any thread. */
    boolean holds(Level level);

    /** Every block entity in one cube, by its place in cubes; none if it isn't loaded. */
    void things(Level level, int cx, int cy, int cz, Consumer<BlockEntity> out);

    /** The blocks of one cube, by its place in cubes; null if it isn't loaded. */
    @Nullable
    LevelChunkSection section(Level level, int cx, int cy, int cz);

    /** The highest block of a column between two heights that the heightmap would count, or {@code low - 1}. Only looks at what is loaded. */
    int top(Level level, Heightmap.Types type, int x, int z, int low, int high);

    /**
     * Whether the level has the heights of a column at hand. If not, asking it for them may have the engine work out the land there, or fetch its map
     * from the network, and the whole server waits.
     */
    boolean measured(Level level, int x, int z);

    /**
     * The topmost ground block of a column as the world makes it, before anybody built there.
     *
     * @param wait false: {@link #NONE} if that isn't known yet. true: works it out, which may take long or throw; never on the server's own thread
     */
    int ground(ServerLevel level, int x, int z, boolean wait);

    /** The topmost water block over that ground, or {@link #NONE} if it is dry. */
    int water(ServerLevel level, int x, int z);

    /** Keeps the cubes of a box loaded, the corners given in cubes, until so many ticks from now or until {@code holder} asks for others. */
    void keep(ServerLevel level, Object holder, int ticks, int x0, int y0, int z0, int x1, int y1, int z1);

    /** The lowest corner of the nether portal that the one with this lowest corner leads to within the same level; null if none is known. */
    @Nullable
    BlockPos linked(ServerLevel level, BlockPos corner);

    /** A block of the nether portal nearest to a column, at most {@code reach} blocks away: the game's own notes of them don't work in such a level. */
    @Nullable
    BlockPos portal(ServerLevel level, BlockPos near, int reach);

    /** Where a level that is made of several lands has skylight, as its lowest and highest block; null if that is everywhere. */
    @Nullable
    int[] sky(Level level);

    /** The heights at which such a level's parts begin, from the bottom up, and where the last one ends; null if it is all one. */
    @Nullable
    int[] bands(Level level);

    /** For people who look into a problem. */
    String name();
}
