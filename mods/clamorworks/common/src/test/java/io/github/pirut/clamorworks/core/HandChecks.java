package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.craft.Bench;
import io.github.pirut.clamorworks.core.craft.Deed;
import io.github.pirut.clamorworks.core.craft.Deeds;
import io.github.pirut.clamorworks.core.craft.Handiwork;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;

/** Crafting by hand: plans that can be done, and a queue that loses nothing. */
final class HandChecks {
    private static final String NS = "clamorworks:", MC = "minecraft:";
    private static final List<String> WOODS = List.of(MC + "oak", MC + "birch", MC + "spruce");
    private static final Predicate<String> ALL = t -> true, NONE = t -> false;

    /** A handful of the game's own, with what makes them hard: choices, and things that turn back into each other. */
    private static final Deeds DEEDS = new Deeds(games());

    private static List<Deed> games() {
        List<Deed> out = new ArrayList<>();
        List<String> planks = WOODS.stream().map(w -> w + "_planks").toList();
        for (String w : WOODS) out.add(new Deed(w + "_planks", null, List.of(new Deed.Need(List.of(w + "_log", w + "_wood"), 1)), new Ing(w + "_planks", 4), 10));
        out.add(new Deed(MC + "stick", null, List.of(new Deed.Need(planks, 2)), new Ing(MC + "stick", 4), 10));
        out.add(new Deed(MC + "stick_from_bamboo", null, List.of(new Deed.Need(List.of(MC + "bamboo"), 2)), new Ing(MC + "stick", 1), 10));
        out.add(new Deed(MC + "chest", null, List.of(new Deed.Need(planks, 8)), new Ing(MC + "chest", 1), 10));
        for (String m : List.of("iron", "gold", "copper")) {
            out.add(new Deed(MC + m + "_block", null, List.of(new Deed.Need(List.of(MC + m + "_ingot"), 9)), new Ing(MC + m + "_block", 1), 10));
            out.add(new Deed(MC + m + "_ingot_from_block", null, List.of(new Deed.Need(List.of(MC + m + "_block"), 1)), new Ing(MC + m + "_ingot", 9), 10));
            out.add(new Deed(MC + m + "_ingot_from_nuggets", null, List.of(new Deed.Need(List.of(MC + m + "_nugget"), 9)), new Ing(MC + m + "_ingot", 1), 10));
            out.add(new Deed(MC + m + "_nugget", null, List.of(new Deed.Need(List.of(MC + m + "_ingot"), 1)), new Ing(MC + m + "_nugget", 9), 10));
        }
        out.add(new Deed(MC + "coal_from_block", null, List.of(new Deed.Need(List.of(MC + "coal_block"), 1)), new Ing(MC + "coal", 9), 10));
        return out;
    }

    private static Map<String, Integer> stock(String text) {
        Map<String, Integer> out = new HashMap<>();
        for (String one : text.isEmpty() ? new String[0] : text.split(", ")) {
            String[] s = one.split(" ");
            out.put(Recipes.items().contains(NS + s[1]) ? NS + s[1] : MC + s[1], Integer.parseInt(s[0]));
        }
        return out;
    }

    /** Does what the plan says, and looks that nothing is used that isn't there. Returns what is left. */
    private static Map<String, Integer> follow(Handiwork.Plan plan, Map<String, Integer> stock, String item, int count) {
        Map<String, Integer> have = new HashMap<>(stock);
        Check.that(plan.possible() && !plan.steps().isEmpty(), "a plan for " + item);
        for (Handiwork.Step s : plan.steps()) {
            Check.that(s.rounds() > 0, "no empty steps");
            Map<String, Integer> in = new HashMap<>();
            for (Ing i : s.in()) in.merge(i.item(), i.count() * s.rounds(), Integer::sum);
            int want = 0, got = 0;
            for (Deed.Need n : s.deed().in()) want += n.count();
            for (Ing i : s.in()) got += i.count();
            Check.equal(want, got, s.deed().id() + " gets what it takes");
            in.forEach((k, n) -> {
                Check.that(have.getOrDefault(k, 0) >= n, "no more " + k + " than there is, for " + item);
                Check.that(s.deed().in().stream().anyMatch(d -> d.any().contains(k)), k + " goes into " + s.deed().id());
                have.merge(k, -n, Integer::sum);
            });
            have.merge(s.deed().out().item(), s.deed().out().count() * s.rounds(), Integer::sum);
            Check.equal(s.goal(), s.deed().out().item().equals(item), "what is the goal and what is a part");
        }
        int before = stock.getOrDefault(item, 0), after = have.getOrDefault(item, 0);
        Check.that(after - before >= count, "as many " + item + " as asked for");
        Check.equal(after - before, plan.made(), "and it knows how many");
        plan.takes().forEach((k, n) -> Check.that(n > 0 && n <= stock.getOrDefault(k, 0), "takes only what is there: " + n + " " + k));
        return have;
    }

