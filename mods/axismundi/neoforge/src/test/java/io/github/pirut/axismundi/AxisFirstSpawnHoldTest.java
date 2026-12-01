package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.AxisTestHarness.AxisTestServer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * First-spawn safety: from the moment a player is placed (first join, a rejoin before the first arrival, or a
 * respawn that has to wait for its spawn column) until {@code CubicEvents.arriveWhenReady} lands them, they are
 * never inside a block, take no damage, and finish standing on the surface. Survival mode; every server tick is
 * sampled, and each sampled position is checked against the real terrain once the arrival has loaded it (a
 * position inside not-yet-loaded terrain cannot be judged while the player waits there).
 *
 * <p>Seed {@code 1729} is the CI client play-test's seed, whose spawn column (96, 30) has its real surface at Y 70
 * while the pre-extraction height estimate says 63, which used to put the waiting player at Y 64, inside stone.
 */
class AxisFirstSpawnHoldTest {
    private static final long SEED = 1729L;

    /** Samples one player (looked up by name each tick, so a rejoin or respawn is followed) on the server thread. */
    private static final class Recorder {
        final String name;
        final AxisTestServer server;
        final List<Sample> samples = new ArrayList<>();
        final List<String> damage = new ArrayList<>();
        final Consumer<ServerTickEvent.Post> tick = this::onTick;
        final Consumer<PlayerEvent.PlayerLoggedInEvent> login = this::onLogin;
        final Consumer<LivingIncomingDamageEvent> hurt = this::onHurt;
        volatile boolean recording;

        record Sample(int tick, Vec3 pos, AABB box, double eyeY, float health, GameType mode, boolean noGravity,
                      boolean invulnerable, boolean held, int sourcePlayers) {
            @Override
            public String toString() {
                return String.format("t%d (%.2f %.2f %.2f) hp=%.1f %s%s%s%s", tick, pos.x, pos.y, pos.z, health, mode,
                        noGravity ? " noGravity" : "", invulnerable ? " invulnerable" : "", held ? " held" : "");
            }
        }

        Recorder(AxisTestServer server, String name) {
            this.server = server;
            this.name = name;
            NeoForge.EVENT_BUS.addListener(tick);
            NeoForge.EVENT_BUS.addListener(login);
            NeoForge.EVENT_BUS.addListener(hurt);
        }

        void close() {
            NeoForge.EVENT_BUS.unregister(tick);
            NeoForge.EVENT_BUS.unregister(login);
            NeoForge.EVENT_BUS.unregister(hurt);
        }

        private void onTick(ServerTickEvent.Post event) {
            if (!recording) return;
            ServerPlayer player = event.getServer().getPlayerList().getPlayerByName(name);
            if (player != null) sample(player);
        }

        private void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
            if (recording && event.getEntity() instanceof ServerPlayer player && name.equals(player.getGameProfile().getName())) {
                sample(player);
            }
        }

        private void onHurt(LivingIncomingDamageEvent event) {
            if (recording && event.getEntity() instanceof ServerPlayer player && name.equals(player.getGameProfile().getName())) {
                damage.add(event.getSource().getMsgId() + " " + event.getAmount());
            }
        }

