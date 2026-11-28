package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.yggdrasil.ServicesKeySet;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.axismundi.gen.SourceLayerExtractor;
import io.github.pirut.axismundi.mixin.ChunkMapInvoker;
import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.SkylightPolicy;
import io.github.pirut.chunks3.gen.CubeExtras;
import io.github.pirut.chunks3.net.CubePayloads;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.server.level.ClientInformation;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.net.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import net.minecraft.SystemReport;
import net.minecraft.Util;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.ChunkHolder;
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
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless Axis Mundi preset-boot integration tests covering PR 1 binding requirements:
 * <ul>
 *   <li>Preset registration, Chunks3 PR 0 SkylightPolicy & SpawnBands wiring, zero source FULL chunks on boot (S8/N5).</li>
 *   <li>Exact raw block-state and biome parity vs vanilla source chunks across Nether, Overworld, and End,
 *       including chunk borders and exact asserted PR 1 seam bedrock substitutions (N1, N2, N4, S2, S14, N11).</li>
 *   <li>Live post-processed output verified separately via {@link AxisReadiness} and PR 0 {@link CubeExtras} (S4, N6, S14).</li>
 *   <li>Structure entities & block entities: Nether fortress spawner, End city elytra ItemFrame, End gateway BE (S4, S7, S14).</li>
 *   <li>First login, arrival, explicit {@link AxisRespawn} (default, bed, anchor), clean shutdown, reload from disk,
 *       and player reconnect — all with zero FULL promotions in all three hidden source levels (N3, S8, N5, S14).</li>
 *   <li>Measured (unasserted) cold and warm column extraction benchmarks (S14).</li>
 * </ul>
 */
