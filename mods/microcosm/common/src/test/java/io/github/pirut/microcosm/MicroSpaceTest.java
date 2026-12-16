package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.microcosm.gen.Noise;
import org.junit.jupiter.api.Test;

class MicroSpaceTest {
    @Test void theZoneIsTheBandsNorthAndSouthAtEveryX() {
        Slots.layout(Slots.DEFAULT_ZONE_START);
        int start = Slots.zoneStart();
        assertEquals(0, start % 4096);
        for (double x : new double[]{-29_999_984, 0, 1 << 24, 20_037_508, 29_999_983}) {
            assertTrue(MicroSpace.inZone(x, start));
            assertFalse(MicroSpace.inZone(x, start - 0.01));
            assertFalse(MicroSpace.inZone(x, 0));
            assertFalse(MicroSpace.inZone(x, -start));
            assertTrue(MicroSpace.inZone(x, -start - 0.01));
        }
        // Everywhere a small world can be is outside the zone.
        assertTrue(MicroSpace.covers(MicroSpace.REACH - 1, start - 1));
        assertTrue(MicroSpace.covers(-MicroSpace.REACH, -start));
        assertFalse(MicroSpace.covers(0, start));
        assertFalse(MicroSpace.covers(0, -start - 1));
    }

    @Test void aSmallWorldIsEverywhereOnAnEarthWithItsHomeOnTheEquator() {
        // Web Mercator at one block to the metre at the equator: half the world round is 20,037,508 blocks each way.
        int edge = 20_037_508;
        try {
            Slots.layout(edge);
            for (int x : new int[]{-edge, -17_000_000, 0, 16_646_144, 1 << 24, 19_000_000, edge - 1}) {
                for (int z : new int[]{-edge, -(1 << 24), 0, (1 << 24) - 1, 1 << 24, edge - 1}) {
                    assertTrue(MicroSpace.covers(x, 64, z), x + " " + z);
                }
            }
            assertFalse(MicroSpace.covers(0, Slots.zoneStart()));
        } finally {
            Slots.layout(Slots.DEFAULT_ZONE_START);
        }
    }

    @Test void aWrappedSmallBlockIsTakenForTheNormalBlockNearest() {
        int[] far = {19_000_000, -19_000_000, 20_037_507, -20_037_508, 1 << 24, -(1 << 24) - 1, (1 << 24) - 1, 16_646_144, 29_999_983, 0, -1, 12_345};
        for (int normal : far) {
            for (int local : new int[]{0, 1, 77, 127}) {
                // Numbered in place, as the slots and the shrink number small blocks: the int wraps past 2^24.
                int ix = (normal << MicroSpace.SHIFT) + local;
                for (int off : new int[]{0, 1, -1, 2048, -2048, 4_000_000, -4_000_000, 1 << 24, 1 - (1 << 24)}) {
                    assertEquals(normal, MicroSpace.near(ix >> MicroSpace.SHIFT, normal + off), normal + " from " + off);
                }
                // The terrain's own numbering starts at ORIGIN_X, and wraps at another line.
                assertEquals(normal, MicroSpace.near(MicroSpace.normalX(MicroSpace.microX(normal) + local), normal + 1000));
                assertEquals(normal, MicroSpace.near(MicroSpace.normalZ(MicroSpace.microZ(normal) + local), normal - 1000));
                assertEquals(ix, MicroSpace.small(normal + (local + 0.5) / MicroSpace.SCALE));
            }
        }
        // Two places 2^25 blocks apart have the same small-block ints, and are told apart by where one looks from.
        int place = 19_000_000, alias = place - (1 << 25);
        assertEquals(place << MicroSpace.SHIFT, alias << MicroSpace.SHIFT);
        assertEquals(place, MicroSpace.near(place << MicroSpace.SHIFT >> MicroSpace.SHIFT, 18_000_000));
        assertEquals(alias, MicroSpace.near(place << MicroSpace.SHIFT >> MicroSpace.SHIFT, 0));
    }

