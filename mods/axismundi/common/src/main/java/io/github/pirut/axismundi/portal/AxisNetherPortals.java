package io.github.pirut.axismundi.portal;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisRespawn;
import io.github.pirut.chunks3.CubicLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.phys.Vec3;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.portal.CubicPortals;
import io.github.pirut.chunks3.portal.PortalIndex;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.HashSet;
import java.util.Comparator;
import java.util.List;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import javax.annotation.Nullable;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.DimensionTransition;

/** Nether shafts search around a 1:1 target in the opposite band and persist their reciprocal frame link. */
public final class AxisNetherPortals {
    private AxisNetherPortals() {}

    private static BiPredicate<ServerLevel, BlockPos> seamless;

    private static Predicate<BlockState> seamlessInterior = state -> false;

    /** Optional Fabric integration claims vanilla interior blocks while their seamless pair is preparing. */
    public static void seamless(BiPredicate<ServerLevel, BlockPos> prepare, Predicate<BlockState> interior) {
        seamless = prepare;
        seamlessInterior = interior;
    }

    /** The band a frame anchored in {@code from} leads to, or null when a portal there leads nowhere. */
    @Nullable
    public static AxisBands.Band target(AxisBands.Band from) {
        return switch (from) {
            case OVERWORLD -> AxisBands.Band.NETHER;
            case NETHER -> AxisBands.Band.OVERWORLD;
            default -> null;
        };
    }

    /**
     * The band a frame of portal blocks from {@code bottomY} up {@code height} blocks lies in, obsidian ring included,
     * when the whole frame fits inside one band whose portals lead somewhere; else null (S10: a frame lit just under a
     * seam that reaches into a transition band is no portal).
     */
    @Nullable
    public static AxisBands.Band band(int bottomY, int height) {
        AxisBands.Band low = AxisBands.ofY(bottomY - 1), high = AxisBands.ofY(bottomY + height);
        return low == high && target(low) != null ? low : null;
    }

    /** {@link #band(int, int)} for a frame of portal blocks. */
    @Nullable
    public static AxisBands.Band band(BlockUtil.FoundRectangle frame) {
        return band(frame.minCorner.getY(), frame.axis2Size);
    }

    /** An entity touched a portal block: start readying its exit's cubes. */
    public static void touch(ServerLevel axis, Entity entity, BlockPos pos) {
        if (seamless != null && seamless.test(axis, pos)) return;
        AxisTrips.touch(axis, entity, AxisTrips.Kind.NETHER, pos, AxisNetherPortals::source);
    }

    /** Vanilla asks where the portal at {@code pos} leads (null while the exit's cubes load). */
    @Nullable
    public static DimensionTransition destination(ServerLevel axis, Entity entity, BlockPos pos) {
        if (seamless != null && seamless.test(axis, pos)) return null;
        return AxisTrips.destination(axis, entity, AxisTrips.Kind.NETHER, pos, false, AxisNetherPortals::source);
    }

    @Nullable
    private static AxisTrips.Source source(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockPos entry) {
        BlockUtil.FoundRectangle from = CubicPortals.frame(cubes, entry);
        if (from == null) return null;
        AxisBands.Band source = band(from);
        if (source == null) return null;
        AxisBands.Band target = target(source);
        Direction.Axis axisDir = cubes.getBlockState(entry).getValue(NetherPortalBlock.AXIS);
        // Vanilla keeps the entity's height across a Nether trip (only X and Z scale); here, its height in the layer.
        int preferred = Mth.clamp(target.toWorldY(source.toNativeY(entity.getBlockY())), target.minY(), target.maxY());
        return new Frame(new Seek(axis, CubicPortals.anchor(from), from.axis1Size, from.axis2Size, axisDir, target, preferred));
    }

    /** Prepares an equal-aperture pair as soon as a seamless frame is lit. The callback runs with both frames resident. */
    public static CompletableFuture<Void> preparePair(ServerLevel level, BlockPos entry,
            BiConsumer<BlockUtil.FoundRectangle, BlockUtil.FoundRectangle> connect) {
        if (!(CubicLevel.of(level) instanceof ServerCubeWorld cubes)) return CompletableFuture.completedFuture(null);
        var from = CubicPortals.frame(cubes, entry);
        if (from == null || band(from) == null) return CompletableFuture.completedFuture(null);
        var source = band(from);
        var target = target(source);
        var dir = cubes.getBlockState(entry).getValue(NetherPortalBlock.AXIS);
        var seek = new Seek(level, from.minCorner, from.axis1Size, from.axis2Size, dir, target,
                Mth.clamp(target.toWorldY(source.toNativeY(entry.getY())), target.minY(), target.maxY()));
        var lease = cubes.lease(AxisTrips.union(footprint(from.minCorner), seek.cubes()));
        return lease.ready().copy().orTimeout(120, TimeUnit.SECONDS).thenAcceptAsync(ready -> {
            if (seek.frame(cubes) != null && AxisTrips.loaded(cubes, seek.cubes())) {
                var exit = seek.select(cubes, null);
                if (exit != null) connect.accept(from, exit);
            }
        }, level.getServer()).whenComplete((unused, error) -> lease.close());
    }

