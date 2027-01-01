package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Act;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Done;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Drone;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Kind;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Load;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Net;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Site;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Spot;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Task;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Tower;
import io.github.pirut.clamorworks.core.drone.Flight;
import io.github.pirut.clamorworks.core.drone.Role;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/** Drones: nothing lost, nothing promised twice, everything asked for delivered, the same every time, and thousands at once. */
final class DroneChecks {
    private static final int SLOT = 64;

    /** A chest as it really is. The grid only hears of it in {@link World#look}. */
    private static final class Box {
        final Spot<String> spot;
        final int slots;
        final Map<String, Integer> in = new LinkedHashMap<>();

        Box(Spot<String> spot, int slots) {
            this.spot = spot;
            this.slots = slots;
        }

        int count(String k) {
            return in.getOrDefault(k, 0);
        }

        int free() {
            int used = 0;
            for (int n : in.values()) used += (n + SLOT - 1) / SLOT;
            return slots - used;
        }

        int room(String k) {
            int n = count(k);
            return free() * SLOT + (n + SLOT - 1) / SLOT * SLOT - n;
        }

        void add(String k, int n) {
            int now = count(k) + n;
            if (now < 0) throw new AssertionError("took what wasn't there");
            if (now == 0) in.remove(k);
            else in.put(k, now);
        }
    }

    private static final class World implements DroneGrid.Hands<String> {
        final DroneGrid<String> grid = new DroneGrid<>(this);
        final Map<Long, Box> boxes = new LinkedHashMap<>();
        final Map<Tower<String>, int[]> beds = new LinkedHashMap<>();
        final List<Site<String>> built = new ArrayList<>();
        final Map<String, Integer> ground = new TreeMap<>(), placed = new TreeMap<>();
        int bed = 1000, scrapped, legs;
        long log = 7, time, nextBox = 1, nextTower = 1_000_000;
        boolean notHere;
        /** Looks as if it could be built, and then can't; and what can be told from afar. */
        final Set<Site<String>> never = new HashSet<>(), notNow = new HashSet<>();

        Box box(Role role, double x, double z, int slots) {
            Spot<String> s = grid.addSpot(nextBox, role, x, 64.5, z);
            Box b = new Box(s, slots);
            boxes.put(nextBox++, b);
            return b;
        }

        Tower<String> tower(double x, double z, int range, int carriers, int builders) {
            Tower<String> t = grid.addTower(nextTower++, x, 67, z, range);
            beds.put(t, new int[] {carriers, builders});
            grid.resting(t, Kind.CARRIER, carriers);
            grid.resting(t, Kind.BUILDER, builders);
            grid.power(t, 1);
            return t;
        }

        void look(Box b) {
            grid.seen(b.spot, b.in, b.free());
        }

        void look() {
            for (Box b : boxes.values()) look(b);
        }

        void run(int ticks) {
            for (int i = 0; i < ticks; i++) {
                time++;
                int k = 0;
                for (Box b : boxes.values()) if ((k++ + time) % 20 == 0) look(b);
                grid.tick(time);
            }
        }

        @Override
        public int take(Spot<String> from, String item, int n) {
            if (notHere) return -1;
            Box b = boxes.get(from.id);
            int got = Math.min(n, b.count(item));
            if (got > 0) b.add(item, -got);
            return got;
        }

        @Override
        public int put(Spot<String> to, String item, int n) {
            if (notHere) return -1;
            Box b = boxes.get(to.id);
            int in = Math.min(n, b.room(item));
            if (in > 0) b.add(item, in);
            return in;
        }

        @Override
        public int room(Spot<String> spot, String item) {
            return boxes.get(spot.id).room(item);
        }

        @Override
        public int stack(String item) {
            return item.startsWith("tool") ? 1 : SLOT;
        }

        @Override
        public boolean launch(Tower<String> t, Kind kind) {
            int[] b = beds.get(t);
            if (b[kind.ordinal()] <= 0) return false;
            b[kind.ordinal()]--;
            return true;
        }

        @Override
        public boolean dock(Tower<String> t, Kind kind) {
            int[] b = beds.get(t);
            if (b[0] + b[1] >= bed) return false;
            grid.resting(t, kind, ++b[kind.ordinal()]);
            return true;
        }

        @Override
        public void spill(double x, double y, double z, String item, int n) {
            ground.merge(item, n, Integer::sum);
        }

        @Override
        public void scrap(double x, double y, double z, Kind kind) {
            scrapped++;
        }

        @Override
        public boolean ready(Site<String> site) {
            return !notNow.contains(site);
        }

