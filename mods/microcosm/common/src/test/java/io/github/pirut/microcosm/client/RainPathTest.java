package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RainPathTest {
    @Test void aRoofStopsTheDropEvenWhenItWouldCrossThePlayersHeadInTheSameTick() {
        double roof = RainPath.first(5.1, 1.7, y -> y == 3 ? 3.5 : RainPath.CLEAR);
        assertEquals(3.5, roof);
        assertFalse(RainPath.hits(5.1, 1.7, 1.8, roof));
        assertTrue(RainPath.hits(5.1, 1.7, 1.8, RainPath.CLEAR));
        assertFalse(RainPath.hits(1.7, -1.7, 1.8, RainPath.CLEAR));
    }

    @Test void aPartialSurfaceAtNegativeHeightIsHitOnTheRightTick() {
        assertEquals(RainPath.CLEAR, RainPath.first(-6100, -6103.4, y -> y == -6104 ? -6103.5 : RainPath.CLEAR));
        double hit = RainPath.first(-6103.4, -6106.8, y -> y == -6104 ? -6103.5 : y + 1);
        assertEquals(-6103.5, hit);
        assertTrue(RainPath.hits(-6103.4, -6106.8, -6103.45, hit));
    }

    @Test void missingCubesAndNewCoverDiscardDropsWithoutCreatingImpacts() {
        assertTrue(Double.isNaN(RainPath.first(6.5, 3.1, y -> y == 5 ? Double.NaN : RainPath.CLEAR)));
        assertTrue(Double.isNaN(RainPath.first(6.5, 3.1, y -> y + 1)));
        assertFalse(RainPath.hits(6.5, 3.1, 4, Double.NaN));
    }
}
