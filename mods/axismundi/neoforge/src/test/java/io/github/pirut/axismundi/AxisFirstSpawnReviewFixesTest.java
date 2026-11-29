package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.AxisTestServer;
import static io.github.pirut.axismundi.AxisTestHarness.loginMockPlayer;
import static io.github.pirut.axismundi.AxisTestHarness.loginMockPlayerWithChannel;
import static io.github.pirut.axismundi.AxisTestHarness.onServer;
import static io.github.pirut.axismundi.AxisTestHarness.onServerGet;
import static io.github.pirut.axismundi.AxisTestHarness.tickServer;
import static io.github.pirut.axismundi.AxisTestHarness.waitUntil;
import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regression tests for code-review findings 1–4 on PR #61:
 * <ol>
 *   <li>Saved build at Y 322 in an unloaded Axis cube never traps joining or respawning players (zero source FULL loads).</li>
 *   <li>Re-entrant {@code PERFORM_RESPAWN} packet while cubes load leaves a single live player in {@code PlayerList}.</li>
 *   <li>Unified hold/handoff cancellation on first-join {@code /tp}, death while held, vertical portal {@code changeDimension},
 *       and replacement by a newer {@code CubicEvents.arriveWhenReady}.</li>
 *   <li>Axis-owned persistent hold state preserves pre-existing {@code noGravity}/{@code invulnerable} flags across
 *       rejoin/restart, survives vanilla's 1024-tag saturation, and gates {@code onCubicArrival} strictly to Axis worlds.</li>
 * </ol>
 */
class AxisFirstSpawnReviewFixesTest {
    private static final long SEED = 1729L;

    @Test
    void savedBuildAtSkyHoldYInUnloadedCubeNeverTrapsJoiningOrRespawningPlayer(@TempDir Path tempDir) throws Exception {
        BlockPos spawnPos;
        int respawnColX;
        int respawnColZ;

        // Boot 1: build solid stone structures at Y 321..338 (crossing cube 20 -> cube 21 boundary!)
        // at BOTH the initial spawn column and a second respawn column, then save & stop cleanly.
        AxisTestServer server1 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server1);
            assertNotNull(axis);
            spawnPos = axis.getSharedSpawnPos();
            respawnColX = spawnPos.getX() + 480;
            respawnColZ = spawnPos.getZ() + 480;

