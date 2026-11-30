package io.github.pirut.axismundi;

import static io.github.pirut.axismundi.AxisTestHarness.*;
import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Pair;
import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.SkylightPolicy;
import io.github.pirut.chunks3.gen.CubeExtras;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.TickPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless NeoForge integration test for Axis Mundi PR 1 core.
 *
 * <p>Covers:
 * <ul>
 *   <li>Exact raw block &amp; biome parity against vanilla source chunks at chunk borders across all 3 layers,
 *       outside the asserted Nether-roof and Overworld-floor seam bedrock substitutions</li>
 *   <li>S2: Bastion brute {@code Brain.memories.minecraft:home.value} GlobalPos translation</li>
 *   <li>S3: Snapshot capture executing on the source worldgen mailbox (not Server thread)</li>
 *   <li>S4: Caller-owned {@code requestSnapshot} futures and queued cancellation safety</li>
 *   <li>S5: First-login holding position sent in the very first {@code ClientboundPlayerPositionPacket}</li>
 *   <li>S6 &amp; S7 &amp; S9: Real {@code PlayerList.respawn} hooks (hidden source dim rejection, tall-build spawn
 *       fallback strictly within loaded cubes, default, Overworld bed, Nether charged respawn anchor) with a
 *       {@code ChunkEvent.Load} FULL-conversion counter asserting zero source FULL loads (including level-33)</li>
 *   <li>S8: Live post-processing &amp; scheduled block/fluid ticks with an asserted ticking carrier and reload persistence</li>
 *   <li>Translated Nether fortress Blaze spawner, End city elytra ItemFrame, and outer End gateway BE</li>
 *   <li>Full save/reload from disk + player reconnect + clean shutdown with zero leaked level-34 leases</li>
 * </ul>
 */
class AxisCoreIntegrationTest {
    private static final long WORLD_SEED = 424242L;
    private static final UUID PLAYER_UUID = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void axisCoreEndToEnd(@TempDir Path tempDir) throws Exception {
        // S9: Count EVERY LevelChunk (FULL) conversion in hidden source levels (including level-33 non-ticking).
        Map<ResourceKey<Level>, AtomicInteger> sourceFullLoads = new ConcurrentHashMap<>();
        Consumer<ChunkEvent.Load> fullLoadListener = event -> {
            if (event.getLevel() instanceof ServerLevel sl && AxisWorlds.isHiddenSourceLevel(sl)) {
                sourceFullLoads.computeIfAbsent(sl.dimension(), k -> new AtomicInteger()).incrementAndGet();
            }
        };
        NeoForge.EVENT_BUS.addListener(fullLoadListener);

        try {
            runEndToEnd(tempDir, sourceFullLoads);
        } finally {
            NeoForge.EVENT_BUS.unregister(fullLoadListener);
        }
    }

