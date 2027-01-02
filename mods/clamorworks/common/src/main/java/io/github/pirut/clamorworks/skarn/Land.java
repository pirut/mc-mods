package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.swarm.Cave;
import io.github.pirut.clamorworks.core.swarm.FlowField;
import io.github.pirut.clamorworks.world.Lands;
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
final class Land implements io.github.pirut.clamorworks.core.swarm.Ground, Cave {
    /** How far below the top of a column its floor is looked for: under trees, walls and machines. */
    private static final int DEEP = 24;
    /** What breaking a block is worth in blocks of walking, for each point of its toughness. */
    private static final float DETOUR = 1.4f;
    /** {@link #stand}: something is in the way. */
    static final double WALL = Double.POSITIVE_INFINITY;
    /** {@link #stand}: nothing underfoot for a long way down. */
    static final double PIT = Double.NEGATIVE_INFINITY;

    /** {@link #height}: no ground. */
    private static final int NONE = Integer.MIN_VALUE;

    private final ServerLevel level;
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    @Nullable
    private LevelChunk chunk;
    private int chunkX = Integer.MIN_VALUE, chunkZ;
    private final int bottom, top;
    /** Its land is kept in cubes: then a chunk only says that a column may be there, and the level is asked for blocks. */
    private final boolean cubic;

    private int lastX = Integer.MIN_VALUE, lastZ;
    private float lastCost;

    Land(ServerLevel level) {
        this.level = level;
        bottom = Lands.bottom(level);
        top = Lands.top(level);
        cubic = Lands.cubic(level);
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

    /** A block of a chunk that {@link #chunk} gave. */
    private BlockState block(LevelChunk c, int x, int y, int z) {
        at.set(x, y, z);
        return cubic ? level.getBlockState(at) : c.getBlockState(at);
    }

    /** Whether a place in such a chunk is there as well. */
    private boolean there(int x, int y, int z) {
        return !cubic || level.isLoaded(at.set(x, y, z));
    }

    /** The topmost block of a column that one can't walk through. */
    private int top(LevelChunk c, int x, int z) {
        return cubic ? Lands.surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z, Lands.height(level, Lands.OPEN)) - 1 : c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    /** Whether the land of a chunk is there: where it is kept in cubes, that at its top, or for {@code caves} that at the height {@code y}. */
    boolean loaded(int chunkX, int chunkZ, boolean caves, int y) {
        if (cubic) {
            int x = (chunkX << 4) + 8, z = (chunkZ << 4) + 8;
            return level.isLoaded(new BlockPos(x, caves ? y : top(null, x, z), z));
        }
        return level.getChunkSource().getChunkNow(chunkX, chunkZ) != null;
    }

    /** The block there; null if its chunk isn't loaded. */
    @Nullable
    BlockState state(int x, int y, int z) {
        LevelChunk c = chunk(x, z);
        return c == null || !there(x, y, z) ? null : block(c, x, y, z);
    }

    // ------------------------------------------------------------------ for the flow field

    @Override
    public int height(int x, int z) {
        lastX = x;
        lastZ = z;
        lastCost = 0;
        LevelChunk c = chunk(x, z);
        if (c == null) return NONE;
        int top = top(c, x, z);
        if (top < bottom) return NONE;
        if (!there(x, top, z)) {
            // Only what the world will be like there is known, if that
            if (Lands.at(level, top) != Lands.OPEN || Lands.ground(level, x, z, false) == Lands.NONE) return NONE;
            lastCost = 1.5f;
            return top + 1;
        }
        float wall = 0;
        // A tree's crown is nothing to them: the ground is looked for below it
        boolean crown = true;
        int y = top;
        for (; y >= bottom && y > top - DEEP; y--) {
            Solid s = Solid.of(block(c, x, y, z));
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

    // ------------------------------------------------------------------ for caves

    @Override
    public int at(int x, int y, int z) {
        LevelChunk c = chunk(x, z);
        if (c == null || !there(x, y, z)) return Cave.NONE;
        BlockState state = block(c, x, y, z);
        if (state.isAir()) return OPEN;
        Solid s = Solid.of(state);
        return s.fluid ? LIQUID : s.top <= 0 ? OPEN : s.top < 0.6f ? LOW : ROCK;
    }

    @Override
    public float breaking(int x, int y, int z) {
        BlockState state = state(x, y, z);
        if (state == null) return FlowField.FAR;
        float t = Solid.of(state).toughness;
        return t < 0 ? FlowField.FAR : Math.min(400, t * DETOUR);
    }

    @Override
    public boolean grown(int x, int y, int z) {
        BlockState state = state(x, y, z);
        return state != null && Solid.of(state).grown;
    }

    @Override
    public int lowest() {
        return bottom;
    }

    @Override
    public int highest() {
        return top;
    }

    /**
     * The floor in a column that is nearest to a height and has room for somebody {@code tall}, at most {@code reach} blocks up or down; or
     * {@link #WALL}. Not in water or lava, unless {@code wade}.
     */
    double floor(int x, int z, int near, int reach, float tall, boolean wade) {
        for (int i = 0; i <= reach * 2; i++) {
            int y = near + ((i & 1) == 0 ? i / 2 : -(i + 1) / 2), under = at(x, y - 1, z);
            if (under != ROCK && under != LOW && !(wade && under == LIQUID) || at(x, y, z) != OPEN) continue;
            boolean room = true;
            for (int up = 1; up < tall; up++) room &= at(x, y + up, z) == OPEN;
            if (room) return stand(x, z, y, 0.1f, tall);
        }
        return WALL;
    }

    // ------------------------------------------------------------------ for one pair of feet

    /**
     * The floor in a column for someone at height {@code y} who can step up {@code step} and is {@code tall} blocks tall: a y to stand at,
     * {@link #WALL} or {@link #PIT}. An unloaded chunk is a wall.
     */
    double stand(int x, int z, double y, float step, float tall) {
        LevelChunk c = chunk(x, z);
        int from = floor(y + step + 0.001);
        if (c == null || !there(x, from, z) || !there(x, from - 2, z)) return WALL;
        for (int by = from; by >= from - 8 && by >= bottom; by--) {
            Solid s = Solid.of(block(c, x, by, z));
            double top;
            if (s.top > 0) {
                top = by + s.top;
                if (top > y + step + 0.001) return WALL;
            } else if (s.fluid) {
                // At the surface they stand in it to the knees; farther down it holds them up
                boolean deep = by < from && Solid.of(block(c, x, by + 1, z)).fluid;
                top = deep ? by + 1 : by + 0.4;
                if (top > y + step) continue;
            } else {
                continue;
            }
            for (int up = floor(top + 0.02); up < top + tall - 0.1; up++) {
                if (up != by && Solid.of(block(c, x, up, z)).top > 0) return WALL;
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
            Solid s = Solid.of(block(c, x, by, z));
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
