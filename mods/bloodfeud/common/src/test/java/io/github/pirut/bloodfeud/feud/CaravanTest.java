package io.github.pirut.bloodfeud.feud;

import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.territory.Territory;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TRADE.md in the engine: prices by need, caravans that carry trades, robbery, routes (AC-56, AC-57). */
class CaravanTest {
    static final int WOOD = Resource.WOOD.ordinal(), ORE = Resource.ORE.ordinal(), STONE = Resource.STONE.ordinal();

    /** Two settled packs 400 blocks apart. */
    static Pack[] pair(Feud f) {
        Pack a = WorksitesTest.pack(f);
        Brute boss = f.rise(Family.BONES.defaultType, Family.BONES, WorksitesTest.OW, 408, 8, null, null, null, null, 0);
        Pack b = f.form(boss, WorksitesTest.PLACES, 0, 6);
        b.homeX = 408;
        b.homeZ = 8;
        b.settling = false;
        f.updateSettlement(b);
        for (Pack p : new Pack[]{a, b}) java.util.Arrays.fill(p.stores, 0);
        return new Pack[]{a, b};
    }

    /** AC-56: the rate between what each side would accept, the greedier side's way; never more than the buyer has. */
    @Test
    void pricesComeFromNeed() {
        Feud f = WorksitesTest.feud(1);
        Pack[] ab = pair(f);
        Pack a = ab[0], b = ab[1];
        a.stores[WOOD] = 12; // a has wood to spare and no ore
        b.stores[ORE] = 6; // b has ore and no wood
        double[] t = f.terms(a, b, WOOD, ORE);
        assertNotNull(t, "both are better off");
        double rate = t[0] / t[1];
        double most = f.unitWorth(a.stores, ORE) / f.unitWorth(a.stores, WOOD);
        double least = f.unitWorth(b.stores, ORE) / f.unitWorth(b.stores, WOOD);
        assertTrue(rate >= Math.max(0.2, least) - 1e-9 && rate <= Math.min(5, most) + 1e-9, "rate " + rate + " in " + least + ".." + most);
        assertTrue(t[0] <= a.stores[WOOD] + 1e-9 && t[1] <= b.stores[ORE] + 1e-9);
        // moderate needs on both sides, so the price isn't pinned at a bound
        a.stores[WOOD] = 7;
        a.stores[ORE] = 2;
        b.stores[ORE] = 4;
        b.stores[WOOD] = 3;
        f.profile(b).greed = 1;
        f.profile(a).greed = 0;
        double greedy = f.terms(a, b, WOOD, ORE)[0] / f.terms(a, b, WOOD, ORE)[1];
        f.profile(b).greed = 0;
        f.profile(a).greed = 1;
        double meek = f.terms(a, b, WOOD, ORE)[0] / f.terms(a, b, WOOD, ORE)[1];
        assertTrue(greedy > meek, "a greedy seller gets more: " + greedy + " against " + meek);
        a.stores[WOOD] = 0.1; // pays for less than half a unit
        assertNull(f.terms(a, b, WOOD, ORE), "too little to pay with");
        a.stores[WOOD] = 12;
        a.stores[ORE] = 20; // a has all the ore it wants: it won't pay for more
        b.stores[WOOD] = 20;
        assertNull(f.terms(a, b, WOOD, ORE));
    }

    private static double[] total(Feud f, Pack a, Pack b) {
        double[] out = new double[Resource.COUNT];
        for (Resource r : Resource.values()) out[r.ordinal()] = f.heldAll(a, r) + f.heldAll(b, r);
        return out;
    }

