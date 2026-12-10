package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Random;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

/**
 * Verifies exact parity of the compiled analytic/fused {@link VanillaTerrain} fast path, O(1) compiled 5D
 * biome lookup, batch {@link OverworldGenerator#farGrid}/{@link OverworldGenerator#columnGrid}, fast
 * {@link FarSurfacePacket} codec/accessors, compact {@link SurfaceGenerator#farPreview}, and
 * {@link HighlandsGenerator#farBlocks()}.
 */
class VanillaTerrainCompiledTest {
    private static final int[][] COORDS = {
            {0, 0}, {1248, 1600}, {-2064, -4080}, {3000, -2000}, {-6000, 4000},
            {9000, 9000}, {-12000, -3000}, {20000, 5000}, {-3216, -6000}, {5100, -700},
            {800, 4000}, {776, -996}, {-400, 1200}, {15400, -8200}, {-24000, 18000}
    };

    @Test void compiledFastPathMatchesVanillaAstOnSmoothHeightExactHeightAndBiomes() {
        Registry<Biome> biomes = SurfacePacketFixtures.biomes();
        var lookup = VanillaRegistries.createLookup();
        VanillaTerrain fast = new VanillaTerrain(lookup, biomes, 12345L, true);
        VanillaTerrain ref = new VanillaTerrain(lookup, biomes, 12345L, false);
        assertTrue(fast.compiledFastPath(), "vanilla overworld activates compiled fast path");
        assertTrue(fast.compiledBiomesActive(), "vanilla overworld activates compiled 5D biome lookup");
        assertTrue(fast.airBound());
        assertTrue(fast.octaveBound());
        assertFalse(ref.compiledFastPath(), "airBound=false uses reference AST");
        assertFalse(ref.compiledBiomesActive(), "airBound=false uses vanilla RTree");

        for (int[] base : COORDS) {
            for (int dz = -12; dz <= 12; dz += 6) for (int dx = -12; dx <= 12; dx += 6) {
                int x = base[0] + dx, z = base[1] + dz;
                int refSmooth = ref.farHeight(x, z, true);
                assertEquals(refSmooth, fast.farHeightSmooth(x, z), "smooth height at " + x + "," + z);
                assertEquals(refSmooth, fast.farHeight(x, z, true), "farHeight(true) at " + x + "," + z);

                int refHeight = ref.height(x, z);
                int fastHeight = fast.height(x, z);
                assertEquals(refHeight, fastHeight, "exact 3D height at " + x + "," + z);

                int by = Math.max(refHeight, OverworldGenerator.SEA);
                assertSame(ref.biome(x, by, z), fast.biome(x, by, z), "surface biome at " + x + "," + by + "," + z);
                assertSame(ref.biome(x, 16, z), fast.biome(x, 16, z), "underground biome at " + x + ",16," + z);
            }
        }
    }

    @Test void compiledBiomesMatchesVanillaRTreeOnTenThousandRandomCoords() {
        Registry<Biome> biomes = SurfacePacketFixtures.biomes();
        var lookup = VanillaRegistries.createLookup();
        VanillaTerrain fast = new VanillaTerrain(lookup, biomes, 77777L, true);
        VanillaTerrain ref = new VanillaTerrain(lookup, biomes, 77777L, false);
        assertTrue(fast.compiledBiomesActive(), "compiled 5D biome table must be active");
        assertFalse(ref.compiledBiomesActive(), "reference uses vanilla RTree");

        Random rng = new Random(0xC0FFEE1234L);
        for (int i = 0; i < 10_000; i++) {
            int x = rng.nextInt(-200_000, 200_000);
            int z = rng.nextInt(-200_000, 200_000);
            int y = i < 7_000 ? rng.nextInt(40, 220) : rng.nextInt(-64, 80);
            assertSame(ref.biome(x, y, z), fast.biome(x, y, z),
                    "biome mismatch at #" + i + " (" + x + "," + y + "," + z + ")");
        }
    }

