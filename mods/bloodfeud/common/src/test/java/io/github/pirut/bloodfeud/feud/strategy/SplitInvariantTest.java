package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.DeathCause;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Pack;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-12: a split happens only over the threshold and with a bond, and never makes a pack without a Brute. */
class SplitInvariantTest {
    @Test
    void splitsKeepToTheRules() {
        int splits = 0;
        for (long seed = 1; seed <= 12; seed++) {
            Feud f = StrategyTesting.strategic(seed);
            f.tuning.splitChance = 0.5;
            Set<java.util.UUID> bondedOnes = new HashSet<>();
            for (int k = 0; k < 6; k++) {
                Pack p = StrategyTesting.pack(f, Family.values()[k % Family.values().length], k * 3000, 0, 1, 14);
                // one Brute rose by killing the player: bonded; the pack was bloodied by the player
                Brute bonded = f.rise(p.family.defaultType, p.family, StrategyTesting.OW, k * 3000, 0, StrategyTesting.PLAYER,
                        Memory.Kind.ROSE, DeathCause.MELEE, p.id, 0);
                bondedOnes.add(bonded.id);
                f.playerTie(p, StrategyTesting.PLAYER).apply(Tie.Event.MEMBER_KILLED).apply(Tie.Event.MEMBER_KILLED);
            }
            for (int n = 1; n <= 30; n++) {
                for (int k = 0; k < 6; k++) f.night(n * Feud.DAY, StrategyTesting.at(k * 3000, 0), StrategyTesting.PLACES);
            }
            for (Feud.Split s : f.splits) {
                splits++;
                assertTrue(s.bonded(), "split without a bond");
                assertTrue(s.drive() >= f.tuning.splitThreshold, "split under the threshold: " + s.drive());
                Brute b = f.brute(s.brute());
                assertNotNull(b);
                Pack founded = f.pack(s.founded());
                if (founded != null) assertEquals(s.brute(), founded.founder);
                assertTrue(Feud.bonded(b));
            }
            for (Pack p : f.packs.values()) assertNotNull(p.founder);
        }
        assertTrue(splits > 0, "no split happened at all");
    }
}
