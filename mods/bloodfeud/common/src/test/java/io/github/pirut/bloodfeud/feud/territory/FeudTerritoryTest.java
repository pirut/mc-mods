package io.github.pirut.bloodfeud.feud.territory;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** TERRITORY.md in the engine: packs' ground grows over real nights, raids take ground, and it costs little (AC-37). */
class FeudTerritoryTest {
    /** Rough land: a ridge every 24 chunks with gaps, a river every 31 chunks with fords. */
    static final Territory.Ground ROUGH = (d, x, z) -> {
        if (Math.floorMod(x, 24) == 0 && Math.floorMod(z, 9) != 0) return new Territory.CellInfo(30, null);
        if (Math.floorMod(z, 31) == 0 && Math.floorMod(x, 7) != 0) return new Territory.CellInfo(Territory.CellInfo.CLOSED, null);
        return new Territory.CellInfo(1 + 0.3 * Math.floorMod(x * 7 + z * 13, 3), new double[]{0.5, 0.5, 0.5, 0.3, 0.1});
    };

    @Test
    void groundGrowsOverRealNightsAndStaysSound() {
        StrategyLab lab = StrategyLab.of(48, 3, 4, true, 1500, true);
        Feud f = lab.feud();
        f.ground = ROUGH;
        for (int n = 0; n < 60; n++) {
            lab.night();
            Map<Long, UUID> held = new HashMap<>();
            for (Pack p : f.packs.values()) {
                for (long k : p.cells) assertTrue(held.put(k, p.id) == null, "a cell held twice on night " + n);
            }
        }
        int withGround = 0, cells = 0;
        for (Pack p : f.packs.values()) {
            if (!p.cells.isEmpty()) withGround++;
            cells += p.cells.size();
        }
        assertTrue(withGround > f.packs.size() / 2, withGround + " of " + f.packs.size() + " packs hold ground");
        assertTrue(cells > 10 * withGround, "packs hold little: " + cells + " cells");
    }

    /** AC-37 (engine): a night's territory for 1000 packs, all awake. */
    @Test
    void aThousandPacksCostLittle() {
        Territory t = new Territory();
        java.util.List<Territory.Claimant> all = new java.util.ArrayList<>();
        java.util.Random r = new java.util.Random(11);
        for (int i = 0; i < 1000; i++) {
            // homes at least 6 chunks (96 blocks) apart, as packs keep theirs
            int x = (i % 40) * 7 + r.nextInt(2), z = (i / 40) * 7 + r.nextInt(2);
            all.add(new Territory.Claimant(new UUID(1, i), "minecraft:overworld", x, z, 6 + r.nextInt(8), null, true,
                    new java.util.HashSet<>()));
        }
        for (int n = 0; n < 10; n++) t.night(ROUGH, all); // grown, and the land read
        long best = Long.MAX_VALUE;
        for (int n = 0; n < 5; n++) {
            long t0 = System.nanoTime();
            t.night(ROUGH, all);
            best = Math.min(best, System.nanoTime() - t0);
        }
        System.out.println("AC-37 territory night, 1000 packs: " + best / 1_000_000 + " ms");
        assertTrue(best < 2_000_000_000L, "a territory night took " + best / 1_000_000 + " ms");
    }

    /** T4: with territory, a pack's ground is the chunks it holds: patrols find you there, and a place has one holder. */
    @Test
    void groundIsWhatItHolds() {
        io.github.pirut.bloodfeud.feud.Feud f = new io.github.pirut.bloodfeud.feud.Feud(new java.util.Random(1));
        f.strategist = new io.github.pirut.bloodfeud.feud.strategy.UtilityStrategist();
        f.ground = ROUGH;
        io.github.pirut.bloodfeud.feud.Brute b = f.rise("minecraft:zombie", io.github.pirut.bloodfeud.feud.Family.ROTTEN,
                "minecraft:overworld", 0, 0, null, null, null, null, 0);
        Pack p = f.form(b, (r, d, x, z) -> "Mossy Ravine", 0, 6);
        for (int x = 0; x < 3; x++) p.cells.add(Territory.key(x, 0));
        assertTrue(f.inTerritory(p, "minecraft:overworld", 40, 5), "in a held chunk");
        assertTrue(!f.inTerritory(p, "minecraft:overworld", 5, 40), "a chunk it doesn't hold, however near");
        assertTrue(f.holder("minecraft:overworld", 20, 3) == p);
        assertTrue(f.holder("minecraft:overworld", 20, 300) == null);
        f.territoryOn = false;
        assertTrue(f.inTerritory(p, "minecraft:overworld", 5, 40), "territory off: the old radius");
    }
}