    static void plans() {
        // A motor from ingots: coils, cogs, then the motor
        Map<String, Integer> s = stock("6 iron_ingot, 9 copper_ingot, 3 coal, 3 stone, 1 steel_ingot");
        Handiwork.Plan p = Handiwork.plan(DEEDS, ALL, s, NS + "motor", 1);
        follow(p, s, NS + "motor", 1);
        Check.equal(Map.of(NS + "cog", 4, NS + "wire_coil", 5), p.parts(), "parts of a motor");
        Check.equal(Map.of(MC + "iron_ingot", 3, MC + "coal", 1, MC + "copper_ingot", 3, MC + "stone", 1, NS + "steel_ingot", 1), p.takes(), "what a motor takes");
        Check.equal((int) ((40 + 36 + 130) / MachineSpec.STONE_FABRICATOR.speed()), p.ticks(), "as fast as a stone fabricator");
        Check.equal(0, Handiwork.most(DEEDS, NONE, s, NS + "motor"), "nothing unknown");
        Check.that(!Handiwork.plan(DEEDS, NONE, s, NS + "motor", 1).possible(), "nothing unknown");

        // Parts that are there are used; what is over stays
        s = stock("3 cog, 5 wire_coil, 1 steel_ingot, 2 motor");
        p = Handiwork.plan(DEEDS, ALL, s, NS + "motor", 1);
        Check.equal(1, p.steps().size(), "only the motor itself");
        Check.equal(3, follow(p, s, NS + "motor", 1).get(NS + "motor"), "one more motor");
        Check.equal(1, Handiwork.most(DEEDS, ALL, s, NS + "motor"), "one motor");

        // What is missing is told at the bottom
        p = Handiwork.plan(DEEDS, ALL, stock("2 cog, 5 iron_ingot"), NS + "motor", 2);
        Check.that(!p.possible() && p.steps().isEmpty(), "no motors out of that");
        Check.equal(Map.of(NS + "steel_ingot", 2, MC + "coal", 1, MC + "copper_ingot", 6, MC + "stone", 2), p.missing(), "missing for two motors");
        // With a block instead of ingots it isn't the iron that is missing
        p = Handiwork.plan(DEEDS, ALL, stock("1 iron_block"), NS + "cog", 4);
        Check.equal(Map.of(MC + "coal", 1), p.missing(), "missing for cogs");

        // Several kinds of wood in one chest, and logs for what is missing
        s = stock("5 oak_planks, 2 birch_planks, 1 spruce_log, 30 oak_sapling");
        p = Handiwork.plan(DEEDS, NONE, s, MC + "chest", 1);
        Check.equal(3, follow(p, s, MC + "chest", 1).get(MC + "spruce_planks"), "three planks over");
        // No one kind is enough for all of them
        s = stock("3 oak_log, 2 birch_log, 2 spruce_wood, 4 bamboo");
        follow(Handiwork.plan(DEEDS, NONE, s, MC + "chest", 3), s, MC + "chest", 3);
        Check.equal(3, Handiwork.most(DEEDS, NONE, s, MC + "chest"), "three chests");
        follow(Handiwork.plan(DEEDS, NONE, s, MC + "stick", 57), s, MC + "stick", 57);
        Check.equal(58 / 4 * 4, Handiwork.most(DEEDS, NONE, s, MC + "stick"), "sticks from everything");

        // Things that turn into each other don't go round in circles
        for (String one : List.of("iron_ingot", "iron_nugget", "iron_block")) {
            Map<String, Integer> only = stock("640 " + one);
            Check.that(!Handiwork.plan(DEEDS, ALL, only, MC + one, 1).possible(), "no " + one + " out of itself");
            for (String other : List.of("iron_ingot", "iron_nugget", "iron_block")) {
                if (!other.equals(one)) follow(Handiwork.plan(DEEDS, ALL, only, MC + other, 5), only, MC + other, 5);
            }
        }
        Check.equal(0, Handiwork.plan(DEEDS, ALL, Map.of(), MC + "dirt", 1).missing().size(), "dirt isn't made");
        Check.that(!Handiwork.plan(DEEDS, ALL, s, MC + "chest", 0).possible() && !Handiwork.plan(DEEDS, ALL, s, MC + "chest", -3).possible(), "nothing asked for");

        // In creative mode only the thing itself is made
        p = Handiwork.free(DEEDS, ALL, NS + "motor", 5);
        Check.that(p.possible() && p.steps().size() == 1 && p.made() == 5 && p.takes().isEmpty(), "motors for nothing");

        // Anything out of anything
        Random r = new Random(7);
        List<String> things = things(), goals = things.stream().filter(i -> !DEEDS.making(i).isEmpty()).toList();
        int could = 0, all = 0;
        long slowest = 0;
        for (int i = 0; i < 20_000; i++) {
            s = new HashMap<>();
            String goal = goals.get(r.nextInt(goals.size()));
            List<String> parts = parts(goal);
            for (String k : parts) if (r.nextInt(8) > 0) s.put(k, 1 + r.nextInt(r.nextInt(3) == 0 ? 640 : 30));
            for (int k = r.nextInt(6); k >= 0; k--) s.put(things.get(r.nextInt(things.size())), 1 + r.nextInt(30));
            int n = 1 + r.nextInt(r.nextInt(5) == 0 ? 200 : 6);
            int of = r.nextInt(4);
            Predicate<String> known = of == 0 ? t -> t.hashCode() % 3 != 0 : ALL;
            Map<String, Integer> copy = Map.copyOf(s);
            long t = System.nanoTime();
            p = Handiwork.plan(DEEDS, known, s, goal, n);
            slowest = Math.max(slowest, System.nanoTime() - t);
            Check.equal(copy, s, "the stock isn't touched");
            all++;
            if (p.possible()) {
                could++;
                follow(p, s, goal, n);
                for (Handiwork.Step x : p.steps()) Check.that(x.deed().tech() == null || known.test(x.deed().tech()), "only what is known");
            } else if (DEEDS.making(goal).stream().anyMatch(d -> d.tech() == null || known.test(d.tech()))) {
                Check.that(!p.missing().isEmpty(), "says what is missing for " + goal + " out of " + s);
            }
            if (i % 20 != 0) continue;
            int most = Handiwork.most(DEEDS, known, s, goal), each = DEEDS.making(goal).stream().filter(d -> d.tech() == null || known.test(d.tech())).findFirst().map(d -> d.out().count()).orElse(1);
            Check.that(most >= 0 && most <= Handiwork.MOST * each, "a number that can be");
            if (most > 0) follow(Handiwork.plan(DEEDS, known, s, goal, most), s, goal, most);
            if (most < Handiwork.MOST * each) Check.that(!Handiwork.plan(DEEDS, known, s, goal, most + each).possible(), "no more than most");
        }
        System.out.printf("      %d of %d random wishes could be made, the slowest thought took %.1f ms%n", could, all, slowest / 1e6);
        Check.that(could > all / 5 && could < all * 9 / 10, "some of them can be made, and some can't");
    }

