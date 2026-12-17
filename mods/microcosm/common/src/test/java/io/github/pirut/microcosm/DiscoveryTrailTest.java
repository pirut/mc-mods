package io.github.pirut.microcosm;

import static io.github.pirut.microcosm.DiscoveryTrail.Cue.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DiscoveryTrailTest {
    private final DiscoveryTrail trail = new DiscoveryTrail();

    @Test void anUnassignedSlotOrOutOfBoundsHeightIsNotAVisit() {
        Slots slots = new Slots(null);
        int z = Slots.originZ(0);
        assertNull(DiscoveryTrail.slotAt(slots, Slots.originX(0), 0, z));
        assertEquals(0, slots.version());
        Slots.Slot slot = slots.give(25_000_000, 2047, -13);
        assertNotNull(slot);
        int x = (int) slot.toRealX(25_000_000), y = (int) slot.toRealY(2047);
        z = (int) slot.toRealZ(-13);
        assertSame(slot, DiscoveryTrail.slotAt(slots, x, y, z));
        assertNull(DiscoveryTrail.slotAt(slots, x, y + MicroSpace.SCALE, z));
        assertNull(DiscoveryTrail.slotAt(slots, x, Slots.FLOOR - 1, z));
        assertNull(DiscoveryTrail.slotAt(slots, 0, 64, 0));
    }

    private DiscoveryTrail.Cue stay(String landscape, boolean hasRay) {
        for (int i = 0; i < 3; i++) {
            assertFalse(trail.sample(landscape));
            assertEquals(NONE, trail.cue(true, hasRay));
        }
        assertFalse(trail.sample(landscape));
        return trail.cue(true, hasRay);
    }

    @Test void crossingASeamBrieflyDoesNotCountOrAnnounce() {
        assertEquals(ARRIVAL, stay("meadow", true));
        for (int i = 0; i < 100; i++) {
            assertFalse(trail.sample(i % 2 == 0 ? "meadow" : "desert"));
            assertEquals(NONE, trail.cue(true, true));
        }
        assertFalse(trail.sample(null));
        assertEquals(NONE, trail.cue(true, true));
        for (int i = 0; i < 3; i++) {
            assertFalse(trail.sample("desert"));
            assertEquals(NONE, trail.cue(true, true));
        }
        assertTrue(trail.sample("desert"));
        assertEquals(LANDSCAPE, trail.cue(true, true));
        for (int i = 0; i < 50; i++) {
            assertFalse(trail.sample("meadow"));
            assertEquals(NONE, trail.cue(true, true));
        }
    }

    @Test void quietTimeDoesNotLoseProgressOrAnnounceAPastLandscape() {
        assertEquals(ARRIVAL, stay("meadow", true));
        for (int i = 0; i < 4; i++) {
            assertEquals(i == 3, trail.sample("glacier"));
            assertEquals(NONE, trail.cue(true, true));
        }
        for (int i = 0; i < 40; i++) {
            assertFalse(trail.sample("meadow"));
            assertEquals(NONE, trail.cue(true, true));
        }
        assertEquals(LANDSCAPE, stay("glacier", true));
    }

    @Test void surveysAreDistinctEvenDuringQuietTimeAndWithoutCallingCue() {
        for (int i = 0; i < 12; i++) {
            trail.sample(i % 2 == 0 ? "field" : null);
            assertNull(trail.survey(false));
            assertNull(trail.settled());
        }
        assertEquals(ARRIVAL, stay("meadow", true));
        assertEquals("meadow", trail.survey(false));
        for (int i = 0; i < 4; i++) {
            assertEquals(i == 3, trail.sample("field"));
            assertEquals(i == 3 ? "field" : null, trail.survey(false));
            assertEquals(NONE, trail.cue(true, true));
        }
        // The countdown can skip cue() entirely. Surveys still work past the second landscape.
        for (int i = 0; i < 4; i++) assertFalse(trail.sample("desert"));
        assertEquals("desert", trail.survey(false));
        assertFalse(trail.sample("desert"));
        assertNull(trail.survey(false));
        for (int i = 0; i < 4; i++) assertFalse(trail.sample("meadow"));
        assertEquals("meadow", trail.settled());
        assertNull(trail.survey(false));
    }

    @Test void lavaSurveyNeedsFireResistanceButDoesNotChangeTheOriginalMilestone() {
        assertEquals(ARRIVAL, stay("meadow", true));
        for (int i = 0; i < 4; i++) assertEquals(i == 3, trail.sample("lava"));
        assertNull(trail.survey(false));
        assertFalse(trail.sample("lava"));
        assertEquals("lava", trail.survey(true));
        assertNull(trail.survey(true));
    }

    @Test void aMissingRayGetsOneHintEvenIfALandscapeWasJustShown() {
        assertEquals(ARRIVAL, stay("meadow", true));
        assertEquals(RESCUE, stay("meadow", false));
        for (int i = 0; i < 100; i++) {
            assertFalse(trail.sample("meadow"));
            assertEquals(NONE, trail.cue(true, false));
        }
    }

    @Test void creativeAndAdventureDoNotGetTheSurvivalGesture() {
        for (int i = 0; i < 20; i++) {
            assertFalse(trail.sample(null));
            assertEquals(NONE, trail.cue(false, false));
        }
        assertEquals(RESCUE, stay(null, false));
    }

    @Test void aMomentaryInventoryChangeDoesNotSuggestRescue() {
        assertEquals(ARRIVAL, stay("meadow", true));
        for (int i = 0; i < 50; i++) {
            assertFalse(trail.sample("meadow"));
            assertEquals(NONE, trail.cue(true, i % 4 == 3));
        }
    }

    @Test void theRescueHintWorksEvenWhenThereIsNoGround() {
        assertEquals(RESCUE, stay(null, false));
    }
}
