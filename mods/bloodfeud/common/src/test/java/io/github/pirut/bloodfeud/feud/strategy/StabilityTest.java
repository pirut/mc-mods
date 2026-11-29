package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The calibration holds: 64 packs over 200 nights neither die out nor starve en masse, on either kind of ground. */
class StabilityTest {
    @Test
    void worldsStayAlive() {
        for (boolean varied : new boolean[]{false, true}) {
            for (long s = 1; s <= 3; s++) {
                StrategyLab lab = StrategyLab.of(64, s, s * 7 + 3, true, 1500, varied);
                for (int n = 0; n < 200; n++) lab.night();
                int packs = lab.feud().packs.size(), grunts = 0;
                for (Pack p : lab.feud().packs.values()) {
                    grunts += p.grunts;
                    for (double v : p.stores) assertTrue(Double.isFinite(v) && v >= 0);
                }
                String report = (varied ? "varied" : "uniform") + " seed " + s + ": " + packs + " packs, " + grunts + " grunts";
                assertTrue(packs >= 16 && packs <= 64 * 2, report);
                assertTrue(grunts >= 4 * packs, report);
            }
        }
    }
}
