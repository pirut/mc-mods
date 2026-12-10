package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The normal world's light as it is let into the small world: where it is seeded, and how it runs through a block space. */
class ZoneLightTest {
    private static long light(int[] sky, int[] lamp) {
        long packed = 0;
        for (int corner = 0; corner < 8; corner++) packed |= (long) sky[corner] << corner * 4 | (long) lamp[corner] << 32 + corner * 4;
        return packed;
    }

    private static int at(byte[] table, int x, int y, int z) { return table[(y * 48 + z) * 48 + x] & 0xFF; }

    @Test void openAirIsSeededAndTheGroundBandIsNot() {
        int x0 = 3 << 7, y0 = 70 << 7, z0 = -2 << 7;
        long even = light(new int[] {12, 12, 12, 12, 12, 12, 12, 12}, new int[] {5, 5, 5, 5, 5, 5, 5, 5});
        byte[] seeds = ZoneLightTable.of(x0, y0, z0, new long[] {even, even, even, even, even, even, even, even});
        for (int y = 0; y < 48; y++) {
            assertEquals(y < ZoneLightTable.OPEN_FROM ? 0 : 12 << 4 | 5, at(seeds, 7, y, 40), "small block " + y + " up from the floor");
        }
    }

    @Test void lightRunsEvenlyAcrossASpaceAndOnIntoTheNext() {
        // Dark along the west side of one space, full along its east; the space east of it is full all through.
        long west = light(new int[] {0, 15, 0, 15, 0, 15, 0, 15}, new int[8]);
        long east = light(new int[] {15, 15, 15, 15, 15, 15, 15, 15}, new int[8]);
        // The neighbourhood's 48 blocks: the last 24 of the west space, the first 24 of the east.
        int x0 = MicroSpace.SCALE - 24, y0 = 32, z0 = 8;
        byte[] seeds = ZoneLightTable.of(x0, y0, z0, new long[] {west, east, west, east, west, east, west, east});
        int before = -1;
        for (int x = 0; x < 48; x++) {
            int sky = at(seeds, x, 10, 10) >> 4;
            if (before >= 0) assertEquals(true, sky == before || sky == before + 1, "the light at " + x + " is " + sky + " after " + before);
            before = sky;
        }
        assertEquals(12, at(seeds, 0, 10, 10) >> 4);
        assertEquals(15, at(seeds, 23, 10, 10) >> 4);
        assertEquals(15, at(seeds, 47, 10, 10) >> 4);
    }
}