    @Test void bandLimitedHeightsTrackFull3DAndSmoothAndStayConsistent() {
        Registry<Biome> biomes = SurfacePacketFixtures.biomes();
        var lookup = VanillaRegistries.createLookup();
        VanillaTerrain fast = new VanillaTerrain(lookup, biomes, 12345L, true);
        VanillaTerrain ref = new VanillaTerrain(lookup, biomes, 12345L, false);
        long diffL2 = 0, diffL3 = 0, diffL4 = 0, diffL5 = 0, diffL8 = 0;
        int n = 0;
        for (int[] base : COORDS) {
            for (int dz = -64; dz <= 64; dz += 32) for (int dx = -64; dx <= 64; dx += 32) {
                int x = (base[0] & ~7) + dx + 4, z = (base[1] & ~7) + dz + 4;
                int full = ref.farHeight(x, z, false);
                int refSmooth = ref.farHeight(x, z, true);
                int l2 = fast.farHeight(x, z, 2);
                int l3 = fast.farHeight(x, z, 3);
                int l4 = fast.farHeight(x, z, 4);
                int l5 = fast.farHeightSmooth(x, z, 5);
                int l8 = fast.farHeightSmooth(x, z, 8);
                assertEquals(l3, fast.farHeight(x, z, false), "farHeight(false) matches level 3");
                diffL2 += Math.abs(l2 - full);
                diffL3 += Math.abs(l3 - full);
                diffL4 += Math.abs(l4 - full);
                diffL5 += Math.abs(l5 - refSmooth);
                diffL8 += Math.abs(l8 - refSmooth);
                n++;
            }
        }
        assertTrue(diffL2 / (double) n < 1.5, "L2 mean error vs full 3D: " + diffL2 / (double) n);
        assertTrue(diffL3 / (double) n < 2.0, "L3 mean error vs full 3D: " + diffL3 / (double) n);
        assertTrue(diffL4 / (double) n < 3.0, "L4 mean error vs full 3D: " + diffL4 / (double) n);
        assertTrue(diffL5 / (double) n < 2.5, "L5 mean error vs exact smooth: " + diffL5 / (double) n);
        assertTrue(diffL8 / (double) n < 4.0, "L8 mean error vs exact smooth: " + diffL8 / (double) n);
    }

