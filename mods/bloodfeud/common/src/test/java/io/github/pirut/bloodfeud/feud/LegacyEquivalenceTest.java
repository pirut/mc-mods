package io.github.pirut.bloodfeud.feud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * AC-02 / INV-3: with the strategic layer off, 20 seeds of 100 nights end exactly where the original engine
 * (0.1.0-beta.3, before the strategic layer) ended. The reference values were made by {@link LegacyScenario#main}
 * compiled against that engine, with the mod's resources (names, epithets) on the classpath; every night's whole-state
 * fingerprint and news count goes into each value.
 */
class LegacyEquivalenceTest {
    static final int[] ORIGINAL = {-1693636494, -648374127, -1298964670, -1474171207, 1463283416, -1920537246, 919028947,
            -892812736, 1823068955, -2099343048, -217815374, 426379284, -1257024120, -213344992, -1976904762, 391178241,
            -380416963, -1423618530, 1744650378, -55969631};

    @Test
    void strategyOffPlaysTheOriginalFeud() {
        for (long seed = 1; seed <= 20; seed++) {
            int got = LegacyScenario.play(seed, seed % 2 == 0, 100, f -> {
            });
            assertEquals(ORIGINAL[(int) seed - 1], got, "seed " + seed);
        }
    }
}
