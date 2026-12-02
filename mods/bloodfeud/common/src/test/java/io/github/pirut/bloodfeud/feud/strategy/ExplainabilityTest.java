package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-04 / INV-5: every decision says why, with its weightiest factors; every deed done goes in the chronicle with it. */
class ExplainabilityTest {
    @Test
    void decisionsExplainThemselves() {
        StrategyLab lab = StrategyLab.of(48, 4, 5, true, 1500, true);
        int deeds = 0;
        for (int n = 0; n < 60; n++) {
            lab.night();
            for (Strategist.Decision d : lab.feud().lastDecisions) {
                assertFalse(d.why() == null || d.why().isBlank(), "a decision without a reason: " + d);
                assertFalse(d.factors() == null || d.factors().isBlank(), "a decision without factors: " + d);
                if (d.action() == Strategist.Action.IDLE) continue;
                Pack p = lab.feud().pack(d.pack());
                if (p == null) continue; // it fell tonight
                deeds++;
                boolean told = p.chronicle.stream().anyMatch(e -> e.text().contains(d.why()));
                assertTrue(told, "the chronicle of " + p.title() + " doesn't say why: " + d.why());
                assertFalse(p.lastWhy.isEmpty());
            }
        }
        assertTrue(deeds > 50, "deeds: " + deeds);
    }
}
