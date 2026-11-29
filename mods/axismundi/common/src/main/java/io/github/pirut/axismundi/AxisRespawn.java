package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Explicit respawn routing for Axis Mundi worlds (N2, X3, Y2-Y6).
 *
 * <ul>
 *   <li>Respects beds in Overworld/transition bands and respawn anchors in the Nether band.</li>
 *   <li>Bounded synchronous world-spawn scan checks ONLY already-loaded cubes (zero {@code loadNow} calls),
 *       capped by cube checks and elapsed wall-clock time, using real collision shapes and the player's
 *       {@code 0.6 x 1.8} bounding box ({@link CubicEvents#verifySafeStanding}).</li>
 *   <li>When the bounded scan finds no verified spot, hands the respawned player to the exact same holding
 *       position ({@link AxisWorlds#computeHoldingPosition}) and {@link CubicEvents#arriveWhenReady} path
 *       used on first login — zero custom hold state or persistent {@code NoGravity}/{@code Invulnerable} flags.</li>
 * </ul>
 */
public final class AxisRespawn {
    private static final int NEARBY_SEARCH_RADIUS = 16;
    /** Hard cap on loaded cube lookups during synchronous respawn search. */
    private static final int MAX_SYNC_CUBE_CHECKS = 64;
    /** Hard cap on elapsed wall-clock time for synchronous respawn search (well under 250ms). */
    private static final long SYNC_BUDGET_MS = 150L;
    private static final long SYNC_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(SYNC_BUDGET_MS);

    /**
     * Transient single-call handoff from {@code findRespawnPositionAndUseSpawnBlock} to {@code PlayerList.respawn}
     * RETURN so we queue {@link CubicEvents#arriveWhenReady} on the newly created {@link ServerPlayer} without
     * storing any persistent state on the player or server.
     */
    private static final ThreadLocal<int[]> DEFERRED_RESPAWN_XZ = new ThreadLocal<>();

    private AxisRespawn() {}

    /** Clears any stale thread-local marker at {@code PlayerList.respawn} HEAD. */
    public static void beginRespawn() {
        DEFERRED_RESPAWN_XZ.remove();
    }

    /**
     * Invoked at {@code PlayerList.respawn} RETURN: if this respawn took the holding path, hands the
     * newly created player to {@link CubicEvents#arriveWhenReady} — the exact same path as first login.
     */
    public static void finishDeferredRespawn(@Nullable ServerPlayer respawned) {
        int[] xz = DEFERRED_RESPAWN_XZ.get();
        DEFERRED_RESPAWN_XZ.remove();
        if (xz == null || respawned == null || respawned.isRemoved()) {
            return;
        }
        if (AxisWorlds.isAxisWorld(respawned.level())) {
            CubicEvents.arriveWhenReady(respawned.createCommandSourceStack(), respawned, xz[0], xz[1], null);
        }
    }

    /**
     * Resolves a player's respawn transition explicitly in an Axis Mundi world without consulting
     * {@code server.overworld()} or {@code Cubic.home()}.
     */
    public static DimensionTransition resolve(
            ServerPlayer player,
            boolean keepInventory,
            DimensionTransition.PostDimensionTransition postTransition) {
        MinecraftServer server = player.server;
        ServerLevel axis = AxisWorlds.world(server);
        if (axis == null) {
            return new DimensionTransition(server.overworld(), Vec3.atBottomCenterOf(server.overworld().getSharedSpawnPos()),
                    Vec3.ZERO, 0.0F, 0.0F, false, postTransition);
        }

        BlockPos respawnPos = player.getRespawnPosition();
        float angle = player.getRespawnAngle();
        boolean forced = player.isRespawnForced();
        ResourceKey<Level> respawnDim = player.getRespawnDimension();

        if (respawnPos != null) {
            ServerLevel respawnLevel = server.getLevel(respawnDim);
            if (respawnLevel == null || AxisWorlds.isHiddenSourceLevel(respawnLevel)) {
                return worldSpawnTransition(player, axis, true, postTransition);
            }
            if (AxisWorlds.isAxisWorld(respawnLevel)) {
                AxisReadiness.ensureLoadedSync(respawnLevel, respawnPos, 1);
            }
            Optional<Vec3> found = findRespawnBlock(respawnLevel, respawnPos, angle, forced, keepInventory);
            if (found.isPresent()) {
                DEFERRED_RESPAWN_XZ.remove();
                Vec3 pos = found.get();
                float yaw = faceToward(pos, respawnPos, angle);
                return new DimensionTransition(respawnLevel, pos, Vec3.ZERO, yaw, 0.0F, false, postTransition);
            }
            return worldSpawnTransition(player, axis, true, postTransition);
        }

        return worldSpawnTransition(player, axis, false, postTransition);
    }

    private static Optional<Vec3> findRespawnBlock(
            ServerLevel level, BlockPos pos, float angle, boolean forced, boolean keepInventory) {
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();
        boolean inAxis = AxisWorlds.isAxisWorld(level);

        if (block instanceof RespawnAnchorBlock
                && (forced || state.getValue(RespawnAnchorBlock.CHARGE) > 0)
                && (inAxis ? AxisBands.respawnAnchorsWork(pos.getY()) : RespawnAnchorBlock.canSetSpawn(level))) {
            Optional<Vec3> stand = RespawnAnchorBlock.findStandUpPosition(EntityType.PLAYER, level, pos);
            if (!forced && !keepInventory && stand.isPresent()) {
                level.setBlock(pos, state.setValue(RespawnAnchorBlock.CHARGE, state.getValue(RespawnAnchorBlock.CHARGE) - 1), 3);
            }
            return stand;
        }

        if (block instanceof BedBlock
                && (inAxis ? AxisBands.bedsWork(pos.getY()) : BedBlock.canSetSpawn(level))) {
            return BedBlock.findStandUpPosition(EntityType.PLAYER, level, pos, state.getValue(BedBlock.FACING), angle);
        }

        if (!forced) {
            return Optional.empty();
        }

        boolean footClear = block.isPossibleToRespawnInThis(state);
        BlockState above = level.getBlockState(pos.above());
        boolean headClear = above.getBlock().isPossibleToRespawnInThis(above);
        if (footClear && headClear) {
            return Optional.of(new Vec3(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5));
        }
        return Optional.empty();
    }

    private static float faceToward(Vec3 pos, BlockPos target, float fallback) {
        Vec3 delta = Vec3.atBottomCenterOf(target).subtract(pos).normalize();
        if (delta.horizontalDistanceSqr() < 1.0E-6) return fallback;
        return (float) Mth.wrapDegrees(Mth.atan2(delta.z, delta.x) * (180.0 / Math.PI) - 90.0);
    }

    public static DimensionTransition worldSpawnTransition(
            ServerLevel axis, boolean missingRespawnBlock, DimensionTransition.PostDimensionTransition postTransition) {
        return worldSpawnTransition(null, axis, missingRespawnBlock, postTransition);
    }

    public static DimensionTransition worldSpawnTransition(
            @Nullable ServerPlayer player,
            ServerLevel axis,
            boolean missingRespawnBlock,
            DimensionTransition.PostDimensionTransition postTransition) {
        BlockPos spawn = axis.getSharedSpawnPos();
        int sx = spawn.getX();
        int sz = spawn.getZ();
        float yaw = axis.getSharedSpawnAngle();

        Vec3 landing = resolveSafeOverworldSpawn(axis, sx, sz);
        if (landing != null) {
            DEFERRED_RESPAWN_XZ.remove();
            return new DimensionTransition(axis, landing, Vec3.ZERO, yaw, 0.0F, missingRespawnBlock, postTransition);
        }

        // N2 + X3 + Y2-Y5: Bounded loaded-only scan found no verified spot. Reuse the exact same
        // holding position + CubicEvents.arriveWhenReady path as first login (zero player flags).
        Vec3 holdPos = AxisWorlds.computeHoldingPosition(axis.getServer(), axis);
        DEFERRED_RESPAWN_XZ.set(new int[]{sx, sz});
        DimensionTransition.PostDimensionTransition wrapped = postTransition.then(entity -> {
            if (entity instanceof ServerPlayer sp && AxisWorlds.isAxisWorld(sp.level())) {
                DEFERRED_RESPAWN_XZ.remove();
                CubicEvents.arriveWhenReady(sp.createCommandSourceStack(), sp, sx, sz, null);
            }
        });
        return new DimensionTransition(axis, holdPos, Vec3.ZERO, yaw, 0.0F, missingRespawnBlock, wrapped);
    }

    /**
     * Bounded synchronous Overworld spawn search over ALREADY-LOADED cubes ONLY (zero {@code loadNow} calls).
     *
     * <p>Verifies every candidate against real collision shapes and the player's {@code 0.6 x 1.8} bounding box
     * via {@link CubicEvents#verifySafeStanding}. Capped by both cube-lookup count ({@value #MAX_SYNC_CUBE_CHECKS})
     * and elapsed wall-clock time ({@value #SYNC_BUDGET_MS} ms). Returns {@code null} when no verified spot is
     * found in already-loaded cubes so callers hand off to {@link CubicEvents#arriveWhenReady}.
     */
    @Nullable
    public static Vec3 resolveSafeOverworldSpawn(ServerLevel axis, int x, int z) {
        if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) {
            return new Vec3(x + 0.5, 65.0, z + 0.5);
        }
        int estY = estimateSurfaceY(cubes, x, z);
        int clampedEstY = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1, estY));
        int estCy = clampedEstY >> 4;
        int loadedMinSupportY = Math.max(AxisBands.OVERWORLD_MIN_Y, (estCy - 1) << 4);
        int loadedMaxSupportY = Math.min(AxisBands.OVERWORLD_MAX_Y, ((estCy + 2) << 4) - 1);
        int scanStart = Math.max(loadedMinSupportY, clampedEstY - 8);

        long deadlineNanos = System.nanoTime() + SYNC_BUDGET_NANOS;
        int[] cubeChecks = new int[1];

        // 1. Scan already-loaded center column and nearby loaded box (zero loadNow calls).
        Vec3 fast = searchLoadedSurfaceBox(
                cubes, x, z, scanStart, loadedMinSupportY, loadedMaxSupportY, cubeChecks, deadlineNanos);
        if (fast != null) {
            return fast;
        }
        if (cubeChecks[0] >= MAX_SYNC_CUBE_CHECKS || System.nanoTime() >= deadlineNanos) {
            return null;
        }

        // 2. Scan already-loaded cubes straight up the center column through Overworld ceiling + Y=320.
        int ceilingCubeY = AxisBands.OVERWORLD_MAX_CUBE_Y + 1;
        for (int cy = estCy + 2; cy <= ceilingCubeY; cy++) {
            if (cubeChecks[0] >= MAX_SYNC_CUBE_CHECKS || System.nanoTime() >= deadlineNanos) {
                return null;
            }
            Cube cube = cubes.cubeAtBlock(x, cy << 4, z);
            cubeChecks[0]++;
            if (cube == null) {
                continue;
            }
            int minSupportY = Math.max(AxisBands.OVERWORLD_MIN_Y, (cy << 4) - 1);
            int maxSupportY = Math.min(AxisBands.UPPER_TRANSITION_MAX_Y - 3, ((cy + 1) << 4) - 1);
            Vec3 above = findSafeLoadedInColumn(cubes, x, z, minSupportY, maxSupportY);
            if (above != null) {
                return above;
            }
        }

        return null;
    }

    /** Collision-shape + player-AABB (0.6 x 1.8) verifier delegated directly to {@link CubicEvents#verifySafeStanding}. */
    @Nullable
    public static Vec3 verifySafeLanding(ServerCubeWorld cubes, int x, int supportY, int z) {
        return CubicEvents.verifySafeStanding(cubes, x, supportY, z);
    }

    @Nullable
    private static Vec3 searchLoadedSurfaceBox(
            ServerCubeWorld cubes,
            int x,
            int z,
            int scanStart,
            int loadedMinSupportY,
            int loadedMaxSupportY,
            int[] cubeChecks,
            long deadlineNanos) {
        Vec3 center = findSafeLoadedInColumn(cubes, x, z, scanStart, loadedMaxSupportY);
        if (center != null) return center;
        if (scanStart > loadedMinSupportY) {
            center = findSafeLoadedInColumn(cubes, x, z, loadedMinSupportY, scanStart - 1);
            if (center != null) return center;
        }
        int lastCx = Integer.MIN_VALUE;
        int lastCz = Integer.MIN_VALUE;
        for (int r = 1; r <= NEARBY_SEARCH_RADIUS; r++) {
            if (cubeChecks[0] >= MAX_SYNC_CUBE_CHECKS || System.nanoTime() >= deadlineNanos) {
                return null;
            }
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int bx = x + dx;
                    int bz = z + dz;
                    int cx = bx >> 4;
                    int cz = bz >> 4;
                    if (cx != lastCx || cz != lastCz) {
                        lastCx = cx;
                        lastCz = cz;
                        cubeChecks[0]++;
                        if (cubeChecks[0] > MAX_SYNC_CUBE_CHECKS || System.nanoTime() >= deadlineNanos) {
                            return null;
                        }
                    }
                    Vec3 nearby = findSafeLoadedInColumn(cubes, bx, bz, scanStart, loadedMaxSupportY);
                    if (nearby == null && scanStart > loadedMinSupportY) {
                        nearby = findSafeLoadedInColumn(cubes, bx, bz, loadedMinSupportY, scanStart - 1);
                    }
                    if (nearby != null) {
                        return nearby;
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    private static Vec3 findSafeLoadedInColumn(
            ServerCubeWorld cubes, int x, int z, int minSupportY, int maxSupportY) {
        int lx = x & 15;
        int lz = z & 15;
        int cachedCy = Integer.MIN_VALUE;
        Cube cachedCube = null;
        for (int sy = minSupportY; sy <= maxSupportY; sy++) {
            int cy = sy >> 4;
            if (cy != cachedCy) {
                cachedCy = cy;
                cachedCube = cubes.cubeAtBlock(x, sy, z);
            }
            if (cachedCube == null) {
                sy = ((cy + 1) << 4) - 1;
                continue;
            }
            BlockState supportState = cachedCube.section.getBlockState(lx, sy & 15, lz);
            if (supportState.isAir() || supportState.is(Blocks.VOID_AIR)) {
                continue;
            }
            Vec3 verified = CubicEvents.verifySafeStanding(cubes, x, sy, z);
            if (verified != null) {
                return verified;
            }
        }
        return null;
    }

    private static int estimateSurfaceY(ServerCubeWorld cubes, int x, int z) {
        if (cubes.generator() instanceof AxisGenerator gen) {
            return Math.max(gen.surfaceY(x, z), gen.waterY(x, z));
        }
        return 64;
    }
}
