package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Pair;
import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.axismundi.mixin.ChunkMapInvoker;
import io.github.pirut.axismundi.mixin.ServerChunkCacheAccessor;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Focused regression tests for Sol Round-2 findings N1, N2, and N3.
 */
class AxisCoreRound2Test {
    private static final long SEED = 424242L;
    private static final TicketType<ChunkPos> TEST_HOLD_TICKET =
            TicketType.create("axismundi_n1_hold", Comparator.comparingLong(ChunkPos::toLong));

    /**
     * N1 [blocker]: Restoring vanilla proto saves on hidden source levels prevents losing cross-border
     * decorations and structure payloads (fortress Blaze spawner &amp; loot chest) across staggered
     * chunk unloads (where the StructureStart chunk stays loaded while the target chunk unloads) and
     * across a full server restart.
     */
    @Test
    void n1StaggeredUnloadAndRestartPreservesTerrainSpawnerAndLootChest(@TempDir Path tempDir) throws Exception {
        ChunkPos spawnerChunk = null;
        ChunkPos chestChunk = null;
        ChunkPos startChunk = null;
        SourceColumnSnapshot nativeSpawnerSnap = null;
        SourceColumnSnapshot nativeChestSnap = null;
        CompoundTag nativeSpawnerBe = null;
        CompoundTag nativeChestBe = null;

        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 4);
        try {
            ServerLevel srcNether = AxisWorlds.sourceNether(server);
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(srcNether);
            assertNotNull(extractor);

            BlockPos fortressPos = locateStructure(server, srcNether, BuiltinStructures.FORTRESS, BlockPos.ZERO, 64);
            assertNotNull(fortressPos, "Expected vanilla Nether fortress near origin");
            int fcx = fortressPos.getX() >> 4;
            int fcz = fortressPos.getZ() >> 4;

            Registry<Structure> structReg = srcNether.registryAccess().registryOrThrow(Registries.STRUCTURE);
            Structure fortressStruct = structReg.getOrThrow(BuiltinStructures.FORTRESS);

            // Find both a Blaze spawner chunk and a fortress loot chest chunk in the same fortress.
            for (int r = 0; r <= 7 && (spawnerChunk == null || chestChunk == null); r++) {
                for (int dz = -r; dz <= r && (spawnerChunk == null || chestChunk == null); dz++) {
                    for (int dx = -r; dx <= r && (spawnerChunk == null || chestChunk == null); dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        int cx = fcx + dx;
                        int cz = fcz + dz;
                        SourceColumnSnapshot snap = extractor.getSnapshot(AxisBands.Band.NETHER, cx, cz);
                        assertNotNull(snap);
                        for (CompoundTag be : snap.blockEntities()) {
                            String id = be.getString("id");
                            if (spawnerChunk == null && "minecraft:mob_spawner".equals(id)) {
                                spawnerChunk = new ChunkPos(cx, cz);
                                nativeSpawnerSnap = snap;
                                nativeSpawnerBe = be.copy();
                            }
                            if (chestChunk == null && "minecraft:chest".equals(id) && be.contains("LootTable")) {
                                chestChunk = new ChunkPos(cx, cz);
                                nativeChestSnap = snap;
                                nativeChestBe = be.copy();
                            }
                        }
                    }
                }
            }

            assertNotNull(spawnerChunk, "Expected Nether fortress Blaze spawner chunk");
            assertNotNull(chestChunk, "Expected Nether fortress loot chest chunk");

            // Read the fortress StructureStart chunk referenced by spawnerChunk from the already-loaded
            // ChunkHolder (without adding a vanilla UNKNOWN ticket).
            final ChunkPos targetSpawner = spawnerChunk;
            final ChunkPos targetChest = chestChunk;
            startChunk = onServerGet(server, () -> {
                ChunkMapInvoker inv = (ChunkMapInvoker) srcNether.getChunkSource().chunkMap;
                ChunkHolder h = inv.axismundi$getVisibleChunkIfPresent(targetSpawner.toLong());
                if (h != null) {
                    ChunkAccess chunk = h.getLatestChunk();
                    if (chunk != null) {
                        var refs = chunk.getReferencesForStructure(fortressStruct);
                        if (!refs.isEmpty()) {
                            return new ChunkPos(refs.iterator().nextLong());
                        }
                    }
                }
                return new ChunkPos(fcx, fcz);
            });
            assertNotNull(startChunk);
            final ChunkPos heldStart = startChunk;
            // Level 43 (STRUCTURE_STARTS) propagates only to radius 1 (level 44); chunks at Chebyshev dist >= 2 unload.
            final int holdLevel = ChunkLevel.byStatus(ChunkStatus.STRUCTURE_STARTS);
            final boolean holdStartDistinct = chebyshev(heldStart, targetSpawner) >= 2
                    && chebyshev(heldStart, targetChest) >= 2;

            // Staggered unload: hold startChunk loaded at level 43 while releasing ALL extractor leases
            // and flushing unloads on srcNether so target chunks unload completely.
            onServer(server, () -> {
                extractor.releaseRetainedLeases();
                ServerChunkCache cs = srcNether.getChunkSource();
                DistanceManager dm = ((ServerChunkCacheAccessor) cs).axismundi$distanceManager();
                if (holdStartDistinct) {
                    dm.addTicket(TEST_HOLD_TICKET, heldStart, holdLevel, heldStart);
                }
                ((ServerChunkCacheAccessor) cs).axismundi$runDistanceManagerUpdates();
                for (int i = 0; i < 12; i++) {
                    cs.tick(() -> true, false);
                }
            });

            // Verify target chunks actually unloaded from srcNether ChunkMap (and startChunk stayed loaded if distinct).
            Boolean unloaded = onServerGet(server, () -> {
                ChunkMapInvoker inv = (ChunkMapInvoker) srcNether.getChunkSource().chunkMap;
                ChunkHolder h1 = inv.axismundi$getVisibleChunkIfPresent(targetSpawner.toLong());
                ChunkHolder h2 = inv.axismundi$getVisibleChunkIfPresent(targetChest.toLong());
                ChunkHolder hs = inv.axismundi$getVisibleChunkIfPresent(heldStart.toLong());
                return h1 == null && h2 == null && (!holdStartDistinct || hs != null);
            });
            assertTrue(unloaded, "N1 precondition: target spawner and chest chunks must unload before staggered reload");

            try {
                extractor.clearCache();
                SourceColumnSnapshot reloadedSpawner = extractor.getSnapshot(AxisBands.Band.NETHER, targetSpawner.x, targetSpawner.z);
                SourceColumnSnapshot reloadedChest = extractor.getSnapshot(AxisBands.Band.NETHER, targetChest.x, targetChest.z);
                assertNotNull(reloadedSpawner);
                assertNotNull(reloadedChest);

                assertColumnMatchesNative("N1 staggered-unload spawner chunk", nativeSpawnerSnap, reloadedSpawner);
                assertColumnMatchesNative("N1 staggered-unload chest chunk", nativeChestSnap, reloadedChest);
                assertBlockEntityPresent("N1 staggered-unload spawner BE", reloadedSpawner, nativeSpawnerBe);
                assertBlockEntityPresent("N1 staggered-unload chest BE", reloadedChest, nativeChestBe);
            } finally {
                onServer(server, () -> {
                    ServerChunkCache cs = srcNether.getChunkSource();
                    DistanceManager dm = ((ServerChunkCacheAccessor) cs).axismundi$distanceManager();
                    if (holdStartDistinct) {
                        dm.removeTicket(TEST_HOLD_TICKET, heldStart, holdLevel, heldStart);
                        ((ServerChunkCacheAccessor) cs).axismundi$runDistanceManagerUpdates();
                    }
                });
            }
        } finally {
            server.stopAndJoin();
        }

