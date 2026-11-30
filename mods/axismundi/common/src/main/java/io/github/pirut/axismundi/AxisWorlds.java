package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import java.util.concurrent.TimeUnit;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.WeakHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import java.util.IdentityHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import java.util.Set;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;

/**
 * Shared preset detection, source-level accessors, and server lifecycle routing for Axis Mundi.
 *
 * <p>Everything is strictly gated on {@link #isAxis(MinecraftServer)}, which checks for the
 * {@code axismundi:world} level stem declared only inside the {@code axismundi:axis_mundi} world preset.
 * Non-Axis worlds (Default, Flat, Earth Platform, etc.) are completely untouched.
 */
public final class AxisWorlds {
    public static final ResourceLocation WORLD_ID = ResourceLocation.fromNamespaceAndPath(AxisMundi.MOD_ID, "world");
    public static final ResourceKey<Level> WORLD = ResourceKey.create(Registries.DIMENSION, WORLD_ID);
    public static final ResourceKey<LevelStem> STEM = ResourceKey.create(Registries.LEVEL_STEM, WORLD_ID);
    public static final ResourceKey<WorldPreset> PRESET = ResourceKey.create(
            Registries.WORLD_PRESET, ResourceLocation.fromNamespaceAndPath(AxisMundi.MOD_ID, "axis_mundi"));

    /** Player tag persisted once a player has completed first arrival in {@code axismundi:world}. */
    public static final String ARRIVED_TAG = "axismundi.arrived";

    private static final Map<MinecraftServer, Boolean> AXIS_SERVER_CACHE =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private static final Map<MinecraftServer, SourceLayerExtractor> EXTRACTORS =
            Collections.synchronizedMap(new IdentityHashMap<>());
    /** Vertical proximity (2 cubes = 32 blocks) to a band boundary that triggers next-band prefetching (S10). */
    private static final int BAND_BOUNDARY_PREFETCH_BLOCKS = 32;
    public static final AxisBands.Band[] SOURCE_BANDS = {
        AxisBands.Band.NETHER, AxisBands.Band.OVERWORLD, AxisBands.Band.END
    };
    /** {@link DerivedLevelData} instances belonging to {@code axismundi:world}, so {@code setSpawn} writes through. */
    private static final Set<DerivedLevelData> AXIS_LEVEL_DATA =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    /** Single overall shutdown deadline (10s total) for Axis's own drain (source extractor + prefetch). */
    private static final Map<MinecraftServer, Long> SHUTDOWN_DEADLINES =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private static final long SHUTDOWN_TOTAL_BUDGET_NANOS = TimeUnit.SECONDS.toNanos(10);

    private AxisWorlds() {}

