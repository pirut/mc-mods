package io.github.pirut.clamorworks.core.craft;

import io.github.pirut.clamorworks.core.Ing;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What to make by hand, and in which order, to end up with something out of what there is. Parts that are there are used, parts that aren't are
 * made first, if that can be done.
 *
 * <p>It doesn't try everything there is: where several things would do it takes what there is most of, and gives up after {@link #WORK} tries.
 * So now and then it may miss a way. What it says can be done can be done: no step asks for more than is there by then.
 */
public final class Handiwork {
    /** So many rounds of one recipe; {@code in} is what one of them takes. {@code goal}: it makes what was asked for, not a part of it. */
    public record Step(Deed deed, List<Ing> in, int rounds, boolean goal) {
        public Step {
            in = List.copyOf(in);
        }
    }

    /**
     * @param steps   in order; empty if it can't be done
     * @param takes   what that uses up of what there is
     * @param parts   what is made on the way
     * @param missing what there is too little of, if it can't be done: the things at the bottom, such as ingots
     */
    public record Plan(boolean possible, List<Step> steps, Map<String, Integer> takes, Map<String, Integer> parts, Map<String, Integer> missing) {
        public int ticks() {
            long sum = 0;
            for (Step s : steps) sum += (long) s.rounds * s.deed.ticks();
            return (int) Math.min(Integer.MAX_VALUE, sum);
        }

        /** How many of it come out. */
        public int made() {
            int n = 0;
            for (Step s : steps) if (s.goal) n += s.rounds * s.deed.out().count();
            return n;
        }
    }

    /** Most rounds of one thing that can be asked for at once. */
    public static final int MOST = 999;
    /** Rounds tried before it gives up. */
    private static final int WORK = 3000;

    private static final Plan NOTHING = new Plan(false, List.of(), Map.of(), Map.of(), Map.of());

    /**
     * @param known whether a tech is done (never asked about null)
     * @param stock what there is, by item id; isn't changed
     * @param count how many more of it there should be; those in {@code stock} don't count and aren't touched
     */
    public static Plan plan(Deeds deeds, Predicate<String> known, Map<String, Integer> stock, String item, int count) {
        if (count <= 0) return NOTHING;
        Handiwork h = new Handiwork(deeds, known, stock, item);
        State s = new State(stock);
        if (h.produce(List.of(item), count, s, true)) return h.plan(s);
        Map<String, Integer> missing = new LinkedHashMap<>();
        h.work = 0;
        h.lack(new Deed.Need(List.of(item), count), new State(stock), missing, true);
        return new Plan(false, List.of(), Map.of(), Map.of(), missing);
    }

    /** With everything at hand for nothing: only the thing itself is made. */
    public static Plan free(Deeds deeds, Predicate<String> known, String item, int count) {
        for (Deed d : deeds.making(item)) {
            if (count <= 0 || !knows(known, d)) continue;
            List<Ing> in = new ArrayList<>();
            for (Deed.Need n : d.in()) in.add(new Ing(n.any().get(0), n.count()));
            return new Plan(true, List.of(new Step(d, in, up(count, d.out().count()), true)), Map.of(), Map.of(), Map.of());
        }
        return NOTHING;
    }

    /** The most of it that can be made, in whole rounds of its first recipe; 0 if none. */
    public static int most(Deeds deeds, Predicate<String> known, Map<String, Integer> stock, String item) {
        Deed first = null;
        for (Deed d : deeds.making(item)) if (first == null && knows(known, d)) first = d;
        if (first == null) return 0;
        int each = first.out().count(), can = 0, cannot = MOST + 1;
        for (int n = 1; n < cannot; n = Math.min(MOST, n * 2)) {
            if (!plan(deeds, known, stock, item, n * each).possible) cannot = n;
            else if (can == MOST) break;
            else can = n;
        }
        while (cannot - can > 1) {
            int n = (can + cannot) >>> 1;
            if (plan(deeds, known, stock, item, n * each).possible) can = n;
            else cannot = n;
        }
        return can * each;
    }

