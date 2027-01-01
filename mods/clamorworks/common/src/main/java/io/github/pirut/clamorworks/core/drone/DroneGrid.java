package io.github.pirut.clamorworks.core.drone;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * All drones of one level: who flies where with what. Towers whose squares touch form a {@link Net}; the tagged chests and planned
 * blocks inside belong to it. Each tick open needs are matched with stock and free drones, and every item promised to a need is
 * booked on both ends, so nothing is fetched twice or sent twice.
 *
 * <p>Drones aren't simulated between two places: a leg is a start, an end and a time, and the next thing happens when it is over.
 * What really is in chests and on the ground is the business of {@link Hands}; the numbers here are what was last seen there, and every
 * arrival copes with finding something else.
 *
 * <p>The same calls in the same order always give the same flights.
 *
 * @param <K> a kind of item, good as a map key
 */
public final class DroneGrid<K> {
    /** In place of a team: served by whoever is near. */
    public static final int ANY = -1;
    /** Where in the number of a team it says which part of the level is meant: see {@link #side}. */
    private static final int PART = 24;
    /** Places to charge on each tower. */
    public static final int PADS = 4;
    /** Ticks a drone spends over a chest, and over a block it works on. */
    public static final int CHEST_TICKS = 6, WORK_TICKS = 9;
    /** Needs looked at in one tick and net; starts of builders. */
    private static final int LOOKS = 64, BUILD_LOOKS = 24;
    /** A shortage smaller than a full load waits this long for more to go with it, as long as the chest is half full: every flight costs. */
    private static final int PATIENCE = 200;
    private static final int RETRY = 40, RETRIES = 8, CHASES = 40;
    /** As near as a drone has to get to somebody who keeps running. */
    private static final double ARM = 8;
    /** A site where a builder could do nothing is left alone for {@link #RETRY}, then three times as long each time, up to this. */
    private static final int LONGEST = 4800;
    /** Blocks a builder does on one trip, and how far apart they may be. */
    private static final int STOPS = 8;
    private static final double TRIP = 20;
    /** From one of them to the next, as a rule. */
    private static final double HOP = 1.5;
    /** With less than this share of a charge left a drone goes home before doing anything else. */
    private static final double LOW = 0.35;
    /** An empty drone crawls on and owes what that takes: at most this many batteries. */
    private static final double DEBT = 4;

    public enum Kind { CARRIER, BUILDER }

    /** What a drone does when its leg is over. */
    public enum Act { FETCH, BRING, WORK, DUMP, HOME, CHARGE, QUEUE, LOST }

    public enum Task { PLACE, REMOVE, SWAP, REPAIR }

    /** What came of working on a site. MORE: the same site again, with the cargo gone first. LATER: nothing, and each time it takes longer until the next try. */
    public enum Done { DONE, MORE, LATER, GONE }

    /** The real world, as far as drones touch it. */
    public interface Hands<K> {
        /** Takes up to {@code n}; how many it got, or -1 if nobody can get there now (not loaded). */
        int take(Spot<K> from, K item, int n);

        /** Puts up to {@code n} in; how many fitted, or -1 if nobody can get there now. */
        int put(Spot<K> to, K item, int n);

        /** How many more of this would fit, leaving out what is under way. */
        int room(Spot<K> spot, K item);

        /** Most of this in one load, whatever the drones can lift. */
        int stack(K item);

        /** Takes a resting drone out of a tower; false if it has none of the kind after all. */
        boolean launch(Tower<K> tower, Kind kind);

        /** Puts a drone to rest in a tower; false if it is full. */
        boolean dock(Tower<K> tower, Kind kind);

        /** Nowhere left to bring this: it lands on the ground. */
        void spill(double x, double y, double z, K item, int n);

        /** Nowhere left to land: the drone itself ends up on the ground. */
        void scrap(double x, double y, double z, Kind kind);

        /** Whether this can be worked on now. Called often. */
        boolean ready(Site<K> site);

        /**
         * Works on a site. PLACE and SWAP use up {@code site.count} of its item when the answer is DONE. What comes off is handed to
         * {@code out}; with MORE or DONE only.
         */
        Done work(Site<K> site, int room, Out<K> out);

        /** A drone began a leg (or came to rest on a pad). */
        void leg(Drone<K> drone);

        /** A drone is no longer under way. */
        void landed(Drone<K> drone);
    }

    public interface Out<K> {
        void add(K item, int n);
    }

