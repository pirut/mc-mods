package io.github.pirut.clamorworks.core.rail;

import io.github.pirut.clamorworks.core.rail.RailGraph.Cell;
import io.github.pirut.clamorworks.core.rail.RailGraph.Light;
import io.github.pirut.clamorworks.core.rail.RailGraph.Piece;
import io.github.pirut.clamorworks.core.rail.RailGraph.Section;
import io.github.pirut.clamorworks.core.rail.RailGraph.Signal;
import io.github.pirut.clamorworks.core.rail.RailGraph.Station;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;

/**
 * All trains of one level on their track. Call {@link #tick} once a tick.
 *
 * <p>A train that drives itself finds a {@link Route} to its next stop and lays track ahead of itself from signal to signal. It gets a stretch only if no
 * other train is in its section, if it can then stop wholly outside of sections where tracks meet (otherwise the stretch after it has to be free as well,
 * as behind a chain signal), and if {@link Traffic} finds that nobody gets stuck by it. So trains never touch, and waiting ones get on sooner or
 * later. The outcome depends only on the track, the trains and the order of ids.
 */
public final class RailNet {
    /** What the game does for the trains. */
    public interface Host {
        /** Burns the next piece of an engine's fuel: for how many ticks, or 0 if there is none. */
        int fuel(Train train, Car engine);

        /** Whether its engines will soon need more, for stops that are only for that. */
        default boolean low(Train train) {
            return false;
        }

        /** A junction got another shape. */
        void bent(Cell cell);
    }

    /** Ticks a train stands at a station at least, and between two looks for a way. */
    static final int SHORTEST_STAND = 20;
    private static final int LOOK_EVERY = 20, ASK_MOVING = 3, ASK_WAITING = 6, ASK_AGAIN = 15, DETOUR_EVERY = 160, FAVOUR_AFTER = 900, FAVOUR_FOR = 400, TURN_AFTER = 1200,
            STANDSTILL = 300, PATIENCE = 700;
    /** How far apart two trains may stand to be coupled, and how long a train can get. */
    public static final long COUPLE_REACH = (long) (1.8 * RailGraph.BLOCK);
    public static final int MOST_CARS = 32;

    public final RailGraph graph = new RailGraph();
    final TreeMap<Integer, Train> trains = new TreeMap<>();
    final Host host;
    private final Finder finder = new Finder(graph);
    private final Traffic traffic = new Traffic();
    private int nextTrain = 1, nextCar = 1;
    private long ticks;
    /** How many more searches for a way, and looks at the whole traffic, this tick may still make. */
    private int searches, plays;
    /** Ticks since any train that drives itself moved or stood loading: when nothing goes at all, caution only makes it worse. */
    private int still;
    /** Factors on speed, pull and brakes for all trains; each has its own besides. */
    public double top = 1, pull = 1, brakes = 1;
    /** Signals that changed their light since the game last looked. */
    public final List<Signal> changed = new ArrayList<>();
    /** The train that has waited longest: now and then others keep off what it waits for. */
    private Train favoured;

    // One stretch of track being looked at
    private final List<Cell> newCells = new ArrayList<>();
    private final List<Integer> newWays = new ArrayList<>();
    private final List<Section> newSections = new ArrayList<>();

    public RailNet(Host host) {
        this.host = host;
    }

    /** How fast a kind of rail may be run on, in blocks a tick. */
    public double top(boolean fast) {
        return top(fast, 1);
    }

    /** @param more a train's own factor */
    public double top(boolean fast, double more) {
        return fast ? Math.min(Train.FAST_MOST, Train.FAST * top * more) : Math.min(Train.PLAIN_MOST, Train.PLAIN * top * more);
    }

    /** The same for a sharp bend. */
    double bend(boolean fast, double more) {
        return Math.min(top(fast, more), (fast ? Train.FAST_BEND : Train.PLAIN_BEND) * top * more);
    }

    // ------------------------------------------------------------------ trains coming and going

    public Collection<Train> trains() {
        return trains.values();
    }

    public Train train(int id) {
        return trains.get(id);
    }

    public Car newCar(CarKind kind) {
        return new Car(nextCar++, kind);
    }

    private Train newTrain() {
        Train t = new Train(nextTrain, "Train " + nextTrain);
        trains.put(nextTrain++, t);
        return t;
    }

    /**
     * Puts a car on the track as a train of its own.
     *
     * @param c      the rail it is put on
     * @param facing the side it should look to, as far as the rail allows
     * @return null if there is no room: it needs two free rails in a row
     */
    public Train place(Cell c, int facing, Car car) {
        settle();
        if (c == null || c.gone || c.user != null || c.mouth >= 0) return null;
        for (int s : new int[] {facing, facing + 1 & 3, facing + 3 & 3, facing + 2 & 3}) {
            if (c.link[s] == null && (c.points >> s & 1) == 0) continue;
            int in = entry(c, s);
            if (in < 0) continue;
            for (boolean ahead : new boolean[] {false, true}) {
                List<Cell> line = new ArrayList<>(List.of(c));
                List<Integer> ways = new ArrayList<>(List.of(in | s << 2));
                long have = c.length(in, s);
                while (have < car.kind.length) {
                    Cell at = line.get(ahead ? line.size() - 1 : 0);
                    int way = ways.get(ahead ? line.size() - 1 : 0), side = ahead ? way >> 2 & 3 : way & 3;
                    Cell n = at.link[side];
                    if (n == null || n.user != null || n.mouth >= 0 || line.contains(n)) break;
                    int near = side + 2 & 3, far = n.through(near);
                    if (!n.passes(near, far)) break;
                    line.add(ahead ? line.size() : 0, n);
                    ways.add(ahead ? ways.size() : 0, ahead ? near | far << 2 : far | near << 2);
                    have += n.length(near, far);
                }
                if (have < car.kind.length) continue;
                Train t = newTrain();
                t.cars.add(car);
                t.measure();
                for (int i = 0; i < line.size(); i++) t.lay(line.get(i), ways.get(i) & 3, ways.get(i) >> 2, graph);
                // At the front end of its rails, or at the back if the one clicked is there
                t.setNose(ahead ? t.length : t.end(), graph);
                t.trimAhead(graph);
                return t;
            }
        }
        return null;
    }

    private static int entry(Cell c, int out) {
        if (c.link[out + 2 & 3] != null && c.passes(out + 2 & 3, out)) return out + 2 & 3;
        for (int s = 0; s < 4; s++) if (s != out && c.link[s] != null && c.passes(s, out)) return s;
        for (int s = 0; s < 4; s++) if (s != out && (c.points >> s & 1) != 0 && c.passes(s, out)) return s;
        return -1;
    }

    /** Takes a train off the track and out of the books. */
    public void remove(Train t) {
        leave(t);
        unbook(t);
        t.lift(graph);
        trains.remove(t.id);
        for (Train o : trains.values()) if (o.behind == t) o.behind = null;
        if (favoured == t) favoured = null;
    }

