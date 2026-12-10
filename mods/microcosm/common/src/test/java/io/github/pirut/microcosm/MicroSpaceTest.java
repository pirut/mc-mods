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
        assertTrue(MicroSpace.REACH <= start);
        assertTrue(MicroSpace.covers(MicroSpace.REACH - 1, MicroSpace.REACH - 1));
        assertTrue(MicroSpace.covers(-MicroSpace.REACH, -MicroSpace.REACH));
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
        int[][] blocks = {{0, 64, 0}, {-1, -64, -1}, {12345, 191, -54321}, {-MicroSpace.REACH, 0, 99_999}};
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
