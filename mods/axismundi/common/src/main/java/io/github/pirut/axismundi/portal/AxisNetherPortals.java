package io.github.pirut.axismundi.portal;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.portal.CubicPortals;
import io.github.pirut.chunks3.portal.PortalIndex;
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

/**
 * Nether portals as vertical shafts (design §4.1, ledger S9 + N9). A lit frame in the Overworld band leads straight
 * down to the same X and Z in the Nether band, and one in the Nether band straight up; there is no 8:1 scale.
 *
 * <p>Frames pair through the Chunks3 {@link PortalIndex}, by full anchor (the lowest corner portal block), so two
 * frames stacked at the same X and Z are two frames with two links. Leaving a frame:
 * <ol>
 *   <li>its linked frame, if it still stands in the other band;</li>
 *   <li>else an unlinked frame of the same size and axis already standing at exactly the same X and Z in the other
 *       band (vanilla's "find a portal" step, in the one column that keeps X and Z);</li>
 *   <li>else a new frame, aligned with this one, placed the way vanilla's {@code PortalForcer.createPortal} places
 *       one, but only in this column: the open spot with room either side nearest the arriving height, else any open
 *       spot, else an obsidian platform and a carved chamber at the clamped height.</li>
 * </ol>
 * An aligned exit of the same size keeps an entity's X and Z exactly ({@link CubicPortals#exitPoint}); vanilla's
 * collision-free nudge then clears it of blocks. Every cube read or written is leased first ({@link AxisTrips}).
 *
 * <p>Portals in the transition bands, the End band and beyond can't be lit (as in vanilla's End), and any that are
 * there anyway lead nowhere.
 */