    /** Opens only the two saved apertures. A stale or resized frame stays available for ordinary portal travel. */
    public static CompletableFuture<Void> prepareSavedPair(ServerLevel level, ServerCubeWorld cubes,
            BlockPos anchor, BlockPos partner, BiConsumer<BlockUtil.FoundRectangle, BlockUtil.FoundRectangle> convert) {
        var lease = cubes.lease(AxisTrips.union(footprint(anchor), footprint(partner)));
        return lease.ready().copy().orTimeout(120, TimeUnit.SECONDS).thenAcceptAsync(ready -> {
            var index = CubicPortals.index(level);
            if (!partner.equals(index.linked(anchor)) || !anchor.equals(index.linked(partner))) return;
            var from = CubicPortals.frame(cubes, anchor);
            var to = CubicPortals.frame(cubes, partner);
            if (from == null || to == null || !anchor.equals(from.minCorner) || !partner.equals(to.minCorner)
                    || band(from) == null || target(band(from)) != band(to) || from.axis1Size != to.axis1Size
                    || from.axis2Size != to.axis2Size || cubes.getBlockState(anchor) != cubes.getBlockState(partner)) return;
            convert.accept(from, to);
        }, level.getServer()).whenComplete((unused, error) -> lease.close());
    }

    /** A Nether trip's source: the frame by its full anchor (S3), still standing with the entity in it (S4). */
    private record Frame(Seek seek) implements AxisTrips.Source {
        @Override public Object key() { return seek.anchor(); }

        @Override public AxisTrips.Step first() {
            BlockPos linked = CubicPortals.index(seek.axis()).linked(seek.anchor());
            return linked == null ? seek : new Linked(seek, linked);
        }

        @Override
        public boolean holds(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            BlockUtil.FoundRectangle frame = seek.frame(cubes);
            return frame != null && entity.getBoundingBox().intersects(seek.blocks(frame));
        }
    }

    /** Round trips need only the linked frame, even when the rest of the search region is cold. */
    private record Linked(Seek seek, BlockPos anchor) implements AxisTrips.Step {
        @Override public long[] cubes() { return footprint(anchor); }

        @Override public AxisTrips.Outcome run(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            if (anchor.equals(CubicPortals.index(axis).linked(seek.anchor()))) {
                var frame = CubicPortals.frame(cubes, anchor);
                if (frame != null && frame.minCorner.equals(anchor) && seek.usable(cubes, entity, frame)) {
                    // A cold saved partner is now resident. Let the integration take compatible apertures.
                    if (seamless != null && seamless.test(axis, seek.anchor())) return new AxisTrips.Stop("converting linked shaft");
                    return seek.arrive(cubes, frame);
                }
            }
            return new AxisTrips.Next(seek);
        }
    }

