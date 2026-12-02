package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC-13 / AC-26: a night with 1000 awake packs costs less than (1000/64)^1.5 times a night with 64, at the same
 * density. Medians after a warm-up, best of three, so a busy machine doesn't fail it.
 */
class ScalingTest {
    static double median(int packs) {
        double radius = 1500 * Math.sqrt(packs / 64.0);
        StrategyLab lab = StrategyLab.of(packs, 21, 5, true, radius, true);
        for (int i = 0; i < 8; i++) lab.night();
        long[] t = new long[15];
        for (int i = 0; i < t.length; i++) t[i] = lab.night();
        Arrays.sort(t);
        return t[t.length / 2];
    }

    @Test
    void costGrowsSlowerThanTheBudget() {
        double budget = Math.pow(1000 / 64.0, 1.5), best = Double.MAX_VALUE;
        String report = "";
        for (int attempt = 0; attempt < 3 && best >= budget; attempt++) {
            double small = median(64), big = median(1000);
            best = Math.min(best, big / Math.max(1, small));
            report += String.format(java.util.Locale.ROOT, " [64: %.2f ms, 1000: %.2f ms]", small / 1e6, big / 1e6);
        }
        System.out.println("AC-13 cost ratio " + best + " (budget " + budget + ")" + report);
        assertTrue(best < budget, "cost ratio " + best + " >= " + budget + report);
    }
}
