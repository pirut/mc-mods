package io.github.pirut.bloodfeud.feud.territory;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.Strategist;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TERRITORY.md, AC-40: what a pack's land gives makes its yields, and rich land at a border draws raids. */
class GroundTest {
    static StrategyLab lab(long seed, double wGround) {
        StrategyLab lab = StrategyLab.of(48, seed, seed + 1, true, 900, true);
        lab.feud().ground = new NoiseGround(seed, false);
        lab.feud().tuning.wGround = wGround;
        return lab;
    }

    @Test
    void yieldsFollowTheCellsHeld() {
        StrategyLab lab = lab(5, 1.6);
        Feud f = lab.feud();
        for (int n = 0; n < 30; n++) lab.night();
        int checked = 0;
        for (Pack p : f.packs.values()) {
            if (p.cells.isEmpty() || p.groundGives == null) continue;
            double[] sum = new double[Resource.COUNT];
            for (long k : p.cells) {
                double[] g = f.territory.info(f.ground, p.dimension, k).gives();
                for (int r = 0; r < Resource.COUNT; r++) sum[r] += g[r];
            }
            for (int r = 0; r < Resource.COUNT; r++) assertEquals(sum[r] / p.cells.size(), p.groundGives[r], 1e-9);
            assertTrue(f.yields(p) == p.groundYields, "yields don't come from the land");
            checked++;
        }
        assertTrue(checked > 10, "only " + checked + " packs hold known land");
    }

    /**
     * When a pack raids a neighbour whose land touches its own, how much richer (in what the raider lacks) that
     * neighbour's land is than the raider's other touching neighbours', on average over many raids.
     */
    static double[] richTargetEdge(double wGround) {
        double edge = 0;
        int raids = 0;
        for (long s = 1; s <= 4; s++) {
            StrategyLab lab = lab(s, wGround);
            Feud f = lab.feud();
            f.deferStrategy = true;
            for (int n = 0; n < 120; n++) {
                lab.night();
                Feud.PendingStrategy job = f.pendingStrategy();
                Map<UUID, Strategist.PackView> views = new HashMap<>();
                for (Strategist.PackView v : job.snapshot().packs()) views.put(v.id(), v);
                var decisions = job.decide(f.strategist);
                for (Strategist.Decision d : decisions) {
                    if (d.action() != Strategist.Action.RAID) continue;
                    Strategist.PackView a = views.get(d.pack());
                    if (a == null || !a.borders().contains(d.target()) || a.borders().size() < 2) continue;
                    double target = 0, others = 0;
                    int count = 0;
                    for (UUID o : a.borders()) {
                        Strategist.PackView b = views.get(o);
                        if (b == null) continue;
                        double rich = richness(a, b, job.snapshot().tuning());
                        if (o.equals(d.target())) target = rich;
                        else {
                            others += rich;
                            count++;
                        }
                    }
                    if (count == 0) continue;
                    edge += target - others / count;
                    raids++;
                }
                f.applyStrategy(job, decisions, lab.now());
            }
        }
        return new double[]{raids == 0 ? 0 : edge / raids, raids};
    }

    static double richness(Strategist.PackView a, Strategist.PackView b, io.github.pirut.bloodfeud.feud.strategy.Tuning t) {
        double sum = 0;
        for (int r = 0; r < Resource.COUNT; r++) {
            double want = t.want(r);
            double lack = want > 0 ? Math.max(0, Math.min(1, (want - a.stores()[r]) / want)) : 0;
            if (io.github.pirut.bloodfeud.feud.strategy.Terrain.AVERAGE[r] <= 0) continue; // leather and wool: no land gives them
            sum += lack * Math.max(0, b.ground()[r] / io.github.pirut.bloodfeud.feud.strategy.Terrain.AVERAGE[r] - 0.8);
        }
        return sum;
    }

    @Test
    void richLandAtTheBorderDrawsRaids() {
        double[] on = richTargetEdge(1.6), off = richTargetEdge(0);
        String report = String.format(java.util.Locale.ROOT, "rich-target edge with the factor %.3f (%d raids), without %.3f (%d raids)",
                on[0], (int) on[1], off[0], (int) off[1]);
        System.out.println("AC-40 " + report);
        assertTrue(on[1] >= 20, "too few border raids to tell: " + report);
        assertTrue(on[0] > 0 && on[0] > off[0] + 0.02, report);
    }
}