        /** Records the player's state now; callable from the server thread only. */
        void sample(ServerPlayer player) {
            if (player.level().dimension() != AxisWorlds.WORLD) return;
            samples.add(new Sample(server.getTickCount(), player.position(), player.getBoundingBox(), player.getEyeY(),
                    player.getHealth(), player.gameMode.getGameModeForPlayer(), player.isNoGravity(), player.isInvulnerable(),
                    AxisHold.isHeld(player), server.overworld().players().size()));
        }
    }

    private static boolean insideTerrain(ServerLevel axis, Recorder.Sample s) {
        if (!axis.noCollision(s.box())) return true;
        BlockPos eye = BlockPos.containing(s.pos().x, s.eyeY(), s.pos().z);
        BlockState state = axis.getBlockState(eye);
        return state.isSuffocating(axis, eye);
    }

    /**
     * Fails if any sample of the window had the player inside terrain (judged against the terrain as it is
     * loaded now), took damage, lost health, or had a player in the hidden source Overworld.
     */
    private static void assertSafeWindow(AxisTestServer server, ServerLevel axis, Recorder rec, String label) throws Exception {
        onServer(server, () -> {
            assertFalse(rec.samples.isEmpty(), label + ": nothing was sampled");
            // Load the (few) cubes the player stood in, so a position inside terrain can be judged against real blocks.
            Set<BlockPos> cubeCorners = new LinkedHashSet<>();
            for (Recorder.Sample s : rec.samples) {
                BlockPos feet = BlockPos.containing(s.pos());
                cubeCorners.add(new BlockPos(feet.getX() >> 4 << 4, feet.getY() >> 4 << 4, feet.getZ() >> 4 << 4));
                cubeCorners.add(new BlockPos(feet.getX() >> 4 << 4, (feet.getY() + 2) >> 4 << 4, feet.getZ() >> 4 << 4));
            }
            for (BlockPos corner : cubeCorners) AxisReadiness.ensureLoadedSync(axis, corner, 0);
            for (Recorder.Sample s : rec.samples) {
                assertEquals(GameType.SURVIVAL, s.mode(), label + ": must be Survival, " + s);
                assertFalse(insideTerrain(axis, s), label + ": player was inside blocks at " + s + "\nwindow: " + rec.samples);
                assertEquals(20.0F, s.health(), 0.0F, label + ": player lost health at " + s + "\nwindow: " + rec.samples);
                assertEquals(0, s.sourcePlayers(), label + ": the hidden source Overworld must never hold a player, " + s);
            }
            assertTrue(rec.damage.isEmpty(), label + ": player was damaged: " + rec.damage + "\nwindow: " + rec.samples);
        });
    }

    /** The final state: standing on the surface in the Overworld band, free of the hold. */
    private static void assertLandedOnSurface(AxisTestServer server, ServerLevel axis, ServerPlayer player, String label) throws Exception {
        onServer(server, () -> {
            AxisReadiness.ensureLoadedSync(axis, player.blockPosition(), 1);
            BlockPos feet = player.blockPosition();
            BlockPos below = BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ());
            assertSame(axis, player.level(), label);
            assertEquals(AxisBands.Band.OVERWORLD, AxisBands.ofY(feet.getY()), label + ": must land in the Overworld band, at " + player.position());
            assertTrue(axis.noCollision(player), label + ": must land clear of blocks, at " + player.position());
            BlockState ground = axis.getBlockState(below);
            assertFalse(ground.getCollisionShape(axis, below).isEmpty() || ground.isAir(), label + ": needs solid ground, got " + ground);
            assertTrue(ground.getFluidState().isEmpty(), label + ": must not land in water, got " + ground);
            assertFalse(player.isNoGravity(), label + ": gravity must be back");
            assertFalse(player.isInvulnerable(), label + ": must be vulnerable again");
            assertFalse(AxisHold.isHeld(player), label + ": the hold must be over");
            assertTrue(player.getTags().contains(AxisWorlds.ARRIVED_TAG), label + ": must be marked arrived");
        });
    }

    @Test
    void firstJoinRejoinAndRespawnNeverPutThePlayerInsideBlocks(@TempDir Path tempDir) throws Exception {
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
            BlockPos spawn = axis.getSharedSpawnPos();

            // ---- 1. First join (cold world): every tick from the join to the arrival ----
            UUID uuid = UUID.fromString("00000000-0000-0000-0000-000000000701");
            Recorder first = new Recorder(server, "FirstJoiner");
            ServerPlayer player;
            try {
                first.recording = true;
                var login = loginMockPlayerWithChannel(server, uuid, "FirstJoiner");
                player = login.player();
                onServer(server, () -> {
                    player.connection.tick(); // EmbeddedChannel has no socket event loop.
                    assertTrue(login.channel().outboundMessages().stream().noneMatch(message ->
                            message instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket packet
                                    && packet.payload() instanceof SpawnReady));
                });
                waitUntil(server, () -> player.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "first-join arrival");
                tickServer(server, 3);
                onServer(server, () -> {
                    player.connection.tick();
                    login.channel().runPendingTasks();
                    boolean landed = false;
                    boolean terrain = false;
                    int signals = 0;
                    for (Object message : login.channel().outboundMessages()) {
                        if (message instanceof net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket pos
                                && Math.abs(pos.getY() - player.getY()) < 0.1) landed = true;
                        if (message instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket packet) {
                            if (landed && packet.payload() instanceof io.github.pirut.chunks3.net.CubePayloads.CubeData cube
                                    && cube.y() == (player.getBlockY() >> 4)) terrain = true;
                            if (packet.payload() instanceof SpawnReady) {
                                assertTrue(landed && terrain, "First display requires the landing teleport followed by terrain");
                                signals++;
                            }
                        }
                    }
                    assertEquals(1, signals);
                });
                first.recording = false;

                assertSafeWindow(server, axis, first, "first join");
                onServer(server, () -> {
                    Recorder.Sample atJoin = first.samples.get(0);
                    assertTrue(atJoin.held() && atJoin.noGravity() && atJoin.invulnerable(),
                            "A cold first join has no known surface yet, so it must wait held: " + atJoin);
                    assertTrue(first.samples.size() > 5, "The wait must span several ticks: " + first.samples);
                });
                assertLandedOnSurface(server, axis, player, "first join");
                onServer(server, () -> assertTrue(Math.abs(player.getX() - spawn.getX()) <= 16 && Math.abs(player.getZ() - spawn.getZ()) <= 16,
                        "Must land near the world spawn " + spawn + ", got " + player.position()));
            } finally {
                first.close();
            }

            // ---- 2. Rejoin before the first arrival: the saved player is held again, never left in a block ----
            UUID rejoinUuid = UUID.fromString("00000000-0000-0000-0000-000000000702");
            Recorder rejoin = new Recorder(server, "Rejoiner");
            try {
                // A cold spawn column, so the first arrival is still pending when the player leaves.
                int rejoinX = spawn.getX() + 640;
                int rejoinZ = spawn.getZ() - 640;
                onServer(server, () -> server.overworld().setDefaultSpawnPos(new BlockPos(rejoinX, 64, rejoinZ), 0.0F));
                rejoin.recording = true;
                ServerPlayer firstLogin = loginMockPlayer(server, rejoinUuid, "Rejoiner");
                tickServer(server, 2);
                onServer(server, () -> {
                    assertFalse(firstLogin.getTags().contains(AxisWorlds.ARRIVED_TAG), "Precondition: still waiting for the first arrival");
                    server.getPlayerList().remove(firstLogin);
                });
                ServerPlayer rejoined = loginMockPlayer(server, rejoinUuid, "Rejoiner");
                onServer(server, () -> {
                    assertTrue(AxisHold.isHeld(rejoined) && rejoined.isNoGravity() && rejoined.isInvulnerable(),
                            "A player who left mid-wait must be held again on rejoin, got " + rejoined.position());
                    assertFalse(rejoined.getTags().contains(AxisWorlds.ARRIVED_TAG));
                });
                waitUntil(server, () -> rejoined.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000, "rejoin arrival");
                tickServer(server, 3);
                rejoin.recording = false;
                assertSafeWindow(server, axis, rejoin, "rejoin");
                assertLandedOnSurface(server, axis, rejoined, "rejoin");
            } finally {
                rejoin.close();
            }

            // ---- 3. Respawn that must wait for a cold spawn column ----
            int coldX = spawn.getX() + 320;
            int coldZ = spawn.getZ() + 320;
            Recorder respawn = new Recorder(server, "FirstJoiner");
            try {
                ServerPlayer respawned = onServerGet(server, () -> {
                    server.overworld().setDefaultSpawnPos(new BlockPos(coldX, 64, coldZ), 0.0F);
                    player.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                    assertNull(AxisRespawn.resolveSafeOverworldSpawn(axis, coldX, coldZ), "Precondition: the cold spawn column is not loaded");
                    respawn.recording = true;
                    ServerPlayer sp = server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
                    sp.connection.player = sp;
                    respawn.sample(sp);
                    assertTrue(AxisRespawn.hasActiveHandoff(sp), "A cold respawn must hand off to the arrival");
                    Recorder.Sample atRespawn = respawn.samples.get(0);
                    assertTrue(atRespawn.held() && atRespawn.noGravity() && atRespawn.invulnerable(),
                            "A waiting respawn must be held: " + atRespawn);
                    return sp;
                });
                waitUntil(server, () -> !AxisRespawn.hasActiveHandoff(respawned), 120_000, "respawn arrival");
                tickServer(server, 3);
                respawn.recording = false;
                assertSafeWindow(server, axis, respawn, "respawn");
                onServer(server, () -> assertTrue(Math.abs(respawned.getX() - coldX) <= 32 && Math.abs(respawned.getZ() - coldZ) <= 32,
                        "Must land near the cold spawn, got " + respawned.position()));
                assertLandedOnSurface(server, axis, respawned, "respawn");
            } finally {
                respawn.close();
            }

            // ---- S8/N5: nothing above promoted the hidden source Overworld ----
            int promoted = sourceFullLoads.values().stream().mapToInt(AtomicInteger::get).sum();
            assertEquals(0, promoted, "The hidden source levels must never reach FULL, got " + sourceFullLoads);
        } finally {
            NeoForge.EVENT_BUS.unregister(fullLoadListener);
            server.stopAndJoin();
        }
    }
}
