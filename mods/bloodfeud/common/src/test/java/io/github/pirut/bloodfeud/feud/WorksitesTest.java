package io.github.pirut.bloodfeud.feud;

import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.UtilityStrategist;
import io.github.pirut.bloodfeud.feud.territory.Territory;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** WORKSITES.md in the engine: wood, choosing, yields and stock, robbery and wrecks, ground changing hands (AC-41 to AC-43). */
class WorksitesTest {
    static final String OW = "minecraft:overworld";
    static final UUID PLAYER = new UUID(42, 42);
    static final Feud.Places PLACES = (r, d, x, z) -> "Place" + (x & 3);
    /** Fertile ground east of x = 0 (farms 1.5, pens 1.0), forest west (lumber 1.5), nothing for fisheries. */
    static final Territory.Ground LAND = (d, x, z) -> {
        double[] gives = {1, 1, 1, 1, 0.25, x < 0 ? 1.5 : 0.4};
        double[] suits = x > 0 ? new double[]{1.5, 1.0, 0, 0} : x < 0 ? new double[]{0.2, 0.2, 0, 1.5} : new double[]{0, 0, 0, 0};
        return new Territory.CellInfo(1, gives, suits);
    };

    static Feud feud(long seed) {
        Feud f = new Feud(new Random(seed));
        f.strategist = new UtilityStrategist();
        f.ground = LAND;
        return f;
    }

