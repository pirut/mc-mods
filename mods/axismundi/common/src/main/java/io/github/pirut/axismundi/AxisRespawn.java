package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.mixin.CubicEventsAccessor;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Explicit respawn routing for Axis Mundi worlds (N2, X3, Y3, Y6/Z5, F1-F3).
 */
public final class AxisRespawn {
    private static final int NEARBY_SEARCH_RADIUS = 16;
    /** Hard cap on actual cube lookups shared across scan + support/halo verifier (X3/F1). */
    private static final int MAX_SYNC_CUBE_CHECKS = 64;
    /** Hard cap on elapsed wall-clock time for synchronous respawn search (well under 250ms). */
    private static final long SYNC_BUDGET_MS = 150L;
    private static final long SYNC_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(SYNC_BUDGET_MS);

    /** Player bounding box dimensions used for collision-shape landing verification (0.6 x 1.8). */
    public static final double PLAYER_HALF_WIDTH = 0.3;
    public static final double PLAYER_HEIGHT = 1.8;

    /**
     * Transient single-call handoff from {@code findRespawnPositionAndUseSpawnBlock} to {@code PlayerList.respawn} RETURN:
     * {@code {spawnX, spawnZ}}, the respawn column to arrive at.
     */
    private static final ThreadLocal<int[]> DEFERRED_RESPAWN_XZ = new ThreadLocal<>();

    /** Non-null only while {@code CubicEvents.arrive(level, cubes)} is executing on the server thread (F3). */
    private static final ThreadLocal<ServerLevel> IN_CUBIC_ARRIVE_LEVEL = new ThreadLocal<>();

    /** Tracks active Axis respawn handoffs in {@code CubicEvents.ARRIVALS} for Y3/F2 cancellation. */
    private static final Map<ServerPlayer, RespawnHandoff> ACTIVE_HANDOFFS =
            Collections.synchronizedMap(new IdentityHashMap<>());

    @Nullable
    private static volatile Method arrivalPlayerAccessor;
    @Nullable
    private static volatile Method arrivalSourceAccessor;

    private static final class RespawnHandoff {
        final ServerLevel axis;
        /** Exact {@link CommandSourceStack} instance queued by Axis so newer non-Axis arrivals are never pruned (F2). */
        final CommandSourceStack source;
        final double holdX;
        final double holdY;
        final double holdZ;
        final boolean held;
        final boolean markSettledOnExit;
        volatile boolean cancelled;

        RespawnHandoff(
                ServerLevel axis,
                CommandSourceStack source,
                double holdX,
                double holdY,
                double holdZ,
                boolean held,
                boolean markSettledOnExit) {
            this.axis = axis;
            this.source = source;
            this.holdX = holdX;
            this.holdY = holdY;
            this.holdZ = holdZ;
            this.held = held;
            this.markSettledOnExit = markSettledOnExit;
        }
    }

    /**
     * Shared lookup budget for synchronous respawn scanning AND verifier support/halo checks (F1).
     * Caches the most recently accessed cube so repeated block reads inside one 16x16x16 cube do not
     * double-count, while every distinct {@code cubeAtBlock} miss counts toward {@code maxChecks} and
     * respects {@code deadlineNanos}.
     */
    private static final class CubeLookupBudget {
        private static final Object UNLOADED = new Object();

        final ServerCubeWorld cubes;
        final int maxChecks;
        final long deadlineNanos;
        final Long2ObjectOpenHashMap<Object> seen = new Long2ObjectOpenHashMap<>(64);
        int checks;
        boolean exhausted;

        CubeLookupBudget(ServerCubeWorld cubes, int maxChecks, long deadlineNanos) {
            this.cubes = cubes;
            this.maxChecks = maxChecks;
            this.deadlineNanos = deadlineNanos;
        }

        boolean isExhausted() {
            if (exhausted) return true;
            if (checks >= maxChecks || System.nanoTime() >= deadlineNanos) {
                exhausted = true;
                return true;
            }
            return false;
        }

        @Nullable
        Cube cubeAtBlock(int x, int y, int z) {
            long key = CubeKey.pack(x >> 4, y >> 4, z >> 4);
            Object cached = seen.get(key);
            if (cached != null) {
                return cached == UNLOADED ? null : (Cube) cached;
            }
            if (isExhausted()) {
                return null;
            }
            checks++;
            Cube cube = cubes.cubeAtBlock(x, y, z);
            seen.put(key, cube != null ? cube : UNLOADED);
            return cube;
        }
    }

