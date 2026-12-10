package io.github.pirut.chunks3.portal;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.Cubic;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.mixin.NetherPortalAccess;
import io.github.pirut.chunks3.ArrivalWait;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.portal.DimensionTransition;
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
        return Cubic.isCubic(player.level().dimension()) || player.getTags().contains(HOME_TAG);
    }

    @Nullable public static ServerLevel cubicLevel(ServerLevel any) {
        var home = Cubic.home();
        ServerLevel level = home == null ? null : any.getServer().getLevel(home);
        return level != null && CubicLevel.of(level) instanceof ServerCubeWorld ? level : null;
    }

    /**
     * What a Nether portal in the Nether does with an entity this tick, when it leads to the cubic world: the move
     * there, or none yet ({@link #WAIT}) while the cubes at its exit are made.
     */
    public record Exit(@Nullable DimensionTransition transition) {}

    /** No move this tick: the cubes at the exit are being made, and the entity stays in the portal to try again. */
    public static final Exit WAIT = new Exit(null);

    /** Ticks the cubes a waiting crossing asked for stay held after the entity last stood in the portal. */
    private static final int HOLD_TICKS = 40;
    /** How far, in blocks, the target may shift (an entity moving about in the portal) and still be the same crossing. */
    private static final int SAME_CROSSING = 32;

    /** What holds the cubes a crossing waits on: a type of its own, so no other holder can collide with it. */
    private record CrossingHold(UUID entity) {}

    /**
     * A crossing into the cubic world waiting on its exit: the column it comes out at, the ground there (read off the
     * server thread, once a portal has to be built), and the server ticks it began and was last asked about on.
     */
    private static final class Crossing {
        final ServerCubeWorld cubes;
        final int x, z, since;
        int seen;
        @Nullable CompletableFuture<Integer> ground;
        boolean told;

        Crossing(ServerCubeWorld cubes, int x, int z, int since) {
            this.cubes = cubes;
            this.x = x;
            this.z = z;
            this.since = since;
            this.seen = since;
        }
    }

    /** Whether a crossing aimed at one column, asked about again aiming at another, is the same crossing. */
    static boolean sameCrossing(int x, int z, int targetX, int targetZ) {
        return Math.max(Math.abs(x - targetX), Math.abs(z - targetZ)) <= SAME_CROSSING;
    }

    /** Whether a crossing begun on server tick {@code since} has waited past {@link ArrivalWait#GIVE_UP} by {@code now}. */
    static boolean overdue(int since, int now) { return now - since > ArrivalWait.GIVE_UP; }

    /** Server thread. Crossings waiting on their exit, by entity. */
    private static final Map<UUID, Crossing> CROSSINGS = new HashMap<>();

    /**
     * Where a Nether portal leads an entity standing in it, when that is the cubic world: always for players who live
     * there, and for anything else when the portal was built from it. Null when it leads elsewhere (vanilla's way).
     *
     * <p>Only cubes already loaded are read here, and no map data: the Nether at eight times scale often comes out
     * where nobody has been, whose cubes (and, for a generator that downloads its data, the ground itself) can take
     * many seconds to make. Those are asked for off the server thread and held, and {@link #WAIT} keeps the entity in
     * the portal, asking again each tick, until they are in; a crossing whose cubes can't be had by
     * {@link ArrivalWait#GIVE_UP} is given up, and the entity must step out and back in to try again.
     */
    @Nullable public static Exit fromNether(ServerLevel nether, Entity entity, BlockPos portal) {
        ServerLevel cubic = cubicLevel(nether);
        if (cubic == null || !(CubicLevel.of(cubic) instanceof ServerCubeWorld cubes)) return null;
        int now = nether.getServer().getTickCount();
        CROSSINGS.values().removeIf(waiting -> now - waiting.seen > HOLD_TICKS);
        double scale = DimensionType.getTeleportationScale(nether.dimensionType(), cubic.dimensionType());
        BlockPos target = cubic.getWorldBorder().clampToBounds(entity.getX() * scale, entity.getY(), entity.getZ() * scale);
        UUID id = entity.getUUID();
        Crossing crossing = CROSSINGS.get(id);
        if (crossing == null || crossing.cubes != cubes || !sameCrossing(crossing.x, crossing.z, target.getX(), target.getZ())) {
            crossing = new Crossing(cubes, target.getX(), target.getZ(), now);
            CROSSINGS.put(id, crossing);
        }
        // An entity shifting about in the portal keeps the column it first aimed at, so its wait carries on.
        target = new BlockPos(crossing.x, target.getY(), crossing.z);
        CrossingHold hold = new CrossingHold(id);
        PortalIndex registry = PortalIndex.of(cubic);
        BlockPos found = nearest(cubes, registry, hold, target, SEARCH);
        if (found == null) found = nearest(cubes, registry, hold, target, LINK_SEARCH);
        if (found == NOT_READY) return waiting(entity, crossing, now);
        boolean home = entity instanceof ServerPlayer player && player.getTags().contains(HOME_TAG);
        if (found == null && !home) {
            CROSSINGS.remove(id);
            return null;
        }

        BlockUtil.FoundRectangle exit;
        // The exit keeps a portal ticket, as vanilla's does: what keeps a portal item loop's far side loaded and ticking.
        DimensionTransition.PostDimensionTransition after;
        if (found != null) {
            BlockState state = cubes.getBlockState(found);
            exit = BlockUtil.getLargestRectangleAround(found, state.getValue(NetherPortalBlock.AXIS), 21, Direction.Axis.Y, 21,
                    pos -> cubes.getBlockState(pos) == state);
            BlockPos ticketAt = found;
            after = DimensionTransition.PLAY_PORTAL_SOUND.then(arrived -> arrived.placePortalTicket(ticketAt));
        } else {
            // A new portal: the ground under it is read off the server thread, as a generator may fetch it over the network.
            if (crossing.ground == null) {
                CubeGenerator generator = cubes.generator();
                int x = crossing.x, z = crossing.z;
                crossing.ground = CompletableFuture.supplyAsync(() -> {
                    generator.prepareNear(x, z);
                    return Math.max(generator.surfaceY(x, z), generator.waterY(x, z));
                }, Util.ioPool());
            }
            if (!crossing.ground.isDone()) return waiting(entity, crossing, now);
            int ground;
            try {
                ground = crossing.ground.join();
            } catch (RuntimeException failed) {
                Cubic.LOGGER.warn("The ground past a Nether portal at {}, {} could not be read: {}", crossing.x, crossing.z, failed.toString());
                return givenUp(entity, id);
            }
            if (!buildReady(cubes, hold, crossing.x, ground, crossing.z)) return waiting(entity, crossing, now);
            Direction.Axis axis = nether.getBlockState(portal).getOptionalValue(NetherPortalBlock.AXIS).orElse(Direction.Axis.X);
            exit = build(cubic, cubes, crossing.x, ground, crossing.z, axis);
            after = DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET);
        }
        CROSSINGS.remove(id);
        return new Exit(NetherPortalAccess.chunks3$exit(entity, portal, exit, cubic, after));
    }

    /**
     * A crossing waits a tick more: vanilla set the entity's portal cooldown before asking where the portal leads,
     * which would hold it in the portal without asking again until it stepped out, so the cooldown is cleared.
     */
    private static Exit waiting(Entity entity, Crossing crossing, int now) {
        crossing.seen = now;
        if (overdue(crossing.since, now)) return givenUp(entity, entity.getUUID());
        entity.setPortalCooldown(0);
        if (!crossing.told && entity instanceof ServerPlayer player) {
            crossing.told = true;
            player.displayClientMessage(Component.literal("Loading the ground past the portal...").withStyle(ChatFormatting.GRAY), true);
        }
        return WAIT;
    }

    /** A crossing whose exit can't be had now: dropped, and the cooldown vanilla set keeps the entity from trying again until it steps out. */
    private static Exit givenUp(Entity entity, UUID id) {
        CROSSINGS.remove(id);
        if (entity instanceof ServerPlayer player)
            player.displayClientMessage(Component.literal("The ground past this portal could not be loaded yet. Step out and try again in a minute."), false);
        return WAIT;
    }

    /** {@link #nearest}'s answer while the cubes about a registered portal are still being made. */
    private static final BlockPos NOT_READY = new BlockPos(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);

    /**
     * The registered portal block closest to a target column within a square, checked against the real block once the
     * cubes about it are in; {@link #NOT_READY} (compared by identity) while they are asked of the workers and held.
     */
    @Nullable private static BlockPos nearest(ServerCubeWorld cubes, PortalIndex registry, Object hold, BlockPos target, int search) {
        while (true) {
            // Prefer the nearest column, then the lowest block, so the rectangle grows from its bottom.
            BlockPos best = registry.nearest(target, search);
            if (best == null) return null;
            // The frame round it is read next, up to 21 blocks off.
            if (!held(cubes, hold, best.getX() >> 4, best.getY() >> 4, best.getZ() >> 4, 1, 1)) return NOT_READY;
            if (cubes.getBlockState(best).is(Blocks.NETHER_PORTAL)) return best;
            registry.remove(best);
        }
    }

    /** Whether the cubes a new portal at a column reads and builds in are in: holds them, asking the workers for the rest. */
    private static boolean buildReady(ServerCubeWorld cubes, Object hold, int x, int ground, int z) {
        return held(cubes, hold, x >> 4, ground >> 4, z >> 4, 2, 1);
    }

    /**
     * Holds the cubes within {@code across} cubes of a cube sideways and {@code up} up and down for {@code hold},
     * asking the workers for those not loaded (never made here); whether they are all loaded now.
     */
    private static boolean held(ServerCubeWorld cubes, Object hold, int cx, int cy, int cz, int across, int up) {
        long[] keys = new long[(2 * across + 1) * (2 * across + 1) * (2 * up + 1)];
        int i = 0;
        boolean all = true;
        for (int dz = -across; dz <= across; dz++) for (int dx = -across; dx <= across; dx++) for (int dy = -up; dy <= up; dy++) {
            keys[i++] = CubeKey.pack(cx + dx, cy + dy, cz + dz);
            if (!cubes.isLoaded(new BlockPos((cx + dx) << 4, (cy + dy) << 4, (cz + dz) << 4))) all = false;
        }
        cubes.keepFor(hold, HOLD_TICKS, keys);
        return all;
    }

    /**
     * Builds a portal near a column whose ground is known, with its cubes loaded (see {@link #buildReady}): on the
     * nearest level dry ground with room to step out, else on an obsidian platform at the target, clearing the space
     * around it like vanilla does.
     */
    private static BlockUtil.FoundRectangle build(ServerLevel level, ServerCubeWorld cubes, int x, int ground, int z, Direction.Axis axis) {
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
