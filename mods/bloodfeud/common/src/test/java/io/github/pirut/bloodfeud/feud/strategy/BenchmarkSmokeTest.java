package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.LegacyScenario;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-01: the benchmark harness runs, and runs the same way twice with the same seed, with the layer on and off. */
class BenchmarkSmokeTest {
    static String run(boolean on) {
        StrategyLab lab = StrategyLab.of(64, 2, 9, on, 1500, true);
        long total = 0;
        for (int i = 0; i < 25; i++) total += lab.night();
        assertTrue(total > 0);
        return LegacyScenario.fingerprintOf(lab.feud()) + "/" + lab.feud().strategyStats;
    }

    @Test
    void benchmarkIsReproducible() {
        assertEquals(run(true), run(true));
        assertEquals(run(false), run(false));
    }
}
