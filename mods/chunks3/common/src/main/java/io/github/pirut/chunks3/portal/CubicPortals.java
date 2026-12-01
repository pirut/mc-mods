package io.github.pirut.chunks3.portal;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.Cubic;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.mixin.NetherPortalAccess;
import javax.annotation.Nullable;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.phys.Vec3;

/**
 * Nether portals of the cubic Earth. The Nether and the End stay vanilla dimensions; a player
 * who left the cubic world for them comes back to it, everyone else to the vanilla overworld.
 * Vanilla finds portals through the overworld's point-of-interest store, which only spans the
 * carrier's few blocks of height, so the cubic world keeps its own list of portal blocks and
 * builds new portals on the real ground.
 */
public final class CubicPortals {
    /** Player tag: this player's overworld is the cubic world. Tags are saved and survive death. */
    public static final String HOME_TAG = "earthplatform.cubic_home";
    /** Vanilla's overworld search radius for a portal arriving from the Nether. */
    private static final int SEARCH = 128;
    /**
     * A wider search before building a new portal. The Nether side of a portal can stand up to 16
     * Nether blocks (128 here) from where the Earth portal maps to, so the way back may land just
     * past {@link #SEARCH}; building a second portal there would strand the first one on real
     * terrain, often far up or down a slope.
     */
    private static final int LINK_SEARCH = SEARCH + 16 * 8;
    /** How far from the target a new portal may move to find level ground. */
    private static final int BUILD_SEARCH = 16;

    private CubicPortals() {}

    public static boolean livesInCubic(ServerPlayer player) {
        return Cubic.isCubic(player.level().dimension()) || (player.getTags().contains(HOME_TAG) || ReturnOrigin.recorded(player.getTags()));
    }

    /** Default for callers without an origin (including Axis callers); recorded returns do not use it. */
    @Nullable public static ServerLevel cubicLevel(ServerLevel any) {
        var home = Cubic.home();
        ServerLevel level = home == null ? null : any.getServer().getLevel(home);
        return level != null && CubicLevel.of(level) instanceof ServerCubeWorld ? level : null;
    }

    /**
     * Where a Nether portal leads an entity standing in it, when that is the cubic world: always
     * for players who live there, and for anything else when the portal was built from it.
     */
    @Nullable public static net.minecraft.world.level.portal.DimensionTransition fromNether(ServerLevel nether, Entity entity, BlockPos portal) {
        boolean recorded = entity.getTags().contains(HOME_TAG) || ReturnOrigin.recorded(entity.getTags());
        ServerLevel cubic = recorded ? ReturnOrigin.level(nether, entity) : cubicLevel(nether);
        if (cubic == null || !(CubicLevel.of(cubic) instanceof ServerCubeWorld cubes)) return null;
        double scale = DimensionType.getTeleportationScale(nether.dimensionType(), cubic.dimensionType());
        BlockPos target = cubic.getWorldBorder().clampToBounds(entity.getX() * scale, entity.getY(), entity.getZ() * scale);
        PortalIndex registry = PortalIndex.of(cubic);
        BlockPos found = nearest(cubes, registry, target, SEARCH);
        if (found == null) found = nearest(cubes, registry, target, LINK_SEARCH);
        boolean home = entity instanceof ServerPlayer && recorded;
        if (found == null && !home) return null;

        BlockUtil.FoundRectangle exit;
        // The exit keeps a portal ticket, as vanilla's does: what keeps a portal item loop's far side loaded and ticking.
        net.minecraft.world.level.portal.DimensionTransition.PostDimensionTransition after;
        if (found != null) {
            BlockState state = cubes.getBlockState(found);
            exit = BlockUtil.getLargestRectangleAround(found, state.getValue(NetherPortalBlock.AXIS), 21, Direction.Axis.Y, 21,
                    pos -> cubes.getBlockState(pos) == state);
            BlockPos ticketAt = found;
            after = net.minecraft.world.level.portal.DimensionTransition.PLAY_PORTAL_SOUND.then(arrived -> arrived.placePortalTicket(ticketAt));
        } else {
            Direction.Axis axis = nether.getBlockState(portal).getOptionalValue(NetherPortalBlock.AXIS).orElse(Direction.Axis.X);
            exit = build(cubic, cubes, target.getX(), target.getZ(), axis);
            after = net.minecraft.world.level.portal.DimensionTransition.PLAY_PORTAL_SOUND.then(net.minecraft.world.level.portal.DimensionTransition.PLACE_PORTAL_TICKET);
        }
        return NetherPortalAccess.chunks3$exit(entity, portal, exit, cubic, after);
    }

    /** The registered portal block closest to a target column within a square, checked against the real block. */
    @Nullable private static BlockPos nearest(ServerCubeWorld cubes, PortalIndex registry, BlockPos target, int search) {
        while (true) {
            // Prefer the nearest column, then the lowest block, so the rectangle grows from its bottom.
            BlockPos best = registry.nearest(target, search);
            if (best == null) return null;
            cubes.loadAround(best);
            if (cubes.getBlockState(best).is(Blocks.NETHER_PORTAL)) return best;
            registry.remove(best);
        }
    }

