package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-16: over maxPacks, trim fades the least important packs (far away, never met, oldest) and keeps to the cap. */
class CapTest {
    @Test
    void trimKeepsToTheCap() {
        Feud f = StrategyTesting.strategic(4);
        f.maxPacks = 1000;
        Pack met = null;
        for (int i = 0; i < 40; i++) {
            Pack p = StrategyTesting.pack(f, Family.values()[i % Family.values().length], 20_000 + i * 500, 0, 1, 5);
            if (i == 0) {
                p.met.add(StrategyTesting.PLAYER);
                met = p;
            }
        }
        Pack near = StrategyTesting.pack(f, Family.ROTTEN, 0, 0, 1, 5);
        f.maxPacks = 20;
        f.night(Feud.DAY, StrategyTesting.at(0, 0), StrategyTesting.PLACES);
        assertTrue(f.packs.size() <= 20, "packs: " + f.packs.size());
        assertTrue(f.packs.containsKey(near.id), "the awake pack was faded");
        assertTrue(f.packs.containsKey(met.id), "a pack the player met went before ones no one met");
        assertFalse(f.packs.isEmpty());
    }
}