    /** What something is made of, and what that is made of, down to the bottom; without the thing itself. */
    private static List<String> parts(String item) {
        List<String> out = new ArrayList<>(List.of(item));
        for (int i = 0; i < out.size(); i++) {
            for (Deed d : DEEDS.making(out.get(i))) for (Deed.Need n : d.in()) for (String a : n.any()) if (!out.contains(a)) out.add(a);
        }
        return out.subList(1, out.size());
    }

    private static List<String> things() {
        List<String> out = new ArrayList<>();
        for (Recipe r : Recipes.in(Category.CRAFT)) {
            for (Ing i : r.in()) if (!out.contains(i.item())) out.add(i.item());
            for (Ing i : r.out()) if (!out.contains(i.item())) out.add(i.item());
        }
        for (Deed d : games()) {
            for (Deed.Need n : d.in()) for (String a : n.any()) if (!out.contains(a)) out.add(a);
            if (!out.contains(d.out().item())) out.add(d.out().item());
        }
        return out;
    }

    // ------------------------------------------------------------------ the queue

    /** So many slots, 64 to each. */
    private static final class Pockets implements Bench.Pockets {
        final Map<String, Integer> in = new HashMap<>();
        int slots = 36;
        boolean free;

        private int used() {
            int n = 0;
            for (int k : in.values()) n += (k + 63) / 64;
            return n;
        }