        @Override
        public Done work(Site<String> site, int room, DroneGrid.Out<String> out) {
            if (never.contains(site)) return Done.LATER;
            if (site.task == Task.REMOVE) {
                // A chest with things in it, and then the chest
                int[] left = (int[]) site.tag;
                int n = Math.min(room, left[0]);
                if (n > 0) {
                    out.add("rubble", n);
                    placed.merge("rubble", -n, Integer::sum);
                    left[0] -= n;
                }
                if (left[0] > 0) return Done.MORE;
                built.add(site);
                return Done.DONE;
            }
            if (site.item != null) placed.merge(site.item, site.count, Integer::sum);
            built.add(site);
            return Done.DONE;
        }

        @Override
        public void leg(Drone<String> d) {
            legs++;
            log = log * 31 + d.id;
            log = log * 31 + d.start;
            log = log * 31 + Double.hashCode(d.x1 * 7 + d.z1);
            log = log * 31 + d.act().ordinal();
        }

        @Override
        public void landed(Drone<String> d) {
            log = log * 31 - d.id;
        }

        /** Every piece there is, wherever it is. */
        Map<String, Integer> all() {
            Map<String, Integer> out = new TreeMap<>(ground);
            placed.forEach((k, n) -> out.merge(k, n, Integer::sum));
            for (Box b : boxes.values()) b.in.forEach((k, n) -> out.merge(k, n, Integer::sum));
            for (Drone<String> d : grid.drones()) for (Load<String> l : d.cargo()) out.merge(l.item, l.n, Integer::sum);
            out.values().removeIf(n -> n == 0);
            return out;
        }

        int allDrones() {
            int n = scrapped + grid.drones().size();
            for (int[] b : beds.values()) n += b[0] + b[1];
            return n;
        }

        /** What drones have booked adds up to what the chests have booked. */
        void books(String when) {
            Map<Long, Map<String, Integer>> out = new HashMap<>(), in = new HashMap<>();
            for (Drone<String> d : grid.drones()) {
                if (d.promised() == 0) continue;
                if (d.from() != null && !gone(d.from())) out.computeIfAbsent(d.from().id, k -> new HashMap<>()).merge(d.item(), d.promised(), Integer::sum);
                if (d.to() != null && !gone(d.to())) in.computeIfAbsent(d.to().id, k -> new HashMap<>()).merge(d.item(), d.promised(), Integer::sum);
            }
            for (Box b : boxes.values()) {
                Map<String, Integer> o = out.getOrDefault(b.spot.id, Map.of()), i = in.getOrDefault(b.spot.id, Map.of());
                for (String k : ITEMS) {
                    Check.equal(o.getOrDefault(k, 0), b.spot.leaving(k), when + ": leaving " + k);
                    Check.equal(i.getOrDefault(k, 0), b.spot.coming(k), when + ": coming " + k);
                }
            }
        }

        private boolean gone(Spot<String> s) {
            Box b = boxes.get(s.id);
            return b == null || b.spot != s;
        }
    }

    private static final String[] ITEMS = {"iron", "stone", "cog", "belt", "tool_pick", "rubble"};

