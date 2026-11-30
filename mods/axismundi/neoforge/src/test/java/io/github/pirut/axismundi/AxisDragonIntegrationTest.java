package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.yggdrasil.ServicesKeySet;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import io.github.pirut.axismundi.dragon.AxisDragon;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.net.CubePayloads;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import net.minecraft.SystemReport;
import net.minecraft.Util;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.debugchart.LocalSampleLogger;
import net.minecraft.util.debugchart.SampleLogger;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonChargePlayerPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonLandingApproachPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonSittingScanningPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonStrafePlayerPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonTakeoffPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TheEndPortalBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.dimension.end.DragonRespawnAnimation;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless Axis Mundi preset-boot integration test for PR 5 (Ender Dragon fight in the End layer, Y 640..895).
 *
 * <p>Covers S11, N8, and S12 end-to-end without waiting on PR 4 portals by placing a fake {@link ServerPlayer}
 * directly in the End layer:
 * <ul>
 *   <li>Sole ownership: {@code axismundi:world} owns {@link EndDragonFight}; source {@code Level.END} stays dormant.</li>
 *   <li>First visit: boss bar shows near island (not in Overworld), dragon spawns at Y >= 700, 10 spike crystals
 *       match (and decoy Overworld crystal is ignored), crystals heal the dragon.</li>
 *   <li>Reload with a live dragon: same dragon reconnects, no duplicate spawns, {@code fightOrigin} restored.</li>
 *   <li>The kill: active exit portal at Y >= 640 discovered via End cubes (never carrier BEs), dragon egg at Y >= 640,
 *       radius-96 gateway at shifted vanilla Y (715).</li>
 *   <li>Reload after the kill: fight stays killed, boss bar hidden, no new dragon, portal/egg/gateway persist.</li>
 *   <li>4-crystal respawn: respawn animation gated on cube readiness (N8), beam targets shifted to End Y, pillars
 *       rebuild End-locally without placing obsidian below 640 or clearing Overworld blocks, new dragon spawns at Y >= 700.</li>
 * </ul>
 */
class AxisDragonIntegrationTest {
    private static final Logger LOG = LoggerFactory.getLogger(AxisDragonIntegrationTest.class);
    private static final long WORLD_SEED = 777123L;
    private static final Services NO_SERVICES = new Services(null, ServicesKeySet.EMPTY, null, null);
    private static final UUID PLAYER_UUID = UUID.fromString("22222222-3333-4444-5555-666666666666");