    /** AC-57: what the caravan carries is out of both stores and in no one's twice; a trade goes there and back. */
    @Test
    void caravansCarryTradesThereAndBack() {
        Feud f = WorksitesTest.feud(2);
        Pack[] ab = pair(f);
        Pack a = ab[0], b = ab[1];
        a.stores[WOOD] = 10;
        b.stores[ORE] = 6;
        double[] before = total(f, a, b);
        f.sendCaravan(a, b, WOOD, ORE);
        Caravan c = f.caravanOf(a);
        assertNotNull(c);
        assertTrue(c.length >= 16 * 20, "about 400 blocks of road: " + c.length);
        assertEquals(10 - c.giveAmount, a.stores[WOOD], 1e-9, "paid out of store, onto the road");
        f.sendCaravan(a, b, WOOD, ORE);
        assertEquals(1, f.caravans.size(), "one caravan at a time");
        long now = 0;
        for (int step = 0; step < 100 && f.caravanOf(a) != null; step++) {
            now += 400;
            f.caravans(now);
            double[] mid = total(f, a, b);
            for (int r = 0; r < Resource.COUNT; r++) assertEquals(before[r], mid[r], 1e-9, "conserved, step " + step + " " + Resource.values()[r]);
        }
        assertNull(f.caravanOf(a), "home");
        assertEquals(c.takeAmount, a.stores[ORE], 1e-9, "the goods are home");
        assertEquals(c.giveAmount, b.stores[WOOD], 1e-9, "the seller was paid");
        assertTrue(f.tie(a, b.id).trust > 0 && f.tie(b, a.id).trust > 0, "a trade both take to heart");
    }

    @Test
    void robbedAndBrokenCaravansLoseWhatWasTaken() {
        Feud f = WorksitesTest.feud(3);
        Pack[] ab = pair(f);
        Pack a = ab[0], b = ab[1];
        a.stores[WOOD] = 10;
        b.stores[ORE] = 6;
        f.sendCaravan(a, b, WOOD, ORE);
        Caravan c = f.caravanOf(a);
        double[] before = total(f, a, b);
        double[] lost = f.caravanRobbed(c, WorksitesTest.PLAYER, "Steve", 0.25, 10);
        double[] after = total(f, a, b);
        for (int r = 0; r < Resource.COUNT; r++) assertEquals(before[r] - lost[r], after[r], 1e-9);
        assertTrue(lost[WOOD] > 0 && f.playerTie(a, WorksitesTest.PLAYER).grudge > 0, "robbed, and remembered");
        double grudge = f.playerTie(a, WorksitesTest.PLAYER).grudge;
        lost = f.caravanBroken(c, WorksitesTest.PLAYER, "Steve", 20);
        assertNull(f.caravanOf(a), "broken: no caravan");
        assertEquals(0, c.carried(), 1e-12);
        assertTrue(f.playerTie(a, WorksitesTest.PLAYER).grudge > grudge);
        double[] end = total(f, a, b);
        for (int r = 0; r < Resource.COUNT; r++) assertEquals(after[r] - lost[r], end[r], 1e-9);
    }

    /** AC-57: a route goes round closed land and over the cheapest ground, both ends included. */
    @Test
    void routesGoRoundTheRiver() {
        Territory t = new Territory();
        // a river along x = 5, closed except a ford at z = 8
        Territory.Ground land = (d, x, z) -> new Territory.CellInfo(x == 5 && z != 8 ? Territory.CellInfo.CLOSED : 1, null);
        long[] r = t.route(land, WorksitesTest.OW, Territory.key(0, 0), Territory.key(10, 0), 10_000);
        assertEquals(Territory.key(0, 0), r[0]);
        assertEquals(Territory.key(10, 0), r[r.length - 1]);
        Set<Long> seen = new HashSet<>();
        boolean ford = false;
        for (long k : r) {
            assertTrue(seen.add(k), "no chunk twice");
            assertTrue(Territory.cx(k) != 5 || Territory.cz(k) == 8, "never through the river");
            if (Territory.cx(k) == 5) ford = true;
        }
        assertTrue(ford, "it crosses at the ford: " + java.util.Arrays.toString(r));
        assertTrue(List.of(1).size() == 1);
    }
}