    /**
     * Couples what stands close to one end of a train.
     *
     * @return the train they make together, or null if nothing stands close enough or it would get too long
     */
    public Train couple(Train t, boolean atFront) {
        settle();
        if (t.speed != 0 || t.torn) return null;
        long gap = atFront ? t.endOf(t.front()) - t.nose() : t.tail() - t.startOf(0);
        Cell c = atFront ? t.cellOf(t.front()) : t.cellOf(0);
        int side = atFront ? t.outOf(t.front()) : t.inOf(0);
        List<Cell> between = new ArrayList<>();
        List<Integer> ways = new ArrayList<>();
        Train o;
        while (true) {
            Cell n = c.link[side];
            if (n == null || gap > COUPLE_REACH) return null;
            if (n.user != null) {
                o = n.user;
                c = n;
                side = side + 2 & 3;
                break;
            }
            int in = side + 2 & 3, out = n.through(in);
            between.add(n);
            ways.add(in | out << 2);
            gap += n.length(in, out);
            c = n;
            side = out;
        }
        if (o == t || o.speed != 0 || o.torn || o.cars.size() + t.cars.size() > MOST_CARS) return null;
        boolean nose = o.cellOf(o.front()) == c && o.outOf(o.front()) == side, tail = o.cellOf(0) == c && o.inOf(0) == side;
        if (nose) gap += o.endOf(o.front()) - o.nose();
        else if (tail) gap += o.tail() - o.startOf(0);
        else return null;
        if (gap > COUPLE_REACH) return null;
        // Both looking the same way, `lead` in front of `rear`
        t.trimAhead(graph);
        o.trimAhead(graph);
        if (atFront == nose) o.reverse(graph);
        Train lead = atFront ? o : t, rear = atFront ? t : o;
        if (!atFront) {
            java.util.Collections.reverse(between);
            java.util.Collections.reverse(ways);
            ways.replaceAll(w -> w >> 2 & 3 | (w & 3) << 2);
        }
        Train keep = !lead.stops.isEmpty() ? lead : !rear.stops.isEmpty() ? rear : lead.hasEngine() || !rear.hasEngine() ? lead : rear;
        Train other = keep == lead ? rear : lead;
        List<Cell> cells = new ArrayList<>();
        List<Integer> all = new ArrayList<>();
        steps(rear, 0, rear.size(), cells, all);
        cells.addAll(between);
        all.addAll(ways);
        long ahead = lead.end() - lead.nose();
        steps(lead, 0, lead.size(), cells, all);
        List<Car> cars = new ArrayList<>(lead.cars);
        cars.addAll(rear.cars);
        boolean auto = keep.auto;
        remove(other);
        park(keep);
        relay(keep, cells, all, ahead, cars);
        if (auto) start(keep);
        return keep;
    }

    private static void steps(Train t, int from, int to, List<Cell> cells, List<Integer> ways) {
        for (int i = from; i < to; i++) {
            cells.add(t.cellOf(i));
            ways.add(t.inOf(i) | t.outOf(i) << 2);
        }
    }

    /** Lays a train out anew on a row of cells, its front {@code ahead} before their end. */
    private void relay(Train t, List<Cell> cells, List<Integer> ways, long ahead, List<Car> cars) {
        t.lift(graph);
        t.cars.clear();
        t.cars.addAll(cars);
        t.measure();
        for (int i = 0; i < cells.size(); i++) t.lay(cells.get(i), ways.get(i) & 3, ways.get(i) >> 2 & 3, graph);
        t.setNose(t.end() - ahead, graph);
        fit(t, true);
    }

    /**
     * Uncouples a train in front of car {@code at} (1 is behind the first). The part behind becomes a train of its own, parked.
     *
     * @return that part; null if there is no room: one of the two has to roll to the next joint between rails
     */
    public Train split(Train t, int at) {
        settle();
        if (at <= 0 || at >= t.cars.size() || t.speed != 0) return null;
        boolean auto = t.auto;
        t.trimAhead(graph);
        List<Car> first = new ArrayList<>(t.cars.subList(0, at)), rest = new ArrayList<>(t.cars.subList(at, t.cars.size()));
        long cut = t.nose();
        for (Car c : first) cut -= c.kind.length;
        int i = 0;
        while (t.endOf(i) <= cut) i++;
        long back = cut - t.startOf(i), ahead = t.end() - t.nose(), spare = t.tail() - t.startOf(0);
        List<Cell> a = new ArrayList<>(), b = new ArrayList<>();
        List<Integer> aw = new ArrayList<>(), bw = new ArrayList<>();
        steps(t, 0, i, b, bw);
        steps(t, i, t.size(), a, aw);
        if (back > spare) {
            // The part behind needs a rail more to roll back onto
            Cell c = t.cellOf(0).link[t.inOf(0)];
            int out = t.inOf(0) + 2 & 3, in = c == null ? 0 : c.through(out);
            if (c != null && !c.gone && c.user == null && c.passes(in, out) && back <= spare + c.length(in, out)) {
                b.add(0, c);
                bw.add(0, in | out << 2);
            } else {
                // Or the part in front one to roll on to
                long on = t.endOf(i) - cut;
                if (on > ahead) {
                    int last = t.size() - 1;
                    Cell n = t.cellOf(last).link[t.outOf(last)];
                    int ni = t.outOf(last) + 2 & 3, no = n == null ? 0 : n.through(ni);
                    if (n == null || n.gone || n.user != null || !n.passes(ni, no) || on > ahead + n.length(ni, no)) return null;
                    a.add(n);
                    aw.add(ni | no << 2);
                    ahead += n.length(ni, no);
                }
                ahead -= on;
                b.add(a.remove(0));
                bw.add(aw.remove(0));
            }
        }
        park(t);
        boolean keepFront = keepsFront(first, rest);
        Train n = newTrain();
        List<Cell> tc = keepFront ? a : b, nc = keepFront ? b : a;
        List<Integer> tw = keepFront ? aw : bw, nw = keepFront ? bw : aw;
        long behind = 0;
        relay(t, tc, tw, keepFront ? ahead : behind, keepFront ? first : rest);
        relay(n, nc, nw, keepFront ? behind : ahead, keepFront ? rest : first);
        if (auto && t.hasEngine()) start(t);
        return n;
    }

    /** Which part goes on as the same train: the one with the engine, or else the front. */
    private static boolean keepsFront(List<Car> front, List<Car> back) {
        boolean f = front.stream().anyMatch(c -> c.kind == CarKind.ENGINE), b = back.stream().anyMatch(c -> c.kind == CarKind.ENGINE);
        return f || !b;
    }

    /**
     * Takes one car out of a train, standing or moving. What is behind it stays behind as a train of its own.
     *
     * @return that part, or null if there was nothing behind it
     */
    public Train take(Train t, Car car) {
        settle();
        int at = t.cars.indexOf(car);
        if (at < 0) return null;
        if (t.cars.size() == 1) {
            remove(t);
            return null;
        }
        List<Car> first = new ArrayList<>(t.cars.subList(0, at)), rest = new ArrayList<>(t.cars.subList(at + 1, t.cars.size()));
        long nose = t.nose(), firstTail = nose - t.offset(car), restNose = firstTail - car.kind.length, end = t.end();
        double speed = t.speed;
        boolean auto = t.auto;
        List<Cell> a = new ArrayList<>(), b = new ArrayList<>();
        List<Integer> aw = new ArrayList<>(), bw = new ArrayList<>();
        int i = 0;
        if (!rest.isEmpty()) {
            while (t.startOf(i) < restNose) i++;
            steps(t, 0, i, b, bw);
        }
        long restEnd = rest.isEmpty() ? 0 : t.endOf(i - 1);
        int k = i;
        if (!first.isEmpty()) {
            while (t.endOf(k) <= firstTail) k++;
            steps(t, k, t.size(), a, aw);
        }
        Train n = null;
        if (first.isEmpty() || rest.isEmpty()) {
            Route route = t.route;
            int leg = t.leg, cellAt = t.cellAt;
            if (rest.isEmpty()) {
                relay(t, a, aw, end - nose, first);
                t.speed = t.torn ? 0 : speed;
                t.route = route;
                t.leg = leg;
                t.cellAt = cellAt;
            } else {
                park(t);
                relay(t, b, bw, restEnd - restNose, rest);
                if (auto) start(t);
            }
        } else {
            boolean keepFront = keepsFront(first, rest);
            park(t);
            n = newTrain();
            relay(t, keepFront ? a : b, keepFront ? aw : bw, keepFront ? end - nose : restEnd - restNose, keepFront ? first : rest);
            relay(n, keepFront ? b : a, keepFront ? bw : aw, keepFront ? restEnd - restNose : end - nose, keepFront ? rest : first);
            t.trimAhead(graph);
            n.trimAhead(graph);
            if (auto && t.hasEngine()) start(t);
        }
        if (!t.hasEngine()) stop(t);
        return n;
    }

