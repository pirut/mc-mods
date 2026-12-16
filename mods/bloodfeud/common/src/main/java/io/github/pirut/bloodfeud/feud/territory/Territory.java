package io.github.pirut.bloodfeud.feud.territory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Packs' ground as cells (TERRITORY.md): one chunk each, held by at most one pack, grown out from home across the land
 * the way the land allows. Pure: what a cell is comes from a {@link Ground}, how strong a pack is from its
 * {@link Claimant}; nothing here is random, and ties go to the holder, then to the lower pack id.
 */
public final class Territory {
    /** What the land is like, cell by cell; null while a cell isn't known yet (it counts as closed until it is). */
    @FunctionalInterface
    public interface Ground {
        CellInfo cell(String dimension, int cx, int cz);
    }

    /**
     * A cell: what it costs to cross (1 for open ground; more for hills, rivers, forest; {@link #CLOSED} for what
     * nobody crosses), what it gives a night, by {@code Resource} (null for nothing), and how well it suits each kind
     * of worksite, by {@code Worksite.Kind} (0 not at all, 1 typical land for it, up to 2; null for none: WORKSITES.md).
     */
    public record CellInfo(double cost, double[] gives, double[] suits) {
        public static final double CLOSED = Double.POSITIVE_INFINITY;

        public CellInfo(double cost, double[] gives) {
            this(cost, gives, null);
        }

        /** How well it suits worksites of kind {@code kind} (an index into {@code Worksite.Kind}). */
        public double suits(int kind) {
            return suits == null || kind >= suits.length ? 0 : suits[kind];
        }

        /** Open ground costs at least 1 a cell (anything less counts as 1). */
        public boolean open() {
            return cost < CLOSED && cost > 0;
        }

        public CellInfo {
            if (cost < 1 && cost > 0) cost = 1;
        }
    }

    /**
     * A pack as far as its ground goes: where its home is, how far its power carries ({@code power}, in crossing
     * cost), what it lacks (by resource, 0 to 1: the pull of cells that give it), whether it is awake (only awake
     * packs grow or give ground up; asleep ones hold theirs), and its cells (changed in place).
     */
    public record Claimant(UUID id, String dimension, int homeCx, int homeCz, double power, double[] lack,
                           boolean awake, Set<Long> cells) {
        long home() {
            return key(homeCx, homeCz);
        }
    }

    /** Cell {@code to} went from {@code loser} (null if it was free) to {@code winner} (null if it was let go). */
    public record Change(long cell, UUID loser, UUID winner) {
    }

    public static final class Settings {
        /** Most cells a pack holds. */
        public int maxCells = 400;
        /** Most cells a pack takes in one night: it grows, it doesn't jump. */
        public int growthPerNight = 4;
        /** A held cell goes over only if the newcomer's influence beats the holder's by this factor and this much. */
        public double holdFactor = 1.15, holdMargin = 1.0;
        /** How much a cell that gives what the pack lacks pulls it, at most. */
        public double pull = 1.5;
    }

    public final Settings settings = new Settings();

