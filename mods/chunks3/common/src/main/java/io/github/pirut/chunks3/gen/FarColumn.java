package io.github.pirut.chunks3.gen;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * One far-terrain column as a generator fills it: a stack of 16^3-voxel sections whose voxels are
 * 2^level blocks, each voxel holding the block that best stands for the blocks it covers.
 */
public final class FarColumn {
    /** The lowest section's Y in this level's section units; everything below counts as solid ground. */
    public int bottom;
    /** The column as runs. With sections too, both hold the same; with none, the runs alone are the column. */
    @javax.annotation.Nullable public FarSurfacePacket packet;
    /** Sections from the bottom upward; null for one that is all air. Everything above is air. */
    public final List<LevelChunkSection> sections = new ArrayList<>();
    /**
     * For each voxel column (x + 16 z), how far its whole stack is lowered, in 1/{@link
     * io.github.pirut.chunks3.far.Far#DROP_UNIT} blocks, so its top meets the real ground
     * or water height; from 0 up to one voxel.
     */
    public final short[] drops = new short[256];

    /**
     * For a generator whose far columns are approximate (see {@link CubeGenerator#farColumnsApproximate}): which cube
     * columns have real generated cubes, whose summaries the far server lays over the column afterwards. A generator
     * leaves its own stand-in trees and buildings out of those, so real ones never stand beside guessed ones. Null
     * (nothing explored) when the far server does not track it, as in tests or for exact generators.
     */
    @javax.annotation.Nullable public Explored explored;

    /** Which cube columns hold real generated cubes. Any thread. */
    @FunctionalInterface
    public interface Explored {
        boolean explored(int cubeX, int cubeZ);
    }

    /** Whether the cube column holding block x, z is explored. */
    public boolean exploredAt(int blockX, int blockZ) { return explored != null && explored.explored(blockX >> 4, blockZ >> 4); }
}
