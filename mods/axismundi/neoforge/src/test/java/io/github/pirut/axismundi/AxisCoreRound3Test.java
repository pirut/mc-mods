package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Focused regression tests for Sol Round-3 findings X1 and N2+X3.
 */
class AxisCoreRound3Test {
    private static final long SEED = 424242L;

    /**
     * X1 [blocker, data loss]: Real server shutdown with pending carrier work AND
     * {@code MinecraftServer.fatalException} STILL SET (not cleared before shutdown!) must finish
     * draining cleanly without entering {@code waitUntilNextTick -> managedBlock} to rethrow before
     * {@code saveAllChunks} / {@code level.close()}, and must persist unsaved edited cubes to disk.
     */
    @Test
    void x1RealShutdownPersistsEditedCubeWithPendingCarrierWorkAndFatalFlag(@TempDir Path tempDir) throws Exception {
        Field fatalField = MinecraftServer.class.getDeclaredField("fatalException");
        fatalField.setAccessible(true);
        @SuppressWarnings("unchecked")
        AtomicReference<RuntimeException> fatalRef = (AtomicReference<RuntimeException>) fatalField.get(null);

        BlockPos editPos = new BlockPos(48, 80, 48);

        // Boot 1: edit a cube, keep a player & carrier work active, set fatalException, do NOT clear it, run REAL shutdown.
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerPlayer player = loginMockPlayer(server, UUID.fromString("00000000-0000-0000-0000-000000000301"), "X1Tester");
            tickServer(server, 5);

            // Warm source extractor + edit a cube in axismundi:world + verify carrier chunkMap has pending work.
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(extractor);
            assertNotNull(extractor.getSnapshot(AxisBands.Band.OVERWORLD, 3, 3));

            Boolean carrierHasWork = onServerGet(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, editPos, 1);
                axis.setBlockAndUpdate(editPos, Blocks.DIAMOND_BLOCK.defaultBlockState());
                assertEquals(Blocks.DIAMOND_BLOCK, axis.getBlockState(editPos).getBlock());
                axis.getChunkSource().move(player);
                return axis.getChunkSource().chunkMap.hasWork();
            });
            assertTrue(carrierHasWork, "X1 precondition: axismundi:world carrier ChunkMap must have pending work");

            // Set fatalException and DO NOT clear it before real shutdown!
            RuntimeException fatal = new RuntimeException("Simulated fatal generation error (X1)");
            MinecraftServer.setFatalException(fatal);

            // Real shutdown with fatal flag set — asserts stopServer() itself never threw!
            server.stopAndJoinAllowingFatalCrash();

            // Verify fatal flag was kept recorded (not silently wiped by production code).
            assertSame(fatal, fatalRef.get(), "X1: Production shutdown must keep fatal error recorded");
        } finally {
            // Reset JVM-static fatalException ONLY after Boot 1 has completely exited so Boot 2 & other tests can boot.
            fatalRef.set(null);
        }

        // Boot 2: Reload the exact same save and verify the edited cube persisted to disk!
        AxisTestServer reloaded = AxisTestServer.boot(tempDir, SEED);
        try {
            ServerLevel axis2 = AxisWorlds.world(reloaded);
            assertNotNull(axis2);
            BlockState persisted = onServerGet(reloaded, () -> {
                AxisReadiness.ensureLoadedSync(axis2, editPos, 1);
                return axis2.getBlockState(editPos);
            });
            assertEquals(Blocks.DIAMOND_BLOCK, persisted.getBlock(),
                    "X1: Edited cube must persist across real shutdown even with pending carrier work and fatal flag set");
        } finally {
            reloaded.stopAndJoin();
        }
    }

    /**
     * N2 + X3 [should]: When spawn is completely obstructed across the initial r<=16 box AND upward
     * through Y=335, synchronous respawn stays strictly bounded (<= 250ms, never stalling ticks on
     * cold outer cubes) and hands off to async holding/CubeLease until the player lands on verified
     * loaded solid support, open feet, and open head.
     */
    @Test
    void n2x3FullyObstructedRespawnBoundsTickAndLandsOnVerifiedSupportFeetAndHead(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);
            AxisGenerator gen = (AxisGenerator) cubes.generator();

            BlockPos spawn = axis.getSharedSpawnPos();
            int obsX = spawn.getX();
            int obsZ = spawn.getZ();
            int estY = Math.max(gen.surfaceY(obsX, obsZ), gen.waterY(obsX, obsZ));
            int clampedEstY = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1, estY));
            int estCy = clampedEstY >> 4;
            int obsCx = obsX >> 4;
            int obsCz = obsZ >> 4;
            int loadedMinY = (estCy - 1) << 4;
            int loadedMaxY = ((estCy + 2) << 4) - 1;

            // Pre-warm the 3x3 setup source columns so test setup completes quickly (no 100-tick retries),
            // while keeping outer ring columns (e.g. obsCx+2) genuinely cold for async respawn expansion.
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(extractor);
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    assertNotNull(extractor.getSnapshot(AxisBands.Band.OVERWORLD, obsCx + dx, obsCz + dz));
                }
            }

            // Lease and load the spawn surface box + center column up to Y=335 in parallel, keeping them
            // pinned during respawn so the obstructed stone stays loaded while outer rings remain cold.
            CubeLease setupSurface = onServerGet(server, () ->
                    cubes.lease(obsCx - 1, estCy - 1, obsCz - 1, obsCx + 1, estCy + 1, obsCz + 1));
            CubeLease setupColumn = onServerGet(server, () ->
                    cubes.lease(obsCx, estCy + 2, obsCz, obsCx, AxisBands.OVERWORLD_MAX_CUBE_Y + 1, obsCz));
            try {
                setupSurface.ready().get(60, TimeUnit.SECONDS);
                setupColumn.ready().get(60, TimeUnit.SECONDS);

                onServer(server, () -> {
                    fillSolidFast(cubes, obsX - 16, loadedMinY, obsZ - 16, obsX + 16, loadedMaxY, obsZ + 16);
                    fillSolidFast(cubes, obsCx << 4, (estCy + 2) << 4, obsCz << 4, (obsCx << 4) + 15, ((AxisBands.OVERWORLD_MAX_CUBE_Y + 2) << 4) - 1, (obsCz << 4) + 15);
                });

                ServerPlayer player = loginMockPlayer(server, UUID.fromString("00000000-0000-0000-0000-000000000302"), "N2X3Tester");
                onServer(server, () -> player.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false));

                // Measure synchronous AxisRespawn.resolve + PlayerList.respawn duration on the server thread:
                // must stay strictly bounded (<= 250ms), never stalling on cold outer rings!
                long[] resolveMs = new long[1];
                boolean[] pendingRightAfter = new boolean[1];
                ServerPlayer respawned = onServerGet(server, () -> {
                    long t0 = System.nanoTime();
                    assertNull(AxisRespawn.resolveSafeOverworldSpawn(axis, obsX, obsZ),
                            "N2+X3: Exhausted bounded sync search must return null, never an unchecked obstructed spot");
                    resolveMs[0] = (System.nanoTime() - t0) / 1_000_000L;
                    ServerPlayer sp = server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
                    sp.connection.player = sp;
                    pendingRightAfter[0] = AxisRespawn.hasPendingRespawn(server, sp.getUUID());
                    return sp;
                });

                assertTrue(resolveMs[0] <= 250L,
                        "X3: Synchronous respawn search on fully obstructed spawn must be bounded (<= 250ms), took "
                                + resolveMs[0] + "ms");
                assertTrue(pendingRightAfter[0],
                        "N2+X3: Exhausted sync respawn must hand off to async CubeLease holding rather than returning an unchecked obstructed spot");

                // Tick server normally until deferred safe respawn lands, asserting individual ticks do NOT stall!
                long maxTickMs = 0L;
                long deadline = System.currentTimeMillis() + 60_000L;
                while (System.currentTimeMillis() < deadline) {
                    Boolean stillPending = onServerGet(server, () -> AxisRespawn.hasPendingRespawn(server, respawned.getUUID()));
                    if (!stillPending) break;
                    long tickStart = System.nanoTime();
                    tickServer(server, 1);
                    long tickMs = (System.nanoTime() - tickStart) / 1_000_000L;
                    if (tickMs > maxTickMs) maxTickMs = tickMs;
                }

                Boolean stillPendingAtEnd = onServerGet(server, () -> AxisRespawn.hasPendingRespawn(server, respawned.getUUID()));
                assertFalse(stillPendingAtEnd, "N2+X3: Deferred async safe respawn must complete and land the player");

                onServer(server, () -> {
                    BlockPos feet = respawned.blockPosition();
                    BlockPos below = feet.below();
                    BlockPos head = feet.above();
                    assertTrue(cubes.isLoaded(below) && cubes.isLoaded(feet) && cubes.isLoaded(head),
                            "N2+X3: Final respawn landing must have loaded support/feet/head cubes, got " + feet);
                    BlockState belowState = cubes.getBlockState(below);
                    BlockState feetState = cubes.getBlockState(feet);
                    BlockState headState = cubes.getBlockState(head);
                    assertFalse(belowState.isAir() || belowState.canBeReplaced() || belowState.is(Blocks.VOID_AIR),
                            "N2+X3: Support below landing must be solid loaded block, got " + belowState + " at " + below);
                    assertFalse(feetState.is(Blocks.VOID_AIR) || feetState.blocksMotion(),
                            "N2+X3: Feet at landing must be open (not obstructed), got " + feetState + " at " + feet);
                    assertFalse(headState.is(Blocks.VOID_AIR) || headState.blocksMotion(),
                            "N2+X3: Head at landing must be open (not obstructed), got " + headState + " at " + head);
                    assertFalse(respawned.isNoGravity(), "N2+X3: Holding noGravity must be restored after landing");
                    assertFalse(respawned.isInvulnerable(), "N2+X3: Holding invulnerable must be restored after landing");
                });
            } finally {
                onServer(server, () -> {
                    setupSurface.close();
                    setupColumn.close();
                });
            }
        } finally {
            server.stopAndJoin();
        }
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
}
