package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Explicit respawn resolver for Axis Mundi worlds (shared contract for PR 1 and PR 3 End exit).
 *
 * <p>Resolves bed -> respawn anchor -> {@code axismundi:world} Overworld spawn without ever
 * touching the hidden source levels ({@code minecraft:overworld}, {@code minecraft:the_nether},
 * {@code minecraft:the_end}) or depending on {@code Cubic.home()}.
 *
 * <p>N2 + X3: Synchronous world-spawn search is strictly bounded by both cube count
 * ({@value #MAX_SYNC_CUBES}) and elapsed time ({@value #SYNC_BUDGET_MS} ms). If the bounded sync
 * search is exhausted, the resolver NEVER returns an unchecked potentially obstructed coordinate;
 * instead it holds the player safely and expands asynchronously via Chunks3 {@link CubeLease}s
 * until a verified position (loaded solid support + loaded open feet + loaded open head) is ready.
 */
public final class AxisRespawn {
    private static final int NEARBY_SEARCH_RADIUS = 16;
    private static final int MAX_SYNC_CUBES = 4;
    private static final long SYNC_BUDGET_MS = 150L;
    private static final long SYNC_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(SYNC_BUDGET_MS);
    private static final int MAX_ASYNC_RING = 3; // cube rings 1..3 (up to 48..63 blocks horizontally)

    private static final Map<MinecraftServer, Map<UUID, PendingSafeRespawn>> PENDING =
            Collections.synchronizedMap(new IdentityHashMap<>());

    private AxisRespawn() {}

    public static DimensionTransition resolve(
            ServerPlayer player, boolean keepInventory, DimensionTransition.PostDimensionTransition postTransition) {
        MinecraftServer server = player.getServer();
        ServerLevel axis = AxisWorlds.world(server);
        if (axis == null) {
            return new DimensionTransition(server.overworld(), player, postTransition);
        }

        BlockPos respawnPos = player.getRespawnPosition();
        float angle = player.getRespawnAngle();
        boolean forced = player.isRespawnForced();
        ServerLevel respawnLevel = server.getLevel(player.getRespawnDimension());

        if (respawnLevel != null && respawnPos != null) {
            // S6: Never probe blocks in a hidden source dimension (which would promote source chunks to FULL
            // or transition the player into a hidden level). Fall back directly to Axis Overworld spawn.
            if (AxisWorlds.isHiddenSourceLevel(respawnLevel)) {
                return worldSpawnTransition(player, axis, true, postTransition);
            }
            if (AxisWorlds.isAxisWorld(respawnLevel)) {
                AxisReadiness.ensureLoadedSync(respawnLevel, respawnPos, 1);
            }
            Optional<Vec3> found = findRespawnBlock(respawnLevel, respawnPos, angle, forced, keepInventory);
            if (found.isPresent()) {
                cancelPending(server, player.getUUID());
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
        return (float) net.minecraft.util.Mth.wrapDegrees(net.minecraft.util.Mth.atan2(delta.z, delta.x) * (180.0 / Math.PI) - 90.0);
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
            if (player != null) {
                cancelPending(axis.getServer(), player.getUUID());
            }
            return new DimensionTransition(axis, landing, Vec3.ZERO, yaw, 0.0F, missingRespawnBlock, postTransition);
        }

        // N2 + X3: Bounded synchronous search exhausted — never place the player on an unchecked
        // obstructed coordinate. Place at open sky holding Y and resolve asynchronously via CubeLease.
        Vec3 holdPos = new Vec3(sx + 0.5, AxisBands.UPPER_TRANSITION_MIN_Y + 2.0, sz + 0.5);
        DimensionTransition.PostDimensionTransition wrapped = postTransition;
        if (player != null) {
            registerPending(axis, player.getUUID(), sx, sz, yaw, holdPos);
            wrapped = postTransition.then(entity -> {
                if (entity instanceof ServerPlayer sp) {
                    attachPendingIfPresent(sp);
                }
            });
        }
        return new DimensionTransition(axis, holdPos, Vec3.ZERO, yaw, 0.0F, missingRespawnBlock, wrapped);
    }

    /**
     * Bounded synchronous Overworld spawn search (N2 + X3).
     *
     * <p>Loads at most {@value #MAX_SYNC_CUBES} cubes within {@value #SYNC_BUDGET_MS} ms elapsed
     * wall-clock time. Always requires verified loaded solid support, loaded open feet, and loaded
     * open head (never {@code VOID_AIR}). Returns {@code null} when exhausted so callers hand off
     * to async {@link CubeLease} holding rather than stalling ticks or returning an obstructed spot.
     */
    @Nullable
    public static Vec3 resolveSafeOverworldSpawn(ServerLevel axis, int x, int z) {
        if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) {
            return new Vec3(x + 0.5, 65.0, z + 0.5);
        }
        int estY = estimateSurfaceY(cubes, x, z);
        int clampedEstY = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1, estY));
        int estCy = clampedEstY >> 4;
        int loadedMinY = Math.max(AxisBands.OVERWORLD_MIN_Y + 1, ((estCy - 1) << 4) + 1);
        int loadedMaxY = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, (((estCy + 2) << 4) - 2));
        int scanStart = Math.max(loadedMinY, clampedEstY - 8);

        long deadlineNanos = System.nanoTime() + SYNC_BUDGET_NANOS;
        int[] syncLoads = new int[1];

        // 1. Check already-loaded center column and nearby loaded box (zero sync loads, deadline-bounded).
        Vec3 fast = searchLoadedSurfaceBox(cubes, x, z, scanStart, loadedMinY, loadedMaxY, deadlineNanos);
        if (fast != null) {
            return fast;
        }
        if (System.nanoTime() >= deadlineNanos) {
            return null;
        }

        // 2. If the center stack isn't loaded yet, load up to 3 vertical cubes (strictly within budget).
        int baseCx = x >> 4;
        int baseCz = z >> 4;
        int loadsBefore = syncLoads[0];
        for (int dy = 0; dy <= 1; dy++) {
            if (!loadCubeWithinBudget(axis, cubes, baseCx, estCy + dy, baseCz, syncLoads, deadlineNanos)) {
                return null;
            }
        }
        if (!loadCubeWithinBudget(axis, cubes, baseCx, estCy - 1, baseCz, syncLoads, deadlineNanos)) {
            return null;
        }

        if (syncLoads[0] > loadsBefore) {
            Vec3 afterCenterLoad = searchLoadedSurfaceBox(cubes, x, z, scanStart, loadedMinY, loadedMaxY, deadlineNanos);
            if (afterCenterLoad != null) {
                return afterCenterLoad;
            }
        }

        // 3. Center & loaded nearby box obstructed: step upward at (x, z) through Overworld ceiling + Y=320
        //    STRICTLY within the cube-count and elapsed-time budget.
        int ceilingCubeY = AxisBands.OVERWORLD_MAX_CUBE_Y + 1;
        for (int cy = estCy + 2; cy <= ceilingCubeY; cy++) {
            if (!loadCubeWithinBudget(axis, cubes, baseCx, cy, baseCz, syncLoads, deadlineNanos)) {
                return null;
            }
            int minY = Math.max(AxisBands.OVERWORLD_MIN_Y + 1, (cy << 4) - 1);
            int maxY = Math.min(AxisBands.UPPER_TRANSITION_MAX_Y - 2, ((cy + 1) << 4) - 2);
            Vec3 above = findSafeLoadedInColumn(cubes, x, z, minY, maxY);
            if (above != null) {
                return above;
            }
        }

        // Exhausted bounded synchronous search: return null (NEVER an unchecked coordinate).
        return null;
    }

    private static boolean loadCubeWithinBudget(
            ServerLevel axis, ServerCubeWorld cubes, int cx, int cy, int cz, int[] syncLoads, long deadlineNanos) {
        if (cubes.cubeAtBlock(cx << 4, cy << 4, cz << 4) != null) {
            return true;
        }
        if (syncLoads[0] >= MAX_SYNC_CUBES || System.nanoTime() >= deadlineNanos) {
            return false;
        }
        // X3: Never synchronously wait on a cold uncached source column (which can take >500ms);
        // hand off immediately to async CubeLease holding instead of stalling server ticks.
        AxisBands.Band band = AxisBands.ofCubeY(cy);
        if (band.isSourceLayer()) {
            SourceLayerExtractor extractor = AxisWorlds.extractor(axis.getServer());
            if (extractor != null && extractor.getCachedSnapshot(band, cx, cz) == null) {
                return false;
            }
        }
        cubes.loadNow(cx, cy, cz);
        syncLoads[0]++;
        return true;
    }

    @Nullable
    private static Vec3 searchLoadedSurfaceBox(
            ServerCubeWorld cubes, int x, int z, int scanStart, int loadedMinY, int loadedMaxY, long deadlineNanos) {
        Vec3 center = findSafeLoadedInColumn(cubes, x, z, scanStart, loadedMaxY);
        if (center != null) return center;
        if (scanStart > loadedMinY) {
            center = findSafeLoadedInColumn(cubes, x, z, loadedMinY, scanStart - 1);
            if (center != null) return center;
        }
        for (int r = 1; r <= NEARBY_SEARCH_RADIUS; r++) {
            if (System.nanoTime() >= deadlineNanos) {
                return null;
            }
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    Vec3 nearby = findSafeLoadedInColumn(cubes, x + dx, z + dz, scanStart, loadedMaxY);
                    if (nearby == null && scanStart > loadedMinY) {
                        nearby = findSafeLoadedInColumn(cubes, x + dx, z + dz, loadedMinY, scanStart - 1);
                    }
                    if (nearby != null) {
                        return nearby;
                    }
                }
            }
        }
        return null;
    }

    private static int estimateSurfaceY(ServerCubeWorld cubes, int x, int z) {
        if (cubes.generator() instanceof AxisGenerator gen) {
            return Math.max(gen.surfaceY(x, z), gen.waterY(x, z));
        }
        return Math.max(cubes.generator().surfaceY(x, z), cubes.generator().waterY(x, z));
    }

    /** Attaches safe holding flags to a newly respawned player if a deferred respawn is pending. */
    public static void attachPendingIfPresent(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        Map<UUID, PendingSafeRespawn> map = PENDING.get(server);
        if (map == null) return;
        PendingSafeRespawn pending = map.get(player.getUUID());
        if (pending != null) {
            pending.attach(player);
        }
    }

    /** Advances all pending async safe-respawn searches on the server thread without blocking ticks. */
    static void tickPending(MinecraftServer server) {
        Map<UUID, PendingSafeRespawn> map = PENDING.get(server);
        if (map == null || map.isEmpty()) return;
        Iterator<Map.Entry<UUID, PendingSafeRespawn>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, PendingSafeRespawn> entry = it.next();
            PendingSafeRespawn pending = entry.getValue();
            if (pending.tick(server)) {
                pending.closeLease();
                it.remove();
            }
        }
    }

    static boolean hasPendingRespawn(MinecraftServer server, UUID playerId) {
        Map<UUID, PendingSafeRespawn> map = PENDING.get(server);
        return map != null && map.containsKey(playerId);
    }

    static void clear(MinecraftServer server) {
        Map<UUID, PendingSafeRespawn> map = PENDING.remove(server);
        if (map != null) {
            for (PendingSafeRespawn pending : map.values()) {
                pending.closeLease();
            }
            map.clear();
        }
    }

    private static void cancelPending(MinecraftServer server, UUID playerId) {
        Map<UUID, PendingSafeRespawn> map = PENDING.get(server);
        if (map != null) {
            PendingSafeRespawn prev = map.remove(playerId);
            if (prev != null) {
                prev.closeLease();
            }
        }
    }

    private static void registerPending(
            ServerLevel axis, UUID playerId, int spawnX, int spawnZ, float yaw, Vec3 holdPos) {
        MinecraftServer server = axis.getServer();
        Map<UUID, PendingSafeRespawn> map =
                PENDING.computeIfAbsent(server, s -> new ConcurrentHashMap<>());
        PendingSafeRespawn next = new PendingSafeRespawn(axis, playerId, spawnX, spawnZ, yaw, holdPos);
        PendingSafeRespawn prev = map.put(playerId, next);
        if (prev != null) {
            prev.closeLease();
        }
        next.startNextLease();
    }

    /**
     * Async, non-blocking safe-respawn state machine backed by Chunks3 {@link CubeLease}s (N2 + X3).
     * Holds the player safely while worker threads load candidate cubes; only lands the player once
     * verified loaded solid support, open feet, and open head are found.
     */
    private static final class PendingSafeRespawn {
        private final ServerLevel axis;
        private final UUID playerId;
        private final int spawnX;
        private final int spawnZ;
        private final float yaw;
        private final Vec3 holdPos;
        private final int estCy;
        private boolean attached;
        private boolean prevNoGravity;
        private boolean prevInvulnerable;
        // Stages:
        //   0 = spawn column up through Y=320
        //   1 = nearest 4 cardinal neighbor columns around surface (r=16..31)
        //   2 = full ring 1 (3x3 cube columns around surface)
        //   3 = full ring 2 (5x5 cube columns around surface)
        //   4+ = upper transition sky column at spawn
        private int stage = 0;
        @Nullable private CompletableFuture<?> sourceWarm;
        @Nullable private CubeLease lease;
        private int leaseMinCx, leaseMaxCx, leaseMinCy, leaseMaxCy, leaseMinCz, leaseMaxCz;

        PendingSafeRespawn(ServerLevel axis, UUID playerId, int spawnX, int spawnZ, float yaw, Vec3 holdPos) {
            this.axis = axis;
            this.playerId = playerId;
            this.spawnX = spawnX;
            this.spawnZ = spawnZ;
            this.yaw = yaw;
            this.holdPos = holdPos;
            int estY = (CubicLevel.of(axis) instanceof ServerCubeWorld cubes)
                    ? estimateSurfaceY(cubes, spawnX, spawnZ)
                    : 64;
            int clamped = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1, estY));
            this.estCy = clamped >> 4;
        }

        void attach(ServerPlayer player) {
            if (!attached) {
                prevNoGravity = player.isNoGravity();
                prevInvulnerable = player.isInvulnerable();
                attached = true;
            }
            holdSafely(player);
        }

        private void holdSafely(ServerPlayer player) {
            player.setNoGravity(true);
            player.setInvulnerable(true);
            player.setDeltaMovement(Vec3.ZERO);
            player.fallDistance = 0.0F;
            if (player.distanceToSqr(holdPos) > 1.0) {
                if (player.connection != null && player.connection.player == player) {
                    player.teleportTo(axis, holdPos.x, holdPos.y, holdPos.z, yaw, 0.0F);
                } else {
                    player.absMoveTo(holdPos.x, holdPos.y, holdPos.z, yaw, 0.0F);
                }
            }
        }

        private void restoreFlags(ServerPlayer player) {
            if (attached) {
                player.setNoGravity(prevNoGravity);
                player.setInvulnerable(prevInvulnerable);
                player.fallDistance = 0.0F;
            }
        }

        void startNextLease() {
            closeLease();
            sourceWarm = null;
            if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) return;
            int baseCx = spawnX >> 4;
            int baseCz = spawnZ >> 4;
            if (stage == 0) {
                leaseMinCx = baseCx;
                leaseMaxCx = baseCx;
                leaseMinCy = Math.max(AxisBands.OVERWORLD_MIN_CUBE_Y, estCy - 1);
                leaseMaxCy = AxisBands.OVERWORLD_MAX_CUBE_Y + 1;
                leaseMinCz = baseCz;
                leaseMaxCz = baseCz;
            } else if (stage == 1) {
                // Single adjacent East column (baseCx + 1, baseCz): fast 1-column non-blocking escape!
                leaseMinCx = baseCx + 1;
                leaseMaxCx = baseCx + 1;
                leaseMinCy = Math.max(AxisBands.OVERWORLD_MIN_CUBE_Y, estCy - 1);
                leaseMaxCy = Math.min(AxisBands.OVERWORLD_MAX_CUBE_Y, estCy + 1);
                leaseMinCz = baseCz;
                leaseMaxCz = baseCz;
            } else if (stage == 2) {
                // Opposite West column (baseCx - 1, baseCz) + North/South ring 1.
                leaseMinCx = baseCx - 1;
                leaseMaxCx = baseCx + 1;
                leaseMinCy = Math.max(AxisBands.OVERWORLD_MIN_CUBE_Y, estCy - 1);
                leaseMaxCy = Math.min(AxisBands.OVERWORLD_MAX_CUBE_Y, estCy + 1);
                leaseMinCz = baseCz - 1;
                leaseMaxCz = baseCz + 1;
            } else if (stage <= MAX_ASYNC_RING + 1) {
                int r = stage - 1;
                leaseMinCx = baseCx - r;
                leaseMaxCx = baseCx + r;
                leaseMinCy = Math.max(AxisBands.OVERWORLD_MIN_CUBE_Y, estCy - 1);
                leaseMaxCy = Math.min(AxisBands.OVERWORLD_MAX_CUBE_Y, estCy + 1);
                leaseMinCz = baseCz - r;
                leaseMaxCz = baseCz + r;
            } else {
                int upperStep = stage - (MAX_ASYNC_RING + 2);
                int startCy = AxisBands.OVERWORLD_MAX_CUBE_Y + 1 + upperStep * 4;
                int maxUpperCy = (AxisBands.UPPER_TRANSITION_MAX_Y - 1) >> 4;
                if (startCy > maxUpperCy) {
                    leaseMinCx = baseCx - 2;
                    leaseMaxCx = baseCx + 2;
                    leaseMinCy = AxisBands.OVERWORLD_MAX_CUBE_Y;
                    leaseMaxCy = AxisBands.OVERWORLD_MAX_CUBE_Y + 1;
                    leaseMinCz = baseCz - 2;
                    leaseMaxCz = baseCz + 2;
                } else {
                    leaseMinCx = baseCx;
                    leaseMaxCx = baseCx;
                    leaseMinCy = startCy;
                    leaseMaxCy = Math.min(maxUpperCy, startCy + 3);
                    leaseMinCz = baseCz;
                    leaseMaxCz = baseCz;
                }
            }

            // Phase 1 (non-blocking): request Overworld source snapshots asynchronously before acquiring
            // cubes.lease(...) so workers hit warm cache immediately without 100-tick cold-miss retries.
            SourceLayerExtractor extractor = AxisWorlds.extractor(axis.getServer());
            if (extractor != null && leaseMinCy <= AxisBands.OVERWORLD_MAX_CUBE_Y) {
                List<CompletableFuture<?>> pendingCols = new ArrayList<>();
                for (int cz = leaseMinCz; cz <= leaseMaxCz; cz++) {
                    for (int cx = leaseMinCx; cx <= leaseMaxCx; cx++) {
                        if (extractor.getCachedSnapshot(AxisBands.Band.OVERWORLD, cx, cz) == null) {
                            pendingCols.add(extractor.requestSnapshot(AxisBands.Band.OVERWORLD, cx, cz));
                        }
                    }
                }
                if (!pendingCols.isEmpty()) {
                    sourceWarm = CompletableFuture.allOf(pendingCols.toArray(CompletableFuture[]::new));
                    return;
                }
            }
            lease = cubes.lease(leaseMinCx, leaseMinCy, leaseMinCz, leaseMaxCx, leaseMaxCy, leaseMaxCz);
        }

        /** Returns true when finished (landed or player gone). */
        boolean tick(MinecraftServer server) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null || player.isRemoved() || player.level() != axis) {
                return true;
            }
            if (!attached) {
                attach(player);
            } else {
                holdSafely(player);
            }
            if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) {
                restoreFlags(player);
                return true;
            }
            if (sourceWarm != null) {
                if (!sourceWarm.isDone()) {
                    return false;
                }
                sourceWarm = null;
                lease = cubes.lease(leaseMinCx, leaseMinCy, leaseMinCz, leaseMaxCx, leaseMaxCy, leaseMaxCz);
                return false;
            }
            if (lease == null) {
                startNextLease();
                return false;
            }
            if (!lease.ready().isDone()) {
                return false;
            }

            Vec3 verified = scanLeasedBox(cubes);
            if (verified != null) {
                restoreFlags(player);
                if (player.connection != null && player.connection.player == player) {
                    player.teleportTo(axis, verified.x, verified.y, verified.z, yaw, 0.0F);
                } else {
                    player.absMoveTo(verified.x, verified.y, verified.z, yaw, 0.0F);
                }
                AxisWorlds.onCubicArrival(player);
                return true;
            }

            stage++;
            if (stage > MAX_ASYNC_RING + 10) {
                stage = 1;
            }
            startNextLease();
            return false;
        }

        @Nullable
        private Vec3 scanLeasedBox(ServerCubeWorld cubes) {
            int minY = Math.max(AxisBands.OVERWORLD_MIN_Y + 1, (leaseMinCy << 4) + 1);
            int maxY = Math.min(AxisBands.UPPER_TRANSITION_MAX_Y - 2, ((leaseMaxCy + 1) << 4) - 2);
            if (leaseMinCx == leaseMaxCx && leaseMinCz == leaseMaxCz) {
                int bx0 = leaseMinCx << 4;
                int bz0 = leaseMinCz << 4;
                if (spawnX >= bx0 && spawnX < bx0 + 16 && spawnZ >= bz0 && spawnZ < bz0 + 16) {
                    Vec3 center = findSafeLoadedInColumn(cubes, spawnX, spawnZ, minY, maxY);
                    if (center != null) return center;
                }
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        Vec3 found = findSafeLoadedInColumn(cubes, bx0 + lx, bz0 + lz, minY, maxY);
                        if (found != null) return found;
                    }
                }
                return null;
            }
            int minBlockX = leaseMinCx << 4;
            int maxBlockX = (leaseMaxCx << 4) + 15;
            int minBlockZ = leaseMinCz << 4;
            int maxBlockZ = (leaseMaxCz << 4) + 15;
            int maxRadius = Math.max(
                    Math.max(Math.abs(spawnX - minBlockX), Math.abs(maxBlockX - spawnX)),
                    Math.max(Math.abs(spawnZ - minBlockZ), Math.abs(maxBlockZ - spawnZ)));
            for (int r = 0; r <= maxRadius; r++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dx = -r; dx <= r; dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        int bx = spawnX + dx;
                        int bz = spawnZ + dz;
                        if (bx < minBlockX || bx > maxBlockX || bz < minBlockZ || bz > maxBlockZ) continue;
                        Vec3 found = findSafeLoadedInColumn(cubes, bx, bz, minY, maxY);
                        if (found != null) {
                            return found;
                        }
                    }
                }
            }
            return null;
        }

        void closeLease() {
            if (lease != null) {
                lease.close();
                lease = null;
            }
        }
    }

    @Nullable
    private static Vec3 findSafeLoadedInColumn(ServerCubeWorld cubes, int x, int z, int minY, int maxY) {
        int lx = x & 15;
        int lz = z & 15;
        int cachedCy = Integer.MIN_VALUE;
        Cube cachedCube = null;
        for (int y = minY; y <= maxY; y++) {
            int fy = y >> 4;
            if (fy != cachedCy) {
                cachedCy = fy;
                cachedCube = cubes.cubeAtBlock(x, y, z);
            }
            if (cachedCube == null) {
                // Skip the entire unloaded 16-block vertical slice in O(1).
                y = ((fy + 1) << 4) - 1;
                continue;
            }
            Cube belowCube = ((y - 1) >> 4) == fy ? cachedCube : cubes.cubeAtBlock(x, y - 1, z);
            if (belowCube == null) {
                continue;
            }
            Cube headCube = ((y + 1) >> 4) == fy ? cachedCube : cubes.cubeAtBlock(x, y + 1, z);
            if (headCube == null) {
                continue;
            }
            BlockState below = belowCube.section.getBlockState(lx, (y - 1) & 15, lz);
            BlockState feet = cachedCube.section.getBlockState(lx, y & 15, lz);
            BlockState head = headCube.section.getBlockState(lx, (y + 1) & 15, lz);
            if (below.is(Blocks.VOID_AIR) || feet.is(Blocks.VOID_AIR) || head.is(Blocks.VOID_AIR)) {
                continue;
            }
            if (!below.isAir() && !below.canBeReplaced() && isOpen(feet) && isOpen(head)) {
                return new Vec3(x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }

    private static boolean isOpen(BlockState state) {
        return !state.is(Blocks.VOID_AIR) && (state.isAir() || (!state.blocksMotion() && state.getFluidState().isEmpty()));
    }
}