    /** Finds, adopts or builds the exit frame, links it, and arrives. */
    private record Seek(ServerLevel axis, BlockPos anchor, int width, int height,
                        Direction.Axis frameAxis, AxisBands.Band target, int preferredY) implements AxisTrips.Step {
        @Override
        public long[] cubes() {
            PortalIndex index = CubicPortals.index(axis);
            BlockPos linked = index.linked(anchor);
            var keys = new LongOpenHashSet();
            // PortalForcer.createPortal searches a 16-block spiral. Include its whole ring and side tests.
            int reach = 18 + Math.max(2, width);
            keys.addAll(new LongArrayList(AxisTrips.box((anchor.getX()-reach)>>4, (anchor.getX()+reach)>>4,
                    target.minCubeY()-1, target.maxCubeY()+1, (anchor.getZ()-reach)>>4, (anchor.getZ()+reach)>>4)));
            if (linked != null) keys.addAll(new LongArrayList(footprint(linked)));
            for (BlockPos pos : candidates(index)) {
                // Index entries are individual portal blocks. A frame may extend in either direction from one.
                int r = CubicPortals.MAX_FRAME;
                keys.addAll(new LongArrayList(AxisTrips.box((pos.getX()-r)>>4, (pos.getX()+r)>>4,
                        (pos.getY()-r)>>4, (pos.getY()+r)>>4, (pos.getZ()-r)>>4, (pos.getZ()+r)>>4)));
            }
            return keys.toLongArray();
        }

        private List<BlockPos> candidates(PortalIndex index) {
            BlockPos at = new BlockPos(anchor.getX(), preferredY, anchor.getZ());
            int radius = target == AxisBands.Band.NETHER ? 16 : 128;
            return index.portals().stream().filter(pos -> AxisBands.ofY(pos.getY()) == target
                    && Math.abs(pos.getX()-at.getX()) <= radius && Math.abs(pos.getZ()-at.getZ()) <= radius
                    && axis.getWorldBorder().isWithinBounds(pos))
                    .sorted(Comparator.<BlockPos>comparingDouble(pos -> pos.distSqr(at)).thenComparingInt(BlockPos::getY))
                    .toList();
        }

        /** The entry frame as it stands now, or null when it changed (moved, resized, turned, or left its band). */
        @Nullable
        BlockUtil.FoundRectangle frame(ServerCubeWorld cubes) {
            BlockState state = cubes.getBlockState(anchor);
            if (!state.is(Blocks.NETHER_PORTAL) || state.getValue(NetherPortalBlock.AXIS) != frameAxis) return null;
            BlockUtil.FoundRectangle frame = CubicPortals.frame(cubes, anchor);
            if (frame == null || !CubicPortals.anchor(frame).equals(anchor) || frame.axis1Size != width || frame.axis2Size != height) return null;
            AxisBands.Band band = band(frame);
            return band != null && AxisNetherPortals.target(band) == target ? frame : null;
        }

        /** The box of a frame's portal blocks. */
        net.minecraft.world.phys.AABB blocks(BlockUtil.FoundRectangle frame) {
            BlockPos min = frame.minCorner;
            boolean x = frameAxis == Direction.Axis.X;
            return new net.minecraft.world.phys.AABB(min.getX(), min.getY(), min.getZ(),
                    min.getX() + (x ? frame.axis1Size : 1), min.getY() + frame.axis2Size, min.getZ() + (x ? 1 : frame.axis1Size));
        }

        @Override
        public AxisTrips.Outcome run(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            BlockUtil.FoundRectangle from = frame(cubes);
            if (from == null) return new AxisTrips.Stop("source frame changed");
            // The link may have changed since the cubes were asked for: lease its frame too before reading it.
            long[] keys = cubes();
            if (!AxisTrips.loaded(cubes, keys)) return new AxisTrips.Next(this);

            BlockUtil.FoundRectangle exit = select(cubes, entity);
            if (exit == null) return new AxisTrips.Stop("no clear exit frame");
            return arrive(cubes, exit);
        }

        private AxisTrips.Arrive arrive(ServerCubeWorld cubes, BlockUtil.FoundRectangle exit) {
            return new AxisTrips.Arrive(e -> {
                DimensionTransition arrival = transition(cubes, e, exit);
                if (arrival != null && e instanceof ServerPlayer player) {
                    cubes.sendLandingTerrain(player, player.getDimensions(player.getPose()).makeBoundingBox(arrival.pos()).inflate(1));
                }
                return arrival;
            });
        }

        @Nullable
        private BlockUtil.FoundRectangle select(ServerCubeWorld cubes, @Nullable Entity entity) {
            PortalIndex index = CubicPortals.index(axis);
            BlockUtil.FoundRectangle exit = CubicPortals.linkedFrame(axis, anchor);
            // A saved partner may have another aperture. Leave that pair to ordinary shaft travel.
            if (entity == null && exit != null && band(exit) == target && !usable(cubes, null, exit)) return null;
            if (!usable(cubes, entity, exit)) {
                exit = null;
                var seen = new HashSet<BlockPos>();
                for (BlockPos pos : candidates(index)) {
                    var found = CubicPortals.frame(cubes, pos);
                    if (found == null || !seen.add(found.minCorner)) continue;
                    BlockPos owner = index.linked(found.minCorner);
                    if (owner != null && !owner.equals(anchor) && live(cubes, owner)) continue;
                    if (usable(cubes, entity, found)) {
                        exit = found;
                        break;
                    }
                }
            }
            if (exit == null) exit = build(axis, cubes, entity, entity == null ? width : 2, entity == null ? height : 3);
            if (!usable(cubes, entity, exit)) return null;
            index.link(anchor, exit.minCorner);
            return exit;
        }

        private boolean usable(ServerCubeWorld cubes, @Nullable Entity entity, @Nullable BlockUtil.FoundRectangle frame) {
            if (frame == null || band(frame) != target) return false;
            if (entity != null) return transition(cubes, entity, frame) != null;
            // Seamless pairs have equal apertures and orientation.
            return frame.axis1Size == width && frame.axis2Size == height
                    && cubes.getBlockState(frame.minCorner).getValue(NetherPortalBlock.AXIS) == frameAxis;
        }

        @Nullable
        private DimensionTransition transition(ServerCubeWorld cubes, Entity entity, BlockUtil.FoundRectangle frame) {
            var post = DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET);
            var arrival = CubicPortals.exit(entity, anchor, frame, axis, post);
            EntityDimensions size = entity.getDimensions(entity.getPose());
            Vec3 point = arrival.pos();
            return AxisRespawn.isPlayerBoxClear(cubes, point.x, point.y, point.z, size.width()/2.0, size.height())
                    && axis.noCollision(entity, size.makeBoundingBox(point)) ? arrival : null;
        }

