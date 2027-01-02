package io.github.pirut.clamorworks.core.rail;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The track of a game, made of rail blocks. Worlds are told apart by a number, {@code w}; what leaves it out means the first.
 *
 * <ul>
 * <li>A {@link Cell} is one rail block. It is joined to the cells beside it that it leads to, or that lead to it if it can bend that way:
 *     a flat plain rail with three or four rails coming up to it is a junction, whatever shape it has right now.
 * <li>A {@link Piece} is a stretch of cells without a choice, or one junction. Routes are found on pieces.
 * <li>A {@link Section} is all the pieces one can get to without passing a signal. One train at a time may be in it.
 * <li>A portal that leads to another one is two cells more, {@link #join}ed to each other: the near half of this portal and the near half of that one. So
 *     to trains, signals and routes a way through portals is track like any other.
 * </ul>
 *
 * <p>Change it with put, remove, signal and station, then call {@link #settle()}: only what is around the changes is put together again.
 * Sides count 0 north (-z), 1 east (+x), 2 south (+z), 3 west (-x). Lengths are in {@link #BLOCK}ths of a block. Not thread-safe.
 */
public final class RailGraph {
    public static final long BLOCK = 1_000_000, CURVE = 785_398, SLOPE = 1_414_214, HALF = BLOCK / 2;
    public static final int PLAIN = 1, CHAIN = 2;

    /** Shapes, in the order the game lists them. */
    public static final int NS = 0, EW = 1, UP_E = 2, UP_W = 3, UP_N = 4, UP_S = 5, SE = 6, SW = 7, NW = 8, NE = 9;
    private static final int[] SIDES = {0b0101, 0b1010, 0b1010, 0b1010, 0b0101, 0b0101, 0b0110, 0b1100, 0b1001, 0b0011};
    private static final int[] UPHILL = {-1, -1, 1, 3, 0, 2, -1, -1, -1, -1};
    static final int[] DX = {0, 1, 0, -1}, DZ = {-1, 0, 1, 0};

    /** One rail block, or the half of a portal that is before its middle. */
    public static final class Cell {
        public final int w, x, y, z;
        /** For a portal: the side its rail is on, and the one that leads on to {@link #twin}. Which that is says nothing about where anything lies. -1 for a rail. */
        int mouth = -1, gate = -1;
        Cell twin;
        int shape;
        boolean bendy;
        /** High-speed rail. */
        boolean fast;
        /** Sides it leads to. Bits stay when a train bends it another way, or two bendy rails side by side would lose each other. */
        int points;
        final Cell[] link = new Cell[4];
        /** The signal a train meets that comes in moving towards a side; null for none at all. */
        Signal[] posts;
        List<Station> stations;
        Piece piece;
        int at;
        boolean gone;
        /** The one train whose track this is part of, and how many times over. */
        Train user;
        int uses;
        /** Where on that train's own way the last use ends. */
        long lastEnd;

        private Cell(int w, int x, int y, int z) {
            this.w = w;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /** The side from which this portal is entered; -1 for a rail. */
        public int mouth() {
            return mouth;
        }

        /** The half of the other portal that this one leads to; null for a rail. */
        public Cell twin() {
            return twin;
        }

        /** Whether it leads, or has led, to a side on its own height. */
        public boolean leads(int side) {
            return (points >> side & 1) != 0 && UPHILL[shape] != side;
        }

        public int shape() {
            return shape;
        }

        public boolean bendy() {
            return bendy;
        }

        public boolean fast() {
            return fast;
        }

        public boolean junction() {
            return piece != null && piece.junction;
        }

        public Train user() {
            return user;
        }

        /** The cell it is joined to on a side, or null. */
        public Cell link(int side) {
            return link[side];
        }

        int rise(int side) {
            return UPHILL[shape] == side ? 1 : 0;
        }

        boolean canBend() {
            return bendy && UPHILL[shape] < 0;
        }

        int links() {
            int n = 0;
            for (Cell c : link) if (c != null) n++;
            return n;
        }

        /** The kind of signal a train meets that comes in moving towards a side; 0 for none. */
        int signal(int towards) {
            return posts == null || posts[towards] == null ? 0 : posts[towards].kind;
        }

        /** Whether that signal is held at red from outside. */
        boolean shut(int towards) {
            return posts != null && posts[towards] != null && posts[towards].shut;
        }

        /** Whether it can be passed from one side to another. */
        boolean passes(int in, int out) {
            return in != out && (canBend() || SIDES[shape] == (1 << in | 1 << out));
        }

        /** The side a train comes out of that came in by {@code in}, where there is no choice: another rail if there is one, else the way it points. */
        int through(int in) {
            int out = -1;
            for (int s = 0; s < 4; s++) if (s != in && link[s] != null) out = s;
            if (out >= 0) return out;
            int rest = SIDES[shape] & ~(1 << in);
            return Integer.bitCount(rest) == 1 ? Integer.numberOfTrailingZeros(rest) : in + 2 & 3;
        }

        /** How long the way from one side to another is. */
        long length(int in, int out) {
            return mouth >= 0 ? HALF : (in ^ out) != 2 ? CURVE : UPHILL[shape] >= 0 ? SLOPE : BLOCK;
        }

        /** 0 level, 1 up, 2 down. */
        int climb(int in, int out) {
            int up = UPHILL[shape];
            return up < 0 ? 0 : up == out ? 1 : 2;
        }

        @Override
        public String toString() {
            return (w == 0 ? "" : w + ":") + x + "," + y + "," + z + (mouth < 0 ? "" : "(" + mouth + ")");
        }
    }

    /** A stretch of cells without a choice (its ends are 0 and 1), or one junction (its ends are its sides). */
    static final class Piece {
        boolean junction, dead;
        Cell[] cells;
        /** For a stretch: the side of each cell that leads back to end 0, and on to end 1. */
        byte[] back, fore;
        /** Length from end 0 to the start of a cell; one more entry than cells. */
        long[] starts;
        final Piece[] next = new Piece[4];
        final int[] nextEnd = new int[4];
        /** The signal a train meets that leaves by an end. */
        final int[] signal = new int[4];
        /** No way out here for trains that drive themselves: the only signal shows the other way. */
        final boolean[] closed = new boolean[4];
        List<Station> stations = List.of();
        Section section;
        /** Whether the next two are right: a rail may be swapped for a faster one without anything else changing. */
        private boolean graded;
        private long fast;
        private int runs;

        // For the route finder: one entry for each end a train may come in by, and the same again for ways that got clear of a jam
        int search;
        final double[] cost = new double[8];
        final long[] way = new long[8];
        final Piece[] from = new Piece[8];
        final int[] fromIn = new int[8];
        final boolean[] seen = new boolean[8], done = new boolean[8];

        long length() {
            return starts[cells.length];
        }

        long length(int in, int out) {
            return junction ? cells[0].length(in, out) : length();
        }

        /** How much of its length is high-speed rail. */
        long fast() {
            if (!graded) grade();
            return fast;
        }

        /** In how many stretches that lies. */
        int runs() {
            if (!graded) grade();
            return runs;
        }

        private void grade() {
            graded = true;
            fast = 0;
            runs = 0;
            for (int i = 0; i < cells.length; i++) {
                if (!cells[i].fast) continue;
                fast += junction ? BLOCK : starts[i + 1] - starts[i];
                if (i == 0 || !cells[i - 1].fast) runs++;
            }
        }

        /** The side of its last cell a train leaves by that goes out by an end. */
        int side(int end) {
            return junction ? end : end == 0 ? back[0] : fore[cells.length - 1];
        }

        Cell cell(int end) {
            return junction || end == 0 ? cells[0] : cells[cells.length - 1];
        }
    }

    /** What lies between signals. */
    public static final class Section {
        final List<Piece> pieces = new ArrayList<>();
        /** Trains with track in it, oldest first. */
        final List<Train> in = new ArrayList<>(2);
        /** Whether tracks meet or cross in it: no place to stand and wait. */
        boolean busy;
        /** Put together anew since: this one is only a memory. */
        boolean dead;
        /** Signals that a train passes to get in here. */
        final List<Signal> signals = new ArrayList<>(2);
        // For Traffic: how many trains it has standing here, and which if it is one
        int mark, count;
        Train one;

        public List<Train> trains() {
            return in;
        }

        /** Whether any train but this one has track in it. */
        boolean taken(Train by) {
            for (int i = 0; i < in.size(); i++) if (in.get(i) != by) return true;
            return false;
        }

        boolean has(Train t) {
            for (int i = 0; i < in.size(); i++) if (in.get(i) == t) return true;
            return false;
        }
    }

    public enum Light { RED, AMBER, GREEN }

    /** A signal post beside the track. It speaks to trains moving towards {@link #dir}. */
    public static final class Signal {
        public final int w, x, y, z;
        public int dir;
        public int kind;
        /** Forced to red from outside: redstone, a signal cable. */
        public boolean shut;
        /** The cell right behind it as a train comes in, and the way the train moves then; null while it stands beside no rail. */
        Cell cell;
        int towards;
        public Light light = Light.RED;

        Signal(int w, int x, int y, int z, int dir, int kind) {
            this.w = w;
            this.x = x;
            this.y = y;
            this.z = z;
            this.dir = dir;
            this.kind = kind;
        }

        public Cell cell() {
            return cell;
        }

        /** The section it guards, or null. */
        public Section section() {
            return cell == null || cell.piece == null ? null : cell.piece.section;
        }
    }

    /** A station post: where the front of a train that moves towards {@link #dir} stops. */
    public static final class Station {
        public final int w, x, y, z;
        public int dir;
        public String name = "";
        public int color;
        /** How many trains may be there or on their way; 0 for any number. */
        public int limit = 2;
        /** A redstone signal or a condition at the post, for the leave rule. */
        public boolean signalled;
        /** Closed from outside: no train picks it. */
        public boolean shut;
        Cell cell;
        /** Trains there or on their way, in the order they decided to. */
        final List<Train> booked = new ArrayList<>();
        /** The train that stands at it. */
        Train here;

        Station(int w, int x, int y, int z, int dir) {
            this.w = w;
            this.x = x;
            this.y = y;
            this.z = z;
            this.dir = dir;
        }

        public Cell cell() {
            return cell;
        }

        public List<Train> booked() {
            return booked;
        }

        public Train here() {
            return here;
        }

        boolean full(Train but) {
            if (limit <= 0) return false;
            int n = 0;
            for (Train t : booked) if (t != but && !t.extra) n++;
            return n >= limit;
        }
    }

    /** A place in one of the worlds. */
    record Spot(int w, int x, int y, int z) {
        int compareTo(Spot o) {
            return w != o.w ? Integer.compare(w, o.w) : x != o.x ? Integer.compare(x, o.x) : z != o.z ? Integer.compare(z, o.z) : Integer.compare(y, o.y);
        }

        @Override
        public int hashCode() {
            return ((x * 31 + z) * 31 + y) * 31 + w;
        }
    }

    /** The side of a rail a portal is on. */
    record Mouth(Spot rail, int side) {
        @Override
        public int hashCode() {
            return rail.hashCode() * 4 + side;
        }
    }

    final Map<Spot, Cell> cells = new HashMap<>();
    /** Halves of portals, by the rail that leads in and the side it does that on. */
    final Map<Mouth, Cell> gates = new LinkedHashMap<>();
    final Map<Spot, Signal> signals = new LinkedHashMap<>();
    final Map<Spot, Station> stations = new LinkedHashMap<>();
    private final Set<Spot> dirty = new LinkedHashSet<>();
    /** Pieces that lost a rail. */
    private final Set<Piece> lost = new LinkedHashSet<>();
    /** Signals whose section has been entered or left. */
    final ArrayDeque<Section> stirred = new ArrayDeque<>();
    int search;

    /** The game packs block positions the same way. */
    public static long key(int x, int y, int z) {
        return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
    }

    static int opposite(int side) {
        return side + 2 & 3;
    }

    // ------------------------------------------------------------------ building

    public Cell get(int x, int y, int z) {
        return get(0, x, y, z);
    }

    public Cell get(int w, int x, int y, int z) {
        return cells.get(new Spot(w, x, y, z));
    }

    /** What is now where a cell is, or was: a rail, or a portal entered from the same side. */
    Cell like(Cell c) {
        return c.mouth < 0 ? get(c.w, c.x, c.y, c.z) : gateAt(c.w, c.x, c.y, c.z, c.mouth);
    }

    /** The half of a portal at a place that is entered from a side, or null. */
    Cell gateAt(int w, int x, int y, int z, int mouth) {
        return gates.get(new Mouth(new Spot(w, x + DX[mouth], y, z + DZ[mouth]), opposite(mouth)));
    }

    public Collection<Cell> cells() {
        return cells.values();
    }

    public int size() {
        return cells.size();
    }

    /** A rail as it stands in the world. */
    public boolean put(int x, int y, int z, int shape, boolean bendy) {
        return put(0, x, y, z, shape, bendy, false);
    }

    public boolean put(int x, int y, int z, int shape, boolean bendy, boolean fast) {
        return put(0, x, y, z, shape, bendy, fast);
    }

    /**
     * A rail as it stands in the world.
     *
     * @param bendy it can be a curve, and so a junction
     * @param fast  high-speed rail
     * @return true if that was news
     */
    public boolean put(int w, int x, int y, int z, int shape, boolean bendy, boolean fast) {
        Spot k = new Spot(w, x, y, z);
        Cell c = cells.get(k);
        boolean swapped = c != null && c.fast != fast;
        if (swapped) {
            // Nothing leads anywhere else by that: trains and their ways stay as they are
            c.fast = fast;
            if (c.piece != null) c.piece.graded = false;
        }
        if (c != null && c.shape == shape && c.bendy == bendy) return swapped;
        if (c == null) {
            c = new Cell(w, x, y, z);
            cells.put(k, c);
        }
        c.shape = shape;
        c.bendy = bendy;
        c.fast = fast;
        c.points = SIDES[shape];
        dirty.add(k);
        return true;
    }

    public boolean remove(int x, int y, int z) {
        return remove(0, x, y, z);
    }

    public boolean remove(int w, int x, int y, int z) {
        Spot k = new Spot(w, x, y, z);
        Cell c = cells.remove(k);
        if (c == null) return false;
        c.gone = true;
        if (c.piece != null) lost.add(c.piece);
        dirty.add(k);
        return true;
    }

    /**
     * A rail that leads into a portal goes on at another rail that leads into the portal this one is linked to. Both may lie in any world and look any way.
     * The rails need not be there yet.
     *
     * @param sideA the side of the first rail its portal is on
     * @return true if that was news
     */
    public boolean join(int wA, int xA, int yA, int zA, int sideA, int wB, int xB, int yB, int zB, int sideB) {
        Mouth a = new Mouth(new Spot(wA, xA, yA, zA), sideA), b = new Mouth(new Spot(wB, xB, yB, zB), sideB);
        Cell was = gates.get(a);
        if (a.equals(b) || was != null && was.twin == gates.get(b)) return false;
        unjoin(a);
        unjoin(b);
        // Joined again after a while, in whatever order, they have to come out the same: trains may stand in them
        int order = a.rail.compareTo(b.rail);
        if (order > 0 || order == 0 && sideA > sideB) {
            Mouth m = a;
            a = b;
            b = m;
        }
        // The sides the halves meet by: each other's opposites, as everywhere, and not the ones their rails are on
        int on = a.side != b.side ? a.side : a.side + 1 & 3;
        Cell first = gate(a, on), second = gate(b, opposite(on));
        first.twin = second;
        second.twin = first;
        return true;
    }

    private Cell gate(Mouth m, int on) {
        Cell c = new Cell(m.rail.w, m.rail.x + DX[m.side], m.rail.y, m.rail.z + DZ[m.side]);
        c.mouth = opposite(m.side);
        c.gate = on;
        int want = 1 << c.mouth | 1 << on;
        for (int s = 0; s < SIDES.length; s++) if (SIDES[s] == want && UPHILL[s] < 0) c.shape = s;
        c.points = want;
        gates.put(m, c);
        dirty.add(m.rail);
        return c;
    }

    /** The portal on a side of a rail leads nowhere any more. */
    public boolean unjoin(int w, int x, int y, int z, int side) {
        return unjoin(new Mouth(new Spot(w, x, y, z), side));
    }

    private boolean unjoin(Mouth m) {
        Cell c = gates.get(m);
        if (c == null) return false;
        for (Cell g : new Cell[] {c, c.twin}) {
            Mouth of = mouth(g);
            gates.remove(of);
            g.gone = true;
            if (g.piece != null) lost.add(g.piece);
            dirty.add(of.rail);
        }
        return true;
    }

    private static Mouth mouth(Cell gate) {
        return new Mouth(new Spot(gate.w, gate.x + DX[gate.mouth], gate.y, gate.z + DZ[gate.mouth]), opposite(gate.mouth));
    }

    /** One and the same of the two halves that are joined. */
    Cell first(Cell gate) {
        Cell o = gate.twin;
        int order = mouth(gate).rail.compareTo(mouth(o).rail);
        return order < 0 || order == 0 && gate.mouth < o.mouth ? gate : o;
    }

    /** Both halves of every portal that leads somewhere. */
    public Collection<Cell> gates() {
        return gates.values();
    }

    /** The portal on a side of a rail, if it leads somewhere. */
    public Cell gate(int w, int x, int y, int z, int side) {
        return gates.isEmpty() ? null : gates.get(new Mouth(new Spot(w, x, y, z), side));
    }

    /** Forgets all rails and portals. */
    public void clear() {
        for (Cell c : List.copyOf(cells.values())) remove(c.w, c.x, c.y, c.z);
        for (Cell c : List.copyOf(gates.values())) unjoin(mouth(c));
    }

    /**
     * Stands in for a rail that is missing under a train, as it would have to lie there. It is no part of the track.
     *
     * @param mouth for a portal the side it is entered from, else -1
     */
    static Cell missing(int w, int x, int y, int z, int in, int out, int climb, int mouth) {
        Cell c = new Cell(w, x, y, z);
        c.gone = true;
        c.mouth = mouth;
        c.gate = mouth < 0 ? -1 : in == mouth ? out : in;
        int want = 1 << in | 1 << out;
        for (int s = 0; s < SIDES.length; s++) {
            int up = UPHILL[s];
            if (SIDES[s] == want && (climb == 0 ? up < 0 : climb == 1 ? up == out : up == in)) c.shape = s;
        }
        c.points = SIDES[c.shape];
        return c;
    }

    /** A junction was set to join two sides. Returns the shape it has now, or -1 if it had that already or can't. */
    int bend(Cell c, int a, int b) {
        int want = 1 << a | 1 << b;
        if (!c.canBend() || SIDES[c.shape] == want) return -1;
        for (int s = 0; s < SIDES.length; s++) {
            if (SIDES[s] != want || UPHILL[s] >= 0) continue;
            c.shape = s;
            c.points |= want;
            return s;
        }
        return -1;
    }

    /** For loading: brings back sides a rail led to before trains bent it. */
    void addPoints(Cell c, int points) {
        if ((points & ~c.points) == 0 || !c.canBend()) return;
        c.points |= points;
        dirty.add(new Spot(c.w, c.x, c.y, c.z));
    }

    /** Whether a rail of this shape leads to a side on its own height. */
    public static boolean leads(int shape, int side) {
        return (SIDES[shape] >> side & 1) != 0 && UPHILL[shape] != side;
    }

    /** Adds a signal post, or changes the one there. {@code dir}: the way the trains move that it speaks to. */
    public Signal signal(int x, int y, int z, int dir, int kind) {
        return signal(0, x, y, z, dir, kind);
    }

    public Signal signal(int w, int x, int y, int z, int dir, int kind) {
        Spot at = new Spot(w, x, y, z);
        Signal s = signals.get(at);
        if (s != null && s.dir == dir && s.kind == kind) return s;
        if (s == null) signals.put(at, s = new Signal(w, x, y, z, dir, kind));
        s.dir = dir;
        s.kind = kind;
        touchAround(at);
        return s;
    }

    public Signal signalAt(int x, int y, int z) {
        return signalAt(0, x, y, z);
    }

    public Signal signalAt(int w, int x, int y, int z) {
        return signals.get(new Spot(w, x, y, z));
    }

    public void removeSignal(int x, int y, int z) {
        removeSignal(0, x, y, z);
    }

    public void removeSignal(int w, int x, int y, int z) {
        Spot at = new Spot(w, x, y, z);
        Signal s = signals.remove(at);
        if (s == null) return;
        detach(s);
        touchAround(at);
    }

    public Collection<Signal> signals() {
        return signals.values();
    }

    /** Adds a station post, or turns the one there. */
    public Station station(int x, int y, int z, int dir) {
        return station(0, x, y, z, dir);
    }

    public Station station(int w, int x, int y, int z, int dir) {
        Spot at = new Spot(w, x, y, z);
        Station s = stations.get(at);
        if (s != null && s.dir == dir) return s;
        if (s == null) stations.put(at, s = new Station(w, x, y, z, dir));
        s.dir = dir;
        touchAround(at);
        return s;
    }

    public Station stationAt(int w, int x, int y, int z) {
        return stations.get(new Spot(w, x, y, z));
    }

    /** The caller sees to the trains that are on their way there: see {@link RailNet#removeStation}. */
    Station removeStation(int w, int x, int y, int z) {
        Spot at = new Spot(w, x, y, z);
        Station s = stations.remove(at);
        if (s == null) return null;
        detach(s);
        touchAround(at);
        return s;
    }

    public Collection<Station> stations() {
        return stations.values();
    }

    private void touchAround(Spot at) {
        for (int d = 0; d < 4; d++) for (int dy = -1; dy <= 1; dy++) dirty.add(new Spot(at.w, at.x + DX[d], at.y + dy, at.z + DZ[d]));
    }

    // ------------------------------------------------------------------ joining cells

    /** The cell on a side whose track meets this one's at the same height, or null. */
    private Cell beside(Cell c, int side) {
        if (c.mouth >= 0 && side != c.mouth) return side == c.gate ? c.twin : null;
        int x = c.x + DX[side], y = c.y + c.rise(side), z = c.z + DZ[side], back = opposite(side);
        // A portal stands on the height of the rail that leads in
        Cell n = c.mouth >= 0 || gates.isEmpty() || c.rise(side) > 0 ? null : gates.get(new Mouth(new Spot(c.w, c.x, c.y, c.z), side));
        if (n != null) return n;
        n = get(c.w, x, y, z);
        if (n != null && n.rise(back) == 0) return n;
        if (c.mouth >= 0) return null;
        n = get(c.w, x, y - 1, z);
        return n != null && n.rise(back) == 1 ? n : null;
    }

    private void link(Cell c) {
        for (int s = 0; s < 4; s++) {
            Cell n = beside(c, s);
            // Two rails right above each other may both reach for one: only one of them gets it
            if (n != null && beside(n, opposite(s)) != c) n = null;
            if (n != null) {
                boolean to = (c.points >> s & 1) != 0, back = (n.points >> opposite(s) & 1) != 0;
                if (!to && !back || !to && !c.canBend() || !back && !n.canBend()) n = null;
            }
            c.link[s] = n;
        }
    }

    // ------------------------------------------------------------------ posts

    /**
     * The rail a post stands beside: first the one on the driver's left (so the post is at the driver's right hand), then the other side;
     * level with it, one lower, one higher.
     */
    private Cell railOf(int w, int x, int y, int z, int dir) {
        for (int side : new int[] {dir + 3 & 3, dir + 1 & 3}) {
            for (int dy : new int[] {0, -1, 1}) {
                Cell c = get(w, x + DX[side], y + dy, z + DZ[side]);
                if (c != null && (c.link[dir] != null || c.link[opposite(dir)] != null || (c.points >> dir & 1) != 0)) return c;
            }
        }
        return null;
    }

    private static void detach(Signal s) {
        if (s.cell != null && s.cell.posts != null && s.cell.posts[s.towards] == s) s.cell.posts[s.towards] = null;
        s.cell = null;
    }

    private static void detach(Station s) {
        if (s.cell != null && s.cell.stations != null) {
            s.cell.stations.remove(s);
            if (s.cell.stations.isEmpty()) s.cell.stations = null;
        }
        s.cell = null;
    }

    private void attach(Signal s) {
        Cell c = railOf(s.w, s.x, s.y, s.z, s.dir), at = null;
        if (c != null) {
            // Trains stop before the rail the post stands at; on a bend that they leave its way, before the next one
            if (c.link[opposite(s.dir)] != null) at = c;
            else if (c.link[s.dir] != null) at = c.link[s.dir];
        }
        if (at != null && at.signal(s.dir) != 0) at = null;
        s.cell = at;
        s.towards = s.dir;
        if (at == null) return;
        if (at.posts == null) at.posts = new Signal[4];
        at.posts[s.dir] = s;
    }

    private void attach(Station s) {
        s.cell = railOf(s.w, s.x, s.y, s.z, s.dir);
        if (s.cell == null) return;
        if (s.cell.stations == null) s.cell.stations = new ArrayList<>(1);
        s.cell.stations.add(s);
    }

    // ------------------------------------------------------------------ pieces and sections

    /** Puts together what changed since last time. Returns true if anything did: trains then have to look at their track again. */
    public boolean settle() {
        if (dirty.isEmpty()) return false;
        Set<Cell> near = new LinkedHashSet<>();
        Set<Signal> posts = new LinkedHashSet<>();
        Set<Station> stops = new LinkedHashSet<>();
        for (Spot k : dirty) {
            int w = k.w, x = k.x, y = k.y, z = k.z;
            for (int dy = -1; dy <= 1; dy++) {
                Cell c = get(w, x, y + dy, z);
                if (c != null) near.add(c);
            }
            for (int d = 0; d < 4; d++) {
                for (int dy = -1; dy <= 1; dy++) {
                    Cell n = get(w, x + DX[d], y + dy, z + DZ[d]);
                    if (n != null) near.add(n);
                }
                Cell g = gates.isEmpty() ? null : gates.get(new Mouth(k, d));
                if (g == null) continue;
                near.add(g);
                near.add(g.twin);
            }
            posts(w, x, y, z, posts, stops);
        }
        dirty.clear();
        // Their links as they were lead to pieces that have to go too
        Set<Piece> old = new LinkedHashSet<>(lost);
        lost.clear();
        for (Cell c : near) kill(c, old);
        for (Cell c : near) link(c);
        if (!signals.isEmpty() || !stations.isEmpty()) {
            for (Cell c : near) posts(c.w, c.x, c.y, c.z, posts, stops);
            Set<Cell> more = new LinkedHashSet<>();
            for (Signal s : posts) {
                if (s.cell != null) edge(s, more);
                detach(s);
            }
            for (Signal s : posts) {
                attach(s);
                if (s.cell != null) edge(s, more);
            }
            for (Station s : stops) {
                if (s.cell != null) more.add(s.cell);
                detach(s);
                attach(s);
                if (s.cell != null) more.add(s.cell);
            }
            more.removeIf(c -> c.gone);
            near.addAll(more);
        }
        for (Cell c : near) kill(c, old);

        Set<Section> broken = new LinkedHashSet<>();
        Set<Piece> ends = new LinkedHashSet<>();
        for (Piece p : old) {
            p.dead = true;
            if (p.section != null) broken.add(p.section);
            for (Piece n : p.next) if (n != null && !old.contains(n)) ends.add(n);
        }
        List<Cell> loose = new ArrayList<>(near);
        for (Piece p : old) {
            for (Cell c : p.cells) {
                if (c.piece == p) c.piece = null;
                if (!c.gone) loose.add(c);
            }
        }
        List<Piece> made = new ArrayList<>();
        for (Cell c : loose) if (c.piece == null && !c.gone) made.add(build(c));
        ends.addAll(made);
        for (Piece p : ends) connect(p);
        Set<Piece> lines = new java.util.HashSet<>();
        for (Piece p : ends) oneWay(p, lines);

        List<Piece> free = new ArrayList<>(made);
        for (Section s : broken) {
            for (Piece p : s.pieces) {
                p.section = null;
                if (!p.dead) free.add(p);
            }
            s.pieces.clear();
            s.dead = true;
        }
        for (Piece p : free) if (p.section == null) flood(p);
        for (Signal s : signals.values()) {
            Section in = s.section();
            if (in != null && !in.signals.contains(s)) {
                in.signals.add(s);
                stirred.add(in);
            }
        }
        for (Section s : broken) s.signals.clear();
        return true;
    }

    /** The posts that may stand beside a rail at a place. */
    private void posts(int w, int x, int y, int z, Set<Signal> posts, Set<Station> stops) {
        if (signals.isEmpty() && stations.isEmpty()) return;
        for (int d = 0; d < 4; d++) {
            for (int dy = -1; dy <= 1; dy++) {
                Spot k = new Spot(w, x + DX[d], y + dy, z + DZ[d]);
                Signal s = signals.get(k);
                if (s != null) posts.add(s);
                Station t = stations.get(k);
                if (t != null) stops.add(t);
            }
        }
    }

    /** Cells on both sides of the line a signal stands at. */
    private static void edge(Signal s, Set<Cell> out) {
        out.add(s.cell);
        Cell before = s.cell.link[opposite(s.towards)];
        if (before != null) out.add(before);
    }

    private static void kill(Cell c, Set<Piece> out) {
        if (c.piece != null) out.add(c.piece);
        for (Cell n : c.link) if (n != null && n.piece != null) out.add(n.piece);
    }

    /** Whether a signal of either way, or a junction, parts two joined cells. */
    private static boolean parted(Cell a, int side) {
        Cell b = a.link[side];
        return a.links() > 2 || b.links() > 2 || signalled(a, side);
    }

    private static boolean signalled(Cell a, int side) {
        return a.link[side].signal(side) != 0 || a.signal(opposite(side)) != 0;
    }

    private static Piece build(Cell c) {
        Piece p = new Piece();
        if (c.links() > 2) {
            p.junction = true;
            p.cells = new Cell[] {c};
            c.piece = p;
            c.at = 0;
            p.stations = List.of();
            return p;
        }
        // Back to one end (or once round a ring), then along it to the other
        int in = c.link[0] != null ? 0 : c.link[1] != null ? 1 : c.link[2] != null ? 2 : c.link[3] != null ? 3
                : Integer.numberOfTrailingZeros(SIDES[c.shape]);
        Cell first = c;
        while (first.link[in] != null && !parted(first, in)) {
            Cell n = first.link[in];
            if (n == c) break;
            in = n.through(opposite(in));
            first = n;
        }
        List<Cell> line = new ArrayList<>();
        List<Byte> sides = new ArrayList<>();
        Cell at = first;
        for (int back = in; ; ) {
            int on = at.through(back);
            line.add(at);
            sides.add((byte) (back | on << 2));
            if (at.link[on] == null || parted(at, on) || at.link[on] == first) break;
            at = at.link[on];
            back = opposite(on);
        }
        int n = line.size();
        p.cells = line.toArray(new Cell[0]);
        p.back = new byte[n];
        p.fore = new byte[n];
        p.starts = new long[n + 1];
        for (int i = 0; i < n; i++) {
            Cell x = p.cells[i];
            x.piece = p;
            x.at = i;
            p.back[i] = (byte) (sides.get(i) & 3);
            p.fore[i] = (byte) (sides.get(i) >> 2);
            p.starts[i + 1] = p.starts[i] + x.length(p.back[i], p.fore[i]);
            if (x.stations == null) continue;
            if (p.stations.isEmpty()) p.stations = new ArrayList<>(1);
            p.stations.addAll(x.stations);
        }
        return p;
    }

    private static void connect(Piece p) {
        for (int e = 0; e < (p.junction ? 4 : 2); e++) {
            Cell c = p.cell(e);
            int side = p.side(e);
            Cell n = c.link[side];
            p.signal[e] = 0;
            p.next[e] = n == null ? null : n.piece;
            if (n == null) continue;
            p.signal[e] = n.signal(side);
            Piece q = n.piece;
            int into = opposite(side);
            if (q.junction) p.nextEnd[e] = into;
            else p.nextEnd[e] = n == q.cells[0] && q.back[0] == into && !(q == p && e == 0) ? 0 : 1;
        }
    }

    /**
     * Between two junctions all signals count together: if they all show one way, trains that drive themselves only go that way. Without signals, or
     * with some for each way, they go both ways.
     */
    private static void oneWay(Piece p, Set<Piece> done) {
        if (p.junction) {
            // Runs see to their own ends; this is for two junctions side by side
            for (int e = 0; e < 4; e++) {
                Piece q = p.next[e];
                if (q == null) p.closed[e] = false;
                else if (q.junction) p.closed[e] = p.signal[e] == 0 && q.signal[p.nextEnd[e]] != 0;
            }
            return;
        }
        if (!done.add(p)) return;
        List<Piece> line = new ArrayList<>(List.of(p));
        List<Integer> ends = new ArrayList<>(List.of(1));
        boolean[] shown = new boolean[2];
        Piece[] last = new Piece[2];
        int[] into = new int[2];
        for (int way = 1; way >= 0; way--) {
            Piece at = p;
            int e = way;
            while (at.next[e] != null && !at.next[e].junction && done.add(at.next[e])) {
                int far = 1 - at.nextEnd[e];
                at = at.next[e];
                e = far;
                line.add(at);
                ends.add(way == 1 ? e : 1 - e);
            }
            if (at.next[e] == null || !at.next[e].junction) continue;
            last[way] = at.next[e];
            into[way] = at.nextEnd[e];
            shown[1 - way] |= last[way].signal[into[way]] != 0;
        }
        for (int i = 0; i < line.size(); i++) {
            shown[1] |= line.get(i).signal[ends.get(i)] != 0;
            shown[0] |= line.get(i).signal[1 - ends.get(i)] != 0;
        }
        boolean on = shown[0] && !shown[1], back = shown[1] && !shown[0];
        for (int i = 0; i < line.size(); i++) {
            line.get(i).closed[ends.get(i)] = on;
            line.get(i).closed[1 - ends.get(i)] = back;
        }
        if (last[1] != null) last[1].closed[into[1]] = back;
        if (last[0] != null) last[0].closed[into[0]] = on;
    }

    private void flood(Piece start) {
        Section s = new Section();
        ArrayDeque<Piece> queue = new ArrayDeque<>();
        start.section = s;
        queue.add(start);
        for (Piece p; (p = queue.poll()) != null; ) {
            s.pieces.add(p);
            s.busy |= p.junction;
            for (int e = 0; e < (p.junction ? 4 : 2); e++) {
                Piece q = p.next[e];
                if (q == null || q.section != null || p.signal[e] != 0 || q.signal[p.nextEnd[e]] != 0) continue;
                q.section = s;
                queue.add(q);
            }
        }
    }

    // ------------------------------------------------------------------ for tests and tools

    /** Everything about the pieces and sections, in a form that doesn't depend on the order of building. */
    public String describe() {
        List<String> out = new ArrayList<>();
        Map<Section, String> names = new HashMap<>();
        List<Cell> all = new ArrayList<>(cells.values());
        all.addAll(gates.values());
        for (Cell c : all) {
            String me = c.toString();
            names.merge(c.piece.section, me, (a, b) -> a.compareTo(b) < 0 ? a : b);
        }
        for (Cell c : all) {
            StringBuilder b = new StringBuilder(c + " in " + names.get(c.piece.section) + (c.piece.junction ? " junction" : " of " + c.piece.cells.length)
                    + (c.fast ? " fast " : " plain ") + c.piece.fast());
            for (int s = 0; s < 4; s++) b.append(' ').append(c.link[s]).append('/').append(c.signal(s));
            // A ring may be cut anywhere
            for (int e = 0; e < (c.piece.junction ? 4 : c.piece.next[0] == c.piece && c.piece.next[1] == c.piece ? 0 : 2); e++) {
                if (c.piece.cell(e) == c) b.append(" out ").append(c.piece.side(e)).append(c.piece.closed[e] ? " closed" : "").append(c.piece.signal[e]);
            }
            out.add(b.toString());
        }
        out.sort(null);
        return String.join("\n", out);
    }
}
