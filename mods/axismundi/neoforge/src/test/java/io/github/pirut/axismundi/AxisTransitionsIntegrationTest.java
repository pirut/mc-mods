package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import io.github.pirut.axismundi.gen.AxisGenerator;
import io.github.pirut.axismundi.gen.AxisTransitions;
import io.github.pirut.axismundi.gen.SourceColumnSnapshot;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.gen.CubeExtras;
import io.github.pirut.chunks3.gen.FarColumn;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import net.minecraft.SystemReport;
import net.minecraft.Util;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.LoggerChunkProgressListener;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.players.PlayerList;
import net.minecraft.tags.StructureTags;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.debugchart.LocalSampleLogger;
import net.minecraft.util.debugchart.SampleLogger;
import net.minecraft.world.Difficulty;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.WorldData;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Headless Axis Mundi preset integration test for PR 2:
 * <ul>
 *   <li>S15 + N11: exact seam substitutions, natural vents only where both source endpoints are open,
 *       mineable portal-free crossing in each direction, {@code farColumn} output sanity &amp; measured benchmark.</li>
 *   <li>S7: {@code structureStarts(cx, cz)} returning a reaching Nether fortress start in a neighbor column
 *       with shifted bounds, and {@code /locate} for stronghold, fortress, and End city returning vanilla XZ
 *       and shifted Y.</li>
 * </ul>
 */
class AxisTransitionsIntegrationTest {
    private static final long TEST_SEED = 424242L;
    private static final Services NO_SERVICES = new Services(null, com.mojang.authlib.yggdrasil.ServicesKeySet.EMPTY, null, null);

    @TempDir
    Path tempDir;