    private AxisRespawn() {}

    /**
     * Loads a player's Axis bed/anchor cubes synchronously before {@code PlayerList.respawn} removes the old
     * player from the world, preventing mid-respawn task-queue pumping while {@code connection.player} is stale.
     */
    public static void prepareRespawnCubesSync(ServerPlayer player) {
        MinecraftServer server = player.server;
        if (!AxisWorlds.isAxis(server)) return;
        BlockPos respawnPos = player.getRespawnPosition();
        if (respawnPos == null) return;
        ServerLevel respawnLevel = server.getLevel(player.getRespawnDimension());
        if (respawnLevel != null && AxisWorlds.isAxisWorld(respawnLevel)) {
            AxisReadiness.ensureLoadedSync(respawnLevel, respawnPos, 1);
        }
    }

    /**
     * Clears any stale thread-local marker and releases any active Axis hold/handoff on {@code oldPlayer}
     * at {@code PlayerList.respawn} HEAD — BEFORE vanilla copies player data/tags to the replacement player.
     */
    public static void beginRespawn(@Nullable ServerPlayer oldPlayer) {
        DEFERRED_RESPAWN_XZ.remove();
        if (oldPlayer != null) {
            cancelHandoff(oldPlayer, true, false);
        }
    }

    /**
     * Invoked at {@code PlayerList.respawn} RETURN: if this respawn took the holding path, hands the
     * newly created player to the unchanged {@link CubicEvents#arriveWhenReady} under unified hold/handoff
     * ownership. Otherwise marks the player settled in {@code axismundi:world}.
     */
    public static void finishDeferredRespawn(@Nullable ServerPlayer respawned) {
        int[] xz = DEFERRED_RESPAWN_XZ.get();
        DEFERRED_RESPAWN_XZ.remove();
        if (respawned == null || respawned.isRemoved()) {
            return;
        }
        if (respawned.level() instanceof ServerLevel axis && AxisWorlds.isAxisWorld(axis)) {
            if (xz != null) {
                queueHandoff(respawned, axis, xz[0], xz[1], true, false);
            } else {
                AxisHold.markSettled(axis, respawned.getUUID());
            }
        }
    }

    /**
     * Unified hold/handoff queueing shared by first joins, mid-wait rejoins, and deferred respawns.
     * Tracks the exact {@link CommandSourceStack} queued onto {@link CubicEvents#arriveWhenReady} so
     * external teleports, portals ({@code changeDimension}), death, disconnect, or replacement cancel
     * this exact arrival and release hold flags cleanly.
     */
    static void queueHandoff(
            ServerPlayer player,
            ServerLevel axis,
            int sx,
            int sz,
            boolean applyHold,
            boolean markSettledOnExit) {
        RespawnHandoff previous = ACTIVE_HANDOFFS.remove(player);
        if (previous != null) {
            previous.cancelled = true;
            removeArrivalEntry(player, previous.source);
        }
        if (applyHold) {
            AxisHold.begin(player);
        } else {
            AxisHold.release(player);
        }
        CommandSourceStack source = player.createCommandSourceStack();
        ACTIVE_HANDOFFS.put(player, new RespawnHandoff(
                axis, source, player.getX(), player.getY(), player.getZ(), applyHold, markSettledOnExit));
        CubicEvents.arriveWhenReady(source, player, sx, sz, null);
    }

    private static void cancelHandoff(ServerPlayer player, boolean releaseHold, boolean markSettled) {
        RespawnHandoff handoff = ACTIVE_HANDOFFS.remove(player);
        if (handoff != null) {
            handoff.cancelled = true;
            removeArrivalEntry(player, handoff.source);
            if (markSettled && handoff.markSettledOnExit) {
                AxisHold.markSettled(handoff.axis, player.getUUID());
            }
        }
        if (releaseHold) {
            AxisHold.release(player);
        }
    }

