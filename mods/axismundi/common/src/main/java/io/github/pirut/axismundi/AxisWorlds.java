package io.github.pirut.axismundi;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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

    private static final Map<MinecraftServer, SourceLayerExtractor> EXTRACTORS =
            Collections.synchronizedMap(new IdentityHashMap<>());
    /** Last observed (x, z) per player per server for S10 directional frontier prefetching. */
    private static final Map<MinecraftServer, Map<UUID, double[]>> PLAYER_LAST_XZ =
            Collections.synchronizedMap(new IdentityHashMap<>());

    private AxisWorlds() {}

    /** True iff this server's save was created with the Axis Mundi world preset. */
    public static boolean isAxis(@Nullable MinecraftServer server) {
        if (server == null) return false;
        return server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).containsKey(STEM);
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

    /** Computes the initial holding position above Overworld ground for first-time / unarrived players. */
    private static Vec3 computeHoldingPosition(MinecraftServer server, ServerLevel axis) {
        BlockPos spawn = axis.getSharedSpawnPos();
        int ground = 64;
        AxisGenerator gen = generator(server);
        if (gen != null) {
            ground = Math.max(gen.surfaceY(spawn.getX(), spawn.getZ()), gen.waterY(spawn.getX(), spawn.getZ()));
        }
        return new Vec3(spawn.getX() + 0.5, ground + 1.0, spawn.getZ() + 0.5);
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
     * S10: Server-tick directional frontier prefetching for players exploring {@code axismundi:world}.
     * Schedules low-priority source column snapshots ahead along each player's travel heading and
     * expires idle rolling level-34 leases.
     */
    public static void tickPrefetch(MinecraftServer server) {
        if (!isAxis(server)) return;
        SourceLayerExtractor extractor = extractor(server);
        if (extractor == null || extractor.isClosed()) return;

        int tick = server.getTickCount();
        if ((tick % 20) == 0) {
            extractor.tickIdleRetention();
        }
        if ((tick & 1) != 0) return;

        ServerLevel axis = world(server);
        if (axis == null) return;
        List<ServerPlayer> players = axis.players();
        if (players.isEmpty()) return;

        Map<UUID, double[]> lastPositions = PLAYER_LAST_XZ.computeIfAbsent(server, s -> new ConcurrentHashMap<>());
        int viewDist = Math.max(4, server.getPlayerList().getViewDistance());

        for (ServerPlayer player : players) {
            AxisBands.Band band = AxisBands.ofY(player.getBlockY());
            if (!band.isSourceLayer()) continue;

            double px = player.getX();
            double pz = player.getZ();
            double[] prev = lastPositions.put(player.getUUID(), new double[]{px, pz});
            double vx = prev != null ? (px - prev[0]) * 0.5 : player.getDeltaMovement().x;
            double vz = prev != null ? (pz - prev[1]) * 0.5 : player.getDeltaMovement().z;
            double speed = Math.hypot(vx, vz);

            double hx;
            double hz;
            if (speed > 0.05) {
                hx = vx / speed;
                hz = vz / speed;
            } else {
                Vec3 look = player.getLookAngle();
                double lh = Math.hypot(look.x, look.z);
                if (lh < 1.0E-4) continue;
                hx = look.x / lh;
                hz = look.z / lh;
            }

            // Surgical centerline lookahead: prioritize the player's immediate travel ray ahead of
            // peripheral view-radius columns, and warm farther centerline columns opportunistically.
            boolean fast = speed >= 0.45 || player.isFallFlying();
            int urgentSteps = fast ? 6 : 3;
            int maxAhead = fast ? (viewDist + 4) : Math.min(viewDist + 2, 6);
            int baseCx = player.getBlockX() >> 4;
            int baseCz = player.getBlockZ() >> 4;

            Set<ChunkPos> urgent = new LinkedHashSet<>();
            Set<ChunkPos> far = new LinkedHashSet<>();
            urgent.add(new ChunkPos(baseCx, baseCz));
            for (int step = 1; step <= maxAhead; step++) {
                ChunkPos col = new ChunkPos(
                        baseCx + (int) Math.round(hx * step),
                        baseCz + (int) Math.round(hz * step));
                if (step <= urgentSteps) {
                    urgent.add(col);
                } else if (!urgent.contains(col)) {
                    far.add(col);
                }
            }
            extractor.prefetchPath(band, new ArrayList<>(urgent), new ArrayList<>(far));
        }
    }

    /** Callback from {@link Cubic#onArrival} when {@code arriveWhenReady} lands a player. */
    static void onCubicArrival(ServerPlayer player) {
        if (isAxisWorld(player.level())) {
            player.addTag(ARRIVED_TAG);
        }
    }

    /**
     * Called at the very start of {@code MinecraftServer.stopServer()} BEFORE vanilla drains and saves levels.
     * Closes source extraction admission, wakes all waiting workers, and releases all SOURCE_GEN tickets.
     */
    public static void onServerStopping(MinecraftServer server) {
        if (!isAxis(server)) return;
        SourceLayerExtractor extractor = EXTRACTORS.get(server);
        if (extractor != null) {
            extractor.close();
        }
        PLAYER_LAST_XZ.remove(server);
        AxisReadiness.clear(server);
    }

    public static void onServerStopped(MinecraftServer server) {
        PLAYER_LAST_XZ.remove(server);
        SourceLayerExtractor extractor = EXTRACTORS.remove(server);
        if (extractor != null) {
            extractor.close();
        }
        AxisReadiness.clear(server);
    }
}
