package io.github.pirut.microcosm;

import static io.github.pirut.microcosm.DiscoveryTrail.Cue.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementRequirements;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FieldJournalRewardTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static DiscoveryTrail landing(String name) {
        var trail = new DiscoveryTrail();
        for (int i = 0; i < 4; i++) trail.sample(name);
        return trail;
    }

    private static void quiet(DiscoveryTrail trail, String name, int samples) {
        for (int i = 0; i < samples; i++) {
            trail.sample(name);
            assertEquals(NONE, trail.cue(true, true));
        }
    }

    @Test void onlyTheFirstSuccessfulCriterionGrantCanCelebrateEvenAcrossVisits() {
        var page = new AdvancementProgress();
        var requirements = AdvancementRequirements.allOf(List.of("deep", "sculk", "end", "lava"));
        page.update(requirements);
        for (String name : List.of("deep", "sculk", "end")) assertTrue(page.grantProgress(name));
        var trail = landing("lava");
        assertNull(trail.survey(false));
        FieldJournal.record(trail.survey(true), trail, path -> {
            assertEquals("journal/7", path);
            return page.grantProgress("lava");
        }, () -> 0xf000_000fL);
        assertEquals(ARRIVAL, trail.cue(true, true));
        quiet(trail, "lava", 11);
        trail.sample("lava");
        assertEquals(HIGH_LIFT, trail.cue(true, true));
        quiet(trail, "lava", 40);
        assertNull(trail.survey(true));

        page.update(requirements);
        var revisit = landing("lava");
        FieldJournal.record(revisit.survey(true), revisit, path -> page.grantProgress("lava"),
                () -> fail("A repeat grant must not read the journal"));
        assertEquals(ARRIVAL, revisit.cue(true, true));
        quiet(revisit, "lava", 40);
    }

    @Test void missingChapterOrUnknownLandscapeIsSilent() {
        var trail = landing("field");
        FieldJournal.record("field", trail, path -> false, () -> fail("No chapter"));
        FieldJournal.record("unknown", trail, path -> fail("Unknown path"), () -> fail("No stamp"));
        assertEquals(ARRIVAL, trail.cue(true, true));
        quiet(trail, "field", 40);
    }
}
