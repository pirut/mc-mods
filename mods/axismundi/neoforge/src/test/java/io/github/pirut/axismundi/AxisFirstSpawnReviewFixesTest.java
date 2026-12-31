package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.AxisTestServer;
import static io.github.pirut.axismundi.AxisTestHarness.loginMockPlayer;
import static io.github.pirut.axismundi.AxisTestHarness.loginMockPlayerWithChannel;
import static io.github.pirut.axismundi.AxisTestHarness.onServer;
import static io.github.pirut.axismundi.AxisTestHarness.onServerGet;
import static io.github.pirut.axismundi.AxisTestHarness.tickServer;
import static io.github.pirut.axismundi.AxisTestHarness.waitUntil;
import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.mixin.CubicEventsAccessor;
import io.github.pirut.chunks3.ArrivalWait;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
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

    /** Makes the world's next tick one of those, every fortieth, that let go of the cubes nobody is near. */
    private static void nextTickUnloads(ServerCubeWorld cubes) {
        try {
            Field ticks = ServerCubeWorld.class.getDeclaredField("ticks");
            ticks.setAccessible(true);
            ticks.setInt(cubes, ticks.getInt(cubes) / 40 * 40 + 39);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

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

    @Test
    void arrivalCancellationLoopSafetyReplacementAndGiveUpCleanup(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);

            ServerPlayer playerA = loginMockPlayer(server, UUID.fromString("00000000-0000-0000-0000-000000000831"), "ArriveA");
            ServerPlayer playerB = loginMockPlayer(server, UUID.fromString("00000000-0000-0000-0000-000000000832"), "ArriveB");
            ServerPlayer playerC = loginMockPlayer(server, UUID.fromString("00000000-0000-0000-0000-000000000833"), "ArriveC");

            waitUntil(server, () -> playerA.getTags().contains(AxisWorlds.ARRIVED_TAG)
                    && playerB.getTags().contains(AxisWorlds.ARRIVED_TAG)
                    && playerC.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "initial arrivals");

            BlockPos spawn = axis.getSharedSpawnPos();
            int lx = spawn.getX();
            int lz = spawn.getZ();

            // ---- 5a. Multi-entry ARRIVALS cancellation + replacement during C's landing teleport ----
            // ARRIVALS order: [A (0), B (1), C (2)]. CubicEvents.arrive iterates descending: C lands first.
            // During C's teleportTo (EnteringSection fires synchronously BEFORE Cubic.arrived(C)):
            //   - A is externally teleported to stayA (must NOT be exempted by C's landing, must NOT land at spawn)
            //   - B is cancelled directly via CubicEvents.cancelArrival(B) (must NOT cause IOOBE, must NOT land)
            //   - C queues a NEW Axis handoff to a cold column (Cubic.arrived(C) must NOT clobber C's newer handoff/hold)
            Vec3 stayA = new Vec3(lx + 48.5, 322.0, lz + 48.5);
            Vec3 stayB = new Vec3(lx + 64.5, 322.0, lz + 64.5);
            int cNewX = lx + 1280;
            int cNewZ = lz + 1280;
            AtomicBoolean listenerFired = new AtomicBoolean(false);

            Consumer<EntityEvent.EnteringSection> midArriveMutator = event -> {
                if (event.getEntity() == playerC
                        && AxisRespawn.isInCubicArrive()
                        && listenerFired.compareAndSet(false, true)) {
                    // External teleport of earlier entry A within Axis during C's landing
                    playerA.teleportTo(axis, stayA.x, stayA.y, stayA.z, 0.0F, 0.0F);
                    // Direct cancelArrival of earlier entry B mid-loop
                    CubicEvents.cancelArrival(playerB);
                    // Queue a newer Axis handoff for C itself BEFORE Cubic.arrived(C) runs
                    AxisRespawn.queueHandoff(playerC, axis, cNewX, cNewZ, true, false);
                }
            };
            int bxLeaf = lx + 32;
            int bzLeaf = lz + 32;
            BlockPos[] leafProbePos = new BlockPos[1];
            // Nobody stands near the landing or the leaves: held from before the tick until the leaves have been read.
            Object landingHold = new Object(), leafHold = new Object();
            // The single CubicEvents.tick below must land C (and so fire the listener) in that very tick. Arrivals only
            // go once the cubes round the landing are loaded and its structures known, and the spawn's cubes can be let
            // go while the players stand away from it. Wait for the structures here, then load the cubes in the same
            // server task as the tick, so the landing is ready whatever the runner's timing.
            waitUntil(server, () -> {
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                return cubes.structuresReadyAround(landingAt(cubes, lx, lz));
            }, 120_000, "structures known round the spawn landing");
            NeoForge.EVENT_BUS.addListener(midArriveMutator);
            try {
                onServer(server, () -> {
                    ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                    assertNotNull(cubes);
                    int bGround = Math.max(cubes.generator().surfaceY(bxLeaf, bzLeaf), cubes.generator().waterY(bxLeaf, bzLeaf));
                    BlockPos bBase = new BlockPos(bxLeaf, bGround, bzLeaf);
                    AxisReadiness.ensureLoadedSync(axis, bBase, 1);
                    cubes.keepAround(leafHold, bBase);
                    // Build a closed leaf canopy around (bxLeaf, bGround+1, bzLeaf) so standOn would clear leaves if invoked.
                    // Persistent, as player-placed leaves are: with no log nearby, plain leaves decay on random ticks,
                    // and a decayed probe read as a cleared one.
                    BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
                    for (int dx = -4; dx <= 4; dx++) {
                        for (int dz = -4; dz <= 4; dz++) {
                            axis.setBlock(new BlockPos(bxLeaf + dx, bGround, bzLeaf + dz), Blocks.STONE.defaultBlockState(), 3);
                            axis.setBlock(new BlockPos(bxLeaf + dx, bGround + 1, bzLeaf + dz), leaves, 3);
                            axis.setBlock(new BlockPos(bxLeaf + dx, bGround + 2, bzLeaf + dz), leaves, 3);
                        }
                    }
                    leafProbePos[0] = new BlockPos(bxLeaf, bGround + 1, bzLeaf);
                    assertTrue(axis.getBlockState(leafProbePos[0]).is(Blocks.OAK_LEAVES));

                    playerA.moveTo(lx + 32.5, 322.0, lz + 32.5, 0.0F, 0.0F);
                    playerB.moveTo(stayB.x, stayB.y, stayB.z, 0.0F, 0.0F);
                    playerC.moveTo(lx + 80.5, 322.0, lz + 80.5, 0.0F, 0.0F);

                    AxisRespawn.queueHandoff(playerA, axis, lx, lz, true, false);
                    AxisRespawn.queueHandoff(playerB, axis, bxLeaf, bzLeaf, true, false);
                    AxisRespawn.queueHandoff(playerC, axis, lx, lz, true, false);

                    assertTrue(CubicEvents.arrivalPending(playerA));
                    assertTrue(CubicEvents.arrivalPending(playerB));
                    assertTrue(CubicEvents.arrivalPending(playerC));

                    BlockPos landing = landingAt(cubes, lx, lz);
                    AxisReadiness.ensureLoadedSync(axis, landing, 1);
                    assertTrue(cubes.readyAround(landing) && cubes.structuresReadyAround(landing),
                            "Precondition: the spawn landing must be ready so C lands in this tick");

                    AxisRespawn.STAND_ON_INVOKED_FOR_TEST.clear();
                    AxisRespawn.recordStandOnForTest = true;
                    cubes.keepAround(landingHold, landing);
                    // The tick may be one that lets go of the cubes nobody is near, before arrivals are looked at: make it one.
                    nextTickUnloads(cubes);
                    // Run arrive directly via CubicEvents.tick — must NOT throw IndexOutOfBoundsException!
                    assertDoesNotThrow(() -> CubicEvents.tick(axis));
                });
            } finally {
                AxisRespawn.recordStandOnForTest = false;
                NeoForge.EVENT_BUS.unregister(midArriveMutator);
            }

            onServer(server, () -> {
                ServerCubeWorld held = (ServerCubeWorld) CubicLevel.of(axis);
                BlockState leafProbe;
                try {
                    leafProbe = axis.getBlockState(leafProbePos[0]);
                } finally {
                    held.release(landingHold);
                    held.release(leafHold);
                }
                assertTrue(listenerFired.get(), "Mid-arrive listener must have fired during C's landing teleport");

                // A was externally teleported during C's arrival: must stay at stayA, hold & arrival cleared.
                assertTrue(playerA.position().distanceToSqr(stayA) < 0.01,
                        "Cancelled player A must NOT be teleported to spawn; expected " + stayA + ", got " + playerA.position());
                assertFalse(CubicEvents.arrivalPending(playerA), "A must have no pending arrival");
                assertFalse(AxisRespawn.hasActiveHandoff(playerA), "A must have no active handoff");
                assertFalse(AxisHold.isHeld(playerA), "A's AxisHold must be released");
                assertFalse(playerA.isNoGravity() || playerA.isInvulnerable());

                // B was cancelled via CubicEvents.cancelArrival mid-loop: must stay at stayB, hold & arrival cleared.
                assertTrue(playerB.position().distanceToSqr(stayB) < 0.01,
                        "Cancelled player B must NOT be teleported to spawn; expected " + stayB + ", got " + playerB.position());
                assertFalse(CubicEvents.arrivalPending(playerB), "B must have no pending arrival");
                assertFalse(AxisRespawn.hasActiveHandoff(playerB), "B must have no active handoff");
                assertFalse(AxisHold.isHeld(playerB), "B's AxisHold must be released");
                assertFalse(playerB.isNoGravity() || playerB.isInvulnerable());
                assertTrue(leafProbe.is(Blocks.OAK_LEAVES),
                        "Cancelled arrival for B must NOT invoke standOn or clear leaves at " + leafProbePos[0]);
                assertFalse(AxisRespawn.STAND_ON_INVOKED_FOR_TEST.contains(playerB.getUUID()),
                        "Cancelled arrival for B must skip CubicEvents.standOn entirely");
                assertTrue(AxisRespawn.STAND_ON_INVOKED_FOR_TEST.contains(playerC.getUUID()),
                        "Positive control: C's live arrival must have gone through standOn");

                // C queued a newer handoff during its own teleportTo: Cubic.arrived(C) must NOT have clobbered it!
                assertTrue(CubicEvents.arrivalPending(playerC),
                        "C's newer deferred handoff must be pending in ARRIVALS after arrive completes");
                assertTrue(AxisRespawn.hasActiveHandoff(playerC),
                        "C's newer Axis handoff must NOT be clobbered by the old landing's Cubic.arrived");
                assertTrue(AxisHold.isHeld(playerC) && playerC.isNoGravity() && playerC.isInvulnerable(),
                        "C's AxisHold for its newer handoff must remain active");

                // Cancelling C now must immediately release BOTH AxisHold and ArrivalHold (residentHolders == 0).
                CubicEvents.cancelArrival(playerC);
                assertFalse(CubicEvents.arrivalPending(playerC));
                assertFalse(AxisRespawn.hasActiveHandoff(playerC));
                assertFalse(AxisHold.isHeld(playerC));
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertNotNull(cubes);
                assertEquals(0, cubes.residentHolders(),
                        "All ArrivalHolds must be released immediately after cancellation");
            });

            // ---- 5b. A timed-out scaled sky hold retries safely and still accepts cancellation ----
            onServer(server, () -> {
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertNotNull(cubes);
                int farX = lx + 4096;
                int farZ = lz + 4096;
                playerA.getAttribute(Attributes.SCALE).setBaseValue(2.0);
                playerA.moveTo(farX + 0.5, 322.0, farZ + 0.5, 0.0F, 0.0F);
                AxisRespawn.queueHandoff(playerA, axis, farX, farZ, true, false);
                assertTrue(AxisHold.isHeld(playerA));
                assertTrue(CubicEvents.arrivalPending(playerA));

                // Fast-forward playerA's Arrival.waited past ArrivalWait.TOTAL so the next tick hits GIVE_UP.
                @SuppressWarnings("unchecked")
                List<Object> arrivals = (List<Object>) CubicEventsAccessor.axismundi$arrivals();
                boolean updated = false;
                for (int i = 0; i < arrivals.size(); i++) {
                    Object entry = arrivals.get(i);
                    try {
                        Method playerAcc = entry.getClass().getDeclaredMethod("player");
                        playerAcc.setAccessible(true);
                        if (playerAcc.invoke(entry) == playerA) {
                            Method waiting = entry.getClass().getDeclaredMethod("waiting", ArrivalWait.Wait.class);
                            waiting.setAccessible(true);
                            arrivals.set(i, waiting.invoke(entry, new ArrivalWait.Wait(ArrivalWait.TOTAL, -1)));
                            updated = true;
                            break;
                        }
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException(e);
                    }
                }
                assertTrue(updated, "Precondition: must locate playerA's Arrival entry");

                CubicEvents.tick(axis);

                assertTrue(CubicEvents.arrivalPending(playerA), "Timeout must retry the sky-held arrival");
                assertTrue(AxisRespawn.hasActiveHandoff(playerA));
                assertTrue(AxisHold.isHeld(playerA) && playerA.isNoGravity() && playerA.isInvulnerable());
                assertEquals(322.0, playerA.getY());
                CubicEvents.cancelArrival(playerA);
                assertFalse(CubicEvents.arrivalPending(playerA));
                assertFalse(AxisRespawn.hasActiveHandoff(playerA), "Cancellation must clear playerA's active Axis handoff");
                assertFalse(AxisHold.isHeld(playerA), "Cancellation must release playerA's AxisHold");
                assertFalse(playerA.isNoGravity() || playerA.isInvulnerable(),
                        "Cancellation must restore playerA's entity flags");
                assertEquals(0, cubes.residentHolders(),
                        "Cancellation must release playerA's ArrivalHold");
            });
        } finally {
            server.stopAndJoin();
        }
    }

    @Test
    void disconnectDuringPlayerListRespawnLeavesZeroPlayersEverywhere(@TempDir Path tempDir) throws Exception {
        UUID uuid = UUID.fromString("00000000-0000-0000-0000-000000000841");
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);

            var login = loginMockPlayerWithChannel(server, uuid, "MidRespawnDisconnect");
            ServerPlayer initial = login.player();
            waitUntil(server, () -> initial.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "initial arrival");

            AtomicBoolean disconnectedMidRespawn = new AtomicBoolean(false);
            Consumer<PlayerRespawnPositionEvent> disconnectListener = event -> {
                if (event.getEntity() instanceof ServerPlayer sp
                        && uuid.equals(sp.getUUID())
                        && disconnectedMidRespawn.compareAndSet(false, true)) {
                    sp.connection.onDisconnect(new DisconnectionDetails(Component.literal("disconnect mid-respawn")));
                    login.channel().close();
                }
            };
            NeoForge.EVENT_BUS.addListener(disconnectListener);
            try {
                onServer(server, () -> {
                    BlockPos spawn = axis.getSharedSpawnPos();
                    BlockPos coldSpawn = new BlockPos(spawn.getX() + 1440, 64, spawn.getZ() + 1440);
                    server.overworld().setDefaultSpawnPos(coldSpawn, 0.0F);
                    initial.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    initial.kill();

                    initial.connection.handleClientCommand(new ServerboundClientCommandPacket(
                            ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(disconnectListener);
            }

            tickServer(server, 2);

            onServer(server, () -> {
                assertTrue(disconnectedMidRespawn.get(),
                        "Disconnect listener must have fired inside PlayerList.respawn");
                assertTrue(server.getPlayerList().getPlayers().isEmpty(),
                        "PlayerList.getPlayers() must be empty after mid-respawn disconnect, found "
                                + server.getPlayerList().getPlayers());
                assertNull(server.getPlayerList().getPlayer(uuid),
                        "PlayerList.getPlayer(uuid) must be null after mid-respawn disconnect");
                for (ServerLevel level : server.getAllLevels()) {
                    assertTrue(level.players().isEmpty(),
                            "Level " + level.dimension().location() + " must have 0 players after mid-respawn disconnect");
                    assertNull(level.getEntity(uuid),
                            "Level " + level.dimension().location() + " must have no entity for " + uuid);
                }
            });

            // Reconnect the previously settled player: because they disconnected at sky-hold during respawn,
            // AxisHold must have been persisted so reconnect resumes hold + landing instead of falling from midair.
            ServerPlayer rejoined = loginMockPlayer(server, uuid, "MidRespawnDisconnect");
            onServer(server, () -> {
                assertTrue(AxisHold.isHeld(rejoined) || CubicEvents.arrivalPending(rejoined)
                                || AxisRespawn.isPlayerBoxClear((ServerCubeWorld) CubicLevel.of(axis),
                                        rejoined.getX(), rejoined.getY(), rejoined.getZ()),
                        "Reconnected player must resume hold/handoff (or land on verified ground) instead of falling from midair");
                if (rejoined.getY() >= AxisWorlds.SKY_HOLD_Y - 1.0) {
                    assertTrue(AxisHold.isHeld(rejoined) && rejoined.isNoGravity() && rejoined.isInvulnerable(),
                            "Reconnected player still at sky-hold Y=" + rejoined.getY() + " must be held safely");
                    assertTrue(CubicEvents.arrivalPending(rejoined),
                            "Reconnected player at sky-hold must have a queued CubicEvents arrival");
                }
            });
            waitUntil(server, () -> !AxisHold.isHeld(rejoined) && !CubicEvents.arrivalPending(rejoined),
                    120_000, "reconnected player settles safely onto ground");
            onServer(server, () -> {
                assertTrue(rejoined.getY() < AxisWorlds.SKY_HOLD_Y,
                        "Reconnected player must land below sky-hold, got Y=" + rejoined.getY());
                assertFalse(rejoined.isNoGravity() || rejoined.isInvulnerable(),
                        "Hold flags must be cleared after resumed landing");
            });
        } finally {
            server.stopAndJoin();
        }
    }

    @Test
    void scaledPlayerSkyHoldAndSpawnChecksSkipBlockedY324(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);

            ServerPlayer player = loginMockPlayer(server, UUID.fromString("00000000-0000-0000-0000-000000000851"), "ScaledPlayer");
            waitUntil(server, () -> player.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "initial arrival");

            onServer(server, () -> {
                var scaleAttr = player.getAttribute(Attributes.SCALE);
                assertNotNull(scaleAttr);
                scaleAttr.setBaseValue(2.0);
                // Refresh standing dimensions after scale change.
                player.refreshDimensions();
                assertEquals(1.2, player.getDimensions(net.minecraft.world.entity.Pose.STANDING).width(), 1.0E-4);
                assertEquals(3.6, player.getDimensions(net.minecraft.world.entity.Pose.STANDING).height(), 1.0E-4);

                BlockPos spawn = axis.getSharedSpawnPos();
                int tx = spawn.getX() + 160;
                int tz = spawn.getZ() + 160;
                BlockPos obstacle = new BlockPos(tx, 324, tz);
                AxisReadiness.ensureLoadedSync(axis, obstacle, 1);
                for (int y = 320; y <= 336; y++) {
                    axis.setBlock(new BlockPos(tx, y, tz), Blocks.AIR.defaultBlockState(), 3);
                }
                axis.setBlock(obstacle, Blocks.STONE.defaultBlockState(), 3);

                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertNotNull(cubes);

                // Unscaled default player (height 1.8) fits cleanly at Y=322 (top 323.8 < 324).
                Vec3 defaultHold = AxisWorlds.skyHoldPosition(axis, tx, tz);
                assertEquals(AxisWorlds.SKY_HOLD_Y, defaultHold.y, 1.0E-6,
                        "Unscaled player should still hold at Y=322 when only Y=324 is solid");

                // Scaled player (SCALE=2.0 -> 1.2 x 3.6) intersects Y=324 at Y=322, 323, 324 and must hold at Y=325.
                assertFalse(AxisRespawn.isPlayerBoxClear(cubes, tx + 0.5, 322.0, tz + 0.5, 0.6, 3.6));
                assertFalse(AxisRespawn.isPlayerBoxClear(cubes, tx + 0.5, 323.0, tz + 0.5, 0.6, 3.6));
                assertFalse(AxisRespawn.isPlayerBoxClear(cubes, tx + 0.5, 324.0, tz + 0.5, 0.6, 3.6));

                Vec3 scaledHold = AxisWorlds.skyHoldPosition(axis, tx, tz, player);
                assertEquals(325.0, scaledHold.y, 1.0E-6,
                        "Scaled player (SCALE=2.0) must skip Y=322..324 and hold cleanly at Y=325");
                assertTrue(AxisRespawn.isPlayerBoxClear(cubes, scaledHold.x, scaledHold.y, scaledHold.z, 0.6, 3.6),
                        "Returned scaled sky-hold must not intersect any solid block");

                // Verify scaled resolveSafeOverworldSpawn too: floor at 321 with ceiling block at 324 fits 1.8m
                // unscaled player at Y=322, but 3.6m scaled player must skip Y=322 and stand on top of Y=324 at Y=325.
                axis.setBlock(new BlockPos(tx, 321, tz), Blocks.STONE.defaultBlockState(), 3);
                Vec3 unscaledLanding = AxisRespawn.resolveSafeOverworldSpawn(axis, tx, tz);
                assertNotNull(unscaledLanding);
                assertEquals(322.0, unscaledLanding.y, 1.0E-6);

                Vec3 scaledLanding = AxisRespawn.resolveSafeOverworldSpawn(axis, tx, tz, player);
                assertNotNull(scaledLanding);
                assertEquals(325.0, scaledLanding.y, 1.0E-6,
                        "Scaled spawn search must skip 2-block-tall gap under Y=324 and land at Y=325");

                // End-to-end queued arrival check: build a 2-block-high stone overhang across the whole arrival reach
                // at the Overworld surface (standOn sees 2 blocks of headroom at g+1..g+2, but scale-2 player's
                // 3.6m hitbox collides with the solid roof at g+3). Axis must relocate the final landing so the
                // landed scale-2 player has ZERO collisions.
                int ox = spawn.getX() + 192;
                int oz = spawn.getZ() + 192;
                int surfY = Math.max(cubes.generator().surfaceY(ox, oz), cubes.generator().waterY(ox, oz));
                AxisReadiness.ensureLoadedSync(axis, new BlockPos(ox, surfY, oz), 1);
                for (int dx = -6; dx <= 6; dx++) {
                    for (int dz = -6; dz <= 6; dz++) {
                        int g = Math.max(cubes.generator().surfaceY(ox + dx, oz + dz), cubes.generator().waterY(ox + dx, oz + dz));
                        axis.setBlock(new BlockPos(ox + dx, g, oz + dz), Blocks.STONE.defaultBlockState(), 3);
                        axis.setBlock(new BlockPos(ox + dx, g + 1, oz + dz), Blocks.AIR.defaultBlockState(), 3);
                        axis.setBlock(new BlockPos(ox + dx, g + 2, oz + dz), Blocks.AIR.defaultBlockState(), 3);
                        axis.setBlock(new BlockPos(ox + dx, g + 3, oz + dz), Blocks.STONE.defaultBlockState(), 3);
                        for (int clearY = g + 4; clearY <= g + 10; clearY++) {
                            axis.setBlock(new BlockPos(ox + dx, clearY, oz + dz), Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                }
                player.moveTo(ox + 0.5, 325.0, oz + 0.5, 0.0F, 0.0F);
                AxisRespawn.queueHandoff(player, axis, ox, oz, true, false);
                assertTrue(CubicEvents.arrivalPending(player));
            });

            waitUntil(server, () -> !CubicEvents.arrivalPending(player), 60_000, "scaled player queued landing");

            onServer(server, () -> {
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertNotNull(cubes);
                assertTrue(axis.noCollision(player, player.getBoundingBox()),
                        "Landed scale-2 player must have zero block collisions at " + player.position()
                                + " box=" + player.getBoundingBox());
                assertTrue(AxisRespawn.isPlayerBoxClear(cubes, player.getX(), player.getY(), player.getZ(), 0.6, 3.6),
                        "Landed scale-2 player's full 1.2x3.6 AABB must be clear at " + player.position());
            });
        } finally {
            server.stopAndJoin();
        }
    }

    @Test
    void respawnEventRedirectSuppressesAxisHoldAndWorldSpawnHandoff(@TempDir Path tempDir) throws Exception {
        UUID uuid = UUID.fromString("00000000-0000-0000-0000-000000000861");
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);

            ServerPlayer initial = loginMockPlayer(server, uuid, "RedirectedRespawner");
            waitUntil(server, () -> initial.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "initial arrival");

            BlockPos spawn = axis.getSharedSpawnPos();
            Vec3 redirectTarget = new Vec3(spawn.getX() + 8.5, 210.0, spawn.getZ() + 8.5);
            BlockPos coldSpawn = new BlockPos(spawn.getX() + 1760, 64, spawn.getZ() - 1760);

            onServer(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, BlockPos.containing(redirectTarget), 1);
                axis.setBlock(BlockPos.containing(redirectTarget).below(), Blocks.STONE.defaultBlockState(), 3);
                axis.setBlock(BlockPos.containing(redirectTarget), Blocks.AIR.defaultBlockState(), 3);
                axis.setBlock(BlockPos.containing(redirectTarget).above(), Blocks.AIR.defaultBlockState(), 3);
                server.overworld().setDefaultSpawnPos(coldSpawn, 0.0F);
                initial.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
            });

            // ---- 8a. PlayerRespawnPositionEvent redirects cold respawn to another position in Axis ----
            AtomicBoolean posEventFired = new AtomicBoolean(false);
            Consumer<PlayerRespawnPositionEvent> posRedirect = event -> {
                if (event.getEntity() instanceof ServerPlayer sp
                        && uuid.equals(sp.getUUID())
                        && posEventFired.compareAndSet(false, true)) {
                    event.setDimensionTransition(new DimensionTransition(
                            axis, redirectTarget, Vec3.ZERO, 0.0F, 0.0F, DimensionTransition.DO_NOTHING));
                }
            };
            NeoForge.EVENT_BUS.addListener(posRedirect);
            ServerPlayer afterPosRedirect;
            try {
                afterPosRedirect = onServerGet(server, () -> {
                    initial.kill();
                    return server.getPlayerList().respawn(initial, false, Entity.RemovalReason.KILLED);
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(posRedirect);
            }

            onServer(server, () -> {
                assertTrue(posEventFired.get(), "PlayerRespawnPositionEvent must have fired");
                assertTrue(afterPosRedirect.position().distanceToSqr(redirectTarget) < 0.01,
                        "Player must be at redirected Axis position " + redirectTarget + ", got " + afterPosRedirect.position());
                assertFalse(AxisHold.isHeld(afterPosRedirect),
                        "Redirected respawn must NOT apply AxisHold");
                assertFalse(afterPosRedirect.isNoGravity() || afterPosRedirect.isInvulnerable(),
                        "Redirected respawn must NOT set hold flags");
                assertFalse(AxisRespawn.hasActiveHandoff(afterPosRedirect),
                        "Redirected respawn must NOT queue an Axis world-spawn handoff");
                assertFalse(CubicEvents.arrivalPending(afterPosRedirect),
                        "Redirected respawn must NOT queue a CubicEvents arrival");
            });

            // ---- 8b. PlayerRespawnEvent teleports player away from holdPos to another position in Axis ----
            AtomicBoolean respawnEventFired = new AtomicBoolean(false);
            Consumer<PlayerEvent.PlayerRespawnEvent> postRedirect = event -> {
                if (event.getEntity() instanceof ServerPlayer sp
                        && uuid.equals(sp.getUUID())
                        && respawnEventFired.compareAndSet(false, true)) {
                    // Inside PlayerRespawnEvent (before PlayerList.respawn returns and connection.player is updated),
                    // mods reposition the newly created ServerPlayer directly via moveTo/setPos.
                    sp.moveTo(redirectTarget.x, redirectTarget.y, redirectTarget.z, 0.0F, 0.0F);
                }
            };
            NeoForge.EVENT_BUS.addListener(postRedirect);
            ServerPlayer afterRespawnRedirect;
            try {
                afterRespawnRedirect = onServerGet(server, () -> {
                    afterPosRedirect.kill();
                    return server.getPlayerList().respawn(afterPosRedirect, false, Entity.RemovalReason.KILLED);
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(postRedirect);
            }

            onServer(server, () -> {
                assertTrue(respawnEventFired.get(), "PlayerRespawnEvent must have fired");
                assertTrue(afterRespawnRedirect.position().distanceToSqr(redirectTarget) < 0.01,
                        "Player must remain at PlayerRespawnEvent target " + redirectTarget + ", got " + afterRespawnRedirect.position());
                assertFalse(AxisHold.isHeld(afterRespawnRedirect),
                        "PlayerRespawnEvent-redirected respawn must NOT apply AxisHold");
                assertFalse(afterRespawnRedirect.isNoGravity() || afterRespawnRedirect.isInvulnerable(),
                        "PlayerRespawnEvent-redirected respawn must NOT set hold flags");
                assertFalse(AxisRespawn.hasActiveHandoff(afterRespawnRedirect),
                        "PlayerRespawnEvent-redirected respawn must NOT queue an Axis world-spawn handoff");
                assertFalse(CubicEvents.arrivalPending(afterRespawnRedirect),
                        "PlayerRespawnEvent-redirected respawn must NOT queue a CubicEvents arrival");
            });

            // ---- 8c. PlayerRespawnEvent calls sp.teleportTo(axis, ...) while connection.player is still oldPlayer ----
            AtomicBoolean sameLevelTpFired = new AtomicBoolean(false);
            Consumer<PlayerEvent.PlayerRespawnEvent> sameLevelTpRedirect = event -> {
                if (event.getEntity() instanceof ServerPlayer sp
                        && uuid.equals(sp.getUUID())
                        && sameLevelTpFired.compareAndSet(false, true)) {
                    // During PlayerRespawnEvent, connection.player is still oldPlayer; teleportTo(axis, ...) routes
                    // through connection.teleport leaving sp.position() at holdPos. Axis must still detect it!
                    sp.teleportTo(axis, redirectTarget.x, redirectTarget.y, redirectTarget.z, 0.0F, 0.0F);
                }
            };
            NeoForge.EVENT_BUS.addListener(sameLevelTpRedirect);
            ServerPlayer afterSameLevelTp;
            try {
                afterSameLevelTp = onServerGet(server, () -> {
                    afterRespawnRedirect.kill();
                    return server.getPlayerList().respawn(afterRespawnRedirect, false, Entity.RemovalReason.KILLED);
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(sameLevelTpRedirect);
            }

            onServer(server, () -> {
                assertTrue(sameLevelTpFired.get(), "PlayerRespawnEvent same-level teleportTo must have fired");
                assertFalse(AxisHold.isHeld(afterSameLevelTp),
                        "Same-level teleportTo during PlayerRespawnEvent must NOT apply AxisHold");
                assertFalse(afterSameLevelTp.isNoGravity() || afterSameLevelTp.isInvulnerable(),
                        "Same-level teleportTo during PlayerRespawnEvent must NOT set hold flags");
                assertFalse(AxisRespawn.hasActiveHandoff(afterSameLevelTp),
                        "Same-level teleportTo during PlayerRespawnEvent must NOT queue Axis handoff");
                assertFalse(CubicEvents.arrivalPending(afterSameLevelTp),
                        "Same-level teleportTo during PlayerRespawnEvent must NOT queue CubicEvents arrival");
            });

            // ---- 8c2. PlayerRespawnEvent calls sp.connection.teleport(...) directly (only the connection hook sees it) ----
            AtomicBoolean connTpFired = new AtomicBoolean(false);
            Consumer<PlayerEvent.PlayerRespawnEvent> connTpRedirect = event -> {
                if (event.getEntity() instanceof ServerPlayer sp
                        && uuid.equals(sp.getUUID())
                        && connTpFired.compareAndSet(false, true)) {
                    sp.connection.teleport(redirectTarget.x, redirectTarget.y, redirectTarget.z, 0.0F, 0.0F);
                }
            };
            NeoForge.EVENT_BUS.addListener(connTpRedirect);
            ServerPlayer afterConnTp;
            try {
                afterConnTp = onServerGet(server, () -> {
                    afterSameLevelTp.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    afterSameLevelTp.kill();
                    return server.getPlayerList().respawn(afterSameLevelTp, false, Entity.RemovalReason.KILLED);
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(connTpRedirect);
            }
            onServer(server, () -> {
                assertTrue(connTpFired.get(), "PlayerRespawnEvent connection.teleport must have fired");
                assertFalse(AxisHold.isHeld(afterConnTp),
                        "Direct connection.teleport during PlayerRespawnEvent must NOT apply AxisHold");
                assertFalse(AxisRespawn.hasActiveHandoff(afterConnTp) || CubicEvents.arrivalPending(afterConnTp),
                        "Direct connection.teleport during PlayerRespawnEvent must NOT queue an Axis handoff");
            });

            // ---- 8c3. Same-spot teleports during PlayerRespawnEvent (relative flags, absolute coords) keep the hold ----
            AtomicBoolean sameSpotFired = new AtomicBoolean(false);
            Consumer<PlayerEvent.PlayerRespawnEvent> sameSpotTp = event -> {
                if (event.getEntity() instanceof ServerPlayer sp
                        && uuid.equals(sp.getUUID())
                        && sameSpotFired.compareAndSet(false, true)) {
                    double hx = sp.getX();
                    double hy = sp.getY();
                    double hz = sp.getZ();
                    sp.teleportTo(hx, hy, hz);
                    sp.connection.teleport(hx, hy, hz, sp.getYRot(), sp.getXRot(),
                            net.minecraft.world.entity.RelativeMovement.ROTATION);
                }
            };
            NeoForge.EVENT_BUS.addListener(sameSpotTp);
            ServerPlayer afterSameSpot;
            try {
                afterSameSpot = onServerGet(server, () -> {
                    afterConnTp.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    afterConnTp.kill();
                    return server.getPlayerList().respawn(afterConnTp, false, Entity.RemovalReason.KILLED);
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(sameSpotTp);
            }
            onServer(server, () -> {
                assertTrue(sameSpotFired.get(), "PlayerRespawnEvent same-spot teleport must have fired");
                assertTrue(AxisHold.isHeld(afterSameSpot) && afterSameSpot.isNoGravity() && afterSameSpot.isInvulnerable(),
                        "Same-spot teleport to holdPos must NOT be treated as a redirect; hold must survive");
                assertTrue(AxisRespawn.hasActiveHandoff(afterSameSpot) && CubicEvents.arrivalPending(afterSameSpot),
                        "Same-spot teleport to holdPos must keep the queued arrival handoff");
            });

            // ---- 8d. Nested PlayerList.respawn(playerB) inside PlayerRespawnEvent(playerA) must not erase A's hold ----
            UUID uuidB = UUID.fromString("00000000-0000-0000-0000-000000000862");
            ServerPlayer playerB = loginMockPlayer(server, uuidB, "NestedRespawnB");
            waitUntil(server, () -> playerB.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "playerB initial arrival");
            // playerB's initial arrival loaded coldSpawn; move default spawn to a fresh cold column so both
            // player A and nested player B take the deferred sky-hold respawn path.
            BlockPos freshColdSpawn = new BlockPos(spawn.getX() + 2240, 64, spawn.getZ() + 2240);
            onServer(server, () -> server.overworld().setDefaultSpawnPos(freshColdSpawn, 0.0F));

            AtomicBoolean nestedFired = new AtomicBoolean(false);
            ServerPlayer[] respawnedB = new ServerPlayer[1];
            Consumer<PlayerEvent.PlayerRespawnEvent> nestedListener = event -> {
                if (event.getEntity() instanceof ServerPlayer sp
                        && uuid.equals(sp.getUUID())
                        && nestedFired.compareAndSet(false, true)) {
                    playerB.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    playerB.kill();
                    respawnedB[0] = server.getPlayerList().respawn(playerB, false, Entity.RemovalReason.KILLED);
                }
            };
            NeoForge.EVENT_BUS.addListener(nestedListener);
            ServerPlayer afterNestedA;
            try {
                afterNestedA = onServerGet(server, () -> {
                    afterSameSpot.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    afterSameSpot.kill();
                    return server.getPlayerList().respawn(afterSameSpot, false, Entity.RemovalReason.KILLED);
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(nestedListener);
            }

            onServer(server, () -> {
                assertTrue(nestedFired.get(), "Nested PlayerList.respawn(B) listener must have fired inside respawn(A)");
                assertNotNull(respawnedB[0]);
                assertTrue(AxisHold.isHeld(afterNestedA) && afterNestedA.isNoGravity() && afterNestedA.isInvulnerable(),
                        "Nested respawn of player B must NOT erase player A's deferred AxisHold");
                assertTrue(AxisRespawn.hasActiveHandoff(afterNestedA) && CubicEvents.arrivalPending(afterNestedA),
                        "Nested respawn of player B must NOT erase player A's queued arrival handoff");
                assertTrue(AxisHold.isHeld(respawnedB[0]) && CubicEvents.arrivalPending(respawnedB[0]),
                        "Nested player B must also keep its own deferred hold and arrival");
            });

            // ---- 8e. A PlayerRespawnEvent listener that throws must not leave a stale respawn frame behind ----
            Consumer<PlayerEvent.PlayerRespawnEvent> throwing = event -> {
                if (event.getEntity() instanceof ServerPlayer sp && uuid.equals(sp.getUUID())) {
                    throw new IllegalStateException("test: listener failure");
                }
            };
            NeoForge.EVENT_BUS.addListener(throwing);
            try {
                onServer(server, () -> {
                    int before = AxisRespawn.respawnFrameDepth();
                    assertThrows(RuntimeException.class,
                            () -> server.getPlayerList().respawn(afterNestedA, false, Entity.RemovalReason.KILLED));
                    assertEquals(before, AxisRespawn.respawnFrameDepth(),
                            "A throwing respawn must unwind its respawn frame");
                });
            } finally {
                NeoForge.EVENT_BUS.unregister(throwing);
            }
        } finally {
            server.stopAndJoin();
        }
    }

    @Test
    void stalledSkyHoldCubeReadTimesOutCleanlyToSafeCeiling(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, SEED, 2);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);

            onServer(server, () -> {
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertNotNull(cubes);

                BlockPos spawn = axis.getSharedSpawnPos();
                int sx = spawn.getX() + 2400;
                int sz = spawn.getZ() + 2400;
                long stalledKey = CubeKey.pack(sx >> 4, AxisWorlds.SKY_HOLD_Y >> 4, sz >> 4);
                assertNull(cubes.cube(stalledKey), "Precondition: target sky-hold cube must be unloaded");

                // Inject a never-completing CompletableFuture into ServerCubeWorld.syncLoads to deterministically
                // simulate a stalled disk/generator read on the exact cube skyHoldPosition awaits.
                Long2ObjectOpenHashMap<CompletableFuture<?>> syncLoads;
                try {
                    Field f = ServerCubeWorld.class.getDeclaredField("syncLoads");
                    f.setAccessible(true);
                    @SuppressWarnings("unchecked")
                    Long2ObjectOpenHashMap<CompletableFuture<?>> map =
                            (Long2ObjectOpenHashMap<CompletableFuture<?>>) f.get(cubes);
                    syncLoads = map;
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }

                CompletableFuture<Object> stalledFuture = new CompletableFuture<>();
                syncLoads.put(stalledKey, stalledFuture);
                AxisWorlds.setSkyHoldLoadTimeoutNanosForTest(TimeUnit.MILLISECONDS.toNanos(100));
                try {
                    long startNanos = System.nanoTime();
                    Vec3 hold = AxisWorlds.skyHoldPosition(axis, sx, sz);
                    long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

                    assertEquals(AxisWorlds.SAFE_CEILING_HOLD_Y, hold.y, 1.0E-6,
                            "Stalled sky-hold cube read must fall through cleanly to SAFE_CEILING_HOLD_Y");
                    assertTrue(elapsedMs < 2000L,
                            "Stalled sky-hold cube read must return within bounded timeout, took " + elapsedMs + " ms");

                    // Second lookup for the same stalled cube must NOT re-enter loadAllNow or launch a duplicate worker read.
                    syncLoads.remove(stalledKey);
                    long secondStart = System.nanoTime();
                    Vec3 hold2 = AxisWorlds.skyHoldPosition(axis, sx, sz);
                    long secondMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - secondStart);
                    assertFalse(syncLoads.containsKey(stalledKey),
                            "Second skyHoldPosition call must NOT start a duplicate loadAllNow on stalled cube");
                    assertTrue(hold2.y > AxisBands.END_MAX_Y,
                            "Second skyHoldPosition call must skip stalled upper-transition cube, got Y=" + hold2.y);
                    assertTrue(secondMs < 2000L,
                            "Second skyHoldPosition call must stay bounded, took " + secondMs + " ms");

                    // Pending UntouchedStoreQueue save with a stalled encode future must also respect the sky-hold deadline
                    // (clamped to remainingSkyHoldLoadNanos instead of blocking for the 5-second drainTimeoutMillis).
                    int ux = spawn.getX() + 2720;
                    int uz = spawn.getZ() + 2720;
                    long untouchedKey = CubeKey.pack(ux >> 4, AxisWorlds.SKY_HOLD_Y >> 4, uz >> 4);
                    assertNull(cubes.cube(untouchedKey));
                    try {
                        Field qf = ServerCubeWorld.class.getDeclaredField("untouchedStores");
                        qf.setAccessible(true);
                        Object queue = qf.get(cubes);
                        Field pf = queue.getClass().getDeclaredField("pending");
                        pf.setAccessible(true);
                        @SuppressWarnings("unchecked")
                        Long2ObjectOpenHashMap<Object> pendingMap = (Long2ObjectOpenHashMap<Object>) pf.get(queue);

                        // Construct an UntouchedStoreQueue.Entry whose attempt is already claimed by a stalled worker.
                        Class<?> entryClass = Class.forName("io.github.pirut.chunks3.ServerCubeWorld$UntouchedStoreQueue$Entry");
                        var ctor = entryClass.getDeclaredConstructors()[0];
                        ctor.setAccessible(true);
                        io.github.pirut.chunks3.Cube dummyCube =
                                new io.github.pirut.chunks3.Cube(ux >> 4, AxisWorlds.SKY_HOLD_Y >> 4, uz >> 4, null);
                        Object entry = ctor.newInstance(
                                dummyCube,
                                false,
                                java.util.List.of(),
                                (java.util.function.Supplier<Object>) () -> null,
                                (java.util.concurrent.Executor) Runnable::run,
                                (java.util.concurrent.Executor) Runnable::run);
                        Field af = entryClass.getDeclaredField("attempt");
                        af.setAccessible(true);
                        Object attempt = af.get(entry);
                        Field claimedF = attempt.getClass().getDeclaredField("claimed");
                        claimedF.setAccessible(true);
                        ((java.util.concurrent.atomic.AtomicBoolean) claimedF.get(attempt)).set(true);

                        pendingMap.put(untouchedKey, entry);
                        try {
                            long uStart = System.nanoTime();
                            Vec3 uHold = AxisWorlds.skyHoldPosition(axis, ux, uz);
                            long uMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - uStart);
                            assertEquals(AxisWorlds.SAFE_CEILING_HOLD_Y, uHold.y, 1.0E-6,
                                    "Stalled UntouchedStoreQueue drain must respect sky-hold deadline and fall back to ceiling");
                            assertTrue(uMs < 2000L,
                                    "Stalled UntouchedStoreQueue drain must NOT wait 5s drainTimeoutMillis, took " + uMs + " ms");
                        } finally {
                            pendingMap.remove(untouchedKey);
                        }
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException(e);
                    }
                } finally {
                    AxisWorlds.resetSkyHoldLoadTimeoutNanosForTest();
                    if (syncLoads.get(stalledKey) == stalledFuture) {
                        syncLoads.remove(stalledKey);
                    }
                    stalledFuture.complete(null);
                }
            });
        } finally {
            server.stopAndJoin();
        }
    }

    /** The block CubicEvents.arrive waits on for an arrival at this column: the ground or water surface. */
    private static BlockPos landingAt(ServerCubeWorld cubes, int x, int z) {
        return new BlockPos(x, Math.max(cubes.generator().surfaceY(x, z), cubes.generator().waterY(x, z)), z);
    }
}
