package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.choir.Seams;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.SkarnContent;
import io.github.pirut.clamorworks.world.Chunks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Digs the hall of a Mother Seam out of the rock, a few columns in each tick, long before anybody can see the place, and furnishes it. It works in any
 * world because it takes the land as it finds it: open caves stay open, lava behind a wall is walled off, a floor is laid where there is none.
 */
final class HallWork {
    private static final int SIDE = Seams.REACH * 2 + 1, COLUMNS = 170;

    private final BlockPos middle;
    private final Seams shape;
    private final List<int[]> geodes;
    private final RandomSource random;
    private int column, nest;

    HallWork(BlockPos middle, long seed) {
        this.middle = middle;
        shape = new Seams(seed);
        geodes = shape.geodes(seed);
        random = RandomSource.create(seed);
    }

    /** One tick's worth. True when it is done; it waits while a part of the land isn't there. */
    boolean work(ServerLevel level) {
        for (int i = 0; i < COLUMNS && column < SIDE * SIDE; i++, column++) {
            int x = column % SIDE - Seams.REACH, z = column / SIDE - Seams.REACH;
            double outer = shape.roof(x, z, 2);
            if (outer < 0) continue;
            if (!Chunks.there(level, middle.offset(x, 0, z))) return false;
            dig(level, x, z, shape.roof(x, z, 0), outer);
        }
        if (column < SIDE * SIDE) return false;
        if (nest < geodes.size()) {
            int[] g = geodes.get(nest++);
            BlockState s = SkarnContent.GEODE.get().defaultBlockState().setValue(GeodeBlock.FACING, Direction.from2DDataValue(random.nextInt(4)));
            level.setBlock(middle.offset(g[0], 0, g[1]), grade(s), Block.UPDATE_ALL);
            return false;
        }
        level.setBlock(middle, ChoirContent.MOTHER_SEAM.get().defaultBlockState().setValue(GeodeBlock.FACING, Direction.from2DDataValue(random.nextInt(4))), Block.UPDATE_ALL);
        return true;
    }

    /** The look of the Nether's own. */
    static BlockState grade(BlockState s) {
        return s.setValue(GeodeBlock.GRADE, io.github.pirut.clamorworks.skarn.SkarnEntity.CINDERS);
    }

    private void dig(ServerLevel level, int x, int z, double inner, double outer) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = -Seams.FLOOR; y <= Mth.floor(outer); y++) {
            Seams.Part part = Seams.part(y, inner, outer);
            if (part == Seams.Part.KEEP) continue;
            p.setWithOffset(middle, x, y, z);
            BlockState was = level.getBlockState(p);
            BlockState now = switch (part) {
                case OPEN -> Blocks.AIR.defaultBlockState();
                case WALL -> was.getFluidState().isEmpty() ? was : Blocks.BLACKSTONE.defaultBlockState();
                default -> floor(x, y, z);
            };
            if (was != now && was.getDestroySpeed(level, p) >= 0) level.setBlock(p, now, Terrain.QUIET);
        }
    }

    /** Blackstone and basalt, and cracks with fire in them that all lead to the middle. */
    private BlockState floor(int x, int y, int z) {
        double d = Math.hypot(x, z), a = Math.atan2(z, x);
        // Seven cracks, each a little crooked
        double crack = Math.abs(Mth.wrapDegrees(Math.toDegrees(a) * 7 + Math.sin(d * 0.4) * 40)) / 7 * Math.PI / 180 * d;
        if (y == -1 && d > 4 && crack < 0.7) return Blocks.MAGMA_BLOCK.defaultBlockState();
        int r = random.nextInt(10);
        return (r < 5 ? Blocks.BLACKSTONE : r < 8 ? Blocks.SMOOTH_BASALT : r < 9 ? Blocks.BASALT : Blocks.NETHERRACK).defaultBlockState();
    }
}
