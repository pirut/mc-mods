package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.yggdrasil.ServicesKeySet;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.axismundi.mixin.EndGatewayAccess;
import io.github.pirut.axismundi.portal.AxisBandTracker;
import io.github.pirut.axismundi.portal.AxisEndPortals;
import io.github.pirut.axismundi.portal.AxisGateways;
import io.github.pirut.axismundi.portal.AxisSourceGuard;
import io.github.pirut.axismundi.portal.AxisTrips;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.gen.CubeExtras;
import io.github.pirut.chunks3.net.CubePayloads;
import io.github.pirut.chunks3.portal.CubicPortals;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import net.minecraft.BlockUtil;
import net.minecraft.SystemReport;
import net.minecraft.Util;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.debugchart.LocalSampleLogger;
import net.minecraft.util.debugchart.SampleLogger;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless Axis Mundi preset-boot tests for PR 4 (portals and End entry), with fake server players driven through the
 * real block code ({@code entityInside}) and vanilla's portal processing ({@code Entity.handlePortal}):
 * <ul>
 *   <li>S9 + N9: an Overworld portal at (0, 70, 0) lands near the paired column in the Nether band and returns to the same
 *       frame; two frames stacked at the same X and Z keep separate links; an off-centre entry preserves its offset along the frame;
 *       portals can't be lit in the transition bands and lead nowhere there.</li>
 *   <li>S10 + N7: End portal entry lands feet at 689 on obsidian at 688 (vanilla's calculation, raised 640); the exit
 *       fountain runs the real credits and respawns through AxisRespawn; a natural return gateway targets 690; a
 *       gateway without an exit searches End cubes only, inside [640, 895], seeding any fallback island unshifted.</li>
 *   <li>Readiness: a cold destination answers null at once with its cubes still unloaded (no server-thread load), and
 *       the trip finishes the teleport itself once its leases are ready; no step ever ran with a cube missing.</li>
 * </ul>
 */
class AxisPortalsIntegrationTest {
    private static final long WORLD_SEED = 424242L;
    private static final Services NO_SERVICES = new Services(null, ServicesKeySet.EMPTY, null, null);
    private static final UUID PLAYER_UUID = UUID.fromString("44444444-2222-3333-4444-555555555555");
    private static final Method HANDLE_PORTAL;

    static {
        try {
            HANDLE_PORTAL = Entity.class.getDeclaredMethod("handlePortal");
            HANDLE_PORTAL.setAccessible(true);
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static void verifyUninstalledPalette(AxisGenerator gen) throws Exception {
        var blocks = net.minecraft.nbt.TagParser.parseTag("""
                {palette:[
                  {Name:'immersive_portals:nether_portal_block',Properties:{axis:'x'}},
                  {Name:'immersive_portals:nether_portal_block',Properties:{axis:'z'}},
                  {Name:'minecraft:air'},
                  {Name:'minecraft:cobblestone'},
                  {Name:'immersive_portals:nether_portal_block',Properties:{axis:'y'}}
                ],data:[L;4321L]}
                """);
        var original = blocks.copy();
        var migrated = gen.savedBlockStates(blocks);
        var palette = migrated.getList("palette", net.minecraft.nbt.Tag.TAG_COMPOUND);
        assertEquals("minecraft:nether_portal", palette.getCompound(0).getString("Name"));
        assertEquals("z", palette.getCompound(0).getCompound("Properties").getString("axis"));
        assertEquals("x", palette.getCompound(1).getCompound("Properties").getString("axis"));
        for (int i = 2; i < 5; i++)
            assertEquals(blocks.getList("palette", net.minecraft.nbt.Tag.TAG_COMPOUND).get(i), palette.get(i));
        assertArrayEquals(blocks.getLongArray("data"), migrated.getLongArray("data"));
        assertEquals(original, blocks);
        assertSame(migrated, gen.savedBlockStates(migrated));
    }

    @Test
    void portalsEndEntryCreditsAndGateways(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, WORLD_SEED);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = assertInstanceOf(ServerCubeWorld.class, CubicLevel.of(axis));
            AxisGenerator gen = AxisWorlds.generator(server);
            verifyUninstalledPalette(gen);
            assertNotNull(gen);

            ServerPlayer first = loginMockPlayer(server, PLAYER_UUID, "PortalTester");
            waitUntil(server, () -> first.getTags().contains(AxisWorlds.ARRIVED_TAG), 180_000, "first arrival");
            AtomicReference<ServerPlayer> player = new AtomicReference<>(first);
            long unreadyBefore = AxisTrips.unreadyRuns();
            long refusedBefore = AxisSourceGuard.refused();

            // ---- S9 + N9: lighting only in the portal bands ----
            assertSourcesUntouched(server, "before S9 + N9: lighting only in the portal bands");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S9 + N9: lighting only in the portal bands (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos upper = new BlockPos(0, 400, 0);
            BlockPos lower = new BlockPos(0, -200, 0);
            BlockPos end = new BlockPos(0, 760, 0);
            for (BlockPos unlit : new BlockPos[]{upper, lower, end}) {
                ready(axis, unlit, 1);
                boolean lit = onServerGet(server, () -> {
                    buildFrame(axis, unlit, Direction.Axis.X, 2, 3);
                    return PortalShape.findEmptyPortalShape(axis, unlit, Direction.Axis.X).isPresent();
                });
                assertFalse(lit, "A Nether portal must not light in band " + AxisBands.ofY(unlit.getY()));
            }
            // A portal block forced into a transition band leads nowhere.
            DimensionTransition nowhere = onServerGet(server, () -> {
                axis.setBlock(upper, Blocks.NETHER_PORTAL.defaultBlockState(), 18);
                return ((Portal) Blocks.NETHER_PORTAL).getPortalDestination(axis, player.get(), upper);
            });
            assertNull(nowhere, "A Nether portal in a transition band must lead nowhere");
            // S1 (core review): driven through vanilla's own portal processing, a transition-band portal still goes nowhere.
            onServer(server, () -> axis.setBlock(lower, Blocks.NETHER_PORTAL.defaultBlockState(), 18));
            for (BlockPos stray : new BlockPos[]{upper, lower}) {
                onServer(server, () -> {
                    player.get().setPortalCooldown(0);
                    player.get().portalProcess = null;
                    placeAt(player.get(), axis, Vec3.atBottomCenterOf(stray));
                });
                Vec3 still = Vec3.atBottomCenterOf(stray);
                assertFalse(driveEntity(server, axis, player.get(), stray, e -> e.position().distanceToSqr(still) > 1.0, 100),
                        "A player must stay put in a transition-band portal at " + stray);
                assertEquals(AxisWorlds.WORLD, player.get().level().dimension());
                Pig pig = spawnPig(server, axis, still);
                assertFalse(driveEntity(server, axis, pig, stray, e -> e.isRemoved() || e.level() != axis || e.position().distanceToSqr(still) > 1.0, 20),
                        "A mob must stay put in a transition-band portal at " + stray);
                onServer(server, pig::discard);
            }
            assertFalse(onServerGet(server, () -> AxisTrips.pending(player.get())));

            // Sol round 1 S10: a frame lit just under a seam that reaches across it is no portal, lit or entered.
            BlockPos seam = new BlockPos(60, 317, 60); // portal blocks 317..320, obsidian 316..321: across the 319/320 seam
            ready(axis, seam, 1);
            boolean seamLit = onServerGet(server, () -> {
                buildFrame(axis, seam, Direction.Axis.X, 2, 4);
                return PortalShape.findEmptyPortalShape(axis, seam, Direction.Axis.X).isPresent();
            });
            assertFalse(seamLit, "A frame reaching across the Overworld/transition seam must not light");
            BlockPos below = new BlockPos(60, 300, 60);
            ready(axis, below, 1);
            assertTrue(onServerGet(server, () -> {
                buildFrame(axis, below, Direction.Axis.X, 2, 4);
                return PortalShape.findEmptyPortalShape(axis, below, Direction.Axis.X).isPresent();
            }), "The same frame wholly in the Overworld band lights");
            DimensionTransition seamTrip = onServerGet(server, () -> {
                for (int i = 0; i < 2; i++) for (int k = 0; k < 4; k++) {
                    axis.setBlock(seam.east(i).above(k), Blocks.NETHER_PORTAL.defaultBlockState(), 18);
                }
                placeAt(player.get(), axis, new Vec3(61.0, 320.0, 60.5));
                return ((Portal) Blocks.NETHER_PORTAL).getPortalDestination(axis, player.get(), seam.above(3));
            });
            assertNull(seamTrip, "A forced frame across the seam leads nowhere, even from its upper blocks");
            assertFalse(onServerGet(server, () -> AxisTrips.pending(player.get())));

            // ---- S9 + N9: Overworld portal at (0, 70, 0) -> local site in Nether band ----
            assertSourcesUntouched(server, "before S9 + N9: Overworld portal at (0, 70, 0) -> local site in Nether band");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S9 + N9: Overworld portal at (0, 70, 0) -> local site in Nether band (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos a = new BlockPos(0, 70, 0);
            litFrame(server, axis, a, Direction.Axis.X, 2, 3);
            assertTrue(onServerGet(server, () -> CubicPortals.index(axis).contains(a)), "Lit frame must be in the PortalIndex");
            long netherCube = CubeKey.pack(0, -21, 0);
            assertNull(onServerGet(server, () -> cubes.cube(netherCube)), "Nether column must start cold");

            Vec3 centred = new Vec3(1.0, 70.0, 0.5);
            assertFalse(advancement(server, player.get(), "nether/root"), "Not yet in the Nether");
            long firedBefore = AxisBandTracker.fired();
            Vec3 landedA = travel(server, axis, player, a, centred, AxisBands.Band.NETHER);
            tickServer(server, 2);
            // Sol round 1 S8: the shaft into the Nether band counts as entering the Nether.
            assertTrue(advancement(server, player.get(), "nether/root"), "\"We Need to Go Deeper\" must fire on a Nether-band arrival");
            assertEquals(firedBefore + 1, AxisBandTracker.fired());
            assertNotNull(onServerGet(server, () -> AxisBandTracker.enteredNether(player.get())), "Nether entry must be tracked");
            BlockPos netherA = onServerGet(server, () -> CubicPortals.index(axis).linked(a));
            assertNotNull(netherA, "Overworld frame must be linked by its anchor");
            assertEquals(AxisBands.Band.NETHER, AxisBands.ofY(netherA.getY()));
            assertTrue(Math.abs(a.getX() - netherA.getX()) <= 16);
            assertEquals(netherA.getX() + 1, landedA.x, 1e-6);
            assertTrue(Math.abs(a.getZ() - netherA.getZ()) <= 16);
            assertEquals(netherA.getZ() + 0.5, landedA.z, 1e-6);
            assertEquals(a, onServerGet(server, () -> CubicPortals.index(axis).linked(netherA)), "Link must be reciprocal");
            assertClear(server, axis, player.get(), "Nether arrival");

            // Back up: the same frame.
            Vec3 back = travel(server, axis, player, netherA, player.get().position(), AxisBands.Band.OVERWORLD);
            assertEquals(centred.x, back.x, 1e-9);
            assertEquals(centred.z, back.z, 1e-9);
            assertTrue(back.y >= a.getY() && back.y < a.getY() + 3, "Return must land in the original frame, got " + back);
            assertClear(server, axis, player.get(), "Overworld return");

            // ---- S9 + N9: a second frame stacked at the same X, Z keeps its own link ----
            assertSourcesUntouched(server, "before S9 + N9: a second frame stacked at the same X, Z keeps its own link");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S9 + N9: a second frame stacked at the same X, Z keeps its own link (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos b = new BlockPos(0, 90, 0);
            litFrame(server, axis, b, Direction.Axis.X, 2, 3);
            Vec3 landedB = travel(server, axis, player, b, new Vec3(1.0, 90.0, 0.5), AxisBands.Band.NETHER);
            BlockPos netherB = onServerGet(server, () -> CubicPortals.index(axis).linked(b));
            assertNotNull(netherB);
            assertNotEquals(netherA, netherB, "A stacked frame must not take the first frame's exit");
            assertEquals(netherA, onServerGet(server, () -> CubicPortals.index(axis).linked(a)), "First link must survive");
            assertEquals(netherB.getX() + 1, landedB.x, 1e-6);
            assertEquals(netherB.getZ() + 0.5, landedB.z, 1e-6);
            Vec3 backB = travel(server, axis, player, netherB, player.get().position(), AxisBands.Band.OVERWORLD);
            assertTrue(backB.y >= b.getY() && backB.y < b.getY() + 3, "Stacked frame must return to itself, got " + backB);
            Vec3 againA = travel(server, axis, player, a, centred, AxisBands.Band.NETHER);
            assertTrue(Math.abs(againA.y - netherA.getY()) < 3, "First frame must still lead to its own exit, got " + againA);

            // Sol round 1 S3: touching frame A, then entering stacked frame B 20 blocks up, goes through B's own link.
            onServer(server, () -> {
                placeAt(player.get(), axis, centred);
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                axis.getBlockState(a).entityInside(axis, a, player.get());
            });
            assertTrue(onServerGet(server, () -> AxisTrips.pending(player.get())), "Touching frame A readies its trip");
            Vec3 viaB = travel(server, axis, player, b, new Vec3(1.0, 90.0, 0.5), AxisBands.Band.NETHER);
            assertTrue(Math.abs(viaB.y - netherB.getY()) < 3, "Frame B must lead to its own exit after touching A, got " + viaB
                    + " (A's exit " + netherA + ", B's " + netherB + ")");

            // Sol round 1 S2: a wall beside a linked exit is clear when vanilla centers the arrival.
            onServer(server, () -> {
                for (int i = 0; i < 2; i++) for (int k = 0; k < 3; k++) {
                    axis.setBlock(netherA.east(i).above(k).south(), Blocks.NETHERRACK.defaultBlockState(), 3);
                }
            });
            Vec3 tight = new Vec3(1.0, 70.0, 0.8);
            Vec3 clearLanding = travel(server, axis, player, a, tight, AxisBands.Band.NETHER);
            assertClear(server, axis, player.get(), "walled-exit arrival");
            BlockPos relinked = onServerGet(server, () -> CubicPortals.index(axis).linked(a));
            assertEquals(relinked.getZ() + 0.5, clearLanding.z, 1e-6, "Living entities center in the exit plane");
            assertNotEquals(netherB, relinked, "B's exit must not be taken");

            // ---- S9 + N9: an off-centre entry preserves its offset along the frame (Z-axis frame, cold column) ----
            assertSourcesUntouched(server, "before S9 + N9: an off-centre entry preserves its offset along the frame (Z-axis frame, cold column)");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S9 + N9: an off-centre entry preserves its offset along the frame (Z-axis frame, cold column) (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            // Placed well outside the PORTAL_REACH=2 chunk-ticket radius held around a's Nether exit at (0, -336, 0).
            BlockPos c = new BlockPos(-240, 70, -240);
            litFrame(server, axis, c, Direction.Axis.Z, 2, 3);
            Vec3 offCentre = new Vec3(-239.27, 70.4, -238.69);
            onServer(server, () -> placeAt(player.get(), axis, offCentre));
            long coldKey = CubeKey.pack(-240 >> 4, -21, -240 >> 4);
            // Vanilla asks with nothing ready: null at once, and the cube still isn't loaded (nothing waited for it).
            boolean[] cold = onServerGet(server, () -> {
                boolean before = cubes.cube(coldKey) == null;
                DimensionTransition t = ((Portal) Blocks.NETHER_PORTAL).getPortalDestination(axis, player.get(), c);
                return new boolean[]{before, t == null, cubes.cube(coldKey) == null, AxisTrips.pending(player.get())};
            });
            assertTrue(cold[0], "Off-centre target column must start cold");
            assertTrue(cold[1], "A cold destination must answer null instead of loading");
            assertTrue(cold[2], "Asking must not load the cube on the server thread");
            assertTrue(cold[3], "A trip must be pending");
            long deferredBefore = AxisTrips.deferredTeleports();
            Vec3 landedC = drive(server, axis, player, c, p -> AxisBands.ofY(p.getBlockY()) == AxisBands.Band.NETHER, "off-centre trip");
            BlockPos exitC = onServerGet(server, () -> CubicPortals.index(axis).linked(c));
            assertEquals(exitC.getX() + 0.5, landedC.x, 1e-6);
            assertEquals(exitC.getZ() + offCentre.z - c.getZ(), landedC.z, 1e-6);
            assertTrue(AxisTrips.deferredTeleports() > deferredBefore, "The cold trip must finish itself once ready");
            assertClear(server, axis, player.get(), "off-centre arrival");

            // ---- Sol round 1 S1: frames above Y=127 stacked over a solid Nether column keep separate exits ----
            BlockPos high1 = new BlockPos(80, 200, 80), high2 = new BlockPos(80, 230, 80);
            AxisReadiness.pinBox(axis, new Object(), 4, 5, AxisBands.NETHER_MIN_CUBE_Y - 1, AxisBands.NETHER_MAX_CUBE_Y + 1, 4, 5)
                    .get(300, TimeUnit.SECONDS);
            onServer(server, () -> {
                for (int x = 76; x <= 85; x++) for (int z = 76; z <= 84; z++) for (int y = AxisBands.NETHER_MIN_Y + 1; y < AxisBands.NETHER_MAX_Y; y++) {
                    axis.setBlock(new BlockPos(x, y, z), Blocks.NETHERRACK.defaultBlockState(), 18);
                }
            });
            litFrame(server, axis, high1, Direction.Axis.X, 2, 3);
            litFrame(server, axis, high2, Direction.Axis.X, 2, 3);
            travel(server, axis, player, high1, new Vec3(81.0, 200.0, 80.5), AxisBands.Band.NETHER);
            BlockPos exit1 = onServerGet(server, () -> CubicPortals.index(axis).linked(high1));
            travel(server, axis, player, high2, new Vec3(81.0, 230.0, 80.5), AxisBands.Band.NETHER);
            BlockPos exit2 = onServerGet(server, () -> CubicPortals.index(axis).linked(high2));
            assertNotNull(exit1, "The first high frame must keep its link");
            assertNotNull(exit2);
            assertNotEquals(exit1, exit2, "The second build must not overwrite the first exit");
            assertTrue(onServerGet(server, () -> axis.getBlockState(exit1).is(Blocks.NETHER_PORTAL)), "The first exit must still stand");
            Vec3 home1 = travel(server, axis, player, exit1, new Vec3(exit1.getX()+1.0, exit1.getY(), exit1.getZ()+0.5), AxisBands.Band.OVERWORLD);
            assertTrue(Math.abs(home1.y - 200) < 3, "The first exit leads back to the first frame, got " + home1);
            Vec3 home2 = travel(server, axis, player, exit2, new Vec3(exit2.getX()+1.0, exit2.getY(), exit2.getZ()+0.5), AxisBands.Band.OVERWORLD);
            assertTrue(Math.abs(home2.y - 230) < 3, "The second exit leads back to the second frame, got " + home2);

            // Sol round 2 N1: widening a linked frame scales the along-frame offset.
            onServer(server, () -> {
                buildFrame(axis, exit1, Direction.Axis.X, 4, 3);
                for (int i = 0; i < 4; i++) for (int k = 0; k < 3; k++) {
                    axis.setBlock(exit1.east(i).above(k), Blocks.NETHER_PORTAL.defaultBlockState(), 18);
                }
                for (int i = -1; i <= 4; i++) for (int k = 0; k < 3; k++) for (int side = -1; side <= 1; side += 2) {
                    axis.setBlock(exit1.east(i).above(k).south(side), Blocks.AIR.defaultBlockState(), 3);
                }
            });
            assertEquals(exit1, onServerGet(server, () -> CubicPortals.index(axis).linked(high1)), "The widened frame keeps its anchor and link");
            Vec3 widened = travel(server, axis, player, high1, new Vec3(81.3, 200.0, 80.5), AxisBands.Band.NETHER);
            assertTrue(widened.x > exit1.getX()+1.3 && widened.x < exit1.getX()+4, "Vanilla scales the entry offset to the wider exit");
            assertEquals(exit1.getZ()+0.5, widened.z, 1e-6);

            // Sol round 2 N2: a boat where a built exit would land: the build moves on, linked only once clear.
            BlockPos boatFrame = new BlockPos(160, 250, 160);
            AxisReadiness.pinBox(axis, new Object(), 9, 10, AxisBands.NETHER_MIN_CUBE_Y - 1, AxisBands.NETHER_MAX_CUBE_Y + 1, 9, 10)
                    .get(300, TimeUnit.SECONDS);
            Vec3 boatEntry = new Vec3(161.0, 250.0, 160.8);
            Vec3 predicted = new Vec3(161.0, AxisBands.NETHER_MAX_Y - 9, 160.8); // the clamped platform height, -282
            onServer(server, () -> {
                for (int x = 156; x <= 165; x++) for (int z = 156; z <= 164; z++) for (int y = AxisBands.NETHER_MIN_Y + 1; y < AxisBands.NETHER_MAX_Y; y++) {
                    axis.setBlock(new BlockPos(x, y, z), Blocks.NETHERRACK.defaultBlockState(), 18);
                }
                // A live boat: its carrier chunk loaded, so its entity section is accessible (as near a player).
                axis.setChunkForced(160 >> 4, 160 >> 4, true);
                net.minecraft.world.entity.vehicle.Boat boat = EntityType.BOAT.create(axis);
                assertNotNull(boat);
                boat.moveTo(predicted.x, predicted.y, predicted.z, 0.0F, 0.0F);
                assertTrue(axis.addFreshEntity(boat));
            });
            litFrame(server, axis, boatFrame, Direction.Axis.X, 2, 3);
            waitUntil(server, () -> !axis.getEntities(EntityType.BOAT, new net.minecraft.world.phys.AABB(BlockPos.containing(predicted)).inflate(2.0), e -> true).isEmpty(),
                    60_000, "the boat to be live at the predicted landing");
            Vec3 pastBoat = travel(server, axis, player, boatFrame, boatEntry, AxisBands.Band.NETHER);
            assertClear(server, axis, player.get(), "arrival beside a boat");
            assertTrue(pastBoat.distanceToSqr(predicted) > 0.25, "Exit must clear the occupied site");
            onServer(server, () -> axis.setChunkForced(160 >> 4, 160 >> 4, false));

            // ---- Sol round 1 S4: stepping out of a cold Nether portal cancels the trip ----
            BlockPos d = new BlockPos(120, 70, -40);
            litFrame(server, axis, d, Direction.Axis.X, 2, 3);
            long dCube = CubeKey.pack(120 >> 4, -21, -40 >> 4);
            boolean dPending = onServerGet(server, () -> {
                placeAt(player.get(), axis, new Vec3(121.0, 70.0, -39.5));
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                boolean dCold = cubes.cube(dCube) == null;
                return dCold && ((Portal) Blocks.NETHER_PORTAL).getPortalDestination(axis, player.get(), d) == null && AxisTrips.pending(player.get());
            });
            assertTrue(dPending, "A cold Nether trip must be pending");
            Vec3 stepped = new Vec3(121.0, 70.0, -38.2); // one block out of the frame, well inside the old 3-block radius
            onServer(server, () -> placeAt(player.get(), axis, stepped));
            tickServer(server, 3);
            assertFalse(onServerGet(server, () -> AxisTrips.pending(player.get())), "Stepping out of the frame must drop the trip");
            tickServer(server, 100);
            assertTrue(player.get().position().distanceToSqr(stepped) < 1.0e-6, "No deferred teleport after stepping out, now at " + player.get().position());

            // ---- Sol round 1 S9: a vanilla portal in any other level of an Axis save never reaches a hidden source ----
            Pig strayPig = spawnPig(server, axis, new Vec3(0.5, 72.0, 0.5));
            ServerLevel otherLevel = AxisWorlds.sourceOverworld(server);
            assertNull(onServerGet(server, () -> ((Portal) Blocks.NETHER_PORTAL).getPortalDestination(otherLevel, strayPig, new BlockPos(0, 70, 0))),
                    "A Nether portal outside axismundi:world must not resolve its hidden Nether exit");
            assertNull(onServerGet(server, () -> ((Portal) Blocks.END_PORTAL).getPortalDestination(otherLevel, strayPig, new BlockPos(0, 70, 0))),
                    "An End portal outside axismundi:world must not build the hidden End platform");
            // Sol round 2 N10: an unpaired gateway lookup in the hidden End never runs vanilla's exit search there.
            ServerLevel hiddenEnd = AxisWorlds.sourceEnd(server);
            assertNull(onServerGet(server, () -> ((Portal) Blocks.END_GATEWAY).getPortalDestination(hiddenEnd, strayPig, new BlockPos(0, 75, -96))),
                    "A gateway outside axismundi:world must lead nowhere");
            onServer(server, strayPig::discard);
            assertSourcesUntouched(server, "after portals outside axismundi:world");

            // ---- S1 (core review): mobs take the same shafts, never a source level ----
            Pig shaftPig = spawnPig(server, axis, new Vec3(1.0, 70.0, 0.5));
            assertTrue(driveEntity(server, axis, shaftPig, a, e -> AxisBands.ofY(e.getBlockY()) == AxisBands.Band.NETHER, 2400),
                    "A pig in the Overworld frame must take the shaft down");
            assertSame(axis, shaftPig.level(), "The pig must stay in axismundi:world");
            assertFalse(shaftPig.isRemoved());
            assertEquals(relinked.getX()+1.0, shaftPig.getX(), 1e-6);
            assertEquals(relinked.getZ()+0.5, shaftPig.getZ(), 1e-6);
            onServer(server, shaftPig::discard);

            // A nearby Z-facing frame is found via the band index and rotates an X-facing arrival.
            BlockPos offsetSource = new BlockPos(400, 70, 400);
            BlockPos offsetExit = new BlockPos(407, -330, 403);
            litFrame(server, axis, offsetSource, Direction.Axis.X, 2, 3);
            litFrame(server, axis, offsetExit, Direction.Axis.Z, 2, 3);
            Vec3 offsetArrival = travel(server, axis, player, offsetSource,
                    new Vec3(401, 70, 400.5), AxisBands.Band.NETHER);
            assertEquals(offsetExit, onServerGet(server, () -> CubicPortals.index(axis).linked(offsetSource)));
            assertEquals(407.5, offsetArrival.x, 1e-6);
            assertEquals(404, offsetArrival.z, 1e-6);
            assertClear(server, axis, player.get(), "rotated linked exit");
            Vec3 offsetReturn = travel(server, axis, player, offsetExit, offsetArrival, AxisBands.Band.OVERWORLD);
            assertEquals(401, offsetReturn.x, 1e-6);
            assertEquals(400.5, offsetReturn.z, 1e-6);

            // ---- S10 + N7: End portal entry ----
            assertSourcesUntouched(server, "before S10 + N7: End portal entry");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S10 + N7: End portal entry (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos endPortal = new BlockPos(8, 60, 8);
            ready(axis, endPortal, 1);
            onServer(server, () -> {
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    axis.setBlock(endPortal.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), 3);
                    for (int dy = 0; dy <= 3; dy++) axis.setBlock(endPortal.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                }
                axis.setBlock(endPortal, Blocks.END_PORTAL.defaultBlockState(), 3);
                axis.setBlock(endPortal.east(), Blocks.END_PORTAL.defaultBlockState(), 3);
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                placeAt(player.get(), axis, new Vec3(9.0, 60.5, 8.5)); // over both tiles
            });
            BlockPos tileB = endPortal.east();
            long platformCube = CubeKey.pack(100 >> 4, 688 >> 4, 0);
            boolean[] coldEnd = onServerGet(server, () -> {
                boolean before = cubes.cube(platformCube) == null;
                // Sol round 2 N4: touch A, then B, then vanilla asks through B.
                axis.getBlockState(endPortal).entityInside(axis, endPortal, player.get());
                axis.getBlockState(tileB).entityInside(axis, tileB, player.get());
                DimensionTransition t = ((Portal) Blocks.END_PORTAL).getPortalDestination(axis, player.get(), tileB);
                return new boolean[]{before, t == null, cubes.cube(platformCube) == null};
            });
            assertTrue(coldEnd[0], "The End platform must start cold");
            assertTrue(coldEnd[1], "A cold End entry must answer null instead of loading");
            assertTrue(coldEnd[2], "Asking must not load the platform cube on the server thread");
            onServer(server, () -> axis.setBlock(endPortal, Blocks.AIR.defaultBlockState(), 3));
            tickServer(server, 3);
            assertTrue(onServerGet(server, () -> AxisTrips.pending(player.get())) || player.get().getY() >= AxisBands.END_MIN_Y,
                    "Breaking tile A must not cancel a trip requested through tile B");
            Vec3 arrived = drive(server, axis, player, tileB, p -> p.getY() >= AxisBands.END_MIN_Y, "End entry");
            onServer(server, () -> axis.setBlock(endPortal, Blocks.END_PORTAL.defaultBlockState(), 3));
            assertEquals(100.5, arrived.x, 1e-9);
            assertEquals(AxisBands.END_ENTRY_FEET_Y, arrived.y, 1e-9, "Feet must land at 689");
            assertEquals(0.5, arrived.z, 1e-9);
            assertEquals(Direction.WEST.toYRot(), player.get().getYRot(), 1e-4, "End entry faces west");
            tickServer(server, 2);
            assertTrue(advancement(server, player.get(), "end/root"), "Sol round 1 S8: \"The End?\" must fire on an End-band arrival");
            assertEquals(AxisBands.END_SPAWN_POINT, BlockPos.containing(arrived));
            onServer(server, () -> {
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                    assertEquals(Blocks.OBSIDIAN, axis.getBlockState(new BlockPos(100 + dx, AxisBands.END_ENTRY_FLOOR_Y, dz)).getBlock(),
                            "Platform obsidian must be at 688");
                    for (int dy = 0; dy < 3; dy++) {
                        assertTrue(axis.getBlockState(new BlockPos(100 + dx, AxisBands.END_ENTRY_FEET_Y + dy, dz)).isAir(),
                                "Platform must clear 689..691");
                    }
                }
            });

            // S1 (core review): a mob through the stronghold portal lands on the Axis platform (vanilla's 690 for non-players).
            Pig endPig = spawnPig(server, axis, new Vec3(8.5, 60.5, 8.5));
            AtomicReference<Vec3> pigLanding = new AtomicReference<>();
            assertTrue(driveEntity(server, axis, endPig, endPortal, e -> {
                if (e.getY() < AxisBands.END_MIN_Y) return false;
                pigLanding.compareAndSet(null, e.position());
                return true;
            }, 2400), "A pig must reach the End layer");
            assertSame(axis, endPig.level());
            assertEquals(new Vec3(100.5, AxisBands.END_RETURN_GATEWAY_Y, 0.5), pigLanding.get(),
                    "Non-players arrive one block higher, at 690, as in vanilla");
            onServer(server, endPig::discard);

            // ---- S10 + N7: exit fountain, real credits, AxisRespawn ----
            assertSourcesUntouched(server, "before S10 + N7: exit fountain, real credits, AxisRespawn");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S10 + N7: exit fountain, real credits, AxisRespawn (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos fountain = new BlockPos(110, 700, 10);
            ready(axis, fountain, 1);
            ServerPlayer beforeCredits = player.get();
            onServer(server, () -> {
                axis.setBlock(fountain.below(), Blocks.BEDROCK.defaultBlockState(), 3);
                axis.setBlock(fountain, Blocks.END_PORTAL.defaultBlockState(), 3);
                beforeCredits.setPortalCooldown(0);
                beforeCredits.portalProcess = null;
                placeAt(beforeCredits, axis, new Vec3(110.5, 700.5, 10.5));
                assertFalse(beforeCredits.seenCredits);
                axis.getBlockState(fountain).entityInside(axis, fountain, beforeCredits);
            });
            assertTrue(beforeCredits.seenCredits, "Exit fountain must run the real showEndCredits()");
            assertTrue(beforeCredits.wonGame);
            assertTrue(beforeCredits.isRemoved(), "Credits take the player out of the world");
            long firedBeforeCredits = AxisBandTracker.fired();
            onServer(server, () -> beforeCredits.connection.handleClientCommand(
                    new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN)));
            waitUntil(server, () -> {
                ServerPlayer now = server.getPlayerList().getPlayer(PLAYER_UUID);
                return now != null && now != beforeCredits && AxisWorlds.isAxisWorld(now.level());
            }, 120_000, "respawn after the credits");
            ServerPlayer respawned = server.getPlayerList().getPlayer(PLAYER_UUID);
            player.set(respawned);
            assertEquals(AxisBands.Band.OVERWORLD, AxisBands.ofY(respawned.getBlockY()), "Credits respawn must land in the Overworld band");
            assertTrue(respawned.seenCredits);
            assertFalse(respawned.wonGame);
            // Where AxisRespawn put the player: a verified spot, or core's holding spot while arriveWhenReady finds one.
            Vec3 expectedSpawn = respawned.position();
            assertTrue(onServerGet(server, () -> AxisRespawn.resolveSafeOverworldSpawn(axis,
                    axis.getSharedSpawnPos().getX(), axis.getSharedSpawnPos().getZ())) != null || AxisRespawn.hasActiveHandoff(respawned)
                    || respawned.getTags().contains(AxisWorlds.ARRIVED_TAG), "The credits respawn must go through AxisRespawn");
            tickServer(server, 3);
            assertEquals(firedBeforeCredits, AxisBandTracker.fired(), "Sol round 1 S8: the credits respawn is vanilla's one crossing, not a second");

            // A player who has seen the credits goes straight through.
            onServer(server, () -> placeAt(player.get(), axis, new Vec3(110.5, 700.5, 10.5)));
            Vec3 home = drive(server, axis, player, fountain, p -> AxisBands.ofY(p.getBlockY()) == AxisBands.Band.OVERWORLD, "second End exit");
            assertTrue(AxisBands.ofY(BlockPos.containing(home).getY()) == AxisBands.Band.OVERWORLD
                    && (home.distanceToSqr(expectedSpawn) < 4.0 || onServerGet(server, () -> AxisRespawn.hasActiveHandoff(player.get()))),
                    "Second End exit must use AxisRespawn, got " + home);
            assertFalse(player.get().wonGame, "No second credits");
            // The exit's one crossing (End to Overworld) is counted when the arrival lands the player in the Overworld band,
            // after any wait in the sky hold; let it land before counting the digging crossings below.
            waitUntil(server, () -> !AxisRespawn.hasActiveHandoff(player.get()), 120_000, "second End exit arrival");
            tickServer(server, 3);

            // Sol round 1 S8: digging down and flying up cross bands too; the transitions count as the last full band.
            long firedBeforeDig = AxisBandTracker.fired();
            onServer(server, () -> placeAt(player.get(), axis, new Vec3(0.5, -150.0, 0.5)));
            tickServer(server, 2);
            assertEquals(firedBeforeDig, AxisBandTracker.fired(), "The lower transition is still the Overworld");
            onServer(server, () -> placeAt(player.get(), axis, new Vec3(0.5, -330.0, 0.5)));
            tickServer(server, 2);
            assertEquals(firedBeforeDig + 1, AxisBandTracker.fired(), "Digging into the Nether band is one crossing");
            assertEquals(net.minecraft.world.level.Level.NETHER, onServerGet(server, () -> AxisBandTracker.dimension(player.get())));
            onServer(server, () -> placeAt(player.get(), axis, new Vec3(0.5, 700.0, 0.5)));
            tickServer(server, 2);
            assertEquals(firedBeforeDig + 2, AxisBandTracker.fired(), "Flying up into the End band is one crossing");
            assertNull(onServerGet(server, () -> AxisBandTracker.enteredNether(player.get())), "Leaving the Nether ends its travel");
            onServer(server, () -> placeAt(player.get(), axis, expectedSpawn));
            tickServer(server, 2);

            // ---- S10 + N7: a natural return gateway targets 690 ----
            assertSourcesUntouched(server, "before S10 + N7: a natural return gateway targets 690");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S10 + N7: a natural return gateway targets 690 (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos natural = findReturnGateway(gen);
            assertNotNull(natural, "Expected a natural outer return gateway near chunk (202, 108)");
            ready(axis, natural, 1);
            BlockPos naturalExit = onServerGet(server, () -> {
                TheEndGatewayBlockEntity be = (TheEndGatewayBlockEntity) axis.getBlockEntity(natural);
                assertNotNull(be, "Natural gateway must load with its block entity");
                assertTrue(((EndGatewayAccess) be).axismundi$exactTeleport());
                return ((EndGatewayAccess) be).axismundi$exitPortal();
            });
            assertEquals(new BlockPos(100, AxisBands.END_RETURN_GATEWAY_Y, 0), naturalExit, "Return gateway exit is shifted once, to 690");
            onServer(server, () -> {
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                placeAt(player.get(), axis, Vec3.atBottomCenterOf(natural));
            });
            Vec3 returned = drive(server, axis, player, natural, p -> p.position().distanceToSqr(100.5, 690.0, 0.5) < 1.0e-6, "return gateway");
            assertEquals(new Vec3(100.5, AxisBands.END_RETURN_GATEWAY_Y, 0.5), returned);

            // ---- S10 + N7: a gateway without an exit searches End cubes only ----
            assertSourcesUntouched(server, "before S10 + N7: a gateway without an exit searches End cubes only");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S10 + N7: a gateway without an exit searches End cubes only (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos delayed = new BlockPos(96, 715, 0);
            ready(axis, delayed, 1);
            onServer(server, () -> {
                axis.setBlock(delayed, Blocks.END_GATEWAY.defaultBlockState(), 3);
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                placeAt(player.get(), axis, Vec3.atBottomCenterOf(delayed));
            });
            assertNull(onServerGet(server, () -> ((EndGatewayAccess) axis.getBlockEntity(delayed)).axismundi$exitPortal()));
            long probesBefore = AxisGateways.probes();
            Vec3 outer = drive(server, axis, player, delayed, p -> p.position().distanceToSqr(Vec3.atBottomCenterOf(delayed)) > 10_000, "delayed gateway");
            BlockPos made = onServerGet(server, () -> ((EndGatewayAccess) axis.getBlockEntity(delayed)).axismundi$exitPortal());
            assertNotNull(made, "Delayed gateway must record its new exit");
            assertEquals(AxisBands.Band.END, AxisBands.ofY(made.getY()), "New exit gateway must be in the End band, got " + made);
            assertTrue(outer.y >= AxisBands.END_MIN_Y && outer.y <= AxisBands.END_MAX_Y, "Gateway landing must be in [640, 895], got " + outer);
            assertTrue(Math.abs(outer.x) > 700, "Gateway must lead out to the outer islands, got " + outer);
            onServer(server, () -> {
                assertTrue(axis.getBlockState(made).is(Blocks.END_GATEWAY), "Exit gateway block must exist");
                TheEndGatewayBlockEntity back2 = (TheEndGatewayBlockEntity) axis.getBlockEntity(made);
                assertEquals(delayed, ((EndGatewayAccess) back2).axismundi$exitPortal(), "Exit gateway must point back");
                assertFalse(((EndGatewayAccess) back2).axismundi$exactTeleport());
            });
            assertTrue(AxisGateways.probes() > probesBefore, "Gateway search must probe");
            assertEquals(0, AxisGateways.unloadedProbes(), "Gateway probes must only read loaded End cubes");
            assertTrue(AxisGateways.probeMinY() >= AxisBands.END_MIN_Y && AxisGateways.probeMaxY() <= AxisBands.END_MAX_Y,
                    "Gateway probes must stay in [640, 895], got " + AxisGateways.probeMinY() + ".." + AxisGateways.probeMaxY());

            // A gateway outside the End band leads nowhere.
            BlockPos strayGateway = new BlockPos(20, 80, 20);
            ready(axis, strayGateway, 1);
            assertNull(onServerGet(server, () -> {
                axis.setBlock(strayGateway, Blocks.END_GATEWAY.defaultBlockState(), 3);
                return ((Portal) Blocks.END_GATEWAY).getPortalDestination(axis, player.get(), strayGateway);
            }), "Gateways work in the End band only");

            // ---- Sol round 1 S7: gateway probes, new exits and landings stay in the End band ----
            BlockPos topGateway = new BlockPos(300, 800, 300);
            BlockPos topExit = new BlockPos(300, 893, 302);
            AxisReadiness.pinBox(axis, new Object(), (300 - 6) >> 4, (300 + 6) >> 4, AxisBands.END_MIN_CUBE_Y, AxisBands.END_MAX_CUBE_Y,
                    (302 - 6) >> 4, (302 + 6) >> 4).get(300, TimeUnit.SECONDS);
            onServer(server, () -> {
                axis.setBlock(topGateway, Blocks.END_GATEWAY.defaultBlockState(), 3);
                ((TheEndGatewayBlockEntity) axis.getBlockEntity(topGateway)).setExitPosition(topExit, false);
                axis.setBlock(new BlockPos(301, 894, 302), Blocks.END_STONE.defaultBlockState(), 3);
                axis.setBlock(new BlockPos(301, 895, 302), Blocks.END_STONE.defaultBlockState(), 3);
                axis.setBlock(new BlockPos(299, 885, 302), Blocks.END_STONE.defaultBlockState(), 3);
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                placeAt(player.get(), axis, Vec3.atBottomCenterOf(topGateway));
            });
            Vec3 topLanding = drive(server, axis, player, topGateway, p -> p.getY() > 850, "gateway landing near the End ceiling");
            assertTrue(topLanding.y <= AxisBands.END_MAX_Y, "A gateway landing must keep feet in the End band, got " + topLanding);
            assertEquals(new Vec3(299.5, 886.0, 302.5), topLanding, "The landing skips the column topped out at 895");
            assertEquals(AxisBands.END_MAX_Y - 2, AxisGateways.newExit(new BlockPos(0, 890, 0)).getY(),
                    "A new exit gateway stays low enough for its bedrock to fit in the band");
            AxisReadiness.pinBox(axis, new Object(), 20, 20, AxisBands.END_MIN_CUBE_Y, AxisBands.END_MAX_CUBE_Y, 20, 20).get(300, TimeUnit.SECONDS);
            BlockPos ceilingStone = new BlockPos(325, AxisBands.END_MAX_Y, 325);
            BlockPos ceilingSpawn = onServerGet(server, () -> {
                axis.setBlock(ceilingStone, Blocks.END_STONE.defaultBlockState(), 3);
                return AxisGateways.validSpawn(axis, cubes, 20, 20);
            });
            assertEquals(ceilingStone, ceilingSpawn, "End stone at 895 has open headroom above the band, as vanilla's build height");
            assertTrue(AxisGateways.probeMaxY() <= AxisBands.END_MAX_Y, "No gateway probe may read above 895, got " + AxisGateways.probeMaxY());
            assertTrue(AxisGateways.probeMinY() >= AxisBands.END_MIN_Y, "No gateway probe may read below 640");

            // Sol round 2 N7: an exit gateway at 893 with nothing to stand on near it: no landing in its bedrock cap.
            BlockPos capGateway = new BlockPos(330, 800, 300), capExit = new BlockPos(330, 893, 300);
            AxisReadiness.pinBox(axis, new Object(), (330 - 6) >> 4, (330 + 6) >> 4, AxisBands.END_MIN_CUBE_Y, AxisBands.END_MAX_CUBE_Y,
                    (300 - 6) >> 4, (300 + 6) >> 4).get(300, TimeUnit.SECONDS);
            onServer(server, () -> {
                net.minecraft.world.level.levelgen.feature.Feature.END_GATEWAY.place(
                        net.minecraft.world.level.levelgen.feature.configurations.EndGatewayConfiguration.knownExit(capGateway, false),
                        axis, axis.getChunkSource().getGenerator(), net.minecraft.util.RandomSource.create(), capExit);
                assertTrue(axis.getBlockState(capExit.above(2)).is(Blocks.BEDROCK), "The exit gateway's bedrock cap is at 895");
                axis.setBlock(capGateway, Blocks.END_GATEWAY.defaultBlockState(), 3);
                ((TheEndGatewayBlockEntity) axis.getBlockEntity(capGateway)).setExitPosition(capExit, false);
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                placeAt(player.get(), axis, Vec3.atBottomCenterOf(capGateway));
            });
            Vec3 capStart = Vec3.atBottomCenterOf(capGateway);
            assertFalse(driveEntity(server, axis, player.get(), capGateway, e -> e.position().distanceToSqr(capStart) > 1.0, 40),
                    "With no clear landing the trip must end, not put the player in the bedrock cap; now at " + player.get().position());
            assertFalse(onServerGet(server, () -> AxisTrips.pending(player.get())));

            // Final check N7: a wide entity landing at the edge of the search radius has its whole footprint leased first.
            BlockPos wideGateway = new BlockPos(506, 700, 500), wideExit = new BlockPos(506, 800, 500);
            long beyondEdge = CubeKey.pack(512 >> 4, 791 >> 4, 500 >> 4);
            AxisReadiness.pinBox(axis, new Object(), 506 >> 4, 506 >> 4, AxisBands.END_MIN_CUBE_Y, AxisBands.END_MAX_CUBE_Y,
                    (500 - 5) >> 4, (500 + 5) >> 4).get(300, TimeUnit.SECONDS);
            assertNull(onServerGet(server, () -> cubes.cube(beyondEdge)), "The cube past the search radius must start cold");
            net.minecraft.world.entity.monster.Giant giant = onServerGet(server, () -> {
                axis.setBlock(wideGateway, Blocks.END_GATEWAY.defaultBlockState(), 3);
                ((TheEndGatewayBlockEntity) axis.getBlockEntity(wideGateway)).setExitPosition(wideExit, false);
                axis.setBlock(new BlockPos(511, 790, 500), Blocks.END_STONE.defaultBlockState(), 3); // radius 5, east edge
                net.minecraft.world.entity.monster.Giant g = EntityType.GIANT.create(axis);
                assertNotNull(g);
                g.moveTo(506.5, 700.0, 500.5, 0.0F, 0.0F);
                g.setNoAi(true);
                assertTrue(axis.addFreshEntity(g));
                return g;
            });
            AtomicReference<Boolean> footprintLoaded = new AtomicReference<>();
            assertTrue(driveEntity(server, axis, giant, wideGateway, e -> {
                if (e.getY() < 750) return false;
                footprintLoaded.compareAndSet(null, cubes.cube(beyondEdge) != null);
                return true;
            }, 2400), "The giant must take the gateway");
            assertEquals(new Vec3(511.5, 791.0, 500.5), giant.position());
            assertTrue(footprintLoaded.get(), "The cube under the giant's far side must be loaded before its landing is checked");
            onServer(server, giant::discard);

            // ---- Sol round 1 S4: a held gateway trip ends when its gateway is gone ----
            BlockPos lostGateway = new BlockPos(0, 715, -96);
            ready(axis, lostGateway, 1);
            boolean lostPending = onServerGet(server, () -> {
                axis.setBlock(lostGateway, Blocks.END_GATEWAY.defaultBlockState(), 3);
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                placeAt(player.get(), axis, Vec3.atBottomCenterOf(lostGateway));
                return ((Portal) Blocks.END_GATEWAY).getPortalDestination(axis, player.get(), lostGateway) == null && AxisTrips.pending(player.get());
            });
            assertTrue(lostPending, "A cold delayed gateway must be pending");
            onServer(server, () -> axis.setBlock(lostGateway, Blocks.AIR.defaultBlockState(), 3));
            tickServer(server, 3);
            assertFalse(onServerGet(server, () -> AxisTrips.pending(player.get())), "A held trip must end when its gateway is gone");

            // ---- Sol round 1 S6: a player who disconnects while the credits respawn waits is not respawned ----
            UUID leaverId = UUID.fromString("66666666-2222-3333-4444-555555555555");
            ServerPlayer leaver = loginMockPlayer(server, leaverId, "CreditsLeaver");
            waitUntil(server, () -> leaver.getTags().contains(AxisWorlds.ARRIVED_TAG), 180_000, "leaver arrival");
            BlockPos farSpawn = new BlockPos(3000, 90, 3000);
            long farCube = CubeKey.pack(farSpawn.getX() >> 4, farSpawn.getY() >> 4, farSpawn.getZ() >> 4);
            boolean queued = onServerGet(server, () -> {
                leaver.setRespawnPosition(AxisWorlds.WORLD, farSpawn, 0.0F, true, false);
                placeAt(leaver, axis, new Vec3(110.5, 700.5, 10.5));
                axis.getBlockState(fountain).entityInside(axis, fountain, leaver);
                if (!leaver.wonGame || cubes.cube(farCube) != null) return false;
                ServerboundClientCommandPacket respawn = new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN);
                leaver.connection.handleClientCommand(respawn);
                leaver.connection.handleClientCommand(respawn);
                return server.getPlayerList().getPlayer(leaverId) == leaver && leaver.wonGame;
            });
            assertTrue(queued, "The credits respawn must wait for its cold cubes");
            onServer(server, () -> server.getPlayerList().remove(leaver));
            waitUntil(server, () -> cubes.cube(farCube) != null, 300_000, "the leaver's respawn cubes");
            tickServer(server, 5);
            assertNull(server.getPlayerList().getPlayer(leaverId), "A disconnected player must not be respawned into the player list");
            assertTrue(onServerGet(server, () -> axis.players().stream().noneMatch(p -> p.getUUID().equals(leaverId))),
                    "A disconnected player must not be respawned into the world");

            // Sol round 2 N5: a waiting credits lease that expires is replaced, tracked, and replayed on a later task.
            ServerPlayer waiter = coldCredits(server, axis, cubes, UUID.fromString("77777777-2222-3333-4444-555555555555"), "CreditsWaiter",
                    new BlockPos(-3000, 90, 3000), fountain);
            int expiredAt = onServerGet(server, () -> {
                AxisEndPortals.expireCredits(server, -1);
                return server.getTickCount();
            });
            tickServer(server, 3);
            // Final check N5: the replay ran on a later server tick, not in this one's task queue.
            assertTrue(onServerGet(server, () -> AxisEndPortals.creditsStarted(waiter)) > expiredAt,
                    "The replacement lease must be taken on a later tick than the expiry");
            var waitLease = onServerGet(server, () -> AxisEndPortals.creditsLease(waiter));
            assertNotNull(waitLease, "An expired credits lease must be replaced and kept");
            assertFalse(waitLease.isReleased(), "The replacement lease must still be held");
            assertTrue(waiter.wonGame, "The respawn still waits for its cubes");
            onServer(server, () -> server.getPlayerList().remove(waiter));

            // Sol round 2 N6: a closed connection still in the player list is not respawned.
            UUID closerId = UUID.fromString("88888888-2222-3333-4444-555555555555");
            BlockPos closerSpawn = new BlockPos(3000, 90, -3000);
            ServerPlayer closer = coldCredits(server, axis, cubes, closerId, "CreditsCloser", closerSpawn, fountain);
            onServer(server, () -> closer.connection.getConnection().disconnect(net.minecraft.network.chat.Component.literal("closed")));
            waitUntil(server, () -> cubes.cube(CubeKey.pack(closerSpawn.getX() >> 4, closerSpawn.getY() >> 4, closerSpawn.getZ() >> 4)) != null,
                    300_000, "the closer's respawn cubes");
            tickServer(server, 5);
            assertSame(closer, server.getPlayerList().getPlayer(closerId), "A closed connection must not be respawned");
            assertTrue(closer.wonGame);
            onServer(server, () -> server.getPlayerList().remove(closer));

            // Final check N8: a completed move to another level ends the band tracking at once, even with no tick between.
            ServerPlayer traveller = loginMockPlayer(server, UUID.fromString("bbbbbbbb-2222-3333-4444-555555555555"), "Traveller");
            waitUntil(server, () -> traveller.getTags().contains(AxisWorlds.ARRIVED_TAG), 180_000, "traveller arrival");
            onServer(server, () -> placeAt(traveller, axis, new Vec3(0.5, -330.0, 0.5)));
            tickServer(server, 2);
            assertTrue(traveller.getTags().contains(AxisBandTracker.BAND_TAG + "NETHER"));
            long firedBeforeTransfer = AxisBandTracker.fired();
            boolean cleared = onServerGet(server, () -> {
                // What vanilla runs once a real dimension change has succeeded (here from a stand-in origin).
                Method trigger = ServerPlayer.class.getDeclaredMethod("triggerDimensionChangeTriggers", ServerLevel.class);
                trigger.setAccessible(true);
                trigger.invoke(traveller, AxisWorlds.sourceOverworld(server));
                return traveller.getTags().stream().noneMatch(t -> t.startsWith(AxisBandTracker.BAND_TAG))
                        && AxisBandTracker.enteredNether(traveller) == null;
            });
            assertTrue(cleared, "A completed transfer must clear the saved band and the tracking in the same tick");
            tickServer(server, 2);
            assertEquals(firedBeforeTransfer, AxisBandTracker.fired(), "Back in axismundi:world the tracking starts fresh, no crossing");
            onServer(server, () -> server.getPlayerList().remove(traveller));

            // Sol round 2 N8: the last full band survives a relog in a transition band.
            UUID reloggerId = UUID.fromString("99999999-2222-3333-4444-555555555555");
            ServerPlayer relogger = loginMockPlayer(server, reloggerId, "Relogger");
            waitUntil(server, () -> relogger.getTags().contains(AxisWorlds.ARRIVED_TAG), 180_000, "relogger arrival");
            onServer(server, () -> placeAt(relogger, axis, new Vec3(100.5, 700.0, 0.5)));
            tickServer(server, 2);
            onServer(server, () -> placeAt(relogger, axis, new Vec3(100.5, 600.0, 0.5)));
            tickServer(server, 2);
            onServer(server, () -> server.getPlayerList().remove(relogger));
            tickServer(server, 2);
            ServerPlayer relogged = loginMockPlayer(server, reloggerId, "Relogger");
            tickServer(server, 2);
            assertTrue(relogged.getTags().contains(AxisBandTracker.BAND_TAG + "END"), "The End band must be saved with the player");
            long firedBeforeDescent = AxisBandTracker.fired();
            onServer(server, () -> placeAt(relogged, axis, expectedSpawn));
            tickServer(server, 2);
            assertEquals(firedBeforeDescent + 1, AxisBandTracker.fired(), "Coming down from the End after a relog is one crossing");
            onServer(server, () -> server.getPlayerList().remove(relogged));

            // Sol round 2 N9: a criterion reward that removes a player mid-tick doesn't break the tracker.
            UUID rewardedId = UUID.fromString("aaaaaaaa-2222-3333-4444-555555555555");
            ServerPlayer rewarded = loginMockPlayer(server, rewardedId, "Rewarded");
            waitUntil(server, () -> rewarded.getTags().contains(AxisWorlds.ARRIVED_TAG), 180_000, "rewarded arrival");
            java.util.concurrent.atomic.AtomicBoolean removedByReward = new java.util.concurrent.atomic.AtomicBoolean();
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    (net.neoforged.neoforge.event.entity.player.AdvancementEvent.AdvancementEarnEvent event) -> {
                        if (event.getEntity() == rewarded && !removedByReward.getAndSet(true)) {
                            server.getPlayerList().remove(rewarded);
                        }
                    });
            onServer(server, () -> {
                // The rewarded player ticks after the main player, so a live list would be changed mid-iteration.
                assertTrue(axis.players().indexOf(rewarded) > axis.players().indexOf(player.get()));
                placeAt(rewarded, axis, new Vec3(0.5, -330.0, 0.5));
            });
            tickServer(server, 3);
            assertTrue(removedByReward.get(), "The reward must have run");
            assertTrue(server.isRunning(), "The server must survive a reward that removes a player");
            assertNull(server.getPlayerList().getPlayer(rewardedId));

            // ---- S5 on core's final respawn: an End exit with no verified spawn spot hands off to arriveWhenReady ----
            BlockPos spawnAt = onServerGet(server, () -> axis.getSharedSpawnPos());
            int spawnEst = Math.min(AxisBands.OVERWORLD_MAX_Y - 2, Math.max(AxisBands.OVERWORLD_MIN_Y + 1,
                    Math.max(gen.surfaceY(spawnAt.getX(), spawnAt.getZ()), gen.waterY(spawnAt.getX(), spawnAt.getZ()))));
            int spawnCy = spawnEst >> 4;
            AxisReadiness.pinBox(axis, new Object(), (spawnAt.getX() >> 4) - 2, (spawnAt.getX() >> 4) + 2, spawnCy - 1, spawnCy + 2,
                    (spawnAt.getZ() >> 4) - 2, (spawnAt.getZ() >> 4) + 2).get(300, TimeUnit.SECONDS);
            onServer(server, () -> {
                // Core's loaded-only scan covers 16 blocks round the spawn over three cubes, then the centre column.
                fillSolid(cubes, spawnAt.getX() - 17, (spawnCy - 1) << 4, spawnAt.getZ() - 17,
                        spawnAt.getX() + 17, ((spawnCy + 3) << 4) - 1, spawnAt.getZ() + 17); // and the cube above, so no top lands
                fillSolid(cubes, spawnAt.getX(), (spawnCy + 3) << 4, spawnAt.getZ(), spawnAt.getX(), AxisBands.UPPER_TRANSITION_MIN_Y + 15, spawnAt.getZ());
                assertNull(AxisRespawn.resolveSafeOverworldSpawn(axis, spawnAt.getX(), spawnAt.getZ()), "The spawn must now have no verified spot");
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                placeAt(player.get(), axis, new Vec3(110.5, 700.5, 10.5));
            });
            java.util.concurrent.atomic.AtomicBoolean cubicArrived = new java.util.concurrent.atomic.AtomicBoolean();
            io.github.pirut.chunks3.Cubic.onArrival(p -> {
                if (p.getUUID().equals(PLAYER_UUID)) cubicArrived.set(true);
            });
            AtomicReference<Boolean> handoffAtArrival = new AtomicReference<>();
            AtomicReference<Vec3> holdAtArrival = new AtomicReference<>();
            assertTrue(driveEntity(server, axis, player.get(), fountain, e -> {
                if (e.getY() >= AxisBands.END_MIN_Y) return false;
                holdAtArrival.compareAndSet(null, e.position());
                handoffAtArrival.compareAndSet(null, AxisRespawn.hasActiveHandoff((ServerPlayer) e));
                return true;
            }, 2400), "The End exit must still leave the End layer");
            assertTrue(handoffAtArrival.get(), "The End exit's own arrival teleport must not cancel core's arriveWhenReady handoff");
            tickServer(server, 5);
            String state = onServerGet(server, () -> "active=" + AxisRespawn.hasActiveHandoff(player.get()) + " arrived=" + cubicArrived.get()
                    + " at=" + player.get().position() + " hold=" + holdAtArrival.get() + " alive=" + player.get().isAlive()
                    + " level=" + player.get().level().dimension().location());
            assertTrue(onServerGet(server, () -> AxisRespawn.hasActiveHandoff(player.get()) || cubicArrived.get()),
                    "The handoff must still be waiting, or have landed the player, never be cancelled: " + state);

            // ---- S1 (core review): the backstop refuses any dimension change into a source level ----
            assertEquals(refusedBefore, AxisSourceGuard.refused(), "No portal path may even produce a transition into a source level");
            for (ServerLevel source : new ServerLevel[]{AxisWorlds.sourceOverworld(server), AxisWorlds.sourceNether(server), AxisWorlds.sourceEnd(server)}) {
                Entity moved = onServerGet(server, () -> player.get().changeDimension(
                        new DimensionTransition(source, new Vec3(0.5, 80.0, 0.5), Vec3.ZERO, 0.0F, 0.0F, DimensionTransition.DO_NOTHING)));
                assertNull(moved, "A dimension change into " + source.dimension().location() + " must be refused");
                assertSame(axis, player.get().level());
                Pig guardPig = spawnPig(server, axis, player.get().position());
                Entity movedPig = onServerGet(server, () -> guardPig.changeDimension(
                        new DimensionTransition(source, new Vec3(0.5, 80.0, 0.5), Vec3.ZERO, 0.0F, 0.0F, DimensionTransition.DO_NOTHING)));
                assertNull(movedPig);
                assertSame(axis, guardPig.level());
                onServer(server, guardPig::discard);
            }
            assertEquals(refusedBefore + 6, AxisSourceGuard.refused());
            assertSourcesUntouched(server, "after every portal path");

            // ---- Readiness summary ----
            assertSourcesUntouched(server, "before Readiness summary");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: Readiness summary (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            // A step whose key set grew while it waited (another trip linked a frame nearby) re-leases: that is
            // rekeyedRuns, not a step running without its cubes.
            assertEquals(unreadyBefore, AxisTrips.unreadyRuns(), "No trip step may run with a cube of its lease missing");
            waitUntil(server, () -> AxisTrips.active(server) == 0, 30_000, "every trip finished");
            AxisMundi.LOGGER.info("[AxisPortalsTest] immediate={} deferred={} rekeyed={} gatewayProbes={} longestPortalStepMs={} maxTickMs={}",
                    AxisTrips.immediateTeleports(), AxisTrips.deferredTeleports(), AxisTrips.rekeyedRuns(), AxisGateways.probes(),
                    String.format("%.1f", AxisTrips.longestAdvanceMillis()),
                    String.format("%.1f", maxTickMillis(server)));
            onServer(server, () -> server.getPlayerList().remove(player.get()));
        } finally {
            server.stopAndJoin();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Trips
    // ---------------------------------------------------------------------------------------------

    /** Stands the player at {@code at} in the frame anchored at {@code anchor} and runs the portal until it lands in {@code band}. */
    private static Vec3 travel(AxisTestServer server, ServerLevel axis, AtomicReference<ServerPlayer> player, BlockPos anchor,
                               Vec3 at, AxisBands.Band band) throws Exception {
        onServer(server, () -> {
            player.get().setPortalCooldown(0);
            player.get().portalProcess = null;
            placeAt(player.get(), axis, at);
        });
        return drive(server, axis, player, anchor, p -> AxisBands.ofY(p.getBlockY()) == band, "trip to " + band);
    }

    /** Each tick: the portal block's {@code entityInside}, then vanilla's {@code handlePortal}, until {@code arrived}. */
    private static Vec3 drive(AxisTestServer server, ServerLevel axis, AtomicReference<ServerPlayer> player, BlockPos portal,
                              java.util.function.Predicate<ServerPlayer> arrived, String what) throws Exception {
        long deadline = System.currentTimeMillis() + 240_000;
        while (System.currentTimeMillis() < deadline) {
            Boolean done = onServerGet(server, () -> {
                ServerPlayer p = player.get();
                if (arrived.test(p)) return true;
                // Standing in the portal, as a ticking player's collision check would find it.
                if (p.position().distanceToSqr(Vec3.atCenterOf(portal)) < 9.0) {
                    BlockState state = axis.getBlockState(portal);
                    state.entityInside(axis, portal, p);
                }
                HANDLE_PORTAL.invoke(p);
                return arrived.test(p);
            });
            if (done) return player.get().position();
            tickServer(server, 1);
        }
        fail("Timed out driving " + what + "; player at " + player.get().position());
        return null;
    }

    /**
     * S1 (core review): the hidden source levels never hold a player or an entity, never promote a chunk to FULL, and
     * the chunks a vanilla portal would have used there (the End platform's, the Nether shaft's) were never made FULL.
     */
    private static void assertSourcesUntouched(AxisTestServer server, String phase) throws Exception {
        onServer(server, () -> {
            for (ServerLevel source : new ServerLevel[]{AxisWorlds.sourceOverworld(server), AxisWorlds.sourceNether(server), AxisWorlds.sourceEnd(server)}) {
                String name = source.dimension().location() + " " + phase;
                assertEquals(0, source.getChunkSource().getTickingGenerated(), "No FULL promotion in " + name);
                assertTrue(source.players().isEmpty(), "No player in " + name);
                assertFalse(source.getAllEntities().iterator().hasNext(), "No entity in " + name);
            }
            assertNull(AxisWorlds.sourceEnd(server).getChunkSource().getChunkNow(100 >> 4, 0), "Source End platform chunk must never be FULL " + phase);
            assertNull(AxisWorlds.sourceNether(server).getChunkSource().getChunkNow(0, 0), "Source Nether chunk must never be FULL " + phase);
            assertNull(AxisWorlds.sourceOverworld(server).getChunkSource().getChunkNow(0, 0), "Source Overworld chunk must never be FULL " + phase);
        });
    }

    /** Logs a player in, sets a forced respawn at a cold spot, runs the credits and asks to respawn: the respawn waits. */
    private static ServerPlayer coldCredits(AxisTestServer server, ServerLevel axis, ServerCubeWorld cubes, UUID id, String name,
                                            BlockPos spawn, BlockPos fountain) throws Exception {
        ServerPlayer p = loginMockPlayer(server, id, name);
        waitUntil(server, () -> p.getTags().contains(AxisWorlds.ARRIVED_TAG), 180_000, name + " arrival");
        long spawnCube = CubeKey.pack(spawn.getX() >> 4, spawn.getY() >> 4, spawn.getZ() >> 4);
        boolean waiting = onServerGet(server, () -> {
            p.setRespawnPosition(AxisWorlds.WORLD, spawn, 0.0F, true, false);
            placeAt(p, axis, new Vec3(fountain.getX() + 0.5, fountain.getY() + 0.5, fountain.getZ() + 0.5));
            axis.getBlockState(fountain).entityInside(axis, fountain, p);
            if (!p.wonGame || cubes.cube(spawnCube) != null) return false;
            p.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            return server.getPlayerList().getPlayer(id) == p && p.wonGame;
        });
        assertTrue(waiting, name + "'s credits respawn must wait for its cold cubes");
        return p;
    }

    /** Sets every loaded block of a box to stone in place (as core's tests obstruct a spawn). */
    private static void fillSolid(ServerCubeWorld cubes, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int y = minY; y <= maxY; y++) for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
            io.github.pirut.chunks3.Cube cube = cubes.cubeAtBlock(x, y, z);
            if (cube == null) continue;
            cube.section.setBlockState(x & 15, y & 15, z & 15, stone, false);
            cube.markModified();
        }
    }

    private static boolean advancement(AxisTestServer server, ServerPlayer player, String path) throws Exception {
        return onServerGet(server, () -> {
            var holder = server.getAdvancements().get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(path));
            assertNotNull(holder, "Advancement minecraft:" + path);
            return player.getAdvancements().getOrStartProgress(holder).isDone();
        });
    }

    /** Runs an entity through a portal block for up to {@code ticks} ticks; true once {@code arrived}. */
    private static boolean driveEntity(AxisTestServer server, ServerLevel axis, Entity entity, BlockPos portal,
                                       java.util.function.Predicate<Entity> arrived, int ticks) throws Exception {
        for (int i = 0; i < ticks; i++) {
            Boolean done = onServerGet(server, () -> {
                if (arrived.test(entity)) return true;
                if (entity.position().distanceToSqr(Vec3.atCenterOf(portal)) < 9.0) axis.getBlockState(portal).entityInside(axis, portal, entity);
                HANDLE_PORTAL.invoke(entity);
                return arrived.test(entity);
            });
            if (done) return true;
            tickServer(server, 1);
        }
        return onServerGet(server, () -> arrived.test(entity));
    }

    private static Pig spawnPig(AxisTestServer server, ServerLevel axis, Vec3 at) throws Exception {
        return onServerGet(server, () -> {
            Pig pig = EntityType.PIG.create(axis);
            assertNotNull(pig);
            pig.moveTo(at.x, at.y, at.z, 0.0F, 0.0F);
            pig.setNoAi(true);
            assertTrue(axis.addFreshEntity(pig));
            return pig;
        });
    }

    private static void assertClear(AxisTestServer server, ServerLevel axis, ServerPlayer player, String what) throws Exception {
        boolean clear = onServerGet(server, () -> axis.noCollision(player, player.getBoundingBox()));
        assertTrue(clear, what + " must land clear of blocks at " + player.position());
    }

    private static void placeAt(ServerPlayer player, ServerLevel axis, Vec3 at) {
        player.teleportTo(axis, at.x, at.y, at.z, player.getYRot(), player.getXRot());
        player.setDeltaMovement(Vec3.ZERO);
    }

    // ---------------------------------------------------------------------------------------------
    // World setup
    // ---------------------------------------------------------------------------------------------

    /** Clears a pad, builds an obsidian frame round {@code anchor} (its lowest portal block), and lights it with fire's own shape. */
    private static void litFrame(AxisTestServer server, ServerLevel axis, BlockPos anchor, Direction.Axis frameAxis, int w, int h) throws Exception {
        ready(axis, anchor, 1);
        onServer(server, () -> {
            Direction along = Direction.get(Direction.AxisDirection.POSITIVE, frameAxis);
            Direction across = along.getClockWise();
            for (int i = -3; i <= w + 2; i++) for (int j = -3; j <= 3; j++) {
                BlockPos column = anchor.relative(along, i).relative(across, j);
                axis.setBlock(column.below(2), Blocks.STONE.defaultBlockState(), 3);
                for (int k = -1; k <= h + 2; k++) axis.setBlock(column.above(k), Blocks.AIR.defaultBlockState(), 3);
            }
            buildFrame(axis, anchor, frameAxis, w, h);
            PortalShape shape = PortalShape.findEmptyPortalShape(axis, anchor, frameAxis).orElseThrow(
                    () -> new AssertionError("Frame at " + anchor + " must light"));
            shape.createPortalBlocks();
            assertTrue(axis.getBlockState(anchor).is(Blocks.NETHER_PORTAL));
            BlockUtil.FoundRectangle frame = CubicPortals.frame((ServerCubeWorld) CubicLevel.of(axis), anchor);
            assertNotNull(frame);
            assertEquals(anchor, CubicPortals.anchor(frame));
        });
    }

    private static void buildFrame(ServerLevel axis, BlockPos anchor, Direction.Axis frameAxis, int w, int h) {
        Direction along = Direction.get(Direction.AxisDirection.POSITIVE, frameAxis);
        for (int i = -1; i <= w; i++) for (int k = -1; k <= h; k++) {
            BlockPos pos = anchor.relative(along, i).above(k);
            boolean edge = i == -1 || i == w || k == -1 || k == h;
            axis.setBlock(pos, edge ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
        }
    }

    /** Readies the cubes round a block through AxisReadiness, off the server thread. */
    private static void ready(ServerLevel axis, BlockPos pos, int r) throws Exception {
        int cx = pos.getX() >> 4, cy = pos.getY() >> 4, cz = pos.getZ() >> 4;
        // Pinned, so they stay while the test works there (released when the server stops).
        Object token = new Object();
        AxisReadiness.pinBox(axis, token, cx - r, cx + r, cy - r, cy + r, cz - r, cz + r).get(180, TimeUnit.SECONDS);
    }

    /** A natural outer-End return gateway from the copied End layer (as the core test finds one near chunk (202, 108)). */
    private static BlockPos findReturnGateway(AxisGenerator gen) {
        int checked = 0;
        for (int r = 0; r <= 4; r++) {
            for (int cz = 108 - r; cz <= 108 + r; cz++) {
                for (int cx = 202 - r; cx <= 202 + r; cx++) {
                    if (Math.max(Math.abs(cx - 202), Math.abs(cz - 108)) != r) continue;
                    SourceColumnSnapshot snap = gen.extractor().getSnapshot(AxisBands.Band.END, cx, cz);
                    checked++;
                    if (snap == null || snap.blockEntities().isEmpty()) continue;
                    for (int cy = AxisBands.END_MIN_CUBE_Y; cy <= AxisBands.END_MAX_CUBE_Y; cy++) {
                        List<CompoundTag> bes = new ArrayList<>();
                        gen.generate(cx, cy, cz, bes, new ArrayList<>(), new CubeExtras());
                        for (CompoundTag be : bes) {
                            if ("minecraft:end_gateway".equals(be.getString("id")) && be.contains("exit_portal", Tag.TAG_INT_ARRAY)) {
                                AxisMundi.LOGGER.info("[AxisPortalsTest] return gateway at chunk ({}, {}) after {} columns", cx, cz, checked);
                                return new BlockPos(be.getInt("x"), be.getInt("y"), be.getInt("z"));
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    private static double maxTickMillis(MinecraftServer server) {
        long max = 0;
        for (long t : server.getTickTimesNanos()) max = Math.max(max, t);
        return max / 1_000_000.0;
    }

    // ---------------------------------------------------------------------------------------------
    // Harness (as AxisCoreIntegrationTest)
    // ---------------------------------------------------------------------------------------------

    private static ServerPlayer loginMockPlayer(AxisTestServer server, UUID uuid, String name) throws Exception {
        return onServerGet(server, () -> {
            CommonListenerCookie cookie = new CommonListenerCookie(
                    new GameProfile(uuid, name), 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
            ServerPlayer p = server.getPlayerList().getPlayerForLogin(cookie.gameProfile(), cookie.clientInformation());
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
            server.getPlayerList().placeNewPlayer(connection, p, cookie);
            return p;
        });
    }

    private static void onServer(AxisTestServer server, ThrowingRunnable action) throws Exception {
        onServerGet(server, () -> {
            action.run();
            return null;
        });
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static <T> T onServerGet(AxisTestServer server, java.util.concurrent.Callable<T> action) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        server.execute(() -> {
            try {
                f.complete(action.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        try {
            return f.get(120, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof AssertionError assertion) throw assertion;
            throw e;
        }
    }

    private static void tickServer(AxisTestServer server, int ticks) throws Exception {
        int start = server.getTickCount();
        long deadline = System.currentTimeMillis() + 60_000;
        while (server.getTickCount() < start + ticks) {
            if (System.currentTimeMillis() > deadline) fail("Timed out waiting for " + ticks + " server ticks");
            Thread.sleep(5);
        }
    }

    private static void waitUntil(AxisTestServer server, BooleanSupplier condition, long timeoutMs, String message) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (onServerGet(server, condition::getAsBoolean)) return;
            Thread.sleep(25);
        }
        fail("Timed out: " + message);
    }

    private static final class AxisTestServer extends MinecraftServer {
        private final LocalSampleLogger sampleLogger = new LocalSampleLogger(4);
        private final LevelStorageSource.LevelStorageAccess access;
        private volatile boolean ready;

        static AxisTestServer boot(Path saveRoot, long seed) throws Exception {
            LevelStorageSource source = LevelStorageSource.createDefault(saveRoot);
            LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess("axis-portals-test");
            PackRepository packs = ServerPacksSource.createPackRepository(access);
            packs.reload();
            Dynamic<?> existingData = access.hasWorldData() ? access.getDataTag() : null;
            WorldDataConfiguration dataConfig = existingData != null
                    ? LevelStorageSource.readDataConfig(existingData)
                    : new WorldDataConfiguration(
                            new DataPackConfig(new ArrayList<>(packs.getAvailableIds()), List.of()),
                            FeatureFlags.REGISTRY.allFlags());
            WorldLoader.PackConfig packConfig = new WorldLoader.PackConfig(packs, dataConfig, false, true);
            WorldLoader.InitConfig initConfig = new WorldLoader.InitConfig(packConfig, Commands.CommandSelection.DEDICATED, 4);
            WorldStem stem = Util.<WorldStem>blockUntilDone(executor -> WorldLoader.load(
                    initConfig,
                    context -> {
                        Registry<LevelStem> stemRegistry = context.datapackDimensions().registryOrThrow(Registries.LEVEL_STEM);
                        if (existingData != null) {
                            LevelDataAndDimensions loaded = LevelStorageSource.getLevelDataAndDimensions(
                                    existingData, context.dataConfiguration(), stemRegistry, context.datapackWorldgen());
                            return new WorldLoader.DataLoadOutput<>(loaded.worldData(), loaded.dimensions().dimensionsRegistryAccess());
                        }
                        GameRules rules = new GameRules();
                        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                        LevelSettings settings = new LevelSettings(
                                "Axis Portals Test", GameType.SURVIVAL, false, Difficulty.NORMAL, true, rules, context.dataConfiguration());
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
            if (bootError.get() != null) throw new AssertionError("AxisTestServer failed during boot", bootError.get());
            assertTrue(server.ready, "AxisTestServer did not reach ready state");
            return server;
        }

        private AxisTestServer(Thread thread, LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem) {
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
                    for (StackTraceElement el : thread.getStackTrace()) sb.append("  at ").append(el).append('\n');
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
