package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.DeathCause;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Pack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-08 / INV-7: a pack feels about a player as it feels about a pack, and a massacre it witnessed shows. */
class PlayerFactionTest {
    static double grudgeAfter(boolean massacre) {
        Feud f = StrategyTesting.strategic(8);
        Pack p = StrategyTesting.pack(f, Family.BONES, 100, 100, 1, 10);
        if (massacre) {
            for (int i = 0; i < 3; i++) { // it watched the player cut its kind down; the ones who lived rose in it
                f.rise("minecraft:skeleton", Family.BONES, StrategyTesting.OW, 100, 100, StrategyTesting.PLAYER,
                        Memory.Kind.SAW_KILLS, null, p.id, 0);
            }
        }
        for (int n = 1; n <= 3; n++) f.night(n * Feud.DAY, StrategyTesting.at(100, 100), StrategyTesting.PLACES);
        Tie t = p.playerTies.get(StrategyTesting.PLAYER);
        return t == null ? 0 : t.grudge;
    }

    @Test
    void aWitnessedMassacreBreedsAGrudge() {
        double calm = grudgeAfter(false), massacre = grudgeAfter(true);
        assertTrue(massacre > calm, "grudge after a massacre " + massacre + " vs " + calm);
    }

    @Test
    void killingTheBossWeighsMoreThanAGrunt() {
        Feud f = StrategyTesting.strategic(2);
        Pack a = StrategyTesting.pack(f, Family.ROTTEN, 0, 0, 1, 6);
        Pack b = StrategyTesting.pack(f, Family.ROTTEN, 5000, 0, 1, 6);
        Brute memberA = f.members(a).get(1);
        f.killedByPlayer(memberA.id, StrategyTesting.PLAYER, DeathCause.MELEE, false, 10);
        f.killedByPlayer(b.boss, StrategyTesting.PLAYER, DeathCause.MELEE, false, 10);
        assertTrue(b.playerTies.get(StrategyTesting.PLAYER).grudge > a.playerTies.get(StrategyTesting.PLAYER).grudge);
        // the same kind of feeling a pack has for a pack
        assertSame(Tie.class, a.playerTies.get(StrategyTesting.PLAYER).getClass());
    }
}