    // ------------------------------------------------------------------ orders

    /** Lets a train drive itself along its route. */
    public void start(Train t) {
        if (t.auto) return;
        t.auto = true;
        t.driven = false;
        t.push = 0;
        t.state = Train.State.READY;
        t.lastTry = 0;
        t.retry = 0;
        t.waited = 0;
        if (t.stop >= t.stops.size()) t.stop = 0;
        if (!t.stops.isEmpty() && !due(t, t.stops.get(t.stop))) t.stop = after(t);
    }

    /** Takes it out of its own hands: it brakes and stands. */
    public void stop(Train t) {
        if (!t.auto) return;
        park(t);
    }

    private void park(Train t) {
        leave(t);
        unbook(t);
        t.auto = false;
        t.state = Train.State.PARKED;
        t.mood = Mood.PARKED;
        t.route = t.next = null;
        t.way = Traffic.Way.NONE;
        t.behind = null;
        t.waited = 0;
        t.wanted.clear();
    }

    /** A new route, from the first stop or the one given. Empty stops the train. */
    public void setStops(Train t, List<Stop> stops, int at) {
        t.stops.clear();
        t.stops.addAll(stops);
        send(t, at);
    }

    /** Another route in which the stop it is at, or on its way to, stays the same. */
    public void changeStops(Train t, List<Stop> stops) {
        t.stops.clear();
        t.stops.addAll(stops);
        t.unplanned = t.auto;
    }

    /** Sends it on to one of its stops now. */
    public void send(Train t, int at) {
        t.stop = t.stops.isEmpty() ? 0 : Math.max(0, Math.min(t.stops.size() - 1, at));
        if (!t.auto) return;
        boolean moving = t.speed > 0;
        leave(t);
        unbook(t);
        t.route = t.next = null;
        t.way = Traffic.Way.NONE;
        t.state = moving ? Train.State.GOING : Train.State.READY;
        t.lastTry = t.retry = 0;
    }

    /**
     * Somebody at the levers, each tick while they sit there. Takes the train out of its own hands.
     *
     * @param push  1 on, -1 brake and then back, 0 let it roll out
     * @param steer -1 left, 1 right, 0 straight on at the next junction
     */
    public void drive(Train t, int push, int steer, double top) {
        if (t.auto) park(t);
        if (steer != t.steer && t.speed > 0) repick(t);
        t.driven = true;
        t.push = push;
        t.steer = steer;
        t.handTop = top;
    }

    /** For the next tick: lets a train go no faster than it can stop in that many blocks. */
    public void stopWithin(Train t, double blocks) {
        t.cap = Train.fit(blocks, 0, t.brake(this));
    }

    /** How many blocks a train needs to stop from the speed it has, and a little. */
    public double stopping(Train t) {
        return sight(t, 2) / (double) RailGraph.BLOCK;
    }

    /** The rails from the front of a train on, as far as it is known where it goes: the track it has, then its route, or straight on if somebody drives. */
    public void ahead(Train t, int rails, java.util.function.Consumer<Cell> to) {
        Cell c = null;
        int out = 0, n = 0;
        for (int i = t.front(); i < t.size() && n < rails; i++, n++) {
            c = t.cellOf(i);
            out = t.outOf(i);
            to.accept(c);
        }
        Route r = t.route;
        if (r != null) {
            for (int k = t.leg; k < r.pieces.length; k++) {
                Piece p = r.pieces[k];
                if (p.dead) return;
                boolean up = p.junction || r.in[k] == 0;
                int i = k == t.leg ? t.cellAt : up ? 0 : p.cells.length - 1, last = k == r.pieces.length - 1 ? r.last : up ? p.cells.length - 1 : 0;
                for (; up ? i <= last : i >= last; i += up ? 1 : -1) {
                    if (n++ >= rails) return;
                    to.accept(p.cells[i]);
                }
            }
            return;
        }
        if (c == null || t.auto) return;
        for (; n < rails && out >= 0 && c.link[out] != null; n++) {
            int in = out + 2 & 3;
            c = c.link[out];
            to.accept(c);
            out = pick(c, in, 0);
        }
    }

    /**
     * Takes back the track from the next junction on where the driver wants another way: if the train could still stop before it, or is slow enough for
     * that way by then and finds it free.
     */
    private void repick(Train t) {
        double brake = t.brake(this), v = t.speed, stop = Train.braking(v, brake) + 1;
        for (int i = t.front() + 1; i < t.size(); i++) {
            Cell c = t.cellOf(i);
            if (!c.junction()) continue;
            double ahead = (t.startOf(i) - t.nose()) / (double) RailGraph.BLOCK;
            int in = t.inOf(i), out = pick(c, in, t.steer);
            if (out < 0 || out == t.outOf(i)) continue;
            double slow = (in ^ out) == 2 ? v : Math.min(v, bend(c.fast, t.quick));
            if (ahead < stop && (ahead < Train.braking(v, brake) - Train.braking(slow, brake) + v + 1 || !free(t, c, out, stop - ahead))) continue;
            t.trim(i, graph);
            return;
        }
    }

    /** Whether nobody is on the track, as straight on as it goes, that leads out of a rail by a side. */
    private static boolean free(Train t, Cell c, int out, double blocks) {
        for (double way = 0; way < blocks + 1; way += RailGraph.CURVE / (double) RailGraph.BLOCK) {
            Cell n = c.link[out];
            if (n == null || n.user != null || n.shut(out) || n.piece.section.taken(t)) return false;
            out = pick(n, out + 2 & 3, 0);
            if (out < 0) return false;
            c = n;
        }
        return true;
    }

    /**
     * Gives a station another name. If it was the only one by its old name, routes that had it in them follow.
     */
    public void rename(Station s, String name) {
        String old = s.name;
        if (old.equals(name)) return;
        s.name = name;
        boolean last = true;
        for (Station o : graph.stations.values()) last &= !o.name.equals(old);
        if (last && !old.isEmpty()) for (Train t : trains.values()) for (Stop p : t.stops) if (p.station.equals(old)) p.station = name;
        for (Train t : new ArrayList<>(s.booked)) {
            if (t.route == null || t.route.goal != s || t.stops.get(t.stop).station.equals(name)) continue;
            unbook(t);
            lose(t);
        }
        for (Train t : trains.values()) t.unplanned |= t.next != null && t.next.goal == s;
    }

    public void removeStation(int x, int y, int z) {
        removeStation(0, x, y, z);
    }

