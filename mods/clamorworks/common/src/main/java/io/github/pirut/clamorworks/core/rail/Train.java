package io.github.pirut.clamorworks.core.rail;

import io.github.pirut.clamorworks.core.rail.RailGraph.Cell;
import io.github.pirut.clamorworks.core.rail.RailGraph.Section;
import io.github.pirut.clamorworks.core.rail.RailGraph.Station;
import java.util.ArrayList;
import java.util.List;

/**
 * A row of cars on the track. It owns the track under it and the track it may roll onto next: a list of steps (a cell, the side it comes in by and
 * the side it goes out by) from under its tail to where it has to stop. No cell is ever part of two trains' tracks, so trains can't touch.
 *
 * <p>Places along the track are counted in {@link RailGraph#BLOCK}ths of a block on the train's own odometer. Car 0 is the one in front; a train that
 * turns back is turned round in here ({@link #reverse}), so the front is always where it is going.
 */
public final class Train {
    private static final double B = RailGraph.BLOCK;
    /** Blocks a tick before any research: on plain and on high-speed rail, the same for sharp bends, and as far as research and fuel can take it. */
    public static final double PLAIN = 0.9, FAST = 2.0, PLAIN_BEND = 0.6, FAST_BEND = 1.3, PLAIN_MOST = 1.2, FAST_MOST = 3.0;
    /** The share of that with the engine pushing from behind; what an engine keeps up on any hill, and without any fuel. */
    public static final double PUSHING = 0.7, CRAWL = 0.15, STARVED = 0.05;
    /** Blocks a tick per tick. */
    public static final double BRAKE = 0.0425;
    private static final double THRUST = 1.4, FULL_THRUST_TO = 1.4, ROLLING = 0.0011, SLOPE = 0.0045;
    /** How far past a bend the front has to be before it may go faster again. */
    private static final long BEND_TAIL = 2 * RailGraph.BLOCK;

    enum State { PARKED, READY, GOING, LOADING }

    public final int id;
    public String name;
    final List<Car> cars = new ArrayList<>();
    final List<Stop> stops = new ArrayList<>();
    /** The stop it is at or on its way to. */
    int stop;
    boolean auto;
    State state = State.PARKED;
    Mood mood = Mood.PARKED;
    /** The train it waits for, if that is why it waits. */
    Train behind;

    // The track, tail first
    private Cell[] cell = new Cell[16];
    private byte[] ways = new byte[16];
    private long[] start = new long[16];
    private int head, size;
    private long end;
    /** How many steps were ever dropped behind the train; step {@code i} keeps the number {@code dropped + i}. */
    private long dropped;
    /** Counts up when track ahead is taken back or the whole track is laid anew, so what was sent to players no longer holds. */
    private int relaid;
    private long nose;
    /** The step the front is on. */
    private int front;
    long length;
    /** Blocks a tick, and by how much engine and brakes changed that in the last one. */
    double speed;
    private double gain;

    final List<Section> held = new ArrayList<>();
    private int[] counts = new int[8];

    // Where it is going
    Route route, next;
    /** The way after this one still has to be looked for. */
    boolean unplanned;
    /** The next piece of the route to lay, and the cell in it. */
    int leg, cellAt;
    Station at;
    /** On its way to a station that is full, to make room where it was: doesn't count there until it arrives. */
    boolean extra;
    Traffic.Way way = Traffic.Way.NONE;
    int retry, waited, since, quiet, lastTry;
    /** The sections it could not get, while it waits. */
    final List<Section> wanted = new ArrayList<>();
    // For Traffic
    boolean gone;
    int aside, probe;
    byte[] picks = {};
    /** Waits, in the end, for the train that is looking for another way right now. */
    boolean locked;

    // By hand
    int push, steer;
    boolean driven;
    double handTop = FAST_MOST;

    /** No faster than this in the next tick, whatever the track allows. */
    double cap = Double.MAX_VALUE;

    /** From the research of whoever it belongs to: factors on its speed, pull and brakes. */
    public double quick = 1, strong = 1, firm = 1;

