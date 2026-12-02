package io.github.pirut.bloodfeud.feud.territory;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TERRITORY.md: AC-34 (organic), AC-35 (power projects), AC-36 (one holder, joined, same history). */
class TerritoryTest {
    static final String OW = "minecraft:overworld";
    static final Territory.Ground EVEN = (d, x, z) -> new Territory.CellInfo(1, null);

    /** A ridge along x = 6..7 that only a gap at z = 0..1 lets through. */
    static final Territory.Ground RIDGE = (d, x, z) ->
            new Territory.CellInfo(x >= 6 && x <= 7 && (z < 0 || z > 1) ? 40 : 1, null);

    /** A wide river along x = 5 that nobody crosses. */
    static final Territory.Ground RIVER = (d, x, z) -> new Territory.CellInfo(x == 5 ? Territory.CellInfo.CLOSED : 1, null);

    static Territory.Claimant pack(int n, int cx, int cz, double power, boolean awake) {
        return new Territory.Claimant(new UUID(0, n), OW, cx, cz, power, null, awake, new HashSet<>());
    }

    static void nights(Territory t, Territory.Ground g, List<Territory.Claimant> all, int n) {
        for (int i = 0; i < n; i++) t.night(g, all);
    }

    @Test
    void evenGroundGrowsRoughlyRound() {
        Territory t = new Territory();
        Territory.Claimant a = pack(1, 0, 0, 8, true);
        nights(t, EVEN, List.of(a), 60);
        assertTrue(a.cells().size() > 100, "it grew to " + a.cells().size());
        double irr = Territory.irregularity(a.cells());
        assertTrue(irr < 1.5, "even ground gave a ragged shape: " + irr);
        for (long k : a.cells()) assertTrue(Math.hypot(Territory.cx(k), Territory.cz(k)) <= 8 + 1.5, "beyond its reach");
    }

    /** AC-34: a ridge holds it back while it has cheaper ground; it goes through the gap, not over the ridge. */
    @Test
    void aRidgeShapesTheGround() {
        Territory even = new Territory(), ridged = new Territory();
        Territory.Claimant a = pack(1, 0, 0, 12, true), b = pack(1, 0, 0, 12, true);
        nights(even, EVEN, List.of(a), 80);
        nights(ridged, RIDGE, List.of(b), 80);
        for (long k : b.cells()) {
            int x = Territory.cx(k), z = Territory.cz(k);
            assertTrue(!(x >= 6 && x <= 7) || (z >= 0 && z <= 1), "it climbed the ridge at " + x + "," + z);
        }
        assertTrue(Territory.irregularity(b.cells()) > Territory.irregularity(a.cells()),
                "the ridge didn't change the shape: " + Territory.irregularity(b.cells()) + " vs " + Territory.irregularity(a.cells()));
        assertTrue(b.cells().stream().anyMatch(k -> Territory.cx(k) > 7), "it never found the gap");
        assertTrue(!a.cells().equals(b.cells()), "same power, different ground, same shape");
    }

    @Test
    void nobodyCrossesAClosedRiver() {
        Territory t = new Territory();
        Territory.Claimant a = pack(1, 0, 0, 12, true);
        nights(t, RIVER, List.of(a), 60);
        for (long k : a.cells()) assertTrue(Territory.cx(k) < 5, "it crossed the river at " + Territory.cx(k));
    }

    /** AC-35: the stronger neighbour ends with more ground; a weakened one loses its edges. */
    @Test
    void powerProjects() {
        Territory t = new Territory();
        Territory.Claimant strong = pack(1, 0, 0, 12, true), weak = pack(2, 14, 0, 7, true);
        List<Territory.Claimant> both = List.of(strong, weak);
        nights(t, EVEN, both, 80);
        assertTrue(strong.cells().size() > weak.cells().size(), strong.cells().size() + " vs " + weak.cells().size());
        int before = strong.cells().size();
        Set<Long> strongHeld = new HashSet<>(strong.cells());
        // the strong pack is broken: its power falls, it can't hold its far ground
        Territory.Claimant broken = new Territory.Claimant(strong.id(), OW, 0, 0, 4, null, true, strong.cells());
        nights(t, EVEN, List.of(broken, weak), 40);
        assertTrue(broken.cells().size() < before, "a broken pack kept all its ground: " + broken.cells().size());
        assertTrue(weak.cells().stream().anyMatch(strongHeld::contains), "the neighbour never moved into the ground it lost");
    }