    public void removeStation(int w, int x, int y, int z) {
        Station s = graph.removeStation(w, x, y, z);
        if (s == null) return;
        for (Train t : new ArrayList<>(s.booked)) {
            unbook(t);
            lose(t);
        }
        if (s.here != null) leave(s.here);
    }

    /** Its way is no good any more: looks for another from where its track ends. */
    private void lose(Train t) {
        t.route = null;
        if (t.state == Train.State.GOING) t.lastTry = 0;
        reclaim(t);
    }

    private void leave(Train t) {
        if (t.at != null && t.at.here == t) t.at.here = null;
        t.at = null;
    }

    private void unbook(Train t) {
        for (Station s : graph.stations.values()) s.booked.remove(t);
        t.extra = false;
    }

    // ------------------------------------------------------------------ every tick

    /** Takes in changes of the track at once, if there are any. */
    public void settle() {
        if (graph.settle()) mend();
    }

    public void tick() {
        settle();
        ticks++;
        still++;
        finder.fast = top(false) / top(true);
        searches = 3 + trains.size() / 30;
        plays = 2 + trains.size() / 50;
        favour();
        // Who waited longest asks first
        List<Train> waiting = null;
        for (Train t : trains.values()) {
            if (t.waited <= 0) continue;
            if (waiting == null) waiting = new ArrayList<>();
            waiting.add(t);
        }
        if (waiting != null) {
            waiting.sort((a, b) -> a.waited != b.waited ? b.waited - a.waited : a.id - b.id);
            for (Train t : waiting) tick(t);
        }
        for (Train t : trains.values()) if (t.ticked != ticks) tick(t);
        lights();
    }

    private void tick(Train t) {
        t.ticked = ticks;
        t.quiet++;
        if (t.torn) {
            t.speed = 0;
            t.mood = Mood.BROKEN_TRACK;
            return;
        }
        if (t.unplanned && searches > 0 && t.auto) plan(t);
        if (!t.auto) {
            byHand(t);
            return;
        }
        if (!t.hasEngine() || t.stops.isEmpty()) {
            t.mood = t.stops.isEmpty() ? Mood.NO_ROUTE : Mood.NO_ENGINE;
            t.roll(0, false, this);
            return;
        }
        switch (t.state) {
            case LOADING -> load(t);
            case READY -> depart(t);
            case GOING -> go(t);
            default -> t.state = Train.State.READY;
        }
    }

    /** Standing at a station. */
    private void load(Train t) {
        t.since++;
        if (t.since < STANDSTILL) still = 0;
        t.mood = Mood.LOADING;
        t.behind = null;
        t.waited = 0;
        if (t.at == null) {
            t.state = Train.State.READY;
            return;
        }
        if (t.next == null && t.since % (LOOK_EVERY * 5) == 1 || t.next != null && !t.next.stands(0)) plan(t);
        if (t.since < SHORTEST_STAND || !done(t, t.stops.get(t.stop))) return;
        int next = after(t);
        if (next == t.stop) return;
        t.stop = next;
        t.state = Train.State.READY;
        t.lastTry = 0;
    }

    /** The stop it goes to after this one: lines that are only for now and then are skipped when it is not the time. The same one if there is no other. */
    private int after(Train t) {
        int n = t.stops.size();
        for (int i = 1; i < n; i++) if (due(t, t.stops.get((t.stop + i) % n))) return (t.stop + i) % n;
        return t.stop;
    }

    private boolean due(Train t, Stop s) {
        return switch (s.when) {
            case ALWAYS -> true;
            case LOW_FUEL -> host.low(t);
            case SIGNAL -> {
                for (Station o : graph.stations.values()) if (o.signalled && o.name.equals(s.station)) yield true;
                yield false;
            }
        };
    }

    private static boolean done(Train t, Stop s) {
        if (s.atMost > 0 && t.since >= s.atMost * 20) return true;
        boolean any = false, full = true, empty = true;
        for (Car c : t.cars) {
            if (!c.kind.carries()) continue;
            any = true;
            full &= c.load >= 1;
            empty &= c.load <= 0;
        }
        return switch (s.leave) {
            case FULL -> !any || full;
            case EMPTY -> !any || empty;
            case TIME -> t.since >= s.seconds * 20;
            case QUIET -> Math.min(t.quiet, t.since) >= Math.max(1, s.seconds) * 20;
            case SIGNAL -> t.at != null && t.at.signalled;
        };
    }

    /** Looks for the way from the station it stands at, or is bound for, to the stop after it. Put off if many others were looked for this tick. */
    private void plan(Train t) {
        t.next = null;
        t.unplanned = searches <= 0;
        if (t.unplanned) {
            reclaim(t);
            return;
        }
        searches--;
        int after = after(t);
        if (after != t.stop) {
            if (t.state == Train.State.LOADING) {
                t.next = finder.find(t, t.stops.get(after).station, true, true);
            } else if (t.route != null) {
                t.next = finder.after(t, t.route, t.stops.get(after).station);
            }
        }
        reclaim(t);
    }

    private void reclaim(Train t) {
        t.way = Traffic.Way.of(t, t.route, t.leg, t.next);
    }

    /** Ready to leave, or switched on somewhere on the line: looks for a way to the stop. */
    private void depart(Train t) {
        t.waited++;
        if (t.lastTry-- > 0) {
            t.roll(0, false, this);
            return;
        }
        t.lastTry = LOOK_EVERY;
        if (t.speed > 0) {
            t.state = Train.State.GOING;
            return;
        }
        if (searches <= 0 || plays <= 0) {
            t.lastTry = 1;
            return;
        }
        searches--;
        plays--;
        String name = t.stops.get(t.stop).station;
        // Standing there already
        Station here = standsAt(t, name);
        if (here != null) {
            arrive(t, here);
            return;
        }
        t.trimAhead(graph);
        Station near = before(t, name);
        if (near != null && !near.full(t)) {
            // It was stopped by hand there, with a part of a rail to go
            leave(t);
            take(t, laid(t, near));
            t.leg = 1;
            t.extra = false;
            t.state = Train.State.GOING;
            t.waited = 0;
            reclaim(t);
            go(t);
            return;
        }
        boolean queued = queued(t, name), extra = false;
        circle(t);
        t.behind = null;
        Route r = queued ? null : finder.find(t, name, true, false);
        if (r == null) {
            t.mood = !finder.known ? Mood.NO_STATION : finder.free ? Mood.NO_WAY : Mood.STATION_FULL;
            if (t.mood == Mood.STATION_FULL && (t.waited > 160 && !queued && swaps(name) || t.waited > 60 && blocks(t))) {
                r = finder.find(t, name, true, true);
                extra = true;
            }
            if (r == null) {
                // So the others know where it would like to go
                t.next = t.mood == Mood.STATION_FULL ? finder.find(t, name, true, true) : null;
                unlock();
                reclaim(t);
                return;
            }
        }
        unlock();
        boolean[] before = traffic.picture(trains.values());
        Route hope = t.next;
        Traffic.Way was = t.way;
        t.route = r;
        t.leg = 0;
        t.cellAt = r.first;
        // Like is compared with like: the way after this one joins in once it goes
        t.next = null;
        reclaim(t);
        if (still < STANDSTILL && t.waited < PATIENCE && !traffic.noWorse(trains.values(), before)) {
            t.route = null;
            t.next = hope;
            t.way = was;
            t.mood = Mood.LETTING_BY;
            return;
        }
        plan(t);
        if (r.back) {
            t.reverse(graph);
            t.route = r;
        }
        if (!extend(t)) {
            // Better to stand here than to be on the way and not get on: next time there may be another way
            t.route = null;
            t.next = r;
            reclaim(t);
            return;
        }
        leave(t);
        unbook(t);
        r.goal.booked.add(t);
        t.extra = extra;
        t.state = Train.State.GOING;
        t.waited = 0;
        t.retry = 0;
        go(t);
    }

