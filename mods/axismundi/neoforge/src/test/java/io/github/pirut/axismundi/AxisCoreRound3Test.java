package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.axismundi.mixin.ServerChunkCacheAccessor;
import net.minecraft.server.level.TicketType;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkGenerationTask;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Round-3 / Round-5 regression tests for PR #38 ({@code axis-mundi/core}):
 * <ul>
 *   <li><b>X1 + Y1</b>: Real failed chunk generation future stranding {@code generationRefCount > 0} +
 *       recorded {@code MinecraftServer.fatalException}; shutdown flushes cubic edits BEFORE drain,
 *       abandons stranded claims within one overall 10s deadline so {@code hasWork()} goes false,
 *       never clears {@code fatalException}, and Boot 2 reloads the edited cube from disk.</li>
 *   <li><b>N2 + X3 + Y2-Y5</b>: Bounded loaded-only sync scan (zero {@code loadNow}, <= 250ms) returns
 *       {@code null} on obstructed spawn and hands off via {@code AxisWorlds.computeHoldingPosition} +
 *       {@code CubicEvents.arriveWhenReady} with ZERO {@code NoGravity}/{@code Invulnerable} flags,
 *       terminates finitely, lands on a collision-verified spot, and cleans up on death/disconnect.</li>
 *   <li><b>Y6</b>: Collision-shape + player AABB ({@code 0.6 x 1.8}) verifier: wall signs are not support;
 *       carpet, snow layers, and bottom/top slabs use their exact collision top height and ceiling clearance.</li>
 * </ul>
 */
class AxisCoreRound3Test {
    private static final long SEED = 424242L;

