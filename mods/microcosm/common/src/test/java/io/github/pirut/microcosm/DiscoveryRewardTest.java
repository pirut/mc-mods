package io.github.pirut.microcosm;

import static io.github.pirut.microcosm.DiscoveryTrail.Cue.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DiscoveryRewardTest {
    private final DiscoveryTrail trail = new DiscoveryTrail();

    private void settle(String name) {
        for (int i = 0; i < 4; i++) trail.sample(name);
    }

    private void quiet(String name, int samples) {
        for (int i = 0; i < samples; i++) {
            trail.sample(name);
            assertEquals(NONE, trail.cue(true, true));
        }
    }

    @Test void onlyNewRanksReplaceTheCorrespondingLandscape() {
        settle("meadow");
        assertEquals(ARRIVAL, trail.cue(true, true));
        quiet("meadow", 28);
        settle("canopy");
        trail.stamped(7, 0x7777_77ffL);
        assertEquals(HIGH_LIFT, trail.cue(true, true));
        quiet("canopy", 28);
        settle("mesa");
        trail.stamped(11, 0x7777_7fffL);
        assertEquals(LANDSCAPE, trail.cue(true, true));
        quiet("mesa", 28);
        settle("glacier");
        trail.stamped(15, 0x7777_ffffL);
        assertEquals(MAX_LIFT, trail.cue(true, true));
        quiet("glacier", 28);
        settle("lava");
        trail.stamped(31, 0xffff_ffffL);
        assertEquals(PRISM_WAKE, trail.cue(true, true));
        quiet("lava", 40);
    }

    @Test void aMarkOrRefusalGetsItsFullTimeEvenOnTheSameTickAsAnAward() {
        settle("plain");
        assertEquals(ARRIVAL, trail.cue(true, true));
        quiet("plain", 28);
        settle("canopy");
        trail.prompt();
        trail.stamped(7, 0xff);
        quiet("canopy", 12);
        trail.sample("canopy");
        assertEquals(HIGH_LIFT, trail.cue(true, true));
        quiet("canopy", 30);
    }

    @Test void rescueWinsAndTheRewardDoesNotResurface() {
        settle("canopy");
        trail.stamped(7, 0xff);
        assertEquals(ARRIVAL, trail.cue(true, true));
        for (int i = 0; i < 4; i++) {
            trail.sample("canopy");
            assertEquals(i == 3 ? RESCUE : NONE, trail.cue(true, false));
        }
        quiet("canopy", 40);
    }

    @Test void gearOnlyFollowsTheFirstStampAndNeverRepeats() {
        settle("meadow");
        trail.stamped(0, 1);
        assertEquals(ARRIVAL, trail.cue(true, true));
        quiet("meadow", 11);
        trail.sample("meadow");
        assertEquals(GEAR, trail.cue(true, true));
        quiet("meadow", 40);
        settle("field");
        trail.stamped(1, 3);
        assertEquals(LANDSCAPE, trail.cue(true, true));
        quiet("field", 40);
    }

    @Test void openingTheJournalCancelsTheInvitation() {
        settle("meadow");
        trail.stamped(0, 1);
        assertEquals(ARRIVAL, trail.cue(true, true));
        trail.dismissGear();
        quiet("meadow", 40);
    }

    @Test void aPromptCancelsTheInvitation() {
        settle("meadow");
        trail.stamped(0, 1);
        assertEquals(ARRIVAL, trail.cue(true, true));
        trail.prompt();
        quiet("meadow", 40);
    }

    @Test void aChangeOfSceneryCancelsTheInvitationAndKeepsTheNewLandscape() {
        settle("meadow");
        trail.stamped(0, 1);
        assertEquals(ARRIVAL, trail.cue(true, true));
        quiet("canopy", 27);
        trail.sample("canopy");
        assertEquals(LANDSCAPE, trail.cue(true, true));
        quiet("canopy", 40);
    }

    @Test void aRankEarnedOnLandingWaitsForTheScaleAndSurvivesTheNextCrossing() {
        settle("canopy");
        trail.stamped(7, 0xff);
        assertEquals(ARRIVAL, trail.cue(true, true));
        quiet("mesa", 11);
        trail.sample("mesa");
        assertEquals(HIGH_LIFT, trail.cue(true, true));
        quiet("mesa", 27);
        trail.sample("mesa");
        assertEquals(LANDSCAPE, trail.cue(true, true));
    }
}