    @Test
    void fullDragonFightLifecycleKillReloadAndRespawn(@TempDir Path tempDir) throws Exception {
        UUID liveDragonUuid;
        BlockPos expectedPodiumPos;
        BlockPos expectedGatewayPos;

        // =========================================================================
        // Boot 1: Fresh Axis Mundi preset -> first visit, crystals, healing
        // =========================================================================
        AxisTestServer server = AxisTestServer.boot(tempDir, WORLD_SEED);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            ServerLevel srcEnd = AxisWorlds.sourceEnd(server);
            assertNotNull(axis, "axismundi:world must exist");
            assertNotNull(srcEnd, "source minecraft:the_end must exist");

            // S12: Axis owns fight data; source End fight stays dormant.
            assertNull(srcEnd.getDragonFight(), "Source Level.END dragonFight must remain null/dormant");
            EndDragonFight fight = axis.getDragonFight();
            assertNotNull(fight, "axismundi:world must own the EndDragonFight");

            // Login fake player (lands in Overworld initially) -> boss bar must NOT include Overworld player.
            LOG.info("[AxisDragonTest] Boot 1 booted; logging in player");
            ServerPlayer player = loginMockPlayer(server, PLAYER_UUID, "DragonTester");
            waitUntil(server, 240_000, () -> player.getTags().contains(AxisWorlds.ARRIVED_TAG),
                    "player did not finish initial Overworld arrival");

            ServerBossEvent bossEvent = getField(fight, "dragonEvent");
            assertTrue(bossEvent.getPlayers().isEmpty(),
                    "Overworld player must not receive the End dragon boss bar");

            // S5: Gliding below Y=640 inside the shifted 192-block vanilla sphere (Y=576..639.99)
            // must NOT show the boss bar or activate/pin the End fight.
            onServer(server, () -> {
                player.setInvulnerable(true);
                for (double belowY : new double[]{600.0, 639.5}) {
                    player.teleportTo(axis, 0.5, belowY, 0.5, 0.0F, 0.0F);
                    for (int t = 0; t < 25; t++) {
                        fight.tick();
                    }
                    assertTrue(bossEvent.getPlayers().isEmpty(),
                            "Player below End band at Y=" + belowY + " must not see boss bar (S5)");
                    assertFalse(AxisReadiness.isPinned(axis, fight),
                            "Player below End band at Y=" + belowY + " must not pin End arena (S5)");
                    assertTrue(axis.getDragons().isEmpty(),
                            "Player below End band at Y=" + belowY + " must not spawn dragon (S5)");
                }
            });

            LOG.info("[AxisDragonTest] Boot 1 Overworld arrival & S5 sub-End guard done; teleporting to End layer");
            // Place fake player directly in the End layer near the main island.
            onServer(server, () -> {
                player.setInvulnerable(true);
                player.teleportTo(axis, 12.5, 710.0, 12.5, 0.0F, 0.0F);
            });

            // Wait for EndDragonFight to detect player, pin/ready the arena cube box, scan state, and spawn dragon.
            waitUntil(server, 180_000, () -> !axis.getDragons().isEmpty(),
                    "Ender Dragon did not spawn in End layer after arena readied");

            LOG.info("[AxisDragonTest] Boot 1 dragon spawned; verifying boss bar, Y>=700, 10 crystals, healing");
            // Verify boss bar, arena pin readiness, dragon spawn Y >= 700, fightOrigin, and 10 spike crystals.
            EnderDragon dragon = onServerGet(server, () -> {
                assertTrue(bossEvent.isVisible(), "Boss bar must be visible while dragon is alive");
                assertTrue(bossEvent.getPlayers().contains(player), "Boss bar must include player in End layer");
                assertTrue(AxisReadiness.isPinReady(axis, fight), "Arena cube lease must be pinned and ready");
                assertEquals(1, axis.getDragons().size(), "Exactly one dragon should spawn");

                EnderDragon d = axis.getDragons().get(0);
                assertTrue(d.getY() >= 700.0, "Dragon must spawn at Y >= 700, got " + d.getY());
                assertEquals(AxisBands.END_ORIGIN, d.getFightOrigin(), "Dragon fightOrigin must be END_ORIGIN (0, 640, 0)");
                assertSame(fight, d.getDragonFight(), "Dragon must reference axis EndDragonFight");
                return d;
            });
            liveDragonUuid = dragon.getUUID();

            // Force crystal scan and verify count matches all 10 vanilla spikes + bounded End-band crystal scan (S12).
            List<SpikeFeature.EndSpike> spikes = onServerGet(server, () -> SpikeFeature.getSpikesForLevel(axis));
            assertEquals(10, spikes.size(), "Vanilla End must have 10 spikes");

            // ServerCubeWorld.placeEntities() spawns newly adopted cube entities every 20 ticks; wait for all 10 spike crystals to land.
            waitUntil(server, 60_000, () -> {
                invokePrivate(fight, "updateCrystalCount");
                return fight.getCrystalsAlive() == 10;
            }, "Crystal count did not reach 10 (all End spikes); last count=" + fight.getCrystalsAlive());

            onServer(server, () -> {
                invokePrivate(fight, "updateCrystalCount");
                assertEquals(10, fight.getCrystalsAlive(), "Crystal count must match all 10 End spikes");

                // Place a decoy EndCrystal in Overworld directly beneath spike 0 -> must NOT ignite, count, or trigger strafe on destroy (S3).
                SpikeFeature.EndSpike s0 = spikes.get(0);
                BlockPos overworldPos = new BlockPos(s0.getCenterX(), 120, s0.getCenterZ());
                AxisDragon.ensureCubesLoadedAround(axis, overworldPos, 1);
                axis.setBlockAndUpdate(overworldPos, Blocks.AIR.defaultBlockState());
                EndCrystal decoy = new EndCrystal(axis, overworldPos.getX() + 0.5, overworldPos.getY(), overworldPos.getZ() + 0.5);
                axis.addFreshEntity(decoy);
                decoy.tick();
                assertFalse(axis.getBlockState(overworldPos).is(Blocks.FIRE),
                        "Overworld EndCrystal must not spontaneously light fire");

                invokePrivate(fight, "updateCrystalCount");
                assertEquals(10, fight.getCrystalsAlive(),
                        "Crystal scan must be bounded to End band [640, 895] and ignore Overworld decoy");

                // S3: Destroying an Overworld crystal must NOT invoke EndDragonFight.onCrystalDestroyed or strafe the player.
                dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
                player.setInvulnerable(false);
                decoy.hurt(axis.damageSources().playerAttack(player), 10.0F);
                player.setInvulnerable(true);
                assertTrue(decoy.isRemoved(), "Overworld decoy crystal should be destroyed by attack");
                assertEquals(EnderDragonPhase.HOLDING_PATTERN, dragon.getPhaseManager().getCurrentPhase().getPhase(),
                        "Breaking an Overworld crystal must not send the End dragon into STRAFE_PLAYER (S3)");
                assertEquals(10, fight.getCrystalsAlive(),
                        "Breaking an Overworld crystal must not change End crystal count (S3)");

                // S4: A crystal based at Y=639.0 has hitbox [639, 641] intersecting [640, 896),
                // but must be excluded from count, resetSpikeCrystals, and EnderDragon healing scan.
                BlockPos boundaryPos = new BlockPos(s0.getCenterX(), AxisBands.END_MIN_Y - 1, s0.getCenterZ());
                AxisDragon.ensureCubesLoadedAround(axis, boundaryPos, 1);
                EndCrystal decoy639 = new EndCrystal(axis, boundaryPos.getX() + 0.5, boundaryPos.getY(), boundaryPos.getZ() + 0.5);
                decoy639.setInvulnerable(true);
                decoy639.setBeamTarget(AxisDragon.DRAGON_BEAM_TARGET);
                axis.addFreshEntity(decoy639);

                invokePrivate(fight, "updateCrystalCount");
                assertEquals(10, fight.getCrystalsAlive(),
                        "Crystal based at Y=639 must not be counted in End crystal scan (S4)");

                fight.resetSpikeCrystals();
                assertTrue(decoy639.isInvulnerable(),
                        "resetSpikeCrystals must not clear invulnerability on a Y=639 crystal (S4)");
                assertEquals(AxisDragon.DRAGON_BEAM_TARGET, decoy639.getBeamTarget(),
                        "resetSpikeCrystals must not clear beam target on a Y=639 crystal (S4)");

                // Position damaged dragon at Y=648 (9 blocks above decoy639, >60 blocks below spike0 top) -> must NOT lock on or heal.
                dragon.nearestCrystal = null;
                dragon.setHealth(150.0F);
                dragon.setPos(s0.getCenterX() + 0.5, AxisBands.END_MIN_Y + 8.0, s0.getCenterZ() + 0.5);
                for (int i = 0; i < 15; i++) {
                    invokePrivate(dragon, "checkCrystals");
                }
                assertNull(dragon.nearestCrystal, "Dragon healing scan must ignore crystal at Y=639 (S4)");
                assertEquals(150.0F, dragon.getHealth(), "Dragon must not heal from crystal at Y=639 (S4)");
                decoy639.discard();

                // S1: Landing approach & takeoff findClosestNode queries must use shifted Y=745 (not stuck on node 0).
                player.setInvulnerable(false);
                dragon.setPos(0.5, 725.0, 0.5);
                dragon.getPhaseManager().setPhase(EnderDragonPhase.LANDING_APPROACH);
                DragonLandingApproachPhase landingPhase =
                        (DragonLandingApproachPhase) dragon.getPhaseManager().getCurrentPhase();

                player.teleportTo(axis, -35.5, 705.0, 0.5, 0.0F, 0.0F);
                setField(landingPhase, "currentPath", null);
                invokePrivate(landingPhase, "findNewTarget");
                net.minecraft.world.level.pathfinder.Path landingPathA = getField(landingPhase, "currentPath");
                assertNotNull(landingPathA, "Landing approach path A must be non-null");
                assertTrue(landingPathA.getNodeCount() >= 2, "Landing approach path A should include ring node + podium");
                Node approachNodeA = landingPathA.getNode(landingPathA.getNodeCount() - 2);

                player.teleportTo(axis, 0.5, 705.0, 35.5, 0.0F, 0.0F);
                setField(landingPhase, "currentPath", null);
                invokePrivate(landingPhase, "findNewTarget");
                net.minecraft.world.level.pathfinder.Path landingPathB = getField(landingPhase, "currentPath");
                assertNotNull(landingPathB, "Landing approach path B must be non-null");
                assertTrue(landingPathB.getNodeCount() >= 2, "Landing approach path B should include ring node + podium");
                Node approachNodeB = landingPathB.getNode(landingPathB.getNodeCount() - 2);
                assertNotEquals(approachNodeA, approachNodeB,
                        "Landing approach must pick direction-dependent shifted nodes instead of falling back to node 0 (S1)");
                assertTrue(approachNodeA.y >= AxisBands.END_MIN_Y && approachNodeB.y >= AxisBands.END_MIN_Y,
                        "Landing approach nodes must lie in the End band (S1)");

                dragon.getPhaseManager().setPhase(EnderDragonPhase.TAKEOFF);
                DragonTakeoffPhase takeoffPhase = (DragonTakeoffPhase) dragon.getPhaseManager().getCurrentPhase();
                dragon.setYRot(0.0F);
                dragon.setYHeadRot(0.0F);
                setField(takeoffPhase, "currentPath", null);
                invokePrivate(takeoffPhase, "findNewTarget");
                net.minecraft.world.level.pathfinder.Path takeoffPathA = getField(takeoffPhase, "currentPath");
                assertNotNull(takeoffPathA, "Takeoff path A must be non-null");
                Node takeoffNodeA = takeoffPathA.getEndNode();

                dragon.setYRot(180.0F);
                dragon.setYHeadRot(180.0F);
                setField(takeoffPhase, "currentPath", null);
                invokePrivate(takeoffPhase, "findNewTarget");
                net.minecraft.world.level.pathfinder.Path takeoffPathB = getField(takeoffPhase, "currentPath");
                assertNotNull(takeoffPathB, "Takeoff path B must be non-null");
                Node takeoffNodeB = takeoffPathB.getEndNode();
                assertNotEquals(takeoffNodeA, takeoffNodeB,
                        "Takeoff must pick yaw-dependent shifted nodes instead of falling back to node 0 (S1)");
                assertFalse(takeoffNodeA.x == 60 && takeoffNodeA.z == 0,
                        "Takeoff node A must not fall back to node 0, got " + takeoffNodeA);
                assertFalse(takeoffNodeB.x == 60 && takeoffNodeB.z == 0,
                        "Takeoff node B must not fall back to node 0, got " + takeoffNodeB);
                assertTrue(takeoffNodeA.y >= AxisBands.END_MIN_Y && takeoffNodeB.y >= AxisBands.END_MIN_Y,
                        "Takeoff nodes must lie in the End band (S1)");

                // S2: Sitting scanning close-range lookup must ignore players below Y=640 while preserving
                // vanilla's +/-10 Y selector, and the 150-block charge scan must also ignore players below Y=640.
                dragon.setPos(0.5, AxisBands.END_MIN_Y + 4.0, 0.5);
                dragon.getPhaseManager().setPhase(EnderDragonPhase.SITTING_SCANNING);
                DragonSittingScanningPhase scanPhase =
                        (DragonSittingScanningPhase) dragon.getPhaseManager().getCurrentPhase();
                // Off-band player within 20 blocks horizontally and 5 blocks vertically (Y=639) -> must NOT trigger SITTING_ATTACKING.
                setField(scanPhase, "scanningTime", 26);
                player.teleportTo(axis, 5.5, AxisBands.END_MIN_Y - 1.0, 0.5, 0.0F, 0.0F);
                scanPhase.doServerTick();
                assertEquals(EnderDragonPhase.SITTING_SCANNING, dragon.getPhaseManager().getCurrentPhase().getPhase(),
                        "Close-range sitting scan must ignore player below Y=640 (S2)");
                // In-band player outside vanilla +/-10 Y range (Y=656 vs dragon Y=644) -> must NOT trigger SITTING_ATTACKING.
                setField(scanPhase, "scanningTime", 26);
                player.teleportTo(axis, 5.5, AxisBands.END_MIN_Y + 16.0, 0.5, 0.0F, 0.0F);
                scanPhase.doServerTick();
                assertEquals(EnderDragonPhase.SITTING_SCANNING, dragon.getPhaseManager().getCurrentPhase().getPhase(),
                        "Close-range sitting scan must preserve vanilla +/-10 Y selector (S2)");
                // In-band player inside vanilla +/-10 Y range (Y=646 vs dragon Y=644) -> MUST trigger SITTING_ATTACKING.
                setField(scanPhase, "scanningTime", 26);
                player.teleportTo(axis, 5.5, AxisBands.END_MIN_Y + 6.0, 0.5, 0.0F, 0.0F);
                scanPhase.doServerTick();
                assertEquals(EnderDragonPhase.SITTING_ATTACKING, dragon.getPhaseManager().getCurrentPhase().getPhase(),
                        "Close-range sitting scan must still attack End-band players within +/-10 Y (S2)");

                // 150-block charge scan with off-band player (Y=600) -> must transition to TAKEOFF, not CHARGING_PLAYER.
                dragon.setPos(0.5, 725.0, 0.5);
                dragon.getPhaseManager().setPhase(EnderDragonPhase.SITTING_SCANNING);
                scanPhase = (DragonSittingScanningPhase) dragon.getPhaseManager().getCurrentPhase();
                setField(scanPhase, "scanningTime", 99);
                player.teleportTo(axis, 15.5, 600.0, 15.5, 0.0F, 0.0F);
                scanPhase.doServerTick();
                assertEquals(EnderDragonPhase.TAKEOFF, dragon.getPhaseManager().getCurrentPhase().getPhase(),
                        "Sitting scanning must not charge a player below Y=640 (S2)");

                dragon.getPhaseManager().setPhase(EnderDragonPhase.CHARGING_PLAYER);
                DragonChargePlayerPhase chargePhase =
                        (DragonChargePlayerPhase) dragon.getPhaseManager().getCurrentPhase();
                chargePhase.setTarget(new Vec3(10.0, 580.0, 10.0));
                assertNotNull(chargePhase.getFlyTargetLocation());
                assertTrue(chargePhase.getFlyTargetLocation().y >= AxisBands.END_MIN_Y,
                        "Charge phase fly target must clamp into End band (S2)");

                // Strafe on End floor (Y=640) where vanilla height offset can be -0.6 -> target stays >= 640.
                // N1: Position dragon at Y=649.8 directly above player at Y=640.0 with a finished path:
                // unclamped target Y=639.4 has dist^2 = 108.16 >= 100 (skips reroute), whereas clamped target Y=640.0
                // has dist^2 = 96.04 < 100 (triggers findNewTarget() reroute immediately).
                player.teleportTo(axis, 12.5, AxisBands.END_MIN_Y, 12.5, 0.0F, 0.0F);
                dragon.setPos(12.5, AxisBands.END_MIN_Y + 9.8, 12.5);
                dragon.getPhaseManager().setPhase(EnderDragonPhase.STRAFE_PLAYER);
                DragonStrafePlayerPhase strafePhase =
                        (DragonStrafePlayerPhase) dragon.getPhaseManager().getCurrentPhase();
                strafePhase.setTarget(player);
                assertEquals(EnderDragonPhase.STRAFE_PLAYER, dragon.getPhaseManager().getCurrentPhase().getPhase(),
                        "End-band player should stay valid for strafe");
                if (strafePhase.getFlyTargetLocation() != null) {
                    assertTrue(strafePhase.getFlyTargetLocation().y >= AxisBands.END_MIN_Y,
                            "Strafe fly target must stay >= 640 even when player is on End floor (S2)");
                }
                net.minecraft.world.level.pathfinder.Path donePath =
                        new net.minecraft.world.level.pathfinder.Path(List.of(), BlockPos.ZERO, false);
                setField(strafePhase, "currentPath", donePath);
                strafePhase.doServerTick();
                net.minecraft.world.level.pathfinder.Path afterStrafeTickPath = getField(strafePhase, "currentPath");
                assertNotSame(donePath, afterStrafeTickPath,
                        "Strafe must clamp targetLocation before the <100 distSq reroute check (N1)");
                if (strafePhase.getFlyTargetLocation() != null) {
                    assertTrue(strafePhase.getFlyTargetLocation().y >= AxisBands.END_MIN_Y,
                            "Rerouted strafe fly target must stay >= 640 (N1)");
                }
                // Player drops below Y=640 -> strafe must abort back to HOLDING_PATTERN on next tick.
                player.teleportTo(axis, 12.5, 630.0, 12.5, 0.0F, 0.0F);
                strafePhase.doServerTick();
                assertEquals(EnderDragonPhase.HOLDING_PATTERN, dragon.getPhaseManager().getCurrentPhase().getPhase(),
                        "Strafe must abort when target leaves End band (S2)");

                // Restore player to End layer and dragon to HOLDING_PATTERN for healing check & reload.
                player.setInvulnerable(true);
                player.teleportTo(axis, 12.5, 710.0, 12.5, 0.0F, 0.0F);
                dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
            });

            // Verify crystals heal the dragon.
            onServer(server, () -> {
                SpikeFeature.EndSpike s0 = spikes.get(0);
                dragon.setHealth(150.0F);
                dragon.setPos(s0.getCenterX() + 0.5, s0.getHeight() + AxisBands.END_OFFSET + 4.0, s0.getCenterZ() + 0.5);
            });
            waitUntil(server, 60_000, () -> dragon.getHealth() > 150.0F,
                    "End crystals did not heal damaged Ender Dragon in End layer");

            // Verify inactive exit podium exists at Y >= 640 and hasActiveExitPortal is false before kill.
            onServer(server, () -> {
                BlockPos podium = getField(fight, "portalLocation");
                assertNotNull(podium, "Inactive exit podium location must be initialized");
                assertTrue(podium.getY() >= AxisBands.END_MIN_Y,
                        "Podium must be at Y >= 640, got " + podium);
                assertFalse(AxisDragon.hasActiveExitPortalInEndCubes(axis, AxisBands.END_ORIGIN),
                        "No active exit portal before dragon kill");
            });
        } finally {
            server.stopAndJoin();
        }