    static boolean knows(Predicate<String> known, Deed d) {
        return d.tech() == null || known.test(d.tech());
    }

    // ------------------------------------------------------------------ trying

    /** So many rounds, and what goes into all of them together, for each of the needs. */
    private record Run(Deed deed, int rounds, List<List<Ing>> in, boolean goal) {}

    /** What there is at some point, and what has been done until then. */
    private static final class State {
        Map<String, Integer> have;
        List<Run> runs;

        State(Map<String, Integer> stock) {
            have = new HashMap<>();
            stock.forEach((k, n) -> {
                if (n > 0) have.put(k, n);
            });
            runs = new ArrayList<>();
        }

        State(State o) {
            have = new HashMap<>(o.have);
            runs = new ArrayList<>(o.runs);
        }

        void become(State o) {
            have = o.have;
            runs = o.runs;
        }

        void add(String item, int n) {
            have.merge(item, n, Integer::sum);
        }
    }

    private final Deeds deeds;
    private final Predicate<String> known;
    /** What can be had at all, in whatever amount: looked at once, or it would try hopeless things again and again. */
    private final Set<String> near = new HashSet<>();
    /** What is being made, from the goal down. None of that may go into its own making. */
    private final Set<String> path = new LinkedHashSet<>();
    private int work;

    private Handiwork(Deeds deeds, Predicate<String> known, Map<String, Integer> stock, String item) {
        this.deeds = deeds;
        this.known = known;
        stock.forEach((k, n) -> {
            if (n > 0) near.add(k);
        });
        near.remove(item);
        List<Deed> left = new ArrayList<>();
        for (Deed d : deeds.under(item)) if (knows(known, d)) left.add(d);
        while (left.removeIf(d -> hopeful(d) && (near.add(d.out().item()) || true))) {
        }
    }

    private boolean hopeful(Deed d) {
        for (Deed.Need n : d.in()) {
            boolean any = false;
            for (String a : n.any()) any |= near.contains(a);
            if (!any) return false;
        }
        return true;
    }

    /** Makes at least so many of any of these, and leaves them in {@code s}. If it can't, {@code s} is of no use any more. */
    private boolean produce(List<String> any, int count, State s, boolean goal) {
        List<Deed> ways = new ArrayList<>();
        for (String a : any) if (!path.contains(a)) for (Deed d : deeds.making(a)) if (knows(known, d) && hopeful(d)) ways.add(d);
        int left = count;
        while (left > 0) {
            int made = 0;
            for (Deed d : ways) {
                // With one way it is all or nothing; with more, some may come from each
                for (int k = up(left, d.out().count()); k > 0 && made == 0; k = ways.size() == 1 ? 0 : k / 2) {
                    if (++work > WORK) return false;
                    State t = new State(s);
                    path.add(d.out().item());
                    boolean did = run(d, k, t, goal);
                    path.remove(d.out().item());
                    if (!did) continue;
                    s.become(t);
                    made = k * d.out().count();
                }
                if (made > 0) break;
            }
            if (made == 0) return false;
            left -= made;
        }
        return true;
    }