    @Test void aPointFarOutIsNotStuckAtTheLargestInt() {
        assertEquals((int) 2_432_000_064L, MicroSpace.small(19_000_000.5));
        assertEquals((int) -2_432_000_064L, MicroSpace.small(-19_000_000.5));
        assertEquals(MicroSpace.small(19_000_000.5) + 1, MicroSpace.small(19_000_000.5 + 1.0 / MicroSpace.SCALE));
        assertEquals(-1, MicroSpace.wrap(-0.5));
        assertEquals(127, MicroSpace.small(0.999));
    }

    @Test void aZoneThatStartsNearerLeavesNoSmallWorldInside() {
        try {
            Slots.layout(1 << 20);
            assertTrue(MicroSpace.covers(0, (1 << 20) - 1));
            assertFalse(MicroSpace.covers(0, 1 << 20));
            assertTrue(MicroSpace.covers(0, -(1 << 20)));
            assertFalse(MicroSpace.covers(0, -(1 << 20) - 1));
        } finally {
            Slots.layout(Slots.DEFAULT_ZONE_START);
        }
    }

    @Test void theNormalHeightsFillACubicWorldsHeightExactly() {
        assertEquals(-16384, MicroSpace.microY(MicroSpace.NORMAL_MIN_Y));
        assertEquals(16383, MicroSpace.microY(MicroSpace.NORMAL_MAX_Y) + MicroSpace.SCALE - 1);
    }

    @Test void everyMicroBlockOfARegionMapsBackToItsNormalBlock() {
        int[][] blocks = {{0, 64, 0}, {-1, -64, -1}, {12345, 191, -54321}, {-16_000_000, 0, 99_999}};
        for (int[] b : blocks) {
            int x = MicroSpace.microX(b[0]), y = MicroSpace.microY(b[1]), z = MicroSpace.microZ(b[2]);
            for (int d : new int[]{0, 1, 127}) {
                assertEquals(b[0], MicroSpace.normalX(x + d));
                assertEquals(b[1], MicroSpace.normalY(y + d));
                assertEquals(b[2], MicroSpace.normalZ(z + d));
                assertEquals(d, MicroSpace.local(x + d));
                assertEquals(d, MicroSpace.local(y + d));
                assertEquals(d, MicroSpace.local(z + d));
            }
            assertEquals(b[0] - 1, MicroSpace.normalX(x - 1));
            assertEquals(b[2] - 1, MicroSpace.normalZ(z - 1));
        }
    }

    @Test void pointsMapThereAndBack() {
        double x = -17.25, y = 70.5, z = 300.125;
        assertEquals(x, MicroSpace.toNormalX(MicroSpace.toMicroX(x)), 1e-9);
        assertEquals(y, MicroSpace.toNormalY(MicroSpace.toMicroY(y)), 1e-9);
        assertEquals(z, MicroSpace.toNormalZ(MicroSpace.toMicroZ(z)), 1e-9);
        // A player 1/16 the size on a block's top is 8 times the size on the same spot of the micro-world.
        assertEquals(MicroSpace.SCALE / 16.0, 8.0);
    }

    @Test void noiseIsSmoothSeededAndInRange() {
        double last = Noise.smooth(7, 0, 0);
        for (int i = 1; i <= 2000; i++) {
            double v = Noise.smooth(7, i * 0.01, i * 0.007);
            assertTrue(v >= 0 && v <= 1);
            assertTrue(Math.abs(v - last) < 0.05, "a step of 0.01 moved the noise by " + Math.abs(v - last));
            last = v;
        }
        assertEquals(Noise.smooth(7, 3.3, 4.4), Noise.smooth(7, 3.3, 4.4));
        assertTrue(Noise.hash(1, -5, 9) >= 0 && Noise.hash(1, -5, 7, 9) >= 0);
    }
}