    private static void removeArrivalEntry(ServerPlayer player, CommandSourceStack expectedSource) {
        List<?> arrivals = CubicEventsAccessor.axismundi$arrivals();
        if (arrivals == null || arrivals.isEmpty()) return;
        for (int i = arrivals.size() - 1; i >= 0; i--) {
            Object entry = arrivals.get(i);
            if (extractArrivalPlayer(entry) == player && extractArrivalSource(entry) == expectedSource) {
                arrivals.remove(i);
            }
        }
    }

    /** Cancels any active Axis handoff and releases hold flags on external teleports (including {@code teleportRelative}, F3). */
    public static void onPlayerTeleported(ServerPlayer player) {
        cancelHandoff(player, true, true);
    }

    /**
     * Hook for {@code ServerPlayer.teleportTo(ServerLevel, double, double, double, float, float)}:
     * exempts ONLY {@code CubicEvents.arrive}'s own landing teleport for this player in {@code level},
     * cancelling the handoff and releasing hold flags on all other teleports (F3).
     */
    public static void onPlayerTeleportToLevel(ServerPlayer player, ServerLevel targetLevel) {
        RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
        if (handoff != null
                && IN_CUBIC_ARRIVE_LEVEL.get() == targetLevel
                && handoff.axis == targetLevel
                && !handoff.cancelled) {
            // Exempt strictly the arrival's own landing teleport on its owning server thread.
            return;
        }
        cancelHandoff(player, true, true);
    }

    /**
     * Captures the active Axis handoff (if any) before {@code ServerPlayer.changeDimension} runs, so
     * {@link #afterChangeDimension} can distinguish a pre-existing handoff (which must be cancelled) from a
     * new handoff queued by {@code transition.postDimensionTransition()} (e.g. End exit portal deferred spawn).
     */
    @Nullable
    public static Object beforeChangeDimension(ServerPlayer player) {
        return ACTIVE_HANDOFFS.get(player);
    }

    /**
     * Hook for {@code ServerPlayer.changeDimension} RETURN (including same-level vertical-only portals):
     * cancels any pre-existing Axis handoff and releases hold flags, without cancelling a brand-new handoff
     * queued by this transition's own {@code postDimensionTransition} (e.g. End exit portal).
     */
    public static void afterChangeDimension(ServerPlayer player, @Nullable Object handoffBefore) {
        RespawnHandoff current = ACTIVE_HANDOFFS.get(player);
        if (current != null && current != handoffBefore) {
            return;
        }
        onPlayerChangedDimension(player);
    }

    /**
     * Hook for {@code showEndCredits} and pre-existing handoffs after {@code ServerPlayer.changeDimension}:
     * cancels any active Axis handoff and releases hold flags immediately.
     */
    public static void onPlayerChangedDimension(ServerPlayer player) {
        RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
        if (handoff != null
                && IN_CUBIC_ARRIVE_LEVEL.get() == player.level()
                && handoff.axis == player.level()
                && !handoff.cancelled) {
            return;
        }
        cancelHandoff(player, true, true);
    }

    /** Hook for committed player death: cancels any active Axis handoff and releases hold flags immediately. */
    public static void onPlayerDied(ServerPlayer player) {
        cancelHandoff(player, true, false);
    }

    /**
     * Hook for {@code PlayerList.remove} HEAD (before vanilla saves player NBT): cancels the in-memory
     * arrival and restores original entity flags onto the disconnecting player while preserving the
     * resumable Axis hold record for next login.
     */
    public static void onPlayerDisconnected(ServerPlayer player) {
        RespawnHandoff handoff = ACTIVE_HANDOFFS.remove(player);
        if (handoff != null) {
            handoff.cancelled = true;
            removeArrivalEntry(player, handoff.source);
        }
        AxisHold.suspendForDisconnect(player);
    }

    /**
     * Hook for {@code CubicEvents.arriveWhenReady} HEAD: when a newer arrival (different {@code source})
     * replaces Axis's tracked arrival for {@code player}, drops our tracking and releases hold flags
     * without disturbing the newer arrival.
     */
    public static void onArrivalReplacing(ServerPlayer player, CommandSourceStack incomingSource) {
        RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
        if (handoff != null && handoff.source != incomingSource) {
            ACTIVE_HANDOFFS.remove(player, handoff);
            handoff.cancelled = true;
            AxisHold.release(player);
        }
    }

    /** Called from {@link AxisWorlds#onCubicArrival} once {@code arriveWhenReady} completes normally. */
    static void onCubicArrival(ServerPlayer player) {
        ACTIVE_HANDOFFS.remove(player);
    }