    @Test
    void transitionsStructuresLocateAndFarColumnEndToEnd() throws Exception {
        Path saveRoot = tempDir.resolve("saves");
        AxisTestServer server = AxisTestServer.boot(saveRoot, TEST_SEED);
        try {
            ServerLevel axis = AxisWorlds.world(server);
            ServerLevel srcOverworld = AxisWorlds.sourceOverworld(server);
            ServerLevel srcNether = AxisWorlds.sourceNether(server);
            ServerLevel srcEnd = AxisWorlds.sourceEnd(server);
            assertNotNull(axis);
            assertNotNull(srcOverworld);
            assertNotNull(srcNether);
            assertNotNull(srcEnd);

            AxisGenerator gen = AxisWorlds.generator(server);
            assertNotNull(gen, "AxisGenerator must be attached to axismundi:world");
            assertZeroFullPromotions(server, "after fresh boot");

            // 1. Exact seam substitutions & natural vents ONLY where both source endpoints are open (S15 + N11).
            BlockPos openVentAnchor = verifyVentsAndSeamSubstitutions(server, gen, srcNether, srcOverworld);

            // 2. Mineable, portal-free crossing in each direction through Lower and Upper transitions (S15 + N11).
            verifyMineableLowerCrossing(gen, 0, 0);
            if (openVentAnchor != null) {
                verifyMineableLowerCrossing(gen, openVentAnchor.getX() >> 4, openVentAnchor.getZ() >> 4);
            }
            verifyUpperCrossing(gen, 0, 0);
            verifyUpperCrossing(gen, 12, 12);

            // 3. structureStarts(cx, cz) returning a reaching Nether fortress start in a neighbor column (S7).
            verifyCrossChunkFortressStructureStart(server, axis, gen, srcNether);

            // 4. /locate for stronghold, fortress, and End city returning vanilla XZ and shifted Y (S7).
            verifyLocateStructuresAndBiomes(server, axis, srcOverworld, srcNether, srcEnd);

            // 5. farColumn output sanity across main island, void ring, and outer End (S15).
            verifyFarColumnSanity(gen);

            // 6. Measured farColumn benchmark (reported, NOT asserted).
            runFarColumnBenchmark(gen);

            // 7. Zero FULL promotions in all three hidden source levels throughout.
            assertZeroFullPromotions(server, "after all PR 2 assertions");

            // 8. Optional headless cross-section PNG rendering when -Daxismundi.renderSlices=<dir> is set.
            String renderDir = System.getProperty("axismundi.renderSlices", System.getenv("AXISMUNDI_RENDER_SLICES"));
            if (renderDir != null && !renderDir.isBlank()) {
                renderCrossSectionPngs(gen, Path.of(renderDir), openVentAnchor);
            }
        } finally {
            server.stopAndJoin();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 1. Seam substitutions + natural vents strictly gated on both source endpoints being open
    // ---------------------------------------------------------------------------------------------

    private static BlockPos verifyVentsAndSeamSubstitutions(
            AxisTestServer server,
            AxisGenerator gen,
            ServerLevel srcNether,
            ServerLevel srcOverworld) throws Exception {
        AxisTransitions transitions = gen.transitions();

        BlockPos closedOverworldCellAnchor = null;
        BlockPos closedNetherCellAnchor = null;
        BlockPos openBothCellAnchor = null;
        int cellsChecked = 0;

        // Spiral outward over 64x64 vent cells using the zero-chunk-load density pre-filter + live
        // isVentOpenForCell() until we verify closed-Overworld, closed-Nether, AND open-both-ends cells.
        outer:
        for (int radius = 0; radius <= 24; radius++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    cellsChecked++;
                    BlockPos anchor = AxisTransitions.ventCandidateForCell(TEST_SEED, dx, dz);
                    int vx = anchor.getX();
                    int vz = anchor.getZ();
                    int cx = vx >> 4;
                    int cz = vz >> 4;
                    int lx = vx & 15;
                    int lz = vz & 15;

                    boolean ventOpen = transitions.isVentOpenForCell(dx, dz);
                    if (ventOpen) {
                        if (openBothCellAnchor == null) {
                            SourceColumnSnapshot owSnap = gen.extractor().getSnapshot(AxisBands.Band.OVERWORLD, cx, cz);
                            SourceColumnSnapshot netherSnap = gen.extractor().getSnapshot(AxisBands.Band.NETHER, cx, cz);
                            assertTrue(AxisTransitions.isOverworldEndpointOpen(owSnap, lx, lz),
                                    "Open vent must have a genuinely open Overworld endpoint at " + anchor);
                            assertTrue(AxisTransitions.isNetherEndpointOpen(netherSnap, lx, lz),
                                    "Open vent must have a genuinely open Nether endpoint at " + anchor);

                            LevelChunkSection topTrans = gen.generate(cx, AxisBands.LOWER_TRANSITION_MAX_CUBE_Y, cz);
                            LevelChunkSection botTrans = gen.generate(cx, AxisBands.LOWER_TRANSITION_MIN_CUBE_Y, cz);
                            assertTrue(topTrans.getBlockState(lx, 15, lz).isAir(),
                                    "Open vent must reach -65 at anchor " + anchor);
                            assertTrue(botTrans.getBlockState(lx, 0, lz).isAir(),
                                    "Open vent must reach -272 at anchor " + anchor);

                            // Critically: even right above/below an open vent, seam substitutions in Nether and Overworld
                            // MUST remain strictly the approved bedrock-only set (zero vent carving into source layers!).
                            assertExactSeamSubstitutions(server, gen, AxisBands.Band.NETHER, srcNether, cx, cz);
                            assertExactSeamSubstitutions(server, gen, AxisBands.Band.OVERWORLD, srcOverworld, cx, cz);

                            openBothCellAnchor = anchor;
                        }
                    } else {
                        if (closedOverworldCellAnchor == null
                                && !AxisTransitions.densityIndicatesOverworldOpen(srcOverworld, vx, vz)) {
                            SourceColumnSnapshot owSnap = gen.extractor().getSnapshot(AxisBands.Band.OVERWORLD, cx, cz);
                            if (!AxisTransitions.isOverworldEndpointOpen(owSnap, lx, lz)) {
                                LevelChunkSection topTrans = gen.generate(cx, AxisBands.LOWER_TRANSITION_MAX_CUBE_Y, cz);
                                LevelChunkSection botTrans = gen.generate(cx, AxisBands.LOWER_TRANSITION_MIN_CUBE_Y, cz);
                                assertFalse(topTrans.getBlockState(lx, 15, lz).isAir(),
                                        "Closed vent must not carve -65 at anchor " + anchor);
                                assertFalse(botTrans.getBlockState(lx, 0, lz).isAir(),
                                        "Closed vent must not carve -272 at anchor " + anchor);
                                closedOverworldCellAnchor = anchor;
                            }
                        } else if (closedNetherCellAnchor == null
                                && !AxisTransitions.densityIndicatesNetherOpen(srcNether, vx, vz)) {
                            SourceColumnSnapshot netherSnap = gen.extractor().getSnapshot(AxisBands.Band.NETHER, cx, cz);
                            if (!AxisTransitions.isNetherEndpointOpen(netherSnap, lx, lz)) {
                                LevelChunkSection topTrans = gen.generate(cx, AxisBands.LOWER_TRANSITION_MAX_CUBE_Y, cz);
                                LevelChunkSection botTrans = gen.generate(cx, AxisBands.LOWER_TRANSITION_MIN_CUBE_Y, cz);
                                assertFalse(topTrans.getBlockState(lx, 15, lz).isAir(),
                                        "Closed vent (Nether blocked) must not carve -65 at anchor " + anchor);
                                assertFalse(botTrans.getBlockState(lx, 0, lz).isAir(),
                                        "Closed vent (Nether blocked) must not carve -272 at anchor " + anchor);
                                closedNetherCellAnchor = anchor;
                            }
                        }
                    }

                    if (closedOverworldCellAnchor != null && closedNetherCellAnchor != null && openBothCellAnchor != null) {
                        break outer;
                    }
                }
            }
        }

        // Always verify exact seam substitutions at origin column too.
        assertExactSeamSubstitutions(server, gen, AxisBands.Band.NETHER, srcNether, 0, 0);
        assertExactSeamSubstitutions(server, gen, AxisBands.Band.OVERWORLD, srcOverworld, 0, 0);

        assertNotNull(closedOverworldCellAnchor, "Expected at least one closed-Overworld candidate vent cell");
        assertNotNull(closedNetherCellAnchor, "Expected at least one closed-Nether candidate vent cell");
        assertNotNull(openBothCellAnchor, "Expected at least one naturally open-both-ends vent cell within radius 24 (checked " + cellsChecked + " cells)");
        AxisMundi.LOGGER.info(
                "[AxisPR2Test] Vent endpoint gating verified across {} cells: openBoth={}, closedOw={}, closedNether={}",
                cellsChecked, openBothCellAnchor, closedOverworldCellAnchor, closedNetherCellAnchor);
        return openBothCellAnchor;
    }

