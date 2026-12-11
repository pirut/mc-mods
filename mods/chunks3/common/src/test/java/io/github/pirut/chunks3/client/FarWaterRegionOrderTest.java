package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.junit.jupiter.api.Test;

/** Tests for high-detail far-water buffer sizing and 16 km region-bucket back-to-front draw ordering. */
class FarWaterRegionOrderTest {

    @Test void firstQuadsFitsThirtyTwoMibVanillaPageBudget() {
        // 262,144 quads * 4 vertices * 32 bytes/vertex = 32 MiB, eliminating 2 MiB VAO fragmentation.
        assertEquals(1 << 18, FarWaterBuffers.FIRST_QUADS);
    }

    @Test void regionKeyGroupsCoordinatesBySixteenKmCubesIncludingNegatives() {
        long r000 = FarRenderer.waterRegionKey(0, 0, 0);
        assertEquals(r000, FarRenderer.waterRegionKey(16_383, 16_383, 16_383));
        assertNotEquals(Long.MIN_VALUE, r000, "region key must never collide with NO_PLACE");

        long rNegX = FarRenderer.waterRegionKey(-1, 0, 0);
        assertEquals(rNegX, FarRenderer.waterRegionKey(-16_384, 64, 100));
        assertNotEquals(r000, rNegX);
        assertNotEquals(rNegX, FarRenderer.waterRegionKey(-16_385, 0, 0));

        assertNotEquals(r000, FarRenderer.waterRegionKey(0, -1, 0));
        assertNotEquals(r000, FarRenderer.waterRegionKey(0, 0, 16_384));
    }

    @Test void groupsByRegionOrderedBackToFrontAndPreservesIntraRegionOrder() {
        FarRenderer.WaterRegionOrder order = new FarRenderer.WaterRegionOrder();
        long regA = FarRenderer.waterRegionKey(0, 0, 0);
        long regB = FarRenderer.waterRegionKey(-16_384, 0, 0);
        long regC = FarRenderer.waterRegionKey(16_384, 0, 16_384);
        long regD = FarRenderer.waterRegionKey(0, -16_384, -16_384);

        // Interleaved columns fed strictly back-to-front (higher index = farther away):
        // Farthest per region: C (90), A (80), D (75), B (70).
        long[][] feed = {
                {regC, 90},
                {regA, 80},
                {regD, 75},
                {regB, 70},
                {regA, 60},
                {regC, 50},
                {regB, 40},
                {regA, 30},
                {regD, 20},
                {regB, 10},
        };
        for (long[] entry : feed) order.add(entry[0], (int) entry[1]);

        assertEquals(4, order.regionCount());
        assertEquals(feed.length, order.count());

        IntArrayList flat = new IntArrayList();
        for (int r = 0; r < order.regionCount(); r++) {
            for (int node = order.head(r); node >= 0; node = order.next(node)) {
                flat.add(order.value(node));
            }
        }
        assertEquals(
                new IntArrayList(new int[] {90, 50, 80, 60, 30, 75, 20, 70, 40, 10}),
                flat,
                "regions ordered back-to-front by farthest column, exact back-to-front preserved inside each region");
    }

    @Test void reusesAcrossFramesAndGrowsBeyondInitialCapacity() {
        FarRenderer.WaterRegionOrder order = new FarRenderer.WaterRegionOrder();
        for (int frame = 0; frame < 3; frame++) {
            order.clear();
            int total = 600;
            int regions = 40; // exceeds initial 32-region and 256-node capacities
            for (int i = total - 1; i >= 0; i--) {
                int r = i % regions;
                long key = FarRenderer.waterRegionKey((r - 20) * FarWaterBuffers.REGION, 0, (r % 5 - 2) * FarWaterBuffers.REGION);
                order.add(key, i);
            }
            assertEquals(regions, order.regionCount());
            assertEquals(total, order.count());
            int seen = 0;
            for (int r = 0; r < order.regionCount(); r++) {
                int prev = Integer.MAX_VALUE;
                for (int node = order.head(r); node >= 0; node = order.next(node)) {
                    int v = order.value(node);
                    assertTrue(v < prev, "strictly descending back-to-front order within every region");
                    prev = v;
                    seen++;
                }
            }
            assertEquals(total, seen);
        }
    }
}
