package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** AC-15: a pack that slept 20 nights catches up on at most CATCH_UP_NIGHTS strategic nights. */
class CatchUpTest {
    @Test
    void sleepersCatchUpOnlySoFar() {
        Feud f = StrategyTesting.strategic(5);
        Pack p = StrategyTesting.pack(f, Family.SPIDERS, 0, 0, 1, 4);
        f.night(Feud.DAY, StrategyTesting.at(0, 0), StrategyTesting.PLACES);
        assertEquals(1, f.nightsPlayed.get(p.id));
        for (int n = 2; n <= 21; n++) f.night(n * Feud.DAY, StrategyTesting.at(90_000, 0), StrategyTesting.PLACES);
        f.night(22 * Feud.DAY, StrategyTesting.at(0, 0), StrategyTesting.PLACES);
        assertEquals(Feud.CATCH_UP_NIGHTS, f.nightsPlayed.get(p.id));
    }
}
