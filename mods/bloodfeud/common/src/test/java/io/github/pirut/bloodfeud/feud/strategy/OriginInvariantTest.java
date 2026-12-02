package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Pack;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-03 / INV-1: after 1000 nights, every pack ever seen started from a Brute and has a sane character. */
class OriginInvariantTest {
    @Test
    void everyPackHasAnOriginAndBoundedCharacter() {
        Set<UUID> seen = new HashSet<>();
        StrategyTesting.playRandom(3, 1000, f -> {
            for (Pack p : f.packs.values()) {
                if (seen.add(p.id)) {
                    assertNotNull(p.founder, "pack without a founding Brute");
                    assertNotNull(p.boss);
                }
                if (p.profile != null) {
                    for (double w : p.profile.weights()) assertTrue(w >= 0 && w <= 1, "weight " + w);
                }
            }
        });
        assertTrue(seen.size() > 5, "the world should have had packs: " + seen.size());
    }
}
