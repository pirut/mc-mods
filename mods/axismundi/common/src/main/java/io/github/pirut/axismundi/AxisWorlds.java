package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import java.util.concurrent.TimeUnit;
import io.github.pirut.chunks3.Cubic;
import io.github.pirut.axismundi.mixin.ChunkGenerationTaskInvoker;
import io.github.pirut.axismundi.mixin.ChunkMapInvoker;
import io.github.pirut.axismundi.mixin.GenerationChunkHolderInvoker;
import io.github.pirut.chunks3.CubicEvents;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkGenerationTask;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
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
    private static final AxisBands.Band[] SOURCE_BANDS = {
        AxisBands.Band.NETHER, AxisBands.Band.OVERWORLD, AxisBands.Band.END
    };
    /** Last observed (x, y, z) per player per server for S10 directional & vertical frontier prefetching. */
    private static final Map<MinecraftServer, Map<UUID, double[]>> PLAYER_LAST_POS =
            Collections.synchronizedMap(new IdentityHashMap<>());
    /** Overall shutdown drain deadline (nanotime) shared across extractor close + level drain (10s total). */
    private static final Map<MinecraftServer, Long> SHUTDOWN_DEADLINES =
            Collections.synchronizedMap(new IdentityHashMap<>());
    /** Marks servers whose one-shot Axis shutdown drain has already completed (never restarted on retry). */
    private static final Set<MinecraftServer> SHUTDOWN_DRAIN_DONE =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    /** Levels whose stranded shutdown generation claims have been abandoned so ChunkMap.hasWork() returns false (Y1). */
    private static final Set<ServerLevel> ABANDONED_SHUTDOWN_LEVELS =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final long SHUTDOWN_TOTAL_BUDGET_NANOS = TimeUnit.SECONDS.toNanos(10);
    private static final long SHUTDOWN_STALL_ABANDON_NANOS = TimeUnit.SECONDS.toNanos(2);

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
        return isAxis(server) ? server.getLevel(WORLD) : null;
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

    /**
     * Computes the holding position for first-time login and deferred respawn (shared single path).
     * When the cubes at {@code (spawnX, ground + 1, spawnZ)} are unloaded (normal cold login), returns
     * {@code (spawnX + 0.5, ground + 1.0, spawnZ + 0.5)}. If already-loaded blocks obstruct that spot,
     * steps up above the loaded obstruction (up to {@code UPPER_TRANSITION_MIN_Y + 2}) so holding never
     * suffocates inside solid blocks.
     */
    static Vec3 computeHoldingPosition(MinecraftServer server, ServerLevel axis) {
        BlockPos spawn = axis.getSharedSpawnPos();
        int sx = spawn.getX();
        int sz = spawn.getZ();
        int ground = 64;
        AxisGenerator gen = generator(server);
        if (gen != null) {
            ground = Math.max(gen.surfaceY(sx, sz), gen.waterY(sx, sz));
        }
        double holdY = ground + 1.0;
        if (CubicLevel.of(axis) instanceof ServerCubeWorld cubes && cubes.isLoaded(new BlockPos(sx, ground + 1, sz))) {
            if (!CubicEvents.isPlayerBoxClear(cubes, sx + 0.5, holdY, sz + 0.5)) {
                int maxHoldY = AxisBands.UPPER_TRANSITION_MIN_Y + 2;
                int y = ground + 2;
                while (y < maxHoldY && cubes.isLoaded(new BlockPos(sx, y, sz))
                        && !CubicEvents.isPlayerBoxClear(cubes, sx + 0.5, y, sz + 0.5)) {
                    y++;
                }
                holdY = y;
            }
        }
        return new Vec3(sx + 0.5, holdY, sz + 0.5);
    }

    /**
     * S5: Sets the first-login holding position in {@code axismundi:world} BEFORE {@code PlayerList.placeNewPlayer}
     * logs the login coordinates and sends the initial {@code ClientboundPlayerPositionPacket}, so a real
     * client's teleport acknowledgement confirms the holding Y instead of snapping back to Y=64.
     */
    public static void prepareHoldingPosition(ServerPlayer player, boolean firstLogin) {
        MinecraftServer server = player.getServer();
        if (!isAxis(server)) return;
        if (firstLogin || !player.getTags().contains(ARRIVED_TAG)) {
            ServerLevel axis = world(server);
            if (axis == null) return;
            Vec3 hold = computeHoldingPosition(server, axis);
            player.moveTo(hold.x, hold.y, hold.z, player.getYRot(), 0.0F);
        }
    }

    /**
     * Invoked at the end of {@code PlayerList.placeNewPlayer} when the server is running an Axis Mundi world.
     * First-time players are already positioned at the holding Y in {@code axismundi:world} and are
     * queued onto {@link CubicEvents#arriveWhenReady} to land on solid Overworld-band ground.
     */
    public static void onPlayerJoined(ServerPlayer player, boolean firstLogin) {
        MinecraftServer server = player.getServer();
        if (!isAxis(server)) return;
        if (firstLogin || !player.getTags().contains(ARRIVED_TAG)) {
            ServerLevel axis = world(server);
            if (axis == null) return;
            BlockPos spawn = axis.getSharedSpawnPos();
            Vec3 hold = computeHoldingPosition(server, axis);
            if (player.distanceToSqr(hold.x, hold.y, hold.z) > 0.01) {
                // S5 fallback: if invoked outside placeNewPlayer or moved before TAIL, sync through connection.
                if (player.connection != null) {
                    player.connection.teleport(hold.x, hold.y, hold.z, player.getYRot(), 0.0F);
                } else {
                    player.moveTo(hold.x, hold.y, hold.z, player.getYRot(), 0.0F);
                }
            }
            CubicEvents.arriveWhenReady(player.createCommandSourceStack(), player, spawn.getX(), spawn.getZ(), null);
        }
    }

    /**
     * S10: Server-tick directional and vertical-boundary frontier prefetching for players exploring
     * {@code axismundi:world}. Requests the forward centerline and the ring just past Chunks3's
     * {@code horizontalRadius()}, biased along velocity and look direction, plus the adjacent source
     * band when within ~2 cubes of a band boundary or moving vertically toward one. All requests use
     * prefetch priority and stale prefetches outside active player areas are dropped automatically.
     */
    public static void tickPrefetch(MinecraftServer server) {
        if (!isAxis(server)) return;
        SourceLayerExtractor extractor = extractor(server);
        if (extractor == null || extractor.isClosed()) return;

        int tick = server.getTickCount();
        if ((tick % 20) == 0) {
            extractor.tickIdleRetention();
        }

        ServerLevel axis = world(server);
        if (axis == null) return;
        List<ServerPlayer> players = axis.players();
        if (players.isEmpty()) return;

        Map<UUID, double[]> lastPositions = PLAYER_LAST_POS.computeIfAbsent(server, s -> new ConcurrentHashMap<>());
        int hRadius = Math.max(2, Math.min(Cubic.MAX_HORIZONTAL_RADIUS, server.getPlayerList().getViewDistance()));

        // N4: Collect per-player nearest-first paths per layer, then merge once per layer per tick
        // by interleaving nearest steps across all players so no player overwrites another and nearest
        // columns across all players are admitted first.
        EnumMap<AxisBands.Band, List<List<ChunkPos>>> perBandPaths = new EnumMap<>(AxisBands.Band.class);
        for (AxisBands.Band b : SOURCE_BANDS) {
            perBandPaths.put(b, new ArrayList<>(players.size()));
        }

        for (ServerPlayer player : players) {
            double px = player.getX();
            double py = player.getY();
            double pz = player.getZ();
            double[] prev = lastPositions.put(player.getUUID(), new double[]{px, py, pz});
            double vx = prev != null ? (px - prev[0]) : player.getDeltaMovement().x;
            double vy = prev != null ? (py - prev[1]) : player.getDeltaMovement().y;
            double vz = prev != null ? (pz - prev[2]) : player.getDeltaMovement().z;
            double hSpeed = Math.hypot(vx, vz);

            Vec3 look = player.getLookAngle();
            double lh = Math.hypot(look.x, look.z);
            double lx = lh > 1.0E-4 ? (look.x / lh) : 0.0;
            double lz = lh > 1.0E-4 ? (look.z / lh) : 0.0;

            // Blend velocity and look direction for forward bias (velocity dominates when moving).
            double bx = hSpeed > 0.05 ? (vx / hSpeed) * 0.75 + lx * 0.25 : lx;
            double bz = hSpeed > 0.05 ? (vz / hSpeed) * 0.75 + lz * 0.25 : lz;
            double bLen = Math.hypot(bx, bz);
            double hx = bLen > 1.0E-4 ? (bx / bLen) : 0.0;
            double hz = bLen > 1.0E-4 ? (bz / bLen) : 0.0;

            int baseCx = player.getBlockX() >> 4;
            int baseCz = player.getBlockZ() >> 4;
            int blockY = player.getBlockY();
            boolean fast = hSpeed >= 0.45 || player.isFallFlying();

            AxisBands.Band currentBand = AxisBands.ofY(blockY);
            if (currentBand.isSourceLayer()) {
                perBandPaths.get(currentBand).add(
                        planPlayerPrefetch(baseCx, baseCz, bLen > 1.0E-4 ? hx : 0.0, bLen > 1.0E-4 ? hz : 0.0, hRadius, fast));
            }

            // 3. Vertical boundary prefetch: when within ~2 cubes of a band edge or moving vertically toward one,
            // pre-warm the next source band's columns at prefetch priority (nearest-first).
            for (AxisBands.Band nextBand : adjacentSourceBandsForPrefetch(blockY, vy)) {
                LinkedHashSet<ChunkPos> nextCols = new LinkedHashSet<>();
                nextCols.add(new ChunkPos(baseCx, baseCz));
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx != 0 || dz != 0) {
                            nextCols.add(new ChunkPos(baseCx + dx, baseCz + dz));
                        }
                    }
                }
                if (bLen > 1.0E-4) {
                    nextCols.add(new ChunkPos(baseCx + (int) Math.round(hx * 2), baseCz + (int) Math.round(hz * 2)));
                }
                perBandPaths.get(nextBand).add(new ArrayList<>(nextCols));
            }
        }

        // Sync every source band once per tick: replaces unstarted prefetch queues and drops stale bands/columns.
        for (AxisBands.Band b : SOURCE_BANDS) {
            List<ChunkPos> merged = mergePrefetchPaths(perBandPaths.get(b));
            extractor.syncPrefetch(b, merged);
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
    static List<ChunkPos> planPlayerPrefetch(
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

    static List<ChunkPos> mergePrefetchPaths(List<List<ChunkPos>> perPlayerPaths) {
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
    static List<AxisBands.Band> adjacentSourceBandsForPrefetch(int blockY, double vy) {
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
        if (isAxisWorld(player.level())) {
            player.addTag(ARRIVED_TAG);
        }
    }

    /** Flushes all dirty/edited cubic saves synchronously to disk BEFORE any shutdown drain (Y1/X1). */
    public static void flushCubicSaves(MinecraftServer server) {
        ServerLevel axis = world(server);
        if (axis != null && CubicLevel.of(axis) instanceof ServerCubeWorld cubes) {
            try {
                cubes.save();
            } catch (Throwable t) {
                AxisMundi.LOGGER.error("Error flushing Axis Mundi cubic saves during shutdown", t);
            }
        }
    }

    /** Returns the single overall shutdown deadline (10s total) for {@code server}, creating it once. */
    private static long shutdownDeadline(MinecraftServer server) {
        return SHUTDOWN_DEADLINES.computeIfAbsent(server, s -> System.nanoTime() + SHUTDOWN_TOTAL_BUDGET_NANOS);
    }

    /** Whether the one-shot Axis shutdown drain has already finished for {@code server}. */
    public static boolean isShutdownDrainDone(MinecraftServer server) {
        return SHUTDOWN_DRAIN_DONE.contains(server);
    }

    /** Whether stranded shutdown work on {@code level} has been abandoned so {@code ChunkMap.hasWork()} returns false. */
    public static boolean isShutdownAbandoned(ServerLevel level) {
        return ABANDONED_SHUTDOWN_LEVELS.contains(level);
    }

    /**
     * Called at the very start of {@code MinecraftServer.stopServer()} BEFORE vanilla drains and saves levels.
     * Flushes cubic edits first, closes source extraction within the single shared 10s shutdown deadline,
     * wakes all waiting workers, and releases all SOURCE_GEN tickets.
     */
    public static void onServerStopping(MinecraftServer server) {
        if (!isAxis(server)) return;
        // Y1/X1: Flush edited cubes to disk BEFORE any drain can stall or fail.
        flushCubicSaves(server);
        long overallDeadline = shutdownDeadline(server);
        SourceLayerExtractor extractor = EXTRACTORS.get(server);
        if (extractor != null) {
            extractor.close(overallDeadline);
        }
        PLAYER_LAST_POS.remove(server);
        AxisReadiness.clear(server);
    }

    /**
     * X1 + Y1: One-shot shutdown drain across carrier ({@code axismundi:world}) and hidden source levels
     * within a single overall 10-second deadline (shared with {@link #onServerStopping}):
     * <ul>
     *   <li>Flushes cubic saves BEFORE draining.</li>
     *   <li>Drains via {@code pollTask()} without {@code managedBlock()} so a recorded
     *       {@code MinecraftServer.fatalException} stays intact and never aborts {@code saveAllChunks()}.</li>
     *   <li>If a generation claim is stranded (task throws, drain stalls, or the overall deadline expires),
     *       releases/abandons the stranded claims so vanilla {@code ChunkMap.hasWork()} goes {@code false}.</li>
     *   <li>Runs at most once per server — never restarts on subsequent passes through vanilla's loop.</li>
     * </ul>
     */
    public static void drainLevelsForShutdown(MinecraftServer server) {
        if (!isAxis(server)) return;
        flushCubicSaves(server);
        if (!SHUTDOWN_DRAIN_DONE.add(server)) {
            abandonRemainingShutdownWork(server);
            return;
        }
        onServerStopping(server);
        for (ServerLevel level : server.getAllLevels()) {
            level.noSave = false;
        }

        long overallDeadline = shutdownDeadline(server);
        long lastProgressNanos = System.nanoTime();
        boolean sawGenerationError = false;

        while (anyLevelHasWork(server) && System.nanoTime() < overallDeadline) {
            boolean progressed = false;
            for (ServerLevel level : server.getAllLevels()) {
                try {
                    var cs = level.getChunkSource();
                    cs.removeTicketsOnClosing();
                    cs.chunkMap.runGenerationTasks();
                    long tickEnd = Math.min(overallDeadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(50));
                    cs.tick(() -> System.nanoTime() < tickEnd, false);
                    while (cs.pollTask()) {
                        progressed = true;
                    }
                } catch (Throwable t) {
                    sawGenerationError = true;
                    AxisMundi.LOGGER.error("Error draining level {} during Axis Mundi shutdown; will abandon stranded claims",
                            level.dimension().location(), t);
                }
            }
            while (server.pollTask()) {
                progressed = true;
            }
            if (!anyLevelHasWork(server)) {
                break;
            }
            long now = System.nanoTime();
            if (progressed && !sawGenerationError) {
                lastProgressNanos = now;
            } else if (sawGenerationError || (now - lastProgressNanos) >= SHUTDOWN_STALL_ABANDON_NANOS) {
                // Stranded generation claim or stalled unload: release/abandon claims immediately
                // instead of spinning until the full 10s deadline.
                abandonRemainingShutdownWork(server);
                break;
            }
            try {
                Thread.sleep(1);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        if (anyLevelHasWork(server)) {
            abandonRemainingShutdownWork(server);
        }
    }

    /**
     * Releases/abandons any stranded generation claims and stuck shutdown queues across all levels
     * so vanilla {@code ChunkMap.hasWork()} goes {@code false} and {@code stopServer()} proceeds
     * cleanly to {@code saveAllChunks()} and {@code level.close()}. Never restarts a timed drain loop.
     */
    public static void abandonRemainingShutdownWork(MinecraftServer server) {
        if (!isAxis(server)) return;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getChunkSource().chunkMap.hasWork()) {
                abandonStrandedGenerationClaims(level);
            }
        }
        while (server.pollTask()) {
            // Drain any trailing server tasks queued by claim abandonment.
        }
    }

    /**
     * Releases stranded {@link ChunkGenerationTask} claims and incomplete chunk futures on {@code level}
     * (e.g. after a real generation future failed exceptionally without calling {@code releaseClaim()}),
     * then runs one non-blocking unload pass and clears any remaining stranded shutdown maps so
     * {@code ChunkMap.hasWork()} becomes {@code false}.
     */
    public static void abandonStrandedGenerationClaims(ServerLevel level) {
        var cs = level.getChunkSource();
        var chunkMap = cs.chunkMap;
        ChunkMapInvoker invoker = (ChunkMapInvoker) chunkMap;
        try {
            List<ChunkGenerationTask> pendingTasks = new ArrayList<>(invoker.axismundi$pendingGenerationTasks());
            invoker.axismundi$pendingGenerationTasks().clear();
            for (ChunkGenerationTask task : pendingTasks) {
                try {
                    task.markForCancellation();
                    ((ChunkGenerationTaskInvoker) task).axismundi$releaseClaim();
                } catch (Throwable ignored) {
                }
            }

            releaseHolders(chunkMap, invoker.axismundi$updatingChunkMap().values());
            releaseHolders(chunkMap, invoker.axismundi$pendingUnloads().values());

            // Give ChunkMap one bounded non-managedBlock unload pass now that stranded claims are released
            // (NEVER pass () -> true: scheduleUnload can re-enqueue itself infinitely on abandoned holders).
            cs.removeTicketsOnClosing();
            long cleanupEnd = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(50);
            cs.tick(() -> System.nanoTime() < cleanupEnd, false);
            while (cs.pollTask()) {
                // drain
            }

            // If failed/corrupted holders still refuse to unload, abandon the remaining stranded
            // shutdown map entries so vanilla stopServer() does not hang in waitUntilNextTick().
            if (chunkMap.hasWork()) {
                AxisMundi.LOGGER.warn("Abandoning remaining stranded shutdown ChunkMap work on {} so saves can finish",
                        level.dimension().location());
                invoker.axismundi$updatingChunkMap().clear();
                invoker.axismundi$setVisibleChunkMap(new Long2ObjectLinkedOpenHashMap<>());
                invoker.axismundi$pendingUnloads().clear();
                invoker.axismundi$toDrop().clear();
                invoker.axismundi$unloadQueue().clear();
                while (cs.pollTask()) {
                    // drain
                }
                ABANDONED_SHUTDOWN_LEVELS.add(level);
            }
        } catch (Throwable t) {
            AxisMundi.LOGGER.error("Error abandoning stranded generation claims on {}",
                    level.dimension().location(), t);
        }
    }

    private static void releaseHolders(
            net.minecraft.server.level.ChunkMap chunkMap,
            Iterable<ChunkHolder> holders) {
        for (ChunkHolder holder : new ArrayList<>(toList(holders))) {
            try {
                GenerationChunkHolderInvoker gh = (GenerationChunkHolderInvoker) (Object) holder;
                ChunkGenerationTask task = gh.axismundi$task().getAndSet(null);
                if (task != null) {
                    task.markForCancellation();
                    try {
                        ((ChunkGenerationTaskInvoker) task).axismundi$releaseClaim();
                    } catch (Throwable ignored) {
                    }
                }
                int guard = 64;
                while (holder.getGenerationRefCount() > 0 && guard-- > 0) {
                    chunkMap.releaseGeneration(holder);
                }
                gh.axismundi$failAndClearPendingFuturesBetween(null, ChunkStatus.FULL);
            } catch (Throwable ignored) {
            }
        }
    }

    private static List<ChunkHolder> toList(Iterable<ChunkHolder> holders) {
        List<ChunkHolder> copy = new ArrayList<>();
        for (ChunkHolder h : holders) {
            copy.add(h);
        }
        return copy;
    }

    private static boolean anyLevelHasWork(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getChunkSource().chunkMap.hasWork()) {
                return true;
            }
        }
        return false;
    }

    public static void onServerStopped(MinecraftServer server) {
        AXIS_SERVER_CACHE.remove(server);
        PLAYER_LAST_POS.remove(server);
        SHUTDOWN_DEADLINES.remove(server);
        SHUTDOWN_DRAIN_DONE.remove(server);
        for (ServerLevel level : server.getAllLevels()) {
            ABANDONED_SHUTDOWN_LEVELS.remove(level);
        }
        SourceLayerExtractor extractor = EXTRACTORS.remove(server);
        if (extractor != null) {
            extractor.close();
        }
        AxisReadiness.clear(server);
    }
}
