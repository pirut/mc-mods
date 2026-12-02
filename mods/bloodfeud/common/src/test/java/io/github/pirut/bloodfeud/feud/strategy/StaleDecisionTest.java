package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.DeathCause;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-21: a decision about a pack that broke up or lost its Boss since the snapshot is dropped, never applied blind. */
class StaleDecisionTest {
    @Test
    void decisionsAboutAChangedWorldAreDropped() {
        StrategyLab lab = StrategyLab.of(40, 8, 3, true, 1200, true);
        Feud f = lab.feud();
        f.deferStrategy = true;
        int dropped = 0;
        for (int n = 0; n < 40; n++) {
            lab.night();
            Feud.PendingStrategy job = f.pendingStrategy();
            List<Strategist.Decision> decisions = job.decide(f.strategist);
            List<Strategist.Decision> targeted = new ArrayList<>();
            for (Strategist.Decision d : decisions) if (d.action() != Strategist.Action.IDLE) targeted.add(d);
            if (targeted.isEmpty()) {
                f.applyStrategy(job, decisions, lab.now());
                continue;
            }
            // between the snapshot and the decisions coming back, a player kills the first target's Boss for good
            Strategist.Decision d = null;
            for (Strategist.Decision x : targeted) {
                Pack t = f.pack(x.target());
                if (t != null && f.brute(t.boss) != null && f.brute(t.boss).alive) {
                    d = x;
                    break;
                }
            }
            if (d == null) {
                f.applyStrategy(job, decisions, lab.now());
                continue;
            }
            Pack target = f.pack(d.target());
            f.killedByPlayer(target.boss, StrategyTesting.PLAYER, DeathCause.MELEE, true, lab.now());
            int stale = f.staleDecisions;
            f.applyStrategy(job, decisions, lab.now());
            assertTrue(f.staleDecisions > stale, "a decision about a pack whose Boss died was applied");
            Strategist.Decision dropped0 = d;
            assertTrue(f.lastDecisions.stream().noneMatch(x -> x == dropped0));
            dropped += f.staleDecisions - stale;
        }
        assertTrue(dropped > 0);
        assertEquals(dropped, f.staleDecisions);
    }
}