    @Test void batchFarGridAndColumnGridMatchPointwiseContract() {
        OverworldGenerator g = OverworldGeneratorTest.generator();
        for (int level : new int[] {0, 1, 2, 3, 4, 5, 7}) {
            int v = 1 << level, width = 16 * v, half = v >> 1;
            int colX = Math.floorDiv(3000, width), colZ = Math.floorDiv(-2000, width);
            int x0 = colX * width, z0 = colZ * width;
            for (boolean preview : level >= 3 ? new boolean[] {false, true} : new boolean[] {false}) {
                int[] bg = new int[324], bw = new int[324];
                SurfaceGenerator.Surface[] bs = new SurfaceGenerator.Surface[256];
                g.farGrid(level, x0, z0, preview, bg, bw, bs);

                int[] pg = new int[324], pw = new int[324], sample = new int[2];
                for (int j = 0; j < 18; j++) for (int i = 0; i < 18; i++) {
                    int wx = x0 + (i - 1) * v + half, wz = z0 + (j - 1) * v + half;
                    if (preview) g.previewGround(level, wx, wz, sample);
                    else g.farGround(level, wx, wz, sample);
                    int floor = sample[1] == SurfaceGenerator.DRY ? Integer.MIN_VALUE : sample[1] - width;
                    pg[j * 18 + i] = Math.max(sample[0], floor);
                    pw[j * 18 + i] = sample[1];
                }
                if (level == 2 && VanillaTerrain.BAND_LIMIT) {
                    long hErr = 0;
                    int waterAgree = 0, biomeAgree = 0;
                    for (int k = 0; k < 324; k++) {
                        hErr += Math.abs(pg[k] - bg[k]);
                        if (pw[k] == bw[k]) waterAgree++;
                    }
                    for (int cz = 0; cz < 16; cz++) for (int cx = 0; cx < 16; cx++) {
                        int idx = (cz + 1) * 18 + cx + 1, cell = cz * 16 + cx;
                        int wx = x0 + cx * v + half, wz = z0 + cz * v + half;
                        int slope = (Math.abs(pg[idx + 1] - pg[idx - 1]) + Math.abs(pg[idx + 18] - pg[idx - 18])) / v;
                        var expected = g.farSurface(level, wx, wz, pg[idx], pw[idx], slope);
                        if (expected.biome() == bs[cell].biome()) biomeAgree++;
                    }
                    assertTrue(hErr / 324.0 < 2.0, "L2 band-limited mean height err: " + hErr / 324.0);
                    assertTrue(waterAgree >= 305, "L2 water agreement: " + waterAgree + "/324");
                    assertTrue(biomeAgree >= 240, "L2 biome agreement: " + biomeAgree + "/256");
                } else {
                    assertArrayEquals(pg, bg, "ground mismatch at level=" + level + " preview=" + preview);
                    assertArrayEquals(pw, bw, "water mismatch at level=" + level + " preview=" + preview);
                    int surfaceMatch = 0;
                    for (int cz = 0; cz < 16; cz++) for (int cx = 0; cx < 16; cx++) {
                        int idx = (cz + 1) * 18 + cx + 1, cell = cz * 16 + cx;
                        int wx = x0 + cx * v + half, wz = z0 + cz * v + half;
                        int slope = (Math.abs(pg[idx + 1] - pg[idx - 1]) + Math.abs(pg[idx + 18] - pg[idx - 18])) / v;
                        var expected = preview ? g.previewSurface(level, wx, wz, pg[idx], pw[idx], slope)
                                : g.farSurface(level, wx, wz, pg[idx], pw[idx], slope);
                        if (level == 1 && VanillaTerrain.BAND_LIMIT) {
                            if (expected.equals(bs[cell])) surfaceMatch++;
                        } else {
                            assertEquals(expected, bs[cell], "surface mismatch at level=" + level + " preview=" + preview + " cell=" + cell);
                        }
                    }
                    if (level == 1 && VanillaTerrain.BAND_LIMIT) {
                        assertTrue(surfaceMatch >= 250, "L1 5x5 interpolated climate surface agreement: " + surfaceMatch + "/256");
                    }
                }
            }
        }

        // Verify near columnGrid matches ground() + surface().
        int x0 = 1248 & ~15, z0 = 1600 & ~15;
        int[] ch = new int[324], cw = new int[324];
        SurfaceGenerator.Surface[] cs = new SurfaceGenerator.Surface[256];
        Strata.Layers[] cl = new Strata.Layers[256];
        g.columnGrid(x0, z0, ch, cw, cs, cl);
        int[] sample = new int[2];
        for (int dz = -1; dz <= 16; dz++) for (int dx = -1; dx <= 16; dx++) {
            g.ground(x0 + dx, z0 + dz, sample);
            int idx = (dz + 1) * 18 + dx + 1;
            assertEquals(sample[0], ch[idx]);
            assertEquals(sample[1], cw[idx]);
        }
        for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
            int idx = (dz + 1) * 18 + dx + 1, cell = dz * 16 + dx;
            int slope = Math.abs(ch[idx + 1] - ch[idx - 1]) + Math.abs(ch[idx + 18] - ch[idx - 18]);
            assertEquals(g.surface(x0 + dx, z0 + dz, ch[idx], cw[idx], slope), cs[cell]);
            assertNull(cl[cell]);
        }
    }

    @Test void denseSingleValueStoneAndEmptyTreeSkipProduceValidColumns() {
        OverworldGenerator g = OverworldGeneratorTest.generator();
        for (int level : new int[] {1, 2}) {
            int width = 16 << level;
            for (int[] at : new int[][] {{0, 0}, {3000, -2000}, {-6000, 4000}, {-2064, -4080}}) {
                FarColumn col = new FarColumn();
                g.farColumnCompact(level, Math.floorDiv(at[0], width), Math.floorDiv(at[1], width), col);
                assertNull(col.packet, "L" + level + " uses dense sections");
                assertFalse(col.sections.isEmpty(), "L" + level + " produces sections");
                boolean anyNonNull = false;
                for (LevelChunkSection sec : col.sections) {
                    if (sec != null) {
                        anyNonNull = true;
                        assertFalse(sec.hasOnlyAir(), "non-null section must not have only air");
                    }
                }
                assertTrue(anyNonNull, "column has solid terrain");
            }
        }
    }

    @Test void compactFarPreviewAndPacketFastCodecAccessorsAndHighlandsFarBlocks() throws Exception {
        OverworldGenerator g = OverworldGeneratorTest.generator();
        IdMap<Holder<Biome>> ids = SurfacePacketFixtures.biomes().asHolderIdMap();

        FarColumn preview = new FarColumn();
        g.farPreview(5, 2, -3, preview);
        assertNotNull(preview.packet, "farPreview at level >= 3 emits compact packet");
        assertTrue(preview.sections.isEmpty(), "compact farPreview skips dense section materialization");

        FarSurfacePacket original = preview.packet;
        FarSurfacePacket edited = original.withEdits(0L, 1L, List.of(
                new FarSurfacePacket.Edit(3, 5, 7, Blocks.STONE_BRICKS.defaultBlockState()),
                new FarSurfacePacket.Edit(1, 0, 2, Blocks.GOLD_BLOCK.defaultBlockState())));
        assertEquals(2, edited.editCount());
        FarSurfacePacket decoded = FarSurfacePacket.decode(edited.encode(ids), ids);

        assertEquals(edited.level(), decoded.level());
        assertEquals(edited.bottom(), decoded.bottom());
        assertEquals(edited.height(), decoded.height());
        assertEquals(edited.revision(), decoded.revision());
        int[] rawOffsets = decoded.rawOffsets();
        long[] rawRuns = decoded.rawRuns();
        assertEquals(257, rawOffsets.length);
        for (int cell = 0; cell < 256; cell++) {
            int first = decoded.firstRun(cell), after = decoded.afterLastRun(cell);
            assertEquals(first, rawOffsets[cell]);
            assertEquals(after, rawOffsets[cell + 1]);
            for (int r = first; r < after; r++) {
                assertEquals(Block.getId(decoded.runState(r)), decoded.runStateId(r));
                assertEquals(decoded.runEnd(r), (int) (rawRuns[r] >>> 32));
                assertEquals(decoded.runStateId(r), (int) rawRuns[r]);
            }
        }
        assertEquals(Blocks.STONE_BRICKS.defaultBlockState(), decoded.block(3, 5, 7));
        assertEquals(Blocks.GOLD_BLOCK.defaultBlockState(), decoded.block(1, 0, 2));

        assertTrue(new HighlandsGenerator(42L, SurfacePacketFixtures.biomes()).farBlocks());
    }
}