    /** One item that goes from one chest to another all the time: pieces a minute, and the power a tick that takes. */
    public record Habit<K>(Spot<K> from, Spot<K> to, K item, double perMinute, double power) {
        /** Blocks between the two. */
        public double way() {
            double dx = from.x - to.x, dy = from.y - to.y, dz = from.z - to.z;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    /** Somewhere drones take from or bring to. */
    public static final class Spot<K> {
        public final long id;
        public final Role role;
        public double x, y, z;
        /** Anything of the caller's. */
        public Object tag;
        /** SUPPLY: everything in it is to go to a Store. */
        boolean clear;
        /** STORE: only these; null = anything. */
        Set<K> only;
        /** Only towers of this team serve it. */
        int team = ANY;
        /** It walks about. */
        boolean walks;
        /** False while its chunk isn't loaded. */
        boolean awake = true;
        boolean gone;
        int free;
        Net<K> net;
        final Map<K, Integer> wants = new LinkedHashMap<>(), have = new LinkedHashMap<>(), leaving = new LinkedHashMap<>(), coming = new LinkedHashMap<>();
        final Map<K, Need<K>> needs = new LinkedHashMap<>();

        Spot(long id, Role role, double x, double y, double z) {
            this.id = id;
            this.role = role;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /** As last seen. */
        public int have(K item) {
            return have.getOrDefault(item, 0);
        }

        /** Promised to drones that will take it. */
        public int leaving(K item) {
            return leaving.getOrDefault(item, 0);
        }

        /** On drones that will bring it. */
        public int coming(K item) {
            return coming.getOrDefault(item, 0);
        }

        public int want(K item) {
            return wants.getOrDefault(item, 0);
        }

        int spare(K item) {
            return have(item) - leaving(item);
        }

        int missing(K item) {
            return want(item) - have(item) - coming(item);
        }

        public Net<K> net() {
            return net;
        }
    }

    private enum Wait { NONE, QUEUED, HUNGRY }

    /** One item a spot is short of; or, for a spot being cleared, has too much of. */
    private static final class Need<K> {
        final Spot<K> spot;
        final K item;
        Wait wait = Wait.NONE;
        /** Since when something is missing; -1 if nothing is. */
        long since = -1;

        Need(Spot<K> spot, K item) {
            this.spot = spot;
            this.item = item;
        }
    }

    /** One block to place, take away, change or mend. */
    public static final class Site<K> {
        public final Task task;
        public final double x, y, z;
        /** What it takes; null for none. */
        public final K item;
        public final int count;
        /** Anything of the caller's. */
        public final Object tag;
        Net<K> net;
        /** Only towers of this team do it: whoever planned it is in it. */
        int team = ANY;
        /** In somebody's hands. */
        boolean taken;
        boolean gone;
        /** Not to be looked at before this; until then it is in {@link Net#held}, not in its group. */
        long notBefore;
        boolean held;
        /** Order among sites held until the same tick. */
        long turn;
        /** Times a builder was there and could do nothing. */
        int fails;

        public Site(Task task, double x, double y, double z, K item, int count, Object tag) {
            this.task = task;
            this.x = x;
            this.y = y;
            this.z = z;
            this.item = count <= 0 ? null : item;
            this.count = item == null ? 0 : Math.max(0, count);
            this.tag = tag;
        }

        public boolean gone() {
            return gone;
        }

        public int team() {
            return team;
        }

        /** Before it is added. Later: {@link DroneGrid#team(Site, int)}. */
        public Site<K> team(int team) {
            this.team = team;
            return this;
        }

        /** Inside some tower's square. */
        public boolean inReach() {
            return net != null;
        }

        /** A builder is on its way. */
        public boolean taken() {
            return taken;
        }

        public Net<K> net() {
            return net;
        }

        /** Times a builder came and could do nothing. */
        public int fails() {
            return fails;
        }

        /** Nobody is sent before this time. */
        public long notBefore() {
            return notBefore;
        }
    }

    /** Sites that take the same item (or none), first come first served. */
    private static final class Group<K> {
        final K item;
        final ArrayDeque<Site<K>> sites = new ArrayDeque<>();
        /** Not one of its item in stock. */
        boolean dry;
        int dead;

        Group(K item) {
            this.item = item;
        }
    }

    public static final class Tower<K> {
        public final long id;
        public final double x, y, z;
        public final int range;
        public Object tag;
        int team;
        /** What its team's research makes of its drones; 0 = as for everybody in this grid. */
        double speed;
        int load;
        boolean awake = true, gone;
        /** Share of what it asked for that it gets, and what it drew, evened out over a few seconds. */
        double power, draw;
        final int[] idle = new int[Kind.values().length];
        final Drone<K>[] pads;
        final ArrayDeque<Drone<K>> queue = new ArrayDeque<>();
        int inbound;
        Net<K> net;

        @SuppressWarnings({"unchecked", "rawtypes"})
        Tower(long id, double x, double y, double z, int range) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
            this.range = range;
            pads = new Drone[PADS];
        }

        /** Drones on its pads. */
        public int charging() {
            int n = 0;
            for (Drone<K> d : pads) if (d != null) n++;
            return n;
        }

        public Drone<K> pad(int i) {
            return pads[i];
        }

        public int queued() {
            return queue.size();
        }

        /** Power it draws, evened out over a few seconds. */
        public double draw() {
            return draw;
        }

        public int idle(Kind kind) {
            return idle[kind.ordinal()];
        }

        public Net<K> net() {
            return net;
        }

        public int team() {
            return team;
        }

        public boolean awake() {
            return awake;
        }

        boolean covers(double px, double pz, int team) {
            return fits(team, this.team) && Math.abs(Math.floor(px) - Math.floor(x)) <= range && Math.abs(Math.floor(pz) - Math.floor(z)) <= range;
        }

        double padX(int i) {
            return x + (i == 0 || i == 3 ? -0.875 : 0.875);
        }

        double padZ(int i) {
            return z + (i < 2 ? -0.875 : 0.875);
        }
    }

    /** Linked towers and everything in their squares. */
    public static final class Net<K> {
        final List<Tower<K>> towers = new ArrayList<>();
        final List<Spot<K>> spots = new ArrayList<>(), stores = new ArrayList<>();
        final Map<K, LinkedHashSet<Spot<K>>> sources = new LinkedHashMap<>();
        final List<ArrayDeque<Need<K>>> queues = new ArrayList<>();
        final Map<K, LinkedHashSet<Need<K>>> hungry = new LinkedHashMap<>();
        final List<Group<K>> groups = new ArrayList<>();
        final Map<K, Group<K>> byItem = new LinkedHashMap<>();
        /** Sites that can't be done now, by when to look again. Those gone in the meantime are still in it. */
        final PriorityQueue<Site<K>> held = new PriorityQueue<>((a, b) -> a.notBefore != b.notBefore ? Long.compare(a.notBefore, b.notBefore) : Long.compare(a.turn, b.turn));
        final int[] idle = new int[Kind.values().length], flying = new int[Kind.values().length];
        int turn, group, sites;
        private boolean noStore;
        /** What all sites together take. */
        final Map<K, Integer> due = new LinkedHashMap<>();
        double speed;
        int load;
        /** What carriers brought in the last two minutes, and the power that took. */
        int pieces;
        double power;
        Habit<K> habit;

        Net() {
            for (int i = 0; i < 4; i++) queues.add(new ArrayDeque<>());
        }

        public List<Tower<K>> towers() {
            return towers;
        }

        /** Chests and players in it. */
        public int spots() {
            return spots.size();
        }

        public int idle(Kind kind) {
            return idle[kind.ordinal()];
        }

        public int flying(Kind kind) {
            return flying[kind.ordinal()];
        }

        /** Power all its towers draw, evened out over a few seconds. */
        public double draw() {
            double n = 0;
            for (Tower<K> t : towers) n += t.draw;
            return n;
        }

        /** Power each piece took that was brought in the last two minutes; 0 if there was none. */
        public double perPiece() {
            return pieces == 0 ? 0 : power / pieces;
        }

        /** What goes the same way all the time and costs the most; null for nothing. */
        public Habit<K> habit() {
            return habit;
        }

        /** Needs that could be met if there were more drones. */
        public int waiting() {
            int n = 0;
            for (ArrayDeque<Need<K>> q : queues) n += q.size();
            return n;
        }

        /** Blocks still to be worked on. */
        public int sites() {
            return sites;
        }

        /** One of those that can't be done now, the lowest of them: what is above may only be waiting for it. Null if there is none. */
        public Site<K> stuck() {
            Site<K> best = null;
            int looks = 4096;
            for (Site<K> s : held) {
                if (--looks < 0) break;
                if (s.gone) continue;
                if (best == null || s.y < best.y || s.y == best.y && (s.x < best.x || s.x == best.x && s.z < best.z)) best = s;
            }
            return best;
        }

        /** Something is to be taken down and no Store has room for it. */
        public boolean noStore() {
            return noStore && byItem.containsKey(null);
        }

        /** All of an item that planned blocks here will take. */
        public int due(K item) {
            return due.getOrDefault(item, 0);
        }

        /** Drones of a kind, those in towers that sleep included. */
        public int drones(Kind kind) {
            int n = flying[kind.ordinal()];
            for (Tower<K> t : towers) n += t.idle(kind);
            return n;
        }

        /** All of an item in chests that give. */
        public int stock(K item) {
            LinkedHashSet<Spot<K>> from = sources.get(item);
            if (from == null) return 0;
            long n = 0;
            for (Spot<K> s : from) n += s.have(item);
            return (int) Math.min(Integer.MAX_VALUE, n);
        }

        /** Everything in chests that give, added to {@code out}. */
        public void stock(Map<K, Integer> out) {
            for (K k : sources.keySet()) out.merge(k, stock(k), Integer::sum);
        }

        /** What is asked for, by chests, players or planned blocks, and not in stock: item and amount, in the order it was noticed. */
        public Map<K, Integer> shortages(int most) {
            Map<K, Integer> out = new LinkedHashMap<>();
            for (Map.Entry<K, LinkedHashSet<Need<K>>> e : hungry.entrySet()) {
                int n = 0;
                for (Need<K> need : e.getValue()) n += Math.max(0, need.spot.clear ? 0 : need.spot.missing(need.item));
                if (n > 0) out.merge(e.getKey(), n, Integer::sum);
                if (out.size() >= most) return out;
            }
            for (Group<K> g : groups) {
                if (!g.dry || g.item == null) continue;
                int n = 0;
                for (Site<K> s : g.sites) if (!s.gone) n += s.count;
                if (n > 0) out.merge(g.item, n, Integer::sum);
                if (out.size() >= most) return out;
            }
            return out;
        }
    }

    public static final class Load<K> {
        public final K item;
        public int n;

        public Load(K item, int n) {
            this.item = item;
            this.n = n;
        }
    }

    public static final class Drone<K> {
        public final int id;
        public final Kind kind;
        /** Power left in its battery; below nothing if it had to crawl. */
        double charge;
        /** Power flown since the last delivery, and where that one was. */
        double spent;
        Traffic.Route<K> route;
        Act act = Act.LOST;
        /** The leg: from, to, when it began, ticks in the air, ticks over the spot. */
        public double x0, y0, z0, x1, y1, z1;
        public long start;
        public int fly, hold;
        /** Counts legs, so events of old ones are told apart. */
        int leg;
        final List<Load<K>> cargo = new ArrayList<>();
        Spot<K> from, to;
        int team = ANY;
        /** Where its cargo is from: it can go back there if nobody wants it. */
        Spot<K> origin;
        K item;
        /** Booked at {@link #from} as leaving, and at {@link #to} as coming. */
        int promised;
        final ArrayDeque<Site<K>> sites = new ArrayDeque<>();
        Tower<K> tower;
        int pad = -1;
        int tries;
        /** A delivery that failed: too many in a row and the cargo is put down. */
        int fails;
        /** Counted in {@link Net#flying} of this one. */
        Net<K> counted;

        Drone(int id, Kind kind) {
            this.id = id;
            this.kind = kind;
        }

        public Act act() {
            return act;
        }

        public double charge() {
            return charge;
        }

        public List<Load<K>> cargo() {
            return cargo;
        }

        /** Where it is going to take something from, or bring it to. Null if neither. */
        public Spot<K> from() {
            return act == Act.FETCH ? from : null;
        }

        public Spot<K> to() {
            return to;
        }

        /** What it has booked there, and how much. */
        public K item() {
            return item;
        }

        public int promised() {
            return promised;
        }

        public Tower<K> tower() {
            return tower;
        }

        /** The pad it is on, or -1. */
        public int pad() {
            return pad;
        }

        /** What kind of work it is on its way to; null if none. */
        public Task task() {
            return act == Act.WORK && !sites.isEmpty() ? sites.peek().task : null;
        }

        int carried() {
            int n = 0;
            for (Load<K> l : cargo) n += l.n;
            return n;
        }

        void load(K item, int n) {
            if (n <= 0) return;
            for (Load<K> l : cargo) {
                if (l.item.equals(item)) {
                    l.n += n;
                    return;
                }
            }
            cargo.add(new Load<>(item, n));
        }
    }

    private record Event<K>(long tick, int id, int leg, Drone<K> drone) implements Comparable<Event<K>> {
        @Override
        public int compareTo(Event<K> o) {
            int c = Long.compare(tick, o.tick);
            return c != 0 ? c : Integer.compare(id, o.id);
        }
    }

    // ------------------------------------------------------------------ state

    private final Hands<K> hands;
    private final Map<Long, Tower<K>> towers = new LinkedHashMap<>();
    private final Map<Long, Spot<K>> spots = new LinkedHashMap<>();
    private final Set<Site<K>> sites = new LinkedHashSet<>();
    private final Map<Integer, Drone<K>> drones = new LinkedHashMap<>();
    private final PriorityQueue<Event<K>> events = new PriorityQueue<>();
    private final List<Net<K>> nets = new ArrayList<>();
    private final Traffic<K> traffic = new Traffic<>();
    private boolean relink;
    private long now, turns;
    private int nextId = 1;

    /** Blocks a tick, and pieces in one load. Raised by research: {@link #research} for the towers of one team, these for all others. */
    public double speed = 0.42;
    public int load = 8;

    public DroneGrid(Hands<K> hands) {
        this.hands = hands;
    }

    public long now() {
        return now;
    }

    /** Every drone that isn't at rest inside a tower. */
    public Collection<Drone<K>> drones() {
        return drones.values();
    }

    public List<Net<K>> nets() {
        if (relink) link();
        return nets;
    }

    public Collection<Tower<K>> towers() {
        return towers.values();
    }

    public int spotCount() {
        return spots.size();
    }

    // ------------------------------------------------------------------ towers

    /** A tower stands here, its deck at {@code y}. */
    public Tower<K> addTower(long id, double x, double y, double z, int range) {
        Tower<K> old = towers.get(id);
        if (old != null && old.range == range) return old;
        if (old != null) removeTower(id);
        Tower<K> t = new Tower<>(id, x, y, z, range);
        towers.put(id, t);
        relink = true;
        return t;
    }

    /** It is gone for good. Its resting drones are the caller's; those on its pads look for another. */
    public void removeTower(long id) {
        Tower<K> t = towers.remove(id);
        if (t == null) return;
        t.gone = true;
        relink = true;
        List<Drone<K>> left = new ArrayList<>(t.queue);
        for (Drone<K> d : t.pads) if (d != null) left.add(d);
        t.queue.clear();
        for (int i = 0; i < PADS; i++) t.pads[i] = null;
        for (Drone<K> d : left) {
            d.pad = -1;
            d.tower = null;
            lost(d, 1);
        }
    }

    public Tower<K> tower(long id) {
        return towers.get(id);
    }

    /** False while its chunk isn't loaded: nobody starts or lands there then. */
    public void awake(Tower<K> t, boolean awake) {
        if (t.awake == awake) return;
        t.awake = awake;
        recount(t.net);
    }

    /** Share of {@link #demand} that it gets, 0..1. */
    public void power(Tower<K> t, double share) {
        t.power = Math.max(0, Math.min(1, share));
    }

    /** Power a tower wants this tick: for itself, for those at rest, and what the drones on its pads can take. */
    public double demand(Tower<K> t) {
        double n = Cost.TOWER;
        for (int k : t.idle) n += Cost.SIP * k;
        for (Drone<K> d : t.pads) if (d != null) n += takes(d);
        return n;
    }

    private double takes(Drone<K> d) {
        int crate = crate(d);
        return Math.min(Cost.pad(crate), Math.max(0, Cost.battery(crate) - d.charge));
    }

    /** What the team of a tower has researched: blocks a tick, and pieces in one load. */
    public void research(Tower<K> t, double speed, int load) {
        t.speed = speed;
        t.load = load;
        if (t.net == null) return;
        t.net.speed = speed;
        t.net.load = load;
    }

    private int crate(Net<K> net) {
        return net != null && net.load > 0 ? net.load : load;
    }

    private int crate(Drone<K> d) {
        return d.tower != null && d.tower.load > 0 ? d.tower.load : load;
    }

    /** That of its tower, which may have changed on the way; the last it had without one. */
    private int team(Drone<K> d) {
        if (d.tower != null && !d.tower.gone) d.team = d.tower.team;
        return d.team;
    }

    private double pace(Drone<K> d) {
        return d.tower != null && d.tower.load > 0 ? d.tower.speed : speed;
    }

    // ------------------------------------------------------------------ teams

    /**
     * In one level several lands may lie over one another, and no drone flies from one to the other. So whatever says "team" here takes this.
     *
     * @param team a team, or {@link #ANY}
     * @param part which of the lands, 0 and up; 0 in ordinary levels, where this is the team itself
     */
    public static int side(int team, int part) {
        return team < 0 ? ANY - part : part << PART | team;
    }

    private static boolean fits(int wanted, int tower) {
        return wanted < 0 ? tower >> PART == ANY - wanted : wanted == tower;
    }

    /** Towers only join with those of their own team, and only serve that team's chests and plans. */
    public void team(Tower<K> t, int team) {
        if (t.team == team) return;
        t.team = team;
        relink = true;
    }

    public void team(Spot<K> s, int team) {
        if (s.team == team) return;
        s.team = team;
        relink = true;
    }

    public void team(Site<K> s, int team) {
        if (s.team == team) return;
        s.team = team;
        relink = true;
    }

    // ------------------------------------------------------------------ what it would cost

    /**
     * About what it costs to have one piece brought to a spot from the nearest chest that gives it, by a drone that comes from its tower
     * and goes back there. -1 if no chest has any.
     */
    public double quote(Spot<K> to, K item) {
        if (relink) link();
        LinkedHashSet<Spot<K>> all = to.net == null ? null : to.net.sources.get(item);
        if (all == null) return -1;
        Spot<K> from = null;
        double best = 0;
        for (Spot<K> s : all) {
            if (s == to || s.walks || s.role == Role.BUFFER && to.role != Role.PLAYER) continue;
            double d = dist(s, to.x, to.y, to.z);
            if (from != null && d >= best) continue;
            from = s;
            best = d;
        }
        if (from == null) return -1;
        int crate = crate(to.net), n = Math.max(1, Math.min(crate, Math.min(hands.stack(item), to.want(item))));
        return (Cost.flight(away(to.net, from), 0, crate) + Cost.flight(Math.sqrt(best), n, crate) + Cost.flight(away(to.net, to), 0, crate)) / n;
    }

    /**
     * About what it costs to have so many pieces of an item built in around a place; or, with no item, so many blocks taken down there and put
     * into a store. Chests and towers that sleep count as well.
     */
    public double quote(Net<K> net, K item, int pieces, double x, double y, double z) {
        if (pieces <= 0) return 0;
        int crate = crate(net), most = Math.min(STOPS, item == null ? crate : Math.min(crate, hands.stack(item))), trips = (pieces + most - 1) / most;
        double n = pieces / (double) trips, home = Double.MAX_VALUE;
        for (Tower<K> t : net.towers) home = Math.min(home, Math.sqrt((t.x - x) * (t.x - x) + (t.y - y) * (t.y - y) + (t.z - z) * (t.z - z)));
        Spot<K> box = null;
        Collection<Spot<K>> all = item == null ? net.stores : net.sources.getOrDefault(item, new LinkedHashSet<>());
        for (Spot<K> s : all) if (!s.walks && (box == null || dist(s, x, y, z) < dist(box, x, y, z))) box = s;
        // None anywhere: as if there were one under the tower
        double carry = box == null ? home : Math.sqrt(dist(box, x, y, z)), empty = box == null ? 0 : away(net, box);
        double full = Cost.EMPTY + Cost.piece(crate) * n, hop = Cost.blocks(HOP) * (Cost.EMPTY + Cost.piece(crate) * n / 2);
        return trips * Cost.BUILDER * (Cost.blocks(empty) * Cost.EMPTY + Cost.blocks(carry) * full + (n - 1) * hop + Cost.blocks(home) * Cost.EMPTY);
    }

    /**
     * Towers that have to be awake too, or those in {@code out} get nothing done: one with builders in it, those whose chests have what is to be
     * built in, and one whose Store has room for what is taken down. They are added to {@code out}, as few as will do.
     */
    public void needed(Net<K> net, Set<Tower<K>> out) {
        Tower<K> first = null;
        boolean builders = net.flying(Kind.BUILDER) > 0;
        for (Tower<K> t : net.towers) {
            if (!out.contains(t)) continue;
            if (first == null) first = t;
            builders |= t.idle(Kind.BUILDER) > 0;
        }
        if (first == null) return;
        if (!builders) {
            Tower<K> best = null;
            for (Tower<K> t : net.towers) if (t.idle(Kind.BUILDER) > 0 && (best == null || apart(t, first) < apart(best, first))) best = t;
            if (best != null) out.add(best);
        }
        for (Group<K> g : net.groups) {
            Site<K> at = null;
            for (Site<K> s : g.sites) {
                if (s.gone || g.item == null && s.task != Task.REMOVE) continue;
                at = s;
                break;
            }
            if (at == null) continue;
            Collection<Spot<K>> from = g.item == null ? net.stores : net.sources.getOrDefault(g.item, new LinkedHashSet<>());
            Tower<K> best = null;
            double bestD = 0;
            for (Spot<K> s : from) {
                if (s.walks || (g.item == null ? s.free <= 0 : s.have(g.item) <= 0)) continue;
                Tower<K> t = towerAt(s.x, s.z, s.team);
                if (t == null) continue;
                if (s.awake || out.contains(t)) {
                    best = null;
                    break;
                }
                double d = dist(s, at.x, at.y, at.z);
                if (best != null && d >= bestD) continue;
                best = t;
                bestD = d;
            }
            if (best != null) out.add(best);
        }
    }

    private static double apart(Tower<?> a, Tower<?> b) {
        return (a.x - b.x) * (a.x - b.x) + (a.z - b.z) * (a.z - b.z);
    }

    /** From a spot to the nearest tower. */
    private static double away(Net<?> net, Spot<?> s) {
        double best = Double.MAX_VALUE;
        for (Tower<?> t : net.towers) best = Math.min(best, dist(s, t.x, t.y, t.z));
        return Math.sqrt(best);
    }

    /** How many drones rest in it now. */
    public void resting(Tower<K> t, Kind kind, int n) {
        int k = kind.ordinal();
        if (t.idle[k] == n) return;
        if (t.net != null && t.awake) t.net.idle[k] += n - t.idle[k];
        t.idle[k] = n;
    }

    private void recount(Net<K> net) {
        if (net == null) return;
        for (int k = 0; k < net.idle.length; k++) {
            net.idle[k] = 0;
            for (Tower<K> t : net.towers) if (t.awake) net.idle[k] += t.idle[k];
        }
    }

    /** The tower whose square holds a place, or null. The nearest if there are several. Any team's, in the first land. */
    public Tower<K> towerAt(double x, double z) {
        return towerAt(x, z, ANY);
    }

    /** The same among the towers of one team. */
    public Tower<K> towerAt(double x, double z, int team) {
        Tower<K> best = null;
        double bestD = 0;
        for (Tower<K> t : towers.values()) {
            if (!t.covers(x, z, team)) continue;
            double d = (t.x - x) * (t.x - x) + (t.z - z) * (t.z - z);
            if (best == null || d < bestD) {
                best = t;
                bestD = d;
            }
        }
        return best;
    }

    private static boolean touch(Tower<?> a, Tower<?> b) {
        if (a.team != b.team) return false;
        int r = a.range + b.range + 1;
        return Math.abs(Math.floor(a.x) - Math.floor(b.x)) <= r && Math.abs(Math.floor(a.z) - Math.floor(b.z)) <= r;
    }

    /** Sorts towers into nets, and everything into those. */
    private void link() {
        relink = false;
        nets.clear();
        for (Tower<K> t : towers.values()) t.net = null;
        ArrayDeque<Tower<K>> open = new ArrayDeque<>();
        for (Tower<K> first : towers.values()) {
            if (first.net != null) continue;
            Net<K> net = new Net<>();
            nets.add(net);
            net.speed = first.speed;
            net.load = first.load;
            first.net = net;
            open.add(first);
            while (!open.isEmpty()) {
                Tower<K> t = open.poll();
                net.towers.add(t);
                for (Tower<K> o : towers.values()) {
                    if (o.net != null || !touch(t, o)) continue;
                    o.net = net;
                    open.add(o);
                }
            }
            recount(net);
        }
        for (Spot<K> s : spots.values()) {
            s.net = null;
            for (Need<K> n : s.needs.values()) n.wait = Wait.NONE;
            join(s);
        }
        for (Site<K> s : sites) {
            s.net = null;
            join(s);
        }
        for (Drone<K> d : drones.values()) {
            d.counted = null;
            count(d);
        }
    }

    // ------------------------------------------------------------------ spots

    public Spot<K> addSpot(long id, Role role, double x, double y, double z) {
        removeSpot(id);
        Spot<K> s = new Spot<>(id, role, x, y, z);
        s.walks = role == Role.PLAYER;
        spots.put(id, s);
        if (!relink) join(s);
        return s;
    }

    public Spot<K> spot(long id) {
        return spots.get(id);
    }

    public void removeSpot(long id) {
        Spot<K> s = spots.remove(id);
        if (s == null) return;
        leave(s);
        s.gone = true;
    }

    private void join(Spot<K> s) {
        Tower<K> t = towerAt(s.x, s.z, s.team);
        s.net = t == null ? null : t.net;
        if (s.net == null) return;
        s.net.spots.add(s);
        if (s.role == Role.STORE) s.net.stores.add(s);
        if (s.role.gives()) for (K k : s.have.keySet()) source(s, k);
        refresh(s);
    }

    private void leave(Spot<K> s) {
        Net<K> net = s.net;
        if (net == null) return;
        net.spots.remove(s);
        net.stores.remove(s);
        for (K k : s.have.keySet()) {
            LinkedHashSet<Spot<K>> from = net.sources.get(k);
            if (from != null && from.remove(s) && from.isEmpty()) net.sources.remove(k);
        }
        for (Need<K> n : s.needs.values()) {
            if (n.wait == Wait.QUEUED) net.queues.get(s.clear ? 3 : s.role.rank()).remove(n);
            if (n.wait == Wait.HUNGRY) {
                LinkedHashSet<Need<K>> h = net.hungry.get(n.item);
                if (h != null && h.remove(n) && h.isEmpty()) net.hungry.remove(n.item);
            }
            n.wait = Wait.NONE;
        }
        s.net = null;
    }

    /** It walked. Changes nets when it crossed a border. */
    public void move(Spot<K> s, double x, double y, double z) {
        s.x = x;
        s.y = y;
        s.z = z;
        if (relink || s.gone) return;
        Tower<K> t = towerAt(x, z, s.team);
        if ((t == null ? null : t.net) == s.net) return;
        leave(s);
        join(s);
    }

    /** Set before its first {@link #seen}: it may be somewhere else when a drone gets there. */
    public void walks(Spot<K> s, boolean walks) {
        s.walks = walks;
    }

    public void awake(Spot<K> s, boolean awake) {
        if (s.awake == awake) return;
        s.awake = awake;
        // Whoever went without because this one slept asks again
        if (awake && s.net != null && !relink && s.role.gives()) for (K k : s.have.keySet()) wake(s.net, k);
    }

    public boolean awake(Spot<K> s) {
        return s.awake;
    }

    /** How many of each item it should hold: REQUEST, BUFFER, PLAYER. */
    public void wants(Spot<K> s, Map<K, Integer> wants) {
        if (s.wants.equals(wants)) return;
        s.wants.clear();
        for (Map.Entry<K, Integer> e : wants.entrySet()) if (e.getValue() > 0) s.wants.put(e.getKey(), e.getValue());
        if (!relink) refresh(s);
    }

    /** What a STORE takes; null or empty for anything. */
    public void only(Spot<K> s, Collection<K> items) {
        s.only = items == null || items.isEmpty() ? null : new LinkedHashSet<>(items);
    }

    /** Whether a SUPPLY is to be emptied into the Stores. */
    public void clear(Spot<K> s, boolean clear) {
        if (s.clear == clear) return;
        Net<K> net = s.net;
        if (net != null) leave(s);
        s.clear = clear;
        if (net != null && !relink) join(s);
    }

    /** What is in it, as of now, and how many of its slots are empty. {@code contents} is only read. */
    public void seen(Spot<K> s, Map<K, Integer> contents, int freeSlots) {
        s.free = freeSlots;
        List<K> lost = null;
        for (K k : s.have.keySet()) {
            if (contents.containsKey(k)) continue;
            if (lost == null) lost = new ArrayList<>();
            lost.add(k);
        }
        if (lost != null) for (K k : lost) have(s, k, 0);
        for (Map.Entry<K, Integer> e : contents.entrySet()) have(s, e.getKey(), e.getValue());
        if (!relink) refresh(s);
    }

    /** What was last seen in a spot. */
    public void contents(Spot<K> s, Out<K> out) {
        for (Map.Entry<K, Integer> e : s.have.entrySet()) out.add(e.getKey(), e.getValue());
    }

    /** Slots that were last seen empty. */
    public int free(Spot<K> s) {
        return s.free;
    }

    private void have(Spot<K> s, K item, int n) {
        int before = s.have(item);
        if (n == before) return;
        if (n > 0) s.have.put(item, n);
        else s.have.remove(item);
        if (!s.role.gives() || s.net == null || relink) return;
        if (n <= 0) {
            LinkedHashSet<Spot<K>> from = s.net.sources.get(item);
            if (from != null && from.remove(s) && from.isEmpty()) s.net.sources.remove(item);
        } else if (before <= 0) {
            source(s, item);
        } else if (n > before) {
            wake(s.net, item);
        }
    }

    private void source(Spot<K> s, K item) {
        s.net.sources.computeIfAbsent(item, k -> new LinkedHashSet<>()).add(s);
        wake(s.net, item);
    }

    /** There is more of an item than before: whoever went hungry for it asks again. */
    private void wake(Net<K> net, K item) {
        LinkedHashSet<Need<K>> h = net.hungry.remove(item);
        if (h != null) for (Need<K> n : h) queue(net, n);
        Group<K> g = net.byItem.get(item);
        if (g != null) g.dry = false;
    }

    /** Looks over what a spot is short of, and queues what is worth a flight. */
    private void refresh(Spot<K> s) {
        if (s.net == null || s.gone) return;
        if (s.role.wants()) {
            for (K k : s.wants.keySet()) ask(s, k);
        } else if (s.clear) {
            for (K k : s.have.keySet()) ask(s, k);
        }
    }

    private void ask(Spot<K> s, K item) {
        int n = s.clear ? s.spare(item) : s.missing(item);
        Need<K> need = s.needs.get(item);
        if (n <= 0) {
            if (need != null && need.wait == Wait.NONE) s.needs.remove(item);
            return;
        }
        if (need == null) s.needs.put(item, need = new Need<>(s, item));
        if (need.since < 0) need.since = now;
        if (need.wait != Wait.NONE) return;
        int worth = Math.min(crate(s.net), hands.stack(item));
        if (!s.clear) worth = Math.min(worth, s.want(item));
        if (n >= worth || !s.clear && n * 2 > s.want(item) || now - need.since >= PATIENCE) queue(s.net, need);
    }

    private void queue(Net<K> net, Need<K> need) {
        need.wait = Wait.QUEUED;
        net.queues.get(need.spot.clear ? 3 : need.spot.role.rank()).add(need);
    }

    // ------------------------------------------------------------------ sites

    /** A block to be worked on. */
    public void addSite(Site<K> s) {
        sites.add(s);
        if (!relink) join(s);
    }

    /** It is done some other way, or not wanted any more. */
    public void removeSite(Site<K> s) {
        if (!sites.remove(s)) return;
        s.gone = true;
        if (s.net == null) return;
        s.net.sites--;
        if (s.item != null) book(s.net.due, s.item, -s.count);
        if (s.taken || s.held) return;
        Group<K> g = s.net.byItem.get(s.item);
        if (g != null && ++g.dead * 2 > g.sites.size() && g.dead > 16) {
            g.sites.removeIf(x -> x.gone);
            g.dead = 0;
        }
    }

    public int siteCount() {
        return sites.size();
    }

    private void join(Site<K> s) {
        Tower<K> t = towerAt(s.x, s.z, s.team);
        s.net = t == null ? null : t.net;
        if (s.net == null) return;
        s.net.sites++;
        if (s.item != null) s.net.due.merge(s.item, s.count, Integer::sum);
        if (!s.taken) enqueue(s, false);
    }

    private void enqueue(Site<K> s, boolean first) {
        s.held = s.notBefore > now;
        if (s.held) {
            s.turn = turns++;
            s.net.held.add(s);
            return;
        }
        Group<K> g = s.net.byItem.get(s.item);
        if (g == null) {
            s.net.byItem.put(s.item, g = new Group<>(s.item));
            s.net.groups.add(g);
        }
        if (first) g.sites.addFirst(s);
        else g.sites.addLast(s);
    }

    /** Sites that were left alone for long enough get in line again. */
    private void due(Net<K> net) {
        while (!net.held.isEmpty() && (net.held.peek().gone || net.held.peek().notBefore <= now)) {
            Site<K> s = net.held.poll();
            if (!s.gone) enqueue(s, false);
        }
    }

    /** Back into the queue. */
    private void release(Site<K> s, int wait) {
        s.taken = false;
        if (s.gone) return;
        s.notBefore = now + wait;
        if (s.net != null && !relink) enqueue(s, wait <= 0);
    }

    // ------------------------------------------------------------------ the tick

    /** Once a game tick, with the time of the level. */
    public void tick(long time) {
        now = time;
        if (relink) link();
        for (Tower<K> t : towers.values()) charge(t);
        if (now % 20 == 0) traffic.tally(nets, now);
        while (!events.isEmpty() && events.peek().tick <= now) {
            Event<K> e = events.poll();
            if (e.drone.leg != e.leg || drones.get(e.id) != e.drone) continue;
            arrive(e.drone);
            if (relink) link();
        }
        for (Net<K> net : nets) {
            carry(net);
            due(net);
            build(net);
        }
    }

    private void charge(Tower<K> t) {
        t.draw += ((t.awake ? demand(t) * t.power : 0) - t.draw) / 40;
        if (!t.awake) return;
        for (int i = 0; i < PADS; i++) {
            Drone<K> d = t.pads[i];
            if (d == null) continue;
            d.charge += takes(d) * t.power;
            if (d.charge < Cost.battery(crate(d)) - 1e-6) continue;
            t.pads[i] = null;
            d.pad = -1;
            if (hands.dock(t, d.kind)) {
                finish(d);
            } else {
                // No bed here: look for work, or for another tower
                d.tower = null;
                home(d, t);
            }
            if (!t.queue.isEmpty() && t.pads[i] == null) park(t.queue.poll(), t, i);
        }
    }

    private void finish(Drone<K> d) {
        drones.remove(d.id);
        settled(d);
        d.leg++;
        if (d.counted != null) d.counted.flying[d.kind.ordinal()]--;
        d.counted = null;
        hands.landed(d);
    }

    /** What it flew since its last delivery was for that one too. */
    private void settled(Drone<K> d) {
        if (d.route != null && d.spent > 0) traffic.add(d.route, 0, d.spent, now);
        d.route = null;
        d.spent = 0;
    }

    private void count(Drone<K> d) {
        Net<K> net = netOf(d);
        if (net == d.counted) return;
        if (d.counted != null) d.counted.flying[d.kind.ordinal()]--;
        d.counted = net;
        if (net != null) net.flying[d.kind.ordinal()]++;
    }

    private Net<K> netOf(Drone<K> d) {
        // Another team's tower may be nearer: that is no business of its own
        Tower<K> t = d.tower != null && !d.tower.gone ? d.tower : towerAt(d.x1, d.z1, team(d));
        if (t == null && d.counted != null && !d.counted.towers.isEmpty() && !d.counted.towers.get(0).gone) return d.counted;
        return t == null ? null : t.net;
    }

    // ------------------------------------------------------------------ flying

    private void fly(Drone<K> d, double x, double y, double z, Act act, int hold) {
        double px = d.x1, py = d.y1, pz = d.z1, dx = x - px, dy = y - py, dz = z - pz, way = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int crate = crate(d);
        double pace = pace(d) * (d.kind == Kind.BUILDER ? 1.15 : 1) * (d.charge <= 0 ? Flight.CRAWL : 1);
        double cost = Cost.flight(d.kind, way, d.carried(), crate);
        d.charge = Math.max(-DEBT * Cost.battery(crate), d.charge - cost);
        d.spent += cost;
        d.x0 = px;
        d.y0 = py;
        d.z0 = pz;
        d.x1 = x;
        d.y1 = y;
        d.z1 = z;
        d.start = now;
        d.fly = Flight.ticks(dx, dy, dz, pace);
        d.hold = hold;
        d.act = act;
        d.leg++;
        events.add(new Event<>(now + d.fly + hold, d.id, d.leg, d));
        count(d);
        hands.leg(d);
    }

    /** Stays where it is for a while, then does the same thing again. */
    private void stay(Drone<K> d, int ticks) {
        d.leg++;
        events.add(new Event<>(now + ticks, d.id, d.leg, d));
    }

    private void lost(Drone<K> d, int ticks) {
        d.act = Act.LOST;
        stay(d, ticks);
    }

    private Drone<K> start(Tower<K> t, Kind kind) {
        int k = kind.ordinal();
        if (!hands.launch(t, kind)) {
            resting(t, kind, 0);
            return null;
        }
        resting(t, kind, Math.max(0, t.idle[k] - 1));
        Drone<K> d = new Drone<>(nextId++, kind);
        d.tower = t;
        d.team = t.team;
        d.charge = Cost.battery(crate(d));
        if (nextId < 0) nextId = 1;
        drones.put(d.id, d);
        int pad = d.id & PADS - 1;
        d.x1 = t.padX(pad);
        d.y1 = t.y;
        d.z1 = t.padZ(pad);
        d.tower = t;
        return d;
    }

    /** Puts a drone back into the air that was under way when the level was saved. It finds its own way from there. {@code charge} is in power. */
    public void restore(Kind kind, double x, double y, double z, double charge, List<Load<K>> cargo) {
        Drone<K> d = new Drone<>(nextId++, kind);
        d.x0 = d.x1 = x;
        d.y0 = d.y1 = y;
        d.z0 = d.z1 = z;
        d.charge = Math.max(-DEBT * Cost.battery(load), charge);
        for (Load<K> l : cargo) d.load(l.item, l.n);
        drones.put(d.id, d);
        lost(d, 20 + d.id % 20);
    }

    /** Where a drone is now, roughly: for saving and for the map. */
    public double[] where(Drone<K> d) {
        if (d.fly <= 0) return new double[] {d.x1, d.y1, d.z1};
        double t = Math.max(0, Math.min(1, (now - d.start) / (double) d.fly));
        return new double[] {d.x0 + (d.x1 - d.x0) * t, d.y0 + (d.y1 - d.y0) * t, d.z0 + (d.z1 - d.z0) * t};
    }

    private void arrive(Drone<K> d) {
        switch (d.act) {
            case FETCH -> fetch(d);
            case BRING -> bring(d);
            case WORK -> work(d);
            case DUMP -> {
                for (Load<K> l : d.cargo) hands.spill(d.x1, d.y1, d.z1, l.item, l.n);
                d.cargo.clear();
                next(d);
            }
            case HOME -> land(d);
            case LOST -> settle(d);
            case CHARGE, QUEUE -> {
            }
        }
    }

    private static <K> void book(Map<K, Integer> map, K item, int by) {
        int n = map.getOrDefault(item, 0) + by;
        if (n <= 0) map.remove(item);
        else map.put(item, n);
    }

    /**
     * Somebody who walks about isn't there any more for a drone: they left the squares of its towers, perhaps for those of others far away,
     * or it went after them often enough and is nowhere near. What it was to do for them is off.
     */
    private static boolean left(Drone<?> d, Spot<?> s) {
        if (!s.walks) return false;
        if (s.net == null || d.tower != null && !d.tower.gone && d.tower.net != s.net) return true;
        return d.tries >= CHASES && dist(s, d.x1, d.y1, d.z1) > ARM * ARM;
    }

    /** True if the place is somewhere else by now, and the drone goes after it. */
    private boolean chase(Drone<K> d, Spot<K> s, Act act) {
        if (!s.walks || d.tries >= CHASES) return false;
        double dx = s.x - d.x1, dy = s.y - d.y1, dz = s.z - d.z1;
        // Somebody running is never quite caught up with: from the third try on, near enough will do
        double near = Math.min(ARM, 3 + d.tries * 0.8);
        if (dx * dx + dy * dy + dz * dz < near * near) return false;
        if (s.net == null) return false;
        d.tries++;
        fly(d, s.x, s.y, s.z, act, 2);
        return true;
    }

    private void fetch(Drone<K> d) {
        Spot<K> from = d.from, to = d.to;
        int want = d.promised;
        boolean builder = d.kind == Kind.BUILDER;
        boolean away = from.gone || left(d, from);
        if (!away && chase(d, from, Act.FETCH)) return;
        // Less may be wanted by now
        int use = want;
        if (builder) {
            use = 0;
            d.sites.removeIf(s -> s.gone);
            for (Site<K> s : d.sites) use += s.count;
            use = Math.min(use, want);
        } else if (to.gone || left(d, to)) {
            use = 0;
        }
        int got = away || use <= 0 ? 0 : hands.take(from, d.item, use);
        if (got < 0) {
            if (d.tries++ < RETRIES) {
                stay(d, RETRY);
                return;
            }
            got = 0;
        }
        d.tries = 0;
        d.origin = from;
        book(from.leaving, d.item, -want);
        if (got > 0 && !from.gone) have(from, d.item, Math.max(0, from.have(d.item) - got));
        d.load(d.item, got);
        if (builder) {
            int covered = 0;
            List<Site<K>> back = new ArrayList<>();
            for (Iterator<Site<K>> i = d.sites.iterator(); i.hasNext(); ) {
                Site<K> s = i.next();
                if (covered + s.count <= got) {
                    covered += s.count;
                } else {
                    i.remove();
                    back.add(s);
                }
            }
            for (int i = back.size() - 1; i >= 0; i--) release(back.get(i), 0);
            d.promised = 0;
            onward(d);
            return;
        }
        if (!to.gone) book(to.coming, d.item, got - want);
        d.promised = got;
        if (got == 0) {
            settle(d);
            return;
        }
        fly(d, to.x, to.y, to.z, Act.BRING, CHEST_TICKS);
    }

    private void bring(Drone<K> d) {
        Spot<K> to = d.to;
        boolean away = to.gone || left(d, to);
        if (!away && chase(d, to, Act.BRING)) return;
        Load<K> l = null;
        for (Load<K> x : d.cargo) if (x.item.equals(d.item)) l = x;
        int in = away || l == null ? 0 : hands.put(to, d.item, Math.min(l.n, d.promised));
        if (in < 0) {
            if (d.tries++ < RETRIES) {
                stay(d, RETRY);
                return;
            }
            in = 0;
        }
        d.tries = 0;
        if (!to.gone) book(to.coming, d.item, -d.promised);
        d.promised = 0;
        if (in > 0) {
            l.n -= in;
            if (l.n <= 0) d.cargo.remove(l);
            have(to, d.item, to.have(d.item) + in);
            d.fails = 0;
            // What a builder has left over and puts back is no delivery
            if (d.kind == Kind.CARRIER && d.origin != null && d.origin != to) {
                d.route = traffic.brought(d.origin, to, d.item, in, d.spent, now);
                d.spent = 0;
            }
        } else {
            d.fails++;
            to.free = 0;
        }
        settle(d);
    }

    // ------------------------------------------------------------------ what next

    /** With cargo: finds somebody who wants it. Without: work or home. */
    private void settle(Drone<K> d) {
        d.from = null;
        d.to = null;
        if (d.cargo.isEmpty()) {
            next(d);
            return;
        }
        Net<K> net = netOf(d);
        Load<K> l = d.cargo.get(0);
        if (net == null) {
            Tower<K> t = nearest(null, team(d), d.x1, d.y1, d.z1, null);
            if (t != null && d.fails++ < 4) {
                fly(d, t.x, t.y + 1, t.z, Act.LOST, 1);
                return;
            }
        } else if (d.fails < 4) {
            int n = Math.min(l.n, hands.stack(l.item));
            Spot<K> to = wanted(net, l.item, d.x1, d.y1, d.z1);
            if (to != null) n = Math.min(n, to.missing(l.item));
            else to = store(net, l.item, d.x1, d.y1, d.z1, null);
            if (to == null && d.origin != null && !d.origin.gone && !d.origin.clear && !d.origin.walks && d.origin.awake && d.origin.net == net) to = d.origin;
            if (to != null) n = Math.min(n, roomFor(to, l.item));
            if (to != null && n > 0) {
                d.to = to;
                d.item = l.item;
                d.promised = n;
                book(to.coming, l.item, n);
                fly(d, to.x, to.y, to.z, Act.BRING, CHEST_TICKS);
                return;
            }
        }
        // Nobody has room: down by the nearest tower, where somebody will see it
        Tower<K> t = nearest(net, team(d), d.x1, d.y1, d.z1, null);
        d.fails = 0;
        if (t == null) fly(d, d.x1, d.y1, d.z1, Act.DUMP, 1);
        else fly(d, t.x, t.y, t.z - 2.2, Act.DUMP, CHEST_TICKS);
    }

    /** Somebody in the net short of this item, those first in line first, near ones before far ones. */
    private Spot<K> wanted(Net<K> net, K item, double x, double y, double z) {
        LinkedHashSet<Need<K>> h = net.hungry.get(item);
        if (h == null) return null;
        Spot<K> best = null;
        double bestD = 0;
        for (Need<K> n : h) {
            Spot<K> s = n.spot;
            if (s.clear || !s.awake || s.missing(item) <= 0) continue;
            double d = s.role.rank() * 1e7 + dist(s, x, y, z);
            if (best == null || d < bestD) {
                best = s;
                bestD = d;
            }
        }
        return best;
    }

    private static double dist(Spot<?> s, double x, double y, double z) {
        double dx = s.x - x, dy = s.y - y, dz = s.z - z;
        return dx * dx + dy * dy + dz * dz;
    }

    private int roomFor(Spot<K> s, K item) {
        return hands.room(s, item) - s.coming(item);
    }

    /** The best Store for an item: one that is meant for it, or has some already, before an empty one; near before far. */
    private Spot<K> store(Net<K> net, K item, double x, double y, double z, Spot<K> not) {
        Set<Spot<K>> tried = null;
        for (int i = 0; i < 4; i++) {
            Spot<K> best = null;
            double bestD = 0;
            for (Spot<K> s : net.stores) {
                if (s == not || !s.awake || s.only != null && !s.only.contains(item) || tried != null && tried.contains(s)) continue;
                boolean some = s.have(item) > 0;
                if (!some && s.free <= s.coming.size()) continue;
                double d = (dist(s, x, y, z) + 16) * (some ? 0.5 : 1) + (s.only != null ? 0 : 1e9);
                if (best == null || d < bestD) {
                    best = s;
                    bestD = d;
                }
            }
            if (best == null) return null;
            if (roomFor(best, item) > 0) return best;
            if (tried == null) tried = new LinkedHashSet<>();
            tried.add(best);
        }
        return null;
    }

    /** Free, where it is: takes on more work if drones are short, goes home otherwise. */
    private void next(Drone<K> d) {
        d.fails = 0;
        d.tries = 0;
        d.origin = null;
        Net<K> net = netOf(d);
        if (net != null && d.charge > LOW * Cost.battery(crate(d)) && net.idle(d.kind) == 0) {
            if (d.kind == Kind.CARRIER ? offer(net, d, 6) : build(net, d, 6)) return;
        }
        home(d, null);
    }

    private Tower<K> nearest(Net<K> net, int team, double x, double y, double z, Tower<K> not) {
        Tower<K> best = null;
        double bestD = 0;
        Collection<Tower<K>> all = net == null ? towers.values() : net.towers;
        for (Tower<K> t : all) {
            if (t.gone || t == not || !fits(team, t.team)) continue;
            double dx = t.x - x, dy = t.y - y, dz = t.z - z;
            // A tower with a queue is further away than it looks; one that isn't loaded is the last resort
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz) + 14 * Math.max(0, t.charging() + t.queue.size() + t.inbound - PADS) + (t.awake ? 0 : 1e6);
            if (best == null || d < bestD) {
                best = t;
                bestD = d;
            }
        }
        return best;
    }

