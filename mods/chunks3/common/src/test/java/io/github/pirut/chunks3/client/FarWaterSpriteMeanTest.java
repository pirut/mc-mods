package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** A sprite's mean colour and opacity (see {@link FarFaces#mean}), from pixels read as ABGR. */
class FarWaterSpriteMeanTest {
    private static int mean(int... abgr) {
        return FarFaces.mean((x, y) -> abgr[x], abgr.length, 1);
    }

    @Test void clearWaterKeepsItsColour() {
        assertEquals(0x50B1B1B1, mean(0x50B1B1B1, 0x50B1B1B1));
        // Clearer pixels count for less.
        assertEquals(0x28_64_00_00 >>> 0, mean(0x14000028, 0x3C000078) & 0xFF_FF_00_00);
    }

    @Test void opaqueAndCutoutSpritesKeepTheMeanOverTheirOpaquePixels() {
        assertEquals(0xFF301810, mean(0xFF081020, 0xFF182040));
        // Half empty: the colour of the opaque pixels, the opacity of all.
        assertEquals(0x7F201008, mean(0xFF081020, 0x00FFFFFF));
        // A soft edge does not move a cutout's colour.
        assertEquals(0xAA201008, mean(0xFF081020, 0xFF081020, 0x01FFFFFF));
        assertEquals(0x00FFFFFF, mean(0, 0));
    }
}