        // =========================================================================
        // Boot 2: Reload with a LIVE dragon -> reconnect, fightOrigin, then KILL
        LOG.info("[AxisDragonTest] Boot 1 complete; starting Boot 2 (live-dragon reload + kill)");
        // =========================================================================
        server = AxisTestServer.boot(tempDir, WORLD_SEED);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            ServerLevel srcEnd = AxisWorlds.sourceEnd(server);
            assertNull(srcEnd.getDragonFight(), "Source Level.END dragonFight must remain null on live reload");
            EndDragonFight fight = axis.getDragonFight();
            assertNotNull(fight);

            ServerPlayer player = loginMockPlayer(server, PLAYER_UUID, "DragonTester");
            onServer(server, () -> {
                player.setInvulnerable(true);
                player.teleportTo(axis, 12.5, 710.0, 12.5, 0.0F, 0.0F);
            });

            waitUntil(server, 120_000, () -> AxisReadiness.isPinReady(axis, fight) && !axis.getDragons().isEmpty(),
                    "Reloaded live dragon or arena readiness did not stabilize");

            // Give dragon a couple ticks to reconnect aiStep -> dragonFight.
            waitUntil(server, 60_000, () -> {
                List<? extends EnderDragon> list = axis.getDragons();
                return list.size() == 1 && list.get(0).getDragonFight() == fight;
            }, "Reloaded live dragon did not reconnect to EndDragonFight");