    private void home(Drone<K> d, Tower<K> not) {
        Net<K> net = netOf(d);
        Tower<K> t = nearest(net, team(d), d.x1, d.y1, d.z1, not);
        if (t == null && not != null) t = not.gone ? null : not;
        if (t == null) {
            hands.scrap(d.x1, d.y1, d.z1, d.kind);
            finish(d);
            return;
        }
        d.tower = t;
        t.inbound++;
        int pad = d.id & PADS - 1;
        fly(d, t.padX(pad), t.y + 0.6, t.padZ(pad), Act.HOME, 1);
    }

    private void land(Drone<K> d) {
        Tower<K> t = d.tower;
        if (t.inbound > 0) t.inbound--;
        if (t.gone) {
            d.tower = null;
            settle(d);
            return;
        }
        if (!t.awake) {
            t.inbound++;
            stay(d, RETRY);
            return;
        }
        for (int i = 0; i < PADS; i++) {
            int pad = d.id + i & PADS - 1;
            if (t.pads[pad] != null) continue;
            park(d, t, pad);
            return;
        }
        d.act = Act.QUEUE;
        d.leg++;
        t.queue.add(d);
    }

    private void park(Drone<K> d, Tower<K> t, int pad) {
        t.pads[pad] = d;
        settled(d);
        d.tower = t;
        d.pad = pad;
        d.act = Act.CHARGE;
        d.x0 = d.x1;
        d.y0 = d.y1;
        d.z0 = d.z1;
        d.x1 = t.padX(pad);
        d.y1 = t.y;
        d.z1 = t.padZ(pad);
        d.start = now;
        d.fly = 6;
        d.hold = Cost.FILL_TICKS;
        d.leg++;
        hands.leg(d);
    }