        @Override
        public Map<String, Integer> all() {
            return new HashMap<>(in);
        }

        @Override
        public void take(String item, int n) {
            int have = in.getOrDefault(item, 0);
            Check.that(n > 0 && have >= n, "takes only what is there");
            Check.that(!free, "takes nothing in creative mode");
            if (have == n) in.remove(item);
            else in.put(item, have - n);
        }

        @Override
        public int put(String item, int n) {
            Check.that(n > 0, "puts something");
            int have = in.getOrDefault(item, 0), more = (have + 63) / 64 * 64 - have + Math.max(0, slots - used()) * 64, fits = Math.min(n, more);
            if (fits > 0) in.put(item, have + fits);
            return n - fits;
        }

        @Override
        public boolean free() {
            return free;
        }
    }

    static void queue() {
        // A motor, and nothing else, in the time it says
        Pockets me = new Pockets();
        me.in.putAll(stock("6 iron_ingot, 3 copper_ingot, 3 coal, 3 stone, 1 steel_ingot"));
        Bench b = new Bench();
        Handiwork.Plan plan = b.add(me, DEEDS, ALL, NS + "motor", 1);
        Check.that(plan.possible(), "a motor can be made");
        Check.equal(0, me.in.getOrDefault(NS + "motor", 0), "but isn't yet");
        Check.equal(3, me.in.get(MC + "copper_ingot"), "and nothing is taken before it is needed");
        int ticks = 0;
        boolean told = false;
        while (!b.orders().isEmpty()) {
            Bench.Result r = b.tick(me, DEEDS, ALL);
            told |= r.order() != null;
            Check.that(++ticks < 10_000, "done some time");
            if (ticks == 2) Check.that(me.in.values().stream().mapToInt(n -> n).sum() < 16 && b.orders().get(0).making() != null, "a round has begun");
        }
        Check.that(told, "it says when it is done");
        Check.that(ticks >= plan.ticks() && ticks < plan.ticks() + 10, "in " + ticks + " ticks instead of " + plan.ticks());
        Check.equal(stock("3 iron_ingot, 2 coal, 2 stone, 1 cog, 1 motor"), me.in, "a motor, and the cog that was over");

        // The second order reckons with the first
        me.in.clear();
        me.in.putAll(stock("8 iron_ingot, 3 coal"));
        b = new Bench();
        Check.that(b.add(me, DEEDS, ALL, NS + "cog", 4).possible(), "iron for four cogs");
        Check.equal(4, b.most(me, DEEDS, ALL, NS + "cog"), "and for four more");
        Check.that(!b.add(me, DEEDS, ALL, NS + "cog", 8).possible() && b.orders().size() == 1, "but not for eight");
        Check.that(b.add(me, DEEDS, ALL, NS + "cog", 4).possible() && b.orders().size() == 1, "more of the same is the same line");
        for (int i = 0; i < 100; i++) b.tick(me, DEEDS, ALL);
        // Taken back in the middle: everything is there again, as cogs or as iron
        for (Ing i : b.cancel(0)) Check.equal(0, me.put(i.item(), i.count()), "room for it");
        Check.equal(8, me.in.getOrDefault(MC + "iron_ingot", 0) + me.in.getOrDefault(NS + "cog", 0) / 4 * 3, "no iron is lost");

        // No room: it waits, and goes on when there is some
        me.in.clear();
        me.in.putAll(stock("192 iron_ingot, 64 coal"));
        me.slots = 4;
        b = new Bench();
        b.add(me, DEEDS, ALL, NS + "cog", 4);
        for (int i = 0; i < 200; i++) b.tick(me, DEEDS, ALL);
        Check.equal(Bench.State.FULL, b.orders().get(0).state(), "no room for cogs");
        me.slots = 5;
        for (int i = 0; i < 5; i++) b.tick(me, DEEDS, ALL);
        Check.that(b.orders().isEmpty() && me.in.get(NS + "cog") == 4, "now there is");

        // Somebody takes the coal away
        b.add(me, DEEDS, ALL, NS + "cog", 4);
        int coal = me.in.remove(MC + "coal");
        for (int i = 0; i < 30; i++) b.tick(me, DEEDS, ALL);
        Check.equal(Bench.State.SHORT, b.orders().get(0).state(), "no coal");
        Check.equal(Map.of(MC + "coal", 1), b.orders().get(0).missing(), "and it says so");
        me.in.put(MC + "coal", coal);
        for (int i = 0; i < 200; i++) b.tick(me, DEEDS, ALL);
        Check.that(b.orders().isEmpty(), "and goes on by itself");

        clicks();
        names();

        finished = rounds = 0;
        for (int seed = 0; seed < 300; seed++) life(new Random(seed));
        System.out.printf("      300 lives: %d orders done, %d rounds%n", finished, rounds);
        Check.that(finished > 300 && rounds > 3000, "hands that do something");
    }

