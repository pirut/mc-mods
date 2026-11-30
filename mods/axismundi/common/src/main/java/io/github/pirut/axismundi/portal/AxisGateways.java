package io.github.pirut.axismundi.portal;

import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.mixin.EndGatewayAccess;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.ServerCubeWorld;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.EndFeatures;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.EndGatewayConfiguration;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * End gateways inside {@code axismundi:world} (design §4.2, ledger S10 + N7). They work in the End band only.
 *
 * <p>A gateway with a known exit (the outer islands' return gateways, whose {@code exit_portal} was raised to
 * {@code (100, 690, 0)} once when their chunk was copied in; or one already used) leads there, readying the cubes
 * round it first. A gateway without one (the main island's, from the dragon fight) runs vanilla's delayed search
 * ({@code TheEndGatewayBlockEntity.findOrCreateValidTeleportPos} and the probes under it) in End-band terms: empty
 * chunks are End cube columns with no blocks in {@code 640..895}, the spawn search starts at native 30 (670) and
 * measures from the End origin {@code (0, 640, 0)}, height scans run {@code 895} down to {@code 641}, and the fallback
 * island is seeded from its unshifted position. Every probe reads leased, loaded End cubes, never a carrier chunk's
 * sections.
 */
public final class AxisGateways {
    /** Vanilla's distance out along the gateway's direction before the search for land. */
    private static final double SEARCH_DISTANCE = 1024.0;
    /** Vanilla's steps back and forward, 16 blocks each. */
    private static final int SEARCH_STEPS = 16;

    /** Diagnostics for the headless tests: probes made, and probes that met an unloaded cube (should stay 0). */
    private static final AtomicLong PROBES = new AtomicLong();
    private static final AtomicLong UNLOADED_PROBES = new AtomicLong();
    private static final AtomicInteger PROBE_MIN_Y = new AtomicInteger(Integer.MAX_VALUE);
    private static final AtomicInteger PROBE_MAX_Y = new AtomicInteger(Integer.MIN_VALUE);

    private AxisGateways() {}

    public static long probes() { return PROBES.get(); }
    public static long unloadedProbes() { return UNLOADED_PROBES.get(); }
    public static int probeMinY() { return PROBE_MIN_Y.get(); }
    public static int probeMaxY() { return PROBE_MAX_Y.get(); }

    /** Vanilla asks where a gateway leads: nowhere outside the End band; else its exit once the cubes are ready. */
    @Nullable
    public static DimensionTransition destination(ServerLevel axis, Entity entity, BlockPos pos) {
        if (AxisBands.ofY(pos.getY()) != AxisBands.Band.END) return null;
        return AxisTrips.destination(axis, entity, AxisTrips.Kind.GATEWAY, pos, true, AxisGateways::source);
    }

    @Nullable
    private static AxisTrips.Source source(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockPos entry) {
        AxisTrips.Step first = first(axis, cubes, entity, entry);
        return first == null ? null : new Gateway(entry.immutable(), first);
    }

    /** A gateway trip's source: that gateway, which must still stand, with its block entity, until the trip ends (S4). */
    private record Gateway(BlockPos entry, AxisTrips.Step first) implements AxisTrips.Source {
        @Override public Object key() { return entry; }

        @Override
        public boolean holds(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            return cubes.getBlockState(entry).is(Blocks.END_GATEWAY) && axis.getBlockEntity(entry) instanceof TheEndGatewayBlockEntity;
        }
    }

    @Nullable
    private static AxisTrips.Step first(ServerLevel axis, ServerCubeWorld cubes, Entity entity, BlockPos entry) {
        if (!(axis.getBlockEntity(entry) instanceof TheEndGatewayBlockEntity gateway)) return null;
        EndGatewayAccess access = (EndGatewayAccess) gateway;
        BlockPos exit = access.axismundi$exitPortal();
        if (exit == null) return new Seek(entry.immutable());
        if (AxisBands.ofY(exit.getY()) != AxisBands.Band.END) {
            AxisMundi.LOGGER.warn("Axis Mundi End gateway at {} has an exit outside the End band ({}); it leads nowhere", entry, exit);
            return null;
        }
        return new Land(exit, access.axismundi$exactTeleport());
    }

    /** {@code findExitPortalXZPosTentative}: out 1024 along the gateway's direction, then back past land, then forward to it. */
    private record Seek(BlockPos entry) implements AxisTrips.Step {
        @Override
        public long[] cubes() {
            LongLinkedOpenHashSet keys = new LongLinkedOpenHashSet();
            Vec3 dir = direction(entry);
            Vec3 start = dir.scale(SEARCH_DISTANCE);
            Vec3 back = start, ahead = start;
            column(keys, start);
            for (int i = 0; i < SEARCH_STEPS; i++) {
                back = back.add(dir.scale(-16.0));
                ahead = ahead.add(dir.scale(16.0));
                column(keys, back);
                column(keys, ahead);
            }
            return keys.toLongArray();
        }

        @Override
        public AxisTrips.Outcome run(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            Vec3 dir = direction(entry);
            Vec3 at = dir.scale(SEARCH_DISTANCE);
            LongLinkedOpenHashSet missing = new LongLinkedOpenHashSet();
            for (int j = SEARCH_STEPS; ; at = at.add(dir.scale(-16.0))) {
                Boolean empty = columnEmpty(cubes, at, missing);
                if (empty == null) return new AxisTrips.Next(new Retry(this, missing.toLongArray()));
                if (empty || j-- <= 0) break;
            }
            for (int k = SEARCH_STEPS; ; at = at.add(dir.scale(16.0))) {
                Boolean empty = columnEmpty(cubes, at, missing);
                if (empty == null) return new AxisTrips.Next(new Retry(this, missing.toLongArray()));
                if (!empty || k-- <= 0) break;
            }
            return new AxisTrips.Next(new Settle(entry, at));
        }
    }

    /** {@code findValidSpawnInChunk}, the fallback island, then {@code findTallestBlock} round the spot. */
    private record Settle(BlockPos entry, Vec3 at) implements AxisTrips.Step {
        @Override
        public long[] cubes() {
            int cx = Mth.floor(at.x / 16.0), cz = Mth.floor(at.z / 16.0);
            return AxisTrips.box(cx - 1, cx + 1, AxisBands.END_MIN_CUBE_Y, AxisBands.END_MAX_CUBE_Y, cz - 1, cz + 1);
        }

        @Override
        public AxisTrips.Outcome run(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            int cx = Mth.floor(at.x / 16.0), cz = Mth.floor(at.z / 16.0);
            BlockPos spawn = validSpawn(axis, cubes, cx, cz);
            if (spawn == null) {
                BlockPos island = BlockPos.containing(at.x + 0.5, 75.0 + AxisBands.END_OFFSET, at.z + 0.5);
                // Seeded from the unshifted position, so the island is vanilla's.
                RandomSource random = RandomSource.create(island.below(AxisBands.END_OFFSET).asLong());
                axis.registryAccess().registry(Registries.CONFIGURED_FEATURE)
                        .flatMap(registry -> registry.getHolder(EndFeatures.END_ISLAND))
                        .ifPresent(feature -> feature.value().place(axis, axis.getChunkSource().getGenerator(), random, island));
                spawn = island;
            }
            BlockPos tallest = tallest(axis, cubes, spawn, 16, true, GATEWAY_TOP);
            if (tallest == null) return new AxisTrips.Next(new Retry(this, around(spawn, 16)));
            return new AxisTrips.Next(new Open(entry, newExit(tallest)));
        }
    }

    /** Builds the new exit gateway pointing back, and records it on the gateway entered. */
    private record Open(BlockPos entry, BlockPos exit) implements AxisTrips.Step {
        @Override
        public long[] cubes() {
            return AxisTrips.union(
                    AxisTrips.box((exit.getX() - 6) >> 4, (exit.getX() + 6) >> 4, AxisBands.END_MIN_CUBE_Y, AxisBands.END_MAX_CUBE_Y,
                            (exit.getZ() - 6) >> 4, (exit.getZ() + 6) >> 4),
                    AxisTrips.blockBox(exit.getX() - 1, exit.getX() + 1, exit.getY() - 2, exit.getY() + 2, exit.getZ() - 1, exit.getZ() + 1));
        }

        @Override
        public AxisTrips.Outcome run(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            if (!(axis.getBlockEntity(entry) instanceof TheEndGatewayBlockEntity gateway)) return new AxisTrips.Stop("gateway gone");
            EndGatewayAccess access = (EndGatewayAccess) gateway;
            if (access.axismundi$exitPortal() == null) {
                Feature.END_GATEWAY.place(EndGatewayConfiguration.knownExit(entry, false), axis,
                        axis.getChunkSource().getGenerator(), RandomSource.create(), exit);
                gateway.setExitPosition(exit, access.axismundi$exactTeleport());
            }
            BlockPos known = access.axismundi$exitPortal();
            return new AxisTrips.Next(new Land(known, access.axismundi$exactTeleport()));
        }
    }

    /** {@code getPortalPosition} with a known exit: exactly there, or on the tallest block near it. */
    private record Land(BlockPos exit, boolean exact) implements AxisTrips.Step {
        @Override
        public long[] cubes() {
            if (exact) return AxisTrips.blockBox(exit.getX() - 16, exit.getX() + 16, exit.getY() - 16, exit.getY() + 16, exit.getZ() - 16, exit.getZ() + 16);
            return around(exit, 5);
        }

        @Override
        public AxisTrips.Outcome run(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            BlockPos target = exit;
            if (!exact) {
                // findExitPosition: the tallest non-bedrock block within 5 of the exit, beside it, and one up.
                BlockPos tallest = tallest(axis, cubes, exit.offset(0, 2, 0), 5, false, LANDING_TOP);
                if (tallest == null) return new AxisTrips.Next(new Retry(this, around(exit, 5)));
                target = tallest.above();
                // S7: feet stay in the End band even when nothing near the exit was low enough to stand on.
                if (target.getY() > AxisBands.END_MAX_Y) target = target.atY(AxisBands.END_MAX_Y);
            }
            Vec3 landing = target.getBottomCenter();
            // N7: a searched landing must have room for the entity (a clamp under the gateway's bedrock cap does not);
            // with none, the trip ends rather than put it in a block.
            if (!exact) {
                // N7: the whole collision footprint (vanilla's collision scan reads a block past the box) is leased
                // and loaded before the check; an unloaded cube would read as open air.
                net.minecraft.world.phys.AABB box = entity.getDimensions(entity.getPose()).makeBoundingBox(landing);
                long[] footprint = AxisTrips.blockBox(Mth.floor(box.minX) - 1, Mth.floor(box.maxX) + 1,
                        Mth.floor(box.minY) - 1, Mth.floor(box.maxY) + 1, Mth.floor(box.minZ) - 1, Mth.floor(box.maxZ) + 1);
                for (long key : footprint) {
                    if (cubes.cube(key) == null) return new AxisTrips.Next(new Retry(this, footprint));
                }
                if (!axis.noCollision(entity, box)) return new AxisTrips.Stop("no clear landing near the exit gateway");
            }
            return new AxisTrips.Arrive(e -> new DimensionTransition((ServerLevel) e.level(), landing, exitMovement(e),
                    e.getYRot(), e.getXRot(), DimensionTransition.PLACE_PORTAL_TICKET));
        }
    }

    /** A step that waits for cubes its run found missing, then runs again. */
    private record Retry(AxisTrips.Step step, long[] extra) implements AxisTrips.Step {
        @Override public long[] cubes() { return AxisTrips.union(step.cubes(), extra); }

        @Override public AxisTrips.Outcome run(ServerLevel axis, ServerCubeWorld cubes, Entity entity) {
            return step.run(axis, cubes, entity);
        }
    }

    private static Vec3 exitMovement(Entity entity) {
        return entity instanceof ThrownEnderpearl ? new Vec3(0.0, -1.0, 0.0) : entity.getDeltaMovement();
    }

    private static Vec3 direction(BlockPos entry) {
        return new Vec3(entry.getX(), 0.0, entry.getZ()).normalize();
    }

    private static void column(LongLinkedOpenHashSet keys, Vec3 at) {
        int cx = Mth.floor(at.x / 16.0), cz = Mth.floor(at.z / 16.0);
        for (int cy = AxisBands.END_MIN_CUBE_Y; cy <= AxisBands.END_MAX_CUBE_Y; cy++) keys.add(CubeKey.pack(cx, cy, cz));
    }

    /** End-band cube columns covering {@code radius} blocks round a block. */
    private static long[] around(BlockPos pos, int radius) {
        return AxisTrips.box((pos.getX() - radius) >> 4, (pos.getX() + radius) >> 4, AxisBands.END_MIN_CUBE_Y, AxisBands.END_MAX_CUBE_Y,
                (pos.getZ() - radius) >> 4, (pos.getZ() + radius) >> 4);
    }

    /** Highest block a landing may stand on: feet at 895 at most (S7). */
    public static final int LANDING_TOP = AxisBands.END_MAX_Y - 1;
    /** Highest block a new exit gateway may be raised from: the gateway sits 10 above, its bedrock 2 above that (S7). */
    public static final int GATEWAY_TOP = AxisBands.END_MAX_Y - 12;

    /**
     * Where vanilla puts a new exit gateway, 10 above the tallest block, kept low enough that the gateway and its
     * bedrock stay in the End band, so its stored exit is accepted when it is used (S7).
     */
    public static BlockPos newExit(BlockPos tallest) {
        return new BlockPos(tallest.getX(), Math.min(tallest.getY() + 10, AxisBands.END_MAX_Y - 2), tallest.getZ());
    }

    private static void probed(int minY, int maxY) {
        PROBES.incrementAndGet();
        PROBE_MIN_Y.accumulateAndGet(minY, Math::min);
        PROBE_MAX_Y.accumulateAndGet(maxY, Math::max);
    }

    /** Reads one block for a probe, recording its height (the tests check every read stays in the End band). */
    private static BlockState read(ServerCubeWorld cubes, BlockPos pos) {
        PROBE_MIN_Y.accumulateAndGet(pos.getY(), Math::min);
        PROBE_MAX_Y.accumulateAndGet(pos.getY(), Math::max);
        return cubes.getBlockState(pos);
    }

    /** Above the End band is above the End's build height: open, as vanilla reads air there, and never read (S7). */
    private static boolean fullBlock(ServerLevel axis, ServerCubeWorld cubes, BlockPos pos) {
        return pos.getY() <= AxisBands.END_MAX_Y && read(cubes, pos).isCollisionShapeFullBlock(axis, pos);
    }

    /**
     * {@code isChunkEmpty}: no block in the End band of the column holding {@code at}. Null when a cube of it isn't
     * loaded (its key added to {@code missing}).
     */
    @Nullable
    private static Boolean columnEmpty(ServerCubeWorld cubes, Vec3 at, LongLinkedOpenHashSet missing) {
        int cx = Mth.floor(at.x / 16.0), cz = Mth.floor(at.z / 16.0);
        probed(AxisBands.END_MIN_Y, AxisBands.END_MAX_Y);
        boolean empty = true;
        for (int cy = AxisBands.END_MIN_CUBE_Y; cy <= AxisBands.END_MAX_CUBE_Y; cy++) {
            Cube cube = cubes.cube(CubeKey.pack(cx, cy, cz));
            if (cube == null) {
                UNLOADED_PROBES.incrementAndGet();
                missing.add(CubeKey.pack(cx, cy, cz));
                return null;
            }
            if (!cube.isEmpty()) empty = false;
        }
        return empty;
    }

    /**
     * {@code findValidSpawnInChunk} on an End cube column: end stone with two open blocks over it, from native 30 up to
     * the top of the highest cube holding blocks, nearest the End origin {@code (0, 640, 0)}; first found wins a tie.
     */
    @Nullable
    public static BlockPos validSpawn(ServerLevel axis, ServerCubeWorld cubes, int cx, int cz) {
        int highest = Integer.MIN_VALUE;
        for (int cy = AxisBands.END_MAX_CUBE_Y; cy >= AxisBands.END_MIN_CUBE_Y; cy--) {
            Cube cube = cubes.cube(CubeKey.pack(cx, cy, cz));
            if (cube == null) {
                UNLOADED_PROBES.incrementAndGet();
                return null;
            }
            if (!cube.isEmpty()) {
                highest = cy;
                break;
            }
        }
        if (highest == Integer.MIN_VALUE) return null;
        int topNative = (highest << 4) + 15 - AxisBands.END_OFFSET;
        int lowY = Math.min(30, topNative), highY = Math.max(30, topNative);
        PROBES.incrementAndGet();
        int minX = cx << 4, minZ = cz << 4;
        BlockPos best = null;
        double bestDistance = 0.0;
        BlockPos.MutableBlockPos up1 = new BlockPos.MutableBlockPos(), up2 = new BlockPos.MutableBlockPos();
        // BlockPos.betweenClosed order: X fastest, then Y, then Z.
        for (int z = minZ; z <= minZ + 15; z++) {
            for (int nativeY = lowY; nativeY <= highY; nativeY++) {
                int y = nativeY + AxisBands.END_OFFSET;
                for (int x = minX; x <= minX + 15; x++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!read(cubes, pos).is(Blocks.END_STONE)) continue;
                    up1.set(x, y + 1, z);
                    up2.set(x, y + 2, z);
                    if (fullBlock(axis, cubes, up1) || fullBlock(axis, cubes, up2)) continue;
                    double distance = new BlockPos(x, nativeY, z).distToCenterSqr(0.0, 0.0, 0.0);
                    if (best == null || distance < bestDistance) {
                        best = pos;
                        bestDistance = distance;
                    }
                }
            }
        }
        return best;
    }

    /**
     * {@code findTallestBlock} in the End band: for each column within {@code radius} (the centre only with
     * {@code allowBedrock}), the highest full block from 895 down, above the best so far and above 640. Empty cubes are
     * skipped whole. A column whose highest block is above {@code maxTop} has no room left in the band for what goes on
     * it (S7) and is passed over. Null when a cube it needs isn't loaded.
     */
    @Nullable
    public static BlockPos tallest(ServerLevel axis, ServerCubeWorld cubes, BlockPos pos, int radius, boolean allowBedrock, int maxTop) {
        BlockPos best = null;
        PROBES.incrementAndGet();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int i = -radius; i <= radius; i++) {
            for (int j = -radius; j <= radius; j++) {
                if (i == 0 && j == 0 && !allowBedrock) continue;
                int x = pos.getX() + i, z = pos.getZ() + j;
                int floor = best == null ? AxisBands.END_MIN_Y : best.getY();
                for (int k = AxisBands.END_MAX_Y; k > floor; ) {
                    Cube cube = cubes.cube(CubeKey.pack(x >> 4, k >> 4, z >> 4));
                    if (cube == null) {
                        UNLOADED_PROBES.incrementAndGet();
                        return null;
                    }
                    int cubeBottom = k & ~15;
                    if (cube.isEmpty()) {
                        k = cubeBottom - 1;
                        continue;
                    }
                    boolean found = false;
                    for (; k >= cubeBottom && k > floor; k--) {
                        probe.set(x, k, z);
                        BlockState state = read(cubes, probe);
                        if (state.isCollisionShapeFullBlock(axis, probe) && (allowBedrock || !state.is(Blocks.BEDROCK))) {
                            if (k <= maxTop) best = probe.immutable();
                            found = true;
                            break;
                        }
                    }
                    if (found) break;
                }
            }
        }
        return best == null ? pos : best;
    }
}