    private static void assertExactSeamSubstitutions(
            AxisTestServer server,
            AxisGenerator gen,
            AxisBands.Band band,
            ServerLevel sourceLevel,
            int cx,
            int cz) throws Exception {
        int seamCubeY = band == AxisBands.Band.NETHER
                ? AxisBands.NETHER_MAX_CUBE_Y
                : AxisBands.OVERWORLD_MIN_CUBE_Y;
        // Compare against the unmodified 3x3-FEATURES-complete vanilla source snapshot captured before
        // seam substitution (re-fetching a fresh ProtoChunk after AxisChunkMapMixin skips ProtoChunk
        // saves can omit neighbor-chunk ore/gravel FEATURES spills on chunk borders).
        SourceColumnSnapshot rawSnap = gen.extractor().getSnapshot(band, cx, cz);
        assertNotNull(rawSnap, "Vanilla source snapshot must exist for " + band + " (" + cx + "," + cz + ")");
        LevelChunkSection axisSec = gen.generate(cx, seamCubeY, cz, new ArrayList<>(), new ArrayList<>(), new CubeExtras());

        int nativeSecY = band.toNativeSectionY(seamCubeY);
        SourceColumnSnapshot.SectionCopy vanillaSec = rawSnap.sectionForNativeY(nativeSecY);
        assertNotNull(vanillaSec, "Vanilla seam section must exist for " + band + " (" + cx + "," + cz + ")");
        int baseWorldY = seamCubeY << 4;
        int replaced = 0;

        for (int ly = 0; ly < 16; ly++) {
            int worldY = baseWorldY + ly;
            boolean inSeam = band == AxisBands.Band.NETHER
                    ? AxisBands.isNetherRoofSeamY(worldY)
                    : AxisBands.isOverworldFloorSeamY(worldY);
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    BlockState expected = vanillaSec.states().get(lx, ly, lz);
                    BlockState actual = axisSec.getBlockState(lx, ly, lz);
                    if (inSeam && expected.is(Blocks.BEDROCK)) {
                        BlockState expectedSub;
                        if (band == AxisBands.Band.NETHER) {
                            Holder<Biome> b = vanillaSec.biomes().get(lx >> 2, ly >> 2, lz >> 2);
                            expectedSub = b.is(Biomes.BASALT_DELTAS)
                                    ? Blocks.BASALT.defaultBlockState()
                                    : Blocks.NETHERRACK.defaultBlockState();
                        } else {
                            expectedSub = Blocks.DEEPSLATE.defaultBlockState();
                        }
                        assertEquals(expectedSub, actual,
                                "Exact seam substitution mismatch at (" + ((cx << 4) + lx) + "," + worldY + "," + ((cz << 4) + lz) + ")");
                        replaced++;
                    } else {
                        assertEquals(expected, actual,
                                "Non-bedrock block modified in " + band + " at (" + ((cx << 4) + lx) + "," + worldY + "," + ((cz << 4) + lz) + ")");
                    }
                }
            }
        }
        assertTrue(replaced > 0, "Seam cube must contain real substituted bedrock blocks for " + band + " (" + cx + "," + cz + ")");
    }

    // ---------------------------------------------------------------------------------------------
    // 2. Mineable, portal-free crossings in BOTH directions through Lower and Upper bands
    // ---------------------------------------------------------------------------------------------

    private static void verifyMineableLowerCrossing(AxisGenerator gen, int cx, int cz) {
        int minCy = AxisBands.NETHER_MAX_CUBE_Y;      // -18 (-288..-273)
        int maxCy = AxisBands.OVERWORLD_MIN_CUBE_Y;   // -4  (-64..-49)
        int cubeCount = maxCy - minCy + 1;            // 15 cubes = 240 blocks tall (-288..-49)
        LevelChunkSection[] sections = new LevelChunkSection[cubeCount];
        for (int cy = minCy; cy <= maxCy; cy++) {
            sections[cy - minCy] = gen.generate(cx, cy, cz);
        }

        int minY = minCy << 4; // -288
        int height = cubeCount * 16; // 240

        // Verify ZERO unbreakable blocks anywhere in -277..-60 (both seams + full lower transition).
        for (int wy = AxisBands.NETHER_ROOF_SEAM_MIN_Y; wy <= AxisBands.OVERWORLD_FLOOR_SEAM_MAX_Y; wy++) {
            int dy = wy - minY;
            LevelChunkSection sec = sections[dy >> 4];
            int ly = dy & 15;
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    BlockState state = sec.getBlockState(lx, ly, lz);
                    assertFalse(state.is(Blocks.BEDROCK),
                            "Bedrock found in lower crossing at (" + ((cx << 4) + lx) + "," + wy + "," + ((cz << 4) + lz) + ")");
                    assertTrue(state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0.0F,
                            "Unbreakable block found in lower crossing: " + state);
                }
            }
        }

        // Prove a continuous 1x2 player-sized mineable (non-lava, breakable) path exists Nether -> Overworld
        // AND Overworld -> Nether across Y = -280 .. -56 inside this 16x16 column.
        int startRelY = -280 - minY;
        int goalRelY = -56 - minY;
        assertTrue(hasMineable2HighPath(sections, height, startRelY, goalRelY),
                "Must have continuous mineable Nether -> Overworld dig path in column (" + cx + "," + cz + ")");
        assertTrue(hasMineable2HighPath(sections, height, goalRelY, startRelY),
                "Must have continuous mineable Overworld -> Nether dig path in column (" + cx + "," + cz + ")");
    }

    private static boolean hasMineable2HighPath(LevelChunkSection[] sections, int height, int fromRelY, int toRelY) {
        boolean[][][] visited = new boolean[16][height][16];
        ArrayDeque<int[]> queue = new ArrayDeque<>();

        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                if (isMineable2High(sections, height, lx, fromRelY, lz)) {
                    visited[lx][fromRelY][lz] = true;
                    queue.add(new int[]{lx, fromRelY, lz});
                }
            }
        }

        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
        while (!queue.isEmpty()) {
            int[] cur = queue.poll();
            int x = cur[0], y = cur[1], z = cur[2];
            if (y == toRelY) return true;
            for (int[] d : dirs) {
                int nx = x + d[0], ny = y + d[1], nz = z + d[2];
                if (nx < 0 || nx >= 16 || nz < 0 || nz >= 16 || ny < 0 || ny >= height - 1) continue;
                if (visited[nx][ny][nz]) continue;
                if (!isMineable2High(sections, height, nx, ny, nz)) continue;
                visited[nx][ny][nz] = true;
                queue.add(new int[]{nx, ny, nz});
            }
        }
        return false;
    }

    private static boolean isMineable2High(LevelChunkSection[] sections, int height, int lx, int relY, int lz) {
        if (relY < 0 || relY + 1 >= height) return false;
        return isSafeMineableBlock(sections[relY >> 4].getBlockState(lx, relY & 15, lz))
                && isSafeMineableBlock(sections[(relY + 1) >> 4].getBlockState(lx, (relY + 1) & 15, lz));
    }

    private static boolean isSafeMineableBlock(BlockState state) {
        if (state.isAir()) return true;
        if (state.is(Blocks.LAVA) || state.is(Blocks.BEDROCK)) return false;
        return state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0.0F;
    }

    private static void verifyUpperCrossing(AxisGenerator gen, int cx, int cz) {
        int minCy = AxisBands.UPPER_TRANSITION_MIN_CUBE_Y; // 20 (320..335)
        int maxCy = AxisBands.UPPER_TRANSITION_MAX_CUBE_Y; // 39 (624..639)
        int cubeCount = maxCy - minCy + 1;
        LevelChunkSection[] sections = new LevelChunkSection[cubeCount];
        for (int cy = minCy; cy <= maxCy; cy++) {
            sections[cy - minCy] = gen.generate(cx, cy, cz);
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState state = sections[cy - minCy].getBlockState(lx, ly, lz);
                        assertTrue(state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0.0F,
                                "Upper transition must have zero unbreakable blocks, got " + state);
                    }
                }
            }
        }
        int height = cubeCount * 16;
        assertTrue(hasMineable2HighPath(sections, height, 0, height - 2),
                "Must have continuous portal-free Overworld -> End crossing through upper transition");
        assertTrue(hasMineable2HighPath(sections, height, height - 2, 0),
                "Must have continuous portal-free End -> Overworld crossing through upper transition");
    }

    // ---------------------------------------------------------------------------------------------
    // 3. structureStarts(cx, cz) returning a reaching fortress start in a neighbor column (S7)
    // ---------------------------------------------------------------------------------------------

    private static void verifyCrossChunkFortressStructureStart(
            AxisTestServer server, ServerLevel axis, AxisGenerator gen, ServerLevel srcNether) throws Exception {
        BlockPos located = locateVanillaStructure(server, srcNether, BuiltinStructures.FORTRESS, BlockPos.ZERO, 100);
        assertNotNull(located, "Must locate a vanilla Nether fortress within 100 chunks");

        Registry<Structure> structureRegistry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Structure fortress = structureRegistry.getOrThrow(BuiltinStructures.FORTRESS);

        int locatedCx = located.getX() >> 4;
        int locatedCz = located.getZ() >> 4;

        // Find the actual fortress origin chunk and a distinct neighbor chunk reached by its structure references.
        ChunkPos originPos = null;
        ChunkPos neighborPos = null;

        outer:
        for (int dz = -6; dz <= 6; dz++) {
            for (int dx = -6; dx <= 6; dx++) {
                int cx = locatedCx + dx;
                int cz = locatedCz + dz;
                SourceColumnSnapshot snap = gen.extractor().getSnapshot(AxisBands.Band.NETHER, cx, cz);
                if (snap == null) continue;
                long[] refs = snap.structureReferences().get(fortress);
                if (refs == null || refs.length == 0) continue;
                for (long originLong : refs) {
                    int ox = ChunkPos.getX(originLong);
                    int oz = ChunkPos.getZ(originLong);
                    if (ox != cx || oz != cz) {
                        originPos = new ChunkPos(ox, oz);
                        neighborPos = new ChunkPos(cx, cz);
                        break outer;
                    }
                }
            }
        }

        assertNotNull(originPos, "Expected a Nether fortress origin chunk");
        assertNotNull(neighborPos, "Expected a neighbor chunk reached by the Nether fortress references");
        assertNotEquals(originPos, neighborPos);

        // Read vanilla source StructureStart directly at FEATURES for exact shifted-bounds comparison.
        final ChunkPos finalOrigin = originPos;
        final ChunkPos finalNeighbor = neighborPos;
        StructureStart vanillaStart = onServerGet(server, () -> {
            ChunkAccess proto = srcNether.getChunk(finalOrigin.x, finalOrigin.z, ChunkStatus.FEATURES, true);
            return proto.getStartForStructure(fortress);
        });
        assertNotNull(vanillaStart, "Vanilla Nether origin chunk must hold fortress StructureStart");
        assertTrue(vanillaStart.isValid());
        BoundingBox vanillaBox = vanillaStart.getBoundingBox();

        // 3a. Direct AxisGenerator.structureStarts on the NEIGHBOR column (non-origin!).
        List<StructureStart> reaching = gen.structureStarts(finalNeighbor.x, finalNeighbor.z);
        StructureStart shifted = reaching.stream()
                .filter(s -> s.getStructure() == fortress && s.getChunkPos().equals(finalOrigin))
                .findFirst()
                .orElse(null);
        assertNotNull(shifted,
                "structureStarts(" + finalNeighbor + ") must return reaching Nether fortress originating at " + finalOrigin);
        assertTrue(shifted.isValid());
        assertNotSame(vanillaStart, shifted, "Moved start must be a detached copy, never the live source start (S7)");

        BoundingBox shiftedBox = shifted.getBoundingBox();
        assertEquals(vanillaBox.minX(), shiftedBox.minX());
        assertEquals(vanillaBox.maxX(), shiftedBox.maxX());
        assertEquals(vanillaBox.minZ(), shiftedBox.minZ());
        assertEquals(vanillaBox.maxZ(), shiftedBox.maxZ());
        assertEquals(vanillaBox.minY() + AxisBands.NETHER_OFFSET, shiftedBox.minY(),
                "Fortress bounding box minY must be shifted by -400");
        assertEquals(vanillaBox.maxY() + AxisBands.NETHER_OFFSET, shiftedBox.maxY(),
                "Fortress bounding box maxY must be shifted by -400");
        assertTrue(shiftedBox.minY() >= AxisBands.NETHER_MIN_Y && shiftedBox.maxY() <= AxisBands.NETHER_MAX_Y,
                "Shifted fortress bounds must lie inside Nether band: " + shiftedBox);

        // Verify every individual piece was moved BEFORE bounding box caching.
        assertEquals(vanillaStart.getPieces().size(), shifted.getPieces().size());
        for (int i = 0; i < vanillaStart.getPieces().size(); i++) {
            StructurePiece vp = vanillaStart.getPieces().get(i);
            StructurePiece sp = shifted.getPieces().get(i);
            assertNotSame(vp, sp, "Every StructurePiece must be a detached clone (S7)");
            assertEquals(vp.getBoundingBox().minY() + AxisBands.NETHER_OFFSET, sp.getBoundingBox().minY());
            assertEquals(vp.getBoundingBox().maxY() + AxisBands.NETHER_OFFSET, sp.getBoundingBox().maxY());
        }

        // 3b. End-to-end through Chunks3's CubicStructureManagerMixin on axismundi:world!
        List<StructureStart> viaManager = onServerGet(server, () ->
                axis.structureManager().startsForStructure(finalNeighbor, s -> s == fortress));
        assertTrue(viaManager.stream().anyMatch(s -> s.getChunkPos().equals(finalOrigin)
                        && s.getBoundingBox().equals(shiftedBox)),
                "StructureManager.startsForStructure on axismundi:world must return the shifted reaching fortress");

        StructureStart byOrigin = gen.structureStart(fortress, finalOrigin.x, finalOrigin.z);
        assertNotNull(byOrigin);
        assertEquals(shiftedBox, byOrigin.getBoundingBox());

        AxisMundi.LOGGER.info(
                "[AxisPR2Test] Cross-chunk fortress verified: origin={} neighbor={} vanillaBox={} shiftedBox={}",
                finalOrigin, finalNeighbor, vanillaBox, shiftedBox);
    }

    // ---------------------------------------------------------------------------------------------
    // 4. /locate for stronghold, fortress, and End city returning vanilla XZ and shifted Y (S7)
    // ---------------------------------------------------------------------------------------------

    private static void verifyLocateStructuresAndBiomes(
            AxisTestServer server,
            ServerLevel axis,
            ServerLevel srcOverworld,
            ServerLevel srcNether,
            ServerLevel srcEnd) throws Exception {
        Registry<Structure> structureRegistry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);

        record LocateCase(ResourceKey<Structure> key, String id, ServerLevel source, AxisBands.Band band) {}
        List<LocateCase> cases = List.of(
                new LocateCase(BuiltinStructures.STRONGHOLD, "minecraft:stronghold", srcOverworld, AxisBands.Band.OVERWORLD),
                new LocateCase(BuiltinStructures.FORTRESS, "minecraft:fortress", srcNether, AxisBands.Band.NETHER),
                new LocateCase(BuiltinStructures.END_CITY, "minecraft:end_city", srcEnd, AxisBands.Band.END)
        );

        for (LocateCase tc : cases) {
            Holder.Reference<Structure> holder = structureRegistry.getHolderOrThrow(tc.key());
            BlockPos vanillaPos = locateVanillaStructure(server, tc.source(), tc.key(), BlockPos.ZERO, 100);
            assertNotNull(vanillaPos, "Vanilla " + tc.id() + " must be locatable within 100 chunks");

            // Route through axismundi:world's ChunkGenerator.findNearestMapStructure (CubicLocateMixin -> AxisGenerator.locate).
            Pair<BlockPos, Holder<Structure>> axisPair = onServerGet(server, () ->
                    axis.getChunkSource().getGenerator()
                            .findNearestMapStructure(axis, HolderSet.direct(holder), BlockPos.ZERO, 100, false));
            assertNotNull(axisPair, "Axis /locate must find " + tc.id());
            BlockPos axisPos = axisPair.getFirst();

            assertEquals(vanillaPos.getX(), axisPos.getX(), tc.id() + " X must match vanilla exactly");
            assertEquals(vanillaPos.getZ(), axisPos.getZ(), tc.id() + " Z must match vanilla exactly");
            assertEquals(vanillaPos.getY() + tc.band().offsetY(), axisPos.getY(),
                    tc.id() + " Y must equal vanilla Y + " + tc.band().offsetY());
            assertTrue(axisPos.getY() >= tc.band().minY() && axisPos.getY() <= tc.band().maxY(),
                    tc.id() + " shifted Y must lie inside " + tc.band() + ", got " + axisPos.getY());

            // Also run the real /locate structure command in axismundi:world.
            int cmdResult = onServerGet(server, () -> {
                CommandSourceStack cmdSource = new CommandSourceStack(
                        CommandSource.NULL, new Vec3(0.5, 64.0, 0.5), Vec2.ZERO,
                        axis, 4, "AxisTest", Component.literal("AxisTest"), server, null);
                return server.getCommands().getDispatcher()
                        .execute("locate structure " + tc.id(), cmdSource);
            });
            assertTrue(cmdResult >= 0, "/locate structure " + tc.id() + " command must succeed");

            AxisMundi.LOGGER.info("[AxisPR2Test] /locate {} -> vanilla={} axis={}", tc.id(), vanillaPos, axisPos);
        }

        // Verify Eyes of Ender / ServerLevel.findNearestMapStructure(TagKey) via CubicMapStructureMixin.
        BlockPos vanillaStronghold = locateVanillaStructure(server, srcOverworld, BuiltinStructures.STRONGHOLD, BlockPos.ZERO, 100);
        BlockPos eyeStronghold = onServerGet(server, () ->
                axis.findNearestMapStructure(StructureTags.EYE_OF_ENDER_LOCATED, BlockPos.ZERO, 100, false));
        assertNotNull(eyeStronghold, "Eye of Ender locate must find stronghold in axismundi:world");
        assertEquals(vanillaStronghold.getX(), eyeStronghold.getX());
        assertEquals(vanillaStronghold.getZ(), eyeStronghold.getZ());

        // Verify AxisGenerator.findBiome delegates across all three source bands and shifts Y into the owning band.
        AxisGenerator gen = AxisWorlds.generator(server);
        assertNotNull(gen);
        Pair<BlockPos, Holder<Biome>> netherBiome = gen.findBiome(
                b -> b.is(Biomes.CRIMSON_FOREST), new BlockPos(0, 64, 0), 3200, 32);
        assertNotNull(netherBiome, "AxisGenerator.findBiome must locate Nether crimson_forest across bands");
        assertTrue(netherBiome.getFirst().getY() >= AxisBands.NETHER_MIN_Y && netherBiome.getFirst().getY() <= AxisBands.NETHER_MAX_Y,
                "Located Nether biome Y must be shifted into Nether band, got " + netherBiome.getFirst());

        Pair<BlockPos, Holder<Biome>> endBiome = gen.findBiome(
                b -> b.is(Biomes.END_HIGHLANDS), new BlockPos(0, 64, 0), 3200, 32);
        assertNotNull(endBiome, "AxisGenerator.findBiome must locate End end_highlands across bands");
        assertTrue(endBiome.getFirst().getY() >= AxisBands.END_MIN_Y && endBiome.getFirst().getY() <= AxisBands.END_MAX_Y,
                "Located End biome Y must be shifted into End band, got " + endBiome.getFirst());

        // Verify ServerLevel.findClosestBiome3d end-to-end inside the Nether and End bands via Chunks3's biome query.
        Pair<BlockPos, Holder<Biome>> inNether = onServerGet(server, () ->
                axis.findClosestBiome3d(b -> b.is(Biomes.CRIMSON_FOREST), new BlockPos(0, -336, 0), 3200, 32, 64));
        assertNotNull(inNether, "findClosestBiome3d inside Nether band must find crimson_forest");
        assertTrue(inNether.getFirst().getY() >= AxisBands.NETHER_MIN_Y && inNether.getFirst().getY() <= AxisBands.LOWER_TRANSITION_MAX_Y,
                "In-band Nether biome locate Y out of range: " + inNether.getFirst());

        Pair<BlockPos, Holder<Biome>> inEnd = onServerGet(server, () ->
                axis.findClosestBiome3d(b -> b.is(Biomes.END_HIGHLANDS), new BlockPos(0, 704, 0), 3200, 32, 64));
        assertNotNull(inEnd, "findClosestBiome3d inside End band must find end_highlands");
        assertTrue(inEnd.getFirst().getY() >= AxisBands.END_MIN_Y && inEnd.getFirst().getY() <= AxisBands.END_MAX_Y,
                "In-band End biome locate Y out of range: " + inEnd.getFirst());
    }

    // ---------------------------------------------------------------------------------------------
    // 5. farColumn output sanity across LOD levels & regions (S15)
    // ---------------------------------------------------------------------------------------------

    private static void verifyFarColumnSanity(AxisGenerator gen) {
        // 5a. Main End island column (0, 0) across levels 1..6.
        for (int level = 1; level <= 6; level++) {
            FarColumn out = new FarColumn();
            gen.farColumn(level, 0, 0, out);

            int step = 1 << level;
            int width = 16 * step;
            assertFalse(out.sections.isEmpty(), "farColumn(level=" + level + ") must produce sections");
            assertTrue(out.sections.size() < Far.MAX_SECTIONS,
                    "farColumn(level=" + level + ") section count must be < 64, got " + out.sections.size());

            int owBlocks = 0;
            int endBlocks = 0;
            int nullSections = 0;
            int netherBlocks = 0;

            for (int s = 0; s < out.sections.size(); s++) {
                LevelChunkSection sec = out.sections.get(s);
                if (sec == null) {
                    nullSections++;
                    continue;
                }
                int sy0 = (out.bottom + s) * width;
                for (int ly = 0; ly < 16; ly++) {
                    int wy = sy0 + ly * step;
                    for (int lz = 0; lz < 16; lz++) {
                        for (int lx = 0; lx < 16; lx++) {
                            BlockState st = sec.getBlockState(lx, ly, lz);
                            if (st.isAir()) continue;
                            if (wy < AxisBands.OVERWORLD_MIN_Y - step) {
                                netherBlocks++;
                            } else if (wy >= AxisBands.END_MIN_Y) {
                                if (st.is(Blocks.END_STONE)) endBlocks++;
                            } else {
                                owBlocks++;
                            }
                        }
                    }
                }
            }

            assertTrue(owBlocks > 0, "farColumn(level=" + level + ", 0, 0) must contain Overworld terrain");
            assertTrue(endBlocks > 0, "farColumn(level=" + level + ", 0, 0) must contain main End island END_STONE silhouette");
            assertEquals(0, netherBlocks, "farColumn must omit Nether blocks below Overworld");
            if (level <= 2) {
                assertTrue(nullSections > 0,
                        "farColumn(level=" + level + ") should emit null intermediate air sections between Overworld and End");
            }
        }

        // 5b. Void ring column (x = 480..511 at level 1: colX = 15, colZ = 0 -> entirely in 160 < r < 960).
        FarColumn voidCol = new FarColumn();
        gen.farColumn(1, 15, 0, voidCol);
        assertTrue(voidCol.sections.size() > 0 && voidCol.sections.size() < Far.MAX_SECTIONS);
        int voidEndBlocks = countEndStoneAtOrAbove(voidCol, 1, AxisBands.END_MIN_Y);
        assertEquals(0, voidEndBlocks, "Void ring column (r ~ 480) must emit ZERO End silhouette blocks");

        // 5c. Outer End (r >= 960): scan columns around x = 1088..1728 at level 2 (width=64, colX=17..27) until we hit an island.
        int outerEndBlocksFound = 0;
        for (int colX = 17; colX <= 28 && outerEndBlocksFound == 0; colX++) {
            for (int colZ = -2; colZ <= 2 && outerEndBlocksFound == 0; colZ++) {
                FarColumn outerCol = new FarColumn();
                gen.farColumn(2, colX, colZ, outerCol);
                assertTrue(outerCol.sections.size() > 0 && outerCol.sections.size() < Far.MAX_SECTIONS);
                outerEndBlocksFound = countEndStoneAtOrAbove(outerCol, 2, AxisBands.END_MIN_Y);
            }
        }
        assertTrue(outerEndBlocksFound > 0, "Outer End (r >= 960) farColumns must emit END_STONE island silhouettes");
        AxisMundi.LOGGER.info("[AxisPR2Test] farColumn sanity verified (main End, void ring, outer End={})", outerEndBlocksFound);
    }

    private static int countEndStoneAtOrAbove(FarColumn col, int level, int minWorldY) {
        int step = 1 << level;
        int width = 16 * step;
        int count = 0;
        for (int s = 0; s < col.sections.size(); s++) {
            LevelChunkSection sec = col.sections.get(s);
            if (sec == null) continue;
            int sy0 = (col.bottom + s) * width;
            for (int ly = 0; ly < 16; ly++) {
                int wy = sy0 + ly * step;
                if (wy < minWorldY) continue;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        if (sec.getBlockState(lx, ly, lz).is(Blocks.END_STONE)) count++;
                    }
                }
            }
        }
        return count;
    }

    // ---------------------------------------------------------------------------------------------
    // 6. Measured farColumn benchmark (reported in logs, NOT asserted)
    // ---------------------------------------------------------------------------------------------

    private static void runFarColumnBenchmark(AxisGenerator gen) {
        // Warmup (2 representative columns).
        gen.farColumn(1, 0, 0, new FarColumn());
        gen.farColumn(2, 15, 0, new FarColumn());

        for (int level : new int[]{1, 2, 3, 4}) {
            int[][] coords = {
                    {0, 0},    // Main End island + Overworld
                    {15, 0},   // Void ring (Overworld only)
                    {35, 0},   // Outer End + Overworld
                    {2, 2}     // Mixed near-origin
            };
            long[] samplesNs = new long[coords.length];
            int maxSections = 0;
            for (int i = 0; i < coords.length; i++) {
                FarColumn out = new FarColumn();
                long t0 = System.nanoTime();
                gen.farColumn(level, coords[i][0], coords[i][1], out);
                samplesNs[i] = System.nanoTime() - t0;
                maxSections = Math.max(maxSections, out.sections.size());
            }
            Arrays.sort(samplesNs);
            double minMs = samplesNs[0] / 1_000_000.0;
            double medMs = samplesNs[samplesNs.length / 2] / 1_000_000.0;
            double p95Ms = samplesNs[(int) Math.ceil(samplesNs.length * 0.95) - 1] / 1_000_000.0;
            double maxMs = samplesNs[samplesNs.length - 1] / 1_000_000.0;
            AxisMundi.LOGGER.info(
                    "[AxisFarColumnBenchmark] level={} n={} maxSections={} min={}ms median={}ms p95={}ms max={}ms",
                    level, samplesNs.length, maxSections,
                    String.format("%.2f", minMs),
                    String.format("%.2f", medMs),
                    String.format("%.2f", p95Ms),
                    String.format("%.2f", maxMs));
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 7. Optional headless cross-section PNG renderer for PR screenshots
    // ---------------------------------------------------------------------------------------------

    private static void renderCrossSectionPngs(AxisGenerator gen, Path outDir, BlockPos ventAnchor) throws IOException {
        Files.createDirectories(outDir);

        // Slice 1: Lower transition + seams through open natural vent (X: [vx-48..vx+47], Y: [-310..-40]).
        int centerX = ventAnchor != null ? ventAnchor.getX() : 0;
        int sliceZ = ventAnchor != null ? ventAnchor.getZ() : 0;
        renderSlice(gen, outDir.resolve("lower-transition-slice.png"),
                centerX - 48, centerX + 47, -310, -40, sliceZ, 4,
                "Axis Mundi Lower Transition (Y -310..-40, Z=" + sliceZ + ")",
                new int[]{-277, -273, -272, -65, -64, -60},
                new String[]{"Nether roof seam (-277..-273)", "", "Lower transition (-272..-65)", "", "Overworld floor seam (-64..-60)", ""});

        // Slice 2: Upper transition with sparse end-stone islets + outer End islands above (X: [1008..1135], Y: [300..735]).
        int bestZ = 0;
        int bestHits = -1;
        for (int z = -96; z <= 160; z += 4) {
            int hits = 0;
            for (int x = 1008; x < 1136; x += 2) {
                for (int y = AxisTransitions.ISLET_MIN_Y; y <= AxisTransitions.ISLET_MAX_Y; y += 2) {
                    if (!gen.transitions().sampleUpperBlock(x, y, z).isAir()) hits++;
                }
            }
            if (hits > bestHits) {
                bestHits = hits;
                bestZ = z;
            }
        }
        renderSlice(gen, outDir.resolve("upper-transition-slice.png"),
                1008, 1135, 300, 735, bestZ, 3,
                "Axis Mundi Upper Transition & Outer End (X 1008..1135, Y 300..735, Z=" + bestZ + ")",
                new int[]{319, 320, 480, 639, 640},
                new String[]{"Overworld top (319)", "Upper transition (320..639)", "Y 480 (islet ramp)", "", "End floor (640)"});
    }

    private static void renderSlice(
            AxisGenerator gen, Path pngPath,
            int minX, int maxX, int minY, int maxY, int fixedZ, int scale,
            String title, int[] guideYs, String[] guideLabels) throws IOException {
        int blocksW = maxX - minX + 1;
        int blocksH = maxY - minY + 1;
        int marginLeft = 72;
        int marginRight = 180;
        int marginTop = 36;
        int marginBottom = 24;
        int imgW = marginLeft + blocksW * scale + marginRight;
        int imgH = marginTop + blocksH * scale + marginBottom;

        // Use direct pixel writes (no AWT Graphics2D/Font) to avoid macOS -XstartOnFirstThread headless deadlocks.
        BufferedImage img = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_RGB);
        int bgRgb = 0x120E1F;
        for (int y = 0; y < imgH; y++) {
            for (int x = 0; x < imgW; x++) {
                img.setRGB(x, y, bgRgb);
            }
        }

        int cz = fixedZ >> 4;
        int lz = fixedZ & 15;
        int minCx = minX >> 4;
        int maxCx = maxX >> 4;
        int minCy = minY >> 4;
        int maxCy = maxY >> 4;

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cy = minCy; cy <= maxCy; cy++) {
                LevelChunkSection sec = gen.generate(cx, cy, cz);
                int bx0 = cx << 4;
                int by0 = cy << 4;
                for (int ly = 0; ly < 16; ly++) {
                    int wy = by0 + ly;
                    if (wy < minY || wy > maxY) continue;
                    int py = marginTop + (maxY - wy) * scale;
                    for (int lx = 0; lx < 16; lx++) {
                        int wx = bx0 + lx;
                        if (wx < minX || wx > maxX) continue;
                        int px = marginLeft + (wx - minX) * scale;
                        int rgb = colorForBlock(sec.getBlockState(lx, ly, lz), wy).getRGB();
                        for (int dy = 0; dy < scale; dy++) {
                            for (int dx = 0; dx < scale; dx++) {
                                img.setRGB(px + dx, py + dy, rgb);
                            }
                        }
                    }
                }
            }
        }

        // Draw crisp 1px seam guide lines across the slice.
        int guideRgb = 0xD1A35A;
        for (int gy : guideYs) {
            if (gy < minY || gy > maxY) continue;
            int py = marginTop + (maxY - gy) * scale;
            for (int x = marginLeft; x < marginLeft + blocksW * scale; x++) {
                img.setRGB(x, py, guideRgb);
            }
        }
        ImageIO.write(img, "PNG", pngPath.toFile());
        AxisMundi.LOGGER.info("[AxisPR2Test] Rendered cross-section PNG: {}", pngPath.toAbsolutePath());
    }

    private static Color colorForBlock(BlockState state, int worldY) {
        Block b = state.getBlock();
        if (state.isAir()) {
            if (worldY >= AxisBands.END_MIN_Y) return new Color(0x12, 0x0E, 0x1F);
            if (worldY >= AxisBands.UPPER_TRANSITION_MIN_Y) {
                float t = (worldY - AxisBands.UPPER_TRANSITION_MIN_Y) / 319.0F;
                int r = Math.round(0x74 * (1 - t) + 0x12 * t);
                int gr = Math.round(0xA6 * (1 - t) + 0x0E * t);
                int bl = Math.round(0xE8 * (1 - t) + 0x1F * t);
                return new Color(r, gr, bl);
            }
            if (worldY <= AxisBands.NETHER_MAX_Y) return new Color(0x2E, 0x12, 0x12);
            return new Color(0x1B, 0x1A, 0x22);
        }
        if (b == Blocks.NETHERRACK || b == Blocks.CRIMSON_NYLIUM || b == Blocks.WARPED_NYLIUM) return new Color(0x8E, 0x2B, 0x26);
        if (b == Blocks.BLACKSTONE) return new Color(0x2A, 0x24, 0x30);
        if (b == Blocks.BASALT || b == Blocks.SMOOTH_BASALT) return new Color(0x4F, 0x50, 0x59);
        if (b == Blocks.MAGMA_BLOCK) return new Color(0xD9, 0x5B, 0x1E);
        if (b == Blocks.LAVA) return new Color(0xFF, 0x7A, 0x1A);
        if (b == Blocks.TUFF) return new Color(0x6D, 0x6E, 0x65);
        if (b == Blocks.DEEPSLATE) return new Color(0x3B, 0x3B, 0x45);
        if (b == Blocks.STONE) return new Color(0x7A, 0x7A, 0x80);
        if (b == Blocks.END_STONE) return new Color(0xDC, 0xD7, 0xA0);
        if (b == Blocks.OBSIDIAN) return new Color(0x3B, 0x1F, 0x5E);
        if (b == Blocks.BEDROCK) return new Color(0xFF, 0x00, 0xFF); // Bright magenta if bedrock ever leaked!
        if (b == Blocks.SOUL_SAND || b == Blocks.SOUL_SOIL) return new Color(0x52, 0x3E, 0x32);
        if (b == Blocks.GLOWSTONE) return new Color(0xF5, 0xD7, 0x6E);
        if (b == Blocks.WATER) return new Color(0x2E, 0x6B, 0xB8);
        return new Color(0x5A, 0x5A, 0x64);
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers & Minimal Headless AxisTestServer
    // ---------------------------------------------------------------------------------------------

    private static BlockPos locateVanillaStructure(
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

    private static <T> T onServerGet(AxisTestServer server, java.util.concurrent.Callable<T> action) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        server.execute(() -> {
            try {
                f.complete(action.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(90, TimeUnit.SECONDS);
    }

    private static final class AxisTestServer extends MinecraftServer {
        private final LocalSampleLogger sampleLogger = new LocalSampleLogger(4);
        private final LevelStorageSource.LevelStorageAccess access;
        private volatile boolean ready;

        static AxisTestServer boot(Path saveRoot, long seed) throws Exception {
            LevelStorageSource source = LevelStorageSource.createDefault(saveRoot);
            LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess("axis-pr2-test");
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
                        GameRules rules = new GameRules();
                        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                        LevelSettings settings = new LevelSettings(
                                "Axis PR2 Test", GameType.SURVIVAL, false, Difficulty.NORMAL, true, rules, context.dataConfiguration());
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
                    fail("Server thread still alive after 60s stop");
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
        @Override public boolean isSingleplayerOwner(com.mojang.authlib.GameProfile profile) { return false; }
        @Override public SampleLogger getTickTimeLogger() { return sampleLogger; }
        @Override public boolean isTickTimeLoggingEnabled() { return false; }
        @Override public SystemReport fillServerSystemReport(SystemReport report) { return report; }
    }
}