    /** A settled pack at the origin holding the chunks within three of home. */
    static Pack pack(Feud f) {
        Brute boss = f.rise(Family.ROTTEN.defaultType, Family.ROTTEN, OW, 8, 8, null, null, null, null, 0);
        Pack p = f.form(boss, PLACES, 0, 6);
        f.rise(Family.ROTTEN.defaultType, Family.ROTTEN, OW, 8, 8, null, null, null, p.id, 0);
        p.grunts = 6;
        p.homeX = 8;
        p.homeZ = 8;
        p.settling = false;
        f.updateSettlement(p);
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) p.cells.add(Territory.key(x, z));
        return p;
    }

    static void night(Feud f, int n) {
        f.night(n * Feud.DAY, List.of(new Feud.PlayerSpot(PLAYER, OW, 8, 8)), PLACES);
        f.drainNews();
    }

    @Test
    void aHungryPackOnFertileGroundBuildsAFarmNearHome() {
        Feud f = feud(1);
        Pack p = pack(f);
        assertTrue(p.tier != null && p.tier.level >= 1, "settled");
        p.stores[Resource.FOOD.ordinal()] = 0;
        p.stores[Resource.WOOD.ordinal()] = 10;
        p.stores[Resource.STONE.ordinal()] = 5;
        night(f, 1);
        List<Worksite> land = p.worksites.stream().filter(x -> !x.kind.hall()).toList();
        assertEquals(1, land.size(), "one worksite under way");
        Worksite w = land.get(0);
        assertEquals(Worksite.Kind.FARM, w.kind);
        assertEquals(Territory.key(2, 0), w.cell, "the nearest fertile chunk clear of the settlement");
        assertTrue(w.built < 1, "under way, not built");
    }

    @Test
    void aPackShortOfWoodNearAForestBuildsALumberCamp() {
        Feud f = feud(2);
        Pack p = pack(f);
        p.stores[Resource.FOOD.ordinal()] = 20;
        p.stores[Resource.WOOD.ordinal()] = 0;
        p.stores[Resource.STONE.ordinal()] = 5;
        night(f, 1);
        List<Worksite> land = p.worksites.stream().filter(x -> !x.kind.hall()).toList();
        assertEquals(1, land.size());
        assertEquals(Worksite.Kind.LUMBER, land.get(0).kind);
        assertTrue(Territory.cx(land.get(0).cell) < 0, "in the forest");
    }

    @Test
    void neverWhereTheGameFoundNoRoomAndOneAtATime() {
        Feud f = feud(3);
        Pack p = pack(f);
        p.stores[Resource.FOOD.ordinal()] = 0;
        p.stores[Resource.WOOD.ordinal()] = 10;
        p.stores[Resource.STONE.ordinal()] = 5;
        p.worksites.removeIf(x -> x.kind.hall()); // the land's worksites only, here
        night(f, 1);
        p.worksites.removeIf(x -> x.kind.hall());
        Worksite first = p.worksites.get(0);
        double woodBefore = p.stores[Resource.WOOD.ordinal()];
        f.noRoom(p, first);
        assertTrue(p.worksites.isEmpty(), "dropped");
        assertTrue(p.stores[Resource.WOOD.ordinal()] > woodBefore, "paid back");
        p.stores[Resource.FOOD.ordinal()] = 0;
        night(f, 2);
        p.worksites.removeIf(x -> x.kind.hall());
        assertEquals(1, p.worksites.size());
        assertNotEquals(first.cell, p.worksites.get(0).cell, "not the chunk with no room");
        assertTrue(p.worksites.get(0).id > first.id, "ids are never reused");
        night(f, 3); // still under way after one more night? then nothing new starts beside it
        long underWay = p.worksites.stream().filter(w -> !w.kind.hall() && !w.whole()).count();
        assertTrue(underWay <= 1, "one at a time");
    }

    @Test
    void sameSeedSameChoices() {
        List<String> a = new ArrayList<>(), b = new ArrayList<>();
        for (List<String> out : List.of(a, b)) {
            Feud f = feud(9);
            Pack p = pack(f);
            p.stores[Resource.WOOD.ordinal()] = 10;
            p.stores[Resource.STONE.ordinal()] = 10;
            for (int n = 1; n <= 12; n++) {
                night(f, n);
                p.stores[Resource.STONE.ordinal()] = 10;
            }
            for (Worksite w : p.worksites) out.add(w.id + ":" + w.kind + "@" + w.cell + "/" + w.built);
        }
        assertEquals(a, b);
        assertTrue(a.size() >= 1, "something was built: " + a);
    }

    /** AC-43: a whole worksite gives by its chunk and condition; a pen's herd grows; a wreck below half gives nothing. */
    @Test
    void yieldFollowsGroundConditionAndHerd() {
        Feud f = feud(4);
        Pack p = pack(f);
        p.stores[Resource.STONE.ordinal()] = 0; // nothing new gets started
        p.stores[Resource.WOOD.ordinal()] = 0;
        f.tuning.woodIncome = 0; // and no wood comes in by itself
        Worksite farm = new Worksite(f.nextWorksite++, Worksite.Kind.FARM, Territory.key(1, 0));
        farm.built = 1;
        Worksite pen = new Worksite(f.nextWorksite++, Worksite.Kind.PEN, Territory.key(2, 0));
        pen.built = 1;
        pen.herd = 2;
        p.worksites.add(farm);
        p.worksites.add(pen);
        night(f, 1);
        int food = Resource.FOOD.ordinal();
        assertEquals(f.tuning.farmYield * 1.5, farm.stock[food], 1e-9, "farm: yield times how well its chunk suits it");
        assertEquals(f.tuning.penYield * 1.0 * 2 / Worksite.HERD, pen.stock[food], 1e-9, "pen: by its herd");
        assertEquals(3, pen.herd, "the herd grows");
        double inBefore = p.inflow[food];
        f.wrecked(p, farm, PLAYER, "Steve", 0.4, Feud.DAY + 10);
        assertEquals(0.4, farm.condition, 1e-12);
        assertTrue(p.playerTies.get(PLAYER).grudge > 0, "the pack remembers who did it");
        night(f, 2);
        assertTrue(p.inflow[food] - inBefore >= f.tuning.farmYield * 1.5 - 1e-9, "last night's stock reached the stores");
        assertEquals(0, farm.stock[food], 1e-12, "below half, it gives nothing");
        assertTrue(farm.condition <= 0.4 + 1e-12, "no wood, no repair");
        p.stores[Resource.WOOD.ordinal()] = 10;
        night(f, 3);
        assertEquals(0.4 + f.tuning.repairPerNight, farm.condition, 1e-9, "mended with wood");
    }

    /** AC-41/AC-43: worksite stock, workers' loads, robbery: what the pack holds moves only by what goes out. */
    @Test
    void stockLoadsAndRobberyConserve() {
        Feud f = feud(5);
        Pack p = pack(f);
        Worksite w = new Worksite(f.nextWorksite++, Worksite.Kind.FISHERY, Territory.key(1, 1));
        w.built = 1;
        p.worksites.add(w);
        Random rng = new Random(5);
        Resource[] rs = {Resource.FOOD, Resource.WATER, Resource.WOOD};
        int robberies = 0;
        for (int i = 0; i < 2000; i++) {
            if (i % 50 == 0) for (Resource r : rs) w.stock[r.ordinal()] += rng.nextDouble() * 2;
            UUID worker = new UUID(1, rng.nextInt(3));
            double[] before = held(p), outBefore = p.outflow.clone();
            switch (rng.nextInt(5)) {
                case 0 -> f.take(p, w, worker, rs[rng.nextInt(rs.length)], rng.nextDouble() * 0.3);
                case 1 -> f.delivered(p, worker);
                case 2 -> {
                    double[] lost = f.loadLost(p, worker);
                    double[] after = held(p);
                    for (int r = 0; r < Resource.COUNT; r++) assertEquals(before[r] - lost[r], after[r], 1e-9);
                    continue;
                }
                case 3 -> f.loadBack(p, worker);
                default -> {
                    Resource r = rs[rng.nextInt(rs.length)];
                    double took = f.robbed(p, w, PLAYER, "Steve", r, rng.nextDouble(), 0);
                    if (took > 0) robberies++;
                    double[] after = held(p);
                    assertEquals(before[r.ordinal()] - took, after[r.ordinal()], 1e-9, "robbed");
                    continue;
                }
            }
            double[] after = held(p);
            for (int r = 0; r < Resource.COUNT; r++) {
                double overflow = p.outflow[r] - outBefore[r];
                assertEquals(before[r] - overflow, after[r], 1e-9, "move " + i + " " + Resource.values()[r]);
            }
        }
        assertTrue(robberies > 50, "robberies: " + robberies);
    }

    private static double[] held(Pack p) {
        double[] out = new double[Resource.COUNT];
        for (Resource r : Resource.values()) out[r.ordinal()] = Feud.held(p, r);
        return out;
    }

    @Test
    void aWorksiteGoesWithItsChunk() {
        Feud f = feud(6);
        Pack a = pack(f);
        Brute boss = f.rise(Family.BONES.defaultType, Family.BONES, OW, 200, 8, null, null, null, null, 0);
        Pack b = f.form(boss, PLACES, 0, 6);
        Worksite w = new Worksite(f.nextWorksite++, Worksite.Kind.FARM, Territory.key(2, 0));
        w.built = 1;
        w.stock[Resource.FOOD.ordinal()] = 1.5;
        a.worksites.add(w);
        a.cells.remove(Territory.key(2, 0));
        b.cells.add(Territory.key(2, 0));
        f.groundTaken(List.of(new Territory.Change(Territory.key(2, 0), a.id, b.id)));
        assertTrue(a.worksites.isEmpty(), "lost with the chunk");
        assertEquals(List.of(w), b.worksites, "taken, stock and all");
        a.cells.remove(Territory.key(-1, 0));
        Worksite lone = new Worksite(f.nextWorksite++, Worksite.Kind.LUMBER, Territory.key(-1, 0));
        a.worksites.add(lone);
        f.groundTaken(List.of(new Territory.Change(Territory.key(-1, 0), a.id, null)));
        assertTrue(a.worksites.isEmpty(), "ground let go: left to the world");
        assertNotNull(f.worksite(w.id));
    }

    /** INV-3: strategy off, or territory off: no worksites, and wood is never asked for. */
    @Test
    void offMeansNone() {
        Feud f = feud(7);
        f.territoryOn = false;
        Pack p = pack(f);
        p.stores[Resource.WOOD.ordinal()] = 10;
        p.stores[Resource.STONE.ordinal()] = 10;
        for (int n = 1; n <= 10; n++) night(f, n);
        assertTrue(p.worksites.isEmpty());
        Feud legacy = new Feud(new Random(7));
        legacy.ground = LAND;
        Pack q = pack(legacy);
        for (int n = 1; n <= 10; n++) night(legacy, n);
        assertTrue(q.worksites.isEmpty());
        assertEquals(0, q.stores[Resource.WOOD.ordinal()], 0.0);
    }
}
