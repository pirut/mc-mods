package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.PlayerMotion;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CompassItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Focused integration tests for the Chunks3 0.1.0-beta.3 switch, {@code /setworldspawn} fix,
 * and PR #51 review items (S1, S2, S3, S4).
 */
class AxisBeta3AndWorldSpawnTest {
    private static final long SEED = 424242L;

    @Test
    void setWorldSpawnMovesFirstLoginRespawnCompassAndSurvivesRestart(@TempDir Path tempDir) throws Exception {
        BlockPos newSpawn = new BlockPos(320, 64, 320);

        // --- Boot 1: run /setworldspawn 320 64 320 from axismundi:world, verify compass, first login, respawn ---
        AxisTestServer server1 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server1);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);

            ServerPlayer admin = loginMockPlayer(
                    server1, UUID.fromString("00000000-0000-0000-0000-000000000501"), "SpawnAdmin");
            waitUntil(server1, () -> admin.getTags().contains(AxisWorlds.ARRIVED_TAG), 60_000, "admin arrival");

            onServer(server1, () -> {
                assertNotEquals(newSpawn, axis.getSharedSpawnPos(),
                        "Precondition: initial seed spawn must differ from (320, 64, 320)");
                server1.getCommands().performPrefixedCommand(
                        admin.createCommandSourceStack().withPermission(4),
                        "setworldspawn 320 64 320");
                assertEquals(newSpawn, axis.getSharedSpawnPos(),
                        "/setworldspawn in axismundi:world must update axis.getSharedSpawnPos()");
                assertEquals(newSpawn, server1.overworld().getSharedSpawnPos(),
                        "/setworldspawn in axismundi:world must persist to wrapped overworld ServerLevelData");
                assertEquals(GlobalPos.of(AxisWorlds.WORLD, newSpawn), CompassItem.getSpawnPosition(axis),
                        "Compass target in axismundi:world must point to new world spawn");
            });

            // 1. Fresh first-login player must arrive at (320, 320).
            ServerPlayer newcomer1 = loginMockPlayer(
                    server1, UUID.fromString("00000000-0000-0000-0000-000000000502"), "NewcomerBoot1");
            waitUntil(server1, () -> newcomer1.getTags().contains(AxisWorlds.ARRIVED_TAG), 60_000, "newcomer1 arrival");
            onServer(server1, () -> {
                assertEquals(AxisWorlds.WORLD, newcomer1.level().dimension());
                assertTrue(Math.abs(newcomer1.getX() - 320.0) <= 32.0 && Math.abs(newcomer1.getZ() - 320.0) <= 32.0,
                        "First login after /setworldspawn must land near (320, 320), got " + newcomer1.position());
            });

            // 2. Respawn (without bed/anchor) must also land at (320, 320).
            ServerPlayer respawned1 = onServerGet(server1, () -> {
                admin.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                ServerPlayer sp = server1.getPlayerList().respawn(admin, false, Entity.RemovalReason.KILLED);
                sp.connection.player = sp;
                return sp;
            });
            waitUntil(server1, () -> !AxisRespawn.hasActiveHandoff(respawned1), 60_000, "boot1 respawn landing");
            onServer(server1, () -> {
                assertEquals(AxisWorlds.WORLD, respawned1.level().dimension());
                assertTrue(Math.abs(respawned1.getX() - 320.0) <= 32.0 && Math.abs(respawned1.getZ() - 320.0) <= 32.0,
                        "Respawn after /setworldspawn must land near (320, 320), got " + respawned1.position());
            });
        } finally {
            server1.stopAndJoin();
        }

        // --- Boot 2: verify /setworldspawn survived restart for compass, first login, and respawn ---
        AxisTestServer server2 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis2 = AxisWorlds.world(server2);
            assertNotNull(axis2);
            onServer(server2, () -> {
                assertEquals(newSpawn, axis2.getSharedSpawnPos(),
                        "/setworldspawn must survive server restart");
                assertEquals(GlobalPos.of(AxisWorlds.WORLD, newSpawn), CompassItem.getSpawnPosition(axis2),
                        "Compass target must still point to (320, 64, 320) after restart");
            });

            ServerPlayer newcomer2 = loginMockPlayer(
                    server2, UUID.fromString("00000000-0000-0000-0000-000000000503"), "NewcomerBoot2");
            waitUntil(server2, () -> newcomer2.getTags().contains(AxisWorlds.ARRIVED_TAG), 60_000, "newcomer2 arrival");
            onServer(server2, () -> {
                assertEquals(AxisWorlds.WORLD, newcomer2.level().dimension());
                assertTrue(Math.abs(newcomer2.getX() - 320.0) <= 32.0 && Math.abs(newcomer2.getZ() - 320.0) <= 32.0,
                        "First login after restart must land near persisted spawn (320, 320), got " + newcomer2.position());
            });

            ServerPlayer respawned2 = onServerGet(server2, () -> {
                newcomer2.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                ServerPlayer sp = server2.getPlayerList().respawn(newcomer2, false, Entity.RemovalReason.KILLED);
                sp.connection.player = sp;
                return sp;
            });
            waitUntil(server2, () -> !AxisRespawn.hasActiveHandoff(respawned2), 60_000, "boot2 respawn landing");
            onServer(server2, () -> {
                assertEquals(AxisWorlds.WORLD, respawned2.level().dimension());
                assertTrue(Math.abs(respawned2.getX() - 320.0) <= 32.0 && Math.abs(respawned2.getZ() - 320.0) <= 32.0,
                        "Respawn after restart must land near persisted spawn (320, 320), got " + respawned2.position());
            });
        } finally {
            server2.stopAndJoin();
        }
    }

    @Test
    void beta3CubePendingS1FailureS2SpawnRadiusS3BatchPrefetchS4Parking(@TempDir Path tempDir) throws Exception {
        Map<ResourceKey<Level>, AtomicInteger> sourceFullLoads = new ConcurrentHashMap<>();
        Consumer<ChunkEvent.Load> fullLoadListener = event -> {
            if (event.getLevel() instanceof ServerLevel sl && AxisWorlds.isHiddenSourceLevel(sl)) {
                sourceFullLoads.computeIfAbsent(sl.dimension(), k -> new AtomicInteger()).incrementAndGet();
            }
        };
        NeoForge.EVENT_BUS.addListener(fullLoadListener);

        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);
            AxisGenerator gen = (AxisGenerator) cubes.generator();
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(extractor);

            // ------------------------------------------------------------------
            // Beta.3 CubeGenerator API contract
            // ------------------------------------------------------------------
            assertEquals(AxisGenerator.class,
                    gen.getClass().getMethod("prepareAround", PlayerMotion.class).getDeclaringClass(),
                    "AxisGenerator must override CubeGenerator.prepareAround(PlayerMotion)");
            assertEquals(CubeGenerator.class,
                    gen.getClass().getMethod("missingData", Throwable.class).getDeclaringClass(),
                    "AxisGenerator must no longer override CubeGenerator.missingData(Throwable)");
            assertTrue(gen.prepareAroundTicks() >= 1 && gen.prepareAroundTicks() <= 5,
                    "prepareAroundTicks() must be responsive, got " + gen.prepareAroundTicks());

            // ------------------------------------------------------------------
            // S2: Enabling spawnChunkRadius at runtime + console /setworldspawn
            //     must keep spawnChunkRadius == 0 and produce ZERO source FULL chunks
            // ------------------------------------------------------------------
            BlockPos consoleSpawn = new BlockPos(320, 64, 320);
            onServer(server, () -> {
                server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack(),
                        "gamerule spawnChunkRadius 3");
                assertEquals(0, server.getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS),
                        "S2: /gamerule spawnChunkRadius must stay clamped to 0 in Axis saves");

                // Also test direct rule mutation bypassing onChanged + console /setworldspawn + direct overworld call.
                server.getGameRules().getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(3, null);
                server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack(),
                        "setworldspawn 320 64 320");
                assertEquals(consoleSpawn, axis.getSharedSpawnPos(),
                        "S2: console /setworldspawn must update Axis world spawn");
                server.overworld().setDefaultSpawnPos(consoleSpawn, 0.0F);
                // Re-clamp through onChanged path too.
                server.getGameRules().getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(3, server);
                assertEquals(0, server.getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS),
                        "S2: programmatic GameRules.IntegerValue.set must clamp spawnChunkRadius back to 0");
            });
            tickServer(server, 5);
            onServer(server, () -> {
                assertEquals(0, server.overworld().getChunkSource().getTickingGenerated(),
                        "S2: Hidden source Overworld must have zero ticking FULL chunks after spawnChunkRadius + /setworldspawn");
                int totalFull = sourceFullLoads.values().stream().mapToInt(AtomicInteger::get).sum();
                assertEquals(0, totalFull,
                        "S2: Zero hidden source ChunkEvent.Load FULL promotions allowed, got " + sourceFullLoads);
                int fullTicketLevel = ChunkLevel.byStatus(ChunkStatus.FULL);
                for (ChunkHolder holder : getVisibleChunkHolders(server.overworld())) {
                    assertTrue(holder.getTicketLevel() > fullTicketLevel,
                            "S2: Hidden source Overworld chunk " + holder.getPos()
                                    + " must stay above FULL ticket level (>33), got " + holder.getTicketLevel());
                    assertNull(holder.getChunkIfPresent(ChunkStatus.FULL),
                            "S2: Hidden source Overworld chunk " + holder.getPos() + " must not be FULL");
                }
            });

            // ------------------------------------------------------------------
            // S4: Cheap safety net — verify a cold cube on a real Chunks3 cube worker
            //     actually PARKS via CubePending and does NOT block the worker pool
            // ------------------------------------------------------------------
            int warmCx = 38, warmCz = 38;
            SourceColumnSnapshot warmSnap = extractor.getSnapshot(AxisBands.Band.OVERWORLD, warmCx, warmCz);
            assertNotNull(warmSnap, "Pre-warmed column snapshot must succeed");

            int parkCx = 40, parkCy = 4, parkCz = 40;
            long parkKey = CubeKey.pack(parkCx, parkCy, parkCz);
            assertNull(extractor.getCached(AxisBands.Band.OVERWORLD, parkCx, parkCz));
            CompletableFuture<Void> parkGate = new CompletableFuture<>();
            extractor.setTestGateHook(key ->
                    key.band() == AxisBands.Band.OVERWORLD && key.chunkX() == parkCx && key.chunkZ() == parkCz
                            ? parkGate : null);
            CubeLease parkLease = null;
            CubeLease warmLease = null;
            try {
                parkLease = onServerGet(server, () -> cubes.lease(parkCx, parkCy, parkCz, parkCx, parkCy, parkCz));
                // If Chunks3 renames its cube worker threads, isCubeWorker() returns false, the worker blocks
                // waiting on parkGate instead of throwing CubePending, and parked.contains(parkKey) stays false!
                waitUntil(server, () -> isCubeParked(cubes, parkKey), 20_000,
                        "S4: cold cube on Chunks3 cube worker must park via CubePending instead of blocking");

                // While parkKey is still parked (gate held), an independent cached cube must still complete on workers.
                warmLease = onServerGet(server, () -> cubes.lease(warmCx, 4, warmCz, warmCx, 4, warmCz));
                warmLease.ready().get(15, TimeUnit.SECONDS);
                assertTrue(onServerGet(server, () -> isCubeParked(cubes, parkKey)),
                        "S4: cold cube must remain parked while gate is held and worker pool served warm cube");

                // Release gate -> parked cube wakes immediately on snapshot completion and loads cleanly.
                parkGate.complete(null);
                parkLease.ready().get(30, TimeUnit.SECONDS);
                assertTrue(onServerGet(server, () -> cubes.isLoaded(new BlockPos(parkCx << 4, parkCy << 4, parkCz << 4))),
                        "S4: parked cold cube must load after gate release");
                assertFalse(onServerGet(server, () -> isCubeParked(cubes, parkKey)),
                        "S4: loaded cube must no longer be parked");
            } finally {
                parkGate.complete(null);
                extractor.setTestGateHook(null);
                CubeLease pLease = parkLease;
                CubeLease wLease = warmLease;
                onServer(server, () -> {
                    if (pLease != null) pLease.close();
                    if (wLease != null) wLease.close();
                });
            }

            // ------------------------------------------------------------------
            // S1: Persistent async extraction failure must NOT hang loadNow or
            //     generateFresh, must record FailureRetries backoff, and must expire
            // ------------------------------------------------------------------
            int failLoadCx = 44, failLoadCz = 44;
            int failFreshCx = 45, failFreshCz = 45;
            int retryCx = 46, retryCz = 46;
            IllegalStateException boom = new IllegalStateException("S1 persistent extraction failure");
            extractor.setTestFailureHook(key ->
                    key.band() == AxisBands.Band.OVERWORLD
                            && ((key.chunkX() == failLoadCx && key.chunkZ() == failLoadCz)
                                    || (key.chunkX() == failFreshCx && key.chunkZ() == failFreshCz)
                                    || (key.chunkX() == retryCx && key.chunkZ() == retryCz))
                            ? boom : null);
            try {
                // 1a. loadNow on a cold persistently failing column must return null promptly (not hang)
                //     and record backoff in Chunks3's FailureRetries.
                long failLoadKey = CubeKey.pack(failLoadCx, 4, failLoadCz);
                CompletableFuture<Cube> loadNowFuture = CompletableFuture.supplyAsync(() -> {
                    try {
                        return onServerGet(server, () -> cubes.loadNow(failLoadCx, 4, failLoadCz));
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
                Cube loaded = loadNowFuture.get(30, TimeUnit.SECONDS);
                assertNull(loaded, "S1: loadNow on persistently failing extraction must return null, not hang");
                assertTrue(onServerGet(server, () -> hasRecordedFailure(cubes, failLoadKey)),
                        "S1: failed loadNow must record backoff in Chunks3 FailureRetries");
                assertEquals(0, extractor.activeLeaseCount(), "S1: failed extraction must not leak source leases");

                // 1b. generateFresh (//regen) on a separate cold persistently failing column must end with
                //     the real failure promptly (not hang).
                CompletableFuture<Throwable> freshFuture = CompletableFuture.supplyAsync(() -> {
                    try {
                        onServerGet(server, () -> cubes.generateFresh(CubeKey.pack(failFreshCx, 5, failFreshCz)));
                        return null;
                    } catch (Throwable t) {
                        return t;
                    }
                });
                Throwable freshErr = freshFuture.get(30, TimeUnit.SECONDS);
                assertNotNull(freshErr, "S1: generateFresh on persistently failing extraction must throw");
                assertTrue(hasMessage(freshErr, "S1 persistent extraction failure"),
                        "S1: generateFresh must propagate real extraction failure, got " + freshErr);

                // 1c. Expiry: with a short failure TTL, a later retry after the failure stops succeeds.
                extractor.setFailureTtlNanosForTest(TimeUnit.MILLISECONDS.toNanos(60));
                CompletableFuture<Throwable> transientFail = CompletableFuture.supplyAsync(() -> {
                    try {
                        onServerGet(server, () -> cubes.generateFresh(CubeKey.pack(retryCx, 4, retryCz)));
                        return null;
                    } catch (Throwable t) {
                        return t;
                    }
                });
                Throwable firstErr = transientFail.get(30, TimeUnit.SECONDS);
                assertNotNull(firstErr, "S1 expiry test: first attempt must fail with injected error");
                assertTrue(hasMessage(firstErr, "S1 persistent extraction failure"),
                        "S1 expiry test: expected injected failure, got " + firstErr);

                // Clear hook and wait past TTL -> subsequent generateFresh must succeed.
                extractor.setTestFailureHook(null);
                Thread.sleep(100);
                Map<Long, LevelChunkSection> recovered = onServerGet(server,
                        () -> cubes.generateFresh(CubeKey.pack(retryCx, 4, retryCz)));
                assertNotNull(recovered.get(CubeKey.pack(retryCx, 4, retryCz)),
                        "S1: after failure TTL expires, later retry must succeed");

                // 1d. Request made during an in-flight retry must join that retry's future even while
                //     recent failure memory still holds the earlier failure.
                extractor.setFailureTtlNanosForTest(TimeUnit.SECONDS.toNanos(4));
                int inFlightCx = 48, inFlightCz = 48;
                extractor.setTestFailureHook(key ->
                        key.band() == AxisBands.Band.OVERWORLD && key.chunkX() == inFlightCx && key.chunkZ() == inFlightCz
                                ? boom : null);
                CompletableFuture<SourceColumnSnapshot> failedFirst =
                        extractor.requestSnapshot(AxisBands.Band.OVERWORLD, inFlightCx, inFlightCz);
                assertThrows(Exception.class, () -> failedFirst.get(30, TimeUnit.SECONDS),
                        "S1 in-flight retry test: initial extraction must fail");
                assertNotNull(extractor.recentFailure(AxisBands.Band.OVERWORLD, inFlightCx, inFlightCz),
                        "S1 in-flight retry test: failure memory must hold recent failure");

                // Start a gated retry in flight while recentFailure is still unexpired.
                extractor.setTestFailureHook(null);
                CompletableFuture<Void> retryGate = new CompletableFuture<>();
                AtomicBoolean retryInFlight = new AtomicBoolean();
                extractor.setTestGateHook(key -> {
                    if (key.band() == AxisBands.Band.OVERWORLD
                            && key.chunkX() == inFlightCx && key.chunkZ() == inFlightCz) {
                        retryInFlight.set(true);
                        return retryGate;
                    }
                    return null;
                });
                try {
                    extractor.prefetchBatch(AxisBands.Band.OVERWORLD, List.of(new ChunkPos(inFlightCx, inFlightCz)));
                    waitUntil(server, retryInFlight::get, 30_000,
                            "S1 in-flight retry test: prefetch retry must enter inFlight");
                    assertNotNull(extractor.recentFailure(AxisBands.Band.OVERWORLD, inFlightCx, inFlightCz),
                            "S1 in-flight retry test: failure memory must still be present during in-flight retry");
                    CompletableFuture<SourceColumnSnapshot> duringRetry =
                            extractor.requestSnapshot(AxisBands.Band.OVERWORLD, inFlightCx, inFlightCz);
                    assertFalse(duringRetry.isDone(),
                            "S1: requestSnapshot during an in-flight retry must return the in-flight future, not cached failure");
                    retryGate.complete(null);
                    assertNotNull(duringRetry.get(30, TimeUnit.SECONDS),
                            "S1: future returned during in-flight retry must complete with the retry's snapshot");
                } finally {
                    retryGate.complete(null);
                    extractor.setTestGateHook(null);
                }

                // 1e. Injected capture Error must be wrapped in RuntimeException so Chunks3's produce()/untilReady()
                //     records the failure in FailureRetries and clears pending instead of leaving the cube stuck.
                int errAsyncCx = 49, errAsyncCz = 49;
                int errLoadCx = 50, errLoadCz = 50;
                int errFreshCx = 51, errFreshCz = 51;
                AssertionError captureError = new AssertionError("injected capture Error");
                extractor.setTestFailureHook(key ->
                        key.band() == AxisBands.Band.OVERWORLD
                                && ((key.chunkX() == errAsyncCx && key.chunkZ() == errAsyncCz)
                                        || (key.chunkX() == errLoadCx && key.chunkZ() == errLoadCz)
                                        || (key.chunkX() == errFreshCx && key.chunkZ() == errFreshCz))
                                ? captureError : null);
                long errAsyncKey = CubeKey.pack(errAsyncCx, 4, errAsyncCz);
                CubeLease errLease = onServerGet(server,
                        () -> cubes.lease(errAsyncCx, 4, errAsyncCz, errAsyncCx, 4, errAsyncCz));
                try {
                    waitUntil(server, () -> hasRecordedFailure(cubes, errAsyncKey), 30_000,
                            "Error blocker: async cube worker must record FailureRetries on injected Error");
                    onServer(server, () -> {
                        assertFalse(isCubePending(cubes, errAsyncKey),
                                "Error blocker: cube must not remain stuck in ServerCubeWorld.pending after injected Error");
                        assertFalse(isCubeParked(cubes, errAsyncKey),
                                "Error blocker: cube must not remain parked after injected Error");
                    });
                } finally {
                    onServer(server, errLease::close);
                }

                long errLoadKey = CubeKey.pack(errLoadCx, 4, errLoadCz);
                Cube errLoaded = CompletableFuture.supplyAsync(() -> {
                    try {
                        return onServerGet(server, () -> cubes.loadNow(errLoadCx, 4, errLoadCz));
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }).get(30, TimeUnit.SECONDS);
                assertNull(errLoaded, "Error blocker: loadNow must return null promptly on injected Error");
                assertTrue(onServerGet(server, () -> hasRecordedFailure(cubes, errLoadKey)),
                        "Error blocker: loadNow must record FailureRetries on injected Error");

                Throwable errFresh = CompletableFuture.supplyAsync(() -> {
                    try {
                        onServerGet(server, () -> cubes.generateFresh(CubeKey.pack(errFreshCx, 4, errFreshCz)));
                        return null;
                    } catch (Throwable thrown) {
                        return thrown;
                    }
                }).get(30, TimeUnit.SECONDS);
                assertNotNull(errFresh, "Error blocker: generateFresh must throw on injected Error");
                assertTrue(hasMessage(errFresh, "injected capture Error"),
                        "Error blocker: generateFresh must propagate injected Error, got " + errFresh);
            } finally {
                extractor.setTestFailureHook(null);
                extractor.setTestGateHook(null);
                extractor.setFailureTtlNanosForTest(TimeUnit.SECONDS.toNanos(4));
            }

            // ------------------------------------------------------------------
            // S3: prepareAround records in O(1) and flushes once per tick across
            //     all players (3 syncPrefetch calls total, not 3 * playerCount)
            // ------------------------------------------------------------------
            onServer(server, () -> {
                gen.clearPlayerPrefetches();
                long beforeSyncs = extractor.syncPrefetchCount();
                for (int i = 0; i < 20; i++) {
                    UUID pid = new UUID(0x53_0000L, i);
                    double y = (i % 3 == 0) ? 64.0 : ((i % 3 == 1) ? -320.0 : 704.0);
                    gen.prepareAround(new PlayerMotion(
                            pid,
                            50 + i, ((int) Math.floor(y)) >> 4, 50,
                            ((50 + i) << 4) + 8.0, y, (50 << 4) + 8.0,
                            0.6, 0.0, 0.0,
                            1.0, 0.0, 0.0,
                            3, 3));
                }
                assertEquals(beforeSyncs, extractor.syncPrefetchCount(),
                        "S3: prepareAround callbacks must only record motions and must not submit queues per player");

                gen.flushPlayerPrefetches();
                assertEquals(beforeSyncs + AxisWorlds.SOURCE_BANDS.length, extractor.syncPrefetchCount(),
                        "S3: flushPlayerPrefetches must merge and submit exactly once per source band per tick");

                gen.clearPlayerPrefetches();
            });

            // End-to-end NearPrefetch -> prepareAround -> tickServer flush warms directional + next-band columns.
            int prefCx = 60, prefCz = 60;
            ServerPlayer mover = loginMockPlayer(
                    server, UUID.fromString("00000000-0000-0000-0000-000000000509"), "PrefetchMover");
            waitUntil(server, () -> mover.getTags().contains(AxisWorlds.ARRIVED_TAG), 60_000, "mover arrival");
            onServer(server, () -> {
                mover.setYRot(-90.0F);
                mover.setXRot(0.0F);
                mover.moveTo((prefCx << 4) + 2.0, -48.0, (prefCz << 4) + 8.0, -90.0F, 0.0F);
                mover.serverLevel().getChunkSource().move(mover);
            });
            tickServer(server, 3);
            onServer(server, () -> {
                mover.setYRot(-90.0F);
                mover.setPos((prefCx << 4) + 8.0, -49.0, (prefCz << 4) + 8.0);
                mover.serverLevel().getChunkSource().move(mover);
            });
            tickServer(server, 3);
            waitUntil(server, () -> extractor.getCached(AxisBands.Band.NETHER, prefCx, prefCz) != null,
                    30_000, "prepareAround next-band Nether prefetch near Y=-48");
            waitUntil(server, () -> extractor.getCached(AxisBands.Band.OVERWORLD, prefCx + 1, prefCz) != null,
                    30_000, "prepareAround directional +X Overworld prefetch");
        } finally {
            server.stopAndJoin();
            NeoForge.EVENT_BUS.unregister(fullLoadListener);
        }
    }

    @SuppressWarnings("unchecked")
    private static Iterable<ChunkHolder> getVisibleChunkHolders(ServerLevel level) {
        try {
            Method getChunks = level.getChunkSource().chunkMap.getClass().getDeclaredMethod("getChunks");
            getChunks.setAccessible(true);
            return (Iterable<ChunkHolder>) getChunks.invoke(level.getChunkSource().chunkMap);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to inspect ChunkMap.getChunks() for S2 test", e);
        }
    }

    private static boolean isCubeParked(ServerCubeWorld cubes, long key) {
        try {
            Field parkedField = ServerCubeWorld.class.getDeclaredField("parked");
            parkedField.setAccessible(true);
            Object parked = parkedField.get(cubes);
            Method contains = parked.getClass().getDeclaredMethod("contains", long.class);
            contains.setAccessible(true);
            return Boolean.TRUE.equals(contains.invoke(parked, key));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to inspect ServerCubeWorld.parked for S4 safety net", e);
        }
    }

    private static boolean isCubePending(ServerCubeWorld cubes, long key) {
        try {
            Field pendingField = ServerCubeWorld.class.getDeclaredField("pending");
            pendingField.setAccessible(true);
            Object pending = pendingField.get(cubes);
            Method contains = pending.getClass().getDeclaredMethod("contains", long.class);
            contains.setAccessible(true);
            return Boolean.TRUE.equals(contains.invoke(pending, key));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to inspect ServerCubeWorld.pending for Error blocker test", e);
        }
    }

    private static boolean hasRecordedFailure(ServerCubeWorld cubes, long key) {
        try {
            Field retriesField = ServerCubeWorld.class.getDeclaredField("failureRetries");
            retriesField.setAccessible(true);
            Object retries = retriesField.get(cubes);
            Method state = retries.getClass().getDeclaredMethod("state", long.class);
            state.setAccessible(true);
            return state.invoke(retries, key) != null;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to inspect ServerCubeWorld.failureRetries for S1 test", e);
        }
    }

    private static boolean hasMessage(Throwable t, String needle) {
        for (Throwable cur = t; cur != null; cur = cur.getCause()) {
            if (cur.getMessage() != null && cur.getMessage().contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
