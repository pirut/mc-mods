package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.swarm.FlowField;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The land as the swarm sees it, read straight from loaded chunks: for the flow field one height and one cost a column, for a single
 * Skarn the floor under its feet. Never loads a chunk. Keeps the last chunk at hand, so neighbours are cheap to ask about.
 */
final class Land implements io.github.pirut.clamorworks.core.swarm.Ground {
    /** How far below the top of a column its floor is looked for: under trees, walls and machines. */
    private static final int DEEP = 24;
    /** What breaking a block is worth in blocks of walking, for each point of its toughness. */
    private static final float DETOUR = 1.4f;
    /** {@link #stand}: something is in the way. */
    static final double WALL = Double.POSITIVE_INFINITY;
    /** {@link #stand}: nothing underfoot for a long way down. */
    static final double PIT = Double.NEGATIVE_INFINITY;

    private final ServerLevel level;
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    @Nullable
    private LevelChunk chunk;
    private int chunkX = Integer.MIN_VALUE, chunkZ;
    private final int bottom;

    private int lastX = Integer.MIN_VALUE, lastZ;
    private float lastCost;

    Land(ServerLevel level) {
        this.level = level;
        bottom = level.getMinBuildHeight();
    }

    /** Once a tick: chunks may have come and gone. */
    void fresh() {
        chunkX = Integer.MIN_VALUE;
        chunk = null;
    }

    @Nullable
    LevelChunk chunk(int x, int z) {
        int cx = x >> 4, cz = z >> 4;
        if (cx != chunkX || cz != chunkZ) {
            chunkX = cx;
            chunkZ = cz;
            chunk = level.getChunkSource().getChunkNow(cx, cz);
        }
        return chunk;
    }

    boolean loaded(int chunkX, int chunkZ) {
        return level.getChunkSource().getChunkNow(chunkX, chunkZ) != null;
    }

    /** The block there; null if its chunk isn't loaded. */
    @Nullable
    BlockState state(int x, int y, int z) {
        LevelChunk c = chunk(x, z);
        return c == null ? null : c.getBlockState(at.set(x, y, z));
    }

    // ------------------------------------------------------------------ for the flow field

    @Override
    public int height(int x, int z) {
        lastX = x;
        lastZ = z;
        lastCost = 0;
        LevelChunk c = chunk(x, z);
        if (c == null) return NONE;
        int top = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (top < bottom) return NONE;
        float wall = 0;
        // A tree's crown is nothing to them: the ground is looked for below it
        boolean crown = true;
        int y = top;
        for (; y >= bottom && y > top - DEEP; y--) {
            Solid s = Solid.of(c.getBlockState(at.set(x, y, z)));
            if (s.fluid) {
                // They wade: slow, but there is always a way
                lastCost = 2.5f + wall;
                return y;
            }
            if (s.ground) {
                // Short things underfoot are walked over
                lastCost = 1 + wall;
                return y + 1;
            }
            if (s.top <= 0) {
                if (crown) {
                    wall = 0;
                    continue;
                }
                // Open underneath: all of it was a floor in the air, or something standing on one
                break;
            }
            crown &= s.plant;
            // Belts and slabs are steps, not walls. Only the lowest blocks have to be broken to get through.
            if (s.top > 0.9f || y < top) wall = s.toughness < 0 ? Float.POSITIVE_INFINITY : Math.min(400, s.toughness * DETOUR + Math.min(wall, 40));
        }
        if (crown) {
            // Leaves and trunks all the way down: a mangrove, or a tree in the air
            lastCost = 3;
            return top + 1;
        }
        int thick = top - y;
        // A floor one or two thick is for standing on; more is a wall on a floor one thick
        if (thick <= 2) {
            lastCost = 1;
            return top + 1;
        }
        lastCost = 1 + wall;
        return y + 2;
    }

    @Override
    public float cost(int x, int z) {
        if (x != lastX || z != lastZ) height(x, z);
        return lastCost <= 0 ? FlowField.FAR : lastCost;
    }

    // ------------------------------------------------------------------ for one pair of feet

    /**
     * The floor in a column for someone at height {@code y} who can step up {@code step} and is {@code tall} blocks tall: a y to stand at,
     * {@link #WALL} or {@link #PIT}. An unloaded chunk is a wall.
     */
    double stand(int x, int z, double y, float step, float tall) {
        LevelChunk c = chunk(x, z);
        if (c == null) return WALL;
        int from = floor(y + step + 0.001);
        for (int by = from; by >= from - 8 && by >= bottom; by--) {
            Solid s = Solid.of(c.getBlockState(at.set(x, by, z)));
            double top;
            if (s.top > 0) {
                top = by + s.top;
                if (top > y + step + 0.001) return WALL;
            } else if (s.fluid) {
                // At the surface they stand in it to the knees; farther down it holds them up
                boolean deep = by < from && Solid.of(c.getBlockState(at.set(x, by + 1, z))).fluid;
                top = deep ? by + 1 : by + 0.4;
                if (top > y + step) continue;
            } else {
                continue;
            }
            for (int up = floor(top + 0.02); up < top + tall - 0.1; up++) {
                if (up != by && Solid.of(c.getBlockState(at.set(x, up, z))).top > 0) return WALL;
            }
            return top;
        }
        return PIT;
    }

    /** The lowest block in a column that stops someone from walking in, or null if none can be broken. */
    @Nullable
    BlockPos barrier(int x, int z, double y, float step, float tall) {
        LevelChunk c = chunk(x, z);
        if (c == null) return null;
        int feet = floor(y + 0.01), head = floor(y + Math.max(tall, step + 0.9));
        for (int by = feet; by <= head; by++) {
            Solid s = Solid.of(c.getBlockState(at.set(x, by, z)));
            if (s.top <= 0 || s.toughness < 0) continue;
            // What can be stepped on stays, unless nothing else is in the way
            if (by + s.top <= y + step + 0.001) continue;
            return at.immutable();
        }
        return null;
    }

    private static int floor(double d) {
        int i = (int) d;
        return d < i ? i - 1 : i;
    }
}