    /** True iff this server's save was created with the Axis Mundi world preset. */
    public static boolean isAxis(@Nullable MinecraftServer server) {
        if (server == null) return false;
        Boolean cached = AXIS_SERVER_CACHE.get(server);
        if (cached != null) return cached;
        boolean axis = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).containsKey(STEM);
        AXIS_SERVER_CACHE.put(server, axis);
        return axis;
    }

    /** True iff {@code level} is the {@code axismundi:world} cubic dimension. */
    public static boolean isAxisWorld(@Nullable Level level) {
        return level != null && WORLD.equals(level.dimension());
    }

    /** True iff {@code level} is one of the hidden vanilla source levels of an Axis Mundi save. */
    public static boolean isHiddenSourceLevel(@Nullable Level level) {
        if (!(level instanceof ServerLevel serverLevel) || !isAxis(serverLevel.getServer())) return false;
        ResourceKey<Level> dim = level.dimension();
        return Level.OVERWORLD.equals(dim) || Level.NETHER.equals(dim) || Level.END.equals(dim);
    }

    @Nullable
    public static ServerLevel world(@Nullable MinecraftServer server) {
        if (!isAxis(server)) return null;
        ServerLevel axis = server.getLevel(WORLD);
        if (axis != null) {
            registerAxisLevel(axis);
        }
        return axis;
    }

    /** Registers {@code axismundi:world}'s {@link DerivedLevelData} so {@code setSpawn} persists to overworld data. */
    public static void registerAxisLevel(ServerLevel axisLevel) {
        if (axisLevel != null && isAxisWorld(axisLevel)
                && axisLevel.getLevelData() instanceof DerivedLevelData derived) {
            AXIS_LEVEL_DATA.add(derived);
        }
    }

    /** Whether {@code data} is the {@link DerivedLevelData} backing an {@code axismundi:world} level. */
    public static boolean isAxisLevelData(@Nullable DerivedLevelData data) {
        return data != null && AXIS_LEVEL_DATA.contains(data);
    }

    @Nullable
    public static ServerLevel sourceOverworld(@Nullable MinecraftServer server) {
        return isAxis(server) ? server.getLevel(Level.OVERWORLD) : null;
    }

    @Nullable
    public static ServerLevel sourceNether(@Nullable MinecraftServer server) {
        return isAxis(server) ? server.getLevel(Level.NETHER) : null;
    }

    @Nullable
    public static ServerLevel sourceEnd(@Nullable MinecraftServer server) {
        return isAxis(server) ? server.getLevel(Level.END) : null;
    }

    @Nullable
    public static ServerLevel sourceLevel(@Nullable MinecraftServer server, AxisBands.Band band) {
        if (!isAxis(server) || band == null || band.sourceDimension() == null) return null;
        return server.getLevel(band.sourceDimension());
    }

    @Nullable
    public static ServerLevel sourceLevel(@Nullable MinecraftServer server, ResourceKey<Level> sourceKey) {
        if (!isAxis(server) || sourceKey == null) return null;
        if (!Level.OVERWORLD.equals(sourceKey) && !Level.NETHER.equals(sourceKey) && !Level.END.equals(sourceKey)) {
            return null;
        }
        return server.getLevel(sourceKey);
    }

    @Nullable
    public static AxisGenerator generator(@Nullable MinecraftServer server) {
        ServerLevel axis = world(server);
        if (axis == null) return null;
        if (CubicLevel.of(axis) instanceof ServerCubeWorld cubes && cubes.generator() instanceof AxisGenerator gen) {
            return gen;
        }
        return null;
    }

    public static void registerExtractor(MinecraftServer server, SourceLayerExtractor extractor) {
        EXTRACTORS.put(server, extractor);
    }

    @Nullable
    public static SourceLayerExtractor extractor(@Nullable MinecraftServer server) {
        if (server == null) return null;
        SourceLayerExtractor direct = EXTRACTORS.get(server);
        if (direct != null) return direct;
        AxisGenerator gen = generator(server);
        return gen != null ? gen.extractor() : null;
    }

    /**
     * Called before {@code createLevels()} / {@code prepareLevels()} on server start.
     * Ensures the hidden source Overworld never loads spawn chunks or searches for a spawn spot.
     */
    public static void prepareSpawnRules(MinecraftServer server) {
        if (!isAxis(server)) return;
        GameRules rules = server.getWorldData().getGameRules();
        rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(0, null);
        if (!server.getWorldData().overworldData().isInitialized()) {
            rules.getRule(GameRules.RULE_SPAWN_RADIUS).set(0, null);
        }
    }

    /**
     * Replaces vanilla {@code MinecraftServer.setInitialSpawn} on Axis Mundi worlds.
     * Computes the exact vanilla Overworld climate spawn XZ without calling
     * {@code PlayerRespawnLogic.getSpawnPosInChunk}, preventing any FULL chunk promotion in the source Overworld.
     */
    public static void initializeOverworldSpawn(ServerLevel overworld, ServerLevelData levelData) {
        BlockPos found = overworld.getChunkSource().randomState().sampler().findSpawnPosition();
        BlockPos spawn = new BlockPos(found.getX(), 64, found.getZ());
        levelData.setSpawn(spawn, 0.0F);
        AxisMundi.LOGGER.info("Axis Mundi initial Overworld spawn XZ pinned to ({}, {}) with zero source chunk loads",
                spawn.getX(), spawn.getZ());
    }

    /** Y of the sky hold: just above the Overworld band, where the source terrain ends at {@code 319}. */
    public static final int SKY_HOLD_Y = AxisBands.UPPER_TRANSITION_MIN_Y + 2;

    /** Guaranteed-clear fallback Y strictly above {@link CubeWorld#MAX_Y}, where blocks cannot exist. */
    public static final int SAFE_CEILING_HOLD_Y = CubeWorld.MAX_Y + 2;

    /** Vertical scan span in {@link AxisBands.Band#ABOVE_WORLD} before using {@link #SAFE_CEILING_HOLD_Y}. */
    private static final int ABOVE_WORLD_SCAN_HEIGHT = 64;

    /** Default bounded deadline for sky-hold cube reads before falling back to {@link #SAFE_CEILING_HOLD_Y}. */
    private static final long DEFAULT_SKY_HOLD_LOAD_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(2);
    private static final long STALLED_CUBE_COOLDOWN_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static volatile long skyHoldLoadTimeoutNanos = DEFAULT_SKY_HOLD_LOAD_TIMEOUT_NANOS;
    private static final ThreadLocal<Long> SKY_HOLD_LOAD_DEADLINE_NANOS = new ThreadLocal<>();
    /**
     * Tracks cube keys whose synchronous {@code loadAllNow} timed out during {@link #skyHoldPosition}, keyed weakly
     * by {@link ServerCubeWorld}, so a second sky-hold lookup (e.g. login or respawn second pass) never starts a
     * duplicate worker read for the same stalled cube while the original read is still in flight.
     */
    private static final Map<ServerCubeWorld, Long2LongOpenHashMap> STALLED_SKY_HOLD_CUBES =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Package-private test hook configuring the sky-hold cube read timeout (nanoseconds). */
    static void setSkyHoldLoadTimeoutNanosForTest(long timeoutNanos) {
        skyHoldLoadTimeoutNanos = timeoutNanos > 0L ? timeoutNanos : DEFAULT_SKY_HOLD_LOAD_TIMEOUT_NANOS;
    }

    /** Package-private test hook restoring the default sky-hold cube read timeout and clearing stalled-cube cache. */
    static void resetSkyHoldLoadTimeoutNanosForTest() {
        skyHoldLoadTimeoutNanos = DEFAULT_SKY_HOLD_LOAD_TIMEOUT_NANOS;
        STALLED_SKY_HOLD_CUBES.clear();
    }

    /** Whether a bounded sky-hold cube read deadline is currently active on this thread. */
    public static boolean hasSkyHoldLoadDeadline() {
        return SKY_HOLD_LOAD_DEADLINE_NANOS.get() != null;
    }

    /** Remaining nanoseconds before the active {@link #skyHoldPosition} deadline expires, or {@link Long#MAX_VALUE}. */
    public static long remainingSkyHoldLoadNanos() {
        Long deadline = SKY_HOLD_LOAD_DEADLINE_NANOS.get();
        if (deadline == null) {
            return Long.MAX_VALUE;
        }
        return Math.max(0L, deadline - System.nanoTime());
    }

    /** Whether an active sky-hold cube read on this thread has exceeded its bounded deadline. */
    public static boolean isSkyHoldLoadTimedOut() {
        Long deadline = SKY_HOLD_LOAD_DEADLINE_NANOS.get();
        return deadline != null && System.nanoTime() >= deadline;
    }

    private static boolean isSkyHoldCubeStalled(ServerCubeWorld cubes, long key) {
        Long2LongOpenHashMap stalled = STALLED_SKY_HOLD_CUBES.get(cubes);
        if (stalled == null) {
            return false;
        }
        synchronized (stalled) {
            if (!stalled.containsKey(key)) {
                return false;
            }
            if (System.nanoTime() < stalled.get(key)) {
                return true;
            }
            stalled.remove(key);
            return false;
        }
    }

    private static void clearSkyHoldCubeStalled(ServerCubeWorld cubes, long key) {
        Long2LongOpenHashMap stalled = STALLED_SKY_HOLD_CUBES.get(cubes);
        if (stalled == null) {
            return;
        }
        synchronized (stalled) {
            stalled.remove(key);
        }
    }

    private static void markSkyHoldCubesStalled(ServerCubeWorld cubes, LongArrayList keys) {
        long expiresAt = System.nanoTime() + STALLED_CUBE_COOLDOWN_NANOS;
        Long2LongOpenHashMap stalled = STALLED_SKY_HOLD_CUBES.computeIfAbsent(cubes, k -> new Long2LongOpenHashMap());
        synchronized (stalled) {
            for (int i = 0; i < keys.size(); i++) {
                long key = keys.getLong(i);
                if (cubes.cube(key) == null) {
                    stalled.put(key, expiresAt);
                }
            }
        }
    }

    /** Where a waiting player is put, and whether that spot is the airborne {@linkplain AxisHold safe wait}. */
    record Hold(Vec3 pos, boolean sky) {}

    static Hold computeHold(ServerLevel axis) {
        return computeHold(axis, null);
    }

    /**
     * Computes where a first-time login (or a rejoin before the first arrival) waits for its landing. The real
     * surface is used when it is already known: when {@link AxisRespawn#resolveSafeOverworldSpawn} verifies a
     * landing in cubes that are already loaded (zero loads, bounded), the player is placed right there. Otherwise
     * (the normal cold login) the surface Y is not known: {@link AxisGenerator#surfaceY} falls back to a coarse
     * height estimate that can sit well inside the terrain, so the player waits in the sky hold instead.
     */
    static Hold computeHold(ServerLevel axis, @Nullable ServerPlayer player) {
        BlockPos spawn = axis.getSharedSpawnPos();
        Vec3 landing = AxisRespawn.resolveSafeOverworldSpawn(axis, spawn.getX(), spawn.getZ(), player);
        if (landing != null) {
            return new Hold(landing, false);
        }
        return new Hold(skyHoldPosition(axis, spawn.getX(), spawn.getZ(), player), true);
    }

    static Vec3 skyHoldPosition(ServerLevel axis, int sx, int sz) {
        return skyHoldPosition(axis, sx, sz, null);
    }

    /**
     * Computes a verified-clear sky hold above block column {@code (sx, sz)} sized for {@code player}
     * (honoring {@code Attributes.SCALE} when {@code player != null}).
     *
     * <p>Every candidate Y is checked against loaded <em>Axis</em> cubes (loading non-source Axis cubes on demand
     * within a bounded deadline so saved player builds in unloaded cubes are always detected, while never touching
     * the hidden Overworld, Nether, or End source levels). Starts at {@link #SKY_HOLD_Y} ({@code 322}) in
     * {@code UPPER_TRANSITION}, continues into {@code ABOVE_WORLD} if needed, and falls back to
     * {@link #SAFE_CEILING_HOLD_Y} above {@link CubeWorld#MAX_Y} where blocks cannot exist, so a player is never
     * placed in an unchecked cube, inside a saved build, or hung on a stalled cube read.
     */
    static Vec3 skyHoldPosition(ServerLevel axis, int sx, int sz, @Nullable ServerPlayer player) {
        if (!(CubicLevel.of(axis) instanceof ServerCubeWorld cubes)) {
            return new Vec3(sx + 0.5, SKY_HOLD_Y, sz + 0.5);
        }
        double halfWidth = AxisRespawn.playerHalfWidth(player);
        double height = AxisRespawn.playerHeight(player);
        int topHaloOffset = Mth.floor(height - 1.0E-7) + 1;

        Long previousDeadline = SKY_HOLD_LOAD_DEADLINE_NANOS.get();
        SKY_HOLD_LOAD_DEADLINE_NANOS.set(System.nanoTime() + skyHoldLoadTimeoutNanos);
        try {
            // 1. Scan Upper Transition [322 .. upperMaxY]: minBy-1 >= 321 (cube 20) and maxBy+1 <= 639 (cube 39),
            //    staying strictly inside UPPER_TRANSITION (zero source chunk loads).
            int upperMaxY = AxisBands.UPPER_TRANSITION_MAX_Y - topHaloOffset;
            Vec3 inUpper = findVerifiedSkyHold(cubes, sx, sz, SKY_HOLD_Y, upperMaxY, halfWidth, height);
            if (inUpper != null) {
                return inUpper;
            }
            // 2. Skip End (cubes 40..55, never touch source End) and scan ABOVE_WORLD [897 .. aboveMaxY]:
            //    minBy-1 >= 896 (cube 56, pure air unless saved on disk, zero source chunk loads).
            int aboveMinY = AxisBands.END_MAX_Y + 2;
            int aboveMaxY = Math.min(CubeWorld.MAX_Y - topHaloOffset, aboveMinY + ABOVE_WORLD_SCAN_HEIGHT);
            Vec3 inAbove = findVerifiedSkyHold(cubes, sx, sz, aboveMinY, aboveMaxY, halfWidth, height);
            if (inAbove != null) {
                return inAbove;
            }
            // 3. Guaranteed-clear fallback strictly above CubeWorld.MAX_Y where blocks cannot exist.
            return new Vec3(sx + 0.5, SAFE_CEILING_HOLD_Y, sz + 0.5);
        } finally {
            if (previousDeadline != null) {
                SKY_HOLD_LOAD_DEADLINE_NANOS.set(previousDeadline);
            } else {
                SKY_HOLD_LOAD_DEADLINE_NANOS.remove();
            }
        }
    }

    @Nullable
    private static Vec3 findVerifiedSkyHold(
            ServerCubeWorld cubes,
            int sx,
            int sz,
            int minY,
            int maxY,
            double halfWidth,
            double height) {
        if (minY > maxY) {
            return null;
        }
        double cxCenter = sx + 0.5;
        double czCenter = sz + 0.5;
        int minCx = Mth.floor(cxCenter - halfWidth - 1.0) >> 4;
        int maxCx = Mth.floor(cxCenter + halfWidth - 1.0E-7 + 1.0) >> 4;
        int minCz = Mth.floor(czCenter - halfWidth - 1.0) >> 4;
        int maxCz = Mth.floor(czCenter + halfWidth - 1.0E-7 + 1.0) >> 4;
        int prevMinCy = Integer.MIN_VALUE;
        int prevMaxCy = Integer.MIN_VALUE;

        for (int y = minY; y <= maxY; y++) {
            int minCy = Mth.floor(y - 1.0) >> 4;
            int maxCy = Mth.floor(y + height - 1.0E-7 + 1.0) >> 4;
            if (minCy != prevMinCy || maxCy != prevMaxCy) {
                if (!ensureNonSourceAxisCubesLoaded(cubes, minCx, maxCx, minCy, maxCy, minCz, maxCz)) {
                    return null;
                }
                prevMinCy = minCy;
                prevMaxCy = maxCy;
            }
            if (AxisRespawn.isPlayerBoxClear(cubes, cxCenter, y, czCenter, halfWidth, height)) {
                return new Vec3(cxCenter, y, czCenter);
            }
        }
        return null;
    }

    private static boolean ensureNonSourceAxisCubesLoaded(
            ServerCubeWorld cubes, int minCx, int maxCx, int minCy, int maxCy, int minCz, int maxCz) {
        if (isSkyHoldLoadTimedOut()) {
            return false;
        }
        LongArrayList missing = null;
        for (int cy = minCy; cy <= maxCy; cy++) {
            if (AxisBands.ofCubeY(cy).isSourceLayer()) {
                return false;
            }
            for (int cz = minCz; cz <= maxCz; cz++) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    long key = CubeKey.pack(cx, cy, cz);
                    if (cubes.cube(key) == null) {
                        if (isSkyHoldCubeStalled(cubes, key)) {
                            return false;
                        }
                        if (missing == null) missing = new LongArrayList(8);
                        missing.add(key);
                    } else {
                        clearSkyHoldCubeStalled(cubes, key);
                    }
                }
            }
        }
        if (missing != null && !cubes.loadAllNow(missing.toLongArray())) {
            if (isSkyHoldLoadTimedOut()) {
                markSkyHoldCubesStalled(cubes, missing);
            }
            return false;
        }
        for (int cy = minCy; cy <= maxCy; cy++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    long key = CubeKey.pack(cx, cy, cz);
                    if (cubes.cube(key) == null) {
                        if (missing != null && isSkyHoldLoadTimedOut()) {
                            markSkyHoldCubesStalled(cubes, missing);
                        }
                        return false;
                    }
                    clearSkyHoldCubeStalled(cubes, key);
                }
            }
        }
        return true;
    }

    private static boolean hasSettled(ServerLevel axis, ServerPlayer player) {
        return player.getTags().contains(ARRIVED_TAG) || AxisHold.isSettled(axis, player.getUUID());
    }

    /** Whether a joining player still needs a safe wait and an arrival: new, never settled, or left mid-wait. */
    private static boolean needsHold(ServerLevel axis, ServerPlayer player, boolean firstLogin) {
        return firstLogin || !hasSettled(axis, player) || AxisHold.isHeld(player);
    }

    static void markArrived(ServerPlayer player) {
        if (player.level() instanceof ServerLevel axis && isAxisWorld(axis)) {
            AxisHold.markSettled(axis, player.getUUID());
            player.addTag(ARRIVED_TAG);
        }
    }

    /**
     * S5: Sets the first-login holding position in {@code axismundi:world} BEFORE {@code PlayerList.placeNewPlayer}
     * logs the login coordinates and sends the initial {@code ClientboundPlayerPositionPacket}, so the very first
     * position the client is told is already safe (never inside blocks) and a real client's teleport
     * acknowledgement confirms it. An airborne spot also starts the {@linkplain AxisHold safe wait}.
     */
    public static void prepareHoldingPosition(ServerPlayer player, boolean firstLogin) {
        MinecraftServer server = player.getServer();
        if (!isAxis(server)) return;
        ServerLevel axis = world(server);
        if (axis == null) return;
        if (needsHold(axis, player, firstLogin)) {
            Hold hold = computeHold(axis, player);
            player.moveTo(hold.pos().x, hold.pos().y, hold.pos().z, player.getYRot(), 0.0F);
            applyHold(player, hold);
        }
    }

    private static void applyHold(ServerPlayer player, Hold hold) {
        if (hold.sky()) {
            AxisHold.begin(player);
        } else {
            // A hold saved with a player who left mid-wait is no longer needed when the real surface is known.
            AxisHold.release(player);
        }
    }

    /**
     * Invoked at the end of {@code PlayerList.placeNewPlayer} when the server is running an Axis Mundi world.
     * First-time and mid-wait rejoining players are already positioned at their hold in {@code axismundi:world}
     * and enter the same unified handoff/arrival tracking as deferred respawns.
     */
    public static void onPlayerJoined(ServerPlayer player, boolean firstLogin) {
        MinecraftServer server = player.getServer();
        if (!isAxis(server)) return;
        ServerLevel axis = world(server);
        if (axis == null) return;
        if (needsHold(axis, player, firstLogin)) {
            BlockPos spawn = axis.getSharedSpawnPos();
            Hold hold = computeHold(axis, player);
            Vec3 pos = hold.pos();
            if (player.distanceToSqr(pos.x, pos.y, pos.z) > 0.01) {
                // S5 fallback: if invoked outside placeNewPlayer or moved before TAIL, sync through connection.
                if (player.connection != null) {
                    player.connection.teleport(pos.x, pos.y, pos.z, player.getYRot(), 0.0F);
                } else {
                    player.moveTo(pos.x, pos.y, pos.z, player.getYRot(), 0.0F);
                }
            }
            applyHold(player, hold);
            AxisRespawn.queueHandoff(player, axis, spawn.getX(), spawn.getZ(), hold.sky(), true);
        }
    }

    /**
     * Server-tick maintenance for Axis Mundi worlds: runs idle rolling-lease retention on
     * {@link SourceLayerExtractor} and clears any leftover prefetch queues when no players remain
     * in {@code axismundi:world}. Directional and next-band player prefetching runs via Chunks3's
     * {@link AxisGenerator#prepareAround} callback.
     */
    public static void tickPrefetch(MinecraftServer server) {
        if (!isAxis(server)) return;
        SourceLayerExtractor extractor = extractor(server);
        if (extractor == null || extractor.isClosed()) return;

        int tick = server.getTickCount();
        if ((tick % 20) == 0) {
            extractor.tickIdleRetention();
        }

        AxisGenerator gen = generator(server);
        if (gen != null) {
            gen.flushPlayerPrefetches();
        }
    }

    /**
     * N4: Interleaves per-player nearest-first column lists into a single deduplicated nearest-first
     * list per layer per tick so every player's closest columns precede farther columns and players
     * sharing a layer never overwrite each other's prefetch queues.
     */
    /**
     * N4: Plans one player's directional prefetch candidates (current column, forward centerline, and
     * leading frontier arc) ranked strictly by true squared distance ascending, breaking equal-distance
     * ties by forward alignment descending so closer arc columns always precede farther centerline entries.
     */
    public static List<ChunkPos> planPlayerPrefetch(
            int baseCx, int baseCz, double hx, double hz, int hRadius, boolean fast) {
        boolean hasHeading = Math.hypot(hx, hz) > 1.0E-4;
        if (!hasHeading) {
            return List.of(new ChunkPos(baseCx, baseCz));
        }
        LinkedHashSet<Long> seenOffsets = new LinkedHashSet<>();
        List<int[]> candidates = new ArrayList<>();
        seenOffsets.add(ChunkPos.asLong(0, 0));
        candidates.add(new int[]{0, 0, 0, 10_000});

        int centerlineMax = fast ? (hRadius + 5) : (hRadius + 3);
        for (int step = 1; step <= centerlineMax; step++) {
            int dx = (int) Math.round(hx * step);
            int dz = (int) Math.round(hz * step);
            if (seenOffsets.add(ChunkPos.asLong(dx, dz))) {
                int distSq = dx * dx + dz * dz;
                int align = distSq > 0 ? (int) Math.round(((dx * hx + dz * hz) / Math.sqrt(distSq)) * 1000.0) : 10_000;
                candidates.add(new int[]{dx, dz, distSq, align});
            }
        }

        int ringMin = hRadius;
        int ringMax = hRadius + (fast ? 2 : 1);
        for (int dz = -ringMax; dz <= ringMax; dz++) {
            for (int dx = -ringMax; dx <= ringMax; dx++) {
                int distSq = dx * dx + dz * dz;
                if (distSq < ringMin * ringMin || distSq > ringMax * ringMax) continue;
                double dist = Math.sqrt(distSq);
                double dot = (dx * hx + dz * hz) / dist;
                if (dot >= 0.35 && seenOffsets.add(ChunkPos.asLong(dx, dz))) {
                    int align = (int) Math.round(dot * 1000.0);
                    candidates.add(new int[]{dx, dz, distSq, align});
                }
            }
        }

        candidates.sort((a, b) -> {
            int cmp = Integer.compare(a[2], b[2]);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(b[3], a[3]);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a[0], b[0]);
            return cmp != 0 ? cmp : Integer.compare(a[1], b[1]);
        });

        List<ChunkPos> ordered = new ArrayList<>(candidates.size());
        for (int[] c : candidates) {
            ordered.add(new ChunkPos(baseCx + c[0], baseCz + c[1]));
        }
        return ordered;
    }

    public static List<ChunkPos> mergePrefetchPaths(List<List<ChunkPos>> perPlayerPaths) {
        if (perPlayerPaths.isEmpty()) return List.of();
        if (perPlayerPaths.size() == 1) return perPlayerPaths.get(0);
        int maxLen = 0;
        for (List<ChunkPos> path : perPlayerPaths) {
            if (path.size() > maxLen) maxLen = path.size();
        }
        LinkedHashSet<ChunkPos> merged = new LinkedHashSet<>(maxLen * perPlayerPaths.size());
        for (int i = 0; i < maxLen; i++) {
            for (List<ChunkPos> path : perPlayerPaths) {
                if (i < path.size()) {
                    merged.add(path.get(i));
                }
            }
        }
        return new ArrayList<>(merged);
    }

    /**
     * Returns adjacent source band(s) to pre-warm when a player at {@code blockY} with vertical velocity
     * {@code vy} (blocks/tick) is within ~2 cubes ({@value #BAND_BOUNDARY_PREFETCH_BLOCKS} blocks) of a
     * band boundary or climbing/descending toward one (S10).
     */
    public static List<AxisBands.Band> adjacentSourceBandsForPrefetch(int blockY, double vy) {
        AxisBands.Band band = AxisBands.ofY(blockY);
        List<AxisBands.Band> next = new ArrayList<>(2);
        switch (band) {
            case NETHER -> {
                if (blockY >= AxisBands.NETHER_MAX_Y - BAND_BOUNDARY_PREFETCH_BLOCKS
                        || (blockY >= AxisBands.NETHER_MAX_Y - 64 && vy > 0.08)) {
                    next.add(AxisBands.Band.OVERWORLD);
                }
            }
            case LOWER_TRANSITION -> {
                if (blockY >= AxisBands.OVERWORLD_MIN_Y - BAND_BOUNDARY_PREFETCH_BLOCKS || vy > 0.05) {
                    next.add(AxisBands.Band.OVERWORLD);
                }
                if (blockY <= AxisBands.NETHER_MAX_Y + BAND_BOUNDARY_PREFETCH_BLOCKS || vy < -0.05) {
                    next.add(AxisBands.Band.NETHER);
                }
            }
            case OVERWORLD -> {
                if (blockY <= AxisBands.OVERWORLD_MIN_Y + BAND_BOUNDARY_PREFETCH_BLOCKS
                        || (blockY <= AxisBands.OVERWORLD_MIN_Y + 64 && vy < -0.08)) {
                    next.add(AxisBands.Band.NETHER);
                }
                if (blockY >= AxisBands.OVERWORLD_MAX_Y - BAND_BOUNDARY_PREFETCH_BLOCKS
                        || (blockY >= AxisBands.OVERWORLD_MAX_Y - 64 && vy > 0.08)) {
                    next.add(AxisBands.Band.END);
                }
            }
            case UPPER_TRANSITION -> {
                if (blockY >= AxisBands.END_MIN_Y - BAND_BOUNDARY_PREFETCH_BLOCKS || vy > 0.05) {
                    next.add(AxisBands.Band.END);
                }
                if (blockY <= AxisBands.OVERWORLD_MAX_Y + BAND_BOUNDARY_PREFETCH_BLOCKS || vy < -0.05) {
                    next.add(AxisBands.Band.OVERWORLD);
                }
            }
            case END -> {
                if (blockY <= AxisBands.END_MIN_Y + BAND_BOUNDARY_PREFETCH_BLOCKS
                        || (blockY <= AxisBands.END_MIN_Y + 64 && vy < -0.08)) {
                    next.add(AxisBands.Band.OVERWORLD);
                }
            }
            default -> {}
        }
        return next;
    }

    /** Callback from {@link Cubic#onArrival} when {@code arriveWhenReady} lands a player. */
    static void onCubicArrival(ServerPlayer player) {
        if (!isAxisWorld(player.level())) {
            return;
        }
        if (!AxisRespawn.onCubicArrival(player)) {
            return;
        }
        AxisHold.release(player);
        markArrived(player);
    }

    /** Flushes all dirty/edited cubic saves synchronously to disk BEFORE any shutdown drain (X1). */
    public static void flushCubicSaves(MinecraftServer server) {
        if (!isAxis(server)) return;
        ServerLevel axis = world(server);
        if (axis != null && CubicLevel.of(axis) instanceof ServerCubeWorld cubes) {
            try {
                cubes.save();
            } catch (Throwable t) {
                AxisMundi.LOGGER.error("Error flushing Axis Mundi cubic saves during shutdown", t);
            }
        }
    }

    /** Returns the single overall shutdown deadline (10s total) for Axis's own drain, creating it once. */
    private static long shutdownDeadline(MinecraftServer server) {
        return SHUTDOWN_DEADLINES.computeIfAbsent(server, s -> System.nanoTime() + SHUTDOWN_TOTAL_BUDGET_NANOS);
    }

    /**
     * Called at {@code MinecraftServer.stopServer()} HEAD (and from {@code AxisGenerator.serverStopping()}):
     * flushes edited cubic saves to disk BEFORE any drain (X1), then closes Axis's own source extractor
     * within one overall 10-second deadline (Y1) and releases all SOURCE_GEN tickets. Vanilla's
     * {@code stopServer} then proceeds untouched.
     */
    public static void onServerStopping(MinecraftServer server) {
        if (!isAxis(server)) return;
        flushCubicSaves(server);
        long overallDeadline = shutdownDeadline(server);
        SourceLayerExtractor extractor = EXTRACTORS.get(server);
        if (extractor != null) {
            extractor.close(overallDeadline);
        }
        AxisRespawn.clearServer(server);
        AxisReadiness.clear(server);
    }

    public static void onServerStopped(MinecraftServer server) {
        ServerLevel axis = server != null ? server.getLevel(WORLD) : null;
        if (axis != null && axis.getLevelData() instanceof DerivedLevelData derived) {
            AXIS_LEVEL_DATA.remove(derived);
        }
        AXIS_SERVER_CACHE.remove(server);
        SHUTDOWN_DEADLINES.remove(server);
        AxisRespawn.clearServer(server);
        SourceLayerExtractor extractor = EXTRACTORS.remove(server);
        if (extractor != null) {
            extractor.close();
        }
        AxisReadiness.clear(server);
    }
}
