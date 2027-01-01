package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.Shelf;
import io.github.pirut.clamorworks.core.plan.TopView;
import io.github.pirut.clamorworks.core.plan.Turn;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Plans on the map, and the library of a player's own. */
final class MapChecks {
    /** The picture of a plan from above, against looking down every column, with machines that reach over the edge. */
    static void topView() {
        Random r = new Random(11);
        for (int round = 0; round < 400; round++) {
            PlanShape.Maker m = new PlanShape.Maker();
            int sx = 1 + r.nextInt(9), sy = 1 + r.nextInt(5), sz = 1 + r.nextInt(9);
            for (int i = 1 + r.nextInt(40); i > 0; i--) m.put(r.nextInt(sx), r.nextInt(sy), r.nextInt(sz), "s" + r.nextInt(6), null);
            PlanShape s = m.make();
            // s5 can't be seen, s4 is a machine of five by five and three high, s3 one of three by three and two high
            int[] radius = new int[s.palette.size()], tall = new int[radius.length];
            for (int i = 0; i < radius.length; i++) {
                String p = s.palette.get(i);
                radius[i] = p.equals("s5") ? -1 : p.equals("s4") ? 2 : p.equals("s3") ? 1 : 0;
                tall[i] = p.equals("s4") ? 3 : p.equals("s3") ? 2 : 1;
            }
            Turn t = Turn.of(r.nextInt(8));
            TopView v = TopView.of(s, t, i -> radius[i], i -> tall[i]);
            Map<Long, int[]> top = new HashMap<>();
            for (int i = 0; i < s.size(); i++) {
                int q = radius[s.state(i)], y = s.y(i) + tall[s.state(i)] - 1;
                for (int a = -q; a <= q; a++) {
                    for (int b = -q; b <= q; b++) {
                        long k = (long) (t.x(s.x(i), s.z(i), s.sx, s.sz) + a) << 32 | t.z(s.x(i), s.z(i), s.sx, s.sz) + b & 0xFFFFFFFFL;
                        int[] had = top.get(k);
                        if (had == null || had[0] < y) top.put(k, new int[] {y, s.state(i)});
                    }
                }
            }
            int seen = 0;
            for (int z = 0; z < v.depth; z++) {
                for (int x = 0; x < v.width; x++) {
                    int[] want = top.get((long) (x + v.x0) << 32 | z + v.z0 & 0xFFFFFFFFL);
                    Check.equal(want == null ? -1 : want[0], v.height(x, z), "height");
                    Check.equal(want == null ? -1 : want[1], v.state(x, z), "state");
                    if (want != null) seen++;
                }
            }
            Check.equal(top.size(), seen, "nothing is cut off");
            Check.that(v.x0 <= 0 && v.z0 <= 0 && v.x0 + v.width >= t.width(s.sx, s.sz) && v.z0 + v.depth >= t.depth(s.sx, s.sz), "holds the plan's own box");
        }
    }

    static void shelf() {
        Shelf.Book a = new Shelf.Book("a", "Copper Smelter", "", 300, 9, 4, 9, 50), b = new Shelf.Book("b", "belt corner", "", 12, 3, 1, 3, 90), c = new Shelf.Book("c", "Small smelter", "", 300, 5, 4, 5, 10);
        List<Shelf.Book> all = List.of(a, b, c);
        Check.equal(List.of(b, a, c), Shelf.sorted(all, Shelf.Order.NAME, ""), "by name, big and small letters alike");
        Check.equal(List.of(b, a, c), Shelf.sorted(all, Shelf.Order.NEWEST, "  "), "newest");
        Check.equal(List.of(a, c, b), Shelf.sorted(all, Shelf.Order.BIGGEST, ""), "biggest, then by file");
        Check.equal(List.of(c), Shelf.sorted(all, Shelf.Order.NAME, " SMELT  small"), "every word counts, in any order");
        Check.equal(List.of(), Shelf.sorted(all, Shelf.Order.NAME, "train"), "none");
        Shelf.Order o = Shelf.Order.NAME;
        for (int i = 0; i < 3; i++) o = o.next();
        Check.equal(Shelf.Order.NAME, o, "round and round");

        Check.equal("Copper Smelter", Shelf.file("Copper Smelter", s -> false), "a plain name");
        Check.equal("plan", Shelf.file("  ", s -> false), "no name");
        Check.equal("plan", Shelf.file("???", s -> false), "only signs");
        Check.equal("_CON", Shelf.file("CON", s -> false), "a device");
        Check.equal("Schmelzh\u00fctte", Shelf.file("Schmelzh\u00fctte", s -> false), "letters of other languages");
        Set<String> there = new HashSet<>(Set.of("x", "x 2"));
        Check.equal("x 3", Shelf.file("x", there::contains), "taken twice");
        Random r = new Random(3);
        List<String> made = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            StringBuilder n = new StringBuilder();
            for (int k = r.nextInt(70); k > 0; k--) n.append((char) (r.nextInt(8) == 0 ? r.nextInt(0x3000) : "ab/\\:.*?\"<>| -_\n\0~".charAt(r.nextInt(18))));
            String f = Shelf.file(n.toString(), made::contains);
            made.add(f);
            Check.that(!f.isEmpty() && f.length() < 60 && f.equals(f.strip()) && f.chars().noneMatch(ch -> ch < 32 || "/\\:.*?\"<>|".indexOf(ch) >= 0), "fit for a disk: " + f);
        }
        Check.equal(made.size(), new HashSet<>(made).size(), "each its own");
    }

    private MapChecks() {}
}