    private int refuel;
    boolean hot;
    /** A rail under it is gone. */
    boolean torn;
    long ticked;

    Train(int id, String name) {
        this.id = id;
        this.name = name;
    }

    // ------------------------------------------------------------------ what the game wants to know

    /** From front to back. */
    public List<Car> cars() {
        return cars;
    }

    public List<Stop> stops() {
        return stops;
    }

    public int stop() {
        return stop;
    }

    public boolean auto() {
        return auto;
    }

    public Mood mood() {
        return mood;
    }

    /** The train in its way, or null. */
    public Train behind() {
        return behind;
    }

    /** Ticks it has been waiting to go on. */
    public int waited() {
        return waited;
    }

    /** The station it stands at, or null. */
    public Station station() {
        return at;
    }

    /** The station it is on its way to, or null. */
    public Station goal() {
        return route == null || state != State.GOING ? null : route.goal;
    }

    /** Blocks a tick. */
    public double speed() {
        return speed;
    }

    /** How much faster, or slower, it got by itself in the last tick. */
    public double gain() {
        return gain;
    }

    /** Whether all of it is on high-speed rail. */
    public boolean onFast() {
        for (int i = 0; i <= front && i < size; i++) if (!cellOf(i).fast) return false;
        return true;
    }

    /** Whether it can be loaded: it stands, and not just for a signal. */
    public boolean standing() {
        return speed == 0 && state != State.GOING;
    }

    public boolean parked() {
        return !auto && speed == 0;
    }

    /** Whether it stands at a station, as its route says. */
    public boolean loading() {
        return state == State.LOADING;
    }

    /** Whether it is between stations, moving or waiting. */
    public boolean underWay() {
        return state == State.GOING;
    }

    /** It ran into something: loses a share of its speed, 0..1. */
    public void slow(double by) {
        speed *= 1 - Math.max(0, Math.min(1, by));
    }

    public long nose() {
        return nose;
    }

    public long tail() {
        return nose - length;
    }

    /** Blocks. */
    public double length() {
        return length / B;
    }

    /** Something went in or out, for the "quiet" rule. */
    public void touched() {
        quiet = 0;
    }

    /** Whether nothing went in or out for some ticks. */
    public boolean quietFor(int ticks) {
        return quiet >= ticks;
    }

    /** Whether any engine has a fire going. */
    public boolean hot() {
        return hot;
    }

    public boolean hasEngine() {
        for (Car c : cars) if (c.kind == CarKind.ENGINE) return true;
        return false;
    }

    /** How fast it may go on a kind of rail: slower with the engine pushing from behind, faster with a better fire. */
    public double top(RailNet net, boolean fast) {
        double fire = 0;
        int lit = 0;
        for (Car c : cars) {
            if (c.kind != CarKind.ENGINE || c.heat <= 0) continue;
            fire += c.top;
            lit++;
        }
        double top = Math.min(fast ? FAST_MOST : PLAIN_MOST, net.top(fast, quick) * (lit == 0 ? 1 : fire / lit));
        return cars.get(0).kind == CarKind.ENGINE ? top : top * PUSHING;
    }

    // Steps, by their number since the train was made

    public long firstStep() {
        return dropped;
    }

    /** One past the last. */
    public long endStep() {
        return dropped + size;
    }

    public int relaid() {
        return relaid;
    }

    public long noseStep() {
        return dropped + front;
    }

    public Cell stepCell(long n) {
        return cellOf((int) (n - dropped));
    }

    /** in | out &lt;&lt; 2 | climb &lt;&lt; 4 */
    public int stepWay(long n) {
        return wayOf((int) (n - dropped));
    }

    public long stepStart(long n) {
        return startOf((int) (n - dropped));
    }

    /** The car over the middle of a cell, or null: only for the track under the train. */
    public Car carOn(Cell c) {
        if (c.user != this) return null;
        for (int i = 0; i < size; i++) {
            if (cellOf(i) != c) continue;
            long back = nose - (startOf(i) + endOf(i)) / 2;
            if (back < 0) return null;
            for (Car car : cars) {
                if (back < car.kind.length) return car;
                back -= car.kind.length;
            }
        }
        return null;
    }

