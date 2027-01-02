package io.github.pirut.clamorworks.core.craft;

import io.github.pirut.clamorworks.core.Ing;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * What one player has asked their hands to make. One thing at a time: what goes into a round is taken when it starts, and what comes out is theirs
 * when it is done. Parts made on the way wait in the order's own tray, so they need no room in the pockets.
 *
 * <p>Nothing is ever lost: everything that was taken is in the pockets, in an order, or in what {@link #cancel} and {@link #clear} give back.
 */
public final class Bench {
    /** Most orders in the queue. */
    public static final int MOST = 10;
    /** Ticks until an order that is short of something looks again. */
    private static final int AGAIN = 20;

    /** The player's pockets. */
    public interface Pockets {
        /** What is in them, by item id. A copy. */
        Map<String, Integer> all();

        /** Takes what was just seen to be there. */
        void take(String item, int n);

        /** Puts something in, and returns how many of it found no room. */
        int put(String item, int n);

        /** Everything is free (creative mode): nothing is taken. */
        boolean free();
    }

    public enum State {
        /** At work on it. */
        BUSY,
        /** Others are first. */
        WAITING,
        /** Something is missing. */
        SHORT,
        /** What is made has no room. */
        FULL
    }

    /** One line of the queue. */
    public static final class Order {
        private final String item;
        /** How many are still to be made; less than 0 if it came to more, because another recipe had to do. */
        private int left;
        /** What is still to be done, or null if that has to be thought out again. */
        private Deque<Handiwork.Step> steps;
        private final Map<String, Integer> tray = new LinkedHashMap<>();
        /** Done, and waiting for room in the pockets. */
        private final Map<String, Integer> done = new LinkedHashMap<>();
        /** What went into the round that is being made. */
        private List<Ing> held = List.of();
        private Ing making;
        private boolean goal;
        private int at, ticks;
        private State state = State.WAITING;
        private Map<String, Integer> missing = Map.of();
        private int rest;

        private Order(String item, int left) {
            this.item = item;
            this.left = left;
        }

        public String item() { return item; }
        public int left() { return Math.max(0, left); }
        public State state() { return state; }
        /** What it is short of. */
        public Map<String, Integer> missing() { return missing; }
        /** What is in the making right now, or null. */
        public Ing making() { return making; }
        /** Ticks into that, and out of how many. */
        public int at() { return at; }
        public int ticks() { return ticks; }

        /** Ticks until it is done, if nothing gets in the way. */
        public int rest() {
            long sum = making == null ? 0 : ticks - at;
            if (steps != null) for (Handiwork.Step s : steps) sum += (long) s.rounds() * s.deed().ticks();
            return (int) Math.min(Integer.MAX_VALUE, sum);
        }

        /** Everything of the player's that is in here. */
        private List<Ing> contents() {
            List<Ing> out = new ArrayList<>(held);
            tray.forEach((k, n) -> out.add(new Ing(k, n)));
            done.forEach((k, n) -> out.add(new Ing(k, n)));
            return out;
        }
    }

    /** What a tick brought. {@code spent} went into {@code made}; {@code order} is the one that is finished, or null. */
    public record Result(Ing made, List<Ing> spent, String order) {}

    private static final Result NOTHING = new Result(null, List.of(), null);

    private final List<Order> orders = new ArrayList<>();
    private int version;

    public List<Order> orders() {
        return List.copyOf(orders);
    }

    /** Counts up whenever there is something new to tell. */
    public int version() {
        return version;
    }

    // ------------------------------------------------------------------ orders

    /** What asking for so many more would mean, with the queue as it is. */
    public Handiwork.Plan ask(Pockets pockets, Deeds deeds, Predicate<String> known, String item, int count) {
        return pockets.free() ? Handiwork.free(deeds, known, item, count) : Handiwork.plan(deeds, known, after(pockets, deeds, known), item, count);
    }

    /** As many as can be made. */
    public int most(Pockets pockets, Deeds deeds, Predicate<String> known, String item) {
        return pockets.free() ? 64 : Handiwork.most(deeds, known, after(pockets, deeds, known), item);
    }

    /** Puts it into the queue if it can be done, and returns what that means. */
    public Handiwork.Plan add(Pockets pockets, Deeds deeds, Predicate<String> known, String item, int count) {
        Handiwork.Plan plan = ask(pockets, deeds, known, item, count);
        if (!plan.possible()) return plan;
        Order last = orders.isEmpty() ? null : orders.get(orders.size() - 1);
        // More of the same is the same line
        if (last == null || !last.item.equals(item) || last.left <= 0) {
            if (orders.size() >= MOST) return new Handiwork.Plan(false, List.of(), Map.of(), Map.of(), Map.of());
            last = new Order(item, 0);
            last.steps = new ArrayDeque<>();
            orders.add(last);
        }
        // All of what was promised, not only what was asked for: a round may make more than one, and the next wish comes on top of that
        last.left += plan.made();
        if (last.steps != null) last.steps.addAll(plan.steps());
        version++;
        return plan;
    }

    public boolean full() {
        return orders.size() >= MOST;
    }

    /** Takes one off the queue and returns what of the player's was in it. */
    public List<Ing> cancel(int index) {
        if (index < 0 || index >= orders.size()) return List.of();
        version++;
        return orders.remove(index).contents();
    }

    /** Takes all of them off. */
    public List<Ing> clear() {
        List<Ing> out = new ArrayList<>();
        for (Order o : orders) out.addAll(o.contents());
        if (!orders.isEmpty()) version++;
        orders.clear();
        return out;
    }

    /** What the pockets will hold when the queue is done, as far as one can tell now. */
    public Map<String, Integer> after(Pockets pockets, Deeds deeds, Predicate<String> known) {
        Map<String, Integer> have = pockets.all();
        for (Order o : orders) {
            o.tray.forEach((k, n) -> have.merge(k, n, Integer::sum));
            o.done.forEach((k, n) -> have.merge(k, n, Integer::sum));
            if (o.making != null) have.merge(o.making.item(), o.making.count(), Integer::sum);
            if (o.steps == null) think(o, have, pockets.free(), deeds, known);
            if (o.steps == null || pockets.free()) continue;
            for (Handiwork.Step s : o.steps) {
                for (Ing i : s.in()) have.merge(i.item(), -i.count() * s.rounds(), Integer::sum);
                have.merge(s.deed().out().item(), s.deed().out().count() * s.rounds(), Integer::sum);
            }
        }
        have.values().removeIf(n -> n <= 0);
        return have;
    }

    /** Finds out how to make what is left of it. With nothing found its steps stay null. */
    private static void think(Order o, Map<String, Integer> have, boolean free, Deeds deeds, Predicate<String> known) {
        int left = o.left - (o.making != null && o.goal ? o.making.count() : 0);
        if (left <= 0) {
            o.steps = new ArrayDeque<>();
            return;
        }
        Handiwork.Plan plan = free ? Handiwork.free(deeds, known, o.item, left) : Handiwork.plan(deeds, known, have, o.item, left);
        o.steps = plan.possible() ? new ArrayDeque<>(plan.steps()) : null;
        o.missing = plan.missing();
    }

    // ------------------------------------------------------------------ work

    /** One tick of handiwork. */
    public Result tick(Pockets pockets, Deeds deeds, Predicate<String> known) {
        for (Order o : orders) if (o.making != null) return work(o, pockets);
        for (int i = 0; i < orders.size(); i++) {
            Order o = orders.get(i);
            if (!deliver(o, pockets)) {
                // The next one would only find the pockets just as full
                say(o, State.FULL);
                return NOTHING;
            }
            if (o.left <= 0) {
                o.tray.forEach((k, n) -> o.done.merge(k, n, Integer::sum));
                o.tray.clear();
                if (!deliver(o, pockets)) {
                    say(o, State.FULL);
                    return NOTHING;
                }
                orders.remove(i);
                version++;
                return new Result(null, List.of(), o.item);
            }
            if (begin(o, pockets, deeds, known)) return NOTHING;
        }
        return NOTHING;
    }

    private Result work(Order o, Pockets pockets) {
        say(o, State.BUSY);
        if (++o.at < o.ticks) return NOTHING;
        Result r = new Result(o.making, o.held, null);
        if (o.goal) {
            o.left -= o.making.count();
            o.done.merge(o.making.item(), o.making.count(), Integer::sum);
            deliver(o, pockets);
        } else {
            o.tray.merge(o.making.item(), o.making.count(), Integer::sum);
        }
        o.making = null;
        o.held = List.of();
        o.at = 0;
        version++;
        return r;
    }

    private static boolean deliver(Order o, Pockets pockets) {
        if (o.done.isEmpty()) return true;
        Map<String, Integer> still = new LinkedHashMap<>();
        o.done.forEach((k, n) -> {
            int over = pockets.put(k, n);
            if (over > 0) still.put(k, over);
        });
        o.done.clear();
        o.done.putAll(still);
        return still.isEmpty();
    }

    private void say(Order o, State s) {
        if (o.state == s) return;
        o.state = s;
        version++;
    }

    /** Starts the next round. False if there isn't what it takes. */
    private boolean begin(Order o, Pockets pockets, Deeds deeds, Predicate<String> known) {
        if (o.rest > 0) {
            o.rest--;
            return false;
        }
        boolean free = pockets.free();
        Map<String, Integer> have = pockets.all();
        o.tray.forEach((k, n) -> have.merge(k, n, Integer::sum));
        // Things may have gone another way since this was thought out
        if (o.steps != null && (o.steps.isEmpty() || !free && !there(o.steps.peek(), have))) o.steps = null;
        if (o.steps == null) {
            Map<String, Integer> was = o.missing;
            think(o, have, free, deeds, known);
            if (o.steps == null) {
                if (!was.equals(o.missing)) version++;
                say(o, State.SHORT);
                o.rest = AGAIN;
                return false;
            }
        }
        Handiwork.Step s = o.steps.poll();
        if (s.rounds() > 1) o.steps.addFirst(new Handiwork.Step(s.deed(), s.in(), s.rounds() - 1, s.goal()));
        if (!free) {
            for (Ing i : s.in()) {
                int mine = Math.min(i.count(), o.tray.getOrDefault(i.item(), 0));
                if (mine > 0 && o.tray.merge(i.item(), -mine, Integer::sum) == 0) o.tray.remove(i.item());
                if (i.count() > mine) pockets.take(i.item(), i.count() - mine);
            }
            o.held = s.in();
        }
        o.making = s.deed().out();
        o.goal = s.goal();
        o.ticks = s.deed().ticks();
        o.at = 0;
        o.missing = Map.of();
        o.state = State.BUSY;
        for (Order other : orders) if (other != o && other.state == State.BUSY) other.state = State.WAITING;
        version++;
        return true;
    }

    private static boolean there(Handiwork.Step s, Map<String, Integer> have) {
        Map<String, Integer> want = new HashMap<>();
        for (Ing i : s.in()) want.merge(i.item(), i.count(), Integer::sum);
        for (Map.Entry<String, Integer> e : want.entrySet()) if (have.getOrDefault(e.getKey(), 0) < e.getValue()) return false;
        return true;
    }

    // ------------------------------------------------------------------ saving

    /** An order as it is kept. What is still to be done is thought out again after loading. */
    public record Saved(String item, int left, Map<String, Integer> tray, Map<String, Integer> done, List<Ing> held, Ing making, boolean goal, int at, int ticks) {}

    public List<Saved> save() {
        List<Saved> out = new ArrayList<>();
        for (Order o : orders) out.add(new Saved(o.item, o.left, Map.copyOf(o.tray), Map.copyOf(o.done), o.held, o.making, o.goal, o.at, o.ticks));
        return out;
    }

    /** In place of everything that was here. */
    public void load(Collection<Saved> from) {
        orders.clear();
        for (Saved s : from) {
            Order o = new Order(s.item, s.left);
            put(o.tray, s.tray);
            put(o.done, s.done);
            o.held = s.held.stream().filter(i -> i.count() > 0).toList();
            o.making = s.making;
            o.goal = s.goal;
            o.ticks = Math.max(1, s.ticks);
            o.at = Math.max(0, Math.min(o.ticks - 1, s.at));
            // Something went in, but nobody knows what was to come of it: it is theirs again
            if (o.making == null) {
                for (Ing i : o.held) o.done.merge(i.item(), i.count(), Integer::sum);
                o.held = List.of();
            }
            orders.add(o);
        }
        version++;
    }

    private static void put(Map<String, Integer> into, Map<String, Integer> from) {
        from.forEach((k, n) -> {
            if (n > 0) into.merge(k, n, Integer::sum);
        });
    }
}
