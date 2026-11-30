package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.axismundi.mixin.ServerChunkCacheAccessor;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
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
import net.minecraft.server.level.TicketType;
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
 * Regression tests for PR #38 ({@code axis-mundi/core}):
 * <ul>
 *   <li><b>X1 + Y1</b>: Pre-drain cubic flush persists an edited cube across restart even when a real
 *       {@code ChunkGenerationTask} future fails exceptionally and {@code MinecraftServer.fatalException} is set;
 *       Axis's own drain obeys one overall 10s deadline and lets vanilla {@code stopServer} proceed normally.</li>
 *   <li><b>N2 + X3 + Y3</b>: Loaded-only bounded sync scan (zero {@code loadNow}, actual cube check cap,
 *       <= 250ms) hands off to unchanged {@code CubicEvents.arriveWhenReady} with zero player flags;
 *       death, removal, and same-world {@code /tp} cancel the handoff (no move); uncancelled cold respawn
 *       arrives on Overworld ground.</li>
 *   <li><b>Y6 + Z5</b>: Collision-shape + {@code 0.6 x 1.8} player AABB verifier including protruding
 *       neighbouring shapes: wall sign, carpet, fence under carpet, wall under carpet, snow layers, and slabs.</li>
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
                // exceptionally-completed CompletableFuture into its scheduledLayer.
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

                MinecraftServer.setFatalException(realGenCrash);
            });

            long stopStartMs = System.currentTimeMillis();
            server1.stopAndJoinAllowingFatalCrash(realGenCrash);
            long stopElapsedMs = System.currentTimeMillis() - stopStartMs;

            assertTrue(stopElapsedMs < 15_000L,
                    "Y1: Axis shutdown drain must obey its single 10s overall deadline, took " + stopElapsedMs + "ms");
            assertSame(realGenCrash, fatalRef.get(),
                    "X1: Fatal generation error must remain recorded (never silently cleared)");
        } finally {
            fatalRef.set(null);
            if (server1.isRunning()) {
                server1.stopAndJoinAllowingFatalCrash(realGenCrash);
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
                    "X1: Edited cube must persist across restart even when failed generation future + fatalException abort vanilla stopServer, got " + reloaded);
        } finally {
            server2.stopAndJoin();
        }
    }

    @Test
    void n2x3y3RespawnLoadedOnlyScanAndHandoffCancellation(@TempDir Path tempDir) throws Exception {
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

                // Obstruct r<=16 around spawn surface AND the full 16x16 center cube column up to Y=335.
                onServer(server, () -> {
                    fillSolidFast(cubes, obsX - 16, loadedMinY, obsZ - 16, obsX + 16, loadedMaxY, obsZ + 16);
                    fillSolidFast(cubes, obsCx << 4, (estCy + 2) << 4, obsCz << 4,
                            (obsCx << 4) + 15, ((AxisBands.OVERWORLD_MAX_CUBE_Y + 2) << 4) - 1, (obsCz << 4) + 15);
                });

                // 1. Verify loaded-only bounded sync scan (zero loadNow, <= 250ms, returns null when obstructed).
                onServer(server, () -> {
                    int loadedBefore = countLoadedCubes(cubes);
                    long t0 = System.nanoTime();
                    Vec3 syncResult = AxisRespawn.resolveSafeOverworldSpawn(axis, obsX, obsZ);
                    long resolveMs = (System.nanoTime() - t0) / 1_000_000L;
                    int loadedAfter = countLoadedCubes(cubes);
                    assertNull(syncResult, "N2+X3: Fully obstructed loaded search must return null");
                    assertEquals(loadedBefore, loadedAfter,
                            "X3: resolveSafeOverworldSpawn must check ONLY already-loaded cubes (zero loadNow)");
                    assertTrue(resolveMs <= 250L,
                            "X3: Bounded loaded-only sync search must finish <= 250ms, took " + resolveMs + "ms");
                });

                // 2. Y3: Same-world /tp before arrival fires must cancel handoff (no move back to spawn).
                ServerPlayer tpUser = loginMockPlayer(
                        server, UUID.fromString("00000000-0000-0000-0000-000000000311"), "Y3TpTester");
                double tpX = obsX + 120.5;
                double tpY = 200.0;
                double tpZ = obsZ + 120.5;
                ServerPlayer tpRespawned = onServerGet(server, () -> {
                    ServerPlayer sp = server.getPlayerList().respawn(tpUser, false, Entity.RemovalReason.KILLED);
                    sp.connection.player = sp;
                    assertTrue(AxisRespawn.hasActiveHandoff(sp), "Respawn must queue arriveWhenReady handoff");
                    assertTrue(sp.isNoGravity() && sp.isInvulnerable() && AxisHold.isHeld(sp),
                            "A waiting respawn handoff is held (no gravity, invulnerable) until its arrival lands it");
                    // Same-world /tp while arrival is still queued
                    sp.teleportTo(axis, tpX, tpY, tpZ, Set.of(), 0.0F, 0.0F);
                    return sp;
                });
                tickServer(server, 5);
                onServer(server, () -> {
                    assertFalse(AxisRespawn.hasActiveHandoff(tpRespawned),
                            "Y3: Same-world /tp must cancel pending respawn handoff");
                    assertFalse(tpRespawned.isNoGravity() || tpRespawned.isInvulnerable() || AxisHold.isHeld(tpRespawned),
                            "Y3: A cancelled handoff must release the hold flags, not leave the player floating or invulnerable");
                    assertEquals(tpX, tpRespawned.getX(), 1.0,
                            "Y3: Cancelled handoff must NOT pull /tp'd player back to spawn X");
                    assertEquals(tpZ, tpRespawned.getZ(), 1.0,
                            "Y3: Cancelled handoff must NOT pull /tp'd player back to spawn Z");
                });

                // 2b. F3: Purely vertical teleportRelative must also cancel handoff (no move back to spawn).
                ServerPlayer relUser = loginMockPlayer(
                        server, UUID.fromString("00000000-0000-0000-0000-000000000314"), "F3VerticalTpTester");
                double[] relYAfter = new double[1];
                ServerPlayer relRespawned = onServerGet(server, () -> {
                    ServerPlayer sp = server.getPlayerList().respawn(relUser, false, Entity.RemovalReason.KILLED);
                    sp.connection.player = sp;
                    assertTrue(AxisRespawn.hasActiveHandoff(sp), "Respawn must queue arriveWhenReady handoff");
                    double beforeY = sp.getY();
                    sp.teleportRelative(0.0, 40.0, 0.0);
                    relYAfter[0] = beforeY + 40.0;
                    return sp;
                });
                tickServer(server, 5);
                onServer(server, () -> {
                    assertFalse(AxisRespawn.hasActiveHandoff(relRespawned),
                            "F3: Vertical teleportRelative must cancel pending respawn handoff");
                    assertTrue(relRespawned.getY() > relYAfter[0] - 25.0,
                            "F3: Cancelled handoff must NOT snap vertically teleported player back to ground, got Y="
                                    + relRespawned.getY() + " (expected near " + relYAfter[0] + ")");
                });

                // 2c. F2: A newer non-Axis arriveWhenReady for the same player replaces Axis's entry and must
                //     NOT be pruned by Axis's stale handoff marker even after a teleport cancels Axis's marker.
                int nonAxisTargetX = obsX + 320;
                int nonAxisTargetZ = obsZ + 320;
                ServerPlayer f2User = loginMockPlayer(
                        server, UUID.fromString("00000000-0000-0000-0000-000000000315"), "F2ReplaceArrivalTester");
                ServerPlayer f2Respawned = onServerGet(server, () -> {
                    ServerPlayer sp = server.getPlayerList().respawn(f2User, false, Entity.RemovalReason.KILLED);
                    sp.connection.player = sp;
                    assertTrue(AxisRespawn.hasActiveHandoff(sp), "Respawn must queue Axis handoff first");
                    // External teleport marks Axis's handoff cancelled, then a newer non-Axis arrival replaces it!
                    sp.teleportRelative(0.0, 10.0, 0.0);
                    CubicEvents.arriveWhenReady(sp.createCommandSourceStack(), sp, nonAxisTargetX, nonAxisTargetZ, null);
                    return sp;
                });
                long f2Deadline = System.currentTimeMillis() + 60_000L;
                while (System.currentTimeMillis() < f2Deadline) {
                    Vec3 pos = onServerGet(server, f2Respawned::position);
                    if (Math.abs(pos.x - nonAxisTargetX) <= 32.0 && Math.abs(pos.z - nonAxisTargetZ) <= 32.0) {
                        break;
                    }
                    tickServer(server, 1);
                }
                onServer(server, () -> {
                    Vec3 pos = f2Respawned.position();
                    assertTrue(Math.abs(pos.x - nonAxisTargetX) <= 32.0 && Math.abs(pos.z - nonAxisTargetZ) <= 32.0,
                            "F2: Newer non-Axis arriveWhenReady must NOT be pruned by stale Axis handoff marker; landed at " + pos);
                });

                // 3. Y3: Death before arrival fires must cancel handoff (no move).
                ServerPlayer deathUser = loginMockPlayer(
                        server, UUID.fromString("00000000-0000-0000-0000-000000000312"), "Y3DeathTester");
                Vec3[] posAtDeath = new Vec3[1];
                ServerPlayer deathRespawned = onServerGet(server, () -> {
                    ServerPlayer sp = server.getPlayerList().respawn(deathUser, false, Entity.RemovalReason.KILLED);
                    sp.connection.player = sp;
                    assertTrue(AxisRespawn.hasActiveHandoff(sp), "Respawn must queue arriveWhenReady handoff");
                    sp.kill();
                    assertFalse(sp.isAlive(), "Player must be dead before arrival ticks");
                    posAtDeath[0] = sp.position();
                    return sp;
                });
                tickServer(server, 5);
                onServer(server, () -> {
                    assertFalse(AxisRespawn.hasActiveHandoff(deathRespawned),
                            "Y3: Death before arrival fires must cancel pending respawn handoff");
                    assertEquals(posAtDeath[0].x, deathRespawned.getX(), 1.0,
                            "Y3: Cancelled handoff must NOT move dead player horizontally");
                    assertEquals(posAtDeath[0].z, deathRespawned.getZ(), 1.0,
                            "Y3: Cancelled handoff must NOT move dead player horizontally");
                });

                // 4. Uncancelled cold respawn hands off to unchanged CubicEvents.arriveWhenReady and lands safely.
                int coldX = obsX + 256;
                int coldZ = obsZ + 256;
                ServerPlayer coldUser = loginMockPlayer(
                        server, UUID.fromString("00000000-0000-0000-0000-000000000313"), "R5ColdRespawnTester");
                ServerPlayer coldRespawned = onServerGet(server, () -> {
                    server.overworld().setDefaultSpawnPos(new BlockPos(coldX, 64, coldZ), 0.0F);
                    assertNull(AxisRespawn.resolveSafeOverworldSpawn(axis, coldX, coldZ),
                            "Cold unloaded spawn column must return null without calling loadNow");
                    ServerPlayer sp = server.getPlayerList().respawn(coldUser, false, Entity.RemovalReason.KILLED);
                    sp.connection.player = sp;
                    assertTrue(AxisRespawn.hasActiveHandoff(sp),
                            "Cold respawn must hand off to unchanged CubicEvents.arriveWhenReady");
                    return sp;
                });

                long deadline = System.currentTimeMillis() + 60_000L;
                while (System.currentTimeMillis() < deadline) {
                    Boolean stillActive = onServerGet(server, () -> AxisRespawn.hasActiveHandoff(coldRespawned));
                    if (!stillActive) break;
                    tickServer(server, 1);
                }
                onServer(server, () -> {
                    assertFalse(AxisRespawn.hasActiveHandoff(coldRespawned),
                            "Uncancelled cold respawn handoff must complete via CubicEvents.arriveWhenReady");
                    assertSame(axis, coldRespawned.level());
                    assertTrue(Math.abs(coldRespawned.getX() - coldX) <= 32.0
                                    && Math.abs(coldRespawned.getZ() - coldZ) <= 32.0,
                            "Landed player must be near cold world spawn, got " + coldRespawned.position());
                    assertFalse(coldRespawned.isNoGravity());
                    assertFalse(coldRespawned.isInvulnerable());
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
    void y6z5CollisionShapeVerifierSignCarpetFenceSnowSlab(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);

            // Clean upper-transition cube (pure air, zero source extraction).
            int cx = 5, cy = 22, cz = 5;
            int baseX = cx << 4;
            int baseY = cy << 4; // Y = 352..367
            int baseZ = cz << 4;

            CubeLease lease = onServerGet(server, () -> cubes.lease(cx - 1, cy - 1, cz - 1, cx + 1, cy + 1, cz + 1));
            try {
                lease.ready().get(30, TimeUnit.SECONDS);

                onServer(server, () -> {
                    BlockState air = Blocks.AIR.defaultBlockState();
                    BlockState stone = Blocks.STONE.defaultBlockState();
                    BlockState wallSign = Blocks.OAK_WALL_SIGN.defaultBlockState()
                            .setValue(WallSignBlock.FACING, Direction.NORTH);
                    BlockState carpet = Blocks.WHITE_CARPET.defaultBlockState();
                    BlockState fence = Blocks.OAK_FENCE.defaultBlockState();
                    BlockState wall = Blocks.COBBLESTONE_WALL.defaultBlockState();
                    BlockState snow1 = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 1);
                    BlockState snow5 = Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 5);
                    BlockState bottomSlab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
                    BlockState topSlab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);

                    int y0 = baseY + 4;

                    // 1. Wall sign over air: NOT support (empty collision shape).
                    int x1 = baseX + 1, z1 = baseZ + 1;
                    setBlockFast(cubes, x1, y0 - 1, z1, air);
                    setBlockFast(cubes, x1, y0, z1, wallSign);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x1, y0, z1),
                            "Y6: Wall sign has empty collision shape and must NOT count as support");

                    // Wall sign at feet above solid stone: valid at y0.
                    setBlockFast(cubes, x1, y0 - 1, z1, stone);
                    Vec3 onStoneWithSign = AxisRespawn.verifySafeLanding(cubes, x1, y0 - 1, z1);
                    assertNotNull(onStoneWithSign, "Y6: Solid stone beneath a wall sign is valid support");
                    assertEquals(y0, onStoneWithSign.y, 1.0E-6);

                    // 2. Carpet (real collision height = 1/16 = 0.0625):
                    int x2 = baseX + 3, z2 = baseZ + 1;
                    setBlockFast(cubes, x2, y0 - 1, z2, stone);
                    setBlockFast(cubes, x2, y0, z2, carpet);
                    setBlockFast(cubes, x2, y0 + 1, z2, air);
                    setBlockFast(cubes, x2, y0 + 2, z2, stone);
                    Vec3 onCarpet = AxisRespawn.verifySafeLanding(cubes, x2, y0, z2);
                    assertNotNull(onCarpet, "Y6: Carpet with 1.9375 blocks headroom must be valid");
                    assertEquals(y0 + 0.0625, onCarpet.y, 1.0E-6, "Y6: Carpet standing Y must reflect real 1/16 height");

                    // Carpet under top-slab ceiling at y0 + 1 ([+1.5, +2.0]) -> collides with [0.0625, 1.8625] -> REJECTED!
                    setBlockFast(cubes, x2, y0 + 1, z2, topSlab);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x2, y0, z2),
                            "Y6: Carpet under a top-slab ceiling at y+1 must fail 1.8-block AABB clearance");
                    setBlockFast(cubes, x2, y0 + 1, z2, air);

                    // 3. Z5/Y6: Fence or wall under carpet (1.5-block tall collision at y0-1 protrudes up to y0+0.5
                    //    into player AABB [y0+0.0625, y0+1.8625]) -> MUST REJECT carpet as landing!
                    int xFence = baseX + 5, zFence = baseZ + 1;
                    setBlockFast(cubes, xFence, y0 - 1, zFence, fence);
                    setBlockFast(cubes, xFence, y0, zFence, carpet);
                    setBlockFast(cubes, xFence, y0 + 1, zFence, air);
                    setBlockFast(cubes, xFence, y0 + 2, zFence, air);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, xFence, y0, zFence),
                            "Y6/Z5: Fence under carpet protrudes 0.5 blocks above y0 and must fail player AABB clearance");

                    // Standing on top of the fence itself (y0-1 -> standY = y0 + 0.5) succeeds with open headroom,
                    // and fails when ceiling at y0 + 2 leaves only 1.5 blocks above the fence top.
                    Vec3 onFenceTop = AxisRespawn.verifySafeLanding(cubes, xFence, y0 - 1, zFence);
                    assertNotNull(onFenceTop, "Y6/Z5: Standing on top of fence with open headroom is valid at y0 + 0.5");
                    assertEquals(y0 + 0.5, onFenceTop.y, 1.0E-6);
                    setBlockFast(cubes, xFence, y0 + 2, zFence, stone);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, xFence, y0 - 1, zFence),
                            "Y6/Z5: Fence top (y0 + 0.5) under ceiling at y0 + 2 leaves only 1.5 clearance and must fail");

                    // Cobblestone wall under carpet also protrudes to y0 + 0.5 -> MUST REJECT carpet!
                    setBlockFast(cubes, xFence, y0 + 2, zFence, air);
                    setBlockFast(cubes, xFence, y0 - 1, zFence, wall);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, xFence, y0, zFence),
                            "Y6/Z5: Cobblestone wall under carpet protrudes into player AABB and must be rejected");

                    // 4. Snow layers (layers=1 empty; layers=5 height 0.5):
                    int x3 = baseX + 7, z3 = baseZ + 1;
                    setBlockFast(cubes, x3, y0 - 1, z3, air);
                    setBlockFast(cubes, x3, y0, z3, snow1);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x3, y0, z3),
                            "Y6: 1-layer snow has empty collision and must NOT count as support");
                    setBlockFast(cubes, x3, y0 - 1, z3, stone);
                    Vec3 onStoneUnderSnow1 = AxisRespawn.verifySafeLanding(cubes, x3, y0 - 1, z3);
                    assertNotNull(onStoneUnderSnow1);
                    assertEquals(y0, onStoneUnderSnow1.y, 1.0E-6);

                    setBlockFast(cubes, x3, y0, z3, snow5);
                    setBlockFast(cubes, x3, y0 + 1, z3, air);
                    setBlockFast(cubes, x3, y0 + 2, z3, stone);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x3, y0, z3),
                            "Y6: 5-layer snow (height 0.5) under ceiling at y+2 must fail");
                    setBlockFast(cubes, x3, y0 + 2, z3, air);
                    Vec3 onSnow5 = AxisRespawn.verifySafeLanding(cubes, x3, y0, z3);
                    assertNotNull(onSnow5);
                    assertEquals(y0 + 0.5, onSnow5.y, 1.0E-6);

                    // 5. Slabs (BOTTOM = 0.5, TOP = 1.0):
                    int x4 = baseX + 9, z4 = baseZ + 1;
                    setBlockFast(cubes, x4, y0, z4, bottomSlab);
                    setBlockFast(cubes, x4, y0 + 1, z4, air);
                    setBlockFast(cubes, x4, y0 + 2, z4, stone);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x4, y0, z4),
                            "Y6: Bottom slab (height 0.5) under ceiling at y+2 must fail");

                    setBlockFast(cubes, x4, y0 + 2, z4, air);
                    Vec3 onBottomSlab = AxisRespawn.verifySafeLanding(cubes, x4, y0, z4);
                    assertNotNull(onBottomSlab);
                    assertEquals(y0 + 0.5, onBottomSlab.y, 1.0E-6);

                    setBlockFast(cubes, x4, y0, z4, topSlab);
                    setBlockFast(cubes, x4, y0 + 2, z4, topSlab);
                    assertNull(AxisRespawn.verifySafeLanding(cubes, x4, y0, z4),
                            "Y6: Top slab (y+1.0) under top-slab ceiling at y+2 must fail");
                    setBlockFast(cubes, x4, y0 + 2, z4, air);
                    Vec3 onTopSlab = AxisRespawn.verifySafeLanding(cubes, x4, y0, z4);
                    assertNotNull(onTopSlab);
                    assertEquals(y0 + 1.0, onTopSlab.y, 1.0E-6);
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