        /**
         * Whether a linked frame still stands, read only from loaded cubes. When they aren't loaded the frame counts as
         * standing, so an unknown link is never stolen and nothing waits on its cubes.
         */
        private static boolean live(ServerCubeWorld cubes, BlockPos other) {
            for (long key : footprint(other)) {
                if (cubes.cube(key) == null) return true;
            }
            BlockUtil.FoundRectangle frame = CubicPortals.frame(cubes, other);
            return frame != null && CubicPortals.anchor(frame).equals(other);
        }

        /**
         * Vanilla's 16-block site spiral and floor, side-room, and fallback tests within the target band's height range.
         */
        @Nullable
        private BlockUtil.FoundRectangle build(ServerLevel axis, ServerCubeWorld cubes, @Nullable Entity entity, int width, int height) {
            Direction along = Direction.get(Direction.AxisDirection.POSITIVE, frameAxis);
            Direction across = along.getClockWise();
            int top = target.maxY();
            int bottom = target.minY();
            BlockPos goal = new BlockPos(anchor.getX(), preferredY, anchor.getZ());
            BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
            double d0 = -1.0, d1 = -1.0;
            BlockPos best = null, fallback = null;
            for (BlockPos column : BlockPos.spiralAround(goal, 16, Direction.EAST, Direction.SOUTH)) {
                if (!axis.getWorldBorder().isWithinBounds(column) || !axis.getWorldBorder().isWithinBounds(column.relative(along, width-1))) continue;
                int k = Math.min(top, cubes.heightTop(Heightmap.Types.MOTION_BLOCKING, column.getX(), column.getZ(), bottom, top) + 1);
                BlockPos.MutableBlockPos m = column.mutable();
                for (int l = k; l >= bottom; l--) {
                    m.setY(l);
                    if (!replaceable(cubes, m)) continue;
                    int i1 = l;
                    while (l > bottom && replaceable(cubes, m.move(Direction.DOWN))) l--;
                    // The whole frame, obsidian included, stays in the band (S10).
                    if (l + height + 1 > top || l - 1 < bottom) continue;
                    int j1 = i1 - l;
                    if (j1 > 0 && j1 < height) continue;
                    m.setY(l);
                    if (!canHostFrame(cubes, m, probe, along, across, 0, width, height)
                            || occupied(entity, m, width, height)) continue;
                    double d2 = m.distSqr(goal);
                    if (canHostFrame(cubes, m, probe, along, across, -1, width, height) && canHostFrame(cubes, m, probe, along, across, 1, width, height)
                            && (d0 == -1.0 || d0 > d2)) {
                        d0 = d2;
                        best = m.immutable();
                    }
                    if (d0 == -1.0 && (d1 == -1.0 || d1 > d2)) {
                        d1 = d2;
                        fallback = m.immutable();
                    }
                }
            }
            BlockPos.MutableBlockPos set = new BlockPos.MutableBlockPos();
            if (d0 == -1.0 && d1 != -1.0) {
                best = fallback;
                d0 = d1;
            }
            if (d0 == -1.0) {
                // No open site within the spiral: a platform at the arriving height, clamped as vanilla clamps it.
                int low = target.toWorldY(Math.max(target.toNativeY(bottom) + 1, 70));
                int high = top - 9 - Math.max(0, height - 3);
                if (high < low) return null;
                // S1: frames stacked at one X and Z can clamp to the same height; the nearest height whose carve and
                // frame touch no standing portal, so a second build never overwrites the first one's exit.
                int start = Mth.clamp(preferredY, low, high);
                best = null;
                for (int d = 0; best == null && (start - d >= low || start + d <= high); d++) {
                    for (int y : new int[]{start - d, start + d}) {
                        if (y < low || y > high) continue;
                        BlockPos candidate = axis.getWorldBorder().clampToBounds(goal.relative(along, -1).atY(y));
                        if (clearOfPortals(cubes, candidate, along, across, width, height) && !occupied(entity, candidate, width, height)) {
                            best = candidate;
                            break;
                        }
                    }
                }
                if (best == null) return null;
                for (int i3 = -1; i3 < 2; i3++) {
                    for (int j3 = 0; j3 < width; j3++) {
                        for (int k3 = -1; k3 < height; k3++) {
                            BlockState state = k3 < 0 ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState();
                            set.setWithOffset(best, j3 * along.getStepX() + i3 * across.getStepX(), k3, j3 * along.getStepZ() + i3 * across.getStepZ());
                            axis.setBlockAndUpdate(set, state);
                        }
                    }
                }
            }
            for (int l1 = -1; l1 <= width; l1++) {
                for (int j2 = -1; j2 <= height; j2++) {
                    if (l1 == -1 || l1 == width || j2 == -1 || j2 == height) {
                        set.setWithOffset(best, l1 * along.getStepX(), j2, l1 * along.getStepZ());
                        axis.setBlock(set, Blocks.OBSIDIAN.defaultBlockState(), 3);
                    }
                }
            }
            BlockState portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, frameAxis);
            for (int k2 = 0; k2 < width; k2++) {
                for (int l2 = 0; l2 < height; l2++) {
                    set.setWithOffset(best, k2 * along.getStepX(), l2, k2 * along.getStepZ());
                    axis.setBlock(set, portal, 18);
                }
            }
            return new BlockUtil.FoundRectangle(best.immutable(), width, height);
        }

        private boolean occupied(@Nullable Entity entity, BlockPos origin, int width, int height) {
            if (entity == null) return false;
            var aperture = new net.minecraft.world.phys.AABB(origin.getX(), origin.getY(), origin.getZ(),
                    origin.getX() + (frameAxis == Direction.Axis.X ? width : 1), origin.getY() + height,
                    origin.getZ() + (frameAxis == Direction.Axis.Z ? width : 1));
            return !axis.getEntityCollisions(entity, aperture).isEmpty();
        }

        private boolean canHostFrame(ServerCubeWorld cubes, BlockPos origin, BlockPos.MutableBlockPos probe,
                                     Direction along, Direction across, int offset, int width, int height) {
            for (int i = -1; i <= width; i++) {
                for (int j = -1; j <= height; j++) {
                    probe.setWithOffset(origin, along.getStepX() * i + across.getStepX() * offset, j,
                            along.getStepZ() * i + across.getStepZ() * offset);
                    if (j < 0 && !cubes.getBlockState(probe).isSolid()) return false;
                    if (j >= 0 && !replaceable(cubes, probe)) return false;
                }
            }
            return true;
        }

        /**
         * Whether a frame at {@code origin}, its carved sides, and the block round them hold no Nether portal block: a
         * build there neither overwrites a standing portal nor breaks the obsidian ring of one.
         */
        private boolean clearOfPortals(ServerCubeWorld cubes, BlockPos origin, Direction along, Direction across, int width, int height) {
            BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
            for (int i = -2; i <= width + 1; i++) {
                for (int a = -2; a <= 2; a++) {
                    for (int j = -2; j <= height + 1; j++) {
                        probe.setWithOffset(origin, along.getStepX() * i + across.getStepX() * a, j, along.getStepZ() * i + across.getStepZ() * a);
                        BlockState state = cubes.getBlockState(probe);
                        if (state.is(Blocks.NETHER_PORTAL) || seamlessInterior.test(state)) return false;
                    }
                }
            }
            return true;
        }

        private static boolean replaceable(ServerCubeWorld cubes, BlockPos pos) {
            BlockState state = cubes.getBlockState(pos);
            return state.canBeReplaced() && state.getFluidState().isEmpty();
        }
    }

    /** The cubes {@link CubicPortals#linkedFrame} reads for a frame anchored at {@code other} (kept in step with it). */
    static long[] footprint(BlockPos other) {
        LongArrayList keys = new LongArrayList();
        int max = CubicPortals.MAX_FRAME;
        for (int cy = (other.getY() - 1) >> 4; cy <= (other.getY() + max) >> 4; cy++) {
            for (int cz = (other.getZ() - 1) >> 4; cz <= (other.getZ() + max) >> 4; cz++) {
                for (int cx = (other.getX() - 1) >> 4; cx <= (other.getX() + max) >> 4; cx++) keys.add(CubeKey.pack(cx, cy, cz));
            }
        }
        return keys.toLongArray();
    }
}