    /** "Make 1", again and again, while the hands are at it: every click brings what it said it would, also where a round makes more than one. */
    private static void clicks() {
        Random r = new Random(5);
        int several = 0;
        for (boolean free : new boolean[] {false, true}) for (String goal : things()) {
            if (DEEDS.making(goal).isEmpty()) continue;
            Pockets me = new Pockets();
            me.slots = 10_000;
            me.free = free;
            for (String k : parts(goal)) me.in.put(k, 2000);
            Bench b = new Bench();
            int promised = 0, clicked = 0;
            for (int i = 0; i < 6; i++) {
                int n = r.nextInt(3) == 0 ? 3 : 1;
                Handiwork.Plan plan = b.add(me, DEEDS, ALL, goal, n);
                Check.that(plan.possible() && plan.made() >= n, "enough for some " + goal);
                promised += plan.made();
                clicked += n;
                for (int t = r.nextInt(60); t > 0; t--) b.tick(me, DEEDS, ALL);
            }
            if (promised > clicked) several++;
            for (int t = 0; !b.orders().isEmpty(); t++) {
                b.tick(me, DEEDS, ALL);
                Check.that(t < 2_000_000, goal + " is done some time");
            }
            Check.equal(promised, me.in.getOrDefault(goal, 0), "as many " + goal + " as six clicks said");
        }
        Check.that(several > 20, "some make more than one at a time");
    }

    /** Names that somebody made up leave nothing behind: a client may send any number of them. */
    private static void names() {
        Deeds deeds = new Deeds(games());
        Map<String, Integer> s = stock("64 iron_ingot, 64 coal");
        Check.that(Handiwork.plan(deeds, ALL, s, NS + "cog", 1).possible(), "a cog");
        int before = deeds.remembered();
        Pockets me = new Pockets();
        me.in.putAll(s);
        Bench b = new Bench();
        for (int i = 0; i < 1000; i++) {
            Check.that(!b.add(me, deeds, ALL, "made:up_" + i, 1).possible(), "nobody can make that");
            Check.equal(0, b.most(me, deeds, ALL, "made:up_" + i), "none of it");
        }
        Check.equal(before, deeds.remembered(), "nothing is remembered of made-up names");
        for (String k : things()) Handiwork.plan(deeds, ALL, s, k, 1);
        Check.that(deeds.remembered() <= things().size(), "and no more than there are things");
    }

    private static int finished, rounds;