    /** Whether another train has waited longer for a place at a station by that name. */
    private boolean queued(Train t, String name) {
        if (t.waited > FAVOUR_AFTER) return false;
        for (Train o : trains.values()) {
            if (o != t && o.auto && o.state == Train.State.READY && o.mood != Mood.NO_WAY && o.waited > t.waited && o.stop < o.stops.size()
                    && o.stops.get(o.stop).station.equals(name)) {
                finder.known = true;
                finder.free = false;
                return true;
            }
        }
        return false;
    }

    /** All posts by that name are full, but at one of them a train stands ready to go: then there may be one more, or both wait for ever. */
    private boolean swaps(String name) {
        for (Station s : graph.stations.values()) {
            if (s.shut || !s.name.equals(name) || s.here == null || s.here.state != Train.State.READY) continue;
            int n = 0;
            for (Train t : s.booked) if (!t.extra) n++;
            if (n <= s.limit) return true;
        }
        return false;
    }

    /** Whether another train wants in where this one stands, done, or waits for it in some other way. */
    private boolean blocks(Train t) {
        for (Train o : trains.values()) {
            if (o.behind == t && o.waited > 60) return true;
            if (t.at != null && o != t && o.auto && (o.state == Train.State.READY || o.state == Train.State.GOING) && o.waited > 0 && o.stop < o.stops.size()
                    && o.stops.get(o.stop).station.equals(t.at.name)) return true;
        }
        return false;
    }

    /** The post by that name its front stands at right now. */
    private Station standsAt(Train t, String name) {
        Cell c = t.cellOf(t.front());
        if (c.stations == null || t.endOf(t.front()) - t.nose() > RailGraph.BLOCK / 20) return null;
        int out = t.outOf(t.front()), to = t.inOf(t.front()) + 2 & 3;
        for (Station s : c.stations) if (s.name.equals(name) && !s.shut && (s.dir == out || s.dir == to)) return s;
        return null;
    }

    /** The post by that name at the end of the track it has. */
    private Station before(Train t, String name) {
        int last = t.size() - 1, out = t.outOf(last);
        Cell c = t.cellOf(last);
        if (c.stations == null || c.gone) return null;
        for (Station s : c.stations) if (s.name.equals(name) && !s.shut && s.dir == out) return s;
        return null;
    }

    /** The way to that post: nothing of it is left to lay. */
    private static Route laid(Train t, Station s) {
        Piece p = s.cell.piece;
        int last = t.size() - 1, at = s.cell.at, in = p.junction ? t.inOf(last) : p.back[at] == t.inOf(last) ? 0 : 1;
        return new Route(s, false, new Piece[] {p}, new int[] {in}, new int[] {p.junction ? t.outOf(last) : 1 - in}, at, at, 0, 0);
    }

    private void arrive(Train t, Station s) {
        unbook(t);
        leave(t);
        s.booked.add(t);
        s.here = t;
        t.at = s;
        t.state = Train.State.LOADING;
        t.route = null;
        t.since = 0;
        t.quiet = 0;
        t.waited = 0;
        t.behind = null;
        t.wanted.clear();
        plan(t);
    }

    private void go(Train t) {
        if (t.route != null && !t.route.stands(t.leg)) lose(t);
        if (t.route == null && t.lastTry-- <= 0) {
            t.lastTry = LOOK_EVERY;
            reroute(t);
        }
        long need = sight(t, 1);
        if (t.route != null && t.room() < need && t.leg < t.route.pieces.length && --t.retry <= 0) {
            for (int i = 0; i < 16 && t.room() < need && t.leg < t.route.pieces.length; i++) {
                t.retry = t.speed > 0 ? ASK_MOVING : ASK_WAITING;
                if (extend(t)) continue;
                break;
            }
        }
        t.roll(Train.FAST_MOST, true, this);
        if (t.speed > 0 || t.room() > 0) {
            still = 0;
            t.waited = 0;
            t.mood = t.hot ? Mood.ROLLING : Mood.NO_FUEL;
            if (t.hot) t.behind = null;
            return;
        }
        if (t.route != null && t.leg >= t.route.pieces.length) {
            arrive(t, t.route.goal);
            return;
        }
        t.waited++;
        if (t.route != null && (t.waited % DETOUR_EVERY == 0 || t.waited % LOOK_EVERY == 0 && circle(t))) detour(t);
    }

    /** On the way without a way: the track changed, or it was sent elsewhere. */
    private void reroute(Train t) {
        if (searches <= 0) {
            t.lastTry = 0;
            return;
        }
        searches--;
        String name = t.stops.get(t.stop).station;
        // All of the way there may be laid already
        Station near = before(t, name);
        if (near != null && (!near.full(t) || t.extra)) {
            boolean extra = t.extra;
            take(t, laid(t, near));
            t.leg = 1;
            t.extra = extra;
            reclaim(t);
            return;
        }
        Route r = finder.find(t, name, t.speed == 0, t.extra);
        if (r == null && finder.known && !finder.free) {
            // It can't wait out here on the line for a place
            r = finder.find(t, name, t.speed == 0, true);
            if (r != null) {
                take(t, r);
                t.extra = true;
                return;
            }
        }
        if (r == null) {
            if (t.speed == 0) t.mood = !finder.known ? Mood.NO_STATION : finder.free ? Mood.NO_WAY : Mood.STATION_FULL;
            reclaim(t);
            return;
        }
        take(t, r);
    }

    private void take(Train t, Route r) {
        if (r.back) t.reverse(graph);
        unbook(t);
        r.goal.booked.add(t);
        t.route = r;
        t.leg = 0;
        t.cellAt = r.first;
        t.retry = 0;
        t.wanted.clear();
        plan(t);
    }

    /** Marks the trains that wait for this one, straight or round other corners: they won't get out of its way. True if it waits for one of them. */
    private boolean circle(Train t) {
        for (Train o : trains.values()) {
            Train w = o;
            for (int i = 0; i < 16 && w != null && w != t; i++) w = w.waited > 0 ? w.behind : null;
            o.locked = o != t && w == t;
        }
        return t.behind != null && t.behind.locked;
    }

    private void unlock() {
        for (Train o : trains.values()) o.locked = false;
    }

    /** Waiting for a while: perhaps there is another way round, or another post, that is clear by now. */
    private void detour(Train t) {
        if (searches <= 0 || plays <= 0) return;
        searches--;
        plays--;
        boolean circle = circle(t), turn = t.waited >= (circle ? TURN_AFTER / 4 : TURN_AFTER) && t.waited % DETOUR_EVERY == 0;
        String name = t.stops.get(t.stop).station;
        Route r = null;
        if (circle) {
            // One of them has to go somewhere else first, however long that takes
            finder.clearFor = t.length + 12 * RailGraph.BLOCK;
            r = finder.find(t, name, turn, true);
            finder.clearFor = 0;
        }
        if (r == null) {
            r = finder.find(t, name, turn, false);
            if (r != null && r.cost > finder.cost(t, t.route, t.leg) - 12) r = null;
        }
        unlock();
        if (r == null) return;
        boolean[] before = traffic.picture(trains.values());
        Route was = t.route, next = t.next;
        int leg = t.leg, cellAt = t.cellAt;
        t.route = r;
        t.leg = 0;
        t.cellAt = r.first;
        plan(t);
        boolean fine = traffic.noWorse(trains.values(), before);
        t.route = was;
        t.next = next;
        t.leg = leg;
        t.cellAt = cellAt;
        if (fine || circle) take(t, r);
        else reclaim(t);
    }

