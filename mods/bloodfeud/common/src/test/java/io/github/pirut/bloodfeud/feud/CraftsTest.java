package io.github.pirut.bloodfeud.feud;

import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.territory.Territory;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CRAFTS.md in the engine: leather and wool, halls chosen and built, what they do, kit and strength (AC-49 to AC-52). */
class CraftsTest {
    static final int LEATHER = Resource.LEATHER.ordinal(), WOOL = Resource.WOOL.ordinal(), ORE = Resource.ORE.ordinal();

    static Worksite built(Feud f, Pack p, Worksite.Kind k, long cell) {
        Worksite w = new Worksite(f.nextWorksite++, k, cell);
        w.built = 1;
        p.worksites.add(w);
        return w;
    }

    /** AC-49: cows give hides, sheep wool, pigs only more food. */
    @Test
    void pensGiveLeatherAndWool() {
        Feud f = WorksitesTest.feud(1);
        Pack p = WorksitesTest.pack(f);
        p.stores[Resource.STONE.ordinal()] = 0;
        p.stores[Resource.WOOD.ordinal()] = 0;
        f.tuning.woodIncome = 0;
        Worksite cows = built(f, p, Worksite.Kind.PEN, Territory.key(1, 0));
        cows.variant = "cow";
        cows.herd = Worksite.HERD;
        Worksite sheep = built(f, p, Worksite.Kind.PEN, Territory.key(2, 0));
        sheep.variant = "sheep";
        sheep.herd = Worksite.HERD;
        Worksite pigs = built(f, p, Worksite.Kind.PEN, Territory.key(1, 1));
        pigs.variant = "pig";
        pigs.herd = Worksite.HERD;
        WorksitesTest.night(f, 1);
        assertEquals(f.tuning.penLeather, cows.stock[LEATHER], 1e-9);
        assertEquals(0, cows.stock[WOOL], 0.0);
        assertEquals(f.tuning.penWool, sheep.stock[WOOL], 1e-9);
        assertEquals(0, pigs.stock[LEATHER] + pigs.stock[WOOL], 0.0);
        assertEquals(f.tuning.penYield * f.tuning.penFoodOnly, pigs.stock[Resource.FOOD.ordinal()], 1e-9, "pigs: more food");
        WorksitesTest.night(f, 2);
        assertTrue(p.stores[LEATHER] >= f.tuning.penLeather - 1e-9 && p.stores[WOOL] >= f.tuning.penWool - 1e-9, "home the next night");
    }

    /** AC-50: halls at the right level, near the settlement, never two of a kind; same seed, same choices. */
    @Test
    void hallsAreChosenNearTheSettlement() {
        List<String> a = new ArrayList<>(), b = new ArrayList<>();
        for (List<String> out : List.of(a, b)) {
            Feud f = WorksitesTest.feud(3);
            Pack p = WorksitesTest.pack(f);
            p.tier = SettlementTier.OUTPOST;
            for (int n = 1; n <= 16; n++) {
                for (int r : new int[]{Resource.WOOD.ordinal(), Resource.STONE.ordinal(), ORE}) p.stores[r] = 12;
                p.stores[Resource.FOOD.ordinal()] = 10;
                p.tier = SettlementTier.OUTPOST;
                WorksitesTest.night(f, n);
            }
            int hx = Feud.homeCell(p.campX()), hz = Feud.homeCell(p.campZ());
            java.util.Map<Worksite.Kind, Integer> count = new java.util.EnumMap<>(Worksite.Kind.class);
            for (Worksite w : p.worksites) {
                if (!w.kind.hall()) continue;
                count.merge(w.kind, 1, Integer::sum);
                int cx = Territory.cx(w.cell), cz = Territory.cz(w.cell);
                int ring = Math.max(Math.abs(cx - hx), Math.abs(cz - hz));
                assertEquals(3, ring, "near the settlement, clear of it: " + w.kind);
                out.add(w.kind + "@" + w.cell);
            }
            for (Worksite.Kind k : count.keySet()) assertTrue(count.get(k) <= Feud.maxHalls(p, k), k + ": " + count.get(k));
            assertTrue(count.containsKey(Worksite.Kind.FORGE), "a forge with ore to spare: " + count);
            assertTrue(count.containsKey(Worksite.Kind.GRANARY), "a granary: " + count);
        }
        assertEquals(a, b);
        // at a camp: no forge, no tannery, no towers
        Feud f = WorksitesTest.feud(4);
        Pack p = WorksitesTest.pack(f);
        p.tier = SettlementTier.CAMP;
        assertEquals(0, Feud.maxHalls(p, Worksite.Kind.FORGE));
        assertEquals(0, Feud.maxHalls(p, Worksite.Kind.TOWER));
        assertEquals(1, Feud.maxHalls(p, Worksite.Kind.GRANARY));
    }

    /** AC-51: what the halls do, and nothing at half standing. */
    @Test
    void hallsDoTheirWork() {
        Feud f = WorksitesTest.feud(5);
        Pack p = WorksitesTest.pack(f);
        p.tier = SettlementTier.OUTPOST;
        double cap = f.storeCap(p, ORE);
        Worksite granary = built(f, p, Worksite.Kind.GRANARY, Territory.key(1, 0));
        assertEquals(cap * f.tuning.granaryCap, f.storeCap(p, ORE), 1e-9, "a granary raises the caps");
        granary.condition = 0.4;
        assertEquals(cap, f.storeCap(p, ORE), 1e-9, "half wrecked, it does nothing");
        built(f, p, Worksite.Kind.TANNERY, Territory.key(0, 1));
        built(f, p, Worksite.Kind.FORGE, Territory.key(-1, 0));
        p.grunts = 3;
        p.stores[LEATHER] = 10;
        p.stores[WOOL] = 0.5; // wool for one set only
        p.stores[ORE] = 10;
        p.stores[Resource.WOOD.ordinal()] = 10;
        f.tuning.upkeepPerGrunt = 0; // no grunt drifts away
        WorksitesTest.night(f, 1);
        assertEquals(1, p.armoured, "armour only as far as the wool goes");
        assertTrue(p.armed >= 1 && p.armed <= p.grunts, "weapons: " + p.armed);
        for (int n = 2; n <= 6; n++) {
            p.stores[WOOL] = 10;
            p.stores[ORE] = 10;
            p.stores[LEATHER] = 10;
            WorksitesTest.night(f, n);
        }
        assertTrue(p.armoured <= p.grunts && p.armed <= p.grunts && p.plated <= p.armoured, "never past the grunts");
        p.grunts = 1;
        WorksitesTest.night(f, 7);
        assertTrue(p.armed <= 1 && p.armoured <= 1, "kit goes with the grunts who carried it");
    }

    /** AC-52: kit and towers make a pack stronger; without halls, strength is as before. */
    @Test
    void kitAndTowersMakeAPackStronger() {
        Feud f = WorksitesTest.feud(6);
        Pack p = WorksitesTest.pack(f);
        p.grunts = 8;
        double plain = f.strength(p);
        assertEquals(0, f.kitStrength(p), 0.0, "no kit, nothing added");
        p.armed = 8;
        p.armoured = 8;
        p.plated = 4;
        assertTrue(f.strength(p) > plain + 3, "kitted: " + f.strength(p) + " against " + plain);
        p.tier = SettlementTier.STRONGHOLD;
        assertEquals(1, f.towerDefence(p), 0.0);
        for (int i = 0; i < 3; i++) built(f, p, Worksite.Kind.TOWER, Territory.key(i - 1, 1));
        assertEquals(1 + 3 * f.tuning.towerDefence, f.towerDefence(p), 1e-12);
    }
}
