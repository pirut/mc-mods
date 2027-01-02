package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.access.Beside;
import io.github.pirut.clamorworks.core.access.Cables;
import io.github.pirut.clamorworks.core.access.Exchange;
import io.github.pirut.clamorworks.core.access.Pages;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** Other mods' pipes at our machines: whatever they try, take back and do twice, there is always as much as before. */
final class AccessChecks {
    /** A box with some slots, each for one kind, that says what would fit the way machines do. */
    private static class Box implements Exchange.Port<String> {
        final Map<String, Integer> has = new TreeMap<>();
        final int room, most;

        /** @param most how many it takes in one go, as belts do; less than it says for many at once */
        Box(int room, int most) {
            this.room = room;
            this.most = most;
        }

        int all() {
            return has.values().stream().mapToInt(i -> i).sum();
        }

        @Override
        public int put(String kind, int n, boolean simulate) {
            int can = Math.max(0, Math.min(Math.min(n, most), room - all()));
            if (!simulate && can > 0) has.merge(kind, can, Integer::sum);
            return can;
        }

        @Override
        public int take(String kind, int n, boolean simulate) {
            int can = Math.min(Math.min(n, most), has.getOrDefault(kind, 0));
            if (!simulate && can > 0) has.merge(kind, -can, Integer::sum);
            return can;
        }
    }

    /** Says yes to many and then has no place for the few it said it would take: the worst a belt does. */
    private static final class Belt extends Box {
        Belt() {
            super(12, 64);
        }

        @Override
        public int put(String kind, int n, boolean simulate) {
            // One alone only lies in the middle, where there is no place while it is half full
            if (n == 1 && all() % 4 >= 2) return 0;
            return super.put(kind, n > 1 ? Math.min(n, 1 + all() % 3) : n, simulate);
        }
    }

    static void atOnce() {
        Random r = new Random(5);
        for (int round = 0; round < 400; round++) {
            Box box = round % 3 == 0 ? new Belt() : new Box(r.nextInt(40), 1 + r.nextInt(20));
            int inside = 0;
            for (int i = 0; i < 60; i++) {
                int n = r.nextInt(30);
                boolean in = r.nextBoolean();
                int would = in ? Exchange.put(box, "a", n, true) : Exchange.take(box, "a", n, true), before = box.all();
                Check.equal(before, box.all(), "asking changes nothing");
                int did = in ? Exchange.put(box, "a", n, false) : Exchange.take(box, "a", n, false);
                Check.equal(would, did, "it does what it said");
                inside += in ? did : -did;
                Check.equal(inside, box.all(), "and no more");
            }
        }
    }

    /** Random chains of moves between boxes, in transactions inside transactions, half of which are taken back. */
    static void promises() {
        Random r = new Random(11);
        String[] kinds = {"a", "b", "c"};
        long moved = 0, kept = 0;
        for (int round = 0; round < 3000; round++) {
            List<Box> boxes = new ArrayList<>();
            List<Exchange<String>> deals = new ArrayList<>();
            Map<String, Integer> total = new TreeMap<>();
            for (int i = 0; i < 4; i++) {
                Box b = i == 3 ? new Belt() : new Box(5 + r.nextInt(60), 1 + r.nextInt(64));
                for (String k : kinds) b.put(k, r.nextInt(12), false);
                b.has.forEach((k, n) -> total.merge(k, n, Integer::sum));
                boxes.add(b);
                deals.add(new Exchange<>());
            }
            // What the pipe has in hand; each level of the transaction remembers how it was
            Map<String, Integer> hand = new TreeMap<>();
            Deque<Object[]> levels = new ArrayDeque<>();
            for (int step = 0; step < 25; step++) {
                int what = r.nextInt(6);
                if (what == 0) {
                    levels.push(new Object[] {new TreeMap<>(hand), deals.stream().map(Exchange::now).toList()});
                } else if (what == 1 && !levels.isEmpty()) {
                    Object[] was = levels.pop();
                    if (r.nextBoolean()) continue;
                    hand.clear();
                    @SuppressWarnings("unchecked") Map<String, Integer> h = (Map<String, Integer>) was[0];
                    hand.putAll(h);
                    @SuppressWarnings("unchecked") List<Exchange.Deal<String>> d = (List<Exchange.Deal<String>>) was[1];
                    for (int i = 0; i < 4; i++) deals.get(i).back(d.get(i));
                } else {
                    int i = r.nextInt(4), n = 1 + r.nextInt(20);
                    String k = kinds[r.nextInt(3)];
                    if (what % 2 == 0) hand.merge(k, deals.get(i).promiseOut(boxes.get(i), k, n), Integer::sum);
                    else {
                        int have = Math.min(n, hand.getOrDefault(k, 0));
                        hand.merge(k, -deals.get(i).promiseIn(boxes.get(i), k, have), Integer::sum);
                    }
                }
            }
            int before = boxes.stream().mapToInt(Box::all).sum();
            boolean count = r.nextInt(4) > 0;
            if (count) {
                for (Exchange<String> e : deals) Check.equal(0, e.settle((k, n) -> Check.that(false, "nothing is spilled")), "nothing is given twice");
                kept++;
            } else {
                hand.clear();
            }
            Map<String, Integer> now = new TreeMap<>(hand);
            for (Box b : boxes) b.has.forEach((k, n) -> now.merge(k, n, Integer::sum));
            now.values().removeIf(n -> n == 0);
            total.values().removeIf(n -> n == 0);
            Check.equal(total, now, "as much of everything as before");
            moved += Math.abs(before - boxes.stream().mapToInt(Box::all).sum());
            for (Exchange<String> e : deals) if (count) Check.that(e.now().in() == 0 && e.now().out() == 0, "nothing is left open");
        }
        Check.that(moved > 1000 && kept > 1000, "and something did move: " + moved);
    }