    /** A player who changes their mind, dies, logs off, drops things and runs out of room. What there is in all only changes by what was made. */
    private static void life(Random r) {
        // A few things to make, and pockets full of what they are made of
        List<String> all = things().stream().filter(i -> !DEEDS.making(i).isEmpty()).toList(), goals = new ArrayList<>(), things = new ArrayList<>();
        for (int i = 0; i < 4; i++) goals.add(all.get(r.nextInt(all.size())));
        for (String g : goals) things.addAll(parts(g));
        Pockets me = new Pockets();
        me.slots = 6 + r.nextInt(31);
        Map<String, Integer> sum = new HashMap<>(), floor = new HashMap<>();
        for (int i = 0; i < me.slots - 2; i++) {
            String k = things.get(r.nextInt(things.size()));
            int n = 32 + r.nextInt(33);
            if (me.put(k, n) == 0) sum.merge(k, n, Integer::sum);
            else me.in.computeIfPresent(k, (x, v) -> sum.get(x));
        }
        Bench b = new Bench();
        Predicate<String> known = ALL;
        for (int t = 0; t < 6000; t++) {
            int what = r.nextInt(400);
            if (what < 4) {
                String goal = goals.get(r.nextInt(goals.size()));
                int n = r.nextInt(4) == 0 ? Math.min(300, b.most(me, DEEDS, known, goal)) : 1 + r.nextInt(5);
                boolean was = b.full();
                int orders = b.orders().size(), owed = owed(b);
                boolean can = b.ask(me, DEEDS, known, goal, n).possible();
                Handiwork.Plan plan = b.add(me, DEEDS, known, goal, n);
                boolean did = plan.possible();
                Check.equal(owed + (did ? plan.made() : 0), owed(b), "the queue owes what was promised");
                Check.that(did ? can : !can || was, "what can be asked for can be had");
                Check.that(b.orders().size() <= Math.min(Bench.MOST, orders + 1), "a queue of some length");
            } else if (what == 5 && !b.orders().isEmpty()) {
                give(b.cancel(r.nextInt(b.orders().size())), me, floor);
            } else if (what == 6 && r.nextInt(4) == 0) {
                // Dead: all of it goes the way of the pockets
                give(b.clear(), me, floor);
                Check.that(b.orders().isEmpty(), "an empty queue");
                me.in.forEach((k, n) -> floor.merge(k, n, Integer::sum));
                me.in.clear();
            } else if (what == 7) {
                // Logged off and on again
                List<Bench.Saved> saved = b.save();
                b = new Bench();
                b.load(saved);
            } else if (what == 8 && !me.in.isEmpty()) {
                // Drops something
                String k = new ArrayList<>(me.in.keySet()).get(r.nextInt(me.in.size()));
                floor.merge(k, me.in.remove(k), Integer::sum);
            } else if (what == 9 && !floor.isEmpty()) {
                String k = new ArrayList<>(floor.keySet()).get(r.nextInt(floor.size()));
                int n = floor.remove(k), over = me.put(k, n);
                if (over > 0) floor.put(k, over);
            } else if (what == 10 && r.nextInt(3) == 0) {
                me.free = !me.free;
            }
            Bench.Result res = b.tick(me, DEEDS, known);
            if (res.order() != null) finished++;
            if (res.made() != null) {
                rounds++;
                sum.merge(res.made().item(), res.made().count(), Integer::sum);
                for (Ing i : res.spent()) sum.merge(i.item(), -i.count(), Integer::sum);
            }
            int busy = 0;
            for (Bench.Order o : b.orders()) if (o.state() == Bench.State.BUSY) busy++;
            Check.that(busy <= 1, "one thing at a time");
            if (t % 50 == 0) same(sum, me, floor, b);
        }
        give(b.clear(), me, floor);
        same(sum, me, floor, b);
    }

    private static int owed(Bench b) {
        int n = 0;
        for (Bench.Order o : b.orders()) n += o.left();
        return n;
    }

    private static void give(List<Ing> back, Pockets me, Map<String, Integer> floor) {
        for (Ing i : back) {
            int over = me.put(i.item(), i.count());
            if (over > 0) floor.merge(i.item(), over, Integer::sum);
        }
    }

    private static void same(Map<String, Integer> sum, Pockets me, Map<String, Integer> floor, Bench b) {
        Map<String, Integer> all = new HashMap<>(me.in);
        floor.forEach((k, n) -> all.merge(k, n, Integer::sum));
        for (Bench.Saved s : b.save()) {
            s.tray().forEach((k, n) -> all.merge(k, n, Integer::sum));
            s.done().forEach((k, n) -> all.merge(k, n, Integer::sum));
            for (Ing i : s.held()) all.merge(i.item(), i.count(), Integer::sum);
        }
        Map<String, Integer> want = new HashMap<>(sum);
        want.values().removeIf(n -> n == 0);
        all.values().removeIf(n -> n == 0);
        Check.equal(want, all, "nothing lost and nothing gained");
    }

    private HandChecks() {}
}
