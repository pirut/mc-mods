package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import org.jetbrains.annotations.Nullable;

/**
 * A block that takes up more than its own cell: a square of {@code 2 * radius + 1} blocks, {@code height} high, with the
 * block itself (the controller) at the bottom centre and {@link FillerBlock} in the rest.
 *
 * <p>An implementing block calls {@link #fill} from {@code onPlace} (when the old state is another block) and
 * {@link #clear} from {@code onRemove} (when the new state is another block), and uses a {@link BigBlockItem}.
 * Everything else (using, breaking, comparators, hoppers, picking) reaches it through the fillers.
 */
public interface BigBlock {
    /** 0 = 1x1, 1 = 3x3, 2 = 5x5. */
    int footRadius();

    /** 1 to 6 blocks. */
    int footHeight();

    /** Whether it stays when one of its cells is lost, and puts that back by itself ({@link #mend}): then only what removes the block itself takes it down. */
    default boolean mends() {
        return false;
    }

    /** Puts fillers in every cell but the controller's. Server only; does nothing on a client. */
    static void fill(Level level, BlockPos controller, int radius, int height) {
        if (level.isClientSide) return;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < height; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x == 0 && y == 0 && z == 0) continue;
                    at.set(controller.getX() + x, controller.getY() + y, controller.getZ() + z);
                    if (Lands.outside(level, at)) continue;
                    level.setBlock(at, FillerBlock.at(x, y, z), 3);
                }
            }
        }
    }

    /** Puts back fillers that are missing, whatever is there now. Returns how many. Server only. */
    static int mend(Level level, BlockPos controller, int radius, int height) {
        int n = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < height; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x == 0 && y == 0 && z == 0) continue;
                    at.set(controller.getX() + x, controller.getY() + y, controller.getZ() + z);
                    BlockState s = Chunks.state(level, at);
                    if (s == null || Lands.outside(level, at) || s.getBlock() instanceof FillerBlock && FillerBlock.controllerPos(s, at).equals(controller)) continue;
                    if (!s.isAir()) level.destroyBlock(at, true);
                    if (level.setBlock(at, FillerBlock.at(x, y, z), 3)) n++;
                }
            }
        }
        return n;
    }

    /** Takes the fillers of this controller away. Server only; does nothing on a client. */
    static void clear(Level level, BlockPos controller, int radius, int height) {
        if (level.isClientSide) return;
        boolean before = FillerBlock.clearing;
        FillerBlock.clearing = true;
        try {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int y = 0; y < height; y++) {
                for (int x = -radius; x <= radius; x++) {
                    for (int z = -radius; z <= radius; z++) {
                        if (x == 0 && y == 0 && z == 0) continue;
                        at.set(controller.getX() + x, controller.getY() + y, controller.getZ() + z);
                        BlockState s = level.getBlockState(at);
                        if (s.getBlock() instanceof FillerBlock && FillerBlock.controllerPos(s, at).equals(controller)) level.removeBlock(at, false);
                    }
                }
            }
        } finally {
            FillerBlock.clearing = before;
        }
    }

    /** The controller if this position holds a filler, or the position itself. */
    static BlockPos resolve(BlockGetter level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return s.getBlock() instanceof FillerBlock ? FillerBlock.controllerPos(s, pos) : pos;
    }

    /** The whole footprint, in the world. */
    static AABB box(BlockPos controller, int radius, int height) {
        return new AABB(controller.getX() - radius, controller.getY(), controller.getZ() - radius,
                controller.getX() + radius + 1, controller.getY() + height, controller.getZ() + radius + 1);
    }

    /** Whether every cell is free (replaceable, inside the world) and nobody stands in it. */
    static boolean fits(Level level, BlockPos controller, int radius, int height) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < height; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    at.set(controller.getX() + x, controller.getY() + y, controller.getZ() + z);
                    if (!level.isInWorldBounds(at) || !level.getWorldBorder().isWithinBounds(at)) return false;
                    if (!level.getBlockState(at).canBeReplaced()) return false;
                }
            }
        }
        return level.isUnobstructed(null, Shapes.create(box(controller, radius, height)));
    }

    /**
     * Where the controller should go so the footprint fits and still covers the clicked spot: the spot itself if it can,
     * else the nearest shift, away from the clicked face and the player first. Null if nothing fits.
     */
    @Nullable
    static BlockPos findCentre(BlockPlaceContext ctx, int radius, int height) {
        Level level = ctx.getLevel();
        Direction face = ctx.getClickedFace(), look = ctx.getHorizontalDirection();
        // Hung from a ceiling the clicked cell is the top one
        BlockPos base = face == Direction.DOWN ? ctx.getClickedPos().below(height - 1) : ctx.getClickedPos();
        if (fits(level, base, radius, height)) return base;
        BlockPos best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                int score = 4 * (x * x + z * z) - 3 * (x * face.getStepX() + z * face.getStepZ()) - 2 * (x * look.getStepX() + z * look.getStepZ());
                if (x == 0 && z == 0 || score >= bestScore) continue;
                BlockPos p = base.offset(x, 0, z);
                if (!fits(level, p, radius, height)) continue;
                best = p;
                bestScore = score;
            }
        }
        return best;
    }
}
