package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Pair;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * S10 streaming benchmark: measures realistic straight-line player travel at sprint (~5.6 b/s)
 * and elytra (~30 b/s) speeds across fresh Nether, Overworld, End main island, and End outer island
 * terrain, plus straight-line amortized extraction time per column.
 *
 * <p>Reports numbers without asserting timing thresholds.
 */
class AxisStreamingBenchmarkTest {
    private static final long SEED = 424242L;
    private static final UUID STREAMER_UUID = UUID.fromString("22222222-3333-4444-5555-666666666666");
    private static final double SPRINT_BLOCKS_PER_TICK = 5.6 / 20.0;
    private static final double ELYTRA_BLOCKS_PER_TICK = 30.0 / 20.0;

    @Test
    void measureRealisticStreamingAcrossAllLayers(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 6);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            ServerLevel srcEnd = AxisWorlds.sourceEnd(server);
            assertNotNull(axis);
            assertNotNull(srcEnd);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(extractor);

            // Locate populated End outer island areas via End City structure coordinates (outside the 1000-block void ring).
            BlockPos outerCityA = locateStructure(server, srcEnd, BuiltinStructures.END_CITY, new BlockPos(1800, 64, 0), 32);
            BlockPos outerCityB = locateStructure(server, srcEnd, BuiltinStructures.END_CITY, new BlockPos(-1800, 64, 1800), 32);
            BlockPos outerCityC = locateStructure(server, srcEnd, BuiltinStructures.END_CITY, new BlockPos(0, 64, -1800), 32);
            assertNotNull(outerCityA, "Expected outer End island city A");
            assertNotNull(outerCityB, "Expected outer End island city B");
            assertNotNull(outerCityC, "Expected outer End island city C");
            report("[AxisStreamSetup] outerEndCities A=%s B=%s C=%s", outerCityA, outerCityB, outerCityC);

            // 1. Direct straight-line amortized frontier column extraction (8 consecutive fresh columns).
            benchmarkStraightLineExtraction(extractor, "NETHER", AxisBands.Band.NETHER, 100, 10, 8);
            benchmarkStraightLineExtraction(extractor, "OVERWORLD", AxisBands.Band.OVERWORLD, 100, 10, 8);
            benchmarkStraightLineExtraction(extractor, "END_MAIN", AxisBands.Band.END, -4, 0, 8);
            benchmarkStraightLineExtraction(extractor, "END_OUTER", AxisBands.Band.END,
                    (outerCityA.getX() >> 4) - 3, outerCityA.getZ() >> 4, 8);

            // 2. Login fake player and wait for initial arrival (report-only, never fails CI on timeout).
            ServerPlayer player = loginMockPlayer(server, STREAMER_UUID, "AxisStreamer");
            if (!waitUntilQuiet(server, () -> player.getTags().contains(AxisWorlds.ARRIVED_TAG), 60_000)) {
                report("[AxisStreamSetup] initial arrival did not complete within 60s; continuing benchmark");
            }

            // 3. Real-time wall-clock 20-Hz fake player streaming (sprint 5.6 b/s & elytra 30 b/s) in each layer.
            // Use fresh, disjoint lanes so sprint and elytra both hit cold frontier terrain.
            benchmarkPlayerTravel(server, cubes, player, "NETHER", "sprint_5.6bps",
                    200 * 16 + 8, -336, 40 * 16 + 8, SPRINT_BLOCKS_PER_TICK, 4);
            benchmarkPlayerTravel(server, cubes, player, "NETHER", "elytra_30bps",
                    200 * 16 + 8, -336, 80 * 16 + 8, ELYTRA_BLOCKS_PER_TICK, 6);

            benchmarkPlayerTravel(server, cubes, player, "OVERWORLD", "sprint_5.6bps",
                    200 * 16 + 8, 120, 40 * 16 + 8, SPRINT_BLOCKS_PER_TICK, 4);
            benchmarkPlayerTravel(server, cubes, player, "OVERWORLD", "elytra_30bps",
                    200 * 16 + 8, 120, 80 * 16 + 8, ELYTRA_BLOCKS_PER_TICK, 6);

            // End main island (populated dragon island & obsidian pillars, y = 704)
            benchmarkPlayerTravel(server, cubes, player, "END_MAIN", "sprint_5.6bps",
                    -32, 704, 16, SPRINT_BLOCKS_PER_TICK, 4);
            benchmarkPlayerTravel(server, cubes, player, "END_MAIN", "elytra_30bps",
                    -48, 704, -32, ELYTRA_BLOCKS_PER_TICK, 6);