    private boolean run(Deed d, int rounds, State s, boolean goal) {
        List<List<Ing>> in = new ArrayList<>();
        for (int i = 0; i < d.in().size(); i++) in.add(new ArrayList<>());
        // What only one thing will do for comes first, so that what would do for it isn't spent on something less choosy
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < d.in().size(); i++) order.add(i);
        order.sort((a, b) -> d.in().get(a).any().size() - d.in().get(b).any().size());
        for (int i : order) {
            Deed.Need n = d.in().get(i);
            long all = (long) n.count() * rounds;
            if (all > 1_000_000) return false;
            int left = take(n.any(), (int) all, s, in.get(i));
            if (left == 0) continue;
            if (!produce(n.any(), left, s, false) || take(n.any(), left, s, in.get(i)) > 0) return false;
        }
        s.add(d.out().item(), rounds * d.out().count());
        s.runs.add(new Run(d, rounds, in, goal));
        return true;
    }

    /** Takes what is there, most plentiful first, and returns how many are still wanting. */
    private int take(List<String> any, int count, State s, List<Ing> into) {
        int left = count;
        while (left > 0) {
            String best = null;
            int most = 0;
            for (String a : any) {
                int n = path.contains(a) ? 0 : s.have.getOrDefault(a, 0);
                if (n > most) {
                    best = a;
                    most = n;
                }
            }
            if (best == null) return left;
            int n = Math.min(left, most);
            if (n == most) s.have.remove(best);
            else s.have.put(best, most - n);
            into.add(new Ing(best, n));
            left -= n;
        }
        return 0;
    }

    private static int up(int n, int by) {
        return (int) (((long) n + by - 1) / by);
    }

    // ------------------------------------------------------------------ what is missing

    /** Goes down the first recipe of ours each time and notes what there is too little of at the bottom. */
    private void lack(Deed.Need need, State s, Map<String, Integer> missing, boolean goal) {
        int left = goal ? need.count() : take(need.any(), need.count(), s, new ArrayList<>());
        if (left == 0) return;
        State t = new State(s);
        if (!goal && produce(need.any(), left, t, false) && take(need.any(), left, t, new ArrayList<>()) == 0) {
            s.become(t);
            return;
        }
        Deed way = null;
        String name = null;
        for (String a : need.any()) {
            if (path.contains(a)) continue;
            if (name == null) name = a;
            // The game's own things are easier to get by other means than from their blocks and nuggets. But if one of them is the goal, its recipe counts
            for (Deed d : deeds.making(a)) if (way == null && (goal || d.ours()) && knows(known, d)) way = d;
        }
        if (way == null || ++work > WORK) {
            if (name != null && !goal) missing.merge(name, left, Integer::sum);
            return;
        }
        int rounds = up(left, way.out().count());
        path.add(way.out().item());
        for (Deed.Need n : way.in()) lack(new Deed.Need(n.any(), (int) Math.min(1_000_000, (long) n.count() * rounds)), s, missing, false);
        path.remove(way.out().item());
        int over = rounds * way.out().count() - left;
        if (over > 0) s.add(way.out().item(), over);
    }

    // ------------------------------------------------------------------ putting it down

    private Plan plan(State s) {
        List<Step> steps = new ArrayList<>();
        Map<String, Integer> used = new LinkedHashMap<>(), parts = new LinkedHashMap<>(), takes = new LinkedHashMap<>();
        for (Run r : s.runs) {
            split(r, steps);
            for (List<Ing> need : r.in) for (Ing i : need) used.merge(i.item(), i.count(), Integer::sum);
            if (!r.goal) parts.merge(r.deed.out().item(), r.rounds * r.deed.out().count(), Integer::sum);
        }
        used.forEach((item, n) -> {
            int mine = n - parts.getOrDefault(item, 0);
            if (mine > 0) takes.put(item, mine);
        });
        return new Plan(true, List.copyOf(steps), takes, parts, Map.of());
    }

    /** Deals what goes into all rounds together out to each of them. Rounds that come out alike are one step. */
    private static void split(Run r, List<Step> out) {
        int needs = r.in.size();
        int[] at = new int[needs], taken = new int[needs];
        List<Ing> last = null;
        int same = 0;
        for (int round = 0; round < r.rounds; round++) {
            List<Ing> in = new ArrayList<>();
            for (int i = 0; i < needs; i++) {
                int left = r.deed.in().get(i).count();
                while (left > 0) {
                    Ing from = r.in.get(i).get(at[i]);
                    int n = Math.min(left, from.count() - taken[i]);
                    in.add(new Ing(from.item(), n));
                    left -= n;
                    taken[i] += n;
                    if (taken[i] == from.count()) {
                        at[i]++;
                        taken[i] = 0;
                    }
                }
            }
            if (in.equals(last)) {
                same++;
                continue;
            }
            if (last != null) out.add(new Step(r.deed, last, same, r.goal));
            last = in;
            same = 1;
        }
        out.add(new Step(r.deed, last, same, r.goal));
    }
}
