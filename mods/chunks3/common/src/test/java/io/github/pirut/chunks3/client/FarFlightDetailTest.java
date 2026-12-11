package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.far.Far;
import org.junit.jupiter.api.Test;

class FarFlightDetailTest {
    @Test void lowFlightKeepsTheFinestFarVoxelsAtEverySharpness() {
        try {
            for (double scale : new double[] {0.7, 1, 2, 4}) {
                Far.sharpness(scale);
                assertEquals(Far.MIN_LEVEL, FarRenderer.finest(100, 0, Far.MIN_LEVEL));
                assertEquals(Far.MIN_LEVEL, FarRenderer.finest(100, 0, 6), "descent restores detail immediately");
                assertEquals(Far.MIN_LEVEL, FarRenderer.finest(-30, 0, Far.MIN_LEVEL));
            }
        } finally { Far.sharpness(1); }
    }

    @Test void altitudeTransitionsHaveHysteresisAndRemainBounded() {
        try {
            Far.sharpness(1);
            double threshold = (double) Far.hole() * Far.width(Far.MIN_LEVEL);
            assertEquals(1, FarRenderer.finest(threshold - 1, 0, 1));
            assertEquals(2, FarRenderer.finest(threshold + 1, 0, 1));
            assertEquals(2, FarRenderer.finest(threshold * 0.9, 0, 2));
            assertEquals(1, FarRenderer.finest(threshold * 0.79, 0, 2));
            assertEquals(Far.MAX_LEVEL, FarRenderer.finest(1e9, 0, 1));
        } finally { Far.sharpness(1); }
    }

    @Test void blockLevelNearGroundHasAltitudeAndSpeedHysteresis() {
        try {
            for (double scale : new double[] {0.7, 1.0, 2.0, 4.0}) {
                Far.sharpness(scale);
                assertEquals(Far.FINEST_LEVEL, FarRenderer.finest(10, 0, Far.FINEST_LEVEL, true));
                assertEquals(Far.FINEST_LEVEL, FarRenderer.finest(10, 0, 6, true), "descent restores L0 immediately");
                assertEquals(Far.FINEST_LEVEL, FarRenderer.finest(-30, 0, Far.FINEST_LEVEL, true));
                assertEquals(Far.MIN_LEVEL, FarRenderer.finest(10, 0, Far.MIN_LEVEL, false), "disabled blockLevel floors at L1");
            }
            Far.sharpness(1.0);
            double blockHeight = Math.max(240.0, (double) Far.hole(Far.MIN_LEVEL) * Far.width(Far.FINEST_LEVEL));
            // Altitude hysteresis between L0 and L1
            assertEquals(0, FarRenderer.finest(blockHeight - 1, 0, 0, true));
            assertEquals(1, FarRenderer.finest(blockHeight + 1, 0, 0, true));
            assertEquals(1, FarRenderer.finest(blockHeight * 0.9, 0, 1, true), "altitude hysteresis holds L1");
            assertEquals(0, FarRenderer.finest(blockHeight * 0.79, 0, 1, true), "descending past 0.8x restores L0");
            // Speed hysteresis between L0 and L1
            assertEquals(0, FarRenderer.finest(20, 99, 0, true));
            assertEquals(1, FarRenderer.finest(20, 100, 0, true));
            assertEquals(1, FarRenderer.finest(20, 60, 1, true), "speed hysteresis holds L1");
            assertEquals(0, FarRenderer.finest(20, 49, 1, true), "slowing past 0.5x restores L0");
            // High speed / altitude still reaches coarser tiers
            assertEquals(3, FarRenderer.finest(20, FarRenderer.FAST_BLOCKS_PER_SECOND, 0, true));
            assertEquals(6, FarRenderer.finest(20, FarRenderer.JET_BLOCKS_PER_SECOND, 0, true));
            assertEquals(Far.MAX_LEVEL, FarRenderer.finest(1e9, 0, 0, true));
        } finally { Far.sharpness(1.0); }
    }

    @Test void visibleBlockLevelRingPrioritizesAheadOfHiddenUnderPlayerColumns() {
        double prevNear = FarZoom.nearBlocks;
        try {
            FarZoom.nearBlocks = 192.0; // 12 chunks
            // Hidden L0 column directly under the player (z = 16..32, blocksAway = 16 < 160)
            long hiddenUnderFeet = Far.key(Far.FINEST_LEVEL, 0, 1);
            // Visible L0 column right outside near chunks (z = 224..240, blocksAway = 224 >= 160)
            long visibleOutsideNear = Far.key(Far.FINEST_LEVEL, 0, 14);
            long hiddenPrio = FarRenderer.priority(hiddenUnderFeet, 0, 0, 0, 1, Far.FINEST_LEVEL, false, (l, x, z, bx, bz) -> false);
            long visiblePrio = FarRenderer.priority(visibleOutsideNear, 0, 0, 0, 1, Far.FINEST_LEVEL, false, (l, x, z, bx, bz) -> false);
            assertTrue(visiblePrio < hiddenPrio,
                    "visible L0 ring right outside near chunks must stream/mesh before hidden L0 columns under player feet");
        } finally {
            FarZoom.nearBlocks = prevNear;
        }
    }
}