    public Car car(int id) {
        for (Car c : cars) if (c.id == id) return c;
        return null;
    }

    /** How far behind the front the front end of a car is. */
    public long offset(Car car) {
        long back = 0;
        for (Car c : cars) {
            if (c == car) return back;
            back += c.kind.length;
        }
        return back;
    }

    // ------------------------------------------------------------------ the track

    int size() {
        return size;
    }

    Cell cellOf(int i) {
        return cell[head + i & cell.length - 1];
    }

    int wayOf(int i) {
        return ways[head + i & cell.length - 1];
    }

    int inOf(int i) {
        return wayOf(i) & 3;
    }

    int outOf(int i) {
        return wayOf(i) >> 2 & 3;
    }

    long startOf(int i) {
        return start[head + i & cell.length - 1];
    }

    long endOf(int i) {
        return i == size - 1 ? end : startOf(i + 1);
    }

    /** Where the track it may use ends. */
    long end() {
        return end;
    }

    int front() {
        return front;
    }

    long room() {
        return end - nose;
    }

    private void append(Cell c, int in, int out) {
        if (size == cell.length) grow();
        int i = head + size & cell.length - 1;
        cell[i] = c;
        ways[i] = (byte) (in | out << 2 | c.climb(in, out) << 4);
        start[i] = end;
        end += c.length(in, out);
        size++;
    }

    private void grow() {
        int n = cell.length;
        Cell[] c = new Cell[n * 2];
        byte[] w = new byte[n * 2];
        long[] s = new long[n * 2];
        for (int i = 0; i < size; i++) {
            c[i] = cellOf(i);
            w[i] = (byte) wayOf(i);
            s[i] = startOf(i);
        }
        cell = c;
        ways = w;
        start = s;
        head = 0;
    }

    void lay(Cell c, int in, int out, RailGraph graph) {
        append(c, in, out);
        use(c, graph);
    }

    private void use(Cell c, RailGraph graph) {
        c.user = this;
        c.uses++;
        c.lastEnd = end;
        hold(c, graph);
    }

    void hold(Cell c, RailGraph graph) {
        // A rail that is gone is in no section
        if (c.piece == null) return;
        Section s = c.piece.section;
        int i = held.lastIndexOf(s);
        if (i < 0) {
            i = held.size();
            held.add(s);
            if (i == counts.length) counts = java.util.Arrays.copyOf(counts, i * 2);
            counts[i] = 0;
            s.in.add(this);
            graph.stirred.add(s);
        }
        counts[i]++;
    }

    private void release(Cell c, RailGraph graph) {
        if (--c.uses == 0) c.user = null;
        if (c.piece == null) return;
        int i = held.indexOf(c.piece.section);
        if (i < 0 || --counts[i] > 0) return;
        Section s = held.remove(i);
        System.arraycopy(counts, i + 1, counts, i, held.size() - i);
        s.in.remove(this);
        graph.stirred.add(s);
    }

    private void dropFirst(RailGraph graph) {
        Cell c = cellOf(0);
        cell[head] = null;
        head = head + 1 & cell.length - 1;
        size--;
        front--;
        dropped++;
        release(c, graph);
    }

    private void dropLast(RailGraph graph) {
        Cell c = cellOf(size - 1);
        end = startOf(size - 1);
        cell[head + size - 1 & cell.length - 1] = null;
        size--;
        release(c, graph);
        if (c.uses > 0) for (int i = 0; i < size; i++) if (cellOf(i) == c) c.lastEnd = endOf(i);
    }

    /** Gives back the track from a step on. */
    void trim(int from, RailGraph graph) {
        if (from >= size) return;
        while (size > from) dropLast(graph);
        relaid++;
        if (nose > end) {
            nose = end;
            speed = 0;
        }
        front = Math.min(front, size - 1);
    }