    @Test
    @SuppressWarnings("unchecked")
    void x1y1RealShutdownWithFailedGenerationFuturePersistsEditedCube(@TempDir Path tempDir) throws Exception {
        Field fatalField = MinecraftServer.class.getDeclaredField("fatalException");
        fatalField.setAccessible(true);
        AtomicReference<RuntimeException> fatalRef = (AtomicReference<RuntimeException>) fatalField.get(null);

        Field scheduledLayerField = ChunkGenerationTask.class.getDeclaredField("scheduledLayer");
        scheduledLayerField.setAccessible(true);

        BlockPos editedPos = new BlockPos(160, 72, 160);
        RuntimeException realGenCrash = new RuntimeException("Simulated real chunk generation future failure (Y1+X1)");

        // --- Boot 1: edit a cube, strand a REAL ChunkGenerationTask with a failed future + fatalException, then stop ---
        AxisTestServer server1 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server1);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);

            onServer(server1, () -> {
                cubes.loadNow(editedPos.getX() >> 4, editedPos.getY() >> 4, editedPos.getZ() >> 4);
                axis.setBlockAndUpdate(editedPos, Blocks.DIAMOND_BLOCK.defaultBlockState());
                assertTrue(cubes.getBlockState(editedPos).is(Blocks.DIAMOND_BLOCK));

                // Schedule a REAL ChunkGenerationTask on the hidden source Overworld and inject a REAL
                // exceptionally-completed CompletableFuture into its scheduledLayer so runUntilWait() throws
                // CompletionException and leaves generationRefCount > 0 + ChunkMap.hasWork() == true!
                ServerLevel sourceOverworld = server1.overworld();
                var sourceCs = sourceOverworld.getChunkSource();
                ChunkMap chunkMap = sourceCs.chunkMap;
                ChunkPos failedChunk = new ChunkPos(25, 25);
                sourceCs.addRegionTicket(TicketType.FORCED, failedChunk, 2, failedChunk);
                ((ServerChunkCacheAccessor) sourceCs).axismundi$runDistanceManagerUpdates();
                ChunkGenerationTask realTask = chunkMap.scheduleGenerationTask(ChunkStatus.BIOMES, failedChunk);
                List<CompletableFuture<ChunkResult<ChunkAccess>>> scheduledLayer;
                try {
                    scheduledLayer = (List<CompletableFuture<ChunkResult<ChunkAccess>>>) scheduledLayerField.get(realTask);
                } catch (IllegalAccessException e) {
                    throw new RuntimeException(e);
                }
                CompletableFuture<ChunkResult<ChunkAccess>> failedFuture = new CompletableFuture<>();
                failedFuture.completeExceptionally(realGenCrash);
                scheduledLayer.add(failedFuture);

                ChunkHolder strandedHolder = (ChunkHolder) realTask.getCenter();
                assertTrue(strandedHolder.getGenerationRefCount() > 0,
                        "Y1 precondition: real ChunkGenerationTask must hold generationRefCount > 0");
                assertTrue(chunkMap.hasWork(), "Y1 precondition: source ChunkMap must have pending work");

                // Also keep carrier chunk work pending and set fatalException (as Minecraft's worker handler does).
                axis.getChunkSource().getChunk(0, 0, ChunkStatus.FULL, true);
                MinecraftServer.setFatalException(realGenCrash);
            });

            long stopStartMs = System.currentTimeMillis();
            server1.stopAndJoinAllowingFatalCrash();
            long stopElapsedMs = System.currentTimeMillis() - stopStartMs;

            assertTrue(stopElapsedMs < 15_000L,
                    "Y1: Shutdown with stranded failed generation future must finish within the 10s drain budget, took "
                            + stopElapsedMs + "ms");

            assertSame(realGenCrash, fatalRef.get(),
                    "X1: Fatal generation error must remain recorded (never silently cleared)");
        } finally {
            fatalRef.set(null);
            if (server1.isRunning()) {
                server1.stopAndJoinAllowingFatalCrash();
            }
        }

        // --- Boot 2: reload the same world and verify the edited cube persisted to disk ---
        AxisTestServer server2 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis2 = AxisWorlds.world(server2);
            assertNotNull(axis2);
            ServerCubeWorld cubes2 = (ServerCubeWorld) CubicLevel.of(axis2);
            assertNotNull(cubes2);

            BlockState reloaded = onServerGet(server2, () -> {
                cubes2.loadNow(editedPos.getX() >> 4, editedPos.getY() >> 4, editedPos.getZ() >> 4);
                return cubes2.getBlockState(editedPos);
            });
            assertTrue(reloaded.is(Blocks.DIAMOND_BLOCK),
                    "X1+Y1: Edited cube must persist across real shutdown with failed generation future, got " + reloaded);
        } finally {
            server2.stopAndJoin();
        }
    }

    @Test
    void n2x3y2y5ObstructedRespawnUsesArriveWhenReadyWithoutFlagsAndLandsSafely(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);
            AxisGenerator gen = (AxisGenerator) cubes.generator();
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(extractor);

            BlockPos spawn = onServerGet(server, axis::getSharedSpawnPos);
            int obsX = spawn.getX();
            int obsZ = spawn.getZ();
            int obsCx = obsX >> 4;
            int obsCz = obsZ >> 4;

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

            CubeLease setupSurface = onServerGet(server, () ->
                    cubes.lease(obsCx - 1, estCy - 1, obsCz - 1, obsCx + 1, estCy + 1, obsCz + 1));
            CubeLease setupColumn = onServerGet(server, () ->
                    cubes.lease(obsCx, estCy + 2, obsCz, obsCx, AxisBands.OVERWORLD_MAX_CUBE_Y + 1, obsCz));
            try {
                setupSurface.ready().get(60, TimeUnit.SECONDS);
                setupColumn.ready().get(60, TimeUnit.SECONDS);

                // Obstruct r<=16 around spawn surface AND the entire center cube column up to Y=335.
                onServer(server, () -> {
                    fillSolidFast(cubes, obsX - 16, loadedMinY, obsZ - 16, obsX + 16, loadedMaxY, obsZ + 16);
                    fillSolidFast(cubes, obsCx << 4, (estCy + 2) << 4, obsCz << 4,
                            (obsCx << 4) + 15, ((AxisBands.OVERWORLD_MAX_CUBE_Y + 2) << 4) - 1, (obsCz << 4) + 15);
                });

                ServerPlayer player = loginMockPlayer(
                        server, UUID.fromString("00000000-0000-0000-0000-000000000302"), "R5RespawnTester");

                long[] resolveMs = new long[1];
                boolean[] pendingRightAfter = new boolean[1];
                boolean[] hadNoGravity = new boolean[1];
                boolean[] hadInvulnerable = new boolean[1];
                int[] loadedBefore = new int[1];
                int[] loadedAfter = new int[1];

                ServerPlayer respawned = onServerGet(server, () -> {
                    loadedBefore[0] = countLoadedCubes(cubes);
                    long t0 = System.nanoTime();
                    Vec3 syncResult = AxisRespawn.resolveSafeOverworldSpawn(axis, obsX, obsZ);
                    resolveMs[0] = (System.nanoTime() - t0) / 1_000_000L;
                    loadedAfter[0] = countLoadedCubes(cubes);
                    assertNull(syncResult, "N2+X3: Fully obstructed loaded search must return null");

                    ServerPlayer sp = server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
                    sp.connection.player = sp;
                    pendingRightAfter[0] = CubicEvents.hasPendingArrival(sp);
                    hadNoGravity[0] = sp.isNoGravity();
                    hadInvulnerable[0] = sp.isInvulnerable();
                    return sp;
                });

                assertEquals(loadedBefore[0], loadedAfter[0],
                        "X3: resolveSafeOverworldSpawn must check ONLY already-loaded cubes (zero loadNow calls)");
                assertTrue(resolveMs[0] <= 250L,
                        "X3: Bounded loaded-only sync search must complete <= 250ms, took " + resolveMs[0] + "ms");
                assertTrue(pendingRightAfter[0],
                        "N2+X3: Exhausted sync respawn must hand off to CubicEvents.arriveWhenReady");
                assertFalse(hadNoGravity[0], "Y2/Y3/Y5: Respawn holding must NOT set NoGravity");
                assertFalse(hadInvulnerable[0], "Y2/Y3/Y5: Respawn holding must NOT set Invulnerable");

                // Confirm disconnect/removal while waiting in arriveWhenReady cleans up cleanly with zero stuck flags (Y2/Y3).
                ServerPlayer second = loginMockPlayer(
                        server, UUID.fromString("00000000-0000-0000-0000-000000000303"), "R5DisconnectTester");
                ServerPlayer sp2 = onServerGet(server, () -> {
                    ServerPlayer r = server.getPlayerList().respawn(second, false, Entity.RemovalReason.KILLED);
                    r.connection.player = r;
                    assertTrue(CubicEvents.hasPendingArrival(r));
                    assertFalse(r.isNoGravity());
                    assertFalse(r.isInvulnerable());
                    r.remove(Entity.RemovalReason.DISCARDED);
                    return r;
                });
                tickServer(server, 1);
                assertFalse(onServerGet(server, () -> CubicEvents.hasPendingArrival(sp2)),
                        "Y2/Y3: Removed/disconnected player must be dropped cleanly from arriveWhenReady");

                // Tick until arriveWhenReady finishes landing the player (Y4: bounded, finite, no loop).
                long deadline = System.currentTimeMillis() + 60_000L;
                while (System.currentTimeMillis() < deadline) {
                    Boolean stillPending = onServerGet(server, () -> CubicEvents.hasPendingArrival(respawned));
                    if (!stillPending) break;
                    tickServer(server, 1);
                }

                Boolean stillPendingAtEnd = onServerGet(server, () -> CubicEvents.hasPendingArrival(respawned));
                assertFalse(stillPendingAtEnd, "Y4: arriveWhenReady must complete finitely and land the player");

                onServer(server, () -> {
                    assertSame(axis, respawned.level());
                    Vec3 pos = respawned.position();
                    int bx = Mth.floor(pos.x);
                    int bz = Mth.floor(pos.z);
                    int supportY = Mth.floor(pos.y - 1.0E-3);
                    assertTrue(CubicEvents.isPlayerBoxClear(cubes, pos.x, pos.y, pos.z),
                            "Y6: Landed player 0.6x1.8 AABB must be completely collision-free at " + pos);
                    assertNotNull(CubicEvents.verifySafeStanding(cubes, bx, supportY, bz),
                            "N2+Y6: Landed position must have collision-verified support + clearance at " + pos);
                    assertFalse(respawned.isNoGravity(), "Y2/Y5: NoGravity must remain false");
                    assertFalse(respawned.isInvulnerable(), "Y2/Y5: Invulnerable must remain false");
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

    @Test
    void y6CollisionShapeVerifierSignCarpetSnowSlab(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);

            // Use a clean cube in the upper transition (pure air, instant generation, zero source extraction).
            int cx = 5, cy = 22, cz = 5;
            int baseX = cx << 4;
            int baseY = cy << 4; // Y = 352..367
            int baseZ = cz << 4;

            CubeLease lease = onServerGet(server, () -> cubes.lease(cx, cy - 1, cz, cx, cy + 1, cz));
            try {
                lease.ready().get(30, TimeUnit.SECONDS);

                onServer(server, () -> {
                    BlockState air = Blocks.AIR.defaultBlockState();
                    BlockState stone = Blocks.STONE.defaultBlockState();
                    BlockState wallSign = Blocks.OAK_WALL_SIGN.defaultBlockState()
                            .setValue(WallSignBlock.FACING, Direction.NORTH);
                    BlockState carpet = Blocks.WHITE_CARPET.defaultBlockState();
                    BlockState snow1 = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1);
                    BlockState snow5 = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 5);
                    BlockState bottomSlab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
                    BlockState topSlab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);

                    // 1. Wall sign over air: NOT support (empty collision shape).
                    int x1 = baseX + 1, z1 = baseZ + 1, y0 = baseY + 4;
                    setBlockFast(cubes, x1, y0 - 1, z1, air);
                    setBlockFast(cubes, x1, y0, z1, wallSign);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x1, y0, z1),
                            "Y6: Wall sign has empty collision shape and must NOT count as support");

                    // Wall sign at feet above solid stone: stone IS support, wall sign does not collide with player AABB.
                    setBlockFast(cubes, x1, y0 - 1, z1, stone);
                    Vec3 onStoneWithSign = AxisRespawn.verifySafeLanding(cubes, x1, y0 - 1, z1);
                    assertNotNull(onStoneWithSign, "Y6: Solid stone beneath a wall sign is valid support");
                    assertEquals(y0, onStoneWithSign.y, 1.0E-6);

                    // 2. Carpet (real collision height = 1/16 = 0.0625):
                    //    With solid ceiling at y0 + 2, 0.0625 + 1.8 = 1.8625 <= 2.0 -> VALID at y0 + 0.0625!
                    int x2 = baseX + 3, z2 = baseZ + 1;
                    setBlockFast(cubes, x2, y0 - 1, z2, stone);
                    setBlockFast(cubes, x2, y0, z2, carpet);
                    setBlockFast(cubes, x2, y0 + 1, z2, air);
                    setBlockFast(cubes, x2, y0 + 2, z2, stone);
                    Vec3 onCarpet = AxisRespawn.verifySafeLanding(cubes, x2, y0, z2);
                    assertNotNull(onCarpet, "Y6: Carpet with 1.9375 blocks headroom must be valid");
                    assertEquals(y0 + 0.0625, onCarpet.y, 1.0E-6, "Y6: Carpet standing Y must reflect real 1/16 height");

                    //    With a top-slab ceiling at y0 + 1 ([+1.5, +2.0]), 1.8625 > 1.5 -> COLLIDES -> REJECTED!
                    setBlockFast(cubes, x2, y0 + 1, z2, topSlab);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x2, y0, z2),
                            "Y6: Carpet under a top-slab ceiling at y+1 must fail 1.8-block AABB clearance");

                    // 3. Snow layers:
                    //    layers=1 has empty collision shape -> NOT support over air, passable over stone.
                    int x3 = baseX + 5, z3 = baseZ + 1;
                    setBlockFast(cubes, x3, y0 - 1, z3, air);
                    setBlockFast(cubes, x3, y0, z3, snow1);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x3, y0, z3),
                            "Y6: 1-layer snow has empty collision and must NOT count as support");
                    setBlockFast(cubes, x3, y0 - 1, z3, stone);
                    Vec3 onStoneUnderSnow1 = AxisRespawn.verifySafeLanding(cubes, x3, y0 - 1, z3);
                    assertNotNull(onStoneUnderSnow1, "Y6: 1-layer snow over stone leaves stone support + clear AABB");
                    assertEquals(y0, onStoneUnderSnow1.y, 1.0E-6);

                    //    layers=5 has collision height 0.5 -> rejected under solid ceiling at y0 + 2 (0.5+1.8=2.3 > 2.0),
                    //    accepted at y0 + 0.5 when headroom is clear!
                    setBlockFast(cubes, x3, y0, z3, snow5);
                    setBlockFast(cubes, x3, y0 + 1, z3, air);
                    setBlockFast(cubes, x3, y0 + 2, z3, stone);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x3, y0, z3),
                            "Y6: 5-layer snow (height 0.5) under ceiling at y+2 has only 1.5 clearance and must fail");
                    setBlockFast(cubes, x3, y0 + 2, z3, air);
                    Vec3 onSnow5 = AxisRespawn.verifySafeLanding(cubes, x3, y0, z3);
                    assertNotNull(onSnow5, "Y6: 5-layer snow with open headroom must succeed");
                    assertEquals(y0 + 0.5, onSnow5.y, 1.0E-6, "Y6: 5-layer snow standing Y must be y + 0.5");

                    // 4. Slabs (BOTTOM = 0.5, TOP = 1.0):
                    int x4 = baseX + 7, z4 = baseZ + 1;
                    setBlockFast(cubes, x4, y0, z4, bottomSlab);
                    setBlockFast(cubes, x4, y0 + 1, z4, air);
                    setBlockFast(cubes, x4, y0 + 2, z4, stone);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x4, y0, z4),
                            "Y6: Bottom slab (height 0.5) under ceiling at y+2 has only 1.5 clearance and must fail");

                    setBlockFast(cubes, x4, y0 + 2, z4, air);
                    Vec3 onBottomSlab = AxisRespawn.verifySafeLanding(cubes, x4, y0, z4);
                    assertNotNull(onBottomSlab, "Y6: Bottom slab with open headroom must succeed");
                    assertEquals(y0 + 0.5, onBottomSlab.y, 1.0E-6, "Y6: Bottom slab standing Y must be y + 0.5");

                    // Top slab (height 1.0): valid at y0 + 1.0 with open headroom, rejected if ceiling top-slab at y0 + 2 ([+2.5, +3.0]).
                    setBlockFast(cubes, x4, y0, z4, topSlab);
                    setBlockFast(cubes, x4, y0 + 2, z4, topSlab);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x4, y0, z4),
                            "Y6: Top slab (y+1.0) under top-slab ceiling at y+2 ([+2.5,+3.0]) must fail 1.8 clearance");
                    setBlockFast(cubes, x4, y0 + 2, z4, air);
                    Vec3 onTopSlab = AxisRespawn.verifySafeLanding(cubes, x4, y0, z4);
                    assertNotNull(onTopSlab, "Y6: Top slab with open headroom must succeed");
                    assertEquals(y0 + 1.0, onTopSlab.y, 1.0E-6, "Y6: Top slab standing Y must be y + 1.0");
                });
            } finally {
                onServer(server, lease::close);
            }
        } finally {
            server.stopAndJoin();
        }
    }

    private static int countLoadedCubes(ServerCubeWorld cubes) {
        int count = 0;
        for (var it = cubes.loaded(); it.hasNext(); ) {
            it.next();
            count++;
        }
        return count;
    }

    private static void setBlockFast(ServerCubeWorld cubes, int x, int y, int z, BlockState state) {
        Cube cube = cubes.cubeAtBlock(x, y, z);
        assertNotNull(cube, "Cube must be loaded for test block write at " + x + "," + y + "," + z);
        cube.section.setBlockState(x & 15, y & 15, z & 15, state, false);
        cube.markModified();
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