            EnderDragon reloadedDragon = onServerGet(server, () -> {
                assertEquals(1, axis.getDragons().size(), "Reload must not spawn a duplicate dragon");
                EnderDragon d = axis.getDragons().get(0);
                assertEquals(liveDragonUuid, d.getUUID(), "Reloaded dragon must keep the same UUID");
                assertEquals(AxisBands.END_ORIGIN, d.getFightOrigin(),
                        "Reloaded dragon must restore fightOrigin to END_ORIGIN (S12)");
                assertTrue(d.getY() >= AxisBands.END_MIN_Y,
                        "Reloaded dragon must remain in End band, got Y=" + d.getY());
                ServerBossEvent bossEvent = getField(fight, "dragonEvent");
                assertTrue(bossEvent.isVisible(), "Boss bar must stay visible after live-dragon reload");
                assertTrue(bossEvent.getPlayers().contains(player), "Player must see boss bar after live-dragon reload");
                return d;
            });

            // Determine which gateway index will be popped next (last element of gateways list) before killing.
            int nextGatewayIdx = onServerGet(server, () -> {
                List<Integer> gateways = getField(fight, "gateways");
                assertEquals(20, gateways.size(), "Fresh fight must have all 20 pending gateways");
                return gateways.get(gateways.size() - 1);
            });
            int gx = Mth.floor(96.0 * Math.cos(2.0 * (-Math.PI + (Math.PI / 20.0) * nextGatewayIdx)));
            int gz = Mth.floor(96.0 * Math.sin(2.0 * (-Math.PI + (Math.PI / 20.0) * nextGatewayIdx)));
            expectedGatewayPos = new BlockPos(gx, AxisDragon.AXIS_GATEWAY_Y, gz);

