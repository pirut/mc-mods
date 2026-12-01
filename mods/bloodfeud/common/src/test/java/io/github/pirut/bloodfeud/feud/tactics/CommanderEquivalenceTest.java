package io.github.pirut.bloodfeud.feud.tactics;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * C0: the symbolic commander (Kawa, the class {@value SymbolicCommander#CLASS} compiled from
 * {@code common/src/main/kawa/bloodfeud/tactics/doctrine.scm}) gives the same plans and orders as the Java reference
 * ({@link DoctrineCommander}) over many generated fields and seeds, and the generated fields really cover the doctrine
 * of TACTICS.md.
 */
class CommanderEquivalenceTest {
    /**
     * Points must be exactly equal: both follow TACTICS.md's arithmetic in the same order, so they agree to the last bit,
     * and a tolerance let changes that only move the last bits (spin as an exact 7/10, the ring angle grouped differently)
     * pass unseen (DECISIONS.md D-37).
     */
    static final double EPS = 0.0;
    static final List<String> GENERAL_RULES =
            List.of("broken", "outmatched", "sheltered-foe", "night-ambush", "far-harass", "press");
    static final List<String> LEADER_WHYS;

    static {
        List<String> l = new ArrayList<>(List.of("wounded", "retreat"));
        for (String plan : List.of("siege", "ambush", "harass", "assault"))
            for (Field.Role r : Field.Role.values()) l.add(plan + "-" + r.name().toLowerCase(Locale.ROOT));
        LEADER_WHYS = List.copyOf(l);
    }

    static Commander java;
    static Commander kawa;

    @BeforeAll
    static void load() {
        java = new DoctrineCommander();
        kawa = SymbolicCommander.load();
    }

    private long ordersCompared, plansCompared;
    private double maxDiff;

    @Test
    void plansAndOrdersAgreeOnRandomFields() {
        Random r = new Random(0xC0FFEEL);
        int fields = 5000;
        for (int k = 0; k < fields; k++) {
            Field f = TacticsFields.random(r.nextLong());
            long seed = r.nextLong();
            compare(f, seed, "field " + k, true);
        }
        System.out.printf(Locale.ROOT, "equivalence (random fields): %d fields, %d plans, %d orders, max |dx|,|dz| %.3g%n",
                fields, plansCompared, ordersCompared, maxDiff);
        assertTrue(ordersCompared > 100_000, "too few orders compared: " + ordersCompared);
    }

    @Test
    void plansAndOrdersAgreeOnBenchmarkSizesWithAMovingEnemy() {
        int[][] sizes = {{10, 100}, {50, 1000}, {100, 2000}};
        for (int[] s : sizes) {
            Field base = TacticsFields.field(s[0] * 31L + s[1], s[0], s[1]);
            for (int round = 0; round < 40; round++) {
                compare(TacticsFields.moved(base, round * 7), round * 0x9E37L - 5, s[0] + "x" + s[1] + " round " + round,
                        round % 10 == 0);
            }
        }
        System.out.printf(Locale.ROOT, "equivalence (benchmark sizes): %d plans, %d orders, max |dx|,|dz| %.3g%n",
                plansCompared, ordersCompared, maxDiff);
    }

    @Test
    void leadersGiveTheSameOrdersOnManyThreads() throws Exception {
        Field f = TacticsFields.field(77, 60, 1500);
        long seed = 1234567L;
        List<Field.BandPlan> plans = kawa.plan(f, seed);
        List<List<Field.Order>> alone = new ArrayList<>();
        for (Field.BandPlan bp : plans) alone.add(kawa.lead(f, bp, seed));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int rep = 0; rep < 5; rep++) {
                List<Field.BandPlan> shuffled = new ArrayList<>(plans);
                Collections.shuffle(shuffled, new Random(rep));
                List<Future<List<Field.Order>>> fs = new ArrayList<>();
                for (Field.BandPlan bp : shuffled) fs.add(pool.submit(() -> kawa.lead(f, bp, seed)));
                for (int i = 0; i < shuffled.size(); i++) {
                    int at = plans.indexOf(shuffled.get(i));
                    assertEquals(alone.get(at), fs.get(i).get(), "band " + shuffled.get(i).band() + " on a pool");
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aPlanForABandNotInTheFieldIsRefusedByBoth() {
        Field f = TacticsFields.field(5, 4, 40);
        int missing = 0; // band ids are 1, 4, 7, 10
        for (Field.Plan p : Field.Plan.values()) {
            Field.BandPlan bp = new Field.BandPlan(missing, p, "nowhere");
            for (Commander c : List.of(java, kawa)) {
                IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> c.lead(f, bp, 1L),
                        c.getClass().getName() + " under " + p);
                assertEquals("no band 0 in the field", e.getMessage(), c.getClass().getName());
            }
        }
    }

    @Test
    void everyRuleOfTheDoctrineFires() throws IOException {
        TreeMap<String, Integer> general = new TreeMap<>(), leader = new TreeMap<>();
        Set<String> assaultMeleeActs = new LinkedHashSet<>();
        Random r = new Random(0xD0C7121EL);
        for (int k = 0; k < 5000; k++) {
            Field f = TacticsFields.random(r.nextLong());
            long seed = r.nextLong();
            for (Field.BandPlan bp : java.plan(f, seed)) {
                general.merge(bp.why(), 1, Integer::sum);
                for (Field.Order o : java.lead(f, bp, seed)) {
                    leader.merge(o.why(), 1, Integer::sum);
                    if (o.why().equals("assault-melee")) assaultMeleeActs.add(o.act().name());
                }
            }
        }
        System.out.println("general rules fired: " + general);
        System.out.println("leader whys fired:   " + leader);
        for (String g : GENERAL_RULES) assertTrue(general.getOrDefault(g, 0) > 0, "general rule never fired: " + g);
        for (String w : LEADER_WHYS) assertTrue(leader.getOrDefault(w, 0) > 0, "leader why never fired: " + w);
        assertEquals(Set.of(), difference(general.keySet(), GENERAL_RULES), "unknown general whys");
        assertEquals(Set.of(), difference(leader.keySet(), LEADER_WHYS), "unknown leader whys");
        assertEquals(Set.of("FLANK", "ADVANCE"), assaultMeleeActs, "both assault-melee branches (odd and even i)");

        // The lists above are TACTICS.md's: check them against the document itself when it can be found.
        Path doc = findDoctrine();
        if (doc == null) {
            System.out.println("TACTICS.md not found from " + System.getProperty("user.dir") + "; names not re-read");
            return;
        }
        String text = Files.readString(doc);
        int leaderAt = text.indexOf("## A leader");
        assertTrue(leaderAt > 0, "no leader section in " + doc);
        List<String> docGeneral = new ArrayList<>();
        Matcher m = Pattern.compile("(?m)^\\d+\\. `([a-z-]+)`").matcher(text.substring(0, leaderAt));
        while (m.find()) docGeneral.add(m.group(1));
        assertEquals(GENERAL_RULES, docGeneral, "general rules in " + doc);
        Set<String> docLeader = new LinkedHashSet<>();
        String leaderText = text.substring(leaderAt);
        Matcher w = Pattern.compile("`wounded`:").matcher(leaderText);
        if (w.find()) docLeader.add("wounded");
        Matcher y = Pattern.compile("[Ww]hy `([a-z<>-]+)`").matcher(leaderText);
        while (y.find()) {
            String name = y.group(1);
            if (name.contains("<role>")) {
                for (Field.Role role : Field.Role.values())
                    docLeader.add(name.replace("<role>", role.name().toLowerCase(Locale.ROOT)));
            } else {
                docLeader.add(name);
            }
        }
        assertEquals(new LinkedHashSet<>(LEADER_WHYS), docLeader, "leader whys in " + doc);
    }

    // ------------------------------------------------------------------------------------------------------------

    private void compare(Field f, long seed, String where, boolean allPlans) {
        List<Field.BandPlan> pj = java.plan(f, seed), pc = kawa.plan(f, seed);
        assertEquals(pj, pc, where + ": plans");
        plansCompared += pj.size();
        for (Field.BandPlan bp : pj) {
            sameOrders(java.lead(f, bp, seed), kawa.lead(f, bp, seed), where + ", band " + bp.band() + " " + bp.plan());
            if (!allPlans) continue;
            // Every leader rule on every band too, not only the plan the general chose.
            for (Field.Plan p : EnumSet.complementOf(EnumSet.of(bp.plan()))) {
                Field.BandPlan forced = new Field.BandPlan(bp.band(), p, "forced");
                sameOrders(java.lead(f, forced, seed), kawa.lead(f, forced, seed),
                        where + ", band " + bp.band() + " forced " + p);
            }
        }
    }

    private void sameOrders(List<Field.Order> j, List<Field.Order> c, String where) {
        assertEquals(j.size(), c.size(), where + ": order count");
        for (int i = 0; i < j.size(); i++) {
            Field.Order a = j.get(i), b = c.get(i);
            String at = where + ", order " + i;
            assertEquals(a.unit(), b.unit(), at + ": unit");
            assertEquals(a.act(), b.act(), at + ": act");
            assertEquals(a.why(), b.why(), at + ": why");
            double dx = Math.abs(a.x() - b.x()), dz = Math.abs(a.z() - b.z());
            if (!(dx <= EPS && dz <= EPS)) fail(at + ": point " + a + " vs " + b);
            maxDiff = Math.max(maxDiff, Math.max(dx, dz));
            ordersCompared++;
        }
    }

    private static Set<String> difference(Set<String> a, List<String> b) {
        Set<String> d = new LinkedHashSet<>(a);
        b.forEach(d::remove);
        return d;
    }

    static Path findDoctrine() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int up = 0; dir != null && up < 8; up++, dir = dir.getParent()) {
            for (Path p : List.of(dir.resolve("TACTICS.md"), dir.resolve("mods/bloodfeud/TACTICS.md"))) {
                if (Files.isRegularFile(p)) return p;
            }
        }
        return null;
    }
}
