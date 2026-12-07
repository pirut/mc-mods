package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class FarPlanDebounceTest {
    /** Ticks a view through {@code ticks} ticks, panning every tick, from {@code tick}; returns how many plans ran. */
    private static int pan(FarPlanDebounce plans, int tick, int ticks) {
        int ran = 0;
        for (int t = tick; t < tick + ticks; t++) {
            plans.changed(false);
            if (plans.due(t)) { plans.planned(t); ran++; }
        }
        return ran;
    }

    @Test void zoomingInPlansAtOnce() {
        FarPlanDebounce plans = new FarPlanDebounce(4);
        plans.planned(100);
        plans.changed(true);
        assertTrue(plans.due(101));
    }

    @Test void aSteadyPanPlansEveryFewTicksNotEveryTick() {
        FarPlanDebounce plans = new FarPlanDebounce(4);
        plans.planned(0);
        assertEquals(10, pan(plans, 4, 40));
    }

    @Test void thePanAfterAQuietSpellPlansAtOnce() {
        FarPlanDebounce plans = new FarPlanDebounce(4);
        plans.planned(0);
        plans.changed(false);
        assertTrue(plans.due(10));
    }

    @Test void thePansLastTurnIsAlwaysPlannedFor() {
        FarPlanDebounce plans = new FarPlanDebounce(4);
        plans.planned(10);
        plans.changed(false);
        assertFalse(plans.due(11));
        assertFalse(plans.due(13));
        // The pan stopped at tick 11; its turn is planned for once the last plan is four ticks old.
        assertTrue(plans.due(14));
        plans.planned(14);
        assertFalse(plans.due(15));
    }

    @Test void anyPlanTakesInTheChangesWaiting() {
        FarPlanDebounce plans = new FarPlanDebounce(4);
        plans.planned(0);
        plans.changed(false);
        // The regular plan ran first.
        plans.planned(2);
        assertFalse(plans.due(8));
    }

    @Test void unzoomingForgetsAWaitingChange() {
        FarPlanDebounce plans = new FarPlanDebounce(4);
        plans.planned(0);
        plans.changed(false);
        plans.cancel();
        assertFalse(plans.due(10));
    }
}