    private void favour() {
        if (favoured != null && (favoured.waited == 0 || favoured.state != Train.State.GOING)) favoured = null;
        if (ticks % 20 != 0) return;
        favoured = null;
        if (ticks / FAVOUR_FOR % 2 != 0) return;
        for (Train t : trains.values()) {
            if (t.state == Train.State.GOING && t.waited >= FAVOUR_AFTER && !t.wanted.isEmpty() && (favoured == null || t.waited > favoured.waited)) favoured = t;
        }
    }

    /** Lays track up to the next place where the train may stop. False, with the reason in its mood, if it can't have it now. */
    private boolean extend(Train t) {
        Route r = t.route;
        int k = t.leg, at = t.cellAt;
        newCells.clear();
        newWays.clear();
        newSections.clear();
        t.wanted.clear();
        int last = t.size() - 1, side = t.outOf(last);
        Cell ahead = t.cellOf(last).link[side];
        boolean through = ahead != null && ahead.signal(side) == RailGraph.CHAIN;
        if (ahead != null && ahead.shut(side)) return wait(t, Mood.HELD, null);
        long end = t.end(), busy = Long.MIN_VALUE;
        boolean fine = true;
        Mood why = Mood.TRACK_TAKEN;
        Train who = null;
        while (k < r.pieces.length) {
            Piece p = r.pieces[k];
            Section s = p.section;
            if (!newSections.contains(s)) newSections.add(s);
            if (!s.has(t) && s.taken(t)) {
                fine = false;
                who = s.in.get(0);
            } else if (favoured != null && favoured != t && favoured.wanted.contains(s) && !inWay(t, favoured)) {
                fine = false;
                who = favoured;
                why = Mood.LETTING_BY;
            }
            boolean goal = k == r.pieces.length - 1;
            if (p.junction) {
                Cell c = p.cells[0];
                end = add(t, c, r.in[k], r.out[k], end);
            } else if (r.in[k] == 0) {
                for (int i = at, to = goal ? r.last : p.cells.length - 1; i <= to && end >= 0; i++) end = add(t, p.cells[i], p.back[i], p.fore[i], end);
            } else {
                for (int i = at, to = goal ? r.last : 0; i >= to && end >= 0; i--) end = add(t, p.cells[i], p.fore[i], p.back[i], end);
            }
            if (end < 0) {
                // Somebody's track, or its own tail, lies right there
                Cell c = newCells.get(newCells.size() - 1);
                return c.user == t ? wait(t, Mood.TOO_LONG, null) : wait(t, Mood.TRACK_TAKEN, c.user);
            }
            if (s.busy) busy = end;
            if (!goal) at = r.pieces[k + 1].junction || r.in[k + 1] == 0 ? 0 : r.pieces[k + 1].cells.length - 1;
            k++;
            if (goal) break;
            int signal = p.signal[r.out[k - 1]];
            if (signal == 0) continue;
            boolean clear = end - t.length >= busy;
            if (!through && clear) break;
            Cell c = p.cell(p.junction ? 0 : r.out[k - 1]).link[p.side(r.out[k - 1])];
            if (c.shut(p.side(r.out[k - 1]))) return wait(t, Mood.HELD, null);
            through = signal == RailGraph.CHAIN;
        }
        if (!fine) {
            t.wanted.addAll(newSections);
            return wait(t, why, who);
        }
        if (still < STANDSTILL && t.waited < PATIENCE && !traffic.clear(t, t.way.path)) {
            if (plays <= 0) {
                t.retry = 1;
                return false;
            }
            plays--;
            if (!traffic.allows(trains.values(), t, newSections)) {
                if (t.speed == 0) t.retry = ASK_AGAIN;
                return wait(t, Mood.LETTING_BY, traffic.victim);
            }
        }
        still = 0;
        for (int i = 0; i < newCells.size(); i++) t.lay(newCells.get(i), newWays.get(i) & 3, newWays.get(i) >> 2, graph);
        t.leg = k;
        t.cellAt = at;
        reclaim(t);
        return true;
    }

    private static boolean inWay(Train t, Train of) {
        for (Section s : of.wanted) if (s.has(t)) return true;
        return false;
    }

    private boolean wait(Train t, Mood why, Train who) {
        if (t.speed == 0) {
            t.mood = why;
            t.behind = who;
        }
        return false;
    }

    /** Notes a cell to lay. Returns where the track ends then, or -1 if the cell can't be had. */
    private long add(Train t, Cell c, int in, int out, long end) {
        newCells.add(c);
        newWays.add(in | out << 2);
        if (c.user != null && (c.user != t || end < c.lastEnd + t.length)) return -1;
        return end + c.length(in, out);
    }

    // ------------------------------------------------------------------ by hand

    private void byHand(Train t) {
        if (!t.driven && t.speed == 0) {
            t.mood = Mood.PARKED;
            if (t.room() > 0 && t.size() - 1 > t.front()) t.trimAhead(graph);
            return;
        }
        t.mood = t.driven ? Mood.DRIVEN : Mood.PARKED;
        int push = t.driven ? t.push : -1;
        t.driven = false;
        if (push < 0 && t.speed == 0) {
            if (t.mood == Mood.PARKED) return;
            t.reverse(graph);
            push = 1;
        }
        long need = sight(t, 0.5);
        boolean close = false;
        if (push > 0 || t.speed > 0) {
            while (t.room() < need) {
                int last = t.size() - 1, side = t.outOf(last), in = side + 2 & 3;
                Cell n = t.cellOf(last).link[side];
                if (n == null || n.user != null || n.shut(side)) break;
                Section s = n.piece.section;
                if (s.taken(t)) {
                    // It may creep up to something that stands there, to couple; but not into the way of a train that drives itself
                    close = true;
                    if (!s.has(t) && busy(s, t)) break;
                }
                int out = pick(n, in, t.steer);
                if (out < 0) break;
                t.lay(n, in, out, graph);
            }
        }
        double top = close ? Math.min(t.handTop, 0.15) : t.handTop;
        t.roll(push > 0 ? top : push < 0 ? 0 : Math.max(0, t.speed - 0.003), false, this);
    }

    /** How much track a train wants ahead: enough to stop in, were it a little faster, and to have asked for more before it has to brake. */
    private long sight(Train t, double more) {
        double v = t.speed + 0.1;
        return (long) ((Train.braking(v, t.brake(this)) + 2 * v + more) * RailGraph.BLOCK);
    }

    private static boolean busy(Section s, Train but) {
        for (Train o : s.in) if (o != but && (o.auto || o.speed > 0)) return true;
        return false;
    }

    /** The way out of a rail for a driver who holds left, right or nothing. */
    static int pick(Cell c, int in, int steer) {
        int on = in + 2 & 3, left = in + 1 & 3, right = in + 3 & 3;
        if (!c.junction()) {
            int out = c.through(in);
            return c.passes(in, out) ? out : -1;
        }
        int[] order = steer < 0 ? new int[] {left, on, right} : steer > 0 ? new int[] {right, on, left} : new int[] {on, left, right};
        for (int s : order) if (c.link[s] != null && c.passes(in, s)) return s;
        return -1;
    }