public final class AxisNetherPortals {
    private AxisNetherPortals() {}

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
        AxisTrips.touch(axis, entity, AxisTrips.Kind.NETHER, pos, AxisNetherPortals::source);
    }

    /** Vanilla asks where the portal at {@code pos} leads (null while the exit's cubes load). */
    @Nullable
    public static DimensionTransition destination(ServerLevel axis, Entity entity, BlockPos pos) {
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

    /** A Nether trip's source: the frame by its full anchor (S3), still standing with the entity in it (S4). */
    private record Frame(Seek seek) implements AxisTrips.Source {
        @Override public Object key() { return seek.anchor(); }

        @Override public AxisTrips.Step first() { return seek; }

        @Override
        public boolean holds(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            BlockUtil.FoundRectangle frame = seek.frame(cubes);
            return frame != null && entity.getBoundingBox().intersects(seek.blocks(frame));
        }
    }

    /** Finds, adopts or builds the exit frame, links it, and arrives. */
    private record Seek(ServerLevel axis, BlockPos anchor, int width, int height,
                        Direction.Axis frameAxis, AxisBands.Band target, int preferredY) implements AxisTrips.Step {
        @Override
        public long[] cubes() {
            PortalIndex index = CubicPortals.index(axis);
            BlockPos linked = index.linked(anchor);
            return linked == null ? column() : AxisTrips.union(column(), footprint(linked));
        }

        /** The paired column in the target band: the frame, a block either side across, and a cube above and below. */
        private long[] column() {
            boolean x = frameAxis == Direction.Axis.X;
            int alongMin = (x ? anchor.getX() : anchor.getZ()) - 2, alongMax = (x ? anchor.getX() : anchor.getZ()) + width + 1;
            int acrossMin = (x ? anchor.getZ() : anchor.getX()) - 2, acrossMax = (x ? anchor.getZ() : anchor.getX()) + 2;
            int minX = x ? alongMin : acrossMin, maxX = x ? alongMax : acrossMax;
            int minZ = x ? acrossMin : alongMin, maxZ = x ? acrossMax : alongMax;
            return AxisTrips.box(minX >> 4, maxX >> 4, target.minCubeY() - 1, target.maxCubeY() + 1, minZ >> 4, maxZ >> 4);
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

            // S2: the first exit, in vanilla's order (linked, then found, then built), with room for this entity at its
            // own X and Z; a blocked one is passed over.
            PortalIndex index = CubicPortals.index(axis);
            BlockUtil.FoundRectangle exit = null;
            if (index.linked(anchor) != null) {
                BlockUtil.FoundRectangle linked = CubicPortals.linkedFrame(axis, anchor);
                if (linked != null && band(linked) == target && landing(axis, entity, from, linked) != null) exit = linked;
            }
            if (exit == null) {
                for (BlockUtil.FoundRectangle found : adoptable(cubes, index)) {
                    if (landing(axis, entity, from, found) != null) {
                        exit = found;
                        break;
                    }
                }
            }
            // N2: a built exit is linked only once its landing is verified clear; else the search goes on.
            for (int attempt = 0; exit == null && attempt < 3; attempt++) {
                BlockUtil.FoundRectangle built = build(axis, cubes, entity, from);
                if (built == null) break;
                if (landing(axis, entity, from, built) != null) exit = built;
            }
            if (exit == null) return new AxisTrips.Stop("no clear exit frame");
            index.link(anchor, CubicPortals.anchor(exit));
            BlockUtil.FoundRectangle frame = exit;
            return new AxisTrips.Arrive(e -> arrive(axis, cubes, e, frame));
        }

        /**
         * The entity's place in the exit frame. Vanilla re-centres a living entity across the portal's plane
         * ({@code LivingEntity.getRelativePortalPosition}); a shaft keeps its X and Z exactly instead, through
         * {@link CubicPortals#exitPoint}, at the first height in the frame with room for it ({@link #landing}). Only
         * when there is none (an exit on the other axis, or no room at all) does it go vanilla's way.
         */
        private DimensionTransition arrive(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockUtil.FoundRectangle exit) {
            DimensionTransition.PostDimensionTransition post = DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET);
            BlockUtil.FoundRectangle from = frame(cubes);
            net.minecraft.world.phys.Vec3 point = from == null ? null : landing(axis, entity, from, exit);
            if (point == null) return CubicPortals.exit(entity, anchor, exit, axis, post);
            return new DimensionTransition(axis, point, entity.getDeltaMovement(), entity.getYRot(), entity.getXRot(), post);
        }

        /**
         * Where an entity coming through {@code from} lands in {@code exit} with its X and Z kept, when it has room
         * there: its own height in the frame first, then each other height the frame allows. Null when the exit is on
         * the other axis or blocked at every height (S2: vanilla's nudge would move it off its X and Z).
         */
        @Nullable
        private net.minecraft.world.phys.Vec3 landing(ServerLevel axis, Entity entity, BlockUtil.FoundRectangle from, BlockUtil.FoundRectangle exit) {
            BlockState exitState = axis.getBlockState(exit.minCorner);
            if (!exitState.is(Blocks.NETHER_PORTAL) || exitState.getValue(NetherPortalBlock.AXIS) != frameAxis) return null;
            net.minecraft.world.entity.EntityDimensions size = entity.getDimensions(entity.getPose());
            // N1: the entity's own X and Z, literally; only its height comes from its place in the frame (a frame resized
            // at the same anchor would otherwise scale the offset sideways).
            double own = CubicPortals.exitPoint(from, exit, frameAxis, entity.position(), size).y;
            net.minecraft.world.phys.Vec3 point = new net.minecraft.world.phys.Vec3(entity.getX(), own, entity.getZ());
            if (axis.noCollision(entity, size.makeBoundingBox(point))) return point;
            int floor = exit.minCorner.getY();
            int top = floor + (int) Math.floor(exit.axis2Size - size.height());
            for (int y = floor; y <= top; y++) {
                net.minecraft.world.phys.Vec3 other = new net.minecraft.world.phys.Vec3(point.x, y, point.z);
                if (axis.noCollision(entity, size.makeBoundingBox(other))) return other;
            }
            return null;
        }

        /**
         * Unlinked frames of the same size and axis standing exactly in the paired column and wholly in the target
         * band, nearest the arrival height first.
         */
        private java.util.List<BlockUtil.FoundRectangle> adoptable(ServerCubeWorld cubes, PortalIndex index) {
            java.util.List<BlockUtil.FoundRectangle> found = new java.util.ArrayList<>();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(anchor.getX(), 0, anchor.getZ());
            for (int y = target.minY(); y <= target.maxY(); y++) {
                BlockState state = cubes.getBlockState(pos.setY(y));
                if (!state.is(Blocks.NETHER_PORTAL) || state.getValue(NetherPortalBlock.AXIS) != frameAxis) continue;
                BlockUtil.FoundRectangle frame = CubicPortals.frame(cubes, pos);
                if (frame == null || !CubicPortals.anchor(frame).equals(pos) || frame.axis1Size != width || frame.axis2Size != height) continue;
                if (band(frame) != target) continue;
                BlockPos other = index.linked(pos);
                if (other != null && live(cubes, other)) continue;
                if (other != null) index.unlink(pos);
                found.add(frame);
            }
            found.sort(java.util.Comparator.comparingInt(f -> Math.abs(f.minCorner.getY() - preferredY)));
            return found;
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
         * Vanilla's {@code PortalForcer.createPortal}, kept to the one column whose frame is aligned with the entry
         * frame (same lowest X and Z, same size and axis) and to the target band.
         */
        @Nullable
        private BlockUtil.FoundRectangle build(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockUtil.FoundRectangle from) {
            Direction along = Direction.get(Direction.AxisDirection.POSITIVE, frameAxis);
            Direction across = along.getClockWise();
            int top = target.maxY();
            int bottom = target.minY();
            int x = anchor.getX(), z = anchor.getZ();
            // Vanilla starts at the heightmap (the first open block over the column), capped at the logical top.
            int k = Math.min(top, cubes.heightTop(Heightmap.Types.MOTION_BLOCKING, x, z, bottom, top) + 1);
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, k, z);
            BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
            double d0 = -1.0, d1 = -1.0;
            BlockPos best = null, fallback = null;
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
                if (!canHostFrame(cubes, m, probe, along, across, 0) || !clearOfPortals(cubes, m, along, across)
                        || !roomForEntity(axis, entity, from, m)) continue;
                double d2 = (double) (l - preferredY) * (l - preferredY);
                if (canHostFrame(cubes, m, probe, along, across, -1) && canHostFrame(cubes, m, probe, along, across, 1)
                        && (d0 == -1.0 || d0 > d2)) {
                    d0 = d2;
                    best = m.immutable();
                }
                if (d0 == -1.0 && (d1 == -1.0 || d1 > d2)) {
                    d1 = d2;
                    fallback = m.immutable();
                }
            }
            BlockPos.MutableBlockPos set = new BlockPos.MutableBlockPos();
            if (d0 == -1.0 && d1 != -1.0) {
                best = fallback;
                d0 = d1;
                // Vanilla's less roomy spot has rock beside the frame, and its collision nudge would then move an
                // entity that comes through off-centre. Carve the sides (floor kept or filled) so X and Z hold.
                for (int i3 = -1; i3 <= 1; i3 += 2) {
                    for (int j3 = 0; j3 < width; j3++) {
                        for (int k3 = -1; k3 < height; k3++) {
                            set.setWithOffset(best, j3 * along.getStepX() + i3 * across.getStepX(), k3, j3 * along.getStepZ() + i3 * across.getStepZ());
                            BlockState state = cubes.getBlockState(set);
                            if (k3 < 0) {
                                if (!state.isSolid()) axis.setBlockAndUpdate(set, Blocks.OBSIDIAN.defaultBlockState());
                            } else if (!state.isAir()) {
                                axis.setBlockAndUpdate(set, Blocks.AIR.defaultBlockState());
                            }
                        }
                    }
                }
            }
            if (d0 == -1.0) {
                // No open spot in the column: a platform at the arriving height, clamped as vanilla clamps it.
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
                        BlockPos candidate = new BlockPos(x, y, z);
                        if (clearOfPortals(cubes, candidate, along, across) && roomForEntity(axis, entity, from, candidate)) {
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

        private boolean canHostFrame(ServerCubeWorld cubes, BlockPos origin, BlockPos.MutableBlockPos probe,
                                     Direction along, Direction across, int offset) {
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
         * Whether an entity coming through {@code from} would find no collidable entity (a boat, say) at some height of
         * its landing in a frame built at {@code origin}; the blocks there are portal and carved air once it is built (N2).
         */
        private boolean roomForEntity(ServerLevel axis, Entity entity, BlockUtil.FoundRectangle from, BlockPos origin) {
            net.minecraft.world.entity.EntityDimensions size = entity.getDimensions(entity.getPose());
            BlockUtil.FoundRectangle at = new BlockUtil.FoundRectangle(origin.immutable(), width, height);
            double own = CubicPortals.exitPoint(from, at, frameAxis, entity.position(), size).y;
            if (axis.getEntityCollisions(entity, size.makeBoundingBox(entity.getX(), own, entity.getZ())).isEmpty()) return true;
            int top = origin.getY() + (int) Math.floor(height - size.height());
            for (int y = origin.getY(); y <= top; y++) {
                if (axis.getEntityCollisions(entity, size.makeBoundingBox(entity.getX(), y, entity.getZ())).isEmpty()) return true;
            }
            return false;
        }

        /**
         * Whether a frame at {@code origin}, its carved sides, and the block round them hold no Nether portal block: a
         * build there neither overwrites a standing portal nor breaks the obsidian ring of one.
         */
        private boolean clearOfPortals(ServerCubeWorld cubes, BlockPos origin, Direction along, Direction across) {
            BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
            for (int i = -2; i <= width + 1; i++) {
                for (int a = -2; a <= 2; a++) {
                    for (int j = -2; j <= height + 1; j++) {
                        probe.setWithOffset(origin, along.getStepX() * i + across.getStepX() * a, j, along.getStepZ() * i + across.getStepZ() * a);
                        if (cubes.getBlockState(probe).is(Blocks.NETHER_PORTAL)) return false;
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