    /** Gives back all the track ahead of the step the front is on. */
    void trimAhead(RailGraph graph) {
        trim(front + 1, graph);
    }

    /** Leaves the track altogether. */
    void lift(RailGraph graph) {
        while (size > 0) dropLast(graph);
        front = 0;
        relaid++;
    }

    /** Forgets which sections it is in; {@link #hold} brings them back. */
    void forget() {
        held.clear();
    }

    /** A rail was replaced by another one in the same place. */
    void swap(int i, Cell by) {
        Cell c = cellOf(i);
        c.uses = 0;
        c.user = null;
        int at = head + i & cell.length - 1;
        cell[at] = by;
        by.user = this;
        by.uses++;
        by.lastEnd = endOf(i);
    }

    /** Sets the front of a train that was just laid out. */
    void setNose(long to, RailGraph graph) {
        nose = to;
        front = 0;
        move(0, graph);
    }

    /** Rolls on, never past the end of its track, and lets go of what is behind it. */
    void move(long by, RailGraph graph) {
        nose = Math.min(end, nose + by);
        while (front + 1 < size && startOf(front + 1) <= nose) front++;
        long tail = nose - length;
        while (size > 1 && endOf(0) <= tail) dropFirst(graph);
    }

    void measure() {
        long n = 0;
        for (Car c : cars) n += c.kind.length;
        length = n;
    }

    /** Turns it round on the spot: the tail is the front from now on. Only while it stands. */
    void reverse(RailGraph graph) {
        trimAhead(graph);
        int n = size;
        Cell[] c = new Cell[n];
        int[] w = new int[n];
        for (int i = 0; i < n; i++) {
            c[i] = cellOf(i);
            w[i] = wayOf(i);
        }
        long rest = end - (nose - length);
        // Lay the same cells the other way; who holds what does not change
        head = 0;
        size = 0;
        long base = end;
        dropped = 0;
        for (int i = n - 1; i >= 0; i--) {
            append(c[i], w[i] >> 2 & 3, w[i] & 3);
            c[i].lastEnd = end;
        }
        nose = base + rest;
        front = 0;
        while (front + 1 < size && startOf(front + 1) <= nose) front++;
        java.util.Collections.reverse(cars);
        for (Car car : cars) car.flipped = !car.flipped;
        relaid++;
        route = null;
        speed = 0;
        long tail = nose - length;
        while (size > 1 && endOf(0) <= tail) dropFirst(graph);
    }

    // ------------------------------------------------------------------ rolling

    /** Blocks a tick per tick. */
    double brake(RailNet net) {
        return BRAKE * net.brakes * firm;
    }

    /** What it weighs with all that is in it; an engine by itself is 40. */
    public double mass() {
        double m = 0;
        for (Car c : cars) m += c.mass();
        return m;
    }

    /** Distance it takes to stop from a speed, in blocks: this tick still at that speed, and a little less in each after it. */
    static double braking(double v, double brake) {
        return v * (v + brake) / (2 * brake);
    }

    /** The speed at which a train may roll this tick and, braking from the next one on, be down to another after that many blocks. */
    static double fit(double room, double to, double brake) {
        return room <= 0 ? to : Math.sqrt(brake * brake / 4 + to * (to + brake) + 2 * brake * room) - brake / 2;
    }

    /** -1 left, 1 right, 0 straight on. */
    private int turn(int i) {
        // The sides of a portal say nothing about where it leads
        if (i < 0 || i >= size || cellOf(i).mouth >= 0) return 0;
        int t = outOf(i) - (inOf(i) + 2) & 3;
        return t == 1 ? 1 : t == 3 ? -1 : 0;
    }

    /** A bend that really changes its way; the bends of a slanting line, left and right in turn, don't. */
    private boolean sharp(int i) {
        int t = turn(i);
        return t != 0 && turn(i - 1) != -t && turn(i + 1) != -t;
    }