    private static void runEndToEnd(Path tempDir, Map<ResourceKey<Level>, AtomicInteger> sourceFullLoads) throws Exception {
        SourceLayerExtractor extractor;
        BlockPos editedPos;
        BlockPos s8FencePos;
        BlockPos s8LampPos;
        BlockPos s8WaterFlowPos;

        // ---- Boot 1: Fresh Axis Mundi world ----
        AxisTestServer server = AxisTestServer.boot(tempDir, WORLD_SEED);
        try {
            assertTrue(AxisWorlds.isAxis(server), "Preset must be detected as Axis Mundi");
            ServerLevel axis = AxisWorlds.world(server);
            ServerLevel srcOverworld = AxisWorlds.sourceOverworld(server);
            ServerLevel srcNether = AxisWorlds.sourceNether(server);
            ServerLevel srcEnd = AxisWorlds.sourceEnd(server);
            assertNotNull(axis, "axismundi:world must exist");
            assertNotNull(srcOverworld, "hidden minecraft:overworld must exist");
            assertNotNull(srcNether, "hidden minecraft:the_nether must exist");
            assertNotNull(srcEnd, "hidden minecraft:the_end must exist");

            // PR 0 engine configuration wired on CubicDimension.
            assertEquals(
                    new SkylightPolicy(AxisBands.SKY_MIN_Y, AxisBands.SKY_MAX_Y, AxisBands.SKY_TOP_MAX_Y),
                    AxisMundi.dimension().skylight());
            assertArrayEquals(AxisBands.SPAWN_BAND_BOUNDARIES, AxisMundi.dimension().spawnBands());

            AxisGenerator gen = AxisWorlds.generator(server);
            assertNotNull(gen, "AxisGenerator must be attached to axismundi:world");
            assertTrue(gen.handlesInitialPopulation(), "AxisGenerator must handle initial animal population");
            extractor = gen.extractor();
            assertNotNull(extractor, "SourceLayerExtractor must be active");

            assertZeroFullPromotions(server, sourceFullLoads, "after fresh preset boot");

            // ---- 1. Exact raw block & biome parity + seam substitutions + chunk borders across all 3 layers ----
            int[][] borderColumns = {{0, 0}, {1, 0}};
            int[] seamStats = new int[2]; // [0]=netherRoofBedrockReplaced, [1]=overworldFloorBedrockReplaced
            for (AxisBands.Band band : new AxisBands.Band[]{AxisBands.Band.NETHER, AxisBands.Band.OVERWORLD, AxisBands.Band.END}) {
                ServerLevel sourceLevel = AxisWorlds.sourceLevel(server, band);
                assertNotNull(sourceLevel);
                for (int[] col : borderColumns) {
                    assertRawCopyParity(server, gen, band, sourceLevel, col[0], col[1], seamStats);
                }
            }
            assertTrue(seamStats[0] > 0, "Nether roof seam must have replaced real bedrock blocks");
            assertTrue(seamStats[1] > 0, "Overworld floor seam must have replaced real bedrock blocks");
            waitUntil(server, () -> extractor.activeLeaseCount() == 0, 60_000,
                    "All active level-34 leases must drain after extraction and startup prepareNear");

            // S3: Verify snapshot capture ran on the source worldgen mailbox worker (never Server thread).
            String captureThread = extractor.lastCaptureThreadName();
            assertNotNull(captureThread, "Expected recorded worldgen capture thread name (S3)");
            assertNotEquals("Server thread", captureThread,
                    "S3: SourceLayerExtractor must capture snapshots on source worldgenMailbox, not Server thread");

            assertZeroFullPromotions(server, sourceFullLoads, "after raw parity comparison across all 3 layers");

            // ---- 2. S4: Caller-owned requestSnapshot futures & queued cancellation safety ----
            verifyCallerOwnedFutureCancellation(extractor);
            waitUntil(server, () -> extractor.activeLeaseCount() == 0, 60_000,
                    "All active level-34 leases must drain after S4 cancellation checks");
            onServer(server, extractor::releaseRetainedLeases);
            assertEquals(0, onServerGet(server, extractor::totalHeldLeaseCount), "All retained level-34 leases must drop cleanly");
            assertZeroFullPromotions(server, sourceFullLoads, "after S4 cancellation checks");

            // ---- 3. Structure BEs & Entities: Nether fortress spawner, Bastion brute home (S2), End city elytra, End gateway ----
            verifyNetherFortressSpawner(server, gen, srcNether);
            verifyNetherBastionBruteHome(server, gen, srcNether);
            verifyEndCityElytraFrame(server, gen, srcEnd);
            verifyEndGatewayBlockEntity(server, gen, srcEnd);
            assertZeroFullPromotions(server, sourceFullLoads, "after structure & S2 bastion brute verification");

            // ---- 4. S5: First login holding position in initial ClientboundPlayerPositionPacket + arrival ----
            BlockPos spawnPos = axis.getSharedSpawnPos();
            // A cold login has no verified surface yet (the pre-extraction height estimate can sit inside the terrain),
            // so the player waits in the sky hold, never at the raw spawn Y=64.
            double expectedHoldY = AxisWorlds.SKY_HOLD_Y;
            assertTrue(Math.abs(expectedHoldY - 64.0) > 1.0,
                    "S5 test precondition: the holding Y (" + expectedHoldY + ") must differ from raw Y=64");

            MockLogin login = loginMockPlayerWithChannel(server, PLAYER_UUID, "AxisTester");
            ServerPlayer player = login.player();
            assertEquals(AxisWorlds.WORLD, player.level().dimension(),
                    "First login must place player directly in axismundi:world");
            assertEquals(expectedHoldY, player.getY(), 0.01,
                    "S5: Player holding Y must be set before login completes");

            ClientboundPlayerPositionPacket firstTeleport = null;
            for (Object msg : login.channel().outboundMessages()) {
                if (msg instanceof ClientboundPlayerPositionPacket pkt) {
                    firstTeleport = pkt;
                    break;
                }
            }
            assertNotNull(firstTeleport, "S5: Expected initial ClientboundPlayerPositionPacket on login");
            assertEquals(expectedHoldY, firstTeleport.getY(), 0.01,
                    "S5: Initial teleport packet Y must match holding Y (" + expectedHoldY + "), not raw Y=64");
            assertZeroFullPromotions(server, sourceFullLoads, "immediately after first login");

            // Wait for arriveWhenReady to finish landing the player.
            final ServerPlayer initialPlayer = player;
            waitUntil(server, () -> initialPlayer.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000,
                    "arriveWhenReady must complete and tag player with axismundi.arrived");
            assertEquals(AxisWorlds.WORLD, player.level().dimension());
            assertTrue(player.getY() >= AxisBands.OVERWORLD_MIN_Y && player.getY() <= AxisBands.OVERWORLD_MAX_Y + 32,
                    "Player must land in Overworld band, got Y=" + player.getY());
            assertZeroFullPromotions(server, sourceFullLoads, "after first arrival");

            // ---- 5. S8: Live post-processing & scheduled block/fluid ticks with an asserted ticking carrier ----
            int fixCx = 18, fixCz = 18;
            int fixNativeSecY = 5; // native Y 80..95 -> Nether world Y -320..-305 (cubeY = -20, dy = -400)
            int fixCubeY = AxisBands.Band.NETHER.toWorldY(fixNativeSecY << 4) >> 4;
            int baseX = fixCx << 4;
            int baseZ = fixCz << 4;
            int baseWorldY = fixCubeY << 4;
            int baseNativeY = fixNativeSecY << 4;

            s8FencePos = new BlockPos(baseX + 4, baseWorldY + 8, baseZ + 4);
            BlockPos s8NeighborFencePos = s8FencePos.east();
            s8LampPos = new BlockPos(baseX + 8, baseWorldY + 8, baseZ + 8);
            BlockPos s8WaterSrcPos = new BlockPos(baseX + 12, baseWorldY + 8, baseZ + 12);
            s8WaterFlowPos = s8WaterSrcPos.east();

            SourceColumnSnapshot s8Fixture = buildS8FixtureSnapshot(
                    axis, fixCx, fixCz, fixNativeSecY,
                    new BlockPos(baseX + 4, baseNativeY + 8, baseZ + 4),
                    new BlockPos(baseX + 8, baseNativeY + 8, baseZ + 8),
                    new BlockPos(baseX + 12, baseNativeY + 8, baseZ + 12));
            extractor.seedCachedSnapshot(s8Fixture);
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dz == 0) continue;
                    extractor.seedCachedSnapshot(buildEmptyNetherSnapshot(axis, fixCx + dx, fixCz + dz));
                }
            }

            // Verify raw generate() output BEFORE live CubeExtras applyExtras().
            CubeExtras rawExtras = new CubeExtras();
            LevelChunkSection rawSection = gen.generate(fixCx, fixCubeY, fixCz, new ArrayList<>(), new ArrayList<>(), rawExtras);
            assertFalse(rawSection.getBlockState(4, 8, 4).getValue(FenceBlock.EAST),
                    "S8 raw fixture fence must start unconnected (EAST=false)");
            assertTrue(rawSection.getBlockState(8, 8, 8).getValue(RedstoneLampBlock.LIT),
                    "S8 raw fixture redstone lamp must start LIT=true");
            assertTrue(rawSection.getBlockState(13, 8, 12).isAir(),
                    "S8 raw fixture water flow target must start AIR");
            assertEquals(1, rawExtras.postProcess().size(), "S8 raw fixture must carry 1 post-processing mark");
            assertEquals(1, rawExtras.blockTicks().size(), "S8 raw fixture must carry 1 translated block tick");
            assertEquals(1, rawExtras.fluidTicks().size(), "S8 raw fixture must carry 1 translated fluid tick");
            assertEquals(s8LampPos, rawExtras.blockTicks().get(0).pos(),
                    "S8 block tick Y must be translated by dy=-400 into Nether band");
            assertEquals(s8WaterSrcPos, rawExtras.fluidTicks().get(0).pos(),
                    "S8 fluid tick Y must be translated by dy=-400 into Nether band");

            // Move the logged-in player to (fixCx, fixCubeY, fixCz) so the carrier chunk ticks naturally,
            // and pin the 3x3x3 neighborhood so ServerCubeWorld.applyExtras() sees all 26 neighbors + ticking carrier.
            final ServerPlayer activePlayer = player;
            onServer(server, () -> {
                activePlayer.getAbilities().invulnerable = true;
                activePlayer.setNoGravity(true);
                activePlayer.moveTo(baseX + 8.5, baseWorldY + 10.0, baseZ + 8.5, 0.0F, 0.0F);
                axis.getChunkSource().move(activePlayer);
            });
            Object pinToken = new Object();
            AxisReadiness.pinBox(axis, pinToken,
                    fixCx - 1, fixCx + 1, fixCubeY - 1, fixCubeY + 1, fixCz - 1, fixCz + 1)
                    .get(60, TimeUnit.SECONDS);

            long carrierLong = ChunkPos.asLong(fixCx, fixCz);
            waitUntil(server, () -> axis.areEntitiesLoaded(carrierLong) && axis.getChunkSource().isPositionTicking(carrierLong),
                    30_000, "S8 carrier chunk must load entities and tick");
            assertTrue(onServerGet(server, () ->
                    axis.areEntitiesLoaded(carrierLong) && axis.getChunkSource().isPositionTicking(carrierLong)),
                    "S8 carrier chunk must be ticking");

            ServerCubeWorld cubes = assertInstanceOf(ServerCubeWorld.class, CubicLevel.of(axis));
            assertTrue(cubes.leased(CubeKey.pack(fixCx, fixCubeY, fixCz)), "Pinned cube must hold PR 0 CubeLease");

            // Wait for CubeExtras post-processing + scheduled block & fluid ticks to settle live.
            final BlockPos fenceCheck = s8FencePos;
            final BlockPos lampCheck = s8LampPos;
            final BlockPos flowCheck = s8WaterFlowPos;
            waitUntil(server, () -> {
                BlockState fence = axis.getBlockState(fenceCheck);
                BlockState lamp = axis.getBlockState(lampCheck);
                return fence.is(Blocks.OAK_FENCE) && fence.getValue(FenceBlock.EAST)
                        && lamp.is(Blocks.REDSTONE_LAMP) && !lamp.getValue(RedstoneLampBlock.LIT)
                        && !axis.getFluidState(flowCheck).isEmpty();
            }, 30_000, "S8 live post-processing (fence EAST=true) and scheduled ticks (lamp LIT=false, water flow) must apply");

            assertTrue(onServerGet(server, () -> axis.getBlockState(fenceCheck).getValue(FenceBlock.EAST)),
                    "S8 live post-processing must connect fence EAST=true");
            assertFalse(onServerGet(server, () -> axis.getBlockState(lampCheck).getValue(RedstoneLampBlock.LIT)),
                    "S8 live scheduled block tick must turn redstone lamp LIT=false");
            assertFalse(onServerGet(server, () -> axis.getFluidState(flowCheck).isEmpty()),
                    "S8 live scheduled fluid tick must spread water to adjacent block");

            AxisReadiness.unpin(axis, pinToken);
            tickServer(server, 2);
            assertFalse(cubes.leased(CubeKey.pack(fixCx, fixCubeY, fixCz)), "Unpinned cube must release PR 0 CubeLease");
            assertZeroFullPromotions(server, sourceFullLoads, "after S8 live post-process & scheduled ticks");

            // Place a marker block in axismundi:world to assert persistence across reload.
            editedPos = new BlockPos(4, 80, 4);
            onServer(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, editedPos, 1);
                axis.setBlockAndUpdate(editedPos, Blocks.GOLD_BLOCK.defaultBlockState());
            });
            assertEquals(Blocks.GOLD_BLOCK, onServerGet(server, () -> axis.getBlockState(editedPos).getBlock()));

            // ---- 6. S6, S7 & S9: Real PlayerList.respawn through installed hooks ----
            // S6: Saved spawn in hidden source dimension (minecraft:the_nether) must be rejected BEFORE getBlockState
            //     and fall back to axismundi:world with ZERO source FULL conversions.
            ServerPlayer pRef = player;
            onServer(server, () -> pRef.setRespawnPosition(Level.NETHER, new BlockPos(10, 64, 10), 0.0F, true, false));
            player = onServerGet(server, () -> server.getPlayerList().respawn(pRef, false, Entity.RemovalReason.KILLED));
            assertEquals(AxisWorlds.WORLD, player.level().dimension(),
                    "S6: Hidden source dimension respawn must fall back to axismundi:world");
            assertTrue(player.getY() >= AxisBands.OVERWORLD_MIN_Y && player.getY() <= AxisBands.OVERWORLD_MAX_Y + 32,
                    "S6: Fallback respawn must land in Overworld band, got Y=" + player.getY());
            assertZeroFullPromotions(server, sourceFullLoads, "after S6 hidden-dimension PlayerList.respawn");

            // Default fallback respawn via PlayerList.respawn.
            ServerPlayer pDefault = player;
            onServer(server, () -> pDefault.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false));
            player = onServerGet(server, () -> server.getPlayerList().respawn(pDefault, false, Entity.RemovalReason.KILLED));
            assertEquals(AxisWorlds.WORLD, player.level().dimension());

            // Bed respawn in Overworld band via PlayerList.respawn.
            BlockPos bedPos = new BlockPos(10, 78, 10);
            ServerPlayer pBed = player;
            onServer(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, bedPos, 1);
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        axis.setBlockAndUpdate(bedPos.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                        axis.setBlockAndUpdate(bedPos.offset(dx, 0, dz), Blocks.AIR.defaultBlockState());
                        axis.setBlockAndUpdate(bedPos.offset(dx, 1, dz), Blocks.AIR.defaultBlockState());
                    }
                }
                axis.setBlockAndUpdate(bedPos, Blocks.RED_BED.defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.NORTH)
                        .setValue(BedBlock.PART, BedPart.HEAD));
                axis.setBlockAndUpdate(bedPos.south(), Blocks.RED_BED.defaultBlockState()
                        .setValue(BedBlock.FACING, Direction.NORTH)
                        .setValue(BedBlock.PART, BedPart.FOOT));
                pBed.setRespawnPosition(AxisWorlds.WORLD, bedPos, 0.0F, false, false);
            });
            player = onServerGet(server, () -> server.getPlayerList().respawn(pBed, false, Entity.RemovalReason.KILLED));
            assertEquals(AxisWorlds.WORLD, player.level().dimension());
            assertTrue(player.position().distanceToSqr(bedPos.getX() + 0.5, bedPos.getY(), bedPos.getZ() + 0.5) < 16.0,
                    "Bed respawn via PlayerList.respawn must land beside bed, got " + player.position());

            // Charged respawn anchor in Nether band via PlayerList.respawn.
            BlockPos anchorPos = new BlockPos(10, -320, 10);
            ServerPlayer pAnchor = player;
            onServer(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, anchorPos, 1);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        axis.setBlockAndUpdate(anchorPos.offset(dx, -1, dz), Blocks.NETHERRACK.defaultBlockState());
                        axis.setBlockAndUpdate(anchorPos.offset(dx, 0, dz), Blocks.AIR.defaultBlockState());
                        axis.setBlockAndUpdate(anchorPos.offset(dx, 1, dz), Blocks.AIR.defaultBlockState());
                    }
                }
                axis.setBlockAndUpdate(anchorPos, Blocks.RESPAWN_ANCHOR.defaultBlockState()
                        .setValue(RespawnAnchorBlock.CHARGE, 4));
                pAnchor.setRespawnPosition(AxisWorlds.WORLD, anchorPos, 0.0F, false, false);
            });
            player = onServerGet(server, () -> server.getPlayerList().respawn(pAnchor, false, Entity.RemovalReason.KILLED));
            assertEquals(AxisWorlds.WORLD, player.level().dimension());
            assertTrue(player.position().distanceToSqr(anchorPos.getX() + 0.5, anchorPos.getY(), anchorPos.getZ() + 0.5) < 16.0,
                    "Anchor respawn via PlayerList.respawn must land beside charged anchor, got " + player.position());
            int remainingCharge = onServerGet(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, anchorPos, 0);
                return axis.getBlockState(anchorPos).getValue(RespawnAnchorBlock.CHARGE);
            });
            assertEquals(3, remainingCharge, "Respawn anchor charge must decrement on PlayerList.respawn");

            // S7: Tall solid build at spawn (320, 320) reaching the top of the loaded radius-1 cube box
            //     (unloaded VOID_AIR above) must NOT accept unloaded VOID_AIR as headroom; must land on a
            //     loaded safe spot near (320, 320) instead.
            int tallX = 320, tallZ = 320;
            int tallCx = tallX >> 4, tallCz = tallZ >> 4;
            int tallEstY = Math.max(gen.surfaceY(tallX, tallZ), gen.waterY(tallX, tallZ));
            int tallEstCy = tallEstY >> 4;
            int tallBoxMinY = (tallEstCy - 1) << 4;
            int tallBoxTopY = ((tallEstCy + 2) << 4) - 1;
            BlockPos origSpawn = axis.getSharedSpawnPos();
            float origSpawnAngle = axis.getSharedSpawnAngle();
            BlockPos tallSpawn = new BlockPos(tallX, 64, tallZ);
            ServerPlayer pTall = player;
            io.github.pirut.chunks3.CubeLease tallLease = onServerGet(server, () ->
                    cubes.lease(tallCx - 1, tallEstCy - 1, tallCz - 1, tallCx + 1, tallEstCy + 1, tallCz + 1));
            try {
                tallLease.ready().get(60, TimeUnit.SECONDS);
                onServer(server, () -> {
                    for (int y = tallBoxMinY; y <= tallBoxTopY; y++) {
                        axis.setBlockAndUpdate(new BlockPos(tallX, y, tallZ), Blocks.STONE.defaultBlockState());
                    }
                    // Ensure an adjacent loaded spot inside the radius-1 box is solid dry ground with open air above
                    // so synchronous fallback exercises the exact tall-pillar-at-box-top case even if seed terrain is ocean.
                    axis.setBlockAndUpdate(new BlockPos(tallX + 1, tallEstY, tallZ), Blocks.STONE.defaultBlockState());
                    axis.setBlockAndUpdate(new BlockPos(tallX + 1, tallEstY + 1, tallZ), Blocks.AIR.defaultBlockState());
                    axis.setBlockAndUpdate(new BlockPos(tallX + 1, tallEstY + 2, tallZ), Blocks.AIR.defaultBlockState());
                    // Confirm cube above the radius-1 loaded box is genuinely unloaded (returns VOID_AIR).
                    assertFalse(cubes.isLoaded(new BlockPos(tallX, tallBoxTopY + 1, tallZ)),
                            "S7 precondition: cube above radius-1 box must be unloaded");
                    axis.setDefaultSpawnPos(tallSpawn, 0.0F);
                    assertEquals(tallSpawn, axis.getSharedSpawnPos(),
                            "S7: setDefaultSpawnPos on axismundi:world must update shared spawn pos");
                    pTall.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false);
                });
                player = onServerGet(server, () -> server.getPlayerList().respawn(pTall, false, Entity.RemovalReason.KILLED));
                ServerPlayer landed = player;
                waitUntil(server, () -> !AxisRespawn.hasActiveHandoff(landed), 120_000, "S7: the respawn handoff to land");
                onServer(server, () -> {
                    BlockPos feet = landed.blockPosition();
                    BlockPos below = feet.below();
                    BlockPos head = feet.above();
                    assertTrue(Math.abs(feet.getX() - tallX) <= 16 && Math.abs(feet.getZ() - tallZ) <= 16,
                            "S7: Respawn must actually land near moved spawn (320, 320), got " + feet);
                    assertTrue(cubes.isLoaded(below) && cubes.isLoaded(feet) && cubes.isLoaded(head),
                            "S7: Fallback respawn must land strictly inside loaded cubes, got " + feet);
                    BlockState belowState = cubes.getBlockState(below);
                    BlockState feetState = cubes.getBlockState(feet);
                    BlockState headState = cubes.getBlockState(head);
                    assertFalse(belowState.isAir() || belowState.is(Blocks.VOID_AIR),
                            "S7: Support below respawn must be solid loaded block, got " + belowState);
                    assertFalse(feetState.is(Blocks.VOID_AIR) || feetState.blocksMotion(),
                            "S7: Feet block must be loaded open air/non-solid, got " + feetState);
                    assertFalse(headState.is(Blocks.VOID_AIR) || headState.blocksMotion(),
                            "S7: Head block must be loaded open air/non-solid, got " + headState);
                    assertFalse(feet.getX() == tallX && feet.getZ() == tallZ && feet.getY() >= tallBoxTopY + 1,
                            "S7: Must not accept unloaded VOID_AIR above tall pillar at " + feet);
                });
            } finally {
                onServer(server, () -> {
                    tallLease.close();
                    axis.setDefaultSpawnPos(origSpawn, origSpawnAngle);
                    assertEquals(origSpawn, axis.getSharedSpawnPos(),
                            "S7: Restoring original spawn pos on axismundi:world must take effect");
                });
            }

            // Clear respawn pos so disconnect saves clean state.
            ServerPlayer pFinal = player;
            onServer(server, () -> pFinal.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false));
            assertZeroFullPromotions(server, sourceFullLoads, "after S6/S7/S9 PlayerList.respawn checks");

            // Disconnect player so playerdata saves to disk.
            onServer(server, () -> server.getPlayerList().remove(pFinal));

            // ---- 7. Single-column cold/warm benchmarks (measured & reported, NOT asserted) ----
            runBenchmarks(extractor);
            assertZeroFullPromotions(server, sourceFullLoads, "after benchmarks");
        } finally {
            server.stopAndJoin();
        }

        assertTrue(extractor.isClosed(), "SourceLayerExtractor must close on server stop (N3)");
        assertEquals(0, extractor.activeLeaseCount(), "Zero active level-34 leases may remain after stop (N2/N3)");
        assertEquals(0, extractor.totalHeldLeaseCount(), "Zero retained level-34 leases may remain after stop (N2/N3)");

        // ---- Boot 2: Reload the EXACT same world from disk ----
        AxisTestServer reloaded = AxisTestServer.boot(tempDir, WORLD_SEED);
        try {
            assertTrue(AxisWorlds.isAxis(reloaded), "Reloaded save must still be recognized as Axis Mundi");
            assertZeroFullPromotions(reloaded, sourceFullLoads, "after reload from disk");

            ServerLevel reloadedAxis = AxisWorlds.world(reloaded);
            assertNotNull(reloadedAxis);

            // Assert player edit persisted across reload.
            BlockPos marker = editedPos;
            BlockState persisted = onServerGet(reloaded, () -> {
                AxisReadiness.ensureLoadedSync(reloadedAxis, marker, 1);
                return reloadedAxis.getBlockState(marker);
            });
            assertEquals(Blocks.GOLD_BLOCK, persisted.getBlock(), "Edited cube block must persist across reload");

            // S8: Assert live post-processing & scheduled block/fluid tick results persisted across reload
            //     (without re-seeding the fixture snapshot!).
            BlockPos fenceAfter = s8FencePos;
            BlockPos lampAfter = s8LampPos;
            BlockPos flowAfter = s8WaterFlowPos;
            onServer(reloaded, () -> {
                AxisReadiness.ensureLoadedSync(reloadedAxis, fenceAfter, 1);
                BlockState fence = reloadedAxis.getBlockState(fenceAfter);
                BlockState lamp = reloadedAxis.getBlockState(lampAfter);
                assertTrue(fence.is(Blocks.OAK_FENCE) && fence.getValue(FenceBlock.EAST),
                        "S8: Post-processed fence (EAST=true) must persist across reload, got " + fence);
                assertTrue(lamp.is(Blocks.REDSTONE_LAMP) && !lamp.getValue(RedstoneLampBlock.LIT),
                        "S8: Scheduled block-tick result (lamp LIT=false) must persist across reload, got " + lamp);
                assertFalse(reloadedAxis.getFluidState(flowAfter).isEmpty(),
                        "S8: Scheduled fluid-tick result (water flow) must persist across reload");
            });

            // Reconnect the same player and verify zero source FULL promotions.
            ServerPlayer reconnected = loginMockPlayer(reloaded, PLAYER_UUID, "AxisTester");
            assertEquals(AxisWorlds.WORLD, reconnected.level().dimension(),
                    "Reconnecting player must stay in axismundi:world");
            assertTrue(reconnected.getTags().contains(AxisWorlds.ARRIVED_TAG),
                    "ARRIVED_TAG must persist across reconnect");
            tickServer(reloaded, 5);
            assertZeroFullPromotions(reloaded, sourceFullLoads, "after player reconnect on reloaded world");
        } finally {
            reloaded.stopAndJoin();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // S2, S4, S8, parity, structure, and benchmark helpers
    // ---------------------------------------------------------------------------------------------

    private static void verifyCallerOwnedFutureCancellation(SourceLayerExtractor extractor) throws Exception {
        // Part A: Cancelling one caller's future must NOT cancel another caller waiting on the same column.
        CompletableFuture<SourceColumnSnapshot> f1 = extractor.requestSnapshot(AxisBands.Band.NETHER, 12, 12);
        CompletableFuture<SourceColumnSnapshot> f2 = extractor.requestSnapshot(AxisBands.Band.NETHER, 12, 12);
        assertNotSame(f1, f2, "S4: requestSnapshot must return caller-owned futures");
        assertTrue(f1.cancel(true));
        assertTrue(f1.isCancelled());
        assertFalse(f2.isCancelled(), "S4: Cancelling one caller must not cancel a second caller on the same column");
        assertNotNull(f2.get(60, TimeUnit.SECONDS), "S4: Second caller must still receive snapshot");

        // Part B: Flood beyond MAX_ACTIVE_PER_LEVEL (8) so tail entries sit in demandQueue,
        // cancel the tail caller, then verify a subsequent request for that same column succeeds.
        List<CompletableFuture<SourceColumnSnapshot>> batch = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            batch.add(extractor.requestSnapshot(AxisBands.Band.END, 30 + i, 30));
        }
        CompletableFuture<SourceColumnSnapshot> tail = batch.get(11);
        tail.cancel(true);
        for (int i = 0; i < 11; i++) {
            assertNotNull(batch.get(i).get(60, TimeUnit.SECONDS));
        }
        SourceColumnSnapshot retry = extractor.getSnapshot(AxisBands.Band.END, 41, 30);
        assertNotNull(retry, "S4: Subsequent request for previously cancelled queued column must succeed");
    }

    private static SourceColumnSnapshot buildS8FixtureSnapshot(
            ServerLevel axis,
            int chunkX,
            int chunkZ,
            int nativeSecY,
            BlockPos nativeFencePos,
            BlockPos nativeLampPos,
            BlockPos nativeWaterPos) {
        Registry<Biome> biomes = axis.registryAccess().registryOrThrow(Registries.BIOME);
        Holder<Biome> wastes = biomes.getHolderOrThrow(Biomes.NETHER_WASTES);
        int sectionCount = 8; // Nether sections 0..7
        SourceColumnSnapshot.SectionCopy[] sections = new SourceColumnSnapshot.SectionCopy[sectionCount];
        short[][] postProcess = new short[sectionCount][];
        for (int i = 0; i < sectionCount; i++) {
            PalettedContainer<BlockState> states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
            PalettedContainer<Holder<Biome>> b = new PalettedContainer<>(
                    biomes.asHolderIdMap(), wastes, PalettedContainer.Strategy.SECTION_BIOMES);
            if (i == nativeSecY) {
                // Two adjacent fences starting unconnected (EAST=false, WEST=false); post-processing connects EAST=true.
                states.set(4, 8, 4, Blocks.OAK_FENCE.defaultBlockState());
                states.set(5, 8, 4, Blocks.OAK_FENCE.defaultBlockState());
                // Unpowered redstone lamp starting LIT=true; scheduled block tick turns LIT=false.
                states.set(8, 8, 8, Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, true));
                // Stone trough walled on W/N/S so water can ONLY spread east on its scheduled fluid tick.
                for (int dz = 11; dz <= 13; dz++) {
                    for (int dx = 11; dx <= 13; dx++) {
                        states.set(dx, 7, dz, Blocks.STONE.defaultBlockState());
                    }
                }
                states.set(11, 8, 12, Blocks.STONE.defaultBlockState());
                states.set(12, 8, 11, Blocks.STONE.defaultBlockState());
                states.set(12, 8, 13, Blocks.STONE.defaultBlockState());
                states.set(12, 8, 12, Blocks.WATER.defaultBlockState());
                postProcess[i] = new short[]{CubeExtras.pack(nativeFencePos)};
            } else {
                postProcess[i] = SourceColumnSnapshot.EMPTY_SHORTS;
            }
            sections[i] = new SourceColumnSnapshot.SectionCopy(states, b);
        }
        List<SavedTick<Block>> blockTicks = List.of(
                new SavedTick<>(Blocks.REDSTONE_LAMP, nativeLampPos, 1, TickPriority.NORMAL));
        List<SavedTick<Fluid>> fluidTicks = List.of(
                new SavedTick<>(Fluids.WATER, nativeWaterPos, 1, TickPriority.NORMAL));
        return new SourceColumnSnapshot(
                AxisBands.Band.NETHER, chunkX, chunkZ, 0, sections,
                List.of(), List.of(), blockTicks, fluidTicks, postProcess,
                Map.of(), Map.of(), null, null);
    }

    private static SourceColumnSnapshot buildEmptyNetherSnapshot(ServerLevel axis, int chunkX, int chunkZ) {
        Registry<Biome> biomes = axis.registryAccess().registryOrThrow(Registries.BIOME);
        Holder<Biome> wastes = biomes.getHolderOrThrow(Biomes.NETHER_WASTES);
        int sectionCount = 8;
        SourceColumnSnapshot.SectionCopy[] sections = new SourceColumnSnapshot.SectionCopy[sectionCount];
        short[][] postProcess = new short[sectionCount][];
        for (int i = 0; i < sectionCount; i++) {
            PalettedContainer<BlockState> states = new PalettedContainer<>(
                    Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
            PalettedContainer<Holder<Biome>> b = new PalettedContainer<>(
                    biomes.asHolderIdMap(), wastes, PalettedContainer.Strategy.SECTION_BIOMES);
            sections[i] = new SourceColumnSnapshot.SectionCopy(states, b);
            postProcess[i] = SourceColumnSnapshot.EMPTY_SHORTS;
        }
        return new SourceColumnSnapshot(
                AxisBands.Band.NETHER, chunkX, chunkZ, 0, sections,
                List.of(), List.of(), List.of(), List.of(), postProcess,
                Map.of(), Map.of(), null, null);
    }

    private static void verifyNetherBastionBruteHome(
            AxisTestServer server, AxisGenerator gen, ServerLevel srcNether) throws Exception {
        int[][] origins = {{0, 0}, {500, 0}, {-500, 0}, {0, 500}, {0, -500}};
        boolean foundTranslatedBrute = false;
        outer:
        for (int[] origin : origins) {
            BlockPos found = locateStructure(server, srcNether, BuiltinStructures.BASTION_REMNANT,
                    new BlockPos(origin[0], 64, origin[1]), 64);
            if (found == null) continue;
            int centerCx = found.getX() >> 4;
            int centerCz = found.getZ() >> 4;
            for (int radius = 0; radius <= 4; radius++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                        int cx = centerCx + dx;
                        int cz = centerCz + dz;
                        for (int cy = AxisBands.NETHER_MIN_CUBE_Y; cy <= AxisBands.NETHER_MAX_CUBE_Y; cy++) {
                            List<CompoundTag> ents = new ArrayList<>();
                            gen.generate(cx, cy, cz, new ArrayList<>(), ents, new CubeExtras());
                            for (CompoundTag ent : ents) {
                                if (!"minecraft:piglin_brute".equals(ent.getString("id"))) continue;
                                CompoundTag brain = ent.getCompound("Brain");
                                CompoundTag memories = brain.getCompound("memories");
                                if (!memories.contains("minecraft:home", Tag.TAG_COMPOUND)) continue;
                                CompoundTag homeVal = memories.getCompound("minecraft:home").getCompound("value");
                                assertEquals(AxisWorlds.WORLD.location().toString(), homeVal.getString("dimension"),
                                        "S2: Bastion brute home GlobalPos dimension must be axismundi:world");
                                int[] homePos = homeVal.getIntArray("pos");
                                assertEquals(3, homePos.length);
                                assertTrue(homePos[1] >= AxisBands.NETHER_MIN_Y && homePos[1] <= AxisBands.NETHER_MAX_Y,
                                        "S2: Bastion brute home GlobalPos Y must be shifted into Nether band, got " + homePos[1]);
                                foundTranslatedBrute = true;
                                AxisMundi.LOGGER.info("[AxisCoreTest] S2 verified bastion piglin_brute home=({}, {}, {}) dim={}",
                                        homePos[0], homePos[1], homePos[2], homeVal.getString("dimension"));
                                break outer;
                            }
                        }
                    }
                }
            }
        }
        assertTrue(foundTranslatedBrute, "S2: Expected at least one translated bastion piglin_brute with Brain.memories.minecraft:home");
    }

    private static void assertRawCopyParity(
            AxisTestServer server,
            AxisGenerator gen,
            AxisBands.Band band,
            ServerLevel sourceLevel,
            int cx,
            int cz,
            int[] seamStats) throws Exception {
        SourceColumnSnapshot snapshot = gen.extractor().getSnapshot(band, cx, cz);
        assertNotNull(snapshot, "Snapshot must succeed for " + band + " (" + cx + "," + cz + ")");

        int minCy = band.minY() >> 4;
        int maxCy = band.maxY() >> 4;
        LevelChunkSection[] axisSections = new LevelChunkSection[maxCy - minCy + 1];
        for (int cy = minCy; cy <= maxCy; cy++) {
            axisSections[cy - minCy] = gen.generate(cx, cy, cz, new ArrayList<>(), new ArrayList<>(), new CubeExtras());
        }

        // Read the real vanilla source ProtoChunk directly at ChunkStatus.FEATURES (level 34, never FULL).
        ChunkAccess sourceProto = onServerGet(server, () -> sourceLevel.getChunk(cx, cz, ChunkStatus.FEATURES, true));
        assertNotNull(sourceProto, "Must read real vanilla source ProtoChunk at FEATURES for " + band + " (" + cx + "," + cz + ")");
        assertTrue(sourceProto.getPersistedStatus().isOrAfter(ChunkStatus.FEATURES),
                "Vanilla source chunk must be at FEATURES");

        for (int cy = minCy; cy <= maxCy; cy++) {
            LevelChunkSection axisSec = axisSections[cy - minCy];
            int nativeSecY = band.toNativeSectionY(cy);
            int secIdx = sourceProto.getSectionIndexFromSectionY(nativeSecY);
            LevelChunkSection vanillaSec = sourceProto.getSection(secIdx);

            // 1. Exact 4x4x4 biome parity (all 64 quarters).
            for (int by = 0; by < 4; by++) {
                for (int bz = 0; bz < 4; bz++) {
                    for (int bx = 0; bx < 4; bx++) {
                        Holder<Biome> expectedBiome = vanillaSec.getNoiseBiome(bx, by, bz);
                        Holder<Biome> actualBiome = axisSec.getNoiseBiome(bx, by, bz);
                        assertEquals(expectedBiome, actualBiome,
                                band + " biome mismatch at chunk (" + cx + "," + cz + ") cubeY=" + cy
                                        + " q=(" + bx + "," + by + "," + bz + ")");
                    }
                }
            }

            // 2. Exact 16x16x16 block-state parity outside asserted seam bedrock substitutions.
            int baseWorldY = cy << 4;
            for (int ly = 0; ly < 16; ly++) {
                int worldY = baseWorldY + ly;
                boolean netherRoofSeam = band == AxisBands.Band.NETHER && AxisBands.isNetherRoofSeamY(worldY);
                boolean owFloorSeam = band == AxisBands.Band.OVERWORLD && AxisBands.isOverworldFloorSeamY(worldY);
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState expected = vanillaSec.getBlockState(lx, ly, lz);
                        BlockState actual = axisSec.getBlockState(lx, ly, lz);
                        if (netherRoofSeam && expected.is(Blocks.BEDROCK)) {
                            Holder<Biome> biome = vanillaSec.getNoiseBiome(lx >> 2, ly >> 2, lz >> 2);
                            BlockState expectedSub = biome.is(Biomes.BASALT_DELTAS)
                                    ? Blocks.BASALT.defaultBlockState()
                                    : Blocks.NETHERRACK.defaultBlockState();
                            assertEquals(expectedSub, actual,
                                    "Nether roof seam bedrock mismatch at (" + ((cx << 4) + lx) + "," + worldY + "," + ((cz << 4) + lz) + ")");
                            seamStats[0]++;
                        } else if (owFloorSeam && expected.is(Blocks.BEDROCK)) {
                            assertEquals(Blocks.DEEPSLATE.defaultBlockState(), actual,
                                    "Overworld floor seam bedrock mismatch at (" + ((cx << 4) + lx) + "," + worldY + "," + ((cz << 4) + lz) + ")");
                            seamStats[1]++;
                        } else {
                            assertEquals(expected, actual,
                                    band + " block mismatch at (" + ((cx << 4) + lx) + "," + worldY + "," + ((cz << 4) + lz) + ")");
                        }
                    }
                }
            }
        }
    }

    private static void verifyNetherFortressSpawner(
            AxisTestServer server, AxisGenerator gen, ServerLevel srcNether) throws Exception {
        BlockPos found = locateStructure(server, srcNether, BuiltinStructures.FORTRESS, BlockPos.ZERO, 64);
        assertNotNull(found, "Should locate a vanilla Nether fortress within 64 chunks");
        int centerCx = found.getX() >> 4;
        int centerCz = found.getZ() >> 4;
        boolean foundBlazeSpawner = false;
        outer:
        for (int radius = 0; radius <= 5; radius++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    int cx = centerCx + dx;
                    int cz = centerCz + dz;
                    for (int cy = AxisBands.NETHER_MIN_CUBE_Y; cy <= AxisBands.NETHER_MAX_CUBE_Y; cy++) {
                        List<CompoundTag> bes = new ArrayList<>();
                        gen.generate(cx, cy, cz, bes, new ArrayList<>(), new CubeExtras());
                        for (CompoundTag be : bes) {
                            if ("minecraft:mob_spawner".equals(be.getString("id"))) {
                                int y = be.getInt("y");
                                assertTrue(y >= AxisBands.NETHER_MIN_Y && y <= AxisBands.NETHER_MAX_Y,
                                        "Fortress spawner Y must be shifted into Nether band, got " + y);
                                foundBlazeSpawner = true;
                                AxisMundi.LOGGER.info("[AxisCoreTest] Found translated Nether fortress spawner at ({}, {}, {})",
                                        be.getInt("x"), y, be.getInt("z"));
                                break outer;
                            }
                        }
                    }
                }
            }
        }
        assertTrue(foundBlazeSpawner, "Expected at least one translated Nether fortress mob_spawner BE near " + found);
    }

    private static void verifyEndCityElytraFrame(
            AxisTestServer server, AxisGenerator gen, ServerLevel srcEnd) throws Exception {
        int[][] origins = {{1200, 0}, {0, 1200}, {-1200, 0}, {0, -1200}, {1600, 1600}, {-1600, 1600}};
        boolean foundElytraFrame = false;
        outer:
        for (int[] origin : origins) {
            BlockPos found = locateStructure(server, srcEnd, BuiltinStructures.END_CITY, new BlockPos(origin[0], 64, origin[1]), 80);
            if (found == null) continue;
            int centerCx = found.getX() >> 4;
            int centerCz = found.getZ() >> 4;
            for (int radius = 0; radius <= 5; radius++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                        int cx = centerCx + dx;
                        int cz = centerCz + dz;
                        for (int cy = AxisBands.END_MIN_CUBE_Y; cy <= AxisBands.END_MAX_CUBE_Y; cy++) {
                            List<CompoundTag> ents = new ArrayList<>();
                            gen.generate(cx, cy, cz, new ArrayList<>(), ents, new CubeExtras());
                            for (CompoundTag ent : ents) {
                                if ("minecraft:item_frame".equals(ent.getString("id"))
                                        && ent.contains("Item", Tag.TAG_COMPOUND)
                                        && "minecraft:elytra".equals(ent.getCompound("Item").getString("id"))) {
                                    ListTag pos = ent.getList("Pos", Tag.TAG_DOUBLE);
                                    double posY = pos.getDouble(1);
                                    int tileY = ent.getInt("TileY");
                                    assertTrue(posY >= AxisBands.END_MIN_Y && posY <= AxisBands.END_MAX_Y,
                                            "Elytra ItemFrame Pos[1] must be shifted to End band, got " + posY);
                                    assertTrue(tileY >= AxisBands.END_MIN_Y && tileY <= AxisBands.END_MAX_Y,
                                            "Elytra ItemFrame TileY must be shifted to End band, got " + tileY);
                                    foundElytraFrame = true;
                                    AxisMundi.LOGGER.info("[AxisCoreTest] Found translated End city elytra ItemFrame at Pos[1]={}, TileY={}",
                                            posY, tileY);
                                    break outer;
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(foundElytraFrame, "Expected at least one translated End city elytra ItemFrame entity");
    }

    private static void verifyEndGatewayBlockEntity(
            AxisTestServer server, AxisGenerator gen, ServerLevel srcEnd) {
        boolean foundGateway = false;
        int checked = 0;
        var endBiomeSource = srcEnd.getChunkSource().getGenerator().getBiomeSource();
        var endSampler = srcEnd.getChunkSource().randomState().sampler();
        outer:
        for (int cz = 106; cz < 220; cz++) {
            for (int cx = 200; cx < 220; cx++) {
                Holder<Biome> b = endBiomeSource.getNoiseBiome((cx << 2) + 2, 16, (cz << 2) + 2, endSampler);
                if (!b.is(Biomes.END_HIGHLANDS)) continue;
                SourceColumnSnapshot snap = gen.extractor().getSnapshot(AxisBands.Band.END, cx, cz);
                checked++;
                if (snap == null || snap.blockEntities().isEmpty()) continue;
                for (int cy = AxisBands.END_MIN_CUBE_Y; cy <= AxisBands.END_MAX_CUBE_Y; cy++) {
                    List<CompoundTag> bes = new ArrayList<>();
                    gen.generate(cx, cy, cz, bes, new ArrayList<>(), new CubeExtras());
                    for (CompoundTag be : bes) {
                        if ("minecraft:end_gateway".equals(be.getString("id"))) {
                            int y = be.getInt("y");
                            assertTrue(y >= AxisBands.END_MIN_Y && y <= AxisBands.END_MAX_Y,
                                    "End gateway BE y must be shifted to End band, got " + y);
                            if (be.contains("exit_portal", Tag.TAG_INT_ARRAY)) {
                                int[] exit = be.getIntArray("exit_portal");
                                assertEquals(3, exit.length);
                                assertTrue(exit[1] >= AxisBands.END_MIN_Y && exit[1] <= AxisBands.END_MAX_Y,
                                        "End gateway exit_portal[1] must be shifted once to End band, got " + exit[1]);
                            }
                            foundGateway = true;
                            AxisMundi.LOGGER.info("[AxisCoreTest] Found translated outer End gateway BE at ({}, {}, {}) after {} chunks",
                                    be.getInt("x"), y, be.getInt("z"), checked);
                            break outer;
                        }
                    }
                }
                if (checked >= 1600) break outer;
            }
        }
        assertTrue(foundGateway, "Expected at least one translated outer End gateway BE in outer End scan");
    }

    private static BlockPos locateStructure(
            AxisTestServer server, ServerLevel level, ResourceKey<Structure> key, BlockPos origin, int radius) throws Exception {
        return onServerGet(server, () -> {
            Registry<Structure> registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            Optional<Holder.Reference<Structure>> holder = registry.getHolder(key);
            if (holder.isEmpty()) return null;
            Pair<BlockPos, Holder<Structure>> pair = level.getChunkSource().getGenerator()
                    .findNearestMapStructure(level, HolderSet.direct(holder.get()), origin, radius, false);
            return pair != null ? pair.getFirst() : null;
        });
    }

    private static void assertZeroFullPromotions(
            AxisTestServer server,
            Map<ResourceKey<Level>, AtomicInteger> sourceFullLoads,
            String phase) {
        for (ServerLevel src : new ServerLevel[]{
                AxisWorlds.sourceOverworld(server),
                AxisWorlds.sourceNether(server),
                AxisWorlds.sourceEnd(server)}) {
            assertNotNull(src);
            int fullCount = sourceFullLoads.getOrDefault(src.dimension(), new AtomicInteger(0)).get();
            assertEquals(0, fullCount,
                    "S9: Hidden source " + src.dimension().location() + " must have ZERO FULL (ChunkEvent.Load) conversions " + phase);
            assertEquals(0, src.getChunkSource().getTickingGenerated(),
                    "Hidden source " + src.dimension().location() + " must have ZERO ticking FULL promotions " + phase);
            assertTrue(src.players().isEmpty(),
                    "Hidden source " + src.dimension().location() + " must have ZERO players " + phase);
        }
    }

    private static void runBenchmarks(SourceLayerExtractor extractor) {
        int benchCx = 25, benchCz = 25;
        for (AxisBands.Band band : new AxisBands.Band[]{AxisBands.Band.NETHER, AxisBands.Band.OVERWORLD, AxisBands.Band.END}) {
            long t0 = System.nanoTime();
            SourceColumnSnapshot cold = extractor.getSnapshot(band, benchCx, benchCz);
            long coldNs = System.nanoTime() - t0;
            assertNotNull(cold);

            long t1 = System.nanoTime();
            SourceColumnSnapshot warm = extractor.getSnapshot(band, benchCx, benchCz);
            long warmNs = System.nanoTime() - t1;
            assertSame(cold, warm);

            AxisMundi.LOGGER.info(
                    "[AxisCoreBenchmark] band={} cold={}ms warm={}us",
                    band,
                    String.format("%.2f", coldNs / 1_000_000.0),
                    String.format("%.2f", warmNs / 1_000.0));
        }
    }
}