            // End outer islands (populated outer islands around End Cities B and C, y = 704)
            benchmarkPlayerTravel(server, cubes, player, "END_OUTER", "sprint_5.6bps",
                    outerCityB.getX() - 32, 704, outerCityB.getZ(), SPRINT_BLOCKS_PER_TICK, 4);
            benchmarkPlayerTravel(server, cubes, player, "END_OUTER", "elytra_30bps",
                    outerCityC.getX() - 48, 704, outerCityC.getZ(), ELYTRA_BLOCKS_PER_TICK, 6);
        } finally {
            server.stopAndJoin();
        }
    }

    private static void report(String fmt, Object... args) {
        String msg = String.format(fmt, args);
        AxisMundi.LOGGER.info("{}", msg);
        System.out.println(msg);
        System.out.flush();
    }

    private static BlockPos locateStructure(
            AxisTestServer server, ServerLevel level, ResourceKey<Structure> key, BlockPos origin, int radius) throws Exception {
        return onServerGet(server, () -> {
            Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            Optional<Holder.Reference<Structure>> holder = registry.getHolder(key);
            if (holder.isEmpty()) return null;
            Pair<BlockPos, Holder<Structure>> pair = level.getChunkSource().getGenerator()
                    .findNearestMapStructure(level, HolderSet.direct(holder.get()), origin, radius, false);
            return pair != null ? pair.getFirst() : null;
        });
    }

    private static void benchmarkStraightLineExtraction(
            SourceLayerExtractor extractor, String label, AxisBands.Band band, int startCx, int cz, int count) {
        long t0 = System.nanoTime();
        long firstNs = 0;
        int nonEmptyChunks = 0;
        for (int i = 0; i < count; i++) {
            long c0 = System.nanoTime();
            SourceColumnSnapshot snap = extractor.getSnapshot(band, startCx + i, cz);
            long dt = System.nanoTime() - c0;
            if (i == 0) firstNs = dt;
            if (snap != null && hasNonAir(snap)) nonEmptyChunks++;
        }
        long totalNs = System.nanoTime() - t0;
        double amortizedMs = (totalNs / 1_000_000.0) / count;
        double steadyMs = count > 1 ? ((totalNs - firstNs) / 1_000_000.0) / (count - 1) : amortizedMs;
        report("[AxisStreamExtract] layer=%s cols=%d populated=%d first=%.1fms steady=%.1fms/col amortized=%.1fms/col total=%.1fms",
                label, count, nonEmptyChunks,
                firstNs / 1_000_000.0,
                steadyMs,
                amortizedMs,
                totalNs / 1_000_000.0);
    }

    private static boolean hasNonAir(SourceColumnSnapshot snap) {
        int minY = snap.minNativeSectionY();
        for (int i = 0; i < snap.sectionCount(); i++) {
            SourceColumnSnapshot.SectionCopy sec = snap.sectionForNativeY(minY + i);
            if (sec != null && sec.states().maybeHas(s -> !s.isAir())) return true;
        }
        return false;
    }

    private static void benchmarkPlayerTravel(
            AxisTestServer server,
            ServerCubeWorld cubes,
            ServerPlayer player,
            String layer,
            String mode,
            double startX,
            int y,
            double z,
            double blocksPerTick,
            int chunksToTraverse) throws Exception {
        // Place player at start facing +X (yaw = -90) and wait until immediate starting cube is loaded.
        onServer(server, () -> {
            player.setYRot(-90.0F);
            player.setXRot(0.0F);
            player.moveTo(startX, y, z, -90.0F, 0.0F);
            player.setDeltaMovement(blocksPerTick, 0.0, 0.0);
            player.serverLevel().getChunkSource().move(player);
        });
        BlockPos startPos = BlockPos.containing(startX, y, z);
        if (!waitUntilQuiet(server, () -> cubes.isLoaded(startPos), 30_000)) {
            report("[AxisStreamTravel] layer=%s mode=%s chunks=%d arrivedInTime=0/%d (0%%) startCube=did_not_arrive_within_30s",
                    layer, mode, chunksToTraverse, chunksToTraverse);
            return;
        }
        // 1 second steady-state standing so initial view horizon starts streaming like real play.
        Thread.sleep(1000);

        int startCx = startPos.getX() >> 4;
        int lastCheckedCx = startCx;
        int totalEntered = 0;
        int arrivedInTime = 0;
        long totalLagMs = 0;
        long maxLagMs = 0;

        int startServerTick = server.getTickCount();
        double x = startX;
        int totalSteps = (int) Math.ceil((chunksToTraverse * 16.0) / blocksPerTick);
        long runStartNs = System.nanoTime();
        long nextStepNs = runStartNs;

        for (int step = 0; step < totalSteps; step++) {
            x += blocksPerTick;
            final double fx = x;
            // Real-time 20 Hz player movement (does not freeze fake client if server stalls).
            server.execute(() -> {
                player.setYRot(-90.0F);
                player.setDeltaMovement(blocksPerTick, 0.0, 0.0);
                player.setPos(fx, y, z);
                player.serverLevel().getChunkSource().move(player);
            });

            nextStepNs += 50_000_000L;
            long sleepNs = nextStepNs - System.nanoTime();
            if (sleepNs > 1_000_000L) {
                Thread.sleep(sleepNs / 1_000_000L);
            }

            int curCx = ((int) Math.floor(fx)) >> 4;
            if (curCx > lastCheckedCx) {
                lastCheckedCx = curCx;
                totalEntered++;
                BlockPos at = BlockPos.containing(fx, y, z);
                long checkT0 = System.nanoTime();
                boolean loadedNow = checkLoadedQuick(server, cubes, at, 150);
                if (loadedNow) {
                    arrivedInTime++;
                } else {
                    long waitDeadline = System.currentTimeMillis() + 5_000;
                    boolean eventually = false;
                    while (System.currentTimeMillis() < waitDeadline) {
                        if (checkLoadedQuick(server, cubes, at, 500)) {
                            eventually = true;
                            break;
                        }
                        Thread.sleep(25);
                    }
                    long lagMs = (System.nanoTime() - checkT0) / 1_000_000L;
                    totalLagMs += lagMs;
                    if (lagMs > maxLagMs) maxLagMs = lagMs;
                    // Reset nextStepNs so subsequent chunks measure their own arrival fairly.
                    nextStepNs = System.nanoTime();
                    if (!eventually) {
                        report("[AxisStreamTravel] layer=%s mode=%s chunk=%d NOT loaded within 5s", layer, mode, curCx);
                    }
                }
            }
        }

        long elapsedMs = (System.nanoTime() - runStartNs) / 1_000_000L;
        int ticksAdvanced = Math.max(1, server.getTickCount() - startServerTick);
        double effectiveTps = ticksAdvanced / Math.max(0.001, elapsedMs / 1000.0);
        double amortizedMsPerChunk = totalEntered > 0 ? (double) elapsedMs / totalEntered : 0.0;
        report("[AxisStreamTravel] layer=%s mode=%s chunks=%d arrivedInTime=%d/%d (%d%%) avgLag=%dms maxLag=%dms effTPS=%.1f amortized=%.1fms/chunk total=%dms",
                layer, mode, totalEntered, arrivedInTime, totalEntered,
                totalEntered > 0 ? (arrivedInTime * 100 / totalEntered) : 100,
                totalEntered > 0 ? (totalLagMs / totalEntered) : 0,
                maxLagMs,
                effectiveTps,
                amortizedMsPerChunk,
                elapsedMs);
    }

    private static boolean checkLoadedQuick(AxisTestServer server, ServerCubeWorld cubes, BlockPos pos, long timeoutMs) {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        server.execute(() -> {
            try {
                f.complete(cubes.isLoaded(pos));
            } catch (Throwable t) {
                f.complete(false);
            }
        });
        try {
            return f.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean waitUntilQuiet(
            AxisTestServer server, java.util.function.BooleanSupplier condition, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (checkConditionQuick(server, condition, 2_000)) return true;
            Thread.sleep(25);
        }
        return false;
    }

    private static boolean checkConditionQuick(
            AxisTestServer server, java.util.function.BooleanSupplier condition, long timeoutMs) {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        server.execute(() -> {
            try {
                f.complete(condition.getAsBoolean());
            } catch (Throwable t) {
                f.complete(false);
            }
        });
        try {
            return f.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            return false;
        }
    }
}
