package io.github.pirut.bloodfeud.feud.territory;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import io.github.pirut.bloodfeud.feud.Worksite;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.Strategist;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WORKSITES.md, AC-48: the economy with worksites and wood against the same worlds with land and no worksites (the
 * D-45 calibration): packs still grow, build and deal with each other in measure, and worksites get built and used.
 */
class WorksCalibrationTest {
    /**
     * {packs alive, mean grunts, mean settlement level, raids, pacts, trades, mean cells, mean worksites, farms, pens,
     * fisheries, lumber camps (per pack), mean wood in store, mean food in store} over 4 worlds.
     */
    static double[] run(boolean works) {
        double[] out = new double[18];
        int count = 0;
        for (long s = 1; s <= 4; s++) {
            StrategyLab lab = StrategyLab.of(48, s, s + 1, true, 900, true);
            lab.feud().ground = new NoiseGround(s, false);
            Feud f = lab.feud();
            if (!works) {
                // the economy before worksites: no worksites, no wood spent
                f.tuning.siteStone = 1e9;
                f.tuning.lumberFood = 1e9;
                f.tuning.woodPerTier = 0;
                f.tuning.woodWear = 0;
                f.tuning.granaryStone = f.tuning.tanneryStone = f.tuning.forgeStone = f.tuning.towerStone = 1e9;
            }
            for (int n = 0; n < 100; n++) {
                lab.night();
                for (Strategist.Decision d : f.lastDecisions) {
                    if (d.action() == Strategist.Action.RAID) out[3]++;
                    if (d.action() == Strategist.Action.PACT) out[4]++;
                    if (d.action() == Strategist.Action.TRADE) out[5]++;
                }
            }
            out[0] += f.packs.size();
            for (Pack p : f.packs.values()) {
                out[1] += p.grunts;
                out[2] += p.tier == null ? 0 : p.tier.level;
                out[6] += p.cells.size();
                out[7] += p.worksites.size();
                for (Worksite w : p.worksites) {
                    if (!w.kind.hall()) out[8 + w.kind.ordinal()]++;
                    else if (w.whole()) out[14]++;
                }
                out[15] += p.armed;
                out[16] += p.armoured;
                out[17] += p.stores[Resource.LEATHER.ordinal()] + p.stores[Resource.WOOL.ordinal()];
                out[12] += p.stores[Resource.WOOD.ordinal()];
                out[13] += p.stores[Resource.FOOD.ordinal()];
                count++;
            }
        }
        for (int i : new int[]{0, 3, 4, 5}) out[i] /= 4;
        for (int i = 1; i < out.length; i++) if (i != 3 && i != 4 && i != 5) out[i] /= Math.max(1, count);
        return out;
    }

    static String describe(double[] r) {
        return String.format(java.util.Locale.ROOT,
                "%.0f packs, %.1f grunts, level %.2f, %.0f raids, %.0f pacts, %.0f trades, %.0f cells, "
                        + "%.2f worksites (farm %.2f, pen %.2f, fishery %.2f, lumber %.2f), wood %.1f, food %.1f, "
                        + "%.2f halls standing, %.1f armed, %.1f armoured, %.1f leather and wool",
                r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8], r[9], r[10], r[11], r[12], r[13], r[14], r[15], r[16], r[17]);
    }

    @Test
    void worksKeepTheEconomyInMeasure() {
        double[] off = run(false), on = run(true);
        String report = "without worksites: " + describe(off) + " | with worksites: " + describe(on);
        System.out.println("W1 calibration " + report);
        assertTrue(on[1] > 0.7 * off[1] && on[1] < 1.4 * off[1], "grunts out of measure: " + report);
        assertTrue(on[2] > 0.8 * off[2] && on[2] < 1.4 * off[2], "settlements out of measure: " + report);
        assertTrue(on[0] > 0.7 * off[0] && on[0] < 1.4 * off[0], "packs out of measure: " + report);
        assertTrue(on[7] > 0.8, "few worksites: " + report);
        for (int k = 8; k <= 11; k++) assertTrue(on[k] > 0.05, "a kind of worksite never built: " + report);
        assertTrue(on[14] > 0.5 && on[15] > 0.5 && on[16] > 0.3, "halls built and grunts kitted (CRAFTS.md, AC-55): " + report);
    }
}