    /** Two pipes at one tank in the same transaction: its last drop is promised once. */
    static void twoPipes() {
        Box tank = new Box(100, 1000);
        tank.put("oil", 30, false);
        Exchange<String> e = new Exchange<>();
        Check.equal(30, e.promiseOut(tank, "oil", 50), "all there is");
        Check.equal(0, e.promiseOut(tank, "oil", 50), "but not again");
        Check.equal(0, e.promiseIn(tank, "oil", 10), "nor in and out at once");
        Check.equal(0, e.settle((k, n) -> {}), "and it is there");
        Check.equal(0, tank.all(), "then it is empty");
        Check.equal(60, e.promiseIn(tank, "oil", 60), "in");
        Check.equal(40, e.promiseIn(tank, "oil", 60), "and what still fits");
        Check.equal(0, e.promiseIn(tank, "water", 1), "nothing else");
        e.settle((k, n) -> {});
        Check.equal(100, tank.all(), "full");
    }

    /** Somebody else's cables at a pole: a network with a machine, an engine and a plug. */
    static void cables() {
        Random r = new Random(3);
        Check.equal(20, Cables.theirs(1), "one of ours");
        Check.equal(0, Cables.theirs(0.049), "less than one of theirs is none");
        for (int round = 0; round < 50; round++) {
            Cables.Plug plug = new Cables.Plug();
            double brought = 0, taken = 0, used = 0, made = 0;
            double wants = r.nextInt(300), engine = r.nextInt(300);
            for (int t = 0; t < 2000; t++) {
                if (r.nextInt(3) > 0) brought += Cables.ours(Exchange.put(plug, "", r.nextInt(6000), false));
                int would = Exchange.take(plug, "", 3000, true);
                if (r.nextBoolean()) {
                    int got = Exchange.take(plug, "", 3000, false);
                    Check.equal(would, got, "it gives what it said");
                    taken += Cables.ours(got);
                }
                double demand = wants + plug.demand(), supply = engine + plug.supply();
                PowerNet.Result p = PowerNet.solve(demand, supply, 0, 0);
                used += wants * p.satisfaction();
                made += engine * p.used();
                plug.tick(p.satisfaction(), p.used());
                Check.that(plug.in() >= 0 && plug.in() <= Cables.Plug.ROOM && plug.out() >= 0 && plug.out() <= Cables.Plug.ROOM, "never more than it holds");
            }
            Check.near(brought + made, taken + used + plug.in() + plug.out(), 1e-3, "no power from nowhere, and none gone");
        }
        Cables.Plug idle = new Cables.Plug();
        Check.that(idle.idle() && idle.demand() == 0, "a pole that nobody asks draws nothing");
        Exchange.take(idle, "", 100, true);
        Check.that(!idle.idle() && idle.demand() > 0, "one that is asked does");
        for (int i = 0; i < 100; i++) idle.tick(0, 0);
        Check.that(idle.idle(), "until they stop asking");
    }

    /** Where a battery looks for others: every place that touches it, once, and no other. */
    static void beside() {
        for (int radius = 0; radius <= 2; radius++) {
            for (int height = 1; height <= 4; height++) {
                int r = radius, h = height, wide = 2 * r + 1;
                List<Beside.Place> all = Beside.all(r, h);
                Check.that(all.size() == 4 * wide * h + 2 * wide * wide, "as many as there are");
                Check.that(all.stream().map(p -> List.of(p.x(), p.y(), p.z())).distinct().count() == all.size(), "each once");
                for (Beside.Place p : all) {
                    Check.that(Math.abs(p.toX()) + Math.abs(p.toY()) + Math.abs(p.toZ()) == 1, "one step");
                    Check.that(!inside(p.x(), p.y(), p.z(), r, h) && inside(p.x() + p.toX(), p.y() + p.toY(), p.z() + p.toZ(), r, h), "from outside to inside: " + p);
                }
            }
        }
        Check.that(Beside.all(MachineSpec.FLYWHEEL.radius(), MachineSpec.FLYWHEEL.height()).size() <= 64, "a battery keeps a bit for each");
    }

    private static boolean inside(int x, int y, int z, int r, int h) {
        return Math.abs(x) <= r && Math.abs(z) <= r && y >= 0 && y < h;
    }

    /** What recipe lists of other mods show of ours: everything once, and no more of it than there is room for. */
    static void pages() {
        List<Ways.Way> seen = new ArrayList<>();
        Pages.all().forEach((page, ways) -> {
            Check.that(!Pages.makers(page).isEmpty(), page + " has a machine");
            seen.addAll(ways);
            for (Ways.Way w : ways) {
                Check.that(w.in().size() <= 6 && w.fluidIn().size() <= 2 && w.out().size() + (w.fluidOut() == null ? 0 : 1) <= 4, "room for " + w);
                Check.that(w.recipe() == null || page.equals(Pages.id(w.recipe().category())), w + " is on its machine's page");
            }
        });
        Check.that(seen.size() == Ways.all().size() && seen.containsAll(Ways.all()), "every way is on a page, once");
        for (Recipe r : Recipes.all()) Check.that(seen.stream().filter(w -> w.recipe() == r).count() == 1, r.id() + " is there once");
    }

    private AccessChecks() {}
}