    // ------------------------------------------------------------------ carriers

    private void carry(Net<K> net) {
        for (int i = 0; i < LOOKS && net.idle(Kind.CARRIER) > 0; i++) {
            Need<K> need = poll(net);
            if (need == null) return;
            give(net, need, null);
        }
    }

    private boolean offer(Net<K> net, Drone<K> d, int looks) {
        for (int i = 0; i < looks; i++) {
            Need<K> need = poll(net);
            if (need == null) return false;
            if (give(net, need, d)) return true;
        }
        return false;
    }

    private Need<K> poll(Net<K> net) {
        // Those last in line get every eighth turn, or a busy net would never come to them
        boolean last = (++net.turn & 7) == 0;
        for (int i = 0; i < 4; i++) {
            Need<K> n = net.queues.get(last ? 3 - i : i).poll();
            if (n == null) continue;
            n.wait = Wait.NONE;
            return n;
        }
        return null;
    }

    /** Sends one load towards a need, with this drone or the nearest one at rest. False if nothing came of it. */
    private boolean give(Net<K> net, Need<K> need, Drone<K> d) {
        Spot<K> s = need.spot, from, to;
        K item = need.item;
        int n = s.clear ? s.spare(item) : s.missing(item);
        if (s.gone || n <= 0) {
            need.since = -1;
            return false;
        }
        // Asked again when it is next looked at
        if (!s.awake) return false;
        int lift = Math.min(crate(net), hands.stack(item));
        if (s.clear) {
            from = s;
            to = store(net, item, s.x, s.y, s.z, null);
            if (to == null) return false;
        } else {
            to = s;
            from = source(net, item, s, 1, Math.min(lift, n), s.x, s.y, s.z);
            if (from == null) {
                need.wait = Wait.HUNGRY;
                net.hungry.computeIfAbsent(item, k -> new LinkedHashSet<>()).add(need);
                return false;
            }
        }
        n = Math.min(Math.min(n, lift), Math.min(from.spare(item), roomFor(to, item)));
        if (n <= 0) return false;
        if (d == null) {
            Tower<K> t = ready(net, Kind.CARRIER, from.x, from.y, from.z);
            d = t == null ? null : start(t, Kind.CARRIER);
            if (d == null) {
                queue(net, need);
                return false;
            }
        }
        d.from = from;
        d.to = to;
        d.item = item;
        d.promised = n;
        d.tries = 0;
        book(from.leaving, item, n);
        book(to.coming, item, n);
        fly(d, from.x, from.y, from.z, Act.FETCH, CHEST_TICKS);
        // What is left of it may have to wait for a fuller crate
        need.since = -1;
        ask(s, item);
        return true;
    }