    // ------------------------------------------------------------------ after the track changed

    /** Trains look at their track again: rails put back in place count as the same, and track ahead that is gone is given up. */
    private void mend() {
        List<Train> hit = new ArrayList<>();
        for (Train t : trains.values()) {
            boolean dead = t.torn;
            for (Section s : t.held) dead |= s.dead;
            if (!dead) continue;
            hit.add(t);
            for (Section s : t.held) s.in.remove(t);
            t.forget();
        }
        for (Train t : hit) {
            int cut = fit(t, false);
            for (int i = 0; i < t.size(); i++) t.hold(t.cellOf(i), graph);
            if (cut < 0) continue;
            t.trim(cut, graph);
            t.route = null;
        }
        for (Train t : trains.values()) {
            if (!t.auto) continue;
            if (t.route != null && !t.route.stands(t.leg)) t.route = null;
            if (t.route == null && t.state == Train.State.GOING) t.lastTry = 0;
            if (t.next != null && !t.next.stands(0)) {
                t.next = null;
                t.unplanned = t.route != null || t.state == Train.State.LOADING;
            }
            if (!t.way.stands()) reclaim(t);
        }
    }

    /**
     * Compares a train's track with what is there: rails put back in place are taken over, and if one under the train is missing, or lies another way, it
     * is torn and stands until that is put right. Nothing else happens to it: its cars can be unhitched, taken and saved as ever.
     *
     * @param hold whether rails that are taken over have to be noted in their sections
     * @return the first step ahead of it that is no good any more, or -1
     */
    private int fit(Train t, boolean hold) {
        int cut = -1;
        boolean was = t.torn;
        t.torn = false;
        for (int i = 0; i < t.size(); i++) {
            Cell c = t.cellOf(i);
            if (c.gone) {
                Cell n = graph.like(c);
                if (n != null && (n.user == null || n.user == t) && n.passes(t.inOf(i), t.outOf(i))) {
                    t.swap(i, n);
                    if (hold) t.hold(n, graph);
                }
            }
            c = t.cellOf(i);
            boolean ok = !c.gone && c.passes(t.inOf(i), t.outOf(i)) && (i == 0 || t.cellOf(i - 1).link[t.outOf(i - 1)] == c);
            if (ok) continue;
            if (i <= t.front()) t.torn = true;
            else if (cut < 0) cut = i;
        }
        if (t.torn) {
            t.speed = 0;
            t.mood = Mood.BROKEN_TRACK;
        } else if (was) {
            t.mood = Mood.PARKED;
            t.lastTry = 0;
        }
        return cut;
    }

    // ------------------------------------------------------------------ saving

    private static final int FORMAT = 3;

