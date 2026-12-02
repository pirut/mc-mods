package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.Lifecycle;
import io.github.pirut.axismundi.gen.AxisFarColumn;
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
import javax.annotation.Nullable;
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
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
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
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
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




    private static void verifyS2SwampHutPlacedBounds(
            AxisTestServer server, AxisGenerator gen, ServerLevel srcOverworld) throws Exception {
        Registry<Structure> structureRegistry = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Structure swampHut = structureRegistry.getOrThrow(BuiltinStructures.SWAMP_HUT);

        // Search from several origins to guarantee a real swamp hut whose placement-time ground move shifts minY.
        int[][] searchOrigins = {{0, 0}, {3000, 0}, {-3000, 0}, {0, 3000}, {0, -3000}, {3000, 3000}};
        BoundingBox expectedPlacedBox = null;
        int hutCx = 0, hutCz = 0;
        int rawGenMinY = 0;

        for (int[] orig : searchOrigins) {
            BlockPos loc = locateVanillaStructure(server, srcOverworld, BuiltinStructures.SWAMP_HUT,
                    new BlockPos(orig[0], 0, orig[1]), 200);
            if (loc == null) continue;
            int cx = loc.getX() >> 4;
            int cz = loc.getZ() >> 4;
            SourceColumnSnapshot snap = gen.extractor().getSnapshot(AxisBands.Band.OVERWORLD, cx, cz);
            if (snap == null) continue;
            net.minecraft.nbt.CompoundTag tag = snap.structureStartTags().get(swampHut);
            if (tag == null) continue;
            StructureStart placed = onServerGet(server, () -> StructureStart.loadStaticStart(
                    StructurePieceSerializationContext.fromLevel(srcOverworld), tag, srcOverworld.getSeed()));
            if (placed == null || !placed.isValid()) continue;
            StructureStart rawGen = onServerGet(server, () -> swampHut.generate(
                    srcOverworld.registryAccess(),
                    srcOverworld.getChunkSource().getGenerator(),
                    srcOverworld.getChunkSource().getGenerator().getBiomeSource(),
                    srcOverworld.getChunkSource().randomState(),
                    srcOverworld.getStructureManager(),
                    srcOverworld.getSeed(),
                    new ChunkPos(cx, cz),
                    0,
                    srcOverworld,
                    swampHut.biomes()::contains));
            if (rawGen != null && rawGen.isValid() && placed.getBoundingBox().minY() != rawGen.getBoundingBox().minY()) {
                expectedPlacedBox = placed.getBoundingBox();
                hutCx = cx;
                hutCz = cz;
                rawGenMinY = rawGen.getBoundingBox().minY();
                break;
            }
        }
        assertNotNull(expectedPlacedBox, "Must find a vanilla swamp hut whose placement moves minY from raw generate()");

        // Verify S2 on COLD caches (forces placement-aware snapshot resolution from scratch).
        gen.structures().clearCache();
        gen.extractor().clearCache();
        List<StructureStart> coldStarts = gen.structureStarts(hutCx, hutCz);
        StructureStart coldActual = coldStarts.stream()
                .filter(st -> st.getStructure() == swampHut)
                .findFirst()
                .orElse(null);
        assertNotNull(coldActual, "S2: Cold structureStarts must include swamp hut at (" + hutCx + "," + hutCz + ")");
        assertEquals(expectedPlacedBox, coldActual.getBoundingBox(),
                "S2: Cold swamp hut bounding box must reflect placement-time ground move (placed=" + expectedPlacedBox
                        + ", rawGenMinY=" + rawGenMinY + ", actual=" + coldActual.getBoundingBox() + ")");

        gen.structures().clearCache();
        StructureStart byOrigin = gen.structureStart(swampHut, hutCx, hutCz);
        assertNotNull(byOrigin, "S2: structureStart must return placed swamp hut");
        assertEquals(expectedPlacedBox, byOrigin.getBoundingBox(),
                "S2: structureStart must match placed swamp hut bounding box");
        AxisMundi.LOGGER.info(
                "[AxisPR2Test] S2 verified: swamp hut at ({},{}) rawGenMinY={} placedBox={} axisBox={}",
                hutCx, hutCz, rawGenMinY, expectedPlacedBox, coldActual.getBoundingBox());
    }

    private static void verifyS8AllEightLodsEndPlacement(AxisGenerator gen) {
        for (int level = Far.MIN_LEVEL; level <= Far.MAX_LEVEL; level++) {
            int step = 1 << level;
            int width = Far.SIZE * step;
            int outerColX = Math.floorDiv(1024, width);
            for (int[] colCoord : new int[][]{{0, 0}, {outerColX, 0}}) {
                FarColumn col = new FarColumn();
                gen.farColumn(level, colCoord[0], colCoord[1], col);
                assertTrue(col.sections.size() > 0 && col.sections.size() <= Far.MAX_SECTIONS,
                        "S8: LOD" + level + " section count must be in 1..64, got " + col.sections.size());
                int endVoxels = 0;
                int owVoxels = 0;
                for (int s = 0; s < col.sections.size(); s++) {
                    LevelChunkSection sec = col.sections.get(s);
                    if (sec == null) continue;
                    int sy0 = (col.bottom + s) * width;
                    for (int ly = 0; ly < 16; ly++) {
                        int y0 = sy0 + ly * step;
                        for (int lz = 0; lz < 16; lz++) {
                            for (int lx = 0; lx < 16; lx++) {
                                BlockState st = sec.getBlockState(lx, ly, lz);
                                if (st.isAir()) continue;
                                if (st.is(Blocks.END_STONE)) {
                                    endVoxels++;
                                    double dropBlocks = (col.drops[(lz << 4) | lx] & 0xFFFF) / (double) Far.DROP_UNIT;
                                    assertTrue(y0 >= AxisBands.END_MIN_Y,
                                            "S8: LOD" + level + " END_STONE voxel base y0=" + y0
                                                    + " dips below END_MIN_Y (640)");
                                    assertTrue(y0 - dropBlocks >= AxisBands.END_MIN_Y - 1e-6,
                                            "S8: LOD" + level + " END_STONE rendered bottom " + (y0 - dropBlocks)
                                                    + " (y0=" + y0 + ", drop=" + dropBlocks + ") dips below END_MIN_Y (640)");
                                } else {
                                    owVoxels++;
                                }
                            }
                        }
                    }
                }
                assertTrue(owVoxels > 0, "S8: LOD" + level + " must contain Overworld terrain");
                if (colCoord[0] == 0 && colCoord[1] == 0) {
                    if (level <= AxisFarColumn.MAX_END_LOD_LEVEL) {
                        assertTrue(endVoxels > 0, "S8: LOD" + level + " origin column must emit End island silhouette");
                    } else {
                        assertEquals(0, endVoxels, "S8: LOD" + level + " must omit coarse End voxels that bleed below 640");
                    }
                }
            }
        }
        AxisMundi.LOGGER.info("[AxisPR2Test] S8 verified across all 8 LODs (level 1..8)");
    }

    private static void verifyS9OceanSeabedBelowWater(
            AxisTestServer server, AxisGenerator gen, ServerLevel srcOverworld) throws Exception {
        // Find a deep ocean column (solid floor at least 10 blocks below sea level 63) in vanilla Overworld.
        int[] oceanXZ = onServerGet(server, () -> {
            var owGen = srcOverworld.getChunkSource().getGenerator();
            var random = srcOverworld.getChunkSource().randomState();
            LevelHeightAccessor h = LevelHeightAccessor.create(0, 256);
            int sea = owGen.getSeaLevel();
            for (int r = 0; r <= 4096; r += 64) {
                for (int[] p : new int[][]{{r, 0}, {-r, 0}, {0, r}, {0, -r}, {r, r}, {-r, r}}) {
                    int solid = owGen.getBaseHeight(p[0], p[1], Heightmap.Types.OCEAN_FLOOR_WG, h, random) - 1;
                    int surf = owGen.getBaseHeight(p[0], p[1], Heightmap.Types.WORLD_SURFACE_WG, h, random) - 1;
                    if (surf >= sea - 1 && solid <= sea - 10) {
                        return new int[]{p[0], p[1], solid, surf};
                    }
                }
            }
            return null;
        });
        assertNotNull(oceanXZ, "Must locate a deep vanilla Overworld ocean column (depth >= 10)");

        int ox = oceanXZ[0];
        int oz = oceanXZ[1];
        int level = 1;
        int step = 1 << level; // 2
        int width = Far.SIZE * step; // 32
        int colX = Math.floorDiv(ox, width);
        int colZ = Math.floorDiv(oz, width);
        FarColumn col = new FarColumn();
        gen.farColumn(level, colX, colZ, col);

        int lx = Math.floorDiv(ox - colX * width, step);
        int lz = Math.floorDiv(oz - colZ * width, step);
        int waterVoxels = 0;
        int highestSolidY = Integer.MIN_VALUE;
        int highestWaterY = Integer.MIN_VALUE;
        for (int s = 0; s < col.sections.size(); s++) {
            LevelChunkSection sec = col.sections.get(s);
            if (sec == null) continue;
            int sy0 = (col.bottom + s) * width;
            for (int ly = 0; ly < 16; ly++) {
                int y0 = sy0 + ly * step;
                BlockState st = sec.getBlockState(lx, ly, lz);
                if (st.is(Blocks.WATER) || st.is(Blocks.ICE)) {
                    waterVoxels++;
                    highestWaterY = Math.max(highestWaterY, y0);
                } else if (!st.isAir() && y0 < 320) {
                    highestSolidY = Math.max(highestSolidY, y0);
                }
            }
        }
        assertTrue(waterVoxels >= 3 && highestWaterY >= highestSolidY + 6,
                "S9: Deep ocean at (" + ox + "," + oz + ", solid=" + oceanXZ[2] + ", surf=" + oceanXZ[3]
                        + ") must render multi-voxel water over real seabed, got waterVoxels=" + waterVoxels
                        + " highestWaterY=" + highestWaterY + " highestSolidY=" + highestSolidY);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(longs = {1729, 424242, 1, 42, -8675309})
    void naturalVentWithin512BlocksOfSpawn(long seed) throws Exception {
        AxisTestServer server = AxisTestServer.boot(tempDir.resolve("saves"), seed);
        try {
            var gen = AxisWorlds.generator(server);
            var spawn = AxisWorlds.world(server).getSharedSpawnPos();
            var sites = gen.transitions().nearbyCandidates(spawn, 512);
            int tried = 0;
            for (var anchor : sites) {
                tried++;
                int x = anchor.getX(), z = anchor.getZ();
                if (!gen.transitions().isVentOpenForCell(Math.floorDiv(x, AxisTransitions.VENT_CELL_SIZE),
                        Math.floorDiv(z, AxisTransitions.VENT_CELL_SIZE))) continue;
                int vineX = x + 1;
                int root = verifySourceVine(gen, AxisBands.Band.NETHER, vineX, z);
                int tip = verifySourceVine(gen, AxisBands.Band.OVERWORLD, vineX, z);
                int[][] offsets = {{1, 0}, {3, 1}, {2, 3}, {0, 2}};
                for (int tier = 0; tier < 13; tier++) {
                    int vx = x + offsets[tier % 4][0], vz = z + offsets[tier % 4][1];
                    var section = gen.generate(vx >> 4, -17 + tier, vz >> 4);
                    for (int y = 0; y < 16; y++) assertTrue(section.getBlockState(vx & 15, y, vz & 15).is(BlockTags.CLIMBABLE));
                }
                AxisMundi.LOGGER.info("[AxisVent] seed={} distance={} candidates={} root={} tip={} x={} z={}",
                        seed, Math.hypot(x - spawn.getX(), z - spawn.getZ()), tried, root, tip, x, z);
                return;
            }
            fail("No natural vent within 512 blocks of spawn on seed " + seed + " after " + tried + " candidates");
        } finally {
            server.stopAndJoin();
        }
    }

    private static int verifySourceVine(AxisGenerator gen, AxisBands.Band band, int x, int z) {
        boolean nether = band == AxisBands.Band.NETHER;
        int step = nether ? -1 : 1;
        int y = nether ? AxisBands.NETHER_MAX_Y : AxisBands.OVERWORLD_MIN_Y;
        LevelChunkSection section = null;
        for (;; y += step) {
            if (section == null || (y >> 4) != ((y - step) >> 4)) section = gen.generate(x >> 4, y >> 4, z >> 4);
            BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
            if (nether && !state.is(BlockTags.CLIMBABLE)) {
                assertTrue(state.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP));
                y++;
                break;
            }
            assertTrue(state.is(BlockTags.CLIMBABLE));
            if (!nether && state.is(Blocks.TWISTING_VINES)) break;
        }
        assertTrue(nether ? y < AxisBands.NETHER_OFFSET + 123 : y > -60);
        var snap = gen.extractor().getSnapshot(band, x >> 4, z >> 4);
        for (int dy = 0; dy <= 1; dy++) {
            int nativeY = y - band.offsetY() + dy;
            assertTrue(snap.sectionForNativeY(nativeY >> 4).states().get(x & 15, nativeY & 15, z & 15).isAir());
        }
        boolean walkable = false;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            int sideX = x + direction.getStepX(), sideZ = z + direction.getStepZ();
            var floor = gen.generate(sideX >> 4, (y - 1) >> 4, sideZ >> 4)
                    .getBlockState(sideX & 15, (y - 1) & 15, sideZ & 15);
            if (!floor.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP)
                    || !floor.getFluidState().isEmpty() || floor.is(Blocks.MAGMA_BLOCK)) continue;
            var feet = gen.generate(sideX >> 4, y >> 4, sideZ >> 4);
            var head = (y & 15) == 15 ? gen.generate(sideX >> 4, (y + 1) >> 4, sideZ >> 4) : feet;
            if (feet.getBlockState(sideX & 15, y & 15, sideZ & 15).isAir()
                    && head.getBlockState(sideX & 15, (y + 1) & 15, sideZ & 15).isAir()) {
                walkable = true;
                break;
            }
        }
        assertTrue(walkable, "No two-block-high exit beside the vine at " + new BlockPos(x, y, z));
        return y;
    }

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

            // 1. Closed candidates retain their mineable caps and the surrounding vanilla terrain.
            BlockPos ventSliceAnchor = verifyVentsAndSeamSubstitutions(server, gen, srcNether, srcOverworld);

            // 2. S10: Bidirectional mineable/traversable crossings between real usable positions in source layers.
            verifyMineableLowerCrossing(gen, 0, 0);
            verifyUpperCrossing(gen, 0, 0);
            verifyOuterEndUpperCrossing(gen, srcEnd);

            // 3. S2 + S7: Placed swamp hut bounds (capturing placement-time Y move) & cross-chunk fortress start.
            verifyS2SwampHutPlacedBounds(server, gen, srcOverworld);
            verifyCrossChunkFortressStructureStart(server, axis, gen, srcNether);

            // 4. /locate for stronghold, fortress, and End city returning vanilla XZ and shifted Y (S7).
            verifyLocateStructuresAndBiomes(server, axis, srcOverworld, srcNether, srcEnd);

            // 5. S8 + S9 + S15: farColumn sanity across all 8 LODs, main End, void ring, outer End, and deep ocean seabed.
            verifyFarColumnSanity(gen);
            verifyFarTreesDeterministic(gen);
            verifyS8AllEightLodsEndPlacement(gen);
            verifyS9OceanSeabedBelowWater(server, gen, srcOverworld);

            // 6. S7: Measured farColumn benchmark (cold, frontier sweep, warm passes separately).
            runFarColumnBenchmark(gen);

            // 7. Zero FULL promotions in all three hidden source levels throughout.
            assertZeroFullPromotions(server, "after all PR 2 assertions");

            // 8. Optional headless cross-section PNG rendering when -Daxismundi.renderSlices=<dir> is set.
            String renderDir = System.getProperty("axismundi.renderSlices", System.getenv("AXISMUNDI_RENDER_SLICES"));
            if (renderDir != null && !renderDir.isBlank()) {
                renderCrossSectionPngs(gen, srcEnd, Path.of(renderDir), ventSliceAnchor);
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

        int cellsChecked = 0;
        int approachesChecked = 0;
        BlockPos sliceAnchor = AxisTransitions.ventCandidateForCell(TEST_SEED, 0, 0);

        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                cellsChecked++;
                BlockPos anchor = AxisTransitions.ventCandidateForCell(TEST_SEED, dx, dz);
                if (transitions.isVentOpenForCell(dx, dz)) continue;
                sliceAnchor = anchor;
                if (approachesChecked < 3) {
                    int vx = anchor.getX();
                    int vz = anchor.getZ();
                    int cx = vx >> 4;
                    int cz = vz >> 4;
                    int lx = vx & 15;
                    int lz = vz & 15;
                    LevelChunkSection topTrans = gen.generate(cx, AxisBands.LOWER_TRANSITION_MAX_CUBE_Y, cz);
                    LevelChunkSection botTrans = gen.generate(cx, AxisBands.LOWER_TRANSITION_MIN_CUBE_Y, cz);
                    assertFalse(topTrans.getBlockState(lx, 15, lz).isAir(),
                            "S1: Mineable approach must leave -65 cap uncarved at " + anchor);
                    assertFalse(botTrans.getBlockState(lx, 0, lz).isAir(),
                            "S1: Mineable approach must leave -272 cap uncarved at " + anchor);
                    approachesChecked++;
                }
            }
        }

        assertTrue(approachesChecked > 0);
        // Exact bedrock-only seam substitutions at origin AND at the candidate vent column.
        assertExactSeamSubstitutions(server, gen, AxisBands.Band.NETHER, srcNether, 0, 0);
        assertExactSeamSubstitutions(server, gen, AxisBands.Band.OVERWORLD, srcOverworld, 0, 0);
        assertExactSeamSubstitutions(server, gen, AxisBands.Band.NETHER, srcNether, sliceAnchor.getX() >> 4, sliceAnchor.getZ() >> 4);
        assertExactSeamSubstitutions(server, gen, AxisBands.Band.OVERWORLD, srcOverworld, sliceAnchor.getX() >> 4, sliceAnchor.getZ() >> 4);

        // N2: Verify vanilla twisting vines used for open vents are climbable in live server registries.
        assertTrue(Blocks.TWISTING_VINES.defaultBlockState().is(BlockTags.CLIMBABLE),
                "N2: TWISTING_VINES must be in BlockTags.CLIMBABLE");
        assertTrue(Blocks.TWISTING_VINES_PLANT.defaultBlockState().is(BlockTags.CLIMBABLE),
                "N2: TWISTING_VINES_PLANT must be in BlockTags.CLIMBABLE");

        AxisMundi.LOGGER.info(
                "[AxisPR2Test] S1 verified across {} vanilla vent cells; exact seam substitutions verified at origin and {}",
                cellsChecked, sliceAnchor);
        return sliceAnchor;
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
        // S10: Traverse between real usable standing positions (solid floor + 2-high air) in the actual
        // Nether layer (Y <= -278) and actual Overworld layer (surface Y >= 0).
        int owSurfaceY = gen.surfaceY((cx << 4) + 8, (cz << 4) + 8);
        int minCy = AxisBands.NETHER_MIN_CUBE_Y + 2; // -23 (-368..-353) well into Nether caverns
        int maxCy = Math.floorDiv(Math.max(owSurfaceY + 16, 96), 16);
        int cubeCount = maxCy - minCy + 1;
        LevelChunkSection[] sections = new LevelChunkSection[cubeCount];
        for (int cy = minCy; cy <= maxCy; cy++) {
            sections[cy - minCy] = gen.generate(cx, cy, cz);
        }

        int minY = minCy << 4;
        int height = cubeCount * 16;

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

        int[] netherStand = findUsableStandingPos(sections, minY, height, minY + 1, AxisBands.NETHER_ROOF_SEAM_MIN_Y - 1);
        int[] owStand = findUsableStandingPos(sections, minY, height, AxisBands.OVERWORLD_FLOOR_SEAM_MAX_Y + 1, minY + height - 3);
        assertNotNull(netherStand, "S10: Must find a real usable standing position inside Nether layer (Y <= -278)");
        assertNotNull(owStand, "S10: Must find a real usable standing position inside Overworld layer (Y >= -59)");

        assertTrue(hasMineable2HighPathBetween(sections, height, netherStand, owStand),
                "S10: Must have continuous mineable path from Nether standing Y=" + (minY + netherStand[1])
                        + " to Overworld standing Y=" + (minY + owStand[1]));
        assertTrue(hasMineable2HighPathBetween(sections, height, owStand, netherStand),
                "S10: Must have continuous mineable path from Overworld standing Y=" + (minY + owStand[1])
                        + " to Nether standing Y=" + (minY + netherStand[1]));
        AxisMundi.LOGGER.info(
                "[AxisPR2Test] S10 lower crossing verified in column ({},{}): Nether stand Y={} <-> Overworld stand Y={}",
                cx, cz, minY + netherStand[1], minY + owStand[1]);
    }

    @Nullable
    private static int[] findUsableStandingPos(
            LevelChunkSection[] sections, int minY, int height, int searchMinWorldY, int searchMaxWorldY) {
        int relMin = Math.max(1, searchMinWorldY - minY);
        int relMax = Math.min(height - 3, searchMaxWorldY - minY);
        for (int ry = relMax; ry >= relMin; ry--) {
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    BlockState floor = sections[(ry - 1) >> 4].getBlockState(lx, (ry - 1) & 15, lz);
                    BlockState feet = sections[ry >> 4].getBlockState(lx, ry & 15, lz);
                    BlockState head = sections[(ry + 1) >> 4].getBlockState(lx, (ry + 1) & 15, lz);
                    if (!floor.isAir() && floor.getFluidState().isEmpty() && feet.isAir() && head.isAir()) {
                        return new int[]{lx, ry, lz};
                    }
                }
            }
        }
        return null;
    }

    private static boolean hasMineable2HighPathBetween(
            LevelChunkSection[] sections, int height, int[] from, int[] to) {
        boolean[][][] visited = new boolean[16][height][16];
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        visited[from[0]][from[1]][from[2]] = true;
        queue.add(from);
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
        while (!queue.isEmpty()) {
            int[] cur = queue.poll();
            int x = cur[0], y = cur[1], z = cur[2];
            if (x == to[0] && y == to[1] && z == to[2]) return true;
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
        // S10: Traverse between real usable standing positions on Overworld terrain (Y < 320) and
        // End island terrain (Y >= 640), crossing both seams (319/320 and 639/640) and full Upper Transition.
        int owSurfaceY = gen.surfaceY((cx << 4) + 8, (cz << 4) + 8);
        int minCy = Math.floorDiv(Math.max(AxisBands.OVERWORLD_MIN_Y, owSurfaceY - 16), 16);
        int maxCy = 46; // Y 736..751 (well above End island top ~705)
        int cubeCount = maxCy - minCy + 1;
        LevelChunkSection[] sections = new LevelChunkSection[cubeCount];
        for (int cy = minCy; cy <= maxCy; cy++) {
            sections[cy - minCy] = gen.generate(cx, cy, cz);
            if (cy >= AxisBands.UPPER_TRANSITION_MIN_CUBE_Y && cy <= AxisBands.UPPER_TRANSITION_MAX_CUBE_Y) {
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
        }
        int minY = minCy << 4;
        int height = cubeCount * 16;
        int[] owStand = findUsableStandingPos(sections, minY, height, minY + 1, AxisBands.OVERWORLD_MAX_Y);
        int[] endStand = findUsableStandingPos(sections, minY, height, AxisBands.END_MIN_Y, minY + height - 3);
        assertNotNull(owStand, "S10: Must find usable standing position in Overworld layer (< 320) at (" + cx + "," + cz + ")");
        assertNotNull(endStand, "S10: Must find usable standing position in End layer (>= 640) at (" + cx + "," + cz + ")");

        assertTrue(hasMineable2HighPathBetween(sections, height, owStand, endStand),
                "S10: Must have continuous Overworld (Y=" + (minY + owStand[1]) + ") -> End (Y=" + (minY + endStand[1]) + ") crossing");
        assertTrue(hasMineable2HighPathBetween(sections, height, endStand, owStand),
                "S10: Must have continuous End (Y=" + (minY + endStand[1]) + ") -> Overworld (Y=" + (minY + owStand[1]) + ") crossing");
        AxisMundi.LOGGER.info(
                "[AxisPR2Test] S10 upper crossing verified in column ({},{}): Overworld stand Y={} <-> End stand Y={}",
                cx, cz, minY + owStand[1], minY + endStand[1]);
    }

    private static void verifyOuterEndUpperCrossing(AxisGenerator gen, ServerLevel srcEnd) {
        // Pick an outer End column (cx >= 64 -> x >= 1024) using pure-noise End density (zero wasted chunk loads).
        var endDensity = srcEnd.getChunkSource().randomState().router().finalDensity();
        for (int cx = 64; cx <= 84; cx++) {
            for (int cz = -4; cz <= 4; cz++) {
                int wx = (cx << 4) + 8;
                int wz = (cz << 4) + 8;
                boolean noiseSolid = false;
                for (int ny = 36; ny <= 72 && !noiseSolid; ny += 4) {
                    if (endDensity.compute(new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(wx, ny, wz)) > 0.0) {
                        noiseSolid = true;
                    }
                }
                if (!noiseSolid) continue;
                boolean hasEndFloor = false;
                for (int cy = 41; cy <= 45 && !hasEndFloor; cy++) {
                    if (!gen.generate(cx, cy, cz).hasOnlyAir()) hasEndFloor = true;
                }
                if (hasEndFloor) {
                    verifyUpperCrossing(gen, cx, cz);
                    return;
                }
            }
        }
        fail("S10: Must locate an outer End island column (cx=64..84) to verify islet-band upper crossing");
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

        // From the Overworld layer (where a player, the server console and RCON usually stand), /locate biome still
        // finds the other layers' biomes, inside their own bands. A generic 3D spiral only reaches ±256 blocks of the
        // origin, so it never found the End's biomes and only reached Nether biomes in the lower transition.
        Pair<BlockPos, Holder<Biome>> endFromOverworld = onServerGet(server, () ->
                axis.findClosestBiome3d(b -> b.is(Biomes.END_HIGHLANDS), new BlockPos(0, 64, 0), 6400, 32, 64));
        assertNotNull(endFromOverworld, "findClosestBiome3d from the Overworld layer must find end_highlands");
        assertTrue(endFromOverworld.getFirst().getY() >= AxisBands.END_MIN_Y && endFromOverworld.getFirst().getY() <= AxisBands.END_MAX_Y,
                "End biome located from the Overworld must be in the End band, got " + endFromOverworld.getFirst());

        Pair<BlockPos, Holder<Biome>> netherFromOverworld = onServerGet(server, () ->
                axis.findClosestBiome3d(b -> b.is(Biomes.NETHER_WASTES), new BlockPos(0, 64, 0), 6400, 32, 64));
        assertNotNull(netherFromOverworld, "findClosestBiome3d from the Overworld layer must find nether_wastes");
        assertTrue(netherFromOverworld.getFirst().getY() >= AxisBands.NETHER_MIN_Y
                        && netherFromOverworld.getFirst().getY() <= AxisBands.NETHER_MAX_Y,
                "Nether biome located from the Overworld must be in the Nether band, got " + netherFromOverworld.getFirst());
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
            if (level <= AxisFarColumn.MAX_END_LOD_LEVEL) {
                assertTrue(endBlocks > 0, "farColumn(level=" + level + ", 0, 0) must contain main End island END_STONE silhouette");
            } else {
                assertEquals(0, endBlocks, "farColumn(level=" + level + ", 0, 0) must omit coarse End geometry above MAX_END_LOD_LEVEL");
            }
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

    /**
     * Far trees come out the same whatever the source levels have extracted: a level 1 column (whose crowns reach over
     * its edges into its neighbours) is made with every neighbouring Overworld snapshot cold, then again with all of
     * them warm, and the two must be byte for byte the same. Checks columns until a few hold trees.
     */
    private static void verifyFarTreesDeterministic(AxisGenerator gen) {
        int checked = 0, withTrees = 0;
        for (int i = 0; i < 48 && withTrees < 3; i++) {
            int colX = (i % 8) * 5 - 20, colZ = (i / 8) * 7 - 21;
            gen.extractor().clearCache();
            FarColumn cold = new FarColumn();
            gen.farColumn(1, colX, colZ, cold);
            // Level 1 columns are 32 blocks: two chunks a side, and one more all round for the crowns over the edges.
            for (int cx = colX * 2 - 1; cx <= colX * 2 + 2; cx++) {
                for (int cz = colZ * 2 - 1; cz <= colZ * 2 + 2; cz++) gen.extractor().getSnapshot(AxisBands.Band.OVERWORLD, cx, cz);
            }
            FarColumn warm = new FarColumn();
            gen.farColumn(1, colX, colZ, warm);
            checked++;
            assertEquals(cold.bottom, warm.bottom, "far column " + colX + ", " + colZ + " bottom, cold vs warm neighbours");
            assertArrayEquals(cold.drops, warm.drops, "far column " + colX + ", " + colZ + " drops, cold vs warm neighbours");
            assertEquals(cold.sections.size(), warm.sections.size(), "far column " + colX + ", " + colZ + " sections");
            boolean leaves = false;
            for (int s = 0; s < cold.sections.size(); s++) {
                LevelChunkSection a = cold.sections.get(s), b = warm.sections.get(s);
                assertEquals(a == null, b == null, "far column " + colX + ", " + colZ + " section " + s);
                if (a == null) continue;
                assertArrayEquals(io.github.pirut.chunks3.CubeCodec.sectionBytes(a), io.github.pirut.chunks3.CubeCodec.sectionBytes(b),
                        "far column " + colX + ", " + colZ + " section " + s + " bytes, cold vs warm neighbours");
                leaves |= a.getStates().maybeHas(state -> state.is(BlockTags.LEAVES) || state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock);
            }
            if (leaves) withTrees++;
        }
        assertTrue(withTrees > 0, "none of " + checked + " far columns checked holds trees");
        AxisMundi.LOGGER.info("[AxisPR2Test] far trees deterministic across warm and cold neighbours ({} columns, {} with trees)", checked, withTrees);
    }

    private static void runFarColumnBenchmark(AxisGenerator gen) {
        AxisFarColumn builder = gen.farColumnBuilder();
        // JIT warmup before measurement.
        builder.clearCache();
        gen.farColumn(1, 100, 100, new FarColumn());
        gen.farColumn(2, 100, 100, new FarColumn());

        for (int level : new int[]{1, 2, 3, 4, 8}) {
            // 1. Cold single-column pass (disjoint columns, cleared cache).
            builder.clearCache();
            builder.resetExactSampleCount();
            int[][] coldCoords = {{0, 0}, {15, 0}, {35, 0}, {2, 2}};
            long[] coldNs = new long[coldCoords.length];
            int maxSections = 0;
            for (int i = 0; i < coldCoords.length; i++) {
                FarColumn out = new FarColumn();
                long t0 = System.nanoTime();
                gen.farColumn(level, coldCoords[i][0], coldCoords[i][1], out);
                coldNs[i] = System.nanoTime() - t0;
                maxSections = Math.max(maxSections, out.sections.size());
            }
            long coldExactSamples = builder.exactSampleCount();
            logBenchStats("COLD", level, coldNs, maxSections, coldExactSamples);

            // 2. Contiguous 4x4 frontier sweep (16 adjacent columns sharing world-aligned corners).
            builder.clearCache();
            builder.resetExactSampleCount();
            int n = 16;
            long[] sweepNs = new long[n];
            int idx = 0;
            for (int cz = 0; cz < 4; cz++) {
                for (int cx = 0; cx < 4; cx++) {
                    FarColumn out = new FarColumn();
                    long t0 = System.nanoTime();
                    gen.farColumn(level, cx, cz, out);
                    sweepNs[idx++] = System.nanoTime() - t0;
                    maxSections = Math.max(maxSections, out.sections.size());
                }
            }
            long sweepExactSamples = builder.exactSampleCount();
            double sweepSamplesPerCol = (double) sweepExactSamples / n;
            logBenchStats("FRONTIER_4x4", level, sweepNs, maxSections, sweepExactSamples);
            if (level <= 2) {
                assertTrue(sweepSamplesPerCol <= 2.6,
                        "S7+N3: LOD" + level + " 4x4 frontier sweep must average <= 2.6 exact samples/col, got " + sweepSamplesPerCol);
            } else {
                assertTrue(sweepSamplesPerCol <= 1.6,
                        "S7: LOD" + level + " 4x4 frontier sweep must average <= 1.6 exact samples/col, got " + sweepSamplesPerCol);
            }

            // 3. Warm pass over the same 4x4 grid (cache-resident corners -> 0 exact samples).
            builder.resetExactSampleCount();
            long[] warmNs = new long[n];
            idx = 0;
            for (int cz = 0; cz < 4; cz++) {
                for (int cx = 0; cx < 4; cx++) {
                    FarColumn out = new FarColumn();
                    long t0 = System.nanoTime();
                    gen.farColumn(level, cx, cz, out);
                    warmNs[idx++] = System.nanoTime() - t0;
                }
            }
            long warmExactSamples = builder.exactSampleCount();
            assertEquals(0L, warmExactSamples, "S7: Warm farColumn pass must reuse cached world-aligned samples (0 new samples)");
            logBenchStats("WARM_4x4", level, warmNs, maxSections, warmExactSamples);
        }
    }

    private static void logBenchStats(String pass, int level, long[] samplesNs, int maxSections, long exactSamples) {
        Arrays.sort(samplesNs);
        double minMs = samplesNs[0] / 1_000_000.0;
        double medMs = samplesNs[samplesNs.length / 2] / 1_000_000.0;
        double p95Ms = samplesNs[(int) Math.ceil(samplesNs.length * 0.95) - 1] / 1_000_000.0;
        double maxMs = samplesNs[samplesNs.length - 1] / 1_000_000.0;
        double avgMs = Arrays.stream(samplesNs).average().orElse(0.0) / 1_000_000.0;
        AxisMundi.LOGGER.info(
                "[AxisFarColumnBenchmark] pass={} level={} n={} maxSections={} exactSamples={} ({}/col) avg={}ms min={}ms median={}ms p95={}ms max={}ms",
                pass, level, samplesNs.length, maxSections, exactSamples,
                String.format("%.2f", (double) exactSamples / samplesNs.length),
                String.format("%.2f", avgMs),
                String.format("%.2f", minMs),
                String.format("%.2f", medMs),
                String.format("%.2f", p95Ms),
                String.format("%.2f", maxMs));
    }

    // ---------------------------------------------------------------------------------------------
    // 7. Optional headless cross-section PNG renderer for PR screenshots
    // ---------------------------------------------------------------------------------------------

    private static void renderCrossSectionPngs(
            AxisGenerator gen, ServerLevel srcEnd, Path outDir, BlockPos ventAnchor) throws IOException {
        Files.createDirectories(outDir);

        // S10 Slice 1: Real Nether caverns (-330..-278) + Nether roof seam (-277..-273) + Lower Transition
        // (-272..-65) + Overworld floor seam (-64..-60) + real Overworld deepslate/caverns (-59..-25).
        int centerX = ventAnchor != null ? ventAnchor.getX() : 0;
        int sliceZ = ventAnchor != null ? ventAnchor.getZ() : 0;
        renderSlice(gen, outDir.resolve("lower-transition-slice.png"),
                centerX - 64, centerX + 63, -330, -25, sliceZ, 3,
                "Axis Mundi Lower Transition (Y -330..-25, Z=" + sliceZ + ")",
                new int[]{-277, -273, -272, -65, -64, -60},
                new String[]{"Nether roof seam (-277..-273)", "", "Lower transition (-272..-65)", "", "Overworld floor seam (-64..-60)", ""});

        // S10 Slice 2: Real Overworld surface terrain (Y 55..319) + 319/320 seam + ramping End-stone islets
        // (Y 336..607) + 639/640 seam + real outer End island (Y 656..735) in one continuous vertical slice.
        var endDensity = srcEnd.getChunkSource().randomState().router().finalDensity();
        int bestXStart = 1008;
        int bestZ = 0;
        int bestScore = -1;
        for (int z = -96; z <= 160; z += 4) {
            int endHits = 0;
            for (int x = bestXStart; x < bestXStart + 256; x += 8) {
                for (int ny = 32; ny <= 76; ny += 8) {
                    if (endDensity.compute(new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(x, ny, z)) > 0.0) {
                        endHits++;
                    }
                }
            }
            if (endHits < 6) continue;
            int isletHits = 0;
            for (int x = bestXStart; x < bestXStart + 256; x += 4) {
                for (int y = AxisTransitions.ISLET_MIN_Y; y <= AxisTransitions.ISLET_MAX_Y; y += 4) {
                    if (!gen.transitions().sampleUpperBlock(x, y, z).isAir()) isletHits++;
                }
            }
            int score = isletHits * 4 + endHits * 10;
            if (score > bestScore) {
                bestScore = score;
                bestZ = z;
            }
        }
        renderSlice(gen, outDir.resolve("upper-transition-slice.png"),
                bestXStart, bestXStart + 255, 55, 735, bestZ, 2,
                "Axis Mundi Overworld -> Upper Transition -> Outer End (X " + bestXStart + ".." + (bestXStart + 255) + ", Y 55..735, Z=" + bestZ + ")",
                new int[]{319, 320, 480, 600, 639, 640},
                new String[]{"Overworld top (319)", "Upper transition (320..639)", "Y 480", "Y 600", "", "End floor (640)"});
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
            if (worldY >= 55) return new Color(0x74, 0xA6, 0xE8);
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
        if (b == Blocks.GRASS_BLOCK) return new Color(0x5B, 0x9A, 0x42);
        if (b == Blocks.DIRT || b == Blocks.COARSE_DIRT || b == Blocks.PODZOL) return new Color(0x86, 0x60, 0x43);
        if (b == Blocks.SAND || b == Blocks.SANDSTONE) return new Color(0xDB, 0xD3, 0xA0);
        if (b == Blocks.SNOW_BLOCK || b == Blocks.SNOW || b == Blocks.POWDER_SNOW) return new Color(0xEC, 0xF4, 0xF8);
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
