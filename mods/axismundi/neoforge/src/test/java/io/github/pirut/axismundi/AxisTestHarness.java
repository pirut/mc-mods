package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.yggdrasil.ServicesKeySet;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.net.CubePayloads;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.net.Proxy;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import net.minecraft.CrashReport;
import net.minecraft.SystemReport;
import net.minecraft.Util;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.debugchart.LocalSampleLogger;
import net.minecraft.util.debugchart.SampleLogger;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

/**
 * Shared headless {@link MinecraftServer} harness booting the {@code axismundi:axis_mundi} preset
 * for integration and streaming benchmark tests.
 */
final class AxisTestHarness {
    private AxisTestHarness() {}

    record MockLogin(ServerPlayer player, EmbeddedChannel channel) {}

    static ServerPlayer loginMockPlayer(AxisTestServer server, UUID uuid, String name) throws Exception {
        return loginMockPlayerWithChannel(server, uuid, name).player();
    }

    static MockLogin loginMockPlayerWithChannel(AxisTestServer server, UUID uuid, String name) throws Exception {
        return onServerGet(server, () -> {
            CommonListenerCookie cookie = new CommonListenerCookie(
                    new GameProfile(uuid, name), 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
            ServerPlayer player = server.getPlayerList().getPlayerForLogin(cookie.gameProfile(), cookie.clientInformation());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(connection);
            ChannelAttributes.setConnectionType(connection, ConnectionType.NEOFORGE);
            var playChannels = ChannelAttributes.getOrCreateCommonChannels(connection, ConnectionProtocol.PLAY);
            playChannels.add(SpawnReady.TYPE.id());
            playChannels.add(CubePayloads.CubeData.TYPE.id());
            playChannels.add(CubePayloads.CubeUnload.TYPE.id());
            playChannels.add(CubePayloads.BlockChanges.TYPE.id());
            playChannels.add(CubePayloads.ColumnTops.TYPE.id());
            playChannels.add(CubePayloads.FarRequest.TYPE.id());
            playChannels.add(CubePayloads.FarColumnData.TYPE.id());
            playChannels.add(CubePayloads.FarScale.TYPE.id());
            server.getPlayerList().placeNewPlayer(connection, player, cookie);
            channel.runPendingTasks();
            return new MockLogin(player, channel);
        });
    }

    static void onServer(AxisTestServer server, Runnable action) throws Exception {
        CompletableFuture<Void> f = new CompletableFuture<>();
        server.execute(() -> {
            try {
                action.run();
                f.complete(null);
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        f.get(60, TimeUnit.SECONDS);
    }

    static <T> T onServerGet(AxisTestServer server, Callable<T> action) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        server.execute(() -> {
            try {
                f.complete(action.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(60, TimeUnit.SECONDS);
    }

    static void tickServer(AxisTestServer server, int ticks) throws Exception {
        int start = server.getTickCount();
        long deadline = System.currentTimeMillis() + 60_000;
        while (server.getTickCount() < start + ticks) {
            if (System.currentTimeMillis() > deadline) {
                fail("Timed out waiting for " + ticks + " server ticks");
            }
            Thread.sleep(20);
        }
    }

    static void waitUntil(AxisTestServer server, BooleanSupplier condition, long timeoutMs, String message) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (onServerGet(server, condition::getAsBoolean)) return;
            Thread.sleep(25);
        }
        fail("Timed out: " + message);
    }

    static final class AxisTestServer extends MinecraftServer {
        private final LocalSampleLogger sampleLogger = new LocalSampleLogger(4);
        private final LevelStorageSource.LevelStorageAccess access;
        private final int viewDistance;
        private final AtomicReference<Throwable> serverError;
        private final AtomicReference<Throwable> stopServerError = new AtomicReference<>();
        private volatile boolean ready;

        static AxisTestServer boot(Path saveRoot, long seed) throws Exception {
            return boot(saveRoot, seed, 2);
        }

        static AxisTestServer boot(Path saveRoot, long seed, int viewDistance) throws Exception {
            LevelStorageSource storageSource = LevelStorageSource.createDefault(saveRoot);
            LevelStorageSource.LevelStorageAccess access = storageSource.validateAndCreateAccess("axis-core-test");
            PackRepository packs = ServerPacksSource.createPackRepository(access);
            WorldDataConfiguration dataConfig = new WorldDataConfiguration(DataPackConfig.DEFAULT, net.minecraft.world.flag.FeatureFlags.DEFAULT_FLAGS);
            WorldLoader.PackConfig packConfig = new WorldLoader.PackConfig(packs, dataConfig, false, true);
            WorldLoader.InitConfig initConfig = new WorldLoader.InitConfig(packConfig, Commands.CommandSelection.DEDICATED, 4);

            Services NO_SERVICES = new Services(null, ServicesKeySet.EMPTY, null, null);
            Dynamic<?> existingDataTag = access.hasWorldData() ? access.getDataTag() : null;

            WorldStem stem = Util.blockUntilDone(executor -> WorldLoader.load(
                    initConfig,
                    ctx -> {
                        Registry<LevelStem> existingDims = ctx.datapackDimensions().registryOrThrow(Registries.LEVEL_STEM);
                        if (existingDataTag != null) {
                            RegistryOps<Tag> ops = ctx.datapackWorldgen().createSerializationContext(NbtOps.INSTANCE);
                            LevelDataAndDimensions loaded = LevelStorageSource.getLevelDataAndDimensions(
                                    existingDataTag, ctx.dataConfiguration(), existingDims, ctx.datapackWorldgen());
                            return new WorldLoader.DataLoadOutput<>(loaded.worldData(), loaded.dimensions().dimensionsRegistryAccess());
                        }
                        Registry<WorldPreset> presets = ctx.datapackWorldgen().registryOrThrow(Registries.WORLD_PRESET);
                        WorldPreset axisPreset = presets.getOptional(AxisWorlds.PRESET)
                                .orElseThrow(() -> new IllegalStateException("Missing world preset " + AxisWorlds.PRESET));
                        WorldDimensions dimensions = axisPreset.createWorldDimensions();
                        WorldDimensions.Complete complete = dimensions.bake(existingDims);
                        Lifecycle lifecycle = complete.lifecycle().add(ctx.datapackWorldgen().allRegistriesLifecycle());
                        GameRules rules = new GameRules();
                        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                        LevelSettings settings = new LevelSettings(
                                "Axis Core Test",
                                GameType.SURVIVAL,
                                false,
                                Difficulty.NORMAL,
                                true,
                                rules,
                                ctx.dataConfiguration());
                        WorldOptions options = new WorldOptions(seed, true, false);
                        PrimaryLevelData data = new PrimaryLevelData(
                                settings, options, complete.specialWorldProperty(), lifecycle);
                        return new WorldLoader.DataLoadOutput<>(data, complete.dimensionsRegistryAccess());
                    },
                    WorldStem::new,
                    Util.backgroundExecutor(),
                    executor
            )).get(120, TimeUnit.SECONDS);

            AtomicReference<Throwable> bootError = new AtomicReference<>();
            AxisTestServer server = MinecraftServer.spin(thread -> {
                thread.setUncaughtExceptionHandler((t, e) -> bootError.compareAndSet(null, e));
                return new AxisTestServer(thread, access, packs, stem, viewDistance, bootError);
            });
            long deadline = System.currentTimeMillis() + 120_000;
            while (!server.ready && server.isRunning() && bootError.get() == null) {
                if (System.currentTimeMillis() > deadline) {
                    server.stopAndJoin();
                    fail("Timed out waiting for AxisTestServer to finish initServer");
                }
                Thread.sleep(25);
            }
            if (bootError.get() != null) {
                throw new AssertionError("AxisTestServer failed during boot", bootError.get());
            }
            assertTrue(server.ready, "AxisTestServer did not reach ready state");
            return server;
        }

        private AxisTestServer(
                Thread thread,
                LevelStorageSource.LevelStorageAccess access,
                PackRepository packs,
                WorldStem stem,
                int viewDistance,
                AtomicReference<Throwable> serverError) {
            super(thread, access, packs, stem, Proxy.NO_PROXY, DataFixers.getDataFixer(),
                    new Services(null, ServicesKeySet.EMPTY, null, null),
                    LoggerChunkProgressListener::createFromGameruleRadius);
            this.access = access;
            this.viewDistance = viewDistance;
            this.serverError = serverError;
        }

        @Override
        public void onServerCrash(CrashReport report) {
            if (report != null && report.getException() != null) {
                this.serverError.compareAndSet(null, report.getException());
            }
            super.onServerCrash(report);
        }

        @Override
        public void stopServer() {
            try {
                super.stopServer();
            } catch (Throwable t) {
                this.stopServerError.compareAndSet(null, t);
                throw t;
            }
        }

        void recordServerErrorForTest(Throwable t) {
            this.serverError.compareAndSet(null, t);
        }

        @Override
        protected boolean initServer() {
            PlayerList pl = new PlayerList(this, this.registries(), this.playerDataStorage, 8) {};
            pl.setViewDistance(this.viewDistance);
            pl.setSimulationDistance(Math.min(this.viewDistance, 6));
            this.setPlayerList(pl);
            net.neoforged.neoforge.server.ServerLifecycleHooks.handleServerAboutToStart(this);
            this.loadLevel();
            net.neoforged.neoforge.server.ServerLifecycleHooks.handleServerStarting(this);
            this.ready = true;
            return true;
        }

        void stopAndJoin() throws InterruptedException, IOException {
            this.halt(false);
            Thread thread = this.getRunningThread();
            if (thread != null) {
                thread.join(20_000);
                if (thread.isAlive()) {
                    AxisMundi.LOGGER.error("[AxisCoreStopDump] Server thread still alive after 20s stop; dumping threads:");
                    for (var entry : Thread.getAllStackTraces().entrySet()) {
                        Thread t = entry.getKey();
                        String name = t.getName();
                        if (!name.equals("Server thread") && !name.contains("Worker") && !name.contains("Cube")
                                && !name.contains("IO") && t.getState() != Thread.State.RUNNABLE) {
                            continue;
                        }
                        AxisMundi.LOGGER.error("[AxisCoreStopDump] Thread \"{}\" state={}", name, t.getState());
                        StackTraceElement[] frames = entry.getValue();
                        for (int i = 0; i < Math.min(frames.length, 20); i++) {
                            AxisMundi.LOGGER.error("[AxisCoreStopDump]     at {}", frames[i]);
                        }
                    }
                    thread.join(40_000);
                }
                if (thread.isAlive()) {
                    StringBuilder sb = new StringBuilder("Server thread still alive after 60s stop:\n");
                    for (StackTraceElement el : thread.getStackTrace()) {
                        sb.append("  at ").append(el).append('\n');
                    }
                    fail(sb.toString());
                }
            }
            this.access.close();
            // N3 + X1: Detect any exception thrown out of stopServer() (which vanilla swallows)
            // as well as any uncaught server crash or run error.
            Throwable stopErr = this.stopServerError.get();
            if (stopErr != null) {
                throw new AssertionError("AxisTestServer.stopServer() threw an exception", stopErr);
            }
            Throwable err = this.serverError.get();
            if (err != null) {
                throw new AssertionError("AxisTestServer threw an exception during run/shutdown", err);
            }
        }

        void stopAndJoinAllowingFatalCrash() throws Exception {
            stopAndJoinAllowingFatalCrash(null);
        }

        void stopAndJoinAllowingFatalCrash(@javax.annotation.Nullable Throwable expectedFatal) throws Exception {
            this.halt(false);
            Thread thread = this.getRunningThread();
            if (thread != null) {
                thread.join(20_000);
                if (thread.isAlive()) {
                    thread.join(40_000);
                }
                if (thread.isAlive()) {
                    fail("Server thread still alive after 60s stop during fatal-crash shutdown");
                }
            }
            this.access.close();
            Throwable stopErr = this.stopServerError.get();
            if (stopErr != null) {
                if (expectedFatal == null || !containsCause(stopErr, expectedFatal)) {
                    throw new AssertionError("AxisTestServer.stopServer() threw unexpected exception during fatal-flag shutdown", stopErr);
                }
            }
        }

        private static boolean containsCause(Throwable t, Throwable target) {
            for (Throwable cur = t; cur != null; cur = cur.getCause()) {
                if (cur == target) return true;
            }
            return false;
        }

        @Override public int getOperatorUserPermissionLevel() { return 4; }
        @Override public int getFunctionCompilationLevel() { return 4; }
        @Override public boolean shouldRconBroadcast() { return false; }
        @Override public boolean isDedicatedServer() { return true; }
        @Override public int getRateLimitPacketsPerSecond() { return 0; }
        @Override public boolean isEpollEnabled() { return false; }
        @Override public boolean isCommandBlockEnabled() { return true; }
        @Override public boolean isPublished() { return false; }
        @Override public boolean shouldInformAdmins() { return false; }
        @Override public boolean isSingleplayerOwner(GameProfile profile) { return false; }
        @Override public SystemReport fillServerSystemReport(SystemReport report) { return report; }
        @Override protected SampleLogger getTickTimeLogger() { return sampleLogger; }
        @Override public boolean isTickTimeLoggingEnabled() { return false; }
    }
}