    /** What the track allows: as long as any of the train is on plain rail it goes no faster than that, and it is down to it, and to bends, in time. */
    private double limit(double v, double brake, RailNet net) {
        double plain = top(net, false), fast = top(net, true), limit = onFast() ? fast : plain, far = braking(v, brake) + v + 1;
        int i = front;
        while (i > 0 && startOf(i) > nose - BEND_TAIL) i--;
        for (; i < size; i++) {
            double ahead = (startOf(i) - nose) / B;
            if (ahead > far) break;
            Cell c = cellOf(i);
            double most = c.fast ? fast : plain;
            if (sharp(i)) most = Math.min(most, net.bend(c.fast, quick));
            if (most < limit) limit = Math.min(limit, fit(ahead, most, brake));
        }
        return limit;
    }

    /** Uphill is positive: the share of the weight that stands on slopes. */
    private double slope() {
        long tail = nose - length;
        double sum = 0;
        for (int i = 0; i <= front && i < size; i++) {
            int climb = wayOf(i) >> 4;
            if (climb == 0) continue;
            long on = Math.min(nose, endOf(i)) - Math.max(tail, startOf(i));
            if (on > 0) sum += climb == 1 ? on : -on;
        }
        return length == 0 ? 0 : sum / length;
    }

    /**
     * One tick of engine, brakes and hills.
     *
     * @param want the speed asked for, in blocks a tick
     * @param crawl whether it creeps on when it has no fuel, so it doesn't block the line for ever
     */
    void roll(double want, boolean crawl, RailNet net) {
        double brake = brake(net), room = room() / B, engines = 0;
        if (room > 1e-6 && want > 0) for (Car c : cars) if (c.kind == CarKind.ENGINE && lit(c, net)) engines += c.pull;
        want = Math.min(Math.min(want, cap), limit(speed + 0.1, brake, net));
        cap = Double.MAX_VALUE;
        double v = speed;
        if (room <= 1e-6 || want <= 0) {
            v = room <= 1e-6 ? 0 : Math.max(0, v - brake);
        } else {
            double mass = mass(), hill = SLOPE * slope(), drag = ROLLING * mass + hill * mass;
            hot = engines > 0;
            double pull = THRUST * net.pull * strong * engines * Math.min(1, FULL_THRUST_TO / Math.max(FULL_THRUST_TO, v));
            if (v > want) {
                v = Math.max(want, v - brake);
            } else {
                double a = (pull - drag) / mass, up = Math.min(want, v + a), effort = a <= 0 ? 1 : Math.min(1, (drag + mass * (up - v)) / Math.max(1e-9, pull));
                v = Math.max(up, Math.min(Math.min(want, v + 0.02), engines > 0 ? CRAWL : crawl ? STARVED : 0));
                if (up < v && engines > 0) effort = 1;
                if (effort > 0) for (Car c : cars) if (c.kind == CarKind.ENGINE && c.heat > 0) c.heat -= Math.max(0.05, effort);
            }
            // Brakes hold on any hill, so it always stops where it has to
            v = Math.min(v, fit(room, 0, brake));
        }
        gain = v - speed;
        speed = v;
        if (v <= 0) return;
        long by = Math.max(1, (long) (v * B));
        if (by >= room()) {
            by = room();
            speed = 0;
        }
        bendAhead(net);
        move(by, net.graph);
    }

    private boolean lit(Car engine, RailNet net) {
        if (engine.heat > 0) return true;
        if (refuel > 0) {
            refuel--;
            return false;
        }
        engine.heat += net.host.fuel(this, engine);
        if (engine.heat <= 0) refuel = 10;
        return engine.heat > 0;
    }

    /** Sets the junctions right in front of it. */
    private void bendAhead(RailNet net) {
        for (int i = front; i < size && startOf(i) - nose < (3 + 4 * speed) * B; i++) {
            Cell c = cellOf(i);
            if (c.uses > 1 || net.graph.bend(c, inOf(i), outOf(i)) < 0) continue;
            net.host.bent(c);
        }
    }

    @Override
    public String toString() {
        return name + "#" + id;
    }
}