            LOG.info("[AxisDragonTest] Boot 2 live dragon reconnected; killing dragon");
            // Kill the dragon!
            onServer(server, reloadedDragon::kill);

            // Verify kill outputs: active exit portal (End cubes, NOT carrier BEs), dragon egg, shifted gateway.
            expectedPodiumPos = onServerGet(server, () -> {
                assertTrue(fight.hasPreviouslyKilledDragon(), "previouslyKilled must be true after kill");
                assertTrue(fight.saveData().dragonKilled(), "dragonKilled must be true after kill");

                ServerBossEvent bossEvent = getField(fight, "dragonEvent");
                assertFalse(bossEvent.isVisible(), "Boss bar must hide after kill");

                BlockPos podium = getField(fight, "portalLocation");
                assertNotNull(podium, "portalLocation must be set after kill");
                assertTrue(podium.getY() >= AxisBands.END_MIN_Y,
                        "Exit portal podium must be at Y >= 640, got " + podium);

                // Active portal blocks in End cubes, discovered via End cube scan (S11).
                assertTrue(axis.getBlockState(podium.east()).is(Blocks.END_PORTAL),
                        "Active exit portal block must exist adjacent to podium center");
                assertTrue(AxisDragon.hasActiveExitPortalInEndCubes(axis, AxisBands.END_ORIGIN),
                        "End cube scan must find active exit portal");
                assertTrue((boolean) invokePrivate(fight, "hasActiveExitPortal"),
                        "EndDragonFight.hasActiveExitPortal() must return true from End cubes");

                // Carrier chunk (0, 0) must NOT hold End portal BEs (confirming discovery did not rely on carrier BEs).
                LevelChunk carrier = axis.getChunk(0, 0);
                for (BlockEntity carrierBe : carrier.getBlockEntities().values()) {
                    assertFalse(carrierBe instanceof TheEndPortalBlockEntity,
                            "Carrier chunk should not hold cubic End portal block entities");
                }

                // Dragon egg above podium pillar at Y >= 640.
                BlockPos eggPos = null;
                for (int y = podium.getY() + 1; y <= podium.getY() + 8; y++) {
                    BlockPos probe = new BlockPos(podium.getX(), y, podium.getZ());
                    if (axis.getBlockState(probe).is(Blocks.DRAGON_EGG)) {
                        eggPos = probe;
                        break;
                    }
                }
                assertNotNull(eggPos, "Dragon egg must be placed atop the podium pillar after first kill");
                assertTrue(eggPos.getY() >= AxisBands.END_MIN_Y, "Dragon egg must be at Y >= 640");

                // End gateway at radius 96 at shifted vanilla Y (75 + 640 = 715).
                assertTrue(axis.getBlockState(expectedGatewayPos).is(Blocks.END_GATEWAY),
                        "End gateway must spawn at shifted vanilla Y=715 at " + expectedGatewayPos);
                assertTrue(axis.getBlockState(expectedGatewayPos.above(2)).is(Blocks.BEDROCK),
                        "End gateway top bedrock cap must exist at " + expectedGatewayPos.above(2));
                assertFalse(axis.getBlockState(new BlockPos(gx, 75, gz)).is(Blocks.END_GATEWAY),
                        "Gateway must NOT spawn at unshifted Overworld Y=75");

                return podium;
            });
        } finally {
            server.stopAndJoin();
        }

        // =========================================================================
        // Boot 3: Reload AFTER the kill -> stays killed, then 4-crystal RESPAWN
        LOG.info("[AxisDragonTest] Boot 2 complete; starting Boot 3 (post-kill reload + N8 + 4-crystal respawn)");
        // =========================================================================
        server = AxisTestServer.boot(tempDir, WORLD_SEED);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            ServerLevel srcEnd = AxisWorlds.sourceEnd(server);
            assertNull(srcEnd.getDragonFight(), "Source Level.END dragonFight must remain null on post-kill reload");
            EndDragonFight fight = axis.getDragonFight();
            assertNotNull(fight);

            // Verify N8 gating: while arena cubes are NOT ready, a staged respawn animation must NOT advance.
            onServer(server, () -> {
                assertFalse(AxisReadiness.isPinReady(axis, fight), "Arena should not be pinned yet before player arrives");
                setField(fight, "respawnStage", DragonRespawnAnimation.PREPARING_TO_SUMMON_PILLARS);
                setField(fight, "respawnCrystals", List.of());
                setField(fight, "respawnTime", 7);

                // Even if a player is added to dragonEvent while arena is NOT ready, tick() must pause respawnTime.
                ServerPlayer player = loginMockPlayerUnchecked(axis.getServer(), PLAYER_UUID, "DragonTester");
                player.setInvulnerable(true);
                player.teleportTo(axis, 12.5, 710.0, 12.5, 0.0F, 0.0F);
                ServerBossEvent bossEvent = getField(fight, "dragonEvent");
                bossEvent.addPlayer(player);

                // Arena pin just started -> not ready synchronously on this tick -> respawnTime must stay 7!
                if (!AxisDragon.isArenaReady(axis, fight, AxisBands.END_ORIGIN)) {
                    fight.tick();
                    assertEquals(7, (int) getField(fight, "respawnTime"),
                            "N8: respawnTime must not advance while arena cubes are not ready");
                    assertEquals(DragonRespawnAnimation.PREPARING_TO_SUMMON_PILLARS, getField(fight, "respawnStage"),
                            "N8: respawnStage must stay paused while arena cubes are not ready");
                }
                // Clear synthetic N8 probe so we verify clean post-kill state once arena finishes loading.
                setField(fight, "respawnStage", null);
                setField(fight, "respawnCrystals", null);
                setField(fight, "respawnTime", 0);
            });

            waitUntil(server, 120_000, () -> AxisReadiness.isPinReady(axis, fight),
                    "Post-kill arena did not become ready");

            // Tick 40 fight ticks and confirm post-kill state persists cleanly.
            onServer(server, () -> {
                for (int t = 0; t < 40; t++) {
                    fight.tick();
                }
                assertTrue(fight.hasPreviouslyKilledDragon(), "previouslyKilled must persist after reload");
                assertTrue(fight.saveData().dragonKilled(), "dragonKilled must persist after reload");
                assertTrue(axis.getDragons().isEmpty(), "No new dragon may spawn on post-kill reload");
                ServerBossEvent bossEvent = getField(fight, "dragonEvent");
                assertFalse(bossEvent.isVisible(), "Boss bar must stay hidden on post-kill reload");
                assertEquals(19, ((List<?>) getField(fight, "gateways")).size(),
                        "Remaining gateway count (19) must persist across reload");
                assertTrue(axis.getBlockState(expectedPodiumPos.east()).is(Blocks.END_PORTAL),
                        "Active exit portal must persist across reload");
                assertTrue(axis.getBlockState(expectedGatewayPos).is(Blocks.END_GATEWAY),
                        "Spawned gateway at Y=715 must persist across reload");
            });

            LOG.info("[AxisDragonTest] Boot 3 post-kill reload & N8 verified; starting 4-crystal respawn");
            // ---- 4-crystal respawn cycle with End-local pillar rebuild (S12) ----
            List<SpikeFeature.EndSpike> spikes = onServerGet(server, () -> SpikeFeature.getSpikesForLevel(axis));
            SpikeFeature.EndSpike spike0 = spikes.get(0);

            // Snapshot Overworld blocks under spike 0 (at unshifted spike height ± 10) and Upper Transition blocks
            // below Y=640 to prove pillar clearing/explosions/SpikeFeature NEVER touch anything below 640!
            Map<BlockPos, BlockState> overworldUnderSpike0 = onServerGet(server, () -> {
                // Ensure cubes below Y=640 under spike 0 are loaded so we can inspect them before & after.
                BlockPos unshiftedTop = new BlockPos(spike0.getCenterX(), spike0.getHeight(), spike0.getCenterZ());
                AxisDragon.ensureCubesLoadedAround(axis, unshiftedTop, 1);
                BlockPos belowEnd = new BlockPos(spike0.getCenterX(), AxisBands.END_MIN_Y - 1, spike0.getCenterZ());
                AxisDragon.ensureCubesLoadedAround(axis, belowEnd, 1);

                Map<BlockPos, BlockState> snap = new HashMap<>();
                for (int dy = -3; dy <= 3; dy++) {
                    BlockPos p = unshiftedTop.above(dy);
                    // Put a distinctive marker block at unshifted spike top in Overworld so clearing/explosion would visibly destroy it.
                    axis.setBlockAndUpdate(p, Blocks.GOLD_BLOCK.defaultBlockState());
                    snap.put(p, Blocks.GOLD_BLOCK.defaultBlockState());
                }

                // Damage spike 0 in End band (remove top obsidian) so we verify rebuild restores it!
                BlockPos spike0TopObsidian = new BlockPos(
                        spike0.getCenterX(), spike0.getHeight() - 1 + AxisBands.END_OFFSET, spike0.getCenterZ());
                axis.setBlockAndUpdate(spike0TopObsidian, Blocks.AIR.defaultBlockState());
                return snap;
            });

            // Place 4 EndCrystals around the exit portal podium and trigger tryRespawn().
            List<EndCrystal> respawnCrystals = onServerGet(server, () -> {
                List<EndCrystal> placed = new ArrayList<>();
                BlockPos rimCenter = expectedPodiumPos.above(1);
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    BlockPos p = rimCenter.relative(dir, 2);
                    EndCrystal c = new EndCrystal(axis, p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                    c.setShowBottom(false);
                    axis.addFreshEntity(c);
                    placed.add(c);
                }

                // S3: Placing an End Crystal via EndCrystalItem.useOn in Overworld must NOT trigger End respawn.
                BlockPos owObsidian = new BlockPos(spike0.getCenterX(), 120, spike0.getCenterZ());
                AxisDragon.ensureCubesLoadedAround(axis, owObsidian, 1);
                axis.setBlockAndUpdate(owObsidian, Blocks.OBSIDIAN.defaultBlockState());
                axis.setBlockAndUpdate(owObsidian.above(), Blocks.AIR.defaultBlockState());
                axis.setBlockAndUpdate(owObsidian.above(2), Blocks.AIR.defaultBlockState());
                ServerPlayer boot3Player = axis.getServer().getPlayerList().getPlayer(PLAYER_UUID);
                assertNotNull(boot3Player, "Boot 3 test player must be online");
                boot3Player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.END_CRYSTAL));
                InteractionResult useResult = Items.END_CRYSTAL.useOn(new UseOnContext(
                        boot3Player,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(owObsidian), Direction.UP, owObsidian, false)));
                assertTrue(useResult.consumesAction(),
                        "Overworld EndCrystalItem.useOn must succeed before asserting no End respawn (N2)");
                List<EndCrystal> owCrystals = axis.getEntitiesOfClass(
                        EndCrystal.class, new net.minecraft.world.phys.AABB(owObsidian.above()).inflate(1.0));
                assertEquals(1, owCrystals.size(),
                        "Overworld EndCrystalItem.useOn must spawn an EndCrystal so the respawn hook is exercised (N2)");
                assertNull(getField(fight, "respawnStage"),
                        "Placing an End Crystal in Overworld via EndCrystalItem.useOn must not trigger End respawn (S3)");
                for (EndCrystal owCrystal : owCrystals) {
                    owCrystal.discard();
                }

                fight.tryRespawn();
                assertEquals(DragonRespawnAnimation.START, getField(fight, "respawnStage"),
                        "4 crystals must initiate DragonRespawnAnimation.START");
                return placed;
            });

            // Step through the entire respawn animation (START + 100 + 400 + 100 = ~605 ticks) on the server thread.
            onServer(server, () -> {
                boolean sawCenterBeam = false;
                boolean sawSpikeBeam = false;
                for (int step = 0; step < 700; step++) {
                    DragonRespawnAnimation stage = getField(fight, "respawnStage");
                    if (stage == null) break;
                    fight.tick();
                    BlockPos beam = respawnCrystals.get(0).getBeamTarget();
                    if (beam != null) {
                        assertTrue(beam.getY() >= AxisBands.END_MIN_Y,
                                "Respawn crystal beam target must be in End band (>= 640), got " + beam);
                        if (beam.equals(AxisDragon.DRAGON_BEAM_TARGET)) {
                            sawCenterBeam = true;
                        } else {
                            sawSpikeBeam = true;
                        }
                    }
                }
                assertNull(getField(fight, "respawnStage"), "Respawn animation must finish within 700 ticks");
                assertTrue(sawCenterBeam, "Must have aimed respawn beams at shifted center (0, 768, 0)");
                assertTrue(sawSpikeBeam, "Must have aimed respawn beams at shifted per-spike tops");
            });

            LOG.info("[AxisDragonTest] Boot 3 respawn animation complete; verifying rebuilt pillars and zero obsidian < 640");
            // Verify respawn outcomes: new dragon at Y >= 700, rebuilt pillars, 10 crystals, ZERO obsidian below 640!
            onServer(server, () -> {
                assertEquals(1, axis.getDragons().size(), "Respawn must create a new Ender Dragon");
                EnderDragon respawned = axis.getDragons().get(0);
                assertTrue(respawned.getY() >= 700.0,
                        "Respawned dragon must spawn at Y >= 700, got " + respawned.getY());
                assertEquals(AxisBands.END_ORIGIN, respawned.getFightOrigin(),
                        "Respawned dragon fightOrigin must be END_ORIGIN");

                // Spike 0 must be rebuilt at shifted Y (obsidian + bedrock + crystal).
                BlockPos spike0TopObsidian = new BlockPos(
                        spike0.getCenterX(), spike0.getHeight() - 1 + AxisBands.END_OFFSET, spike0.getCenterZ());
                BlockPos spike0Bedrock = new BlockPos(
                        spike0.getCenterX(), spike0.getHeight() + AxisBands.END_OFFSET, spike0.getCenterZ());
                assertTrue(axis.getBlockState(spike0TopObsidian).is(Blocks.OBSIDIAN),
                        "Spike 0 obsidian must be rebuilt at " + spike0TopObsidian);
                assertTrue(axis.getBlockState(spike0Bedrock).is(Blocks.BEDROCK),
                        "Spike 0 bedrock cap must be rebuilt at " + spike0Bedrock);

                invokePrivate(fight, "updateCrystalCount");
                assertEquals(10, fight.getCrystalsAlive(),
                        "All 10 rebuilt spike crystals must be alive after respawn");

                // Overworld marker blocks under unshifted spike 0 top must be 100% untouched!
                for (Map.Entry<BlockPos, BlockState> entry : overworldUnderSpike0.entrySet()) {
                    assertEquals(entry.getValue(), axis.getBlockState(entry.getKey()),
                            "Respawn pillar clearing/explosion must NEVER touch Overworld block at " + entry.getKey());
                }

                // Zero obsidian placed below Y=640 under ANY of the 10 spikes!
                ServerCubeWorld cubes = (ServerCubeWorld) CubicLevel.of(axis);
                assertNotNull(cubes);
                for (SpikeFeature.EndSpike spike : spikes) {
                    for (int y = AxisBands.END_MIN_Y - 16; y < AxisBands.END_MIN_Y; y++) {
                        Cube cube = cubes.cube(CubeKey.pack(spike.getCenterX() >> 4, y >> 4, spike.getCenterZ() >> 4));
                        if (cube == null) continue;
                        assertFalse(cube.get(spike.getCenterX(), y, spike.getCenterZ()).is(Blocks.OBSIDIAN),
                                "4-crystal respawn must NEVER place obsidian below Y=640 at ("
                                        + spike.getCenterX() + "," + y + "," + spike.getCenterZ() + ")");
                    }
                }
            });
        } finally {
            server.stopAndJoin();
        }
    }

    // -------------------------------------------------------------------------
    // Reflection & server execution helpers
    // -------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static <T> T getField(Object target, String name) {
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return (T) f.get(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to read field " + name, e);
        }
    }

    private static void setField(Object target, String name, Object value) {
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to set field " + name, e);
        }
    }

    private static Object invokePrivate(Object target, String name) {
        try {
            Method m = target.getClass().getDeclaredMethod(name);
            m.setAccessible(true);
            return m.invoke(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to invoke " + name, e);
        }
    }

    private static ServerPlayer loginMockPlayer(AxisTestServer server, UUID uuid, String name) throws Exception {
        return onServerGet(server, () -> loginMockPlayerUnchecked(server, uuid, name));
    }

    private static ServerPlayer loginMockPlayerUnchecked(MinecraftServer server, UUID uuid, String name) {
        CommonListenerCookie cookie = new CommonListenerCookie(
                new GameProfile(uuid, name), 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        ServerPlayer player = server.getPlayerList().getPlayerForLogin(cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        ChannelAttributes.setConnectionType(connection, ConnectionType.NEOFORGE);
        var playChannels = ChannelAttributes.getOrCreateCommonChannels(connection, ConnectionProtocol.PLAY);
        playChannels.add(SpawnReady.TYPE.id());
        playChannels.add(CubePayloads.CubeData.TYPE.id());
        playChannels.add(CubePayloads.CubeUnload.TYPE.id());
        playChannels.add(CubePayloads.BlockChanges.TYPE.id());
        playChannels.add(CubePayloads.ColumnTops.TYPE.id());
        playChannels.add(CubePayloads.FarRequest.TYPE.id());
        playChannels.add(CubePayloads.FarColumnData.TYPE.id());
        playChannels.add(CubePayloads.FarScale.TYPE.id());
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    @FunctionalInterface
    private interface ThrowingSupplier<T> {
        T get() throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void onServer(AxisTestServer server, ThrowingRunnable action) throws Exception {
        onServerGet(server, () -> {
            action.run();
            return null;
        });
    }

    private static <T> T onServerGet(AxisTestServer server, ThrowingSupplier<T> action) throws Exception {
        CompletableFuture<T> fut = new CompletableFuture<>();
        server.execute(() -> {
            try {
                fut.complete(action.get());
            } catch (Throwable t) {
                fut.completeExceptionally(t);
            }
        });
        return fut.get(180, TimeUnit.SECONDS);
    }

    private static void waitUntil(AxisTestServer server, long timeoutMs, BooleanSupplier condition, String message)
            throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (onServerGet(server, condition::getAsBoolean)) return;
            Thread.sleep(50);
        }
        fail("Timed out: " + message);
    }

    // -------------------------------------------------------------------------
    // Minimal headless MinecraftServer booting the Axis Mundi preset
    // -------------------------------------------------------------------------

    private static final class AxisTestServer extends MinecraftServer {
        private final LocalSampleLogger sampleLogger = new LocalSampleLogger(4);
        private final LevelStorageSource.LevelStorageAccess access;
        private volatile boolean ready;

        static AxisTestServer boot(Path saveRoot, long seed) throws Exception {
            LevelStorageSource source = LevelStorageSource.createDefault(saveRoot);
            LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess("axis-dragon-test");
            PackRepository packs = ServerPacksSource.createPackRepository(access);
            packs.reload();

            Dynamic<?> existingData = access.hasWorldData() ? access.getDataTag() : null;
            WorldDataConfiguration dataConfig = existingData != null
                    ? LevelStorageSource.readDataConfig(existingData)
                    : new WorldDataConfiguration(
                            new DataPackConfig(new ArrayList<>(packs.getAvailableIds()), List.of()),
                            FeatureFlags.REGISTRY.allFlags());

            WorldLoader.PackConfig packConfig = new WorldLoader.PackConfig(packs, dataConfig, false, true);
            WorldLoader.InitConfig initConfig =
                    new WorldLoader.InitConfig(packConfig, Commands.CommandSelection.DEDICATED, 4);

            WorldStem stem = Util.<WorldStem>blockUntilDone(executor -> WorldLoader.load(
                    initConfig,
                    context -> {
                        Registry<LevelStem> stemRegistry =
                                context.datapackDimensions().registryOrThrow(Registries.LEVEL_STEM);
                        if (existingData != null) {
                            LevelDataAndDimensions loaded = LevelStorageSource.getLevelDataAndDimensions(
                                    existingData, context.dataConfiguration(), stemRegistry, context.datapackWorldgen());
                            return new WorldLoader.DataLoadOutput<>(
                                    loaded.worldData(), loaded.dimensions().dimensionsRegistryAccess());
                        }
                        GameRules rules = new GameRules();
                        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                        LevelSettings settings = new LevelSettings(
                                "Axis Dragon Test",
                                GameType.SURVIVAL,
                                false,
                                Difficulty.NORMAL,
                                true,
                                rules,
                                context.dataConfiguration());
                        WorldOptions options = new WorldOptions(seed, true, false);
                        WorldDimensions dims = context.datapackWorldgen()
                                .registryOrThrow(Registries.WORLD_PRESET)
                                .getHolderOrThrow(AxisWorlds.PRESET)
                                .value()
                                .createWorldDimensions();
                        var ops = RegistryOps.create(NbtOps.INSTANCE, context.datapackWorldgen());
                        dims = WorldDimensions.CODEC.encoder().encodeStart(ops, dims)
                                .flatMap(encoded -> WorldDimensions.CODEC.decoder().parse(ops, encoded))
                                .result()
                                .orElse(dims);
                        WorldDimensions.Complete complete = dims.bake(stemRegistry);
                        Lifecycle lifecycle = complete.lifecycle().add(context.datapackWorldgen().allRegistriesLifecycle());
                        return new WorldLoader.DataLoadOutput<>(
                                new PrimaryLevelData(settings, options, complete.specialWorldProperty(), lifecycle),
                                complete.dimensionsRegistryAccess());
                    },
                    WorldStem::new,
                    Util.backgroundExecutor(),
                    executor
            )).get(120, TimeUnit.SECONDS);

            AtomicReference<Throwable> bootError = new AtomicReference<>();
            AxisTestServer server = MinecraftServer.spin(thread -> {
                thread.setUncaughtExceptionHandler((t, e) -> bootError.set(e));
                return new AxisTestServer(thread, access, packs, stem);
            });
            long deadline = System.currentTimeMillis() + 120_000;
            while (!server.ready && server.isRunning() && bootError.get() == null) {
                if (System.currentTimeMillis() > deadline) {
                    server.stopAndJoin();
                    fail("Timed out waiting for AxisTestServer to finish initServer");
                }
                Thread.sleep(25);
            }
            if (bootError.get() != null) {
                throw new AssertionError("AxisTestServer failed during boot", bootError.get());
            }
            assertTrue(server.ready, "AxisTestServer did not reach ready state");
            return server;
        }

        private AxisTestServer(
                Thread thread,
                LevelStorageSource.LevelStorageAccess access,
                PackRepository packs,
                WorldStem stem) {
            super(thread, access, packs, stem, Proxy.NO_PROXY, DataFixers.getDataFixer(),
                    NO_SERVICES, LoggerChunkProgressListener::createFromGameruleRadius);
            this.access = access;
        }

        @Override
        protected boolean initServer() {
            PlayerList pl = new PlayerList(this, this.registries(), this.playerDataStorage, 8) {};
            pl.setViewDistance(2);
            pl.setSimulationDistance(2);
            this.setPlayerList(pl);
            net.neoforged.neoforge.server.ServerLifecycleHooks.handleServerAboutToStart(this);
            this.loadLevel();
            net.neoforged.neoforge.server.ServerLifecycleHooks.handleServerStarting(this);
            this.ready = true;
            return true;
        }

        void stopAndJoin() throws InterruptedException, IOException {
            this.halt(false);
            Thread thread = this.getRunningThread();
            if (thread != null) {
                thread.join(60_000);
                if (thread.isAlive()) {
                    StringBuilder sb = new StringBuilder("Server thread still alive after 60s stop:\n");
                    for (StackTraceElement el : thread.getStackTrace()) {
                        sb.append("  at ").append(el).append('\n');
                    }
                    fail(sb.toString());
                }
            }
            this.access.close();
        }

        @Override public int getOperatorUserPermissionLevel() { return 4; }
        @Override public int getFunctionCompilationLevel() { return 4; }
        @Override public boolean shouldRconBroadcast() { return false; }
        @Override public boolean isDedicatedServer() { return true; }
        @Override public int getRateLimitPacketsPerSecond() { return 0; }
        @Override public boolean isEpollEnabled() { return false; }
        @Override public boolean isCommandBlockEnabled() { return true; }
        @Override public boolean isPublished() { return false; }
        @Override public boolean shouldInformAdmins() { return false; }
        @Override public boolean isSingleplayerOwner(GameProfile profile) { return false; }
        @Override public SampleLogger getTickTimeLogger() { return sampleLogger; }
        @Override public boolean isTickTimeLoggingEnabled() { return false; }
        @Override public SystemReport fillServerSystemReport(SystemReport report) { return report; }
    }
}