    /** Clears tracked handoffs for a stopping/stopped server. */
    static void clearServer(MinecraftServer server) {
        synchronized (ACTIVE_HANDOFFS) {
            ACTIVE_HANDOFFS.keySet().removeIf(p -> p.server == server);
        }
    }

    /** Test/diagnostic visibility: whether {@code player} has an uncancelled Axis handoff active. */
    public static boolean hasActiveHandoff(ServerPlayer player) {
        RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
        return handoff != null && !isHandoffCancelled(player, handoff);
    }

    /** Marks entry into {@code CubicEvents.arrive(level, cubes)} on the owning server thread. */
    public static void beginCubicArrive(ServerLevel level) {
        IN_CUBIC_ARRIVE_LEVEL.set(level);
    }

    /**
     * Marks exit from {@code CubicEvents.arrive} on the owning server thread and drops any tracked handoffs
     * for {@code level} whose entry Chunks3 already removed (e.g. {@code GIVE_UP}, {@code whyCalledOff}, or
     * a landing teleport blocked before {@code Cubic.arrived}).
     */
    public static void endCubicArrive(ServerLevel level, List<?> arrivals) {
        IN_CUBIC_ARRIVE_LEVEL.remove();
        if (ACTIVE_HANDOFFS.isEmpty()) {
            return;
        }
        synchronized (ACTIVE_HANDOFFS) {
            ACTIVE_HANDOFFS.entrySet().removeIf(entry -> {
                RespawnHandoff handoff = entry.getValue();
                if (handoff.axis != level) {
                    return false;
                }
                ServerPlayer player = entry.getKey();
                for (int i = 0; i < arrivals.size(); i++) {
                    Object queued = arrivals.get(i);
                    if (extractArrivalPlayer(queued) == player && extractArrivalSource(queued) == handoff.source) {
                        return false;
                    }
                }
                return true;
            });
        }
    }

    /**
     * Belt-and-suspenders guard at {@code CubicEvents.arrive} HEAD: removes an entry from Chunks3's
     * {@code ARRIVALS} list ONLY when it is the exact arrival queued by Axis (matched by
     * {@link CommandSourceStack} identity, F2) and the handoff was cancelled by death, removal/disconnect,
     * level change, or movement/teleport (Y3/F3). If a newer non-Axis arrival replaced ours for the same
     * player, drops our stale marker and releases hold flags without touching the newer arrival.
     */
    public static void pruneCancelledHandoffs(ServerLevel level, List<?> arrivals) {
        if (ACTIVE_HANDOFFS.isEmpty() || arrivals.isEmpty()) {
            return;
        }
        MinecraftServer owningServer = level.getServer();
        for (int i = arrivals.size() - 1; i >= 0; i--) {
            Object entry = arrivals.get(i);
            ServerPlayer player = extractArrivalPlayer(entry);
            if (player == null || player.server != owningServer) continue;
            RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
            if (handoff == null) continue;
            CommandSourceStack entrySource = extractArrivalSource(entry);
            if (entrySource != handoff.source) {
                // F2: A newer non-Axis arrival replaced our entry; drop our marker and release our hold flags.
                ACTIVE_HANDOFFS.remove(player, handoff);
                AxisHold.release(player);
                continue;
            }
            if (isHandoffCancelled(player, handoff)) {
                arrivals.remove(i);
                ACTIVE_HANDOFFS.remove(player, handoff);
                if (player.hasDisconnected()) {
                    AxisHold.suspendForDisconnect(player);
                } else {
                    AxisHold.release(player);
                }
            }
        }
    }

    private static boolean isHandoffCancelled(ServerPlayer player, RespawnHandoff handoff) {
        if (handoff.cancelled
                || player.isRemoved()
                || player.hasDisconnected()
                || !player.isAlive()
                || player.level() != handoff.axis) {
            return true;
        }
        double dx = player.getX() - handoff.holdX;
        double dz = player.getZ() - handoff.holdZ;
        if ((dx * dx + dz * dz) > 4.0) {
            return true;
        }
        return handoff.held && Math.abs(player.getY() - handoff.holdY) > 4.0;
    }