class AxisCoreIntegrationTest {
    private static final long WORLD_SEED = 424242L;
    private static final Services NO_SERVICES = new Services(null, ServicesKeySet.EMPTY, null, null);
    private static final UUID PLAYER_UUID = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void fullAxisCoreLifecycleParityStructuresLoginReloadAndBenchmarks(@TempDir Path tempDir) throws Exception {
        // ---- Boot 1: Fresh Axis Mundi preset world ----
        AxisTestServer server = AxisTestServer.boot(tempDir, WORLD_SEED);
        SourceLayerExtractor extractor;
        BlockPos editedPos;
        try {
            assertTrue(AxisWorlds.isAxis(server), "Server must recognize Axis Mundi preset");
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

            assertZeroFullPromotions(server, "after fresh preset boot");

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
            assertEquals(0, extractor.activeLeaseCount(), "All level-34 leases must be released after extraction");
            assertZeroFullPromotions(server, "after raw parity comparison across all 3 layers");

            // ---- 2. Live post-processed output verified separately via AxisReadiness + CubeExtras ----
            int liveCx = 0, liveCz = 0;
            int liveMinCy = 3, liveMaxCy = 5; // Overworld surface band around Y 48..95
            // Capture raw sections first.
            LevelChunkSection[] rawSections = new LevelChunkSection[liveMaxCy - liveMinCy + 1];
            for (int cy = liveMinCy; cy <= liveMaxCy; cy++) {
                rawSections[cy - liveMinCy] = gen.generate(liveCx, cy, liveCz, new ArrayList<>(), new ArrayList<>(), new CubeExtras());
            }
            // Load 3x3x3 around (liveCx, 4, liveCz) through live ServerCubeWorld via AxisReadiness.pinBox.
            Object pinToken = new Object();
            AxisReadiness.pinBox(axis, pinToken, liveCx - 1, liveCx + 1, liveMinCy - 1, liveMaxCy + 1, liveCz - 1, liveCz + 1)
                    .get(60, TimeUnit.SECONDS);
            // Tick server a few times so PR 0 CubeExtras post-processing & ticks run once neighbors are present.
            tickServer(server, 5);
            ServerCubeWorld cubes = assertInstanceOf(ServerCubeWorld.class, CubicLevel.of(axis));
            int liveCompared = 0;
            int livePostProcessDiffs = 0;
            for (int cy = liveMinCy; cy <= liveMaxCy; cy++) {
                Cube liveCube = cubes.cube(CubeKey.pack(liveCx, cy, liveCz));
                assertNotNull(liveCube, "Pinned cube must be loaded");
                assertTrue(cubes.leased(CubeKey.pack(liveCx, cy, liveCz)), "Pinned cube must hold PR 0 CubeLease");
                LevelChunkSection raw = rawSections[cy - liveMinCy];
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            liveCompared++;
                            if (!raw.getBlockState(x, y, z).equals(liveCube.section.getBlockState(x, y, z))) {
                                livePostProcessDiffs++;
                            }
                        }
                    }
                }
            }
            assertEquals(3 * 4096, liveCompared);
            AxisMundi.LOGGER.info("[AxisCoreTest] Live post-processed comparison: {} blocks checked, {} post-processed diffs",
                    liveCompared, livePostProcessDiffs);
            AxisReadiness.unpin(axis, pinToken);
            tickServer(server, 2);
            assertFalse(cubes.leased(CubeKey.pack(liveCx, 4, liveCz)), "Unpinned cube must release PR 0 CubeLease");

            // Place a marker block in axismundi:world to assert persistence across reload.
            editedPos = new BlockPos(4, 80, 4);
            onServer(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, editedPos, 1);
                axis.setBlockAndUpdate(editedPos, Blocks.GOLD_BLOCK.defaultBlockState());
            });
            assertEquals(Blocks.GOLD_BLOCK, onServerGet(server, () -> axis.getBlockState(editedPos).getBlock()));

            // ---- 3. Structure BEs & Entities: Nether fortress spawner, End city elytra frame, End gateway BE ----
            verifyNetherFortressSpawner(server, gen, srcNether);
            verifyEndCityElytraFrame(server, gen, srcEnd);
            verifyEndGatewayBlockEntity(server, gen, srcEnd);
            assertZeroFullPromotions(server, "after structure verification");

            // ---- 4. First login, arrival, explicit AxisRespawn (default, bed, anchor) ----
            ServerPlayer player = loginMockPlayer(server, PLAYER_UUID, "AxisTester");
            assertEquals(AxisWorlds.WORLD, player.level().dimension(),
                    "First login must place player directly in axismundi:world");
            assertZeroFullPromotions(server, "immediately after first login");

            // Wait for arriveWhenReady to finish landing the player.
            waitUntil(server, () -> player.getTags().contains(AxisWorlds.ARRIVED_TAG), 120_000,
                    "arriveWhenReady must complete and tag player with axismundi.arrived");
            assertEquals(AxisWorlds.WORLD, player.level().dimension());
            assertTrue(player.getY() >= AxisBands.OVERWORLD_MIN_Y && player.getY() <= AxisBands.OVERWORLD_MAX_Y + 32,
                    "Player must land in Overworld band, got Y=" + player.getY());
            assertZeroFullPromotions(server, "after first arrival");

            // Test explicit AxisRespawn: fallback to Axis spawn.
            DimensionTransition fallbackRespawn = onServerGet(server, () ->
                    AxisRespawn.resolve(player, false, DimensionTransition.DO_NOTHING));
            assertEquals(AxisWorlds.WORLD, fallbackRespawn.newLevel().dimension());

            // Test explicit AxisRespawn: bed in Overworld band of axismundi:world.
            BlockPos bedPos = new BlockPos(10, 78, 10);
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
                player.setRespawnPosition(AxisWorlds.WORLD, bedPos, 0.0F, false, false);
            });
            DimensionTransition bedRespawn = onServerGet(server, () ->
                    AxisRespawn.resolve(player, false, DimensionTransition.DO_NOTHING));
            assertEquals(AxisWorlds.WORLD, bedRespawn.newLevel().dimension());
            assertTrue(bedRespawn.pos().distanceToSqr(bedPos.getX() + 0.5, bedPos.getY(), bedPos.getZ() + 0.5) < 16.0,
                    "Bed respawn in Overworld band must land beside bed, got " + bedRespawn.pos());

            // Test explicit AxisRespawn: charged respawn anchor in Nether band of axismundi:world.
            BlockPos anchorPos = new BlockPos(10, -320, 10);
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
                player.setRespawnPosition(AxisWorlds.WORLD, anchorPos, 0.0F, false, false);
            });
            DimensionTransition anchorRespawn = onServerGet(server, () ->
                    AxisRespawn.resolve(player, false, DimensionTransition.DO_NOTHING));
            assertEquals(AxisWorlds.WORLD, anchorRespawn.newLevel().dimension());
            assertTrue(anchorRespawn.pos().distanceToSqr(anchorPos.getX() + 0.5, anchorPos.getY(), anchorPos.getZ() + 0.5) < 16.0,
                    "Anchor respawn in Nether band must land beside charged anchor, got " + anchorRespawn.pos());
            int remainingCharge = onServerGet(server, () -> {
                AxisReadiness.ensureLoadedSync(axis, anchorPos, 0);
                return axis.getBlockState(anchorPos).getValue(RespawnAnchorBlock.CHARGE);
            });
            assertEquals(3, remainingCharge, "Respawn anchor charge must decrement on respawn");
            // Clear respawn pos so disconnect saves clean state.
            onServer(server, () -> player.setRespawnPosition(AxisWorlds.WORLD, null, 0.0F, false, false));

            assertZeroFullPromotions(server, "after AxisRespawn checks");

            // Disconnect player so playerdata saves to disk.
            onServer(server, () -> server.getPlayerList().remove(player));

            // ---- 5. Benchmarks (measured & reported, NOT asserted) ----
            runBenchmarks(extractor);
            assertZeroFullPromotions(server, "after benchmarks");
        } finally {
            server.stopAndJoin();
        }

        assertTrue(extractor.isClosed(), "SourceLayerExtractor must close on server stop (N3)");
        assertEquals(0, extractor.activeLeaseCount(), "Zero level-34 leases may remain after stop (N2/N3)");

        // ---- Boot 2: Reload the EXACT same world from disk ----
        AxisTestServer reloaded = AxisTestServer.boot(tempDir, WORLD_SEED);
        try {
            assertTrue(AxisWorlds.isAxis(reloaded), "Reloaded save must still be recognized as Axis Mundi");
            assertZeroFullPromotions(reloaded, "after reload from disk");

            ServerLevel reloadedAxis = AxisWorlds.world(reloaded);
            assertNotNull(reloadedAxis);
            BlockPos marker = editedPos;
            BlockState persisted = onServerGet(reloaded, () -> {
                AxisReadiness.ensureLoadedSync(reloadedAxis, marker, 1);
                return reloadedAxis.getBlockState(marker);
            });
            assertEquals(Blocks.GOLD_BLOCK, persisted.getBlock(), "Edited cube block must persist across reload");

            // Reconnect the same player and verify zero source FULL promotions.
            ServerPlayer reconnected = loginMockPlayer(reloaded, PLAYER_UUID, "AxisTester");
            assertEquals(AxisWorlds.WORLD, reconnected.level().dimension(),
                    "Reconnecting player must stay in axismundi:world");
            assertTrue(reconnected.getTags().contains(AxisWorlds.ARRIVED_TAG),
                    "ARRIVED_TAG must persist across reconnect");
            tickServer(reloaded, 5);
            assertZeroFullPromotions(reloaded, "after player reconnect on reloaded world");
        } finally {
            reloaded.stopAndJoin();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Parity, structure, login, and benchmark helpers
    // ---------------------------------------------------------------------------------------------

    private static void assertRawCopyParity(
            AxisTestServer server,
            AxisGenerator gen,
            AxisBands.Band band,
            ServerLevel sourceLevel,
            int cx,
            int cz,
            int[] seamStats) throws Exception {
        // Trigger Axis extraction (which runs the 9-lease level-34 FEATURES barrier).
        SourceColumnSnapshot snapshot = gen.extractor().getSnapshot(band, cx, cz);
        assertNotNull(snapshot, "Snapshot must succeed for " + band + " (" + cx + "," + cz + ")");

        // Read the vanilla source ProtoChunk on the server thread for direct block/biome comparison.
        // We fetch it via our own extractor's underlying source chunk (which is still loaded or on disk at FEATURES).
        // To guarantee we read the exact source chunk at FEATURES without ever promoting it to FULL,
        // compare every cube produced by AxisGenerator against the ProtoChunk directly on server thread.
        int minCy = band.minY() >> 4;
        int maxCy = band.maxY() >> 4;
        LevelChunkSection[] axisSections = new LevelChunkSection[maxCy - minCy + 1];
        for (int cy = minCy; cy <= maxCy; cy++) {
            axisSections[cy - minCy] = gen.generate(cx, cy, cz, new ArrayList<>(), new ArrayList<>(), new CubeExtras());
        }

        // Compare against vanilla source ProtoChunk (using snapshot-verified source chunk if still visible,
        // or re-acquiring at level-34 FEATURES via extractor which guarantees zero FULL promotion).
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
        // Scan a 7x7 chunk area around the fortress start for its Blaze spawner room.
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
        // Search outer End cities until we find one with a ship (elytra ItemFrame).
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
        // Outer End return gateways generate in End Highlands with RarityFilter(700).
        // Scan outer End chunks (distance > 1000 blocks) deterministically until one generates an end_gateway BE.
        boolean foundGateway = false;
        int checked = 0;
        var endBiomeSource = srcEnd.getChunkSource().getGenerator().getBiomeSource();
        var endSampler = srcEnd.getChunkSource().randomState().sampler();
        outer:
        // For seed 424242L, an outer End return gateway generates in End Highlands around chunk (202, 108).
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

    private static ServerPlayer loginMockPlayer(AxisTestServer server, UUID uuid, String name) throws Exception {
        return onServerGet(server, () -> {
            CommonListenerCookie cookie = new CommonListenerCookie(
                    new GameProfile(uuid, name), 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
            ServerPlayer player = server.getPlayerList().getPlayerForLogin(cookie.gameProfile(), cookie.clientInformation());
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
            server.getPlayerList().placeNewPlayer(connection, player, cookie);
            return player;
        });
    }

    private static void assertZeroFullPromotions(AxisTestServer server, String phase) {
        for (ServerLevel src : new ServerLevel[]{
                AxisWorlds.sourceOverworld(server),
                AxisWorlds.sourceNether(server),
                AxisWorlds.sourceEnd(server)}) {
            assertNotNull(src);
            assertEquals(0, src.getChunkSource().getTickingGenerated(),
                    "Hidden source " + src.dimension().location() + " must have ZERO FULL promotions " + phase);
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

    private static void onServer(AxisTestServer server, Runnable action) throws Exception {
        CompletableFuture<Void> f = new CompletableFuture<>();
        server.execute(() -> {
            try {
                action.run();
                f.complete(null);
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        f.get(60, TimeUnit.SECONDS);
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
        return f.get(60, TimeUnit.SECONDS);
    }

    private static void tickServer(AxisTestServer server, int ticks) throws Exception {
        int start = server.getTickCount();
        long deadline = System.currentTimeMillis() + 60_000;
        while (server.getTickCount() < start + ticks) {
            if (System.currentTimeMillis() > deadline) {
                fail("Timed out waiting for " + ticks + " server ticks");
            }
            Thread.sleep(20);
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

    // ---------------------------------------------------------------------------------------------
    // Minimal headless MinecraftServer booting the Axis Mundi preset (fresh or reload)
    // ---------------------------------------------------------------------------------------------

    private static final class AxisTestServer extends MinecraftServer {
        private final LocalSampleLogger sampleLogger = new LocalSampleLogger(4);
        private final LevelStorageSource.LevelStorageAccess access;
        private volatile boolean ready;

        static AxisTestServer boot(Path saveRoot, long seed) throws Exception {
            LevelStorageSource source = LevelStorageSource.createDefault(saveRoot);
            LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess("axis-core-test");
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
                            return new WorldLoader.DataLoadOutput<>(
                                    loaded.worldData(), loaded.dimensions().dimensionsRegistryAccess());
                        }
                        GameRules rules = new GameRules();
                        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                        LevelSettings settings = new LevelSettings(
                                "Axis Core Test", GameType.SURVIVAL, false, Difficulty.NORMAL, true, rules, context.dataConfiguration());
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
