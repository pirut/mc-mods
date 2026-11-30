package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.mixin.CubicEventsAccessor;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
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

    /** Default player bounding box dimensions used for collision-shape landing verification (0.6 x 1.8). */
    public static final double PLAYER_HALF_WIDTH = 0.3;
    public static final double PLAYER_HEIGHT = 1.8;

    /**
     * Transient handoff from {@code findRespawnPositionAndUseSpawnBlock} to {@code PlayerList.respawn}
     * RETURN (and {@code postDimensionTransition}), capturing the exact holding level and position so any event
     * redirect ({@code PlayerRespawnPositionEvent} / {@code PlayerRespawnEvent}) suppresses hold/handoff cleanly.
     */
    private record DeferredRespawn(ServerLevel axis, Vec3 holdPos, int sx, int sz) {}

    /**
     * Per-invocation {@code PlayerList.respawn} frame stored on a thread-local stack so a nested respawn of
     * player B triggered from a listener during player A's respawn can never erase player A's deferred hold.
     */
    private static final class RespawnFrame {
        @Nullable final ServerPlayer oldPlayer;
        @Nullable final UUID playerUuid;
        @Nullable DeferredRespawn deferred;
        boolean redirected;

        RespawnFrame(@Nullable ServerPlayer oldPlayer) {
            this.oldPlayer = oldPlayer;
            this.playerUuid = oldPlayer != null ? oldPlayer.getUUID() : null;
        }
    }

    private static final ThreadLocal<Deque<RespawnFrame>> RESPAWN_STACK = new ThreadLocal<>();

    /** Per-thread state while {@code CubicEvents.arrive(level, cubes)} is executing on the server thread. */
    private static final ThreadLocal<ArriveState> ARRIVE_STATE = new ThreadLocal<>();

    /** Marks Axis's own calls into {@link CubicEvents#cancelArrival} so external-cancel hooks don't double-act. */
    private static final ThreadLocal<Boolean> INTERNAL_CANCEL_ACTIVE = new ThreadLocal<>();

    /** Tracks active Axis respawn handoffs in {@code CubicEvents.ARRIVALS} for Y3/F2 cancellation. */
    private static final Map<ServerPlayer, RespawnHandoff> ACTIVE_HANDOFFS =
            Collections.synchronizedMap(new IdentityHashMap<>());

    @Nullable
    private static volatile Method arrivalPlayerAccessor;
    @Nullable
    private static volatile Method arrivalSourceAccessor;

    private record DeferredArrivalAdd(
            CommandSourceStack source,
            ServerPlayer player,
            ServerLevel level,
            int x,
            int z,
            @Nullable int[] view) {}

    private static final class DeferredCancel {
        boolean cancelAll;
        final Set<CommandSourceStack> cancelledSources = Collections.newSetFromMap(new IdentityHashMap<>());
    }

    private static final class LandingFrame {
        final ServerLevel level;
        @Nullable final ServerPlayer player;
        @Nullable final CommandSourceStack source;
        @Nullable final RespawnHandoff handoff;
        boolean teleportConsumed;

        LandingFrame(
                ServerLevel level,
                @Nullable ServerPlayer player,
                @Nullable CommandSourceStack source,
                @Nullable RespawnHandoff handoff) {
            this.level = level;
            this.player = player;
            this.source = source;
            this.handoff = handoff;
        }
    }

    private static final class ArriveState {
        final ServerLevel level;
        int depth;
        @Nullable Object currentEntry;
        final Map<ServerPlayer, DeferredCancel> deferredCancels = new IdentityHashMap<>();
        final Map<ServerPlayer, DeferredArrivalAdd> deferredAdds = new IdentityHashMap<>();
        final Deque<LandingFrame> landingFrames = new ArrayDeque<>();

        ArriveState(ServerLevel level) {
            this.level = level;
        }
    }

    private static final class RespawnHandoff {
        final ServerLevel axis;
        /** Exact {@link CommandSourceStack} instance queued by Axis so newer non-Axis arrivals are never pruned (F2). */
        final CommandSourceStack source;
        final int targetX;
        final int targetZ;
        boolean attemptedLanding;
        final double holdX;
        final double holdY;
        final double holdZ;
        final boolean held;
        final boolean markSettledOnExit;
        volatile boolean cancelled;

        RespawnHandoff(
                ServerLevel axis,
                CommandSourceStack source,
                int targetX, int targetZ,
                double holdX,
                double holdY,
                double holdZ,
                boolean held,
                boolean markSettledOnExit) {
            this.axis = axis;
            this.source = source;
            this.targetX = targetX;
            this.targetZ = targetZ;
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

    static double playerHalfWidth(@Nullable ServerPlayer player) {
        EntityDimensions dims = player != null ? player.getDimensions(Pose.STANDING) : EntityType.PLAYER.getDimensions();
        return dims.width() * 0.5;
    }

    static double playerHeight(@Nullable ServerPlayer player) {
        EntityDimensions dims = player != null ? player.getDimensions(Pose.STANDING) : EntityType.PLAYER.getDimensions();
        return dims.height();
    }

    /**
     * Loads a player's Axis bed/anchor cubes — or pre-warms sky-hold cubes if world-spawn fallback may run —
     * synchronously BEFORE {@code PlayerList.respawn} removes the old player from the world, preventing
     * mid-respawn task-queue pumping while {@code connection.player} is stale.
     */
    public static void prepareRespawnCubesSync(ServerPlayer player) {
        MinecraftServer server = player.server;
        if (!AxisWorlds.isAxis(server)) return;
        BlockPos respawnPos = player.getRespawnPosition();
        if (respawnPos != null) {
            ServerLevel respawnLevel = server.getLevel(player.getRespawnDimension());
            if (respawnLevel != null && !AxisWorlds.isHiddenSourceLevel(respawnLevel)) {
                if (AxisWorlds.isAxisWorld(respawnLevel)) {
                    AxisReadiness.ensureLoadedSync(respawnLevel, respawnPos, 1);
                }
                // Read-only probe (keepInventory=true avoids consuming RespawnAnchor charge here).
                if (findRespawnBlock(
                        respawnLevel, respawnPos, player.getRespawnAngle(), player.isRespawnForced(), true).isPresent()) {
                    return;
                }
            }
        }
        ServerLevel axis = AxisWorlds.world(server);
        if (axis == null) return;
        BlockPos spawn = axis.getSharedSpawnPos();
        int sx = spawn.getX();
        int sz = spawn.getZ();
        if (resolveSafeOverworldSpawn(axis, sx, sz, player) == null) {
            AxisWorlds.skyHoldPosition(axis, sx, sz, player);
        }
    }

    @Nullable
    private static RespawnFrame findRespawnFrame(@Nullable ServerPlayer player) {
        Deque<RespawnFrame> stack = RESPAWN_STACK.get();
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        if (player == null) {
            return stack.peek();
        }
        UUID uuid = player.getUUID();
        for (RespawnFrame frame : stack) {
            if (frame.oldPlayer == player || uuid.equals(frame.playerUuid)) {
                return frame;
            }
        }
        return null;
    }

    /** Current respawn-frame depth on this thread; paired with {@link #trimRespawnFrames}. */
    public static int respawnFrameDepth() {
        Deque<RespawnFrame> stack = RESPAWN_STACK.get();
        return stack == null ? 0 : stack.size();
    }

    /**
     * Drops frames pushed above {@code depth}. Called from a {@code finally} around {@code PlayerList.respawn} so a
     * listener that throws cannot leave a stale frame (and a strong reference to the old player) on the stack.
     */
    public static void trimRespawnFrames(int depth) {
        Deque<RespawnFrame> stack = RESPAWN_STACK.get();
        if (stack == null) {
            return;
        }
        while (stack.size() > depth) {
            stack.pollFirst();
        }
        if (stack.isEmpty()) {
            RESPAWN_STACK.remove();
        }
    }

    @Nullable
    private static RespawnFrame popRespawnFrame(@Nullable Object expectedFrame) {
        Deque<RespawnFrame> stack = RESPAWN_STACK.get();
        if (stack == null || stack.isEmpty()) {
            return expectedFrame instanceof RespawnFrame rf ? rf : null;
        }
        RespawnFrame popped;
        if (expectedFrame instanceof RespawnFrame target && stack.removeFirstOccurrence(target)) {
            popped = target;
        } else {
            popped = stack.pollFirst();
        }
        if (stack.isEmpty()) {
            RESPAWN_STACK.remove();
        }
        return popped;
    }

    private static boolean matchesDeferredHold(@Nullable ServerPlayer player, @Nullable RespawnFrame frame) {
        if (player == null || frame == null || frame.redirected || frame.deferred == null) {
            return false;
        }
        DeferredRespawn deferred = frame.deferred;
        return player.level() == deferred.axis()
                && player.position().distanceToSqr(deferred.holdPos()) <= 1.0E-4;
    }

    /**
     * Pushes an isolated per-invocation respawn frame and releases any active Axis hold/handoff on {@code oldPlayer}
     * at {@code PlayerList.respawn} HEAD — BEFORE vanilla copies player data/tags to the replacement player.
     */
    public static Object beginRespawn(@Nullable ServerPlayer oldPlayer) {
        Deque<RespawnFrame> stack = RESPAWN_STACK.get();
        if (stack == null) {
            stack = new ArrayDeque<>(2);
            RESPAWN_STACK.set(stack);
        }
        RespawnFrame frame = new RespawnFrame(oldPlayer);
        stack.push(frame);
        if (oldPlayer != null) {
            cancelHandoff(oldPlayer, true, false);
        }
        return frame;
    }

    /**
     * Aborts deferred respawn when the player disconnected while {@code PlayerList.respawn} was in flight.
     * If the replacement player is being saved at the sky-hold coordinates, persists a suspended {@link AxisHold}
     * record before {@code PlayerList.remove} writes NBT so even a previously settled player resumes hold and
     * landing on reconnect instead of falling from midair.
     */
    public static void abortDeferredRespawn(@Nullable ServerPlayer respawned) {
        abortDeferredRespawn(respawned, null);
    }

    public static void abortDeferredRespawn(@Nullable ServerPlayer respawned, @Nullable Object rawFrame) {
        RespawnFrame frame = popRespawnFrame(rawFrame);
        if (respawned == null) {
            return;
        }
        if (matchesDeferredHold(respawned, frame)) {
            cancelHandoff(respawned, false, false);
            AxisHold.begin(respawned);
            AxisHold.suspendForDisconnect(respawned);
            return;
        }
        cancelHandoff(respawned, true, false);
    }

    /**
     * Invoked at {@code PlayerList.respawn} RETURN: if this respawn took the holding path and the player was not
     * redirected away from {@code holdPos} (e.g. by {@code PlayerRespawnPositionEvent}, {@code PlayerRespawnEvent},
     * or {@code teleportTo}/{@code connection.teleport}), hands the newly created player to
     * {@link CubicEvents#arriveWhenReady} under unified hold/handoff ownership. Otherwise marks the player settled
     * in {@code axismundi:world}.
     */
    public static void finishDeferredRespawn(@Nullable ServerPlayer respawned) {
        finishDeferredRespawn(respawned, null);
    }

    public static void finishDeferredRespawn(@Nullable ServerPlayer respawned, @Nullable Object rawFrame) {
        RespawnFrame frame = popRespawnFrame(rawFrame);
        if (respawned == null || respawned.isRemoved()) {
            return;
        }
        if (respawned.level() instanceof ServerLevel axis && AxisWorlds.isAxisWorld(axis)) {
            if (matchesDeferredHold(respawned, frame)) {
                DeferredRespawn deferred = frame.deferred;
                queueHandoff(respawned, axis, deferred.sx(), deferred.sz(), true, false);
            } else {
                AxisHold.markSettled(axis, respawned.getUUID());
            }
        }
    }

    private static void markRespawnRedirectedIfActive(
            @Nullable ServerPlayer player,
            @Nullable ServerLevel targetLevel,
            double x,
            double y,
            double z,
            boolean unconditional) {
        if (player == null) {
            return;
        }
        RespawnFrame frame = findRespawnFrame(player);
        if (frame == null || frame.deferred == null) {
            return;
        }
        if (unconditional
                || (targetLevel != null && targetLevel != frame.deferred.axis())
                || frame.deferred.holdPos().distanceToSqr(x, y, z) > 1.0E-4) {
            frame.redirected = true;
        }
    }

    /**
     * Hook for {@code ServerGamePacketListenerImpl.teleport}: catches same-level teleports fired from
     * {@code PlayerRespawnEvent} while {@code connection.player} still points to {@code oldPlayer}.
     * In 1.21.1 {@code x/y/z} are always absolute (the relative set only shapes the client packet), so a same-spot
     * teleport to {@code holdPos} is not a redirect.
     */
    public static void onConnectionTeleported(ServerPlayer player, double x, double y, double z) {
        markRespawnRedirectedIfActive(player, null, x, y, z, false);
    }

    /**
     * Unified hold/handoff queueing shared by first joins, mid-wait rejoins, and deferred respawns.
     * Tracks the exact {@link CommandSourceStack} queued onto the 6-arg {@link CubicEvents#arriveWhenReady}
     * (never relying on {@code Cubic.home()}) so external teleports, portals ({@code changeDimension}), death,
     * disconnect, or replacement cancel this exact arrival and release hold flags cleanly.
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
        if (player.isRemoved()) {
            AxisHold.release(player);
            return;
        }
        if (applyHold) {
            AxisHold.begin(player);
        } else {
            AxisHold.release(player);
        }
        CommandSourceStack source = player.createCommandSourceStack();
        ACTIVE_HANDOFFS.put(player, new RespawnHandoff(
                axis, source, sx, sz, player.getX(), player.getY(), player.getZ(), applyHold, markSettledOnExit));
        CubicEvents.arriveWhenReady(source, player, axis, sx, sz, null);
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

    private static void cancelArrivalInternal(ServerPlayer player) {
        Boolean prev = INTERNAL_CANCEL_ACTIVE.get();
        INTERNAL_CANCEL_ACTIVE.set(Boolean.TRUE);
        try {
            CubicEvents.cancelArrival(player);
        } finally {
            if (prev != null) {
                INTERNAL_CANCEL_ACTIVE.set(prev);
            } else {
                INTERNAL_CANCEL_ACTIVE.remove();
            }
        }
    }

    private static boolean hasOnlyMatchingArrival(ServerPlayer player, CommandSourceStack expectedSource) {
        List<?> arrivals = CubicEventsAccessor.axismundi$arrivals();
        if (arrivals == null || arrivals.isEmpty()) return false;
        boolean matched = false;
        for (int i = 0; i < arrivals.size(); i++) {
            Object entry = arrivals.get(i);
            if (extractArrivalPlayer(entry) != player) continue;
            if (extractArrivalSource(entry) != expectedSource) {
                return false;
            }
            matched = true;
        }
        return matched;
    }

    private static void removeArrivalEntry(ServerPlayer player, CommandSourceStack expectedSource) {
        ArriveState state = ARRIVE_STATE.get();
        if (state != null && state.depth > 0) {
            DeferredArrivalAdd pendingAdd = state.deferredAdds.get(player);
            if (pendingAdd != null && pendingAdd.source() == expectedSource) {
                state.deferredAdds.remove(player);
            }
            state.deferredCancels.computeIfAbsent(player, k -> new DeferredCancel())
                    .cancelledSources.add(expectedSource);
            return;
        }
        if (hasOnlyMatchingArrival(player, expectedSource)) {
            cancelArrivalInternal(player);
            return;
        }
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
        markRespawnRedirectedIfActive(player, null, Double.NaN, Double.NaN, Double.NaN, true);
        cancelHandoff(player, true, true);
    }

    public static void onPlayerTeleported(
            ServerPlayer player, @Nullable ServerLevel targetLevel, double x, double y, double z) {
        markRespawnRedirectedIfActive(player, targetLevel, x, y, z, false);
        cancelHandoff(player, true, true);
    }

    /**
     * Hook for {@code ServerPlayer.teleportTo(ServerLevel, double, double, double, float, float)}:
     * exempts ONLY {@code CubicEvents.arrive}'s own single landing teleport for this exact landing player
     * in {@code level}, cancelling the handoff and releasing hold flags on all other teleports (F3).
     */
    public static void onPlayerTeleportToLevel(ServerPlayer player, ServerLevel targetLevel) {
        onPlayerTeleportToLevel(player, targetLevel, Double.NaN, Double.NaN, Double.NaN);
    }

    public static void onPlayerTeleportToLevel(
            ServerPlayer player, ServerLevel targetLevel, double x, double y, double z) {
        ArriveState state = ARRIVE_STATE.get();
        LandingFrame frame = state != null ? state.landingFrames.peek() : null;
        if (frame != null
                && frame.player == player
                && frame.level == targetLevel
                && !frame.teleportConsumed) {
            RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
            if (handoff != null
                    && handoff == frame.handoff
                    && handoff.axis == targetLevel
                    && !handoff.cancelled) {
                frame.teleportConsumed = true;
                return;
            }
        }
        markRespawnRedirectedIfActive(player, targetLevel, x, y, z, Double.isNaN(x));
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
        markRespawnRedirectedIfActive(player, null, Double.NaN, Double.NaN, Double.NaN, true);
        ArriveState state = ARRIVE_STATE.get();
        LandingFrame frame = state != null ? state.landingFrames.peek() : null;
        if (frame != null && frame.player == player && frame.level == player.level()) {
            RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
            if (handoff != null
                    && handoff == frame.handoff
                    && handoff.axis == player.level()
                    && !handoff.cancelled) {
                return;
            }
        }
        cancelHandoff(player, true, true);
    }

    /** Hook for committed player death: cancels any active Axis handoff and releases hold flags immediately. */
    public static void onPlayerDied(ServerPlayer player) {
        cancelHandoff(player, true, false);
    }

    /**
     * Hook for {@code PlayerList.remove} HEAD (before vanilla saves player NBT): cancels the in-memory
     * arrival (releasing its {@code ArrivalHold}) and restores original entity flags onto the disconnecting
     * player while preserving the resumable Axis hold record for next login.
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
     * Hook for 6-arg {@code CubicEvents.arriveWhenReady} HEAD: when a newer arrival (different {@code source})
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

    /**
     * Hook for {@code CubicEvents.cancelArrival} HEAD: when an external caller cancels a player's arrival,
     * drops Axis's tracked handoff and releases hold flags cleanly.
     */
    public static void onExternalCancelArrival(ServerPlayer player) {
        if (Boolean.TRUE.equals(INTERNAL_CANCEL_ACTIVE.get())) {
            return;
        }
        RespawnHandoff handoff = ACTIVE_HANDOFFS.remove(player);
        if (handoff != null) {
            handoff.cancelled = true;
            if (player.hasDisconnected()) {
                AxisHold.suspendForDisconnect(player);
            } else {
                AxisHold.release(player);
            }
        }
    }

    /** Defers {@code CubicEvents.cancelArrival} mutation if {@code CubicEvents.arrive} is currently iterating. */
    public static boolean deferCancelArrivalIfInArrive(ServerPlayer player) {
        if (Boolean.TRUE.equals(INTERNAL_CANCEL_ACTIVE.get())) {
            return false;
        }
        ArriveState state = ARRIVE_STATE.get();
        if (state == null || state.depth <= 0) {
            return false;
        }
        state.deferredAdds.remove(player);
        state.deferredCancels.computeIfAbsent(player, k -> new DeferredCancel()).cancelAll = true;
        return true;
    }

    /** Defers {@code CubicEvents.arriveWhenReady} mutation if {@code CubicEvents.arrive} is currently iterating. */
    public static boolean deferArriveWhenReadyIfInArrive(
            CommandSourceStack source,
            ServerPlayer player,
            ServerLevel level,
            int x,
            int z,
            @Nullable int[] view) {
        ArriveState state = ARRIVE_STATE.get();
        if (state == null || state.depth <= 0) {
            return false;
        }
        // Any pre-existing entry for player still in ARRIVALS must not land during the remainder of this loop.
        state.deferredCancels.computeIfAbsent(player, k -> new DeferredCancel()).cancelAll = true;
        state.deferredAdds.put(player, new DeferredArrivalAdd(source, player, level, x, z, view));
        return true;
    }

    /**
     * Called from {@link AxisWorlds#onCubicArrival} once {@code arriveWhenReady} completes normally.
     * Returns {@code true} iff this arrival was NOT superseded/cancelled during {@code teleportTo}, so
     * {@link AxisWorlds#onCubicArrival} may safely release {@link AxisHold} and mark the player arrived.
     */
    static boolean onCubicArrival(ServerPlayer player) {
        ArriveState state = ARRIVE_STATE.get();
        LandingFrame frame = state != null ? state.landingFrames.peek() : null;
        if (frame != null && frame.player == player) {
            RespawnHandoff current = ACTIVE_HANDOFFS.get(player);
            if (frame.handoff != null) {
                if (current == frame.handoff) {
                    ACTIVE_HANDOFFS.remove(player, frame.handoff);
                    return !frame.handoff.cancelled;
                }
                return false;
            }
            return current == null;
        }
        ACTIVE_HANDOFFS.remove(player);
        return true;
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

    static volatile boolean recordStandOnForTest;
    static final Set<UUID> STAND_ON_INVOKED_FOR_TEST = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Whether {@code CubicEvents.arrive} is currently executing on this thread for an Axis world. */
    public static boolean isInCubicArrive() {
        ArriveState state = ARRIVE_STATE.get();
        return state != null && state.depth > 0;
    }

    /** Marks entry into {@code CubicEvents.arrive(level, cubes)} on the owning server thread. */
    public static void beginCubicArrive(ServerLevel level) {
        ArriveState state = ARRIVE_STATE.get();
        if (state == null) {
            state = new ArriveState(level);
            ARRIVE_STATE.set(state);
        }
        state.depth++;
    }

    /** Records the current {@code CubicEvents.Arrival} entry being inspected in the {@code arrive} loop. */
    public static void setCurrentArrivalEntry(@Nullable Object entry) {
        ArriveState state = ARRIVE_STATE.get();
        if (state != null) {
            state.currentEntry = entry;
        }
    }

    /**
     * Guards {@code CubicEvents.standOn} inside {@code CubicEvents.arrive}:
     * <ol>
     *   <li>If the current arrival entry was cancelled mid-loop, skips {@code standOn} completely (preventing
     *       leaf clearing or powder-snow edits) and returns a sentinel so {@code arrive} removes the entry
     *       immediately and enters {@link #runGuardedLanding} to release its {@code ArrivalHold}.</li>
     *   <li>For scaled players ({@code Attributes.SCALE}), verifies that all cubes overlapping the player's full
     *       standing AABB are loaded and collision-free, relocating to a verified scaled-clear landing (or waiting
     *       for upper cubes to load) so a scale-2 player never lands with their head inside a solid 3rd block.</li>
     * </ol>
     */
    @Nullable
    public static Vec3 runGuardedStandOn(
            ServerCubeWorld cubes,
            int x,
            int z,
            int reach,
            boolean loadAll,
            Supplier<Vec3> invokeStandOn) {
        ArriveState state = ARRIVE_STATE.get();
        if (state == null) {
            return invokeStandOn.get();
        }
        Object entry = state.currentEntry;
        ServerPlayer landingPlayer = extractArrivalPlayer(entry);
        CommandSourceStack landingSource = extractArrivalSource(entry);
        if (landingPlayer != null && shouldSkipLanding(state, landingPlayer, landingSource)) {
            // Do not call standOn (no terrain mutation). Returning Vec3.ZERO routes straight to landHeld ->
            // runGuardedLanding, which releases ArrivalHold and skips the teleport without sending a GIVE_UP error.
            return Vec3.ZERO;
        }
        if (landingPlayer != null && recordStandOnForTest) {
            STAND_ON_INVOKED_FOR_TEST.add(landingPlayer.getUUID());
        }
        Vec3 stand = invokeStandOn.get();
        if (stand == null || landingPlayer == null) {
            return stand;
        }
        double halfWidth = playerHalfWidth(landingPlayer);
        double height = playerHeight(landingPlayer);
        if (halfWidth <= PLAYER_HALF_WIDTH + 1.0E-4 && height <= PLAYER_HEIGHT + 1.0E-4) {
            return stand;
        }
        return resolveScaledLanding(state.level, cubes, landingPlayer, x, z, stand, halfWidth, height);
    }

    @Nullable
    private static Vec3 resolveScaledLanding(
            ServerLevel axis,
            ServerCubeWorld cubes,
            ServerPlayer player,
            int x,
            int z,
            Vec3 stand,
            double halfWidth,
            double height) {
        if (!allScaledBoxCubesLoaded(cubes, stand.x, stand.y, stand.z, halfWidth, height)) {
            cubes.readyAround(BlockPos.containing(stand.x, stand.y + height, stand.z));
            return null;
        }
        if (isPlayerBoxClear(cubes, stand.x, stand.y, stand.z, halfWidth, height)) {
            return stand;
        }
        Vec3 nearby = resolveSafeOverworldSpawn(axis, x, z, halfWidth, height);
        if (nearby != null) {
            return nearby;
        }
        int baseY = Mth.floor(stand.y);
        for (int dy = 1; dy <= 64; dy++) {
            double candidateY = baseY + dy;
            if (!allScaledBoxCubesLoaded(cubes, stand.x, candidateY, stand.z, halfWidth, height)) {
                cubes.readyAround(BlockPos.containing(stand.x, candidateY + height, stand.z));
                return null;
            }
            Vec3 supported = verifySafeLanding(cubes, Mth.floor(stand.x), baseY + dy - 1, Mth.floor(stand.z), halfWidth, height);
            if (supported != null) {
                return supported;
            }
        }
        // The held arrival can try again when more terrain is available.
        return null;
    }

    private static boolean allScaledBoxCubesLoaded(
            ServerCubeWorld cubes, double cx, double standY, double cz, double halfWidth, double height) {
        int minCx = Mth.floor(cx - halfWidth) >> 4;
        int maxCx = Mth.floor(cx + halfWidth - 1.0E-7) >> 4;
        int minCy = Mth.floor(standY - 1.0) >> 4;
        int maxCy = Mth.floor(standY + height - 1.0E-7) >> 4;
        int minCz = Mth.floor(cz - halfWidth) >> 4;
        int maxCz = Mth.floor(cz + halfWidth - 1.0E-7) >> 4;
        for (int cy = minCy; cy <= maxCy; cy++) {
            for (int czCube = minCz; czCube <= maxCz; czCube++) {
                for (int cxCube = minCx; cxCube <= maxCx; cxCube++) {
                    if (cubes.cube(CubeKey.pack(cxCube, cy, czCube)) == null) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * Guards {@code ServerCubeWorld.landHeld} inside {@code CubicEvents.arrive}: skips landing (releasing the
     * {@code ArrivalHold}) if this arrival was cancelled mid-loop, and otherwise runs {@code invokeLandHeld}
     * inside a per-player {@link LandingFrame} so exemptions and {@code onCubicArrival} stay strictly scoped.
     */
    public static void runGuardedLanding(
            ServerCubeWorld cubes, Object holder, Runnable invokeLandHeld) {
        ArriveState state = ARRIVE_STATE.get();
        if (state == null) {
            invokeLandHeld.run();
            return;
        }
        Object entry = state.currentEntry;
        ServerPlayer landingPlayer = extractArrivalPlayer(entry);
        CommandSourceStack landingSource = extractArrivalSource(entry);
        if (landingPlayer != null && shouldSkipLanding(state, landingPlayer, landingSource)) {
            cubes.release(holder);
            RespawnHandoff handoff = ACTIVE_HANDOFFS.get(landingPlayer);
            if (handoff != null
                    && handoff.source == landingSource
                    && ACTIVE_HANDOFFS.remove(landingPlayer, handoff)) {
                handoff.cancelled = true;
                if (landingPlayer.hasDisconnected()) {
                    AxisHold.suspendForDisconnect(landingPlayer);
                } else {
                    AxisHold.release(landingPlayer);
                }
            }
            return;
        }
        RespawnHandoff matchingHandoff = landingPlayer != null ? ACTIVE_HANDOFFS.get(landingPlayer) : null;
        if (matchingHandoff != null && matchingHandoff.source != landingSource) {
            matchingHandoff = null;
        }
        if (matchingHandoff != null) {
            matchingHandoff.attemptedLanding = true;
        }
        LandingFrame frame = new LandingFrame(state.level, landingPlayer, landingSource, matchingHandoff);
        state.landingFrames.push(frame);
        try {
            invokeLandHeld.run();
        } finally {
            state.landingFrames.pop();
        }
    }

    private static boolean shouldSkipLanding(
            ArriveState state, ServerPlayer player, @Nullable CommandSourceStack source) {
        DeferredCancel dc = state.deferredCancels.get(player);
        if (dc != null && (dc.cancelAll || (source != null && dc.cancelledSources.contains(source)))) {
            return true;
        }
        RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
        return handoff != null && handoff.source == source && isHandoffCancelled(player, handoff);
    }

    /**
     * Marks exit from {@code CubicEvents.arrive} on the owning server thread: replays any cancellations and
     * replacement arrivals deferred during the loop, then reconciles {@link #ACTIVE_HANDOFFS} so any handoff
     * still-held player whose terrain load timed out retries, while invalidated handoffs release {@link AxisHold}.
     */
    public static void endCubicArrive(ServerLevel level) {
        ArriveState state = ARRIVE_STATE.get();
        if (state == null) {
            return;
        }
        state.currentEntry = null;
        if (--state.depth > 0) {
            return;
        }
        ARRIVE_STATE.remove();

        for (Map.Entry<ServerPlayer, DeferredCancel> entry : state.deferredCancels.entrySet()) {
            ServerPlayer player = entry.getKey();
            DeferredCancel dc = entry.getValue();
            if (dc.cancelAll) {
                cancelArrivalInternal(player);
            } else {
                for (CommandSourceStack source : dc.cancelledSources) {
                    removeArrivalEntry(player, source);
                }
            }
        }
        for (DeferredArrivalAdd add : state.deferredAdds.values()) {
            CubicEvents.arriveWhenReady(add.source(), add.player(), add.level(), add.x(), add.z(), add.view());
        }
        reconcileAfterCubicArrive(level);
    }

    private static void reconcileAfterCubicArrive(ServerLevel level) {
        if (ACTIVE_HANDOFFS.isEmpty()) {
            return;
        }
        List<Map.Entry<ServerPlayer, RespawnHandoff>> snapshot = new ArrayList<>();
        synchronized (ACTIVE_HANDOFFS) {
            for (Map.Entry<ServerPlayer, RespawnHandoff> entry : ACTIVE_HANDOFFS.entrySet()) {
                if (entry.getValue().axis == level) {
                    snapshot.add(Map.entry(entry.getKey(), entry.getValue()));
                }
            }
        }
        for (Map.Entry<ServerPlayer, RespawnHandoff> entry : snapshot) {
            ServerPlayer player = entry.getKey();
            RespawnHandoff handoff = entry.getValue();
            if (CubicEvents.arrivalPending(player)) {
                continue;
            }
            // A timed-out sky hold has no ground to release the player onto. Retry the original
            // destination after iteration, preserving the hold until landing or explicit cancellation.
            if (handoff.held && !handoff.attemptedLanding && !isHandoffCancelled(player, handoff)) {
                CubicEvents.arriveWhenReady(handoff.source, player, level, handoff.targetX, handoff.targetZ, null);
                continue;
            }
            if (ACTIVE_HANDOFFS.remove(player, handoff)) {
                handoff.cancelled = true;
                if (player.hasDisconnected()) {
                    AxisHold.suspendForDisconnect(player);
                } else {
                    AxisHold.release(player);
                }
            }
        }
    }

    /**
     * Belt-and-suspenders guard before {@code CubicEvents.arrive} runs: cancels an entry in Chunks3's
     * {@code ARRIVALS} list (releasing its {@code ArrivalHold} immediately via {@link CubicEvents#cancelArrival})
     * ONLY when it is the exact arrival queued by Axis (matched by {@link CommandSourceStack} identity, F2)
     * and the handoff was cancelled by death, removal/disconnect, level change, or movement/teleport (Y3/F3).
     * If a newer non-Axis arrival replaced ours for the same player, drops our stale marker and releases hold
     * flags without touching the newer arrival.
     */
    public static void pruneCancelledHandoffs(ServerLevel level, List<?> arrivals) {
        if (ACTIVE_HANDOFFS.isEmpty() || arrivals.isEmpty()) {
            return;
        }
        MinecraftServer owningServer = level.getServer();
        List<Map.Entry<ServerPlayer, RespawnHandoff>> toCancel = null;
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
                handoff.cancelled = true;
                AxisHold.release(player);
                continue;
            }
            if (isHandoffCancelled(player, handoff)) {
                if (toCancel == null) toCancel = new ArrayList<>(4);
                toCancel.add(Map.entry(player, handoff));
            }
        }
        if (toCancel != null) {
            for (Map.Entry<ServerPlayer, RespawnHandoff> item : toCancel) {
                ServerPlayer player = item.getKey();
                RespawnHandoff handoff = item.getValue();
                if (ACTIVE_HANDOFFS.remove(player, handoff)) {
                    handoff.cancelled = true;
                    removeArrivalEntry(player, handoff.source);
                    if (player.hasDisconnected()) {
                        AxisHold.suspendForDisconnect(player);
                    } else {
                        AxisHold.release(player);
                    }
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
                RespawnFrame frame = findRespawnFrame(player);
                if (frame != null) {
                    frame.deferred = null;
                }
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

        Vec3 landing = resolveSafeOverworldSpawn(axis, sx, sz, player);
        if (landing != null) {
            RespawnFrame frame = findRespawnFrame(player);
            if (frame != null) {
                frame.deferred = null;
            }
            return new DimensionTransition(axis, landing, Vec3.ZERO, yaw, 0.0F, missingRespawnBlock, postTransition);
        }

        // N2 + X3 + Y3: Bounded loaded-only scan found no verified spot, so the real surface is not known yet. Reuse the
        // exact same sky hold + unchanged CubicEvents.arriveWhenReady path as a first login: the player waits in clear air
        // above the Overworld band (never inside blocks), held without gravity and invulnerable until the arrival lands them.
        Vec3 holdPos = AxisWorlds.skyHoldPosition(axis, sx, sz, player);
        DeferredRespawn deferred = new DeferredRespawn(axis, holdPos, sx, sz);
        RespawnFrame frame = findRespawnFrame(player);
        if (frame != null) {
            frame.deferred = deferred;
        }
        DimensionTransition.PostDimensionTransition wrapped = postTransition.then(entity -> {
            if (frame != null && frame.deferred == deferred) {
                frame.deferred = null;
            }
            if ((frame == null || !frame.redirected)
                    && entity instanceof ServerPlayer sp
                    && sp.level() == deferred.axis()
                    && sp.position().distanceToSqr(deferred.holdPos()) <= 1.0E-4) {
                queueHandoff(sp, deferred.axis(), deferred.sx(), deferred.sz(), true, false);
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
        return resolveSafeOverworldSpawn(axis, x, z, PLAYER_HALF_WIDTH, PLAYER_HEIGHT);
    }

    @Nullable
    public static Vec3 resolveSafeOverworldSpawn(ServerLevel axis, int x, int z, @Nullable ServerPlayer player) {
        return resolveSafeOverworldSpawn(axis, x, z, playerHalfWidth(player), playerHeight(player));
    }

    @Nullable
    public static Vec3 resolveSafeOverworldSpawn(
            ServerLevel axis, int x, int z, double halfWidth, double height) {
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
                cubes, x, z, scanStart, loadedMinSupportY, loadedMaxSupportY, halfWidth, height, budget);
        if (fast != null || budget.isExhausted()) {
            return fast;
        }

        // 2. Scan already-loaded cubes straight up the center column through Overworld ceiling + Y=320.
        int topHaloOffset = Mth.floor(height - 1.0E-7) + 1;
        int maxAllowedSupportY = AxisBands.UPPER_TRANSITION_MAX_Y - topHaloOffset - 1;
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
            int maxSupportY = Math.min(maxAllowedSupportY, ((cy + 1) << 4) - 1);
            Vec3 above = findSafeLoadedInColumn(
                    cubes, x, z, minSupportY, maxSupportY, halfWidth, height, budget);
            if (above != null) {
                return above;
            }
        }

        return null;
    }

    /**
     * Collision-shape + default player-AABB ({@code 0.6 x 1.8}) landing verifier (Y6/Z5), touching ONLY already-loaded cubes.
     */
    @Nullable
    public static Vec3 verifySafeLanding(ServerCubeWorld cubes, int x, int supportY, int z) {
        return verifySafeLanding(cubes, x, supportY, z, PLAYER_HALF_WIDTH, PLAYER_HEIGHT, null);
    }

    /**
     * Collision-shape + scaled player-AABB landing verifier, touching ONLY already-loaded cubes.
     */
    @Nullable
    public static Vec3 verifySafeLanding(
            ServerCubeWorld cubes, int x, int supportY, int z, double halfWidth, double height) {
        return verifySafeLanding(cubes, x, supportY, z, halfWidth, height, null);
    }

    @Nullable
    private static Vec3 verifySafeLanding(
            ServerCubeWorld cubes,
            int x,
            int supportY,
            int z,
            double halfWidth,
            double height,
            @Nullable CubeLookupBudget budget) {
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
                x + 0.5 - halfWidth, standY - 1.0E-3, z + 0.5 - halfWidth,
                x + 0.5 + halfWidth, standY + 1.0E-6, z + 0.5 + halfWidth);
        if (!Shapes.joinIsNotEmpty(supportShape.move(x, supportY, z), Shapes.create(footSlice), BooleanOp.AND)) {
            return null;
        }
        if (!isPlayerBoxClear(cubes, loadedView, x + 0.5, standY, z + 0.5, halfWidth, height, budget)) {
            return null;
        }
        return new Vec3(x + 0.5, standY, z + 0.5);
    }

    /**
     * Checks whether the default player {@code 0.6 x 1.8} AABB centered horizontally at {@code (cx, standY, cz)}
     * is completely clear of collisions (including protruding neighbour shapes in the 1-block halo such as
     * fences/walls below carpet or beside the player), fluids, hazards, and unloaded cubes.
     */
    public static boolean isPlayerBoxClear(ServerCubeWorld cubes, double cx, double standY, double cz) {
        return isPlayerBoxClear(
                cubes, loadedBlockGetter(cubes, null), cx, standY, cz, PLAYER_HALF_WIDTH, PLAYER_HEIGHT, null);
    }

    /**
     * Checks whether a player AABB with dimensions {@code (2 * halfWidth) x height} centered horizontally at
     * {@code (cx, standY, cz)} is completely clear of collisions (including the 1-block halo), fluids, hazards,
     * and unloaded cubes.
     */
    public static boolean isPlayerBoxClear(
            ServerCubeWorld cubes, double cx, double standY, double cz, double halfWidth, double height) {
        return isPlayerBoxClear(
                cubes, loadedBlockGetter(cubes, null), cx, standY, cz, halfWidth, height, null);
    }

    private static boolean isPlayerBoxClear(
            ServerCubeWorld cubes,
            BlockGetter loadedView,
            double cx,
            double standY,
            double cz,
            double halfWidth,
            double height,
            @Nullable CubeLookupBudget budget) {
        AABB playerBox = new AABB(
                cx - halfWidth, standY, cz - halfWidth,
                cx + halfWidth, standY + height, cz + halfWidth);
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
            double halfWidth,
            double height,
            CubeLookupBudget budget) {
        Vec3 center = findSafeLoadedInColumn(
                cubes, x, z, scanStart, loadedMaxSupportY, halfWidth, height, budget);
        if (center != null || budget.isExhausted()) return center;
        if (scanStart > loadedMinSupportY) {
            center = findSafeLoadedInColumn(
                    cubes, x, z, loadedMinSupportY, scanStart - 1, halfWidth, height, budget);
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
                            cubes, bx, bz, scanStart, loadedMaxSupportY, halfWidth, height, budget);
                    if (nearby == null && scanStart > loadedMinSupportY && !budget.isExhausted()) {
                        nearby = findSafeLoadedInColumn(
                                cubes, bx, bz, loadedMinSupportY, scanStart - 1, halfWidth, height, budget);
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
            double halfWidth,
            double height,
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
            Vec3 verified = verifySafeLanding(cubes, x, sy, z, halfWidth, height, budget);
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
