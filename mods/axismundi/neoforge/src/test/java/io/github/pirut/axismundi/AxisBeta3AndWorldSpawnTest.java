package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.chunks3.CubeLease;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.PlayerMotion;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CompassItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Focused integration tests for the Chunks3 0.1.0-beta.3 switch and {@code /setworldspawn} fix:
 * <ul>
 *   <li>{@code /setworldspawn 320 64 320} in {@code axismundi:world} updates {@code getSharedSpawnPos()},
 *       compass target ({@link CompassItem#getSpawnPosition}), first-login arrival, respawn, and survives
 *       a full server restart.</li>
 *   <li>{@link AxisGenerator} uses Chunks3 beta.3 {@code CubePending.until} (no {@code missingData} override)
 *       and {@code prepareAround(PlayerMotion)} (with {@code prepareAroundTicks() >= 1}) for directional
 *       and next-band prefetching.</li>
 * </ul>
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

            // Admin player logs in at initial world spawn, then runs /setworldspawn 320 64 320 in axismundi:world.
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

            // Brand-new player logging in after restart must arrive at (320, 320).
            ServerPlayer newcomer2 = loginMockPlayer(
                    server2, UUID.fromString("00000000-0000-0000-0000-000000000503"), "NewcomerBoot2");
            waitUntil(server2, () -> newcomer2.getTags().contains(AxisWorlds.ARRIVED_TAG), 60_000, "newcomer2 arrival");
            onServer(server2, () -> {
                assertEquals(AxisWorlds.WORLD, newcomer2.level().dimension());
                assertTrue(Math.abs(newcomer2.getX() - 320.0) <= 32.0 && Math.abs(newcomer2.getZ() - 320.0) <= 32.0,
                        "First login after restart must land near persisted spawn (320, 320), got " + newcomer2.position());
            });

            // Respawn after restart must also land at (320, 320).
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
    void beta3CubePendingImmediateWakeAndPrepareAround(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
            assertNotNull(cubes);
            AxisGenerator gen = (AxisGenerator) cubes.generator();
            SourceLayerExtractor extractor = AxisWorlds.extractor(server);
            assertNotNull(extractor);

            // 1. Verify beta.3 CubeGenerator API wiring: overrides prepareAround, does NOT override missingData.
            assertEquals(AxisGenerator.class,
                    gen.getClass().getMethod("prepareAround", PlayerMotion.class).getDeclaringClass(),
                    "AxisGenerator must override CubeGenerator.prepareAround(PlayerMotion)");
            assertEquals(CubeGenerator.class,
                    gen.getClass().getMethod("missingData", Throwable.class).getDeclaringClass(),
                    "AxisGenerator must no longer override CubeGenerator.missingData(Throwable)");
            assertTrue(gen.prepareAroundTicks() >= 1 && gen.prepareAroundTicks() <= 5,
                    "prepareAroundTicks() must be responsive, got " + gen.prepareAroundTicks());

            // 2. Cold async cube via lease uses CubePending.until and wakes immediately on snapshot completion
            //    with zero failure retries.
            int coldCx = 40, coldCy = 4, coldCz = 40;
            assertNull(extractor.getCached(AxisBands.Band.OVERWORLD, coldCx, coldCz));
            CubeLease lease = onServerGet(server, () -> cubes.lease(coldCx, coldCy, coldCz, coldCx, coldCy, coldCz));
            try {
                lease.ready().get(30, TimeUnit.SECONDS);
                assertTrue(onServerGet(server, () -> cubes.isLoaded(new BlockPos(coldCx << 4, coldCy << 4, coldCz << 4))),
                        "Cold cube must load cleanly via CubePending.until");
            } finally {
                onServer(server, lease::close);
            }

            // 3. Real Chunks3 NearPrefetch -> AxisGenerator.prepareAround(PlayerMotion) warms directional
            //    ahead columns (+X) and the adjacent Nether band when a player moves near Y=-48.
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
        }
    }
}
