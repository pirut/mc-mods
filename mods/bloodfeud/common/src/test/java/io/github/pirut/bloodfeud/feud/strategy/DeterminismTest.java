package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** AC-10 / INV-4: the same seed gives the same decisions, night after night; another seed doesn't. */
class DeterminismTest {
    static long decisionHash(long seed, int nights) {
        StrategyLab lab = StrategyLab.of(48, 11, seed, true, 1500, true);
        long h = 17;
        for (int i = 0; i < nights; i++) {
            lab.night();
            for (Strategist.Decision d : lab.feud().lastDecisions) {
                h = h * 31 + (d.pack() + "|" + d.action() + "|" + d.target() + "|" + d.why() + "|" + d.give() + "|" + d.take()).hashCode();
            }
        }
        return h;
    }

    @Test
    void sameSeedSameDecisions() {
        assertEquals(decisionHash(5, 60), decisionHash(5, 60));
        assertNotEquals(decisionHash(5, 60), decisionHash(6, 60));
    }

    /** AC-17 (the decision half): deciding a snapshot on another thread gives what deciding it here gives. */
    @Test
    void offThreadDecisionsAreTheSame() throws Exception {
        StrategyLab lab = StrategyLab.of(40, 3, 9, true, 1500, true);
        Feud f = lab.feud();
        f.deferStrategy = true;
        for (int i = 0; i < 30; i++) {
            lab.night();
            Feud.PendingStrategy job = f.pendingStrategy();
            List<Strategist.Decision> here = job.decide(f.strategist);
            List<Strategist.Decision> there = java.util.concurrent.CompletableFuture.supplyAsync(() -> job.decide(f.strategist)).get();
            assertEquals(here, there);
            f.applyStrategy(job, there, lab.now());
        }
    }

    @Test
    void theDecisionRandomIsOnlyTheSeed() {
        StrategyLab lab = StrategyLab.of(30, 3, 4, true, 1500, false);
        lab.feud().deferStrategy = true;
        lab.night();
        Feud.PendingStrategy job = lab.feud().pendingStrategy();
        new Random().nextLong(); // nothing outside the job's seed matters
        assertEquals(job.decide(new UtilityStrategist()), job.decide(new UtilityStrategist()));
    }
}