    private static Map<String, Integer> map(Object... kv) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], (Integer) kv[i + 1]);
        return m;
    }

    // ------------------------------------------------------------------ small cases

    static void simple() {
        World w = new World();
        w.tower(0.5, 0.5, 20, 3, 0);
        Box supply = w.box(Role.SUPPLY, 10.5, 0.5, 27), request = w.box(Role.REQUEST, -10.5, 3.5, 27);
        supply.add("iron", 100);
        w.grid.wants(request.spot, map("iron", 50));
        w.look();
        w.run(1);
        Check.equal(3, w.grid.drones().size(), "everybody out at once");
        Check.equal(24, supply.spot.leaving("iron"), "three loads of eight");
        w.run(900);
        Check.equal(50, request.count("iron"), "what was asked for, and no more");
        Check.equal(50, supply.count("iron"), "the rest stays");
        Check.equal(0, w.grid.drones().size(), "all home again");
        Check.equal(3, w.beds.values().iterator().next()[0], "all three");

        // Out of stock, then a little comes in
        w.grid.wants(request.spot, map("iron", 50, "cog", 5));
        w.run(300);
        Check.equal(5, w.grid.nets().get(0).shortages(9).get("cog"), "told what is missing");
        supply.add("cog", 2);
        w.run(300);
        Check.equal(2, request.count("cog"), "even a few are brought");
        Check.equal(3, w.grid.nets().get(0).shortages(9).get("cog"), "and still told");

        // A store first, a buffer never, for a request chest
        Box store = w.box(Role.STORE, -18.5, -18.5, 27), buffer = w.box(Role.BUFFER, -9.5, 3.5, 27);
        store.add("stone", 4);
        buffer.add("stone", 40);
        supply.add("stone", 30);
        w.grid.wants(request.spot, map("stone", 20));
        w.look();
        w.run(600);
        Check.equal(20, request.count("stone"), "stone");
        Check.equal(0, store.count("stone"), "the store was used up first");
        Check.equal(40, buffer.count("stone"), "a buffer is not for requests");
        Box me = w.box(Role.PLAYER, 5, 5, 36);
        w.grid.wants(me.spot, map("stone", 60));
        w.look();
        w.run(600);
        Check.equal(54, me.count("stone"), "but it is for players");
        Check.equal(0, buffer.count("stone"), "all of it");
    }

    /** Two towers apart are two nets; one between them joins them; and taken away again they part. */
    static void nets() {
        World w = new World();
        w.tower(0.5, 0.5, 16, 2, 0);
        w.tower(64.5, 0.5, 16, 2, 0);
        Box supply = w.box(Role.SUPPLY, 70.5, 0.5, 27), request = w.box(Role.REQUEST, -8.5, 0.5, 27), far = w.box(Role.REQUEST, 400.5, 0.5, 27);
        supply.add("iron", 64);
        w.grid.wants(request.spot, map("iron", 10));
        w.grid.wants(far.spot, map("iron", 10));
        w.look();
        w.run(400);
        Check.equal(2, w.grid.nets().size(), "two nets");
        Check.equal(0, request.count("iron"), "no way across");
        Check.that(far.spot.net() == null, "out of reach of all");
        Tower<String> mid = w.tower(32.5, 0.5, 16, 0, 0);
        w.run(1000);
        Check.equal(1, w.grid.nets().size(), "one net");
        Check.equal(10, request.count("iron"), "delivered across three towers");
        w.grid.wants(request.spot, map("iron", 40));
        w.look();
        w.run(30);
        int before = w.allDrones();
        w.grid.removeTower(mid.id);
        w.beds.remove(mid);
        w.run(1200);
        Check.equal(2, w.grid.nets().size(), "two again");
        Check.equal(before, w.allDrones(), "no drone lost");
        Check.equal(64, w.all().get("iron"), "no iron lost");
        Check.equal(0, w.grid.drones().size(), "everybody found a tower");
        w.books("after parting");
    }

    /** More drones than pads: they wait their turn. Without power nobody gets away again, but nobody is lost either. */
    static void charging() {
        World w = new World();
        Tower<String> t = w.tower(0.5, 0.5, 40, 30, 0);
        Box supply = w.box(Role.SUPPLY, 30.5, 0.5, 54), request = w.box(Role.REQUEST, -30.5, 0.5, 54);
        supply.add("iron", 3000);
        w.grid.wants(request.spot, map("iron", 3000));
        w.look();
        int most = 0, queued = 0;
        for (int i = 0; i < 9000; i++) {
            w.run(1);
            most = Math.max(most, t.charging());
            queued = Math.max(queued, t.queued());
        }
        Check.equal(DroneGrid.PADS, most, "all pads in use");
        Check.that(queued > 3, "and a queue: " + queued);
        Check.equal(3000, request.count("iron"), "all brought");
        Check.equal(30, w.beds.get(t)[0], "all rested");
        w.grid.power(t, 0);
        w.grid.wants(request.spot, map("iron", 3000, "stone", 300));
        supply.add("stone", 300);
        w.run(6000);
        Check.equal(300, request.count("stone"), "those at rest were charged and still go");
        Check.that(t.charging() == DroneGrid.PADS && w.beds.get(t)[0] < 30, "but come back to dead pads");
        w.grid.power(t, 0.5);
        w.run(9000);
        Check.equal(30, w.beds.get(t)[0], "half the power does it too");
    }

    /** Chests to be emptied, filters, full chests, and things nobody has room for. */
    static void leftovers() {
        World w = new World();
        w.tower(0.5, 0.5, 30, 4, 0);
        Box trash = w.box(Role.SUPPLY, 5.5, 5.5, 9), cogs = w.box(Role.STORE, 25.5, 0.5, 3), any = w.box(Role.STORE, 2.5, 0.5, 2);
        w.grid.only(cogs.spot, List.of("cog"));
        w.grid.clear(trash.spot, true);
        trash.add("cog", 30);
        trash.add("iron", 20);
        w.look();
        w.run(900);
        Check.equal(30, cogs.count("cog"), "cogs go where cogs belong, even if it is further");
        Check.equal(20, any.count("iron"), "the rest anywhere");
        Check.that(trash.in.isEmpty(), "trash is empty");
        trash.add("stone", 300);
        w.run(3000);
        Check.equal(64, any.count("stone"), "as much as fits");
        Check.equal(236, trash.count("stone"), "the rest stays where it is");
        Check.that(w.ground.isEmpty(), "nothing on the ground");

        // The one it was for is gone: back to where it came from, as there is no room in the stores
        Box supply = w.box(Role.SUPPLY, -20.5, 0.5, 9), request = w.box(Role.REQUEST, -28.5, 20.5, 9);
        supply.add("belt", 8);
        w.grid.wants(request.spot, map("belt", 8));
        w.look();
        while (w.grid.drones().stream().noneMatch(d -> d.act() == Act.BRING)) w.run(1);
        w.grid.removeSpot(request.spot.id);
        w.boxes.remove(request.spot.id);
        w.run(600);
        Check.equal(8, supply.count("belt"), "brought back");
        // Not even that: down by the tower
        request = w.box(Role.REQUEST, -28.5, 20.5, 9);
        w.grid.wants(request.spot, map("belt", 8));
        w.look();
        while (w.grid.drones().stream().noneMatch(d -> d.act() == Act.BRING)) w.run(1);
        for (Box b : List.of(request, supply)) {
            w.grid.removeSpot(b.spot.id);
            w.boxes.remove(b.spot.id);
        }
        w.run(600);
        Check.equal(8, w.ground.get("belt"), "on the ground by the tower");
        Check.equal(4, w.allDrones(), "four drones");
    }

    static void builders() {
        World w = new World();
        w.tower(0.5, 0.5, 30, 0, 3);
        Box supply = w.box(Role.SUPPLY, 10.5, 0.5, 27);
        supply.add("belt", 30);
        supply.add("stone", 3);
        List<Site<String>> sites = new ArrayList<>();
        for (int i = 0; i < 40; i++) sites.add(new Site<>(Task.PLACE, -i * 0.5, 64, 7, "belt", 1, i));
        // A double slab takes two at once
        for (int i = 0; i < 2; i++) sites.add(new Site<>(Task.PLACE, i, 64, 9, "stone", 2, i));
        for (Site<String> s : sites) w.grid.addSite(s);
        w.look();
        w.run(1);
        Check.equal(3, w.grid.drones().size(), "three builders off");
        Check.equal(3, (int) sites.stream().filter(s -> s.item.equals("stone") || s.taken()).filter(Site::taken).count() > 2 ? 3 : 0, "with a few blocks each");
        w.run(2500);
        Check.equal(31, w.built.size(), "as far as the stock goes");
        Check.equal(1, supply.count("stone"), "half a double slab is no use");
        Check.equal(10, w.grid.nets().get(0).shortages(5).get("belt"), "told what is missing");
        // Done by hand in the meantime
        w.grid.removeSite(sites.get(39));
        supply.add("belt", 20);
        supply.add("stone", 1);
        w.run(1500);
        Check.equal(41, w.built.size(), "all but the one done by hand");
        Check.equal(11, supply.count("belt"), "what was too much stays");
        Check.equal(0, w.grid.siteCount(), "nothing left");

        // Taking down needs a store
        Site<String> down = new Site<>(Task.REMOVE, 3, 64, 3, null, 0, new int[] {50});
        w.placed.merge("rubble", 50, Integer::sum);
        w.grid.addSite(down);
        w.run(200);
        Check.that(w.grid.nets().get(0).noStore() && !down.gone(), "no store, no taking down");
        Box store = w.box(Role.STORE, 20.5, 0.5, 9);
        w.look();
        w.run(2000);
        Check.equal(50, store.count("rubble"), "contents kept, load by load");
        Check.that(down.gone() && !w.grid.nets().get(0).noStore(), "done");
        Check.equal(3, w.allDrones(), "three builders");

        // A site vanishes while a builder is on its way
        Site<String> late = new Site<>(Task.PLACE, -25, 64, -25, "belt", 1, 0);
        w.grid.addSite(late);
        w.run(5);
        Check.that(late.taken(), "on its way");
        w.grid.removeSite(late);
        w.run(800);
        Check.equal(11, supply.count("belt") + store.count("belt"), "and the belt is put away");
        Check.equal(0, w.grid.drones().size(), "home");
    }

    /** What can't be done keeps nobody busy, and nothing else waiting. */
    static void stuckSites() {
        World w = new World();
        w.tower(0.5, 0.5, 30, 0, 2);
        Box supply = w.box(Role.SUPPLY, 10.5, 0.5, 27);
        supply.add("belt", 64);
        supply.add("cog", 8);
        Site<String> door = new Site<>(Task.PLACE, -6, 64, 4, "belt", 1, "door"), roof = new Site<>(Task.PLACE, -6, 66, 4, "belt", 1, "roof");
        w.never.add(door);
        w.notNow.add(roof);
        w.grid.addSite(door);
        w.grid.addSite(roof);
        for (int i = 0; i < 30; i++) w.grid.addSite(new Site<>(Task.PLACE, i * 0.5 - 8, 64, 7, "belt", 1, i));
        w.look();
        w.run(1500);
        Check.equal(30, w.built.size(), "all that can be built, though the first in line can't");
        Check.equal(2, w.grid.nets().get(0).sites(), "two left");

        // Nothing but those two: five minutes of it
        int before = w.legs, tries = door.fails();
        for (int i = 0, busy = 0; i < 6000; i++) {
            w.run(1);
            if (!w.grid.drones().isEmpty()) busy++;
            if (i == 5999) Check.that(busy < 2500, "at rest most of the time: " + busy);
        }
        Check.that(door.fails() > tries && door.fails() <= 7, "tried again, but not often: " + tries + ", " + door.fails());
        Check.that(w.legs - before < 30, "few flights: " + (w.legs - before));
        Check.equal(0, roof.fails(), "nobody flies to what is known not to work");
        Check.equal(34, supply.count("belt") + carried(w, "belt"), "nothing used up");
        w.run(1200);
        Check.equal(0, w.grid.drones().size(), "home");
        Check.that(w.grid.nets().get(0).stuck() == door, "the lowest is the one to tell about");
        Check.that(door.notBefore() > w.time && door.notBefore() <= w.time + 4800, "and when the next try is");

        // Something else with the same item isn't held up by it
        Site<String> other = new Site<>(Task.PLACE, -3, 64, 4, "belt", 1, "other");
        w.grid.addSite(other);
        w.run(400);
        Check.that(other.gone(), "built at once");
        // The way is free: known from afar at once, otherwise with the next try
        w.notNow.clear();
        w.run(500);
        Check.that(roof.gone(), "the roof");
        w.never.clear();
        w.run(5200);
        Check.that(door.gone(), "and the door");
        Check.equal(0, w.grid.siteCount(), "nothing left");
        Check.that(w.grid.nets().get(0).stuck() == null, "nothing to tell");

        // Taken back while it waits; and nets that change in the meantime
        Site<String> a = new Site<>(Task.PLACE, -6, 64, 4, "cog", 1, "a"), b = new Site<>(Task.PLACE, -7, 64, 4, "cog", 1, "b");
        w.never.add(a);
        w.never.add(b);
        w.grid.addSite(a);
        w.grid.addSite(b);
        w.run(2000);
        w.grid.removeSite(a);
        Check.equal(1, w.grid.nets().get(0).sites(), "one of two");
        Check.that(w.grid.nets().get(0).stuck() != a, "forgotten");
        Tower<String> t = w.tower(40.5, 0.5, 30, 0, 1);
        w.run(20);
        int fails = b.fails();
        Check.that(fails > 1 && w.grid.nets().size() == 1, "another tower");
        w.grid.removeTower(t.id);
        w.beds.remove(t);
        w.never.clear();
        w.run(6000);
        Check.that(b.gone() && b.fails() == fails, "done with the next try");
        Check.equal(7, supply.count("cog"), "one used");
        Check.equal(0, w.grid.nets().get(0).sites(), "the count is right");
        w.books("stuck");
    }

    private static int carried(World w, String item) {
        int n = 0;
        for (Drone<String> d : w.grid.drones()) for (Load<String> l : d.cargo()) if (l.item.equals(item)) n += l.n;
        return n;
    }

    static void walkers() {
        World w = new World();
        w.tower(0.5, 0.5, 60, 2, 0);
        Box supply = w.box(Role.SUPPLY, 20.5, 0.5, 27), me = w.box(Role.PLAYER, -20, 0, 36);
        supply.add("iron", 64);
        w.grid.wants(me.spot, map("iron", 16));
        w.look();
        for (int i = 0; i < 700; i++) {
            w.grid.move(me.spot, -20 + 25 * Math.sin(i * 0.01), 64, 30 * Math.cos(i * 0.01));
            w.run(1);
        }
        Check.equal(16, me.count("iron"), "drones go after a player");
        w.grid.wants(me.spot, map("iron", 40));
        w.look();
        w.run(30);
        w.grid.move(me.spot, 5000, 64, 0);
        w.run(1500);
        Check.that(me.spot.net() == null, "left the net");
        Check.equal(64, w.all().get("iron"), "nothing lost");
        Check.equal(2, w.beds.values().iterator().next()[0], "drones gave up and went home");
        w.books("after leaving");
    }

    /** A level is saved with drones in the air, and loaded: only kind, place, charge and cargo are kept. */
    static void reload() {
        World w = busy(new Random(5), 4, 30, 40);
        w.run(300);
        Map<String, Integer> all = w.all();
        int drones = w.allDrones();
        Check.that(w.grid.drones().size() > 5, "some in the air");
        World n = new World();
        for (Map.Entry<Tower<String>, int[]> e : w.beds.entrySet()) n.tower(e.getKey().x, e.getKey().z, e.getKey().range, e.getValue()[0], e.getValue()[1]);
        for (Box b : w.boxes.values()) {
            Box c = n.box(b.spot.role, b.spot.x, b.spot.z, b.slots);
            c.in.putAll(b.in);
            Map<String, Integer> wants = new LinkedHashMap<>();
            for (String k : ITEMS) if (b.spot.want(k) > 0) wants.put(k, b.spot.want(k));
            n.grid.wants(c.spot, wants);
        }
        n.ground.putAll(w.ground);
        for (Drone<String> d : w.grid.drones()) {
            double[] at = w.grid.where(d);
            n.grid.restore(d.kind, at[0], at[1], at[2], d.charge(), d.cargo());
        }
        n.look();
        Check.equal(all, n.all(), "the same things");
        n.run(4000);
        Check.equal(all, n.all(), "and still");
        Check.equal(drones, n.allDrones(), "the same drones");
        n.books("after loading");
    }

    // ------------------------------------------------------------------ at random

    private static World busy(Random r, int towers, int chests, int drones) {
        World w = new World();
        for (int i = 0; i < towers; i++) w.tower(i % 3 * 50 + 0.5, i / 3 * 50 + 0.5, 25 + r.nextInt(6), drones / towers, 1 + r.nextInt(3));
        for (int i = 0; i < chests; i++) {
            Role role = Role.values()[i % 4];
            Box b = w.box(role, r.nextInt(150) - 20 + 0.5, r.nextInt(100) - 20 + 0.5, 9 + r.nextInt(3) * 9);
            if (role == Role.SUPPLY || role == Role.STORE) for (int k = 0; k < 3; k++) b.add(ITEMS[r.nextInt(5)], 1 + r.nextInt(120));
            if (role.wants()) w.grid.wants(b.spot, map(ITEMS[r.nextInt(5)], 1 + r.nextInt(100), ITEMS[r.nextInt(5)], 1 + r.nextInt(40)));
            if (role == Role.SUPPLY && r.nextInt(3) == 0) w.grid.clear(b.spot, true);
            if (role == Role.STORE && r.nextInt(3) == 0) w.grid.only(b.spot, List.of(ITEMS[r.nextInt(5)]));
        }
        w.look();
        return w;
    }

    /** Hands in the chests, towers coming and going, chunks that aren't there, blocks planned and cancelled, all at once. */
    private static World storm(long seed, int rounds) {
        Random r = new Random(seed);
        World w = busy(r, 2 + r.nextInt(5), 10 + r.nextInt(40), 10 + r.nextInt(60));
        w.bed = 20 + r.nextInt(60);
        Map<String, Integer> all = w.all();
        int drones = w.allDrones();
        List<Site<String>> sites = new ArrayList<>();
        int rubble = 0;
        for (int i = 0; i < rounds; i++) {
            w.notHere = r.nextInt(12) == 0;
            switch (r.nextInt(9)) {
                case 0, 1 -> {
                    // Somebody takes or adds something
                    Box b = any(w, r);
                    String k = ITEMS[r.nextInt(5)];
                    int n = r.nextBoolean() ? -Math.min(b.count(k), r.nextInt(60)) : Math.min(b.room(k), r.nextInt(60));
                    b.add(k, n);
                    all.merge(k, n, Integer::sum);
                }
                case 2 -> {
                    Box b = any(w, r);
                    if (b.spot.role.wants()) w.grid.wants(b.spot, map(ITEMS[r.nextInt(5)], r.nextInt(150), ITEMS[r.nextInt(5)], 1 + r.nextInt(40)));
                }
                case 3 -> {
                    // A chest is broken: what was in it is somebody else's now
                    if (w.boxes.size() < 8) break;
                    Box b = any(w, r);
                    w.grid.removeSpot(b.spot.id);
                    w.boxes.remove(b.spot.id);
                    b.in.forEach((k, n) -> all.merge(k, -n, Integer::sum));
                }
                case 4 -> {
                    Box b = w.box(Role.values()[r.nextInt(5)], r.nextInt(150) - 20, r.nextInt(100) - 20, 9);
                    if (b.spot.role.wants()) w.grid.wants(b.spot, map(ITEMS[r.nextInt(5)], 1 + r.nextInt(64)));
                }
                case 5 -> {
                    if (r.nextInt(4) > 0) break;
                    List<Tower<String>> ts = new ArrayList<>(w.beds.keySet());
                    if (ts.size() > 1 && r.nextBoolean()) {
                        Tower<String> t = ts.get(r.nextInt(ts.size()));
                        int[] b = w.beds.remove(t);
                        w.grid.removeTower(t.id);
                        drones -= b[0] + b[1];
                    } else {
                        w.tower(r.nextInt(150) - 20, r.nextInt(100) - 20, 25, 2, 1);
                        drones += 3;
                    }
                }
                case 6 -> {
                    for (int k = r.nextInt(12); k >= 0; k--) {
                        boolean down = r.nextInt(4) == 0;
                        Site<String> s;
                        if (down) {
                            int n = r.nextInt(30);
                            rubble += n;
                            s = new Site<>(Task.REMOVE, r.nextInt(100), 64, r.nextInt(60), null, 0, new int[] {n});
                            w.placed.merge("rubble", n, Integer::sum);
                            all.merge("rubble", n, Integer::sum);
                        } else {
                            s = new Site<>(Task.PLACE, r.nextInt(100), 64, r.nextInt(60), ITEMS[r.nextInt(5)], 1 + r.nextInt(2), null);
                        }
                        sites.add(s);
                        if (r.nextInt(5) == 0) w.never.add(s);
                        else if (r.nextInt(5) == 0) w.notNow.add(s);
                        w.grid.addSite(s);
                    }
                }
                case 7 -> {
                    if (r.nextBoolean()) w.never.clear();
                    if (r.nextBoolean()) w.notNow.clear();
                    if (!sites.isEmpty()) w.grid.removeSite(sites.remove(r.nextInt(sites.size())));
                }
                default -> {
                    for (Tower<String> t : w.beds.keySet()) {
                        w.grid.power(t, r.nextInt(4) / 3.0);
                        w.grid.awake(t, r.nextInt(6) > 0);
                    }
                    for (Box b : w.boxes.values()) if (b.spot.role == Role.PLAYER) w.grid.move(b.spot, b.spot.x + r.nextInt(20) - 10, 64, b.spot.z + r.nextInt(20) - 10);
                }
            }
            w.run(1 + r.nextInt(40));
            all.values().removeIf(n -> n == 0);
            Check.equal(all, w.all(), "seed " + seed + " round " + i + ": nothing lost, nothing made");
            Check.equal(drones, w.allDrones(), "seed " + seed + " round " + i + ": every drone");
            w.books("seed " + seed + " round " + i);
        }
        Check.that(rubble >= 0, "rubble");
        return w;
    }

    private static Box any(World w, Random r) {
        List<Box> all = new ArrayList<>(w.boxes.values());
        return all.get(r.nextInt(all.size()));
    }

    static void fuzz() {
        int legs = 0;
        for (int seed = 0; seed < 120; seed++) legs += storm(seed, 60).legs;
        Check.that(legs > 40_000, "a good deal going on: " + legs);
    }

    static void sameEveryTime() {
        for (int seed = 200; seed < 215; seed++) Check.equal(storm(seed, 50).log, storm(seed, 50).log, "seed " + seed);
    }

    /** Left alone, every request that the stock can meet is met. */
    static void allMet() {
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed * 31L + 1);
            World w = new World();
            for (int i = 0; i < 4; i++) w.tower(i % 2 * 55 + 0.5, i / 2 * 55 + 0.5, 27, 5, 2);
            Map<String, Integer> stock = new TreeMap<>(), asked = new TreeMap<>();
            for (int i = 0; i < 12; i++) {
                Box b = w.box(i % 3 == 0 ? Role.STORE : Role.SUPPLY, r.nextInt(100) - 20, r.nextInt(100) - 20, 54);
                for (int k = 0; k < 3; k++) {
                    String item = ITEMS[r.nextInt(5)];
                    int n = 1 + r.nextInt(150);
                    b.add(item, n);
                    stock.merge(item, n, Integer::sum);
                }
            }
            List<Box> wanting = new ArrayList<>();
            List<Site<String>> sites = new ArrayList<>();
            while (wanting.size() < 15) {
                Map<String, Integer> wants = new LinkedHashMap<>();
                for (int k = 0; k < 2; k++) {
                    String item = ITEMS[r.nextInt(5)];
                    int room = stock.getOrDefault(item, 0) - asked.getOrDefault(item, 0), n = Math.min(room, 1 + r.nextInt(50));
                    if (n <= 0 || wants.containsKey(item)) continue;
                    wants.put(item, n);
                    asked.merge(item, n, Integer::sum);
                }
                Box b = w.box(wanting.size() % 3 == 0 ? Role.BUFFER : Role.REQUEST, r.nextInt(100) - 20, r.nextInt(100) - 20, 27);
                w.grid.wants(b.spot, wants);
                wanting.add(b);
            }
            for (int i = 0; i < 40; i++) {
                String item = ITEMS[r.nextInt(5)];
                if (stock.getOrDefault(item, 0) <= asked.getOrDefault(item, 0)) continue;
                asked.merge(item, 1, Integer::sum);
                Site<String> s = new Site<>(Task.PLACE, r.nextInt(80), 64, r.nextInt(80), item, 1, null);
                sites.add(s);
                w.grid.addSite(s);
            }
            w.look();
            int ticks = 0;
            while (ticks < 30_000 && (w.grid.siteCount() > 0 || !w.grid.drones().isEmpty() || unmet(wanting) != null)) {
                w.run(50);
                ticks += 50;
            }
            Check.that(unmet(wanting) == null, "seed " + seed + ": " + unmet(wanting));
            Check.equal(0, w.grid.siteCount(), "seed " + seed + ": everything built");
            Check.equal(sites.size(), w.built.size(), "seed " + seed + ": once each");
            for (Box b : wanting) for (String k : ITEMS) if (b.spot.role != Role.BUFFER) Check.equal(b.spot.want(k), b.count(k), "seed " + seed + ": never too much " + k);
        }
    }

    private static String unmet(List<Box> wanting) {
        for (Box b : wanting) for (String k : ITEMS) if (b.count(k) < b.spot.want(k)) return b.spot.role + " has " + b.count(k) + " of " + b.spot.want(k) + " " + k;
        return null;
    }

    static void flights() {
        double[] a = new double[5], b = new double[5];
        Random r = new Random(3);
        for (int i = 0; i < 400; i++) {
            double dx = r.nextDouble() * 120 - 60, dy = r.nextDouble() * 40 - 20, dz = r.nextDouble() * 120 - 60;
            if (i % 10 == 0) dx = dz = 0;
            int ticks = Flight.ticks(dx, dy, dz, 0.42);
            double way = Math.sqrt(dx * dx + dy * dy + dz * dz);
            Check.that(ticks >= way / 0.42 && ticks < way / 0.42 + 20, "time for " + way + ": " + ticks);
            Flight.sample(i, dx, dy, dz, 0, a);
            Check.near(0, Math.abs(a[0]) + Math.abs(a[1]) + Math.abs(a[2]), 1e-9, "starts where it starts");
            for (int t = 1; t <= ticks; t++) {
                Flight.sample(i, dx, dy, dz, t / (double) ticks, b);
                double step = Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
                Check.that(step < 1.6, "no jumps: " + step + " of " + way);
                Check.that(Math.abs(b[4]) < 40 && !Double.isNaN(b[3]), "keeps its head up");
                System.arraycopy(b, 0, a, 0, 5);
            }
            Check.near(0, Math.abs(b[0] - dx) + Math.abs(b[1] - dy) + Math.abs(b[2] - dz), 1e-6, "ends where it ends");
        }
    }

    // ------------------------------------------------------------------ how fast

    /** 2,000 drones and 2,000 tagged chests in one net, with machines eating from the request chests all the time. */
    static void benchmark() {
        World w = new World();
        int side = 7;
        for (int i = 0; i < side * side; i++) w.tower(i % side * 60 + 0.5, i / side * 60 + 0.5, 32, 41, 4);
        Random r = new Random(1);
        String[] kinds = new String[60];
        for (int i = 0; i < kinds.length; i++) kinds[i] = "item" + i;
        List<Box> eaters = new ArrayList<>(), mines = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            boolean eat = i % 2 == 0;
            Box b = w.box(eat ? Role.REQUEST : i % 10 == 1 ? Role.STORE : Role.SUPPLY, r.nextInt(side * 60) - 30, r.nextInt(side * 60) - 30, 27);
            if (eat) {
                w.grid.wants(b.spot, map(kinds[r.nextInt(60)], 64, kinds[r.nextInt(60)], 64, kinds[r.nextInt(60)], 32));
                eaters.add(b);
            } else {
                for (int k = 0; k < 6; k++) b.add(kinds[r.nextInt(60)], 200);
                mines.add(b);
            }
        }
        w.look();
        long grid = 0, worst = 0, flying = 0, queued = 0;
        int ticks = 6000, warm = 2000;
        for (int i = 0; i < ticks; i++) {
            w.time++;
            // Each request chest loses a piece every few ticks, each supply chest is topped up
            for (int k = 0; k < 60; k++) {
                Box b = eaters.get(r.nextInt(eaters.size()));
                if (b.in.isEmpty()) continue;
                String item = b.in.keySet().iterator().next();
                b.add(item, -Math.min(b.count(item), 8));
                Box m = mines.get(r.nextInt(mines.size()));
                String more = m.in.isEmpty() ? kinds[0] : m.in.keySet().iterator().next();
                if (m.room(more) > 8) m.add(more, 8);
            }
            long start = System.nanoTime();
            int k = 0;
            for (Box b : w.boxes.values()) if ((k++ + w.time) % 40 == 0) w.look(b);
            w.grid.tick(w.time);
            long took = System.nanoTime() - start;
            if (i < warm) continue;
            grid += took;
            worst = Math.max(worst, took);
            for (Drone<String> d : w.grid.drones()) {
                if (d.act() == Act.QUEUE || d.act() == Act.CHARGE) queued++;
                else flying++;
            }
        }
        int n = ticks - warm;
        double ms = grid / 1e6 / n;
        System.out.printf("      2,000 drones, 2,000 chests, one net: %.3f ms a tick, worst %.1f ms, %d in the air, %d at a pad or waiting for one, %.0f legs a second%n",
                ms, worst / 1e6, flying / n, queued / n, w.legs * 20.0 / ticks);
        Check.that(ms < 5, "cheap enough: " + ms + " ms");
        Check.that(flying / n > 300, "and busy: " + flying / n);
    }

    private DroneChecks() {}
}
