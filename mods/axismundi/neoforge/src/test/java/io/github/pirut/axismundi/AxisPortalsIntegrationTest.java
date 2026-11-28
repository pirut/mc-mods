package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.yggdrasil.ServicesKeySet;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.axismundi.mixin.EndGatewayAccess;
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
 *   <li>S9 + N9: an Overworld portal at (0, 70, 0) lands in the Nether band at the same X and Z and returns to the same
 *       frame; two frames stacked at the same X and Z keep separate links; an off-centre entry keeps X and Z exactly;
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

    @Test
    void portalsEndEntryCreditsAndGateways(@TempDir Path tempDir) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir, WORLD_SEED);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            assertNotNull(axis);
            ServerCubeWorld cubes = assertInstanceOf(ServerCubeWorld.class, CubicLevel.of(axis));
            AxisGenerator gen = AxisWorlds.generator(server);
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

            // ---- S9 + N9: Overworld portal at (0, 70, 0) -> Nether band at the same X, Z ----
            assertSourcesUntouched(server, "before S9 + N9: Overworld portal at (0, 70, 0) -> Nether band at the same X, Z");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S9 + N9: Overworld portal at (0, 70, 0) -> Nether band at the same X, Z (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos a = new BlockPos(0, 70, 0);
            litFrame(server, axis, a, Direction.Axis.X, 2, 3);
            assertTrue(onServerGet(server, () -> CubicPortals.index(axis).contains(a)), "Lit frame must be in the PortalIndex");
            long netherCube = CubeKey.pack(0, -21, 0);
            assertNull(onServerGet(server, () -> cubes.cube(netherCube)), "Nether column must start cold");

            Vec3 centred = new Vec3(1.0, 70.0, 0.5);
            Vec3 landedA = travel(server, axis, player, a, centred, AxisBands.Band.NETHER);
            assertEquals(centred.x, landedA.x, 1e-9, "Nether trip must keep X");
            assertEquals(centred.z, landedA.z, 1e-9, "Nether trip must keep Z");
            BlockPos netherA = onServerGet(server, () -> CubicPortals.index(axis).linked(a));
            assertNotNull(netherA, "Overworld frame must be linked by its anchor");
            assertEquals(AxisBands.Band.NETHER, AxisBands.ofY(netherA.getY()));
            assertEquals(a.getX(), netherA.getX());
            assertEquals(a.getZ(), netherA.getZ());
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
            assertEquals(a.getX(), netherB.getX());
            assertEquals(a.getZ(), netherB.getZ());
            assertEquals(1.0, landedB.x, 1e-9);
            assertEquals(0.5, landedB.z, 1e-9);
            Vec3 backB = travel(server, axis, player, netherB, player.get().position(), AxisBands.Band.OVERWORLD);
            assertTrue(backB.y >= b.getY() && backB.y < b.getY() + 3, "Stacked frame must return to itself, got " + backB);
            Vec3 againA = travel(server, axis, player, a, centred, AxisBands.Band.NETHER);
            assertTrue(Math.abs(againA.y - netherA.getY()) < 3, "First frame must still lead to its own exit, got " + againA);

            // ---- S9 + N9: an off-centre entry keeps X and Z exactly (Z-axis frame, cold column) ----
            assertSourcesUntouched(server, "before S9 + N9: an off-centre entry keeps X and Z exactly (Z-axis frame, cold column)");
            AxisMundi.LOGGER.info("[AxisPortalsTest] phase: S9 + N9: an off-centre entry keeps X and Z exactly (Z-axis frame, cold column) (max tick so far {} ms)", String.format("%.0f", maxTickMillis(server)));
            BlockPos c = new BlockPos(40, 70, 40);
            litFrame(server, axis, c, Direction.Axis.Z, 2, 3);
            Vec3 offCentre = new Vec3(40.73, 70.4, 41.31);
            onServer(server, () -> placeAt(player.get(), axis, offCentre));
            long coldKey = CubeKey.pack(40 >> 4, -21, 40 >> 4);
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
            assertEquals(offCentre.x, landedC.x, 1e-9, "Off-centre trip must keep X, landed " + landedC);
            assertEquals(offCentre.z, landedC.z, 1e-9, "Off-centre trip must keep Z");
            assertTrue(AxisTrips.deferredTeleports() > deferredBefore, "The cold trip must finish itself once ready");
            assertClear(server, axis, player.get(), "off-centre arrival");

            // ---- S1 (core review): mobs take the same shafts, never a source level ----
            Pig shaftPig = spawnPig(server, axis, new Vec3(1.0, 70.0, 0.5));
            assertTrue(driveEntity(server, axis, shaftPig, a, e -> AxisBands.ofY(e.getBlockY()) == AxisBands.Band.NETHER, 2400),
                    "A pig in the Overworld frame must take the shaft down");
            assertSame(axis, shaftPig.level(), "The pig must stay in axismundi:world");
            assertFalse(shaftPig.isRemoved());
            assertEquals(1.0, shaftPig.getX(), 1e-9);
            assertEquals(0.5, shaftPig.getZ(), 1e-9);
            onServer(server, shaftPig::discard);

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
                player.get().setPortalCooldown(0);
                player.get().portalProcess = null;
                placeAt(player.get(), axis, new Vec3(8.5, 60.5, 8.5));
            });
            long platformCube = CubeKey.pack(100 >> 4, 688 >> 4, 0);
            boolean[] coldEnd = onServerGet(server, () -> {
                boolean before = cubes.cube(platformCube) == null;
                DimensionTransition t = ((Portal) Blocks.END_PORTAL).getPortalDestination(axis, player.get(), endPortal);
                return new boolean[]{before, t == null, cubes.cube(platformCube) == null};
            });
            if (coldEnd[0]) {
                assertTrue(coldEnd[1], "A cold End entry must answer null instead of loading");
                assertTrue(coldEnd[2], "Asking must not load the platform cube on the server thread");
            }
            Vec3 arrived = drive(server, axis, player, endPortal, p -> p.getY() >= AxisBands.END_MIN_Y, "End entry");
            assertEquals(100.5, arrived.x, 1e-9);
            assertEquals(AxisBands.END_ENTRY_FEET_Y, arrived.y, 1e-9, "Feet must land at 689");
            assertEquals(0.5, arrived.z, 1e-9);
            assertEquals(Direction.WEST.toYRot(), player.get().getYRot(), 1e-4, "End entry faces west");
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
            Vec3 expectedSpawn = onServerGet(server, () -> AxisRespawn.resolveSafeOverworldSpawn(axis,
                    axis.getSharedSpawnPos().getX(), axis.getSharedSpawnPos().getZ()));
            assertTrue(respawned.position().distanceToSqr(expectedSpawn) < 4.0, "Credits respawn must be AxisRespawn's spot");

            // A player who has seen the credits goes straight through.
            onServer(server, () -> placeAt(player.get(), axis, new Vec3(110.5, 700.5, 10.5)));
            Vec3 home = drive(server, axis, player, fountain, p -> AxisBands.ofY(p.getBlockY()) == AxisBands.Band.OVERWORLD, "second End exit");
            assertTrue(home.distanceToSqr(expectedSpawn) < 4.0, "Second End exit must use AxisRespawn, got " + home);
            assertFalse(player.get().wonGame, "No second credits");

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
            assertEquals(unreadyBefore, AxisTrips.unreadyRuns(), "No trip step may run with a cube missing");
            waitUntil(server, () -> AxisTrips.active(server) == 0, 30_000, "every trip finished");
            AxisMundi.LOGGER.info("[AxisPortalsTest] immediate={} deferred={} gatewayProbes={} longestPortalStepMs={} maxTickMs={}",
                    AxisTrips.immediateTeleports(), AxisTrips.deferredTeleports(), AxisGateways.probes(),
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
