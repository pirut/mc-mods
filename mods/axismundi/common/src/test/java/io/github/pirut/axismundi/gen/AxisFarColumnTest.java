package io.github.pirut.axismundi.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
 * Unit tests for {@link AxisFarColumn} covering N1 (exact synchronized bounded LRU height cache)
 * and N3 (LOD 2 interior island preservation & local shoreline water).
 */
class AxisFarColumnTest {

    @Test
    void n1_heightCacheBoundIsExactSingleThreadedAndUnderConcurrentThreads() throws Exception {
        int cap = 64;
        AxisFarColumn.HeightCache cache = new AxisFarColumn.HeightCache(cap);

        // 1. Single-threaded exact bound across 20x capacity inserts & reads.
        for (int i = 0; i < cap * 20; i++) {
            cache.put(i, AxisFarColumn.packColumn(64 + (i & 31), Integer.MIN_VALUE));
            if ((i & 3) == 0 && i >= cap / 2) {
                cache.get(i - cap / 2);
            }
            assertTrue(cache.size() <= cap,
                    "N1: single-threaded cache size must never exceed cap=" + cap + ", got " + cache.size());
        }
        assertEquals(cap, cache.size(), "N1: saturated cache must hold exactly cap entries");

        // 2. Concurrent exact bound under 4 writer/reader threads (zero overshoot allowed).
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                tasks.add(() -> {
                    for (int i = 0; i < 3000; i++) {
                        long k = ((long) tid << 20) | i;
                        cache.put(k, AxisFarColumn.packColumn(64, Integer.MIN_VALUE));
                        if (i >= 16) {
                            cache.get(((long) tid << 20) | (i - 16));
                        }
                        int sz = cache.size();
                        assertTrue(sz <= cap,
                                "N1: concurrent cache size must strictly stay <= cap=" + cap + ", got " + sz);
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
        assertTrue(cache.size() <= cap, "N1: final concurrent size must be <= cap=" + cap);

        // 3. clear() (called by AxisGenerator.close()) empties the cache completely.
        cache.clear();
        assertEquals(0, cache.size(), "N1: clear() must reset cache size to 0");
    }

    @Test
    void n1_heightCacheLruHitRateSanity() {
        int cap = 64;
        int hotCount = 32;
        AxisFarColumn.HeightCache cache = new AxisFarColumn.HeightCache(cap);

        // Populate hot working set (keys 0..31).
        for (int k = 0; k < hotCount; k++) {
            cache.put(k, AxisFarColumn.packColumn(70 + k, Integer.MIN_VALUE));
        }

        // Stream 256 cold keys through the cache in small batches while periodically touching the hot set.
        // Because the cache uses accessOrder=true LRU, recently touched hot entries must stay resident
        // while untouched cold entries get evicted.
        int hotHits = 0;
        int hotLookups = 0;
        long nextCold = 10_000;
        for (int batch = 0; batch < 16; batch++) {
            for (int i = 0; i < 16; i++) {
                cache.put(nextCold++, AxisFarColumn.packColumn(40, 62));
            }
            for (int k = 0; k < hotCount; k++) {
                hotLookups++;
                Long val = cache.get(k);
                if (val != null) {
                    assertEquals(AxisFarColumn.packColumn(70 + k, Integer.MIN_VALUE), val.longValue());
                    hotHits++;
                }
            }
            assertTrue(cache.size() <= cap);
        }

        double hitRate = (double) hotHits / hotLookups;
        assertEquals(1.0, hitRate, 1e-9,
                "N1: LRU must retain 100% of active hot working set (32 keys in cap=64) across cold churn, got " + hitRate);
        // Earliest cold keys must have been evicted by LRU.
        assertNull(cache.get(10_000L), "N1: oldest untouched cold entry must be evicted");
        assertNotNull(cache.get(nextCold - 1), "N1: most recent cold entry must still be present");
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