            onServer(server1, () -> {
                buildTower(axis, spawnPos.getX(), spawnPos.getZ(), 321, 338);
                buildTower(axis, respawnColX, respawnColZ, 321, 330);
                AxisWorlds.flushCubicSaves(server1);
            });
        } finally {
            server1.stopAndJoin();
        }

        // Boot 2: fresh server on the same world — cubes at Y 322 (cube 20) and Y 337 (cube 21) are UNLOADED on disk.
        Map<ResourceKey<Level>, AtomicInteger> sourceFullLoads = new ConcurrentHashMap<>();
        Consumer<ChunkEvent.Load> fullLoadListener = event -> {
            if (event.getLevel() instanceof ServerLevel sl && AxisWorlds.isHiddenSourceLevel(sl)) {
                sourceFullLoads.computeIfAbsent(sl.dimension(), k -> new AtomicInteger()).incrementAndGet();
            }
        };
        NeoForge.EVENT_BUS.addListener(fullLoadListener);

        AxisTestServer server2 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server2);
            assertNotNull(axis);
            onServer(server2, () -> {
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertNotNull(cubes);
                assertFalse(cubes.isLoaded(new BlockPos(spawnPos.getX(), AxisWorlds.SKY_HOLD_Y, spawnPos.getZ())),
                        "Precondition: cube Y=20 at spawn must be unloaded after restart");
                assertFalse(cubes.isLoaded(new BlockPos(spawnPos.getX(), 337, spawnPos.getZ())),
                        "Precondition: cube Y=21 at spawn must be unloaded after restart");
            });

            // 1a. First join must detect the saved build in the unloaded Axis cubes and hold ABOVE Y 338.
            UUID joinUuid = UUID.fromString("00000000-0000-0000-0000-000000000801");
            ServerPlayer joiner = loginMockPlayer(server2, joinUuid, "SkyBuildJoiner");
            onServer(server2, () -> {
                assertTrue(AxisHold.isHeld(joiner), "Cold join must enter sky hold");
                assertTrue(joiner.getY() >= 339.0,
                        "Sky hold must step above saved build (321..338) in unloaded Axis cubes, got Y=" + joiner.getY());
                assertTrue(axis.noCollision(joiner),
                        "Joining player must be completely clear of blocks at Y=" + joiner.getY());
            });
            waitUntil(server2, () -> joiner.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "joiner arrival");
            onServer(server2, () -> {
                assertFalse(AxisHold.isHeld(joiner));
                assertTrue(axis.noCollision(joiner));
            });

            // 1b. Cold respawn at a second column with an unloaded saved build at Y 321..330 must hold ABOVE Y 330.
            ServerPlayer respawned = onServerGet(server2, () -> {
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertFalse(cubes.isLoaded(new BlockPos(respawnColX, AxisWorlds.SKY_HOLD_Y, respawnColZ)),
                        "Precondition: respawn column cube Y=20 must be unloaded");
                server2.overworld().setDefaultSpawnPos(new BlockPos(respawnColX, 64, respawnColZ), 0.0F);
                joiner.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                ServerPlayer sp = server2.getPlayerList().respawn(joiner, false, Entity.RemovalReason.KILLED);
                sp.connection.player = sp;
                assertTrue(AxisHold.isHeld(sp), "Cold respawn must enter sky hold");
                assertTrue(sp.getY() >= 331.0,
                        "Respawn sky hold must step above saved build (321..330), got Y=" + sp.getY());
                assertTrue(axis.noCollision(sp),
                        "Respawning player must be completely clear of blocks at Y=" + sp.getY());
                return sp;
            });
            waitUntil(server2, () -> !AxisRespawn.hasActiveHandoff(respawned), 120_000, "respawn arrival");
            onServer(server2, () -> assertFalse(AxisHold.isHeld(respawned)));

            // Zero hidden source-level FULL promotions (S8/N5).
            int promoted = sourceFullLoads.values().stream().mapToInt(AtomicInteger::get).sum();
            assertEquals(0, promoted, "Hidden source levels must never reach FULL, got " + sourceFullLoads);
        } finally {
            NeoForge.EVENT_BUS.unregister(fullLoadListener);
            server2.stopAndJoin();
        }
    }

    private static void buildTower(ServerLevel axis, int cx, int cz, int minY, int maxY) {
        for (int y = minY; y <= maxY; y += 16) {
            AxisReadiness.ensureLoadedSync(axis, new BlockPos(cx, y, cz), 1);
        }
        AxisReadiness.ensureLoadedSync(axis, new BlockPos(cx, maxY, cz), 1);
        for (int y = minY; y <= maxY; y++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    axis.setBlock(new BlockPos(cx + dx, y, cz + dz), Blocks.STONE.defaultBlockState(), 3);
                }
            }
        }
    }

    @Test
    void reentrantPerformRespawnPacketDuringCubeLoadLeavesSingleLivePlayer(@TempDir Path tempDir) throws Exception {
        UUID uuid = UUID.fromString("00000000-0000-0000-0000-000000000802");
        BlockPos bedHead;

        // Boot 1: build a valid bed in a remote Overworld-band column and save cleanly.
        AxisTestServer server1 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server1);
            assertNotNull(axis);
            BlockPos spawn = axis.getSharedSpawnPos();
            int bx = spawn.getX() + 640;
            int bz = spawn.getZ() - 640;
            bedHead = new BlockPos(bx, 200, bz);
            onServer(server1, () -> {
                AxisReadiness.ensureLoadedSync(axis, bedHead, 1);
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        axis.setBlock(new BlockPos(bx + dx, 199, bz + dz), Blocks.STONE.defaultBlockState(), 3);
                        axis.setBlock(new BlockPos(bx + dx, 200, bz + dz), Blocks.AIR.defaultBlockState(), 3);
                        axis.setBlock(new BlockPos(bx + dx, 201, bz + dz), Blocks.AIR.defaultBlockState(), 3);
                        axis.setBlock(new BlockPos(bx + dx, 202, bz + dz), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
                axis.setBlock(bedHead, Blocks.RED_BED.defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.NORTH)
                        .setValue(BedBlock.PART, BedPart.HEAD), 3);
                axis.setBlock(bedHead.south(), Blocks.RED_BED.defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.NORTH)
                        .setValue(BedBlock.PART, BedPart.FOOT), 3);
                AxisWorlds.flushCubicSaves(server1);
            });
        } finally {
            server1.stopAndJoin();
        }

        // Boot 2: the bed cubes at (bx, 200, bz) are UNLOADED on disk.
        AxisTestServer server2 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server2);
            assertNotNull(axis);
            var login = loginMockPlayerWithChannel(server2, uuid, "ReentrantRespawner");
            ServerPlayer initial = login.player();
            waitUntil(server2, () -> initial.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "initial arrival");

            // 2a. Bed respawn with a second PERFORM_RESPAWN queued on the server task queue so it runs
            //     re-entrantly while ServerTasks.await pumps during the unloaded bed cube load.
            AtomicBoolean secondRanDuringFirst = new AtomicBoolean(false);
            AtomicBoolean firstInFlight = new AtomicBoolean(false);

            onServer(server2, () -> {
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertNotNull(cubes);
                assertFalse(cubes.isLoaded(bedHead), "Precondition: bed cube must be unloaded before respawn");

                initial.setRespawnPosition(AxisWorlds.WORLD, bedHead, 0.0F, false, false);
                initial.kill();
                assertFalse(initial.isAlive());
                assertTrue(initial.getHealth() <= 0.0F);

                ServerGamePacketListenerImpl conn = initial.connection;
                // Queue a duplicate PERFORM_RESPAWN onto the server task queue — ServerTasks.await will pump it!
                server2.execute(() -> {
                    if (firstInFlight.get()) {
                        secondRanDuringFirst.set(true);
                    }
                    conn.handleClientCommand(new ServerboundClientCommandPacket(
                            ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                });

                firstInFlight.set(true);
                try {
                    conn.handleClientCommand(new ServerboundClientCommandPacket(
                            ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                } finally {
                    firstInFlight.set(false);
                }
            });

            tickServer(server2, 2);

            onServer(server2, () -> {
                assertTrue(secondRanDuringFirst.get(),
                        "Second PERFORM_RESPAWN must have been pumped re-entrantly during the cube load");
                List<ServerPlayer> matching = server2.getPlayerList().getPlayers().stream()
                        .filter(p -> uuid.equals(p.getUUID()))
                        .toList();
                assertEquals(1, matching.size(),
                        "PlayerList.getPlayers() must have exactly ONE entry for UUID, got " + matching.size());
                ServerPlayer byUuid = server2.getPlayerList().getPlayer(uuid);
                assertNotNull(byUuid);
                assertSame(byUuid, matching.get(0), "PlayerList list entry and UUID map entry must be identical");
                assertTrue(byUuid.isAlive() && !byUuid.isRemoved(), "Respawned player must be alive and not removed");
                assertSame(byUuid, byUuid.connection.player,
                        "connection.player must equal server.getPlayerList().getPlayer(uuid)");
                assertTrue(byUuid.blockPosition().distManhattan(bedHead) <= 4,
                        "Player must have respawned at their bed " + bedHead + ", got " + byUuid.blockPosition());
            });

            // 2b. Deterministic re-entrancy strictly INSIDE PlayerList.respawn (after old player is removed and
            //     before replacement is added, while connection.player still points to the dead player).
            AtomicBoolean reenteredInsideRespawn = new AtomicBoolean(false);
            Consumer<PlayerRespawnPositionEvent> reenterListener = event -> {
                if (event.getEntity() instanceof ServerPlayer sp
                        && uuid.equals(sp.getUUID())
                        && reenteredInsideRespawn.compareAndSet(false, true)) {
                    sp.connection.handleClientCommand(new ServerboundClientCommandPacket(
                            ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                }
            };
            NeoForge.EVENT_BUS.addListener(reenterListener);
            try {
                onServer(server2, () -> {
                    ServerPlayer current = server2.getPlayerList().getPlayer(uuid);
                    assertNotNull(current);
                    BlockPos coldSpawn = new BlockPos(bedHead.getX() + 960, 64, bedHead.getZ() + 960);
                    server2.overworld().setDefaultSpawnPos(coldSpawn, 0.0F);
                    current.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    current.kill();

                    current.connection.handleClientCommand(new ServerboundClientCommandPacket(
                            ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(reenterListener);
            }

            tickServer(server2, 2);

            onServer(server2, () -> {
                assertTrue(reenteredInsideRespawn.get(),
                        "Second PERFORM_RESPAWN must have re-entered while PlayerList.respawn was in flight");
                List<ServerPlayer> matching = server2.getPlayerList().getPlayers().stream()
                        .filter(p -> uuid.equals(p.getUUID()))
                        .toList();
                assertEquals(1, matching.size(),
                        "PlayerList.getPlayers() must have exactly ONE entry after cold respawn, got " + matching.size());
                ServerPlayer byUuid = server2.getPlayerList().getPlayer(uuid);
                assertNotNull(byUuid);
                assertSame(byUuid, matching.get(0));
                assertTrue(byUuid.isAlive() && !byUuid.isRemoved());
                assertSame(byUuid, byUuid.connection.player);
            });
        } finally {
            server2.stopAndJoin();
        }
    }

    @Test
    void unifiedHoldCancellationHandlesFirstJoinTpDeathPortalAndReplacement(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            BlockPos initialSpawn = axis.getSharedSpawnPos();

            // ---- 3a. /tp during first-join wait cancels the exact arrival, releases hold immediately, and sticks across relog ----
            UUID tpUuid = UUID.fromString("00000000-0000-0000-0000-000000000811");
            int tpDestX = initialSpawn.getX() + 1200;
            int tpDestY = 120;
            int tpDestZ = initialSpawn.getZ() - 1200;
            ServerPlayer tpPlayer = loginMockPlayer(server, tpUuid, "FirstJoinTpPlayer");
            onServer(server, () -> {
                assertTrue(AxisHold.isHeld(tpPlayer), "First-join player must be held");
                assertTrue(AxisRespawn.hasActiveHandoff(tpPlayer), "First-join must share unified ACTIVE_HANDOFFS ownership");
                assertTrue(tpPlayer.isNoGravity() && tpPlayer.isInvulnerable());

                // Teleport away during first-join wait (same code path as /tp).
                tpPlayer.teleportTo(axis, tpDestX + 0.5, tpDestY, tpDestZ + 0.5, Set.of(), 0.0F, 0.0F);

                // Must be cancelled and released IMMEDIATELY.
                assertFalse(AxisRespawn.hasActiveHandoff(tpPlayer), "/tp during first-join wait must cancel handoff");
                assertFalse(AxisHold.isHeld(tpPlayer), "/tp during first-join wait must release hold");
                assertFalse(tpPlayer.isNoGravity(), "noGravity must be cleared immediately");
                assertFalse(tpPlayer.isInvulnerable(), "invulnerable must be cleared immediately");
            });
            tickServer(server, 20);
            onServer(server, () -> {
                assertTrue(Math.abs(tpPlayer.getX() - (tpDestX + 0.5)) < 2.0
                                && Math.abs(tpPlayer.getZ() - (tpDestZ + 0.5)) < 2.0,
                        "Cancelled first-join arrival must NOT yank player back to world spawn, got " + tpPlayer.position());
                server.getPlayerList().remove(tpPlayer);
            });
            ServerPlayer tpRejoined = loginMockPlayer(server, tpUuid, "FirstJoinTpPlayer");
            onServer(server, () -> {
                assertFalse(AxisHold.isHeld(tpRejoined), "Relog after /tp exit must NOT re-enter sky hold");
                assertTrue(Math.abs(tpRejoined.getX() - (tpDestX + 0.5)) < 2.0
                                && Math.abs(tpRejoined.getZ() - (tpDestZ + 0.5)) < 2.0,
                        "Relog after /tp exit must stay at /tp spot, got " + tpRejoined.position());
                server.getPlayerList().remove(tpRejoined);
            });

            // Warm one safe Overworld landing spot for the immediate-respawn test below.
            UUID anchorUuid = UUID.fromString("00000000-0000-0000-0000-000000000810");
            ServerPlayer anchorPlayer = loginMockPlayer(server, anchorUuid, "WarmAnchor");
            waitUntil(server, () -> anchorPlayer.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "anchor arrival");
            BlockPos warmSpot = onServerGet(server, anchorPlayer::blockPosition);

            // ---- 3b. Death while held clears hold BEFORE respawn; immediate next respawn does NOT leak hold across relog ----
            UUID deathUuid = UUID.fromString("00000000-0000-0000-0000-000000000812");
            int coldX1 = initialSpawn.getX() + 700;
            int coldZ1 = initialSpawn.getZ() + 700;
            onServer(server, () -> server.overworld().setDefaultSpawnPos(new BlockPos(coldX1, 64, coldZ1), 0.0F));
            ServerPlayer deathPlayer = loginMockPlayer(server, deathUuid, "DeathWhileHeld");
            ServerPlayer afterImmediateRespawn = onServerGet(server, () -> {
                assertTrue(AxisHold.isHeld(deathPlayer));
                assertTrue(AxisRespawn.hasActiveHandoff(deathPlayer));

                // Die while held!
                deathPlayer.kill();
                assertFalse(AxisRespawn.hasActiveHandoff(deathPlayer), "Death while held must cancel handoff");
                assertFalse(AxisHold.isHeld(deathPlayer), "Death while held must release hold");
                assertFalse(deathPlayer.isNoGravity());
                assertFalse(deathPlayer.isInvulnerable());

                // Point world spawn at the already-loaded warm spot so next respawn lands immediately.
                server.overworld().setDefaultSpawnPos(warmSpot, 0.0F);
                ServerPlayer r = server.getPlayerList().respawn(deathPlayer, false, Entity.RemovalReason.KILLED);
                r.connection.player = r;
                assertFalse(AxisHold.isHeld(r), "Immediate respawn after death-while-held must NOT carry a hold");
                assertFalse(AxisRespawn.hasActiveHandoff(r));
                assertFalse(r.isNoGravity());
                assertFalse(r.isInvulnerable());
                return r;
            });
            Vec3 immediatePos = onServerGet(server, () -> {
                Vec3 pos = afterImmediateRespawn.position();
                server.getPlayerList().remove(afterImmediateRespawn);
                // Move world spawn far away before relog to prove relog does NOT yank them to world spawn!
                server.overworld().setDefaultSpawnPos(new BlockPos(coldX1 + 500, 64, coldZ1 + 500), 0.0F);
                return pos;
            });
            ServerPlayer deathRejoined = loginMockPlayer(server, deathUuid, "DeathWhileHeld");
            onServer(server, () -> {
                assertFalse(AxisHold.isHeld(deathRejoined),
                        "Relog after death-while-held + immediate respawn must NOT re-enter hold");
                assertTrue(deathRejoined.position().distanceTo(immediatePos) < 2.0,
                        "Relog must stay at immediate respawn spot " + immediatePos + ", got " + deathRejoined.position());
                server.getPlayerList().remove(deathRejoined);
            });

            // ---- 3c. Same-level vertical-only portal (changeDimension) while held cancels handoff and releases hold ----
            UUID portalUuid = UUID.fromString("00000000-0000-0000-0000-000000000813");
            int coldX2 = initialSpawn.getX() - 700;
            int coldZ2 = initialSpawn.getZ() + 700;
            onServer(server, () -> server.overworld().setDefaultSpawnPos(new BlockPos(coldX2, 64, coldZ2), 0.0F));
            ServerPlayer portalPlayer = loginMockPlayer(server, portalUuid, "PortalWhileHeld");
            double[] portalX = new double[1];
            double[] portalZ = new double[1];
            onServer(server, () -> {
                assertTrue(AxisHold.isHeld(portalPlayer));
                assertTrue(AxisRespawn.hasActiveHandoff(portalPlayer));
                portalX[0] = portalPlayer.getX();
                portalZ[0] = portalPlayer.getZ();

                // Same level, SAME X and Z, ONLY Y changes (vertical Nether portal transition via changeDimension)!
                DimensionTransition verticalPortal = new DimensionTransition(
                        axis, new Vec3(portalX[0], -300.0, portalZ[0]), Vec3.ZERO, 0.0F, 0.0F, DimensionTransition.DO_NOTHING);
                Entity moved = portalPlayer.changeDimension(verticalPortal);
                assertSame(portalPlayer, moved);

                assertFalse(AxisRespawn.hasActiveHandoff(portalPlayer),
                        "Vertical same-level changeDimension must cancel pending handoff");
                assertFalse(AxisHold.isHeld(portalPlayer),
                        "Vertical same-level changeDimension must release hold");
                assertFalse(portalPlayer.isNoGravity());
                assertFalse(portalPlayer.isInvulnerable());
            });
            tickServer(server, 15);
            onServer(server, () -> {
                assertTrue(portalPlayer.getY() < -200.0,
                        "Cancelled hold must NOT snap player back up from Nether band, got Y=" + portalPlayer.getY());
                server.getPlayerList().remove(portalPlayer);
            });

            // ---- 3d. Direct replacement by a newer CubicEvents.arriveWhenReady releases hold immediately ----
            UUID replaceUuid = UUID.fromString("00000000-0000-0000-0000-000000000814");
            int coldX3 = initialSpawn.getX() - 900;
            int coldZ3 = initialSpawn.getZ() - 900;
            int replaceTargetX = warmSpot.getX();
            int replaceTargetZ = warmSpot.getZ();
            onServer(server, () -> server.overworld().setDefaultSpawnPos(new BlockPos(coldX3, 64, coldZ3), 0.0F));
            ServerPlayer replacePlayer = loginMockPlayer(server, replaceUuid, "ReplaceWhileHeld");
            onServer(server, () -> {
                assertTrue(AxisHold.isHeld(replacePlayer));
                assertTrue(AxisRespawn.hasActiveHandoff(replacePlayer));
                assertTrue(replacePlayer.isNoGravity() && replacePlayer.isInvulnerable());

                // Replace the queued Axis arrival directly with a newer non-Axis arrival (no prior teleport).
                CubicEvents.arriveWhenReady(
                        replacePlayer.createCommandSourceStack(), replacePlayer, replaceTargetX, replaceTargetZ, null);

                assertFalse(AxisRespawn.hasActiveHandoff(replacePlayer),
                        "Replacement arrival must drop Axis handoff tracking");
                assertFalse(AxisHold.isHeld(replacePlayer),
                        "Replacement arrival must release Axis hold immediately");
                assertFalse(replacePlayer.isNoGravity(),
                        "Replacement arrival must restore gravity immediately");
                assertFalse(replacePlayer.isInvulnerable(),
                        "Replacement arrival must restore vulnerability immediately");
            });
            waitUntil(server, () -> Math.abs(replacePlayer.getX() - replaceTargetX) <= 32.0
                    && Math.abs(replacePlayer.getZ() - replaceTargetZ) <= 32.0, 60_000, "replacement arrival");
        } finally {
            server.stopAndJoin();
        }
    }

    @Test
    void holdPreservesPreExistingFlagsAcrossRejoinAndSurvivesTagLimitSaturation(@TempDir Path tempDir) throws Exception {
        UUID bothUuid = UUID.fromString("00000000-0000-0000-0000-000000000821");
        UUID noGravOnlyUuid = UUID.fromString("00000000-0000-0000-0000-000000000822");
        UUID invulnOnlyUuid = UUID.fromString("00000000-0000-0000-0000-000000000823");
        UUID tagSatUuid = UUID.fromString("00000000-0000-0000-0000-000000000824");
        BlockPos coldSpawn;

        // Boot 1: arrive players, set pre-existing entity flags, begin holds, then disconnect mid-wait & restart.
        AxisTestServer server1 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server1);
            assertNotNull(axis);
            BlockPos initialSpawn = axis.getSharedSpawnPos();
            coldSpawn = new BlockPos(initialSpawn.getX() + 800, 64, initialSpawn.getZ() - 800);

            ServerPlayer pBoth = loginMockPlayer(server1, bothUuid, "FlagsBoth");
            ServerPlayer pNoGrav = loginMockPlayer(server1, noGravOnlyUuid, "FlagsNoGrav");
            ServerPlayer pInvuln = loginMockPlayer(server1, invulnOnlyUuid, "FlagsInvuln");
            ServerPlayer pTagSat = loginMockPlayer(server1, tagSatUuid, "TagSaturated");

            waitUntil(server1, () -> pBoth.getTags().contains(AxisWorlds.ARRIVED_TAG)
                    && pNoGrav.getTags().contains(AxisWorlds.ARRIVED_TAG)
                    && pInvuln.getTags().contains(AxisWorlds.ARRIVED_TAG)
                    && pTagSat.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "initial arrivals");

            // 4b. Vanilla 1024-tag saturation cannot break AxisHold begin/release.
            onServer(server1, () -> {
                for (int i = 0; i < 1024; i++) {
                    pTagSat.addTag("fill_" + i);
                }
                assertFalse(pTagSat.addTag("overflow_tag"),
                        "Precondition: player must be at vanilla's 1024-tag limit");

                pTagSat.setNoGravity(false);
                pTagSat.setInvulnerable(false);
                AxisHold.begin(pTagSat);
                assertTrue(AxisHold.isHeld(pTagSat), "AxisHold must track hold even at 1024-tag limit");
                assertTrue(pTagSat.isNoGravity() && pTagSat.isInvulnerable());

                AxisHold.release(pTagSat);
                assertFalse(AxisHold.isHeld(pTagSat), "AxisHold.release must succeed even at 1024-tag limit");
                assertFalse(pTagSat.isNoGravity());
                assertFalse(pTagSat.isInvulnerable());

                // 4c. Global onCubicArrival callback must be a no-op outside axismundi:world.
                AxisHold.begin(pTagSat);
                assertTrue(AxisHold.isHeld(pTagSat));
                pTagSat.setServerLevel(server1.overworld());
                try {
                    AxisWorlds.onCubicArrival(pTagSat);
                    assertTrue(AxisHold.isHeld(pTagSat),
                            "onCubicArrival must NOT release Axis hold when player is not in axismundi:world");
                } finally {
                    pTagSat.setServerLevel(axis);
                    AxisHold.release(pTagSat);
                }
                server1.getPlayerList().remove(pTagSat);
            });

            // 4a. Set distinct pre-existing flags on 3 players, start holds, disconnect mid-wait.
            onServer(server1, () -> {
                server1.overworld().setDefaultSpawnPos(coldSpawn, 0.0F);

                pBoth.setNoGravity(true);
                pBoth.setInvulnerable(true);
                AxisHold.begin(pBoth);

                pNoGrav.setNoGravity(true);
                pNoGrav.setInvulnerable(false);
                AxisHold.begin(pNoGrav);

                pInvuln.setNoGravity(false);
                pInvuln.setInvulnerable(true);
                AxisHold.begin(pInvuln);

                // While held, all three have hold flags enabled.
                assertTrue(AxisHold.isHeld(pBoth) && pBoth.isNoGravity() && pBoth.isInvulnerable());
                assertTrue(AxisHold.isHeld(pNoGrav) && pNoGrav.isNoGravity() && pNoGrav.isInvulnerable());
                assertTrue(AxisHold.isHeld(pInvuln) && pInvuln.isNoGravity() && pInvuln.isInvulnerable());

                // Disconnect mid-wait: original flags must be restored onto the player before save (no leaked flags),
                // while the resumable hold record remains in Axis SavedData.
                server1.getPlayerList().remove(pBoth);
                server1.getPlayerList().remove(pNoGrav);
                server1.getPlayerList().remove(pInvuln);

                assertTrue(pBoth.isNoGravity() && pBoth.isInvulnerable(),
                        "Disconnect must preserve original (true, true)");
                assertTrue(pNoGrav.isNoGravity() && !pNoGrav.isInvulnerable(),
                        "Disconnect must restore original (true, false) without leaking invulnerable");
                assertTrue(!pInvuln.isNoGravity() && pInvuln.isInvulnerable(),
                        "Disconnect must restore original (false, true) without leaking noGravity");
            });
        } finally {
            server1.stopAndJoin();
        }

        // Boot 2: full server restart on the same world! Rejoin all 3 players — Axis SavedData must resume
        // their holds WITHOUT overwriting their saved original flags, then restore exact originals on arrival!
        AxisTestServer server2 = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerPlayer rBoth = loginMockPlayer(server2, bothUuid, "FlagsBoth");
            ServerPlayer rNoGrav = loginMockPlayer(server2, noGravOnlyUuid, "FlagsNoGrav");
            ServerPlayer rInvuln = loginMockPlayer(server2, invulnOnlyUuid, "FlagsInvuln");

            onServer(server2, () -> {
                assertTrue(AxisHold.isHeld(rBoth) && rBoth.isNoGravity() && rBoth.isInvulnerable(),
                        "Hold must resume across full server restart for FlagsBoth");
                assertTrue(AxisHold.isHeld(rNoGrav) && rNoGrav.isNoGravity() && rNoGrav.isInvulnerable(),
                        "Hold must resume across full server restart for FlagsNoGrav");
                assertTrue(AxisHold.isHeld(rInvuln) && rInvuln.isNoGravity() && rInvuln.isInvulnerable(),
                        "Hold must resume across full server restart for FlagsInvuln");
            });

            waitUntil(server2, () -> !AxisHold.isHeld(rBoth) && !AxisHold.isHeld(rNoGrav) && !AxisHold.isHeld(rInvuln),
                    120_000, "resumed hold arrivals");

            onServer(server2, () -> {
                assertTrue(rBoth.isNoGravity() && rBoth.isInvulnerable(),
                        "Pre-existing (true, true) flags must survive hold+restart+release");
                assertTrue(rNoGrav.isNoGravity() && !rNoGrav.isInvulnerable(),
                        "Pre-existing (true, false) flags must survive hold+restart+release");
                assertTrue(!rInvuln.isNoGravity() && rInvuln.isInvulnerable(),
                        "Pre-existing (false, true) flags must survive hold+restart+release");
            });
        } finally {
            server2.stopAndJoin();
        }
    }
}