    /** AC-35: between equals the border settles and stays put. */
    @Test
    void aBorderBetweenEqualsHolds() {
        Territory t = new Territory();
        Territory.Claimant a = pack(1, 0, 0, 10, true), b = pack(2, 12, 0, 10, true);
        List<Territory.Claimant> both = List.of(a, b);
        nights(t, EVEN, both, 80);
        Set<Long> sa = new TreeSet<>(a.cells()), sb = new TreeSet<>(b.cells());
        int moved = 0;
        for (int i = 0; i < 100; i++) moved += t.night(EVEN, both).size();
        assertEquals(0, moved, "the border kept moving");
        assertEquals(sa, new TreeSet<>(a.cells()));
        assertEquals(sb, new TreeSet<>(b.cells()));
    }

    /** AC-36: every night, one holder a cell, every pack joined to home, and the same history the same map. */
    @Test
    void oneHolderJoinedAndRepeatable() {
        List<Map<Long, UUID>> runs = new ArrayList<>();
        for (int run = 0; run < 2; run++) {
            Territory t = new Territory();
            List<Territory.Claimant> all = new ArrayList<>();
            java.util.Random r = new java.util.Random(7);
            for (int i = 0; i < 12; i++) all.add(pack(i + 1, r.nextInt(40) - 20, r.nextInt(40) - 20, 4 + r.nextInt(8), true));
            for (int n = 0; n < 120; n++) {
                // now and then a pack weakens or grows, and sleeps
                List<Territory.Claimant> tonight = new ArrayList<>();
                for (Territory.Claimant c : all) {
                    double p = c.power() + (r.nextInt(3) - 1);
                    tonight.add(new Territory.Claimant(c.id(), OW, c.homeCx(), c.homeCz(), Math.max(1, p), null, r.nextInt(5) > 0, c.cells()));
                }
                all = tonight;
                t.night(RIDGE, all);
                Map<Long, UUID> held = new HashMap<>();
                for (Territory.Claimant c : all) {
                    for (long k : c.cells()) {
                        UUID before = held.put(k, c.id());
                        assertTrue(before == null, "cell held by two packs on night " + n);
                    }
                    assertTrue(c.cells().isEmpty() || joined(c), "a pack's ground cut off from home on night " + n);
                }
            }
            Map<Long, UUID> map = new HashMap<>();
            for (Territory.Claimant c : all) for (long k : c.cells()) map.put(k, c.id());
            runs.add(map);
        }
        assertEquals(runs.get(0), runs.get(1), "the same history gave two maps");
    }

    static boolean joined(Territory.Claimant c) {
        Set<Long> seen = new HashSet<>();
        java.util.ArrayDeque<Long> todo = new java.util.ArrayDeque<>();
        if (!c.cells().contains(c.home())) return false;
        seen.add(c.home());
        todo.add(c.home());
        while (!todo.isEmpty()) {
            long k = todo.poll();
            int x = Territory.cx(k), z = Territory.cz(k);
            for (long n : new long[]{Territory.key(x + 1, z), Territory.key(x - 1, z), Territory.key(x, z + 1), Territory.key(x, z - 1)}) {
                if (c.cells().contains(n) && seen.add(n)) todo.add(n);
            }
        }
        return seen.size() == c.cells().size();
    }

    @Test
    void aRaidTakesBorderGround() {
        Territory t = new Territory();
        Territory.Claimant a = pack(1, 0, 0, 10, true), b = pack(2, 12, 0, 10, true);
        nights(t, EVEN, List.of(a, b), 80);
        int before = b.cells().size();
        List<Territory.Change> taken = t.conquer(a, b, 3);
        assertEquals(3, taken.stream().filter(c -> a.id().equals(c.winner())).count());
        assertTrue(b.cells().size() <= before - 3);
        assertTrue(joined(a) && joined(b));
    }

    /** A pack asleep holds its ground: nobody's growth pushes it out while it is no weaker. */
    @Test
    void asleepHoldsItsGround() {
        Territory t = new Territory();
        Territory.Claimant a = pack(1, 0, 0, 10, true), b = pack(2, 12, 0, 10, true);
        nights(t, EVEN, List.of(a, b), 80);
        Set<Long> held = new TreeSet<>(b.cells());
        Territory.Claimant asleep = new Territory.Claimant(b.id(), OW, 12, 0, 10, null, false, b.cells());
        nights(t, EVEN, List.of(a, asleep), 30);
        assertEquals(held, new TreeSet<>(b.cells()));
    }
}
