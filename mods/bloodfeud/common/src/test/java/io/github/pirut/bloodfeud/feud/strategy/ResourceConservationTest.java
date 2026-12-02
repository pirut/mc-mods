package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-05: stores never go negative, every unit is booked (in - out = change), and hunger costs grunts. */
class ResourceConservationTest {
    @Test
    void storesBalance() {
        StrategyLab lab = StrategyLab.of(48, 6, 2, true, 1500, true);
        Map<UUID, double[]> start = new HashMap<>();
        for (int n = 0; n < 120; n++) {
            for (Pack p : lab.feud().packs.values()) {
                start.computeIfAbsent(p.id, k -> {
                    double[] s = new double[Resource.COUNT * 3];
                    for (int r = 0; r < Resource.COUNT; r++) {
                        s[r] = p.stores[r];
                        s[Resource.COUNT + r] = p.inflow[r];
                        s[2 * Resource.COUNT + r] = p.outflow[r];
                    }
                    return s;
                });
            }
            lab.night();
            for (Pack p : lab.feud().packs.values()) {
                double[] s = start.get(p.id);
                for (int r = 0; r < Resource.COUNT; r++) {
                    assertTrue(p.stores[r] >= 0, p.title() + " has " + p.stores[r] + " " + Resource.values()[r]);
                    if (s == null) continue;
                    double change = p.stores[r] - s[r];
                    double booked = (p.inflow[r] - s[Resource.COUNT + r]) - (p.outflow[r] - s[2 * Resource.COUNT + r]);
                    assertEquals(booked, change, 1e-6, p.title() + " " + Resource.values()[r]);
                }
            }
        }
    }

    @Test
    void hungerCostsGrunts() {
        Feud f = StrategyTesting.strategic(1);
        f.terrain = (d, x, z) -> new double[Resource.COUNT]; // barren ground
        Pack p = StrategyTesting.pack(f, Family.ROTTEN, 0, 0, 1, 12);
        p.stores[Resource.FOOD.ordinal()] = 0;
        f.night(Feud.DAY, StrategyTesting.at(0, 0), StrategyTesting.PLACES);
        assertTrue(p.grunts < 12, "a starving pack keeps its grunts: " + p.grunts);
    }
}