        // Verify vanilla actually persisted source proto chunks to DIM-1/region on disk.
        Path netherRegionDir = tempDir.resolve("axis-core-test").resolve("DIM-1").resolve("region");
        assertTrue(Files.isDirectory(netherRegionDir), "N1: DIM-1/region directory must exist with saved source proto chunks");
        try (Stream<Path> files = Files.list(netherRegionDir)) {
            long mcaCount = files.filter(p -> p.getFileName().toString().endsWith(".mca")).count();
            assertTrue(mcaCount > 0, "N1: Expected saved .mca proto region files in DIM-1/region, got " + mcaCount);
        }

        // Boot 2: Full server restart on the same world directory — verify terrain, spawner, and loot chest still match native.
        AxisTestServer restarted = AxisTestServer.boot(tempDir, SEED, 4);
        try {
            SourceLayerExtractor extractor2 = AxisWorlds.extractor(restarted);
            assertNotNull(extractor2);
            SourceColumnSnapshot afterRestartSpawner = extractor2.getSnapshot(AxisBands.Band.NETHER, spawnerChunk.x, spawnerChunk.z);
            SourceColumnSnapshot afterRestartChest = extractor2.getSnapshot(AxisBands.Band.NETHER, chestChunk.x, chestChunk.z);
            assertNotNull(afterRestartSpawner);
            assertNotNull(afterRestartChest);

            assertColumnMatchesNative("N1 post-restart spawner chunk", nativeSpawnerSnap, afterRestartSpawner);
            assertColumnMatchesNative("N1 post-restart chest chunk", nativeChestSnap, afterRestartChest);
            assertBlockEntityPresent("N1 post-restart spawner BE", afterRestartSpawner, nativeSpawnerBe);
            assertBlockEntityPresent("N1 post-restart chest BE", afterRestartChest, nativeChestBe);
        } finally {
            restarted.stopAndJoin();
        }
    }

    /**
     * N2 [should] (S7): When the entire initially searched r<=16 box AND the spawn column up through
     * Overworld ceiling (Y=319) are obstructed by solid blocks, {@link AxisRespawn#resolveSafeOverworldSpawn}
     * must return either {@code null} or a spot with verified loaded solid support, open feet, and open head.
     * When every candidate reachable by the bounded synchronous search (r<=16 surface box AND center column
     * through Y=335) is deterministically obstructed, it must return {@code null} and hand off to async
     * pending-hold via {@link AxisRespawn#worldSpawnTransition}.
     */
    @Test
    void n2FullyObstructedSpawnExpandsAndRequiresVerifiedSupportFeetAndHead(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);
            AxisGenerator gen = (AxisGenerator) cubes.generator();
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(extractor);

            int obsX = 480;
            int obsZ = 480;
            int obsCx = obsX >> 4;
            int obsCz = obsZ >> 4;

            // Pre-extract the 3x3 source columns BEFORE computing estY/estCy so AxisGenerator.surfaceY()
            // uses the final cached heightmap (never shifting between setup and resolveSafeOverworldSpawn).
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    assertNotNull(extractor.getSnapshot(AxisBands.Band.OVERWORLD, obsCx + dx, obsCz + dz));
                }
            }

            int estY = Math.max(gen.surfaceY(obsX, obsZ), gen.waterY(obsX, obsZ));
            int clampedEstY = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1, estY));
            int estCy = clampedEstY >> 4;
            int loadedMinY = (estCy - 1) << 4;
            int loadedMaxY = ((estCy + 2) << 4) - 1;

            // Pin every cube in the bounded sync search footprint so ServerCubeWorld.tick() cannot unload
            // our stone obstruction between Case 1 and Case 2.
            CubeLease surfaceLease = onServerGet(server, () ->
                    cubes.lease(obsCx - 1, estCy - 1, obsCz - 1, obsCx + 1, estCy + 1, obsCz + 1));
            CubeLease columnLease = onServerGet(server, () ->
                    cubes.lease(obsCx, estCy + 2, obsCz, obsCx, AxisBands.OVERWORLD_MAX_CUBE_Y + 1, obsCz));
            try {
                surfaceLease.ready().get(60, TimeUnit.SECONDS);
                columnLease.ready().get(60, TimeUnit.SECONDS);

                // Case 1: Obstruct r<=16 across [loadedMinY, loadedMaxY] AND center column up through Y=319,
                // leaving Y=320 open on the roof. Contract: result is either null or verified safe landing.
                Vec3 roofLanding = onServerGet(server, () -> {
                    fillSolidFast(cubes, obsX - 16, loadedMinY, obsZ - 16, obsX + 16, loadedMaxY, obsZ + 16);
                    fillSolidFast(cubes, obsX, (estCy + 2) << 4, obsZ, obsX, AxisBands.OVERWORLD_MAX_Y, obsZ);
                    return AxisRespawn.resolveSafeOverworldSpawn(axis, obsX, obsZ);
                });
                if (roofLanding != null) {
                    assertSafeLoadedLanding(server, cubes, "N2 roof-at-319", roofLanding);
                }

                // Case 2 (N2+X3): Deterministically obstruct EVERY candidate reachable by the bounded sync search
                // (all r<=16 surface cubes AND the center column through Y=335 / OVERWORLD_MAX_CUBE_Y + 1).
                // Regardless of runner speed, resolveSafeOverworldSpawn MUST exhaust and return null, and
                // worldSpawnTransition MUST register async pending-hold rather than returning an unchecked spot.
                ServerPlayer player = loginMockPlayer(
                        server, UUID.fromString("00000000-0000-0000-0000-000000000202"), "N2HoldTester");
                onServer(server, () -> {
                    // Fill full 16x16 center cube column from estCy+2 through OVERWORLD_MAX_CUBE_Y+1 (Y=335)
                    // so no block inside loaded columnLease cubes (e.g. obsX+1 at Y=(estCy+2)<<4) remains open.
                    fillSolidFast(cubes, obsCx << 4, (estCy + 2) << 4, obsCz << 4,
                            (obsCx << 4) + 15, ((AxisBands.OVERWORLD_MAX_CUBE_Y + 2) << 4) - 1, (obsCz << 4) + 15);

                    Vec3 exhaustedSync = AxisRespawn.resolveSafeOverworldSpawn(axis, obsX, obsZ);
                    assertNull(exhaustedSync,
                            "N2+X3: Exhausted bounded sync search must return null rather than an unchecked obstructed coordinate");

                    server.overworld().setDefaultSpawnPos(new BlockPos(obsX, clampedEstY, obsZ), 0.0F);
                    assertEquals(obsX, axis.getSharedSpawnPos().getX());
                    assertEquals(obsZ, axis.getSharedSpawnPos().getZ());
                    ServerPlayer respawned = server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
                    respawned.connection.player = respawned;
                    assertTrue(CubicEvents.hasPendingArrival(respawned),
                            "N2+X3: Exhausted sync search must hand off to CubicEvents.arriveWhenReady (same path as first login)");
                    assertFalse(respawned.isNoGravity(), "Y2/Y5: Deferred respawn must NOT set NoGravity");
                    assertFalse(respawned.isInvulnerable(), "Y2/Y5: Deferred respawn must NOT set Invulnerable");
                });
            } finally {
                onServer(server, () -> {
                    surfaceLease.close();
                    columnLease.close();
                });
            }
        } finally {
            server.stopAndJoin();
        }
    }

    /**
     * N3 [should]: When a fatal chunk-generation error has set {@code MinecraftServer.fatalException},
     * {@link AxisWorlds#onServerStopping(MinecraftServer)} (invoked at {@code stopServer} HEAD) must
     * still release every level-34 {@code SOURCE_GEN} ticket in {@code finally} and must NOT rethrow
     * out of the hook before vanilla saves players and worlds. Also verifies the test harness detects
     * uncaught server errors on shutdown.
     */
    @Test
    void n3FatalExceptionDuringShutdownReleasesTicketsWithoutEscapingHook(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 4);
        Field fatalField = MinecraftServer.class.getDeclaredField("fatalException");
        fatalField.setAccessible(true);
        @SuppressWarnings("unchecked")
        AtomicReference<RuntimeException> fatalRef = (AtomicReference<RuntimeException>) fatalField.get(null);

        try {
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(extractor);

            assertNotNull(extractor.getSnapshot(AxisBands.Band.OVERWORLD, 30, 30));
            assertTrue(extractor.totalHeldLeaseCount() > 0, "N3 precondition: retained leases must be held before stop");

            CompletableFuture<SourceColumnSnapshot> pending = extractor.requestSnapshot(AxisBands.Band.OVERWORLD, 35, 35);
            RuntimeException simulatedFatal = new RuntimeException("Simulated fatal chunk-generation error (N3)");

            Throwable escaped = onServerGet(server, () -> {
                MinecraftServer.setFatalException(simulatedFatal);
                try {
                    AxisWorlds.onServerStopping(server);
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    fatalRef.set(null);
                }
            });

            assertNull(escaped, "N3: Shutdown drain failure must NOT escape stopServer HEAD hook: " + escaped);
            assertTrue(extractor.isClosed(), "N3: Extractor must be closed");
            assertEquals(0, extractor.activeLeaseCount(), "N3: Active leases must be released in finally");
            assertEquals(0, extractor.totalHeldLeaseCount(), "N3: All SOURCE_GEN tickets must be released in finally");
            assertTrue(pending.isDone(), "N3: Pending caller future must complete on close");

            // Also verify AxisTestHarness.stopAndJoin() detects and fails on recorded server/shutdown exceptions.
            server.recordServerErrorForTest(new IllegalStateException("Synthetic shutdown error for harness check"));
            AssertionError detected = assertThrows(AssertionError.class, server::stopAndJoin,
                    "N3: AxisTestHarness must detect shutdown/server exceptions");
            assertNotNull(detected.getCause());
            assertTrue(detected.getCause().getMessage().contains("Synthetic shutdown error"));
        } finally {
            fatalRef.set(null);
            if (server.isRunning()) {
                server.stopAndJoin();
            }
        }
    }

    private static int chebyshev(ChunkPos a, ChunkPos b) {
        return Math.max(Math.abs(a.x - b.x), Math.abs(a.z - b.z));
    }

    private static void fillSolidFast(
            ServerCubeWorld cubes, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int cy = minY >> 4; cy <= maxY >> 4; cy++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
                    Cube cube = cubes.cubeAtBlock(cx << 4, cy << 4, cz << 4);
                    if (cube == null) continue;
                    int x0 = Math.max(minX, cx << 4) & 15;
                    int x1 = Math.min(maxX, (cx << 4) + 15) & 15;
                    int y0 = Math.max(minY, cy << 4) & 15;
                    int y1 = Math.min(maxY, (cy << 4) + 15) & 15;
                    int z0 = Math.max(minZ, cz << 4) & 15;
                    int z1 = Math.min(maxZ, (cz << 4) + 15) & 15;
                    for (int ly = y0; ly <= y1; ly++) {
                        for (int lz = z0; lz <= z1; lz++) {
                            for (int lx = x0; lx <= x1; lx++) {
                                cube.section.setBlockState(lx, ly, lz, stone, false);
                            }
                        }
                    }
                    cube.markModified();
                }
            }
        }
    }

    private static void assertSafeLoadedLanding(
            AxisTestServer server, ServerCubeWorld cubes, String label, Vec3 landing) throws Exception {
        onServer(server, () -> {
            BlockPos feet = BlockPos.containing(landing.x, landing.y, landing.z);
            BlockPos below = feet.below();
            BlockPos head = feet.above();
            assertTrue(cubes.isLoaded(below) && cubes.isLoaded(feet) && cubes.isLoaded(head),
                    label + ": Fallback landing must have loaded support/feet/head cubes, got " + landing);
            BlockState belowState = cubes.getBlockState(below);
            BlockState feetState = cubes.getBlockState(feet);
            BlockState headState = cubes.getBlockState(head);
            assertFalse(belowState.isAir() || belowState.canBeReplaced() || belowState.is(Blocks.VOID_AIR),
                    label + ": Support below fallback must be solid loaded block, got " + belowState + " at " + below);
            assertFalse(feetState.is(Blocks.VOID_AIR) || feetState.blocksMotion(),
                    label + ": Feet at fallback must be open (not inside solid blocks!), got " + feetState + " at " + feet);
            assertFalse(headState.is(Blocks.VOID_AIR) || headState.blocksMotion(),
                    label + ": Head at fallback must be open (not inside solid blocks!), got " + headState + " at " + head);
        });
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

    private static void assertColumnMatchesNative(
            String label, SourceColumnSnapshot expected, SourceColumnSnapshot actual) {
        assertEquals(expected.minNativeSectionY(), actual.minNativeSectionY(), label + " minNativeSectionY");
        assertEquals(expected.sectionCount(), actual.sectionCount(), label + " sectionCount");
        for (int i = 0; i < expected.sectionCount(); i++) {
            int secY = expected.minNativeSectionY() + i;
            SourceColumnSnapshot.SectionCopy expSec = expected.sectionForNativeY(secY);
            SourceColumnSnapshot.SectionCopy actSec = actual.sectionForNativeY(secY);
            assertNotNull(expSec, label + " expected section " + secY);
            assertNotNull(actSec, label + " actual section " + secY);
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState exp = expSec.states().get(lx, ly, lz);
                        BlockState act = actSec.states().get(lx, ly, lz);
                        if (!exp.equals(act)) {
                            fail(label + " block mismatch at local (" + lx + "," + ((secY << 4) + ly) + "," + lz
                                    + "): expected " + exp + " but got " + act);
                        }
                    }
                }
            }
        }
    }

    private static void assertBlockEntityPresent(String label, SourceColumnSnapshot snapshot, CompoundTag expectedBe) {
        Map<BlockPos, CompoundTag> byPos = new HashMap<>();
        for (CompoundTag be : snapshot.blockEntities()) {
            byPos.put(new BlockPos(be.getInt("x"), be.getInt("y"), be.getInt("z")), be);
        }
        BlockPos pos = new BlockPos(expectedBe.getInt("x"), expectedBe.getInt("y"), expectedBe.getInt("z"));
        CompoundTag actualBe = byPos.get(pos);
        assertNotNull(actualBe, label + ": missing block entity " + expectedBe.getString("id") + " at " + pos);
        assertEquals(expectedBe.getString("id"), actualBe.getString("id"), label + ": BE id mismatch at " + pos);
        if (expectedBe.contains("LootTable")) {
            assertEquals(expectedBe.getString("LootTable"), actualBe.getString("LootTable"),
                    label + ": LootTable mismatch at " + pos);
            assertEquals(expectedBe.getLong("LootTableSeed"), actualBe.getLong("LootTableSeed"),
                    label + ": LootTableSeed mismatch at " + pos);
        }
        if ("minecraft:mob_spawner".equals(expectedBe.getString("id"))) {
            assertEquals(expectedBe.getCompound("SpawnData"), actualBe.getCompound("SpawnData"),
                    label + ": mob_spawner SpawnData mismatch at " + pos);
        }
    }
}
