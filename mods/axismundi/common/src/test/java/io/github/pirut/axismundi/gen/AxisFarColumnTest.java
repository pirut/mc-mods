package io.github.pirut.axismundi.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link AxisFarColumn} covering N1 (bounded atomic two-generation cache across
 * rotations & promotions) and N3 (LOD 2 interior island preservation & local shoreline water).
 */
class AxisFarColumnTest {

    @Test
    void n1_heightCacheStaysBoundedAcrossManyRotationsAndPromotions() {
        int cap = 32;
        AxisFarColumn.HeightCache cache = new AxisFarColumn.HeightCache(cap);

        // Reproduce Sol's exact N1 scenario repeatedly across 40 rotations:
        // fill current to capacity, then promote every key from previous, then fill again.
        long nextKey = 0;
        for (int round = 0; round < 40; round++) {
            long roundStart = nextKey;
            for (int i = 0; i < cap; i++) {
                long k = nextKey++;
                cache.put(k, AxisFarColumn.packColumn(64 + (int) (k & 31), Integer.MIN_VALUE));
                assertTrue(cache.currentSize() <= cap,
                        "N1: current generation exceeded capacity after insert: " + cache.currentSize());
                assertTrue(cache.totalSize() <= 2 * cap,
                        "N1: total cache size exceeded 2*cap after insert: " + cache.totalSize());
            }

            // Promote keys from the prior round (now in previous generation) while current is full.
            if (round > 0) {
                long prevStart = roundStart - cap;
                for (int i = 0; i < cap; i++) {
                    cache.getAndPromote(prevStart + i);
                    assertTrue(cache.currentSize() <= cap,
                            "N1: current generation exceeded capacity after promotion: " + cache.currentSize());
                    assertTrue(cache.previousSize() <= cap,
                            "N1: previous generation exceeded capacity after promotion: " + cache.previousSize());
                    assertTrue(cache.totalSize() <= 2 * cap,
                            "N1: total cache size exceeded 2*cap after promotion: " + cache.totalSize());
                }
            }
        }

        // Verify hot keys are still retrievable and total entries remain strictly bounded.
        long hotKey = nextKey + 10_000;
        long hotVal = AxisFarColumn.packColumn(72, 62);
        cache.put(hotKey, hotVal);
        Long got = cache.getAndPromote(hotKey);
        assertNotNull(got);
        assertEquals(hotVal, got.longValue());
        assertTrue(cache.totalSize() <= 2 * cap);
    }

    @Test
    void n1_heightCacheStaysBoundedUnderConcurrentRotationsAndPromotions() throws Exception {
        int cap = 64;
        int threads = 4;
        AxisFarColumn.HeightCache cache = new AxisFarColumn.HeightCache(cap);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                tasks.add(() -> {
                    for (int i = 0; i < 1500; i++) {
                        long k = ((long) tid << 20) | i;
                        cache.put(k, AxisFarColumn.packColumn(64, Integer.MIN_VALUE));
                        if (i >= cap) {
                            cache.getAndPromote(((long) tid << 20) | (i - cap));
                        }
                        // Allow at most small transient concurrency slack (threads - 1 per generation).
                        assertTrue(cache.totalSize() <= 2 * (cap + threads),
                                "N1: concurrent total cache size drifted unbounded: " + cache.totalSize());
                    }
                    return null;
                });
            }
            for (Future<Void> f : pool.invokeAll(tasks)) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(cache.totalSize() <= 2 * (cap + threads),
                "N1: final concurrent cache size must stay bounded, got " + cache.totalSize());
    }

    @Test
    void n3_lod2PreservesInteriorIslandInsideFourOceanCorners() {
        // 64x64 LOD 2 tile at (0..64, 0..64): all 4 corners are deep ocean (solid=40, water=62),
        // while an island rises in the interior around (32, 32) (solid=76, dry).
        int level = 2;
        int step = 1 << level;       // 4
        int width = 16 * step;       // 64
        long ocean = AxisFarColumn.packColumn(40, 62);
        long island = AxisFarColumn.packColumn(76, Integer.MIN_VALUE);

        AxisFarColumn.ColumnSampler sampler = (wx, wz) -> {
            int dx = wx - 32;
            int dz = wz - 32;
            return (dx * dx + dz * dz <= 16 * 16) ? island : ocean;
        };

        int[] heights = new int[256];
        int[] waters = new int[256];
        assertTrue(AxisFarColumn.sampleOverworldGrid(level, 0, 0, width, sampler, () -> false, heights, waters));

        // Center cells around (lx=7..8, lz=7..8) must render as dry solid island terrain above Y=62.
        int dryIslandCells = 0;
        int oceanCornerCells = 0;
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState dirt = Blocks.DIRT.defaultBlockState();

        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int cell = (lz << 4) | lx;
                int h = heights[cell];
                int w = waters[cell];
                if (w == Integer.MIN_VALUE && h > 62) {
                    dryIslandCells++;
                    int topY0 = Math.floorDiv(h, step) * step;
                    BlockState topVoxel = AxisFarColumn.overworldVoxel(h, w, topY0, step, grass, dirt, false);
                    assertEquals(grass, topVoxel, "N3: Interior island cell must emit solid terrain voxel, not water");
                }
                if ((lx == 0 || lx == 15) && (lz == 0 || lz == 15)) {
                    assertEquals(62, w, "N3: Ocean corner cell must retain water surface at Y=62");
                    assertTrue(h < 62, "N3: Ocean corner seabed must remain below water");
                    oceanCornerCells++;
                }
            }
        }
        assertEquals(4, oceanCornerCells);
        assertTrue(dryIslandCells >= 16,
                "N3: LOD 2 ocean-cornered tile with an interior island must render dry island cells above sea level (got " + dryIslandCells + ")");
    }

    @Test
    void n3_shorelineWaterInterpolationStaysLocalAndDoesNotFloodDryBasin() {
        // Test both LOD 2 (triangle) and LOD 3 (quad):
        // NW corner is a perched lake/ocean (solid=48, water=80), while NE/SW/SE (and center)
        // are dry lower terrain (solid=55, dry). A tile-wide maxWater would flood the entire tile to 80;
        // local shoreline interpolation must keep the SE dry quadrant unflooded.
        long wetCorner = AxisFarColumn.packColumn(48, 80);
        long dryValley = AxisFarColumn.packColumn(55, Integer.MIN_VALUE);

        for (int level : new int[]{2, 3}) {
            int width = 16 << level;
            AxisFarColumn.ColumnSampler sampler = (wx, wz) -> (wx == 0 && wz == 0) ? wetCorner : dryValley;

            int[] heights = new int[256];
            int[] waters = new int[256];
            assertTrue(AxisFarColumn.sampleOverworldGrid(level, 0, 0, width, sampler, () -> false, heights, waters));

            // NW corner (0,0) stays wet at Y=80.
            assertEquals(80, waters[0], "N3: Wet NW corner must retain local water at LOD " + level);
            // Opposite SE corner (15,15) must remain dry (not flooded by distant NW water).
            assertEquals(Integer.MIN_VALUE, waters[(15 << 4) | 15],
                    "N3: Dry SE corner must not be flooded by distant NW water at LOD " + level);
            // Dry NE (15,0) and SW (0,15) corners must also remain dry.
            assertEquals(Integer.MIN_VALUE, waters[15],
                    "N3: Dry NE corner must not be flooded by distant NW water at LOD " + level);
            assertEquals(Integer.MIN_VALUE, waters[15 << 4],
                    "N3: Dry SW corner must not be flooded by distant NW water at LOD " + level);
        }
    }
}