    @Nullable
    private static ServerPlayer extractArrivalPlayer(Object arrivalEntry) {
        if (arrivalEntry == null) return null;
        try {
            Method accessor = arrivalPlayerAccessor;
            if (accessor == null) {
                accessor = arrivalEntry.getClass().getDeclaredMethod("player");
                accessor.setAccessible(true);
                arrivalPlayerAccessor = accessor;
            }
            Object result = accessor.invoke(arrivalEntry);
            return result instanceof ServerPlayer sp ? sp : null;
        } catch (Throwable t) {
            AxisMundi.LOGGER.error("Failed reading player from CubicEvents.Arrival entry", t);
            return null;
        }
    }

    @Nullable
    private static CommandSourceStack extractArrivalSource(Object arrivalEntry) {
        if (arrivalEntry == null) return null;
        try {
            Method accessor = arrivalSourceAccessor;
            if (accessor == null) {
                accessor = arrivalEntry.getClass().getDeclaredMethod("source");
                accessor.setAccessible(true);
                arrivalSourceAccessor = accessor;
            }
            Object result = accessor.invoke(arrivalEntry);
            return result instanceof CommandSourceStack cs ? cs : null;
        } catch (Throwable t) {
            AxisMundi.LOGGER.error("Failed reading source from CubicEvents.Arrival entry", t);
            return null;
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

        // N2 + X3 + Y3: Bounded loaded-only scan found no verified spot, so the real surface is not known yet. Reuse the
        // exact same sky hold + unchanged CubicEvents.arriveWhenReady path as a first login: the player waits in clear air
        // above the Overworld band (never inside blocks), held without gravity and invulnerable until the arrival lands them.
        Vec3 holdPos = AxisWorlds.skyHoldPosition(axis, sx, sz);
        DEFERRED_RESPAWN_XZ.set(new int[]{sx, sz});
        DimensionTransition.PostDimensionTransition wrapped = postTransition.then(entity -> {
            if (entity instanceof ServerPlayer sp && sp.level() instanceof ServerLevel sl && AxisWorlds.isAxisWorld(sl)) {
                DEFERRED_RESPAWN_XZ.remove();
                queueHandoff(sp, sl, sx, sz, true, false);
            }
        });
        return new DimensionTransition(axis, holdPos, Vec3.ZERO, yaw, 0.0F, missingRespawnBlock, wrapped);
    }

    /**
     * Bounded synchronous Overworld spawn search over ALREADY-LOADED cubes ONLY (zero {@code loadNow} calls).
     *
     * <p>Shares one {@link CubeLookupBudget} ({@value #MAX_SYNC_CUBE_CHECKS} actual cube lookups,
     * {@value #SYNC_BUDGET_MS} ms deadline) across both column scanning and support/halo verification (F1).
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

        CubeLookupBudget budget = new CubeLookupBudget(
                cubes, MAX_SYNC_CUBE_CHECKS, System.nanoTime() + SYNC_BUDGET_NANOS);

        // 1. Scan already-loaded center column and nearby loaded box (zero loadNow calls).
        Vec3 fast = searchLoadedSurfaceBox(
                cubes, x, z, scanStart, loadedMinSupportY, loadedMaxSupportY, budget);
        if (fast != null || budget.isExhausted()) {
            return fast;
        }

        // 2. Scan already-loaded cubes straight up the center column through Overworld ceiling + Y=320.
        int ceilingCubeY = AxisBands.OVERWORLD_MAX_CUBE_Y + 1;
        for (int cy = estCy + 2; cy <= ceilingCubeY; cy++) {
            if (budget.isExhausted()) {
                return null;
            }
            Cube cube = budget.cubeAtBlock(x, cy << 4, z);
            if (cube == null) {
                continue;
            }
            int minSupportY = Math.max(AxisBands.OVERWORLD_MIN_Y, (cy << 4) - 1);
            int maxSupportY = Math.min(AxisBands.UPPER_TRANSITION_MAX_Y - 3, ((cy + 1) << 4) - 1);
            Vec3 above = findSafeLoadedInColumn(cubes, x, z, minSupportY, maxSupportY, budget);
            if (above != null) {
                return above;
            }
        }

        return null;
    }

    /**
     * Collision-shape + player-AABB ({@code 0.6 x 1.8}) landing verifier (Y6/Z5), touching ONLY already-loaded cubes.
     */
    @Nullable
    public static Vec3 verifySafeLanding(ServerCubeWorld cubes, int x, int supportY, int z) {
        return verifySafeLanding(cubes, x, supportY, z, null);
    }

    @Nullable
    private static Vec3 verifySafeLanding(
            ServerCubeWorld cubes, int x, int supportY, int z, @Nullable CubeLookupBudget budget) {
        BlockState supportState = loadedState(cubes, x, supportY, z, budget);
        if (supportState == null || !supportState.getFluidState().isEmpty() || isHazardBlock(supportState)) {
            return null;
        }
        BlockGetter loadedView = loadedBlockGetter(cubes, budget);
        BlockPos supportPos = new BlockPos(x, supportY, z);
        VoxelShape supportShape = supportState.getCollisionShape(loadedView, supportPos);
        if (supportShape.isEmpty()) {
            return null;
        }
        double topY = supportShape.max(Direction.Axis.Y);
        if (!Double.isFinite(topY) || topY <= 0.0) {
            return null;
        }
        double standY = supportY + topY;
        AABB footSlice = new AABB(
                x + 0.5 - PLAYER_HALF_WIDTH, standY - 1.0E-3, z + 0.5 - PLAYER_HALF_WIDTH,
                x + 0.5 + PLAYER_HALF_WIDTH, standY + 1.0E-6, z + 0.5 + PLAYER_HALF_WIDTH);
        if (!Shapes.joinIsNotEmpty(supportShape.move(x, supportY, z), Shapes.create(footSlice), BooleanOp.AND)) {
            return null;
        }
        if (!isPlayerBoxClear(cubes, loadedView, x + 0.5, standY, z + 0.5, budget)) {
            return null;
        }
        return new Vec3(x + 0.5, standY, z + 0.5);
    }

    /**
     * Checks whether the player's {@code 0.6 x 1.8} AABB centered horizontally at {@code (cx, standY, cz)}
     * is completely clear of collisions (including protruding neighbour shapes in the 1-block halo such as
     * fences/walls below carpet or beside the player), fluids, hazards, and unloaded cubes.
     */
    public static boolean isPlayerBoxClear(ServerCubeWorld cubes, double cx, double standY, double cz) {
        return isPlayerBoxClear(cubes, loadedBlockGetter(cubes, null), cx, standY, cz, null);
    }

    private static boolean isPlayerBoxClear(
            ServerCubeWorld cubes,
            BlockGetter loadedView,
            double cx,
            double standY,
            double cz,
            @Nullable CubeLookupBudget budget) {
        AABB playerBox = new AABB(
                cx - PLAYER_HALF_WIDTH, standY, cz - PLAYER_HALF_WIDTH,
                cx + PLAYER_HALF_WIDTH, standY + PLAYER_HEIGHT, cz + PLAYER_HALF_WIDTH);
        VoxelShape playerShape = Shapes.create(playerBox);
        int minBx = Mth.floor(playerBox.minX);
        int maxBx = Mth.floor(playerBox.maxX - 1.0E-7);
        int minBy = Mth.floor(playerBox.minY);
        int maxBy = Mth.floor(playerBox.maxY - 1.0E-7);
        int minBz = Mth.floor(playerBox.minZ);
        int maxBz = Mth.floor(playerBox.maxZ - 1.0E-7);

        for (int by = minBy - 1; by <= maxBy + 1; by++) {
            for (int bz = minBz - 1; bz <= maxBz + 1; bz++) {
                for (int bx = minBx - 1; bx <= maxBx + 1; bx++) {
                    if (budget != null && budget.isExhausted()) {
                        return false;
                    }
                    boolean insideBox = bx >= minBx && bx <= maxBx
                            && by >= minBy && by <= maxBy
                            && bz >= minBz && bz <= maxBz;
                    boolean directlyBelow = by == minBy - 1
                            && bx >= minBx && bx <= maxBx
                            && bz >= minBz && bz <= maxBz;
                    BlockState state = loadedState(cubes, bx, by, bz, budget);
                    if (state == null) {
                        if (insideBox || directlyBelow || (budget != null && budget.isExhausted())) {
                            return false;
                        }
                        continue;
                    }
                    if (insideBox && (!state.getFluidState().isEmpty() || isHazardBlock(state))) {
                        return false;
                    }
                    VoxelShape blockShape = state.getCollisionShape(loadedView, new BlockPos(bx, by, bz));
                    if (!blockShape.isEmpty()
                            && Shapes.joinIsNotEmpty(blockShape.move(bx, by, bz), playerShape, BooleanOp.AND)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    @Nullable
    private static BlockState loadedState(
            ServerCubeWorld cubes, int x, int y, int z, @Nullable CubeLookupBudget budget) {
        Cube cube = budget != null ? budget.cubeAtBlock(x, y, z) : cubes.cubeAtBlock(x, y, z);
        if (cube == null) return null;
        BlockState state = cube.section.getBlockState(x & 15, y & 15, z & 15);
        return state.is(Blocks.VOID_AIR) ? null : state;
    }

    private static boolean isHazardBlock(BlockState state) {
        return state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.FIRE)
                || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.CACTUS)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.MAGMA_BLOCK);
    }

    private static BlockGetter loadedBlockGetter(ServerCubeWorld cubes, @Nullable CubeLookupBudget budget) {
        Level level = cubes.level();
        int minBuild = level.getMinBuildHeight();
        int height = level.getHeight();
        return new BlockGetter() {
            @Override
            public @Nullable BlockEntity getBlockEntity(BlockPos pos) { return null; }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                BlockState state = loadedState(cubes, pos.getX(), pos.getY(), pos.getZ(), budget);
                return state != null ? state : Blocks.VOID_AIR.defaultBlockState();
            }

            @Override
            public FluidState getFluidState(BlockPos pos) {
                BlockState state = loadedState(cubes, pos.getX(), pos.getY(), pos.getZ(), budget);
                return state != null ? state.getFluidState() : Fluids.EMPTY.defaultFluidState();
            }

            @Override
            public int getHeight() { return height; }

            @Override
            public int getMinBuildHeight() { return minBuild; }
        };
    }

    @Nullable
    private static Vec3 searchLoadedSurfaceBox(
            ServerCubeWorld cubes,
            int x,
            int z,
            int scanStart,
            int loadedMinSupportY,
            int loadedMaxSupportY,
            CubeLookupBudget budget) {
        Vec3 center = findSafeLoadedInColumn(cubes, x, z, scanStart, loadedMaxSupportY, budget);
        if (center != null || budget.isExhausted()) return center;
        if (scanStart > loadedMinSupportY) {
            center = findSafeLoadedInColumn(cubes, x, z, loadedMinSupportY, scanStart - 1, budget);
            if (center != null || budget.isExhausted()) return center;
        }
        for (int r = 1; r <= NEARBY_SEARCH_RADIUS; r++) {
            if (budget.isExhausted()) {
                return null;
            }
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    if (budget.isExhausted()) {
                        return null;
                    }
                    int bx = x + dx;
                    int bz = z + dz;
                    Vec3 nearby = findSafeLoadedInColumn(
                            cubes, bx, bz, scanStart, loadedMaxSupportY, budget);
                    if (nearby == null && scanStart > loadedMinSupportY && !budget.isExhausted()) {
                        nearby = findSafeLoadedInColumn(
                                cubes, bx, bz, loadedMinSupportY, scanStart - 1, budget);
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
            ServerCubeWorld cubes,
            int x,
            int z,
            int minSupportY,
            int maxSupportY,
            CubeLookupBudget budget) {
        int lx = x & 15;
        int lz = z & 15;
        int cachedCy = Integer.MIN_VALUE;
        Cube cachedCube = null;
        for (int sy = minSupportY; sy <= maxSupportY; sy++) {
            int cy = sy >> 4;
            if (cy != cachedCy) {
                if (budget.isExhausted()) {
                    return null;
                }
                cachedCy = cy;
                cachedCube = budget.cubeAtBlock(x, sy, z);
            }
            if (cachedCube == null) {
                sy = ((cy + 1) << 4) - 1;
                continue;
            }
            BlockState supportState = cachedCube.section.getBlockState(lx, sy & 15, lz);
            if (supportState.isAir() || supportState.is(Blocks.VOID_AIR)) {
                continue;
            }
            Vec3 verified = verifySafeLanding(cubes, x, sy, z, budget);
            if (verified != null || budget.isExhausted()) {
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
