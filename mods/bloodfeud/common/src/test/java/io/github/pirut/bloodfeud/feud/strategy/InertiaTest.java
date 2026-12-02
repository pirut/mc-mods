package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-11: no pack changes plan from one night to the next unless something critical happened to it. */
class InertiaTest {
    @Test
    void plansHold() {
        StrategyLab lab = StrategyLab.of(48, 12, 4, true, 1500, true);
        Feud f = lab.feud();
        f.deferStrategy = true;
        int kept = 0, broken = 0;
        for (int n = 0; n < 120; n++) {
            lab.night();
            Feud.PendingStrategy job = f.pendingStrategy();
            Map<UUID, Strategist.PackView> views = new HashMap<>();
            for (Strategist.PackView v : job.snapshot().packs()) views.put(v.id(), v);
            List<Strategist.Decision> decisions = job.decide(f.strategist);
            long night = job.snapshot().night();
            for (Strategist.Decision d : decisions) {
                Strategist.PackView v = views.get(d.pack());
                if (v.plan() == null || !v.plan().active(night) || d.action() == Strategist.Action.IDLE) continue;
                boolean same = d.action() == v.plan().action() && Objects.equals(d.target(), v.plan().target());
                if (v.alarmed()) {
                    if (!same) broken++;
                    continue;
                }
                assertTrue(same, "changed plan without cause: " + v.plan() + " -> " + d);
                kept++;
            }
            f.applyStrategy(job, decisions, lab.now());
        }
        assertTrue(kept > 20, "plans kept: " + kept + ", changed after a critical event: " + broken);
    }
}
