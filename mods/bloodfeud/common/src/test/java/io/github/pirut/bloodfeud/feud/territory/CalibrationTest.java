package io.github.pirut.bloodfeud.feud.territory;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import io.github.pirut.bloodfeud.feud.strategy.Strategist;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TERRITORY.md, T2: the economy with land as cells against the same worlds without (D-19 again): packs still grow,
 * build and deal with each other in the same measure, give or take.
 */
class CalibrationTest {
    /** {packs alive, mean grunts, mean settlement level, raids, pacts, trades, mean cells} over 4 worlds. */
    static double[] run(boolean land) {
        double packs = 0, grunts = 0, tiers = 0, raids = 0, pacts = 0, trades = 0, cells = 0;
        int count = 0;
        for (long s = 1; s <= 4; s++) {
            StrategyLab lab = StrategyLab.of(48, s, s + 1, true, 900, true);
            if (land) {
                lab.feud().ground = new NoiseGround(s, false);
                // land alone, as in D-45: worksites and wood are WorksCalibrationTest's (WORKSITES.md, AC-48)
                lab.feud().tuning.siteStone = 1e9;
                lab.feud().tuning.lumberFood = 1e9;
                lab.feud().tuning.woodPerTier = 0;
                lab.feud().tuning.woodWear = 0;
            }
            Feud f = lab.feud();
            for (int n = 0; n < 100; n++) {
                lab.night();
                for (Strategist.Decision d : f.lastDecisions) {
                    if (d.action() == Strategist.Action.RAID) raids++;
                    if (d.action() == Strategist.Action.PACT) pacts++;
                    if (d.action() == Strategist.Action.TRADE) trades++;
                }
            }
            packs += f.packs.size();
            for (Pack p : f.packs.values()) {
                grunts += p.grunts;
                tiers += p.tier == null ? 0 : p.tier.level;
                cells += p.cells.size();
                count++;
            }
        }
        return new double[]{packs / 4, grunts / count, tiers / count, raids / 4, pacts / 4, trades / 4, cells / count};
    }

    @Test
    void landKeepsTheEconomyInMeasure() {
        double[] off = run(false), on = run(true);
        String report = String.format(java.util.Locale.ROOT,
                "without land: %.0f packs, %.1f grunts, level %.2f, %.0f raids, %.0f pacts, %.0f trades | "
                        + "with land: %.0f packs, %.1f grunts, level %.2f, %.0f raids, %.0f pacts, %.0f trades, %.0f cells a pack",
                off[0], off[1], off[2], off[3], off[4], off[5], on[0], on[1], on[2], on[3], on[4], on[5], on[6]);
        System.out.println("T2 calibration " + report);
        assertTrue(on[1] > 0.6 * off[1] && on[1] < 1.6 * off[1], "grunts out of measure: " + report);
        assertTrue(on[2] > 0.6 * off[2], "settlements out of measure: " + report);
        assertTrue(on[0] > 0.6 * off[0], "packs died out: " + report);
        assertTrue(on[6] > 20, "packs hold little land: " + report);
    }
}
