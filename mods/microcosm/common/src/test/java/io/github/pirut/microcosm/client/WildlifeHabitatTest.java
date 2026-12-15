package io.github.pirut.microcosm.client;

import static io.github.pirut.microcosm.client.WildlifeHabitat.Cell.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class WildlifeHabitatTest {
    @Test void daysRepeatAndBeesStopAtDusk() {
        assertTrue(WildlifeHabitat.daylight(0));
        assertTrue(WildlifeHabitat.daylight(11999));
        assertFalse(WildlifeHabitat.daylight(12000));
        assertFalse(WildlifeHabitat.daylight(-1));
        assertTrue(WildlifeHabitat.daylight(24000L * 100000 + 6000));
    }

    @Test void fishNeedWaterAboveTheirBackAndAroundTheirTail() {
        WildlifeHabitat pond = (x, y, z) -> x == 2 ? BLOCKED : y >= 0 ? AIR : WATER;
        assertTrue(pond.clear(WATER, 1.1, -1.2, 0, 0.05, 0, 0));
        assertFalse(pond.clear(WATER, 1.1, -1.15, 0, 0, 0.06, 0));
        assertFalse(pond.clear(WATER, 1.16, -1.2, 0, 0.05, 0, 0));
        assertFalse(pond.clear(WATER, 1.3, -1.2, 0, 0, 0, 0));
    }

    @Test void diagonalFlightCannotCutAcrossABlockedCorner() {
        WildlifeHabitat corner = (x, y, z) -> x == 1 && z == 1 ? BLOCKED : AIR;
        assertTrue(corner.clear(AIR, 0.52, 0, 0.58, 0, 0, 0));
        assertTrue(corner.clear(AIR, 0.58, 0, 0.52, 0, 0, 0));
        assertFalse(corner.clear(AIR, 0.52, 0, 0.58, 0.06, 0, -0.06));
    }

    @Test void aFarInPlaceSwimChecksBothSidesOfTheSignedIntWrap() {
        WildlifeHabitat edge = (x, y, z) -> x == Integer.MIN_VALUE ? BLOCKED : WATER;
        double x = Integer.MAX_VALUE + 0.16;
        assertTrue(edge.clear(WATER, x, 0, 0, 0, 0, 0));
        assertFalse(edge.clear(WATER, x, 0, 0, 0.06, 0, 0));
    }

    @Test void flowerSearchStopsAtCoverAndHasAFixedCostEvenInOpenSky() {
        int[] reads = {0};
        WildlifeHabitat meadow = (x, y, z) -> {
            reads[0]++;
            if (x == 0 && y == 1) return BLOCKED;
            return y == 0 ? FLOWER : AIR;
        };
        assertEquals(Integer.MIN_VALUE, meadow.flower(0, 1, 0));
        assertEquals(0, meadow.flower(1, 1, 0));
        reads[0] = 0;
        assertEquals(Integer.MIN_VALUE, meadow.flower(1, 8, 0));
        assertEquals(12, reads[0]);
    }

    @Test void firefliesStayOverVegetationAndBelowFourBlocksOfOpenAir() {
        WildlifeHabitat ground = (x, y, z) -> y > 0 ? AIR : x == 0 ? GREEN : x == 1 ? FLOWER : BLOCKED;
        assertTrue(ground.firefly(0, 4, 0));
        assertTrue(ground.firefly(1, 1, 0));
        assertFalse(ground.firefly(0, 5, 0));
        assertFalse(ground.firefly(2, 1, 0));
    }
}