    /** Everything but what is in the cars. */
    public byte[] write() {
        settle();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 + graph.size() * 14);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeInt(FORMAT);
            out.writeInt(nextTrain);
            out.writeInt(nextCar);
            out.writeInt(graph.size());
            for (Cell c : graph.cells()) {
                place(out, c.w, c.x, c.y, c.z);
                out.writeByte(c.shape | (c.bendy ? 16 : 0) | (c.fast ? 32 : 0));
                out.writeByte(c.points);
            }
            out.writeInt(graph.gates.size() / 2);
            for (Cell c : graph.gates.values()) {
                if (graph.first(c) != c) continue;
                for (Cell g : new Cell[] {c, c.twin}) {
                    place(out, g.w, g.x + RailGraph.DX[g.mouth], g.y, g.z + RailGraph.DZ[g.mouth]);
                    out.writeByte(g.mouth + 2 & 3);
                }
            }
            out.writeInt(graph.signals.size());
            for (Signal s : graph.signals.values()) {
                place(out, s.w, s.x, s.y, s.z);
                out.writeByte(s.dir | s.kind << 2);
            }
            out.writeInt(graph.stations.size());
            for (Station s : graph.stations.values()) {
                place(out, s.w, s.x, s.y, s.z);
                out.writeByte(s.dir);
                out.writeUTF(s.name);
                out.writeInt(s.color);
                out.writeInt(s.limit);
            }
            out.writeInt(trains.size());
            // Each by itself: one that can't be read takes no other with it
            for (Train t : trains.values()) {
                ByteArrayOutputStream one = new ByteArrayOutputStream();
                write(new DataOutputStream(one), t);
                out.writeInt(one.size());
                one.writeTo(out);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static void write(DataOutputStream out, Train t) throws IOException {
        out.writeInt(t.id);
        out.writeUTF(t.name);
        out.writeBoolean(t.auto);
        out.writeInt(t.stop);
        // Standing at a station, it has not finished there
        out.writeInt(t.state == Train.State.LOADING ? t.since : -1);
        out.writeInt(t.stops.size());
        for (Stop s : t.stops) {
            out.writeUTF(s.station);
            out.writeByte(s.leave.ordinal());
            out.writeInt(s.seconds);
            out.writeInt(s.atMost);
            out.writeByte(s.when.ordinal());
        }
        out.writeInt(t.cars.size());
        for (Car c : t.cars) {
            out.writeInt(c.id);
            out.writeByte(c.kind.ordinal() | (c.flipped ? 64 : 0));
            out.writeDouble(c.load);
            out.writeDouble(c.heat);
            out.writeFloat((float) c.pull);
            out.writeFloat((float) c.top);
        }
        // What it was promised ahead stays its own, and it rolls on as it did: one that stood still in the middle of a crossing would block it
        int n = t.size();
        out.writeInt(n);
        for (int i = 0; i < n; i++) {
            Cell c = t.cellOf(i);
            place(out, c.w, c.x, c.y, c.z);
            // The last bit: this rail is missing. Another may have been put there since, with somebody else on it
            out.writeByte(t.wayOf(i) | (c.gone ? 64 : 0));
            out.writeByte(c.mouth);
        }
        out.writeLong(t.endOf(n - 1) - t.nose());
        out.writeBoolean(t.state == Train.State.GOING);
        out.writeDouble(t.speed);
        Station goal = t.goal();
        out.writeBoolean(goal != null);
        if (goal == null) return;
        place(out, goal.w, goal.x, goal.y, goal.z);
        out.writeBoolean(t.extra);
    }

    private static void place(DataOutputStream out, int w, int x, int y, int z) throws IOException {
        out.writeShort(w);
        out.writeInt(x);
        out.writeInt(y);
        out.writeInt(z);
    }

    /** What came with {@link #read}: the numbers of its trains and cars then, and what they are now. */
    public record Moved(java.util.Map<Integer, Train> trains, java.util.Map<Integer, Integer> cars) {
        public Moved() {
            this(new java.util.LinkedHashMap<>(), new java.util.HashMap<>());
        }
    }

    public void read(byte[] bytes, java.util.function.Consumer<Car> lost) {
        read(bytes, 0, lost);
    }

    /**
     * Fills an empty net, or adds another one to it, as nets were once kept for each world by itself. A train whose track is not there stands where it
     * stood until it is put back.
     *
     * @param world the world that is meant where none is named
     * @param lost  gets the cars of trains that make no sense, with the numbers they have now
     * @throws RuntimeException if it makes no sense as a whole, as one that a newer version has saved: the caller has to keep it
     */
    public Moved read(byte[] bytes, int world, java.util.function.Consumer<Car> lost) {
        Moved moved = new Moved();
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int format = in.readInt();
            // Read as nothing it would be saved as nothing
            if (format < 1 || format > FORMAT) throw new IllegalStateException("a railway of format " + format + ", and this version knows 1 to " + FORMAT);
            // In an empty net everything keeps its number
            int trainsBefore = nextTrain - 1, carsBefore = nextCar - 1;
            nextTrain += in.readInt() - 1;
            nextCar += in.readInt() - 1;
            for (int n = in.readInt(); n > 0; n--) {
                int w = format < 3 ? world : in.readShort(), x = in.readInt(), y = in.readInt(), z = in.readInt(), shape = in.readByte(), points = in.readByte();
                graph.put(w, x, y, z, shape & 15, (shape & 16) != 0, (shape & 32) != 0);
                graph.addPoints(graph.get(w, x, y, z), points);
            }
            for (int n = format < 3 ? 0 : in.readInt(); n > 0; n--) {
                graph.join(in.readShort(), in.readInt(), in.readInt(), in.readInt(), in.readByte(), in.readShort(), in.readInt(), in.readInt(), in.readInt(), in.readByte());
            }
            for (int n = in.readInt(); n > 0; n--) {
                int w = format < 3 ? world : in.readShort(), x = in.readInt(), y = in.readInt(), z = in.readInt(), s = in.readByte();
                graph.signal(w, x, y, z, s & 3, s >> 2);
            }
            for (int n = in.readInt(); n > 0; n--) {
                Station s = graph.station(format < 3 ? world : in.readShort(), in.readInt(), in.readInt(), in.readInt(), in.readByte());
                s.name = in.readUTF();
                s.color = in.readInt();
                s.limit = in.readInt();
            }
            settle();
            for (int n = in.readInt(); n > 0; n--) {
                if (format < 2) {
                    readTrain(in, format, world, trainsBefore, carsBefore, moved, lost);
                    continue;
                }
                byte[] one = new byte[in.readInt()];
                in.readFully(one);
                readTrain(new DataInputStream(new ByteArrayInputStream(one)), format, world, trainsBefore, carsBefore, moved, lost);
            }
            for (Train t : moved.trains.values()) {
                if (t.state != Train.State.LOADING) continue;
                Station s = standsAt(t, t.stops.get(t.stop).station);
                int since = t.since;
                if (s == null) t.state = Train.State.READY;
                else arrive(t, s);
                t.since = since;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return moved;
    }

    public void read(byte[] bytes) {
        read(bytes, c -> {});
    }

    private void readTrain(DataInputStream in, int format, int world, int trainsBefore, int carsBefore, Moved moved, java.util.function.Consumer<Car> lost)
            throws IOException {
        int number = in.readInt();
        Train t = new Train(trainsBefore + number, in.readUTF());
        t.auto = in.readBoolean();
        t.stop = in.readInt();
        t.since = in.readInt();
        for (int n = in.readInt(); n > 0; n--) {
            t.stops.add(new Stop(in.readUTF(), Stop.Leave.of(in.readByte()), in.readInt(), in.readInt(), Stop.When.of(format < 2 ? 0 : in.readByte())));
        }
        for (int n = in.readInt(); n > 0; n--) {
            int id = in.readInt(), kind = in.readByte();
            Car c = new Car(carsBefore + id, CarKind.of(kind & 63));
            moved.cars.put(id, c.id);
            c.flipped = (kind & 64) != 0;
            c.load = in.readDouble();
            c.heat = in.readDouble();
            if (format >= 2) {
                c.pull = in.readFloat();
                c.top = in.readFloat();
            }
            t.cars.add(c);
        }
        t.measure();
        boolean fits = !t.cars.isEmpty();
        List<Cell> cells = new ArrayList<>();
        List<Integer> ways = new ArrayList<>();
        for (int n = in.readInt(); n > 0; n--) {
            int w = format < 3 ? world : in.readShort(), x = in.readInt(), y = in.readInt(), z = in.readInt();
            int way = in.readByte(), climb = way >> 4 & 3, mouth = format < 3 ? -1 : in.readByte();
            Cell c = mouth < 0 ? graph.get(w, x, y, z) : graph.gateAt(w, x, y, z, mouth);
            fits &= (way & 3) != (way >> 2 & 3);
            if (c == null || c.user != null || (way & 64) != 0 || !c.passes(way & 3, way >> 2 & 3)) {
                c = RailGraph.missing(w, x, y, z, way & 3, way >> 2 & 3, climb, mouth);
            }
            cells.add(c);
            ways.add(way);
        }
        long ahead = in.readLong();
        if (!fits || cells.isEmpty()) {
            t.cars.forEach(lost);
            return;
        }
        for (int i = 0; i < cells.size(); i++) t.lay(cells.get(i), ways.get(i) & 3, ways.get(i) >> 2 & 3, graph);
        t.setNose(t.end() - ahead, graph);
        int cut = fit(t, true);
        if (cut >= 0) t.trim(cut, graph);
        boolean going = format >= 3 && in.readBoolean();
        if (format >= 3) t.speed = t.torn ? 0 : in.readDouble();
        t.stop = t.stops.isEmpty() ? 0 : Math.max(0, Math.min(t.stops.size() - 1, t.stop));
        t.state = !t.auto ? Train.State.PARKED : t.since >= 0 && !t.stops.isEmpty() ? Train.State.LOADING : Train.State.READY;
        if (going && t.state == Train.State.READY && !t.stops.isEmpty()) {
            t.state = Train.State.GOING;
            Station s = in.readBoolean() ? graph.stationAt(in.readShort(), in.readInt(), in.readInt(), in.readInt()) : null;
            if (s != null) {
                // Its place there is kept until it has found its way again
                s.booked.add(t);
                t.extra = in.readBoolean();
            }
        }
        trains.put(t.id, t);
        moved.trains.put(number, t);
    }

    // ------------------------------------------------------------------ signals

    private void lights() {
        for (Section s; (s = graph.stirred.poll()) != null; ) for (Signal g : s.signals) if (g.section() == s) light(g);
        if (ticks % 5 == 0) for (Signal g : graph.signals.values()) light(g);
    }

    private void light(Signal g) {
        Light now = look(g, 0);
        if (now == g.light) return;
        g.light = now;
        if (!changed.contains(g)) changed.add(g);
    }

    private Light look(Signal g, int depth) {
        Section s = g.section();
        if (s == null || g.shut) return Light.RED;
        if (!s.in.isEmpty()) {
            for (Train t : s.in) if (inside(t, s)) return Light.RED;
            return Light.AMBER;
        }
        if (g.kind != RailGraph.CHAIN || depth > 4) return Light.GREEN;
        // As good as the signals one comes to after it
        int open = 0, shut = 0;
        for (Piece p : s.pieces) {
            for (int e = 0; e < (p.junction ? 4 : 2); e++) {
                if (p.signal[e] == 0) continue;
                Signal n = p.cell(e).link[p.side(e)].posts[p.side(e)];
                if (n == g) continue;
                if (look(n, depth + 1) == Light.RED) shut++;
                else open++;
            }
        }
        return shut == 0 ? Light.GREEN : open == 0 ? Light.RED : Light.AMBER;
    }

    /** Whether any of the train itself is in a section, not just track it has laid. */
    private static boolean inside(Train t, Section s) {
        for (int i = 0; i <= t.front(); i++) {
            Piece p = t.cellOf(i).piece;
            if (p != null && p.section == s) return true;
        }
        return false;
    }
}