    /** The nearest tower with a drone at rest. */
    private Tower<K> ready(Net<K> net, Kind kind, double x, double y, double z) {
        Tower<K> best = null;
        double bestD = 0;
        for (Tower<K> t : net.towers) {
            if (!t.awake || t.idle(kind) <= 0) continue;
            double dx = t.x - x, dy = t.y - y, dz = t.z - z, d = dx * dx + dy * dy + dz * dz;
            if (best == null || d < bestD) {
                best = t;
                bestD = d;
            }
        }
        return best;
    }

    /**
     * Where to take an item from: near the place it is for, leftovers first, a full load rather than a few.
     *
     * @param to    who wants it; null for a builder
     * @param least look only where there are this many
     * @param n     as many as would be good
     */
    private Spot<K> source(Net<K> net, K item, Spot<K> to, int least, int n, double x, double y, double z) {
        boolean buffers = to == null || to.role == Role.PLAYER;
        LinkedHashSet<Spot<K>> all = net.sources.get(item);
        if (all == null) return null;
        Spot<K> best = null;
        double bestD = 0;
        for (Spot<K> s : all) {
            if (s == to || !s.awake || s.role == Role.BUFFER && !buffers) continue;
            int spare = s.spare(item);
            if (spare < least) continue;
            double d = (dist(s, x, y, z) + 9) * (s.clear ? 0.25 : s.role == Role.STORE ? 0.4 : 1) * (spare < n ? 2.5 : 1);
            if (best == null || d < bestD) {
                best = s;
                bestD = d;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ builders

    private void build(Net<K> net) {
        for (int i = 0; i < BUILD_LOOKS && net.idle(Kind.BUILDER) > 0 && net.sites > 0; i++) {
            if (!build(net, null, 1) && net.groups.isEmpty()) return;
        }
    }

    /** Looks at a few groups of sites, in turn, and sends a builder (this one, or the nearest at rest) to the first that can be done. */
    private boolean build(Net<K> net, Drone<K> d, int looks) {
        for (int i = 0; i < looks && !net.groups.isEmpty(); i++) {
            int at = Math.floorMod(net.group++, net.groups.size());
            Group<K> g = net.groups.get(at);
            while (!g.sites.isEmpty() && g.sites.peek().gone) {
                g.sites.poll();
                if (g.dead > 0) g.dead--;
            }
            if (g.sites.isEmpty()) {
                net.groups.remove(at);
                net.byItem.remove(g.item);
                net.group = at;
                continue;
            }
            if (!g.dry && build(net, g, d)) return true;
        }
        return false;
    }

    private boolean build(Net<K> net, Group<K> g, Drone<K> d) {
        Site<K> first = null;
        for (int i = 0; i < 4 && first == null && !g.sites.isEmpty(); i++) {
            Site<K> s = g.sites.peek();
            if (s.gone) {
                g.sites.poll();
                continue;
            }
            g.sites.poll();
            if (hands.ready(s)) {
                first = s;
            } else {
                s.notBefore = now + RETRY;
                enqueue(s, false);
            }
        }
        if (first == null) return false;
        int lift = g.item == null ? Integer.MAX_VALUE : Math.max(first.count, Math.min(crate(net), hands.stack(g.item)));
        Spot<K> from = null;
        if (g.item != null) {
            from = source(net, g.item, null, first.count, lift, first.x, first.y, first.z);
            if (from == null) {
                g.sites.addFirst(first);
                g.dry = true;
                return false;
            }
            lift = Math.min(lift, from.spare(g.item));
        } else if (first.task == Task.REMOVE) {
            net.noStore = !storing(net);
            if (net.noStore) {
                g.sites.addLast(first);
                return false;
            }
        }
        if (d == null) {
            Tower<K> t = from != null ? ready(net, Kind.BUILDER, from.x, from.y, from.z) : ready(net, Kind.BUILDER, first.x, first.y, first.z);
            d = t == null ? null : start(t, Kind.BUILDER);
            if (d == null) {
                g.sites.addFirst(first);
                return false;
            }
        }
        d.sites.clear();
        d.sites.add(first);
        first.taken = true;
        int n = first.count;
        while (d.sites.size() < STOPS && !g.sites.isEmpty()) {
            Site<K> s = g.sites.peek();
            if (s.gone) {
                g.sites.poll();
                continue;
            }
            double dx = s.x - first.x, dy = s.y - first.y, dz = s.z - first.z;
            if (n + s.count > lift || dx * dx + dy * dy + dz * dz > TRIP * TRIP || !hands.ready(s)) break;
            g.sites.poll();
            s.taken = true;
            d.sites.add(s);
            n += s.count;
        }
        d.tries = 0;
        if (from == null) {
            onward(d);
            return true;
        }
        d.from = from;
        d.item = g.item;
        d.promised = n;
        book(from.leaving, g.item, n);
        fly(d, from.x, from.y, from.z, Act.FETCH, CHEST_TICKS);
        return true;
    }

    private boolean storing(Net<K> net) {
        for (Spot<K> s : net.stores) if (s.awake && s.free > 0) return true;
        return false;
    }

    /** To the next site on its list, or done. */
    private void onward(Drone<K> d) {
        while (!d.sites.isEmpty() && d.sites.peek().gone) d.sites.poll();
        Site<K> s = d.sites.peek();
        if (s == null) settle(d);
        else fly(d, s.x, s.y, s.z, Act.WORK, WORK_TICKS);
    }

    private void work(Drone<K> d) {
        Site<K> s = d.sites.poll();
        if (s == null || s.gone) {
            onward(d);
            return;
        }
        Load<K> l = null;
        if (s.item != null) {
            for (Load<K> x : d.cargo) if (x.item.equals(s.item)) l = x;
            if (l == null || l.n < s.count) {
                release(s, 0);
                onward(d);
                return;
            }
        }
        int crate = crate(d);
        Done done = hands.work(s, Math.max(1, crate - d.carried()), d::load);
        switch (done) {
            case DONE -> {
                if (l != null) {
                    l.n -= s.count;
                    if (l.n <= 0) d.cargo.remove(l);
                }
                s.taken = false;
                removeSite(s);
            }
            case GONE -> {
                s.taken = false;
                removeSite(s);
            }
            case MORE -> release(s, 0);
            case LATER -> {
                int wait = RETRY;
                for (int i = 0; i < s.fails && wait < LONGEST; i++) wait *= 3;
                s.fails++;
                release(s, Math.min(wait, LONGEST));
            }
        }
        // Hands full of rubble: the rest is for the next one
        if (s.item == null && d.carried() >= crate) {
            while (!d.sites.isEmpty()) release(d.sites.pollLast(), 0);
        }
        onward(d);
    }
}
