package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-27, AC-28 (WORK.md): what is dug out lies at the face until carried home, and miners dig what the pack lacks. */
class MinersTest {
    private static final Resource[] DUG = {Resource.STONE, Resource.ORE, Resource.RARE_ORE};

    private static double[] held(Pack p) {
        double[] h = new double[Resource.COUNT];
        for (Resource r : Resource.values()) h[r.ordinal()] = Feud.held(p, r);
        return h;
    }

    /** AC-27: between nights, digging and going back conserve everything; delivering loses only what overflows; dying loses the load. */
    @Test
    void minersConserveWhatTheyCarry() {
        StrategyLab lab = StrategyLab.of(48, 11, 12, true, 1500, true);
        Feud f = lab.feud();
        Random rng = new Random(99);
        int digs = 0, deliveries = 0, losses = 0, returns = 0;
        for (int n = 0; n < 80; n++) {
            lab.night();
            for (Pack p : f.packs.values()) {
                assertTrue(p.loads.isEmpty() || n > 0, "loads before any miner went out");
                for (Resource r : DUG) assertTrue(p.face[r.ordinal()] >= 0, p.title() + " face " + r);
            }
            List<Pack> packs = new ArrayList<>(f.packs.values());
            for (int step = 0; step < 300; step++) {
                Pack p = packs.get(rng.nextInt(packs.size()));
                UUID miner = new UUID(p.id.getMostSignificantBits(), rng.nextInt(3));
                double[] before = held(p), outBefore = p.outflow.clone();
                switch (rng.nextInt(4)) {
                    case 0 -> {
                        Resource r = f.digFor(p);
                        if (r == null) r = DUG[rng.nextInt(DUG.length)];
                        double got = f.dig(p, miner, r, rng.nextDouble() * 0.6);
                        if (got > 0) digs++;
                        double total = 0;
                        for (double v : f.load(p, miner)) total += v;
                        assertTrue(total <= Feud.LOAD + 1e-12, "a load over " + Feud.LOAD + ": " + total);
                        assertArrayEquals(before, held(p), "dig");
                    }
                    case 1 -> {
                        if (f.delivered(p, miner) > 0) deliveries++;
                        double[] after = held(p);
                        for (int r = 0; r < Resource.COUNT; r++) {
                            double overflow = p.outflow[r] - outBefore[r];
                            assertEquals(before[r] - overflow, after[r], 1e-9, "deliver " + Resource.values()[r]);
                        }
                    }
                    case 2 -> {
                        double[] load = f.load(p, miner);
                        double[] lost = f.loadLost(p, miner);
                        if (lost[0] + lost[1] + lost[2] + lost[3] + lost[4] > 0) losses++;
                        double[] after = held(p);
                        for (int r = 0; r < Resource.COUNT; r++) {
                            assertEquals(load[r], lost[r], 0.0, "the lost load");
                            assertEquals(before[r] - load[r], after[r], 1e-9, "loss " + Resource.values()[r]);
                        }
                    }
                    default -> {
                        if (!p.loads.isEmpty()) returns++;
                        f.loadBack(p, miner);
                        assertArrayEquals(before, held(p), "back to the face");
                    }
                }
            }
        }
        assertTrue(digs > 100 && deliveries > 20 && losses > 20 && returns > 20,
                "too few moves: " + digs + " digs, " + deliveries + " deliveries, " + losses + " losses, " + returns + " returns");
    }

    private static void assertArrayEquals(double[] want, double[] got, String what) {
        for (int r = 0; r < want.length; r++) assertEquals(want[r], got[r], 1e-9, what + " " + Resource.values()[r]);
    }

    /** AC-27: with no miners, a night's stone, ore and rare ore wait at the face and reach the stores the next night. */
    @Test
    void unwatchedGroundReachesTheStoresOneNightLater() {
        Feud f = StrategyTesting.strategic(4);
        f.tuning.crowd = 0;
        double[] ground = {1.0, 1.0, 1.3, 0.8, 0.5, 1.0, 0, 0};
        f.terrain = (d, x, z) -> ground.clone();
        Pack p = StrategyTesting.pack(f, Family.ROTTEN, 0, 0, 1, 6);
        Tuning t = f.tuning;
        double[] income = {0, 0, t.stoneIncome * ground[2], t.oreIncome * ground[3], t.rareIncome * ground[4]};
        f.night(Feud.DAY, StrategyTesting.at(0, 0), StrategyTesting.PLACES);
        for (Resource r : DUG) assertEquals(income[r.ordinal()], p.face[r.ordinal()], 1e-12, "first night's face " + r);
        double rareBefore = p.stores[Resource.RARE_ORE.ordinal()];
        f.night(2 * Feud.DAY, StrategyTesting.at(0, 0), StrategyTesting.PLACES);
        // rare ore wears nothing and is spent only on a Boss's level, far off with 0.5 a night
        assertEquals(rareBefore + income[Resource.RARE_ORE.ordinal()], p.stores[Resource.RARE_ORE.ordinal()], 1e-12,
                "the first night's rare ore in store");
        for (Resource r : DUG) assertEquals(income[r.ordinal()], p.face[r.ordinal()], 1e-12, "second night's face " + r);
        assertTrue(p.loads.isEmpty());
    }

    /** AC-28: the pack digs what it lacks most, not what lies thickest; nothing at the face, nothing to dig. */
    @Test
    void digsWhatItLacks() {
        Feud f = StrategyTesting.strategic(5);
        Pack p = StrategyTesting.pack(f, Family.ROTTEN, 0, 0, 1, 6);
        assertNull(f.digFor(p), "nothing at the face");
        p.face[Resource.STONE.ordinal()] = 1.0;
        p.face[Resource.ORE.ordinal()] = 0.2;
        p.stores[Resource.STONE.ordinal()] = 9;
        p.stores[Resource.ORE.ordinal()] = 0;
        assertEquals(Resource.ORE, f.digFor(p));
        assertTrue(f.digWhy(p, Resource.ORE).startsWith("short of ore"), f.digWhy(p, Resource.ORE));
        p.stores[Resource.ORE.ordinal()] = 20;
        assertEquals(Resource.STONE, f.digFor(p), "ore enough, stone short");
        p.face[Resource.STONE.ordinal()] = Feud.DIG_MIN / 2;
        assertEquals(Resource.ORE, f.digFor(p), "too little stone to be worth a trip");
        p.face[Resource.ORE.ordinal()] = 0;
        assertNull(f.digFor(p));
    }
}
