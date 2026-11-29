package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.chunks3.Cube;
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
 * Explicit respawn routing for Axis Mundi worlds (N2, X3, Y3, Y6/Z5).
 *
 * <ul>
 *   <li>Respects beds in Overworld/transition bands and respawn anchors in the Nether band.</li>
 *   <li>Bounded synchronous world-spawn scan checks ONLY already-loaded cubes (zero {@code loadNow} calls),
 *       counting actual cube lookups ({@value #MAX_SYNC_CUBE_CHECKS}) and elapsed wall-clock time
 *       ({@value #SYNC_BUDGET_MS} ms), verifying every candidate against real collision shapes and the
 *       player's {@code 0.6 x 1.8} bounding box including protruding neighbour shapes (fences under carpet,
 *       walls, fences beside the player).</li>
 *   <li>When the bounded scan finds no verified spot, hands the respawned player to the existing unchanged
 *       {@link CubicEvents#arriveWhenReady} path with zero custom player flags, cancelling the handoff
 *       (no move) if the player dies, is removed, changes level, or is teleported before arrival fires.</li>
 * </ul>
 */
public final class AxisRespawn {
    private static final int NEARBY_SEARCH_RADIUS = 16;
    /** Hard cap on actual cube lookups during synchronous respawn search (X3). */
    private static final int MAX_SYNC_CUBE_CHECKS = 64;
    /** Hard cap on elapsed wall-clock time for synchronous respawn search (well under 250ms). */
    private static final long SYNC_BUDGET_MS = 150L;
    private static final long SYNC_BUDGET_NANOS = TimeUnit.MILLISECONDS.toNanos(SYNC_BUDGET_MS);

    /** Player bounding box dimensions used for collision-shape landing verification (0.6 x 1.8). */
    public static final double PLAYER_HALF_WIDTH = 0.3;
    public static final double PLAYER_HEIGHT = 1.8;

    /** Transient single-call handoff from {@code findRespawnPositionAndUseSpawnBlock} to {@code PlayerList.respawn} RETURN. */
    private static final ThreadLocal<int[]> DEFERRED_RESPAWN_XZ = new ThreadLocal<>();

    /** True while {@code CubicEvents.arrive} is running on the server thread (so its own teleport isn't treated as external /tp). */
    private static final ThreadLocal<Boolean> IN_CUBIC_ARRIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** Tracks active Axis respawn handoffs in {@code CubicEvents.ARRIVALS} for Y3 cancellation (zero flags on player). */
    private static final Map<ServerPlayer, RespawnHandoff> ACTIVE_HANDOFFS =
            Collections.synchronizedMap(new IdentityHashMap<>());

    @Nullable
    private static volatile Method arrivalPlayerAccessor;

    private static final class RespawnHandoff {
        final ServerLevel axis;
        final double holdX;
        final double holdZ;
        volatile boolean cancelled;

        RespawnHandoff(ServerLevel axis, double holdX, double holdZ) {
            this.axis = axis;
            this.holdX = holdX;
            this.holdZ = holdZ;
        }
    }

    private AxisRespawn() {}

    /** Clears any stale thread-local marker at {@code PlayerList.respawn} HEAD. */
    public static void beginRespawn() {
        DEFERRED_RESPAWN_XZ.remove();
    }

    /**
     * Invoked at {@code PlayerList.respawn} RETURN: if this respawn took the holding path, hands the
     * newly created player to the unchanged {@link CubicEvents#arriveWhenReady} and tracks the handoff
     * for Y3 cancellation (death, removal, level change, or teleport before arrival fires).
     */
    public static void finishDeferredRespawn(@Nullable ServerPlayer respawned) {
        int[] xz = DEFERRED_RESPAWN_XZ.get();
        DEFERRED_RESPAWN_XZ.remove();
        if (xz == null || respawned == null || respawned.isRemoved()) {
            return;
        }
        if (respawned.level() instanceof ServerLevel axis && AxisWorlds.isAxisWorld(axis)) {
            queueHandoff(respawned, axis, xz[0], xz[1]);
        }
    }

    private static void queueHandoff(ServerPlayer player, ServerLevel axis, int sx, int sz) {
        ACTIVE_HANDOFFS.put(player, new RespawnHandoff(axis, player.getX(), player.getZ()));
        CubicEvents.arriveWhenReady(player.createCommandSourceStack(), player, sx, sz, null);
    }

    /** Marks any active Axis respawn handoff as cancelled when an external teleport (/tp, command, plugin) occurs (Y3). */
    public static void onPlayerTeleported(ServerPlayer player) {
        if (Boolean.TRUE.equals(IN_CUBIC_ARRIVE.get())) {
            return;
        }
        RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
        if (handoff != null) {
            handoff.cancelled = true;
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

    /** Test/diagnostic visibility: whether {@code player} has an uncancelled Axis respawn handoff active. */
    public static boolean hasActiveHandoff(ServerPlayer player) {
        RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
        return handoff != null && !isHandoffCancelled(player, handoff);
    }

    /** Marks entry into {@code CubicEvents.arrive} on the server thread. */
    public static void beginCubicArrive() {
        IN_CUBIC_ARRIVE.set(Boolean.TRUE);
    }

    /** Marks exit from {@code CubicEvents.arrive} on the server thread. */
    public static void endCubicArrive() {
        IN_CUBIC_ARRIVE.set(Boolean.FALSE);
    }

    /**
     * Invoked at {@code CubicEvents.arrive} HEAD: removes any Axis respawn handoff from Chunks3's
     * {@code ARRIVALS} list if the player died, was removed/disconnected, changed level, or was
     * teleported before arrival fired (Y3 — no move happens).
     */
    public static void pruneCancelledHandoffs(List<?> arrivals) {
        if (ACTIVE_HANDOFFS.isEmpty() || arrivals.isEmpty()) {
            return;
        }
        for (int i = arrivals.size() - 1; i >= 0; i--) {
            ServerPlayer player = extractArrivalPlayer(arrivals.get(i));
            if (player == null) continue;
            RespawnHandoff handoff = ACTIVE_HANDOFFS.get(player);
            if (handoff == null) continue;
            if (isHandoffCancelled(player, handoff)) {
                arrivals.remove(i);
                ACTIVE_HANDOFFS.remove(player);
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
        return (dx * dx + dz * dz) > 4.0;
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

        // N2 + X3 + Y3: Bounded loaded-only scan found no verified spot. Reuse the exact same
        // holding position + unchanged CubicEvents.arriveWhenReady path as first login (zero player flags).
        Vec3 holdPos = AxisWorlds.computeHoldingPosition(axis.getServer(), axis);
        DEFERRED_RESPAWN_XZ.set(new int[]{sx, sz});
        DimensionTransition.PostDimensionTransition wrapped = postTransition.then(entity -> {
            if (entity instanceof ServerPlayer sp && sp.level() instanceof ServerLevel sl && AxisWorlds.isAxisWorld(sl)) {
                DEFERRED_RESPAWN_XZ.remove();
                queueHandoff(sp, sl, sx, sz);
            }
        });
        return new DimensionTransition(axis, holdPos, Vec3.ZERO, yaw, 0.0F, missingRespawnBlock, wrapped);
    }

    /**
     * Bounded synchronous Overworld spawn search over ALREADY-LOADED cubes ONLY (zero {@code loadNow} calls).
     *
     * <p>Counts every actual cube lookup against {@value #MAX_SYNC_CUBE_CHECKS} and bounds wall-clock time
     * to {@value #SYNC_BUDGET_MS} ms. Verifies every candidate via {@link #verifySafeLanding} (collision shapes
     * + {@code 0.6 x 1.8} player AABB including protruding neighbour shapes). Returns {@code null} when no
     * verified spot is found in already-loaded cubes.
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
            Cube cube = lookupCubeCounted(cubes, x, cy << 4, z, cubeChecks);
            if (cube == null) {
                continue;
            }
            int minSupportY = Math.max(AxisBands.OVERWORLD_MIN_Y, (cy << 4) - 1);
            int maxSupportY = Math.min(AxisBands.UPPER_TRANSITION_MAX_Y - 3, ((cy + 1) << 4) - 1);
            Vec3 above = findSafeLoadedInColumn(cubes, x, z, minSupportY, maxSupportY, cubeChecks, deadlineNanos);
            if (above != null) {
                return above;
            }
        }

        return null;
    }

    /**
     * Collision-shape + player-AABB ({@code 0.6 x 1.8}) landing verifier (Y6/Z5), touching ONLY already-loaded cubes:
     * <ul>
     *   <li>Support: {@code (x, supportY, z)} is loaded, non-fluid, non-hazard, and its collision shape has a
     *       non-empty top face contacting the player's {@code 0.6 x 0.6} footprint (wall signs have empty
     *       collision shapes and are rejected; carpet, snow layers, and slabs use their exact collision height).</li>
     *   <li>Clearance: every block overlapping the player AABB {@code [x+0.2, standY, z+0.2] .. [x+0.8, standY+1.8, z+0.8]}
     *       is loaded, non-void, non-fluid, non-hazard, and collision-free — AND every neighbouring block in the
     *       1-block surrounding halo (including {@code by = minBy - 1} beneath feet, e.g. a {@code 1.5}-tall fence
     *       or wall under carpet, or fences/walls beside the player) is checked for collision shapes protruding
     *       into the player AABB.</li>
     * </ul>
     */
    @Nullable
    public static Vec3 verifySafeLanding(ServerCubeWorld cubes, int x, int supportY, int z) {
        BlockState supportState = loadedState(cubes, x, supportY, z);
        if (supportState == null || !supportState.getFluidState().isEmpty() || isHazardBlock(supportState)) {
            return null;
        }
        BlockGetter loadedView = loadedBlockGetter(cubes);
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
        if (!isPlayerBoxClear(cubes, loadedView, x + 0.5, standY, z + 0.5)) {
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
        return isPlayerBoxClear(cubes, loadedBlockGetter(cubes), cx, standY, cz);
    }

    private static boolean isPlayerBoxClear(
            ServerCubeWorld cubes, BlockGetter loadedView, double cx, double standY, double cz) {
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

        // Scan the player AABB plus a 1-block halo in all directions to catch tall/protruding neighbour
        // collision shapes (e.g., 1.5-block fences/walls beneath carpet at by = minBy - 1, or side walls/fences).
        for (int by = minBy - 1; by <= maxBy + 1; by++) {
            for (int bz = minBz - 1; bz <= maxBz + 1; bz++) {
                for (int bx = minBx - 1; bx <= maxBx + 1; bx++) {
                    boolean insideBox = bx >= minBx && bx <= maxBx
                            && by >= minBy && by <= maxBy
                            && bz >= minBz && bz <= maxBz;
                    boolean directlyBelow = by == minBy - 1
                            && bx >= minBx && bx <= maxBx
                            && bz >= minBz && bz <= maxBz;
                    BlockState state = loadedState(cubes, bx, by, bz);
                    if (state == null) {
                        if (insideBox || directlyBelow) {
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
    private static BlockState loadedState(ServerCubeWorld cubes, int x, int y, int z) {
        Cube cube = cubes.cubeAtBlock(x, y, z);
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

    private static BlockGetter loadedBlockGetter(ServerCubeWorld cubes) {
        Level level = cubes.level();
        int minBuild = level.getMinBuildHeight();
        int height = level.getHeight();
        return new BlockGetter() {
            @Override
            public @Nullable BlockEntity getBlockEntity(BlockPos pos) { return null; }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                BlockState state = loadedState(cubes, pos.getX(), pos.getY(), pos.getZ());
                return state != null ? state : Blocks.VOID_AIR.defaultBlockState();
            }

            @Override
            public FluidState getFluidState(BlockPos pos) {
                BlockState state = loadedState(cubes, pos.getX(), pos.getY(), pos.getZ());
                return state != null ? state.getFluidState() : Fluids.EMPTY.defaultFluidState();
            }

            @Override
            public int getHeight() { return height; }

            @Override
            public int getMinBuildHeight() { return minBuild; }
        };
    }

    @Nullable
    private static Cube lookupCubeCounted(ServerCubeWorld cubes, int x, int y, int z, int[] cubeChecks) {
        cubeChecks[0]++;
        return cubes.cubeAtBlock(x, y, z);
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
        Vec3 center = findSafeLoadedInColumn(cubes, x, z, scanStart, loadedMaxSupportY, cubeChecks, deadlineNanos);
        if (center != null) return center;
        if (scanStart > loadedMinSupportY) {
            center = findSafeLoadedInColumn(cubes, x, z, loadedMinSupportY, scanStart - 1, cubeChecks, deadlineNanos);
            if (center != null) return center;
        }
        for (int r = 1; r <= NEARBY_SEARCH_RADIUS; r++) {
            if (cubeChecks[0] >= MAX_SYNC_CUBE_CHECKS || System.nanoTime() >= deadlineNanos) {
                return null;
            }
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    if (cubeChecks[0] >= MAX_SYNC_CUBE_CHECKS || System.nanoTime() >= deadlineNanos) {
                        return null;
                    }
                    int bx = x + dx;
                    int bz = z + dz;
                    Vec3 nearby = findSafeLoadedInColumn(
                            cubes, bx, bz, scanStart, loadedMaxSupportY, cubeChecks, deadlineNanos);
                    if (nearby == null && scanStart > loadedMinSupportY
                            && cubeChecks[0] < MAX_SYNC_CUBE_CHECKS && System.nanoTime() < deadlineNanos) {
                        nearby = findSafeLoadedInColumn(
                                cubes, bx, bz, loadedMinSupportY, scanStart - 1, cubeChecks, deadlineNanos);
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
            int[] cubeChecks,
            long deadlineNanos) {
        int lx = x & 15;
        int lz = z & 15;
        int cachedCy = Integer.MIN_VALUE;
        Cube cachedCube = null;
        for (int sy = minSupportY; sy <= maxSupportY; sy++) {
            int cy = sy >> 4;
            if (cy != cachedCy) {
                if (cubeChecks[0] >= MAX_SYNC_CUBE_CHECKS || System.nanoTime() >= deadlineNanos) {
                    return null;
                }
                cachedCy = cy;
                cachedCube = lookupCubeCounted(cubes, x, sy, z, cubeChecks);
            }
            if (cachedCube == null) {
                sy = ((cy + 1) << 4) - 1;
                continue;
            }
            BlockState supportState = cachedCube.section.getBlockState(lx, sy & 15, lz);
            if (supportState.isAir() || supportState.is(Blocks.VOID_AIR)) {
                continue;
            }
            Vec3 verified = verifySafeLanding(cubes, x, sy, z);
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