    public static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xffffffffL);
    }

    public static int cx(long key) {
        return (int) (key >> 32);
    }

    public static int cz(long key) {
        return (int) key;
    }

    /** Steps from a cell, diagonals too, so even ground spreads round, not in a diamond. */
    private static final int[][] STEPS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final double SQRT2 = Math.sqrt(2);

    private static long[] neighbours(long k) {
        int x = cx(k), z = cz(k);
        return new long[]{key(x + 1, z), key(x - 1, z), key(x, z + 1), key(x, z - 1)};
    }

    // ---------------------------------------------------------------- what is known of the land

    private final Map<String, Map<Long, CellInfo>> known = new HashMap<>();
    /** Bumped each time a cell becomes known in a dimension: a kept {@link Reach} is good while it hasn't moved. */
    private final Map<String, Integer> learned = new HashMap<>();
    /** Each pack's last reach, kept from night to night while its home, the known land and its power allow. */
    private final Map<UUID, Reach> kept = new HashMap<>();
    /** How much further than its power a kept reach is worked out, so small gains of power don't redo it. */
    static final double HEADROOM = 2;

    /** A cell's info, asked of the ground once and kept; null while the ground doesn't know it yet. */
    public CellInfo info(Ground ground, String dim, long k) {
        Map<Long, CellInfo> m = known.computeIfAbsent(dim, d -> new HashMap<>());
        CellInfo i = m.get(k);
        if (i != null || ground == null) return i;
        i = ground.cell(dim, cx(k), cz(k));
        if (i != null) {
            m.put(k, i);
            learned.merge(dim, 1, Integer::sum);
        }
        return i;
    }

    /** Forgets what is known of the land (it changed, or to read it again). */
    public void forget() {
        known.clear();
        learned.clear();
        kept.clear();
    }

    // ---------------------------------------------------------------- who holds what

    /** Every cell's holder, by dimension: rebuilt from the packs' own cells, so a pack that is gone holds nothing. */
    public static Map<String, Map<Long, UUID>> holders(List<Claimant> all) {
        Map<String, Map<Long, UUID>> out = new HashMap<>();
        for (Claimant c : all) {
            Map<Long, UUID> m = out.computeIfAbsent(c.dimension(), d -> new HashMap<>());
            for (long k : c.cells()) m.putIfAbsent(k, c.id()); // a cell held twice (a bad save): the first keeps it
        }
        return out;
    }

    /**
     * How far cells are from a pack's home in crossing cost, out to its power (Dijkstra over the eight steps, a
     * diagonal costing its cell's cost times the square root of 2; closed cells are walls). Open ground costs at least
     * 1 a cell, so everything within reach lies in a square of that radius round home: the land is read into arrays
     * once and the search runs on them (TERRITORY.md, AC-37).
     */
    Reach reach(Ground ground, Claimant c) {
        double need = c.power() + settings.pull;
        Reach old = kept.get(c.id());
        int version = learned.getOrDefault(c.dimension(), 0);
        if (old != null && old.homeCx() == c.homeCx() && old.homeCz() == c.homeCz() && old.limit() >= need
                && old.version() == version && old.dimension().equals(c.dimension())) {
            return old;
        }
        Reach fresh = search(ground, c, need + HEADROOM);
        // reading the land may have learned cells: the reach was worked out on what was known when it started
        kept.put(c.id(), learned.getOrDefault(c.dimension(), 0) == version ? fresh : fresh.unkept());
        return fresh;
    }

    private Reach search(Ground ground, Claimant c, double limit) {
        int r = (int) Math.ceil(limit) + 1, w = 2 * r + 1;
        double[] cost = new double[w * w];
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                CellInfo info = info(ground, c.dimension(), key(c.homeCx() + dx, c.homeCz() + dz));
                cost[(dz + r) * w + dx + r] = info == null || !info.open() ? CellInfo.CLOSED : info.cost();
            }
        }
        double[] dist = new double[w * w];
        java.util.Arrays.fill(dist, Double.POSITIVE_INFINITY);
        int start = r * w + r;
        dist[start] = 0;
        Heap heap = new Heap(w * 4);
        heap.push(0, start);
        while (heap.size > 0) {
            double d = heap.topKey();
            int at = heap.pop();
            if (d > dist[at]) continue; // a stale entry
            int x = at % w, z = at / w;
            for (int[] step : STEPS) {
                int nx = x + step[0], nz = z + step[1];
                if (nx < 0 || nz < 0 || nx >= w || nz >= w) continue;
                int n = nz * w + nx;
                if (cost[n] == CellInfo.CLOSED) continue;
                boolean diagonal = step[0] != 0 && step[1] != 0;
                // a diagonal only between two open cells: nobody slips through a wall's corner
                if (diagonal && (cost[z * w + nx] == CellInfo.CLOSED || cost[nz * w + x] == CellInfo.CLOSED)) continue;
                double nd = d + cost[n] * (diagonal ? SQRT2 : 1);
                if (nd > limit || nd >= dist[n]) continue;
                dist[n] = nd;
                heap.push(nd, n);
            }
        }
        return new Reach(c.homeCx() - r, c.homeCz() - r, w, dist, c.homeCx(), c.homeCz(), limit, c.dimension(),
                learned.getOrDefault(c.dimension(), 0));
    }

    /** Distances from home over a square of cells round it, and what they were worked out for. */
    record Reach(int x0, int z0, int w, double[] dist, int homeCx, int homeCz, double limit, String dimension, int version) {
        /** One never to be reused. */
        Reach unkept() {
            return new Reach(x0, z0, w, dist, homeCx, homeCz, limit, dimension, -1);
        }

        double get(long k) {
            int x = cx(k) - x0, z = cz(k) - z0;
            if (x < 0 || z < 0 || x >= w || z >= w) return Double.POSITIVE_INFINITY;
            return dist[z * w + x];
        }
    }

    /** A binary heap of cell indices by distance, kept in plain arrays. */
    private static final class Heap {
        double[] keys;
        int[] vals;
        int size;

        Heap(int cap) {
            keys = new double[cap];
            vals = new int[cap];
        }

        void push(double k, int v) {
            if (size == keys.length) {
                keys = java.util.Arrays.copyOf(keys, size * 2);
                vals = java.util.Arrays.copyOf(vals, size * 2);
            }
            int i = size++;
            while (i > 0) {
                int parent = (i - 1) >> 1;
                if (keys[parent] < k || keys[parent] == k && vals[parent] <= v) break;
                keys[i] = keys[parent];
                vals[i] = vals[parent];
                i = parent;
            }
            keys[i] = k;
            vals[i] = v;
        }

        double topKey() {
            return keys[0];
        }

        int pop() {
            int top = vals[0];
            double k = keys[--size];
            int v = vals[size];
            int i = 0;
            while (true) {
                int l = 2 * i + 1, rr = l + 1, m = i;
                double mk = k;
                int mv = v;
                if (l < size && (keys[l] < mk || keys[l] == mk && vals[l] < mv)) {
                    m = l;
                    mk = keys[l];
                    mv = vals[l];
                }
                if (rr < size && (keys[rr] < mk || keys[rr] == mk && vals[rr] < mv)) m = rr;
                if (m == i) break;
                keys[i] = keys[m];
                vals[i] = vals[m];
                i = m;
            }
            keys[i] = k;
            vals[i] = v;
            return top;
        }
    }

    /** A pack's influence on a cell: its power less the cost of getting there, plus the pull of what the cell gives. */
    double influence(Ground ground, Claimant c, Reach reach, long k) {
        double d = reach.get(k);
        if (d == Double.POSITIVE_INFINITY) return Double.NEGATIVE_INFINITY;
        CellInfo info = info(ground, c.dimension(), k);
        double pull = 0;
        if (info != null && info.gives() != null && c.lack() != null) {
            double sum = 0;
            for (int i = 0; i < Math.min(info.gives().length, c.lack().length); i++) sum += info.gives()[i] * c.lack()[i];
            pull = settings.pull * Math.min(1, sum);
        }
        return c.power() - d + pull;
    }

    // ---------------------------------------------------------------- a night

    /**
     * One night for every pack: awake packs give up what they can no longer hold or reach and take a few cells next
     * to their ground where their influence is the highest (beating a holder's by the margin); a pack always holds its
     * home. Returns what changed hands, in order.
     */
    public List<Change> night(Ground ground, List<Claimant> all) {
        return night(ground, all, settings.growthPerNight);
    }

    /** The same, with each awake pack taking up to {@code growth} cells (a new pack settling in takes more at once). */
    public List<Change> night(Ground ground, List<Claimant> all, int growth) {
        Set<UUID> alive = new HashSet<>();
        for (Claimant c : all) alive.add(c.id());
        kept.keySet().retainAll(alive);
        List<Claimant> packs = new ArrayList<>(all);
        packs.sort(Comparator.comparing(Claimant::id));
        Map<UUID, Claimant> byId = new HashMap<>();
        for (Claimant c : packs) byId.put(c.id(), c);
        Map<String, Map<Long, UUID>> holders = holders(packs);
        List<Change> changes = new ArrayList<>();
        Map<UUID, Reach> reaches = new HashMap<>();

        // 1. home: a pack lives there, it holds it
        for (Claimant c : packs) {
            if (!c.awake()) continue;
            Map<Long, UUID> h = holders.get(c.dimension());
            long home = c.home();
            UUID holder = h.get(home);
            if (c.id().equals(holder)) continue;
            if (holder != null) take(byId.get(holder), home, changes, c.id());
            c.cells().add(home);
            h.put(home, c.id());
            if (holder == null) changes.add(new Change(home, null, c.id()));
        }
        // 2. give up what it can no longer reach, and what is cut off from home
        for (Claimant c : packs) {
            if (!c.awake()) continue;
            Reach dist = reaches.computeIfAbsent(c.id(), id -> reach(ground, c));
            Map<Long, UUID> h = holders.get(c.dimension());
            for (long k : sorted(c.cells())) {
                if (k == c.home() || influence(ground, c, dist, k) > 0) continue;
                c.cells().remove(k);
                h.remove(k);
                changes.add(new Change(k, c.id(), null));
            }
            cutOff(c, h, changes);
        }
        // 3. what each awake pack would take: cells next to its ground, its influence first
        Map<Long, List<Object[]>> bids = new HashMap<>(); // cell -> {claimant, influence}
        for (Claimant c : packs) {
            if (!c.awake()) continue;
            int room = settings.maxCells - c.cells().size();
            if (room <= 0) continue;
            Reach dist = reaches.get(c.id());
            Map<Long, UUID> h = holders.get(c.dimension());
            Set<Long> seen = new HashSet<>();
            List<long[]> wants = new ArrayList<>(); // {cell, influence bits}
            for (long k : sorted(c.cells())) {
                for (long n : neighbours(k)) {
                    if (c.cells().contains(n) || !seen.add(n)) continue;
                    double inf = influence(ground, c, dist, n);
                    if (!(inf > 0)) continue;
                    UUID holder = h.get(n);
                    if (holder != null) {
                        Claimant other = byId.get(holder);
                        if (other != null) {
                            if (n == other.home()) continue; // nobody takes a pack's home by growing
                            double theirs = influence(ground, other, reaches.computeIfAbsent(holder, id -> reach(ground, other)), n);
                            if (!(inf > Math.max(theirs * settings.holdFactor, theirs + settings.holdMargin))) continue;
                        }
                    }
                    wants.add(new long[]{n, Double.doubleToLongBits(inf)});
                }
            }
            wants.sort(Comparator.comparingDouble((long[] w) -> -Double.longBitsToDouble(w[1])).thenComparingLong(w -> w[0]));
            for (int i = 0; i < Math.min(Math.min(room, growth), wants.size()); i++) {
                bids.computeIfAbsent(wants.get(i)[0], k -> new ArrayList<>()).add(new Object[]{c, Double.longBitsToDouble(wants.get(i)[1])});
            }
        }
        // 4. each cell to its highest bid
        List<Long> cells = new ArrayList<>(bids.keySet());
        cells.sort(Long::compare);
        Set<UUID> lost = new HashSet<>();
        for (long k : cells) {
            List<Object[]> bs = bids.get(k);
            bs.sort(Comparator.comparingDouble((Object[] b) -> -(double) b[1]).thenComparing(b -> ((Claimant) b[0]).id()));
            Claimant winner = (Claimant) bs.get(0)[0];
            Map<Long, UUID> h = holders.get(winner.dimension());
            UUID holder = h.get(k);
            if (holder != null && byId.containsKey(holder)) {
                take(byId.get(holder), k, changes, winner.id());
                lost.add(holder);
            } else {
                changes.add(new Change(k, null, winner.id()));
            }
            winner.cells().add(k);
            h.put(k, winner.id());
        }
        // 5. a pack that lost ground may have lost the way home from some of the rest
        for (UUID id : sortedIds(lost)) {
            Claimant c = byId.get(id);
            cutOff(c, holders.get(c.dimension()), changes);
        }
        return changes;
    }

    private static void take(Claimant from, long k, List<Change> changes, UUID to) {
        from.cells().remove(k);
        changes.add(new Change(k, from.id(), to));
    }

    /** Lets go of the cells no longer joined to home through the pack's own cells. */
    private static void cutOff(Claimant c, Map<Long, UUID> holders, List<Change> changes) {
        if (c.cells().isEmpty()) return;
        Set<Long> joined = new HashSet<>();
        ArrayDeque<Long> todo = new ArrayDeque<>();
        if (c.cells().contains(c.home())) {
            joined.add(c.home());
            todo.add(c.home());
        }
        while (!todo.isEmpty()) {
            for (long n : neighbours(todo.poll())) {
                if (c.cells().contains(n) && joined.add(n)) todo.add(n);
            }
        }
        for (long k : sorted(c.cells())) {
            if (joined.contains(k)) continue;
            c.cells().remove(k);
            if (holders != null && c.id().equals(holders.get(k))) holders.remove(k);
            changes.add(new Change(k, c.id(), null));
        }
    }

    /**
     * After a raid won: the winner takes up to {@code n} of the loser's cells that touch its own ground, the nearest
     * to its home first. Nothing if their grounds don't touch. Returns what changed hands.
     */
    public List<Change> conquer(Claimant winner, Claimant loser, int n) {
        List<Change> changes = new ArrayList<>();
        if (!winner.dimension().equals(loser.dimension()) || n <= 0) return changes;
        List<Long> border = new ArrayList<>();
        for (long k : sorted(loser.cells())) {
            if (k == loser.home()) continue;
            for (long nb : neighbours(k)) {
                if (winner.cells().contains(nb)) {
                    border.add(k);
                    break;
                }
            }
        }
        border.sort(Comparator.comparingDouble((Long k) -> sq(cx(k) - winner.homeCx()) + sq(cz(k) - winner.homeCz())).thenComparingLong(k -> k));
        for (int i = 0; i < Math.min(n, border.size()) && winner.cells().size() < settings.maxCells; i++) {
            long k = border.get(i);
            loser.cells().remove(k);
            winner.cells().add(k);
            changes.add(new Change(k, loser.id(), winner.id()));
        }
        cutOff(loser, null, changes);
        return changes;
    }

    private static double sq(double v) {
        return v * v;
    }

    private static List<Long> sorted(Set<Long> s) {
        List<Long> l = new ArrayList<>(s);
        l.sort(Long::compare);
        return l;
    }

    private static List<UUID> sortedIds(Set<UUID> s) {
        List<UUID> l = new ArrayList<>(s);
        l.sort(Comparator.naturalOrder());
        return l;
    }

    // ---------------------------------------------------------------- measuring a shape

    /** Edges between a held cell and one that isn't (the border's length, in cell sides). */
    public static int perimeter(Set<Long> cells) {
        int p = 0;
        for (long k : cells) for (long n : neighbours(k)) if (!cells.contains(n)) p++;
        return p;
    }

    /**
     * How far a shape is from round: its border against a circle's of the same area (1 for a disc; more for
     * ragged or stretched shapes). On a grid a filled disc comes out near 4/pi.
     */
    public static double irregularity(Set<Long> cells) {
        if (cells.isEmpty()) return 0;
        return perimeter(cells) / (2 * Math.sqrt(Math.PI * cells.size()));
    }

    // ---------------------------------------------------------------- routes (TRADE.md)

    /** Land not read yet costs this much to cross on a route: middling ground, neither open nor closed. */
    public static final double UNKNOWN_ROUTE_COST = 1.5;

    /**
     * The cheapest way over the land from one chunk to another (A* over the eight steps, by the same crossing cost as
     * territory; land not read yet costs {@link #UNKNOWN_ROUTE_COST}; closed land is a wall), as the chunks walked in
     * order, both ends included. A straight line when no way is found within {@code maxCells} chunks looked at.
     */
    public long[] route(Ground ground, String dim, long from, long to, int maxCells) {
        if (from == to) return new long[]{from};
        int tx = cx(to), tz = cz(to);
        Map<Long, Double> best = new HashMap<>();
        Map<Long, Long> came = new HashMap<>();
        java.util.PriorityQueue<RouteNode> open = new java.util.PriorityQueue<>(java.util.Comparator.comparingDouble(RouteNode::f)
                .thenComparingLong(RouteNode::k));
        best.put(from, 0.0);
        open.add(new RouteNode(from, Math.hypot(cx(from) - tx, cz(from) - tz), 0));
        int looked = 0;
        while (!open.isEmpty() && looked < maxCells) {
            RouteNode e = open.poll();
            long k = e.k();
            double g = e.g();
            if (g > best.getOrDefault(k, Double.MAX_VALUE) + 1e-9) continue;
            looked++;
            if (k == to) {
                ArrayDeque<Long> path = new ArrayDeque<>();
                for (Long c = to; c != null; c = came.get(c)) path.addFirst(c);
                long[] out = new long[path.size()];
                int i = 0;
                for (long c : path) out[i++] = c;
                return out;
            }
            int x = cx(k), z = cz(k);
            for (int[] st : STEPS) {
                long n = key(x + st[0], z + st[1]);
                CellInfo info = info(ground, dim, n);
                double cost = info == null ? UNKNOWN_ROUTE_COST : info.cost();
                if (!(cost < CellInfo.CLOSED)) continue;
                boolean diagonal = st[0] != 0 && st[1] != 0;
                if (diagonal) { // only between two open sides, as territory steps
                    CellInfo a = info(ground, dim, key(x + st[0], z)), b = info(ground, dim, key(x, z + st[1]));
                    if ((a != null && !a.open()) || (b != null && !b.open())) continue;
                }
                double ng = g + Math.max(1, cost) * (diagonal ? SQRT2 : 1);
                if (ng + 1e-9 >= best.getOrDefault(n, Double.MAX_VALUE)) continue;
                best.put(n, ng);
                came.put(n, k);
                open.add(new RouteNode(n, ng + Math.hypot(x + st[0] - tx, z + st[1] - tz), ng));
            }
        }
        // no way found in time: straight across
        int fx = cx(from), fz = cz(from), steps = Math.max(Math.abs(tx - fx), Math.abs(tz - fz));
        long[] out = new long[steps + 1];
        for (int i = 0; i <= steps; i++) {
            out[i] = key(fx + (int) Math.round((tx - fx) * (double) i / steps), fz + (int) Math.round((tz - fz) * (double) i / steps));
        }
        return out;
    }

    private record RouteNode(long k, double f, double g) {
    }

    /** How long a route is in blocks, chunk middle to chunk middle. */
    public static double routeLength(long[] route) {
        double d = 0;
        for (int i = 1; i < route.length; i++) d += 16 * Math.hypot(cx(route[i]) - cx(route[i - 1]), cz(route[i]) - cz(route[i - 1]));
        return d;
    }
}