    /**
     * Builds a portal near a column: on the nearest level dry ground with room to step out, else
     * on an obsidian platform at the target, clearing the space around it like vanilla does.
     */
    private static BlockUtil.FoundRectangle build(ServerLevel level, ServerCubeWorld cubes, int x, int z, Direction.Axis axis) {
        CubeGenerator generator = cubes.generator();
        int ground = Math.max(generator.surfaceY(x, z), generator.waterY(x, z));
        for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) for (int dy = -1; dy <= 1; dy++) {
            cubes.loadNow((x >> 4) + dx, (ground >> 4) + dy, (z >> 4) + dz);
        }
        Direction along = axis == Direction.Axis.X ? Direction.EAST : Direction.SOUTH;
        Direction across = along.getClockWise();
        BlockPos spot = null;
        for (int radius = 0; radius <= BUILD_SEARCH && spot == null; radius++) {
            for (int dz = -radius; dz <= radius && spot == null; dz++) for (int dx = -radius; dx <= radius; dx++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                BlockPos base = new BlockPos(x + dx, ground(cubes, x + dx, z + dz) + 1, z + dz);
                if (fits(cubes, base, along, across)) { spot = base; break; }
            }
        }
        if (spot == null) {
            spot = new BlockPos(x, ground + 1, z);
            for (int i = -1; i <= 2; i++) for (int j = -1; j <= 1; j++) {
                BlockPos column = spot.relative(along, i).relative(across, j);
                level.setBlock(column.below(), Blocks.OBSIDIAN.defaultBlockState(), 3);
                for (int k = 0; k < 4; k++) level.setBlock(column.above(k), Blocks.AIR.defaultBlockState(), 3);
            }
        }
        for (int i = -1; i <= 2; i++) for (int k = -1; k <= 3; k++) {
            if (i == -1 || i == 2 || k == -1 || k == 3) level.setBlock(spot.relative(along, i).above(k), Blocks.OBSIDIAN.defaultBlockState(), 3);
        }
        BlockState portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, axis);
        for (int i = 0; i <= 1; i++) for (int k = 0; k <= 2; k++) level.setBlock(spot.relative(along, i).above(k), portal, 18);
        return new BlockUtil.FoundRectangle(spot, 2, 3);
    }

    /** The top ground block of a column, below any tree canopy standing on it. */
    private static int ground(ServerCubeWorld cubes, int x, int z) {
        int y = cubes.skyTop(x, z), floor = y - 48;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, y, z);
        while (y > floor) {
            BlockState state = cubes.getBlockState(pos.setY(y));
            if (!(state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty())) break;
            y--;
        }
        return y;
    }

    /** Solid ground under a 4 by 3 footprint, open air above it for the frame and to step out. */
    private static boolean fits(ServerCubeWorld cubes, BlockPos base, Direction along, Direction across) {
        Level level = cubes.level();
        for (int i = -1; i <= 2; i++) for (int j = -1; j <= 1; j++) {
            BlockPos column = base.relative(along, i).relative(across, j);
            BlockPos below = column.below();
            BlockState floor = cubes.getBlockState(below);
            if (!cubes.isLoaded(below) || !floor.getFluidState().isEmpty() || !floor.isFaceSturdy(level, below, Direction.UP)) return false;
            for (int k = 0; k < 4; k++) {
                BlockState above = cubes.getBlockState(column.above(k));
                if (!above.isAir() && !(above.canBeReplaced() && above.getFluidState().isEmpty())) return false;
            }
            if (!cubes.isLoaded(column.above(4))) return false;
        }
        return true;
    }

    /** Keeps the portal list in step with the cubic world's blocks. */
    public static void blockChanged(ServerLevel cubic, BlockPos pos, BlockState old, BlockState now) {
        boolean was = old.is(Blocks.NETHER_PORTAL), is = now.is(Blocks.NETHER_PORTAL);
        if (was == is) return;
        PortalIndex registry = PortalIndex.of(cubic);
        if (is) registry.add(pos.immutable()); else registry.remove(pos);
    }

    // The lookup API -----------------------------------------------------------------------------

    /** The portal blocks and frame links of a cubic level (see {@link PortalIndex}). Server thread. */
    public static PortalIndex index(ServerLevel cubic) { return PortalIndex.of(cubic); }

    /** Portal frames are at most this many blocks across and up, as vanilla searches for them. */
    public static final int MAX_FRAME = 21;

    /**
     * The frame of portal blocks around a portal block: the largest rectangle of the same block (axis included) on its
     * plane, as vanilla finds it. Null when the block isn't a Nether portal, or when a cube the frame might reach into
     * isn't loaded (an unloaded cube reads as air, which would cut the frame short and shift its exit).
     */
    @Nullable public static BlockUtil.FoundRectangle frame(CubeWorld cubes, BlockPos portalBlock) {
        BlockState state = cubes.getBlockState(portalBlock);
        if (!state.is(Blocks.NETHER_PORTAL)) return null;
        Direction.Axis axis = state.getValue(NetherPortalBlock.AXIS);
        BlockUtil.FoundRectangle frame = BlockUtil.getLargestRectangleAround(portalBlock, axis, MAX_FRAME, Direction.Axis.Y, MAX_FRAME,
                pos -> cubes.getBlockState(pos) == state);
        // Every block of the rectangle is loaded (it matched); the blocks just past each edge must be too, or the
        // rectangle may only have stopped at an unloaded cube.
        Direction along = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
        BlockPos min = frame.minCorner;
        for (int i = -1; i <= frame.axis1Size; i++) {
            if (!cubes.isLoaded(min.relative(along, i).below()) || !cubes.isLoaded(min.relative(along, i).above(frame.axis2Size))) return null;
        }
        for (int k = 0; k < frame.axis2Size; k++) {
            if (!cubes.isLoaded(min.relative(along, -1).above(k)) || !cubes.isLoaded(min.relative(along, frame.axis1Size).above(k))) return null;
        }
        return frame;
    }

    /** A frame's anchor, the name {@link PortalIndex} links it by: its lowest corner portal block, a full position. */
    public static BlockPos anchor(BlockUtil.FoundRectangle frame) { return frame.minCorner.immutable(); }

    /**
     * The frame linked to the one anchored at {@code anchor}, checked against the blocks (loading its cubes now), or null.
     * A link whose other frame is no longer a portal there is dropped.
     */
    @Nullable public static BlockUtil.FoundRectangle linkedFrame(ServerLevel cubic, BlockPos anchor) {
        if (!(CubicLevel.of(cubic) instanceof ServerCubeWorld cubes)) return null;
        PortalIndex index = PortalIndex.of(cubic);
        BlockPos other = index.linked(anchor);
        if (other == null) return null;
        // Every cube the largest frame anchored there could reach, with the blocks just past it, either way across.
        LongArrayList footprint = new LongArrayList();
        for (int cy = (other.getY() - 1) >> 4; cy <= (other.getY() + MAX_FRAME) >> 4; cy++) {
            for (int cz = (other.getZ() - 1) >> 4; cz <= (other.getZ() + MAX_FRAME) >> 4; cz++) {
                for (int cx = (other.getX() - 1) >> 4; cx <= (other.getX() + MAX_FRAME) >> 4; cx++) footprint.add(CubeKey.pack(cx, cy, cz));
            }
        }
        // Not loaded (the world closing, say): unknown, so the link stays.
        if (!cubes.loadAllNow(footprint.toLongArray())) return null;
        BlockUtil.FoundRectangle frame = frame(cubes, other);
        if (frame == null || !anchor(frame).equals(other)) { index.unlink(anchor); return null; }
        return frame;
    }

    /**
     * A frame like {@code from} (same lowest X and Z, same size) with its lowest blocks at {@code y}: an exit built or
     * found there keeps an entity's X and Z exactly, as vanilla keeps its offset within the frame (see {@link #exitPoint}).
     */
    public static BlockUtil.FoundRectangle aligned(BlockUtil.FoundRectangle from, int y) {
        return new BlockUtil.FoundRectangle(new BlockPos(from.minCorner.getX(), y, from.minCorner.getZ()), from.axis1Size, from.axis2Size);
    }

    /**
     * Where vanilla puts an entity of size {@code size} at {@code pos} in frame {@code from} (on {@code axis}) when it
     * comes out of frame {@code to} on the same axis, before nudging it clear of blocks: its offset within the frame is
     * kept, so with an {@linkplain #aligned aligned} exit its X and Z are kept exactly.
     */
    public static Vec3 exitPoint(BlockUtil.FoundRectangle from, BlockUtil.FoundRectangle to, Direction.Axis axis, Vec3 pos, EntityDimensions size) {
        Vec3 offset = PortalShape.getRelativePosition(from, axis, pos, size);
        double along = size.width() / 2.0 + (to.axis1Size - size.width()) * offset.x();
        double up = (to.axis2Size - size.height()) * offset.y();
        double across = 0.5 + offset.z();
        BlockPos corner = to.minCorner;
        boolean x = axis == Direction.Axis.X;
        return new Vec3(corner.getX() + (x ? along : across), corner.getY() + up, corner.getZ() + (x ? across : along));
    }

    /**
     * Vanilla's transition for an entity standing in the portal block {@code from} of its own level, out of the exit
     * frame {@code exit} in {@code to}: its offset within the frame kept (see {@link #exitPoint}), then nudged clear.
     */
    public static net.minecraft.world.level.portal.DimensionTransition exit(Entity entity, BlockPos from, BlockUtil.FoundRectangle exit, ServerLevel to,
                                                                          net.minecraft.world.level.portal.DimensionTransition.PostDimensionTransition post) {
        return NetherPortalAccess.chunks3$exit(entity, from, exit, to, post);
    }
}
