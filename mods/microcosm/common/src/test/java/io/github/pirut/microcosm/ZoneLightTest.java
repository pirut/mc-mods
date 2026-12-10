package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.pirut.chunks3.AmbientLight;
import org.junit.jupiter.api.Test;

/** The normal world's light as it is let into the small world: where it is seeded, and how it runs through a block space. */
class ZoneLightTest {
    private static long light(int[] sky, int[] lamp) {
        long packed = 0;
        for (int corner = 0; corner < 8; corner++) packed |= (long) sky[corner] << corner * 4 | (long) lamp[corner] << 32 + corner * 4;
        return packed;
    }

    @Test void openAirIsSeededAndTheGroundBandIsNot() {
        int x0 = MicroSpace.microX(3), y0 = MicroSpace.microY(70), z0 = MicroSpace.microZ(-2);
        long even = light(new int[] {12, 12, 12, 12, 12, 12, 12, 12}, new int[] {5, 5, 5, 5, 5, 5, 5, 5});
        AmbientLight.Seeds seeds = ZoneLight.lit(x0, y0, z0, new long[] {even, even, even, even, even, even, even, even});
        for (int y = 0; y < 48; y++) {
            assertEquals(y < ZoneLight.OPEN_FROM ? 0 : 12 << 4 | 5, seeds.at(7, y, 40), "small block " + y + " up from the floor");
        }
    }

    @Test void lightRunsEvenlyAcrossASpaceAndOnIntoTheNext() {
        // Dark along the west side of one space, full along its east; the space east of it is full all through.
        long west = light(new int[] {0, 15, 0, 15, 0, 15, 0, 15}, new int[8]);
        long east = light(new int[] {15, 15, 15, 15, 15, 15, 15, 15}, new int[8]);
        // The neighbourhood's 48 blocks: the last 24 of the west space, the first 24 of the east.
        int x0 = MicroSpace.microX(0) + MicroSpace.SCALE - 24, y0 = MicroSpace.microY(64) + 32, z0 = MicroSpace.microZ(0) + 8;
        AmbientLight.Seeds seeds = ZoneLight.lit(x0, y0, z0, new long[] {west, east, west, east, west, east, west, east});
        int before = -1;
        for (int x = 0; x < 48; x++) {
            int sky = seeds.at(x, 10, 10) >> 4;
            if (before >= 0) assertEquals(true, sky == before || sky == before + 1, "the light at " + x + " is " + sky + " after " + before);
            before = sky;
        }
        assertEquals(12, seeds.at(0, 10, 10) >> 4);
        assertEquals(15, seeds.at(23, 10, 10) >> 4);
        assertEquals(15, seeds.at(47, 10, 10) >> 4);
    }
}
