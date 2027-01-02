package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.logic.MapGround;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Where the ground is, for things that are ordered from the map. Never loads land. */
final class Surface {
    static final int NONE = Integer.MIN_VALUE;
    /** Columns looked at along each side of a large place. */
    private static final int LOOKS = 24;

    /**
     * The lowest free block over the ground in a column: seen through trees, plants, machines, belts and everything else that is no full block.
     * Water counts as ground.
     *
     * @param under land under a roof: the ground is the floor that the map shows
     * @return NONE if the land isn't there or has no ground
     */
    static int top(ServerLevel level, int x, int z, boolean under) {
        boolean cubic = Lands.cubic(level);
        LevelChunk chunk = cubic ? null : Chunks.now(level, x >> 4, z >> 4);
        if (chunk == null && !cubic) return NONE;
        int y;
        if (cubic) y = Lands.surface(level, Heightmap.Types.WORLD_SURFACE, x, z, Lands.height(level, under ? Lands.BELOW : Lands.OPEN)) - 1;
        else if (under) y = MapGround.floor(level, chunk, x, z);
        else y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int bottom = Lands.bottom(level); y >= bottom; y--) {
            BlockState s = Chunks.state(level, at.set(x, y, z));
            if (s == null) return NONE;
            if (ground(level, s, at)) return y + 1;
        }
        return NONE;
    }

    private static boolean ground(ServerLevel level, BlockState s, BlockPos at) {
        if (!s.getFluidState().isEmpty()) return true;
        if (s.isAir() || s.canBeReplaced() || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(BlockTags.WART_BLOCKS) || s.is(Blocks.SHROOMLIGHT)) return false;
        if (s.getBlock() instanceof HugeMushroomBlock || s.getBlock() instanceof BigBlock || s.getBlock() instanceof FillerBlock) return false;
        // A little lower than a whole block, and ground all the same
        if (s.is(Blocks.SOUL_SAND) || s.is(Blocks.MUD) || s.is(Blocks.FARMLAND) || s.is(Blocks.DIRT_PATH)) return true;
        return s.isCollisionShapeFullBlock(level, at);
    }

    /** The height at which most of a place has ground: the middle one of all its columns, so holes, rocks and trees don't count. */
    static int most(ServerLevel level, int[] box, boolean under) {
        int[] all = tops(level, box, under);
        return all.length == 0 ? NONE : all[all.length / 2];
    }

    /** The lowest ground. A single deep hole doesn't count: nobody means that. */
    static int lowest(ServerLevel level, int[] box, boolean under) {
        int[] all = tops(level, box, under);
        return all.length == 0 ? NONE : all[all.length / 20];
    }

    /** The highest block in a box, at most {@code most} over {@code from}. Under a roof just that: the roof is no part of it. */
    static int highest(ServerLevel level, int[] box, boolean under, int from, int most) {
        if (under) return from + most;
        int top = from, near = Lands.height(level, Lands.OPEN);
        boolean cubic = Lands.cubic(level);
        for (int x = box[0]; x <= box[2]; x++) {
            for (int z = box[1]; z <= box[3]; z++) {
                if (cubic || Chunks.now(level, x >> 4, z >> 4) != null) top = Math.max(top, Lands.surface(level, Heightmap.Types.WORLD_SURFACE, x, z, near) - 1);
            }
        }
        return Math.min(top, from + most);
    }

    private static int[] tops(ServerLevel level, int[] box, boolean under) {
        int dx = Math.max(1, (box[2] - box[0]) / LOOKS), dz = Math.max(1, (box[3] - box[1]) / LOOKS), n = 0;
        int[] out = new int[((box[2] - box[0]) / dx + 1) * ((box[3] - box[1]) / dz + 1)];
        for (int x = box[0]; x <= box[2]; x += dx) {
            for (int z = box[1]; z <= box[3]; z += dz) {
                int y = top(level, x, z, under);
                if (y != NONE) out[n++] = y;
            }
        }
        out = Arrays.copyOf(out, n);
        Arrays.sort(out);
        return out;
    }

    private Surface() {}
}
