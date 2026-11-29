package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.SettlementTier;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-06: upkeep matters. Without it, more packs reach a Town in 100 nights (Welch, p < 0.01, 30 seeds). */
class UpkeepAblationTest {
    static double towns(long seed, boolean upkeep) {
        StrategyLab lab = StrategyLab.of(32, seed, seed + 100, true, 1200, false);
        if (!upkeep) {
            lab.feud().tuning.upkeepPerGrunt = 0;
            lab.feud().tuning.upkeepPerBrute = 0;
        }
        for (int n = 0; n < 100; n++) lab.night();
        int town = 0;
        for (Pack p : lab.feud().packs.values()) if (p.tier == SettlementTier.TOWN) town++;
        return lab.feud().packs.isEmpty() ? 0 : town / (double) lab.feud().packs.size();
    }

    @Test
    void withoutUpkeepMorePacksBecomeTowns() {
        double[] with = new double[30], without = new double[30];
        for (int s = 0; s < 30; s++) {
            with[s] = towns(s + 1, true);
            without[s] = towns(s + 1, false);
        }
        double p = StrategyTesting.welchP(without, with);
        System.out.println("AC-06 town share with upkeep " + StrategyTesting.mean(with) + ", without " + StrategyTesting.mean(without) + ", p=" + p);
        assertTrue(StrategyTesting.mean(without) > StrategyTesting.mean(with)
                        && p < 0.01,
                "town share with upkeep " + StrategyTesting.mean(with) + ", without " + StrategyTesting.mean(without) + ", p=" + p);
    }
}
