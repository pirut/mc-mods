package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.choir.Dig;
import io.github.pirut.clamorworks.core.choir.Seams;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.SkarnContent;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Digs the hall of a Mother Seam out of the rock, a few columns in each tick, long before anybody can see the place, and furnishes it. It works in any
 * world because it takes the land as it finds it: open caves stay open, lava behind a wall is walled off, a floor is laid where there is none.
 * Before that it looks at all it would touch, and leaves if anybody has built there: see {@link Dig}.
 */
final class HallWork {
    /** How far from its middle, flat, nobody's portal may be, and how far up and down somebody's things count. */
    private static final int PORTALS = Seams.REACH + 18, THINGS = 32;

    private final BlockPos middle;
    private final Seams shape;
    private final List<int[]> geodes;
    /** Where its own geodes stand, or will. */
    private final Set<BlockPos> own = new HashSet<>();
    private final RandomSource random;
    private final Dig dig = new Dig();
    private int nest;

    HallWork(BlockPos middle, long seed) {
        this.middle = middle;
        shape = new Seams(seed);
        geodes = shape.geodes(seed);
        for (int[] g : geodes) own.add(middle.offset(g[0], 0, g[1]));
        random = RandomSource.create(seed);
    }

    enum State { WORKS, WAITS, LEAVES, DONE }

    /** One tick's worth; it rests while a part of the land isn't there. {@code nearest}: blocks, flat, from the middle to the nearest player. */
    State work(ServerLevel level, double nearest) {
        Dig.Now now = dig.now(nearest);
        switch (now) {
            case WAIT -> {
                nest = 0;
                return State.WAITS;
            }
            case LEAVE -> {
                return State.LEAVES;
            }
            case LOOK, DIG -> {
                if (now == Dig.Now.LOOK && dig.first()) {
                    if (!there(level)) return State.WORKS;
                    if (things(level)) return State.LEAVES;
                }
                for (int n = dig.columns(); n > 0; n--, dig.done()) {
                    int x = dig.x(), z = dig.z();
                    double outer = shape.roof(x, z, now == Dig.Now.LOOK ? 2 + Dig.ROUND : 2);
                    if (outer < 0) continue;
                    if (!there(level, x, z)) return State.WORKS;
                    if (now == Dig.Now.LOOK) look(level, x, z, outer);
                    else dig(level, x, z, shape.roof(x, z, 0), outer);
                    if (dig.home()) return State.LEAVES;
                }
                return State.WORKS;
            }
            default -> {}
        }
        if (nest < geodes.size()) {
            int[] g = geodes.get(nest++);
            BlockState s = SkarnContent.GEODE.get().defaultBlockState().setValue(GeodeBlock.FACING, Direction.from2DDataValue(random.nextInt(4)));
            level.setBlock(middle.offset(g[0], 0, g[1]), grade(s), Block.UPDATE_ALL);
            return State.WORKS;
        }
        level.setBlock(middle, ChoirContent.MOTHER_SEAM.get().defaultBlockState().setValue(GeodeBlock.FACING, Direction.from2DDataValue(random.nextInt(4))), Block.UPDATE_ALL);
        return State.DONE;
    }

    /** Whether somebody lives where a hall would be, or is: everything in one go, for tests and commands. */
    static boolean lived(ServerLevel level, BlockPos middle, long seed) {
        HallWork w = new HallWork(middle, seed);
        if (w.things(level)) return true;
        for (int x = -Seams.REACH; x <= Seams.REACH; x++) {
            for (int z = -Seams.REACH; z <= Seams.REACH; z++) {
                double outer = w.shape.roof(x, z, 2 + Dig.ROUND);
                if (outer >= 0 && w.there(level, x, z)) w.look(level, x, z, outer);
            }
        }
        return w.dig.home();
    }

    /** Whether all of the land round it is there: what isn't has no list of what stands on it. */
    private boolean there(ServerLevel level) {
        for (int x = -Seams.REACH; x < Seams.REACH + 16; x += 16) for (int z = -Seams.REACH; z < Seams.REACH + 16; z += 16) if (!there(level, Math.min(x, Seams.REACH), Math.min(z, Seams.REACH))) return false;
        return true;
    }

    private boolean there(ServerLevel level, int x, int z) {
        return Chunks.there(level, middle.offset(x, -Seams.FLOOR - Dig.ROUND, z)) && Chunks.there(level, middle.offset(x, Seams.HIGH + Dig.ROUND, z));
    }

    /** The look of the Nether's own. */
    static BlockState grade(BlockState s) {
        return s.setValue(GeodeBlock.GRADE, SkarnEntity.CINDERS);
    }

    // ------------------------------------------------------------------ whose land it is

    /** What the land keeps lists of: chests, furnaces, machines and the like anywhere near, and portals. */
    private boolean things(ServerLevel level) {
        for (int cx = middle.getX() - Seams.REACH >> 4; cx <= middle.getX() + Seams.REACH >> 4; cx++) {
            for (int cz = middle.getZ() - Seams.REACH >> 4; cz <= middle.getZ() + Seams.REACH >> 4; cz++) {
                for (BlockEntity be : Chunks.things(level, cx, cz, middle.getY(), THINGS)) {
                    if (Math.abs(be.getBlockPos().getY() - middle.getY()) <= THINGS && !wild(be)) return true;
                }
            }
        }
        if (Lands.cubic(level)) {
            BlockPos portal = Lands.portal(level, middle, PORTALS);
            return portal != null && Math.abs(portal.getY() - middle.getY()) < 2 * THINGS;
        }
        return level.getPoiManager().getInSquare(type -> type.is(PoiTypes.NETHER_PORTAL), middle, PORTALS, PoiManager.Occupancy.ANY).findAny().isPresent();
    }

    /** Whether the world itself has put it there: nests, the cages of a fortress, chests nobody has opened yet. */
    private static boolean wild(BlockEntity be) {
        return be instanceof GeodeBlockEntity || be instanceof SpawnerBlockEntity || be instanceof RandomizableContainerBlockEntity r && r.getLootTable() != null;
    }

    private void look(ServerLevel level, int x, int z, double outer) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = -Seams.FLOOR - Dig.ROUND; y <= Mth.floor(outer) && !dig.home(); y++) dig.sees(Terrain.sign(level, p.setWithOffset(middle, x, y, z)));
    }

    // ------------------------------------------------------------------ digging

    private void dig(ServerLevel level, int x, int z, double inner, double outer) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = -Seams.FLOOR; y <= Mth.floor(outer); y++) {
            Seams.Part part = Seams.part(y, inner, outer);
            if (part == Seams.Part.KEEP) continue;
            p.setWithOffset(middle, x, y, z);
            BlockState was = level.getBlockState(p);
            if (was.getBlock() instanceof GeodeBlock || was.getBlock() instanceof FillerBlock) {
                BlockPos nest = was.getBlock() instanceof GeodeBlock ? p.immutable() : FillerBlock.controllerPos(was, p);
                // Its own, from before it had to wait; any other that is in the way goes as a whole
                if (own.contains(nest) || !(level.getBlockState(nest).getBlock() instanceof GeodeBlock)) continue;
                level.removeBlock(nest, false);
                was = level.getBlockState(p);
            }
            BlockState now = switch (part) {
                case OPEN -> Blocks.AIR.defaultBlockState();
                case WALL -> was.getFluidState().isEmpty() ? was : Blocks.BLACKSTONE.defaultBlockState();
                default -> floor(x, y, z);
            };
            if (was != now && !was.hasBlockEntity() && was.getDestroySpeed(level, p) >= 0) level.setBlock(p, now, Terrain.QUIET);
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
