package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * AC-17: decided on another thread, the same snapshot and seed give the same decisions as on the server thread, and
 * nothing is applied until the game hands them back (the next tick).
 */
class AsyncEquivalenceTest {
    @Test
    void offThreadMatchesTheServerThread() throws Exception {
        StrategyLab lab = StrategyLab.of(40, 3, 9, true, 1500, true);
        Feud f = lab.feud();
        f.deferStrategy = true;
        for (int i = 0; i < 30; i++) {
            lab.night();
            Feud.PendingStrategy job = f.pendingStrategy();
            assertNotNull(job);
            List<Strategist.Decision> here = job.decide(f.strategist);
            List<Strategist.Decision> there = CompletableFuture.supplyAsync(() -> job.decide(f.strategist)).get();
            assertEquals(here, there);
            f.applyStrategy(job, there, lab.now());
        }
    }

    @Test
    void nothingIsAppliedBeforeTheDecisionsComeBack() {
        StrategyLab lab = StrategyLab.of(40, 3, 9, true, 1500, true);
        Feud f = lab.feud();
        f.deferStrategy = true;
        for (int i = 0; i < 10; i++) {
            EnumMap<Strategist.Action, Integer> before = new EnumMap<>(f.strategyStats);
            lab.night();
            assertEquals(before, f.strategyStats, "decisions were applied within the night");
            Feud.PendingStrategy job = f.pendingStrategy();
            assertNotNull(job);
            f.applyStrategy(job, job.decide(f.strategist), lab.now());
            int applied = f.strategyStats.values().stream().mapToInt(Integer::intValue).sum()
                    - before.values().stream().mapToInt(Integer::intValue).sum();
            assertEquals(f.lastDecisions.size(), applied);
            assertEquals(null, f.pendingStrategy());
        }
    }
}
