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
        return AxisTrips.destination(axis, entity, AxisTrips.Kind.GATEWAY, pos, true, AxisGateways::first);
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
            BlockPos tallest = tallest(axis, cubes, spawn, 16, true);
            if (tallest == null) return new AxisTrips.Next(new Retry(this, around(spawn, 16)));
            return new AxisTrips.Next(new Open(entry, tallest.above(10)));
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
                BlockPos tallest = tallest(axis, cubes, exit.offset(0, 2, 0), 5, false);
                if (tallest == null) return new AxisTrips.Next(new Retry(this, around(exit, 5)));
                target = tallest.above();
            }
            Vec3 landing = target.getBottomCenter();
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

    private static void probed(int minY, int maxY) {
        PROBES.incrementAndGet();
        PROBE_MIN_Y.accumulateAndGet(minY, Math::min);
        PROBE_MAX_Y.accumulateAndGet(maxY, Math::max);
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
    private static BlockPos validSpawn(ServerLevel axis, ServerCubeWorld cubes, int cx, int cz) {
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
        probed(lowY + AxisBands.END_OFFSET, highY + AxisBands.END_OFFSET);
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
                    if (!cubes.getBlockState(pos).is(Blocks.END_STONE)) continue;
                    up1.set(x, y + 1, z);
                    up2.set(x, y + 2, z);
                    if (cubes.getBlockState(up1).isCollisionShapeFullBlock(axis, up1)
                            || cubes.getBlockState(up2).isCollisionShapeFullBlock(axis, up2)) continue;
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
     * skipped whole. Null when a cube it needs isn't loaded.
     */
    @Nullable
    private static BlockPos tallest(ServerLevel axis, ServerCubeWorld cubes, BlockPos pos, int radius, boolean allowBedrock) {
        BlockPos best = null;
        probed(AxisBands.END_MIN_Y + 1, AxisBands.END_MAX_Y);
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
                        BlockState state = cubes.getBlockState(probe);
                        if (state.isCollisionShapeFullBlock(axis, probe) && (allowBedrock || !state.is(Blocks.BEDROCK))) {
                            best = probe.immutable();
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
