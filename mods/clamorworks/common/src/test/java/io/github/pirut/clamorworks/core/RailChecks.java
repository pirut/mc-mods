package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Mood;
import io.github.pirut.clamorworks.core.rail.RailCurve;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.RailGraph.Cell;
import io.github.pirut.clamorworks.core.rail.RailGraph.Station;
import io.github.pirut.clamorworks.core.rail.RailNet;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Trains: the track, finding the way, signals, and that nothing ever touches or gets stuck. */
final class RailChecks {
    private static final int N = 0, E = 1, S = 2, W = 3;
    private static final int[] DX = {0, 1, 0, -1}, DZ = {-1, 0, 1, 0};

    /** A railway under test: builds track from rows of points, runs it and watches it. */
    private static final class Yard implements RailNet.Host {
        final RailNet net = new RailNet(this);
        final Map<Integer, Integer> arrivals = new HashMap<>();
        final Map<Integer, Station> last = new HashMap<>();
        final Map<Long, Integer> shapes = new HashMap<>();
        boolean fuel = true;
        long burned;
        int ticks;

        @Override
        public int fuel(Train train, Car engine) {
            if (!fuel) return 0;
            burned++;
            return 1600;
        }

        @Override
        public void bent(Cell c) {
            Check.that(c.shape() == RailGraph.NS || c.shape() == RailGraph.EW || c.shape() >= RailGraph.SE, "a bent rail lies flat");
            shapes.put(RailGraph.key(c.x, c.y, c.z), c.shape());
        }

        /** Straight runs from corner to corner: x, y, z, x, y, z ... Steps down or up go one block a rail. */
        void track(int... p) {
            List<int[]> line = new ArrayList<>();
            for (int i = 0; i + 5 < p.length; i += 3) {
                int dx = Integer.signum(p[i + 3] - p[i]), dz = Integer.signum(p[i + 5] - p[i + 2]);
                int n = Math.abs(p[i + 3] - p[i]) + Math.abs(p[i + 5] - p[i + 2]), dy = p[i + 4] - p[i + 1];
                Check.that(dx == 0 || dz == 0, "test track runs along an axis");
                for (int k = i == 0 ? 0 : 1; k <= n; k++) line.add(new int[] {p[i] + dx * k, p[i + 1] + Integer.signum(dy) * Math.min(k, Math.abs(dy)), p[i + 2] + dz * k});
            }
            boolean ring = line.size() > 3 && java.util.Arrays.equals(line.get(0), line.get(line.size() - 1));
            if (ring) line.remove(line.size() - 1);
            int n = line.size();
            for (int i = 0; i < n; i++) {
                int[] c = line.get(i), a = i > 0 ? line.get(i - 1) : ring ? line.get(n - 1) : null, b = i < n - 1 ? line.get(i + 1) : ring ? line.get(0) : null;
                int sa = a == null ? -1 : side(c, a), sb = b == null ? -1 : side(c, b);
                if (sa < 0) sa = sb + 2 & 3;
                if (sb < 0) sb = sa + 2 & 3;
                int y = c[1], shape = shape(sa, sb);
                // Lies on the lower of two heights and slopes up to the other
                if (a != null && a[1] > y) shape = up(sa);
                if (b != null && b[1] > y) shape = up(sb);
                if (net.graph.get(c[0], y, c[2]) == null) net.graph.put(c[0], y, c[2], shape, true);
            }
        }

        static int side(int[] from, int[] to) {
            for (int s = 0; s < 4; s++) if (from[0] + DX[s] == to[0] && from[2] + DZ[s] == to[2]) return s;
            throw new AssertionError("not next to each other");
        }

        static int up(int side) {
            return side == E ? RailGraph.UP_E : side == W ? RailGraph.UP_W : side == N ? RailGraph.UP_N : RailGraph.UP_S;
        }

        static int shape(int a, int b) {
            int m = 1 << a | 1 << b;
            return switch (m) {
                case 0b0101 -> RailGraph.NS;
                case 0b1010 -> RailGraph.EW;
                case 0b0110 -> RailGraph.SE;
                case 0b1100 -> RailGraph.SW;
                case 0b1001 -> RailGraph.NW;
                case 0b0011 -> RailGraph.NE;
                default -> throw new AssertionError("no such shape");
            };
        }

        /** A signal at the driver's right hand, at the rail given. */
        void signal(int x, int z, int dir, boolean chain) {
            int r = dir + 1 & 3;
            net.graph.signal(x + DX[r], 0, z + DZ[r], dir, chain ? RailGraph.CHAIN : RailGraph.PLAIN);
        }

        Station station(int x, int z, int dir, String name, int limit) {
            int r = dir + 1 & 3;
            Station s = net.graph.station(x + DX[r], 0, z + DZ[r], dir);
            s.name = name;
            s.limit = limit;
            return s;
        }

        /** An engine and some cars, its front on a rail. Null if there is no room. */
        Train train(int x, int z, int dir, int cars) {
            net.settle();
            Cell c = net.graph.get(x, 0, z);
            Train t = net.place(c, dir, net.newCar(CarKind.ENGINE));
            if (t == null) return null;
            for (int i = 0; i < cars; i++) {
                // The next one goes on the rail behind the last
                long tail = t.firstStep();
                Cell back = t.stepCell(tail).link(t.stepWay(tail) & 3);
                Train n = back == null ? null : net.place(back, t.stepWay(tail) >> 2 & 3, net.newCar(CarKind.CARGO));
                Train one = n == null ? null : net.couple(t, false);
                if (one == null) {
                    if (n != null) net.remove(n);
                    break;
                }
                t = one;
            }
            return t;
        }

        void go(Train t, Stop... stops) {
            net.setStops(t, List.of(stops), 0);
            net.start(t);
        }

        void run(int n, int lookEvery) {
            for (int i = 0; i < n; i++) {
                Map<Integer, Long> noses = new HashMap<>();
                Map<Integer, Integer> laid = new HashMap<>();
                for (Train t : net.trains()) {
                    noses.put(t.id, t.nose());
                    laid.put(t.id, t.relaid());
                }
                net.tick();
                ticks++;
                for (Train t : net.trains()) {
                    Station s = t.station();
                    if (s != last.get(t.id)) {
                        if (s != null) arrivals.merge(t.id, 1, Integer::sum);
                        last.put(t.id, s);
                    }
                    if (laid.get(t.id) == t.relaid()) {
                        long by = t.nose() - noses.get(t.id);
                        Check.that(by >= 0 && by <= Train.TOP * 1.01 * RailGraph.BLOCK, "no train jumps: " + by);
                    }
                }
                if (ticks % lookEvery == 0) look();
            }
        }

        /** Looks at the trains from outside: no rail under two of them, no two cars near each other, every car on the rails. */
        void look() {
            Map<Long, Train> under = new HashMap<>();
            List<float[]> spots = new ArrayList<>();
            List<Train> whose = new ArrayList<>();
            for (Train t : net.trains()) {
                Check.that(t.endStep() > t.firstStep(), "a train has track");
                for (long i = t.firstStep(); i < t.endStep(); i++) {
                    Cell c = t.stepCell(i);
                    if (i > t.firstStep() && t.mood() != Mood.BROKEN_TRACK) Check.that(t.stepCell(i - 1).link(t.stepWay(i - 1) >> 2 & 3) == c, "its track hangs together");
                    if (t.stepStart(i) >= t.nose()) continue;
                    Train o = under.put(RailGraph.key(c.x, c.y, c.z), t);
                    Check.that(o == null || o == t, "one train on a rail at a time: " + o + " and " + t + " at " + c);
                }
                Check.that(t.stepStart(t.firstStep()) <= t.tail(), "there is track under its tail");
                long at = t.nose();
                for (Car car : t.cars()) {
                    spots.add(spot(t, at - car.kind.length / 2));
                    whose.add(t);
                    at -= car.kind.length;
                }
            }
            for (int i = 0; i < spots.size(); i++) {
                for (int k = i + 1; k < spots.size(); k++) {
                    if (whose.get(i) == whose.get(k)) continue;
                    float[] a = spots.get(i), b = spots.get(k);
                    double d = (a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]);
                    Check.that(d > 0.49, "cars keep apart: " + whose.get(i) + " " + whose.get(k) + " " + Math.sqrt(d));
                }
            }
        }

        static float[] spot(Train t, long at) {
            long i = t.firstStep();
            while (i + 1 < t.endStep() && t.stepStart(i + 1) <= at) i++;
            Cell c = t.stepCell(i);
            int way = t.stepWay(i), in = way & 3, out = way >> 2 & 3;
            double length = (in ^ out) != 2 ? RailGraph.CURVE : way >> 4 != 0 ? RailGraph.SLOPE : RailGraph.BLOCK;
            float[] p = new float[3];
            RailCurve.sample(in, out, way >> 4, (float) ((at - t.stepStart(i)) / length), p);
            p[0] += c.x;
            p[1] += c.y;
            p[2] += c.z;
            return p;
        }

        int cars() {
            int n = 0;
            for (Train t : net.trains()) n += t.cars().size();
            return n;
        }

        long hash() {
            long h = 17;
            for (Train t : net.trains()) {
                h = h * 31 + t.id;
                h = h * 31 + t.nose();
                h = h * 31 + Double.hashCode(t.speed());
                h = h * 31 + t.mood().ordinal();
                h = h * 31 + RailGraph.key(t.stepCell(t.noseStep()).x, 0, t.stepCell(t.noseStep()).z);
            }
            return h;
        }

        String moods() {
            StringBuilder b = new StringBuilder();
            for (Train t : net.trains()) b.append(t).append(' ').append(t.mood()).append(' ').append(t.waited()).append(" behind ").append(t.behind())
                    .append(" at ").append(t.stepCell(t.noseStep())).append(" arrived ").append(arrivals.getOrDefault(t.id, 0)).append('\n');
            return b.toString();
        }

        /** Every train has been to at least so many stations since the last call. */
        void progress(int least, String what) {
            for (Train t : net.trains()) {
                if (t.stops().size() < 2) continue;
                Check.that(arrivals.getOrDefault(t.id, 0) >= least, what + ": " + t + " got to " + arrivals.getOrDefault(t.id, 0) + " stations\n" + moods());
            }
            arrivals.clear();
        }
    }

    private static Stop timed(String name, int seconds) {
        return new Stop(name, Stop.Leave.TIME, seconds, 0);
    }

    // ------------------------------------------------------------------ geometry and track

    static void curve() {
        float[] a = new float[3], b = new float[3];
        for (int in = 0; in < 4; in++) {
            for (int out = 0; out < 4; out++) {
                if (in == out) continue;
                RailCurve.sample(in, out, 0, 0, a);
                Check.near(0.5 + DX[in] * 0.5, a[0], 1e-5, "comes in at the middle of a side");
                Check.near(0.5 + DZ[in] * 0.5, a[2], 1e-5, "comes in at the middle of a side");
                RailCurve.sample(in, out, 0, 1, a);
                Check.near(0.5 + DX[out] * 0.5, a[0], 1e-5, "goes out at the middle of a side");
                Check.near(0.5 + DZ[out] * 0.5, a[2], 1e-5, "goes out at the middle of a side");
                double length = 0;
                for (int i = 0; i < 64; i++) {
                    RailCurve.sample(in, out, 0, i / 64f, a);
                    RailCurve.sample(in, out, 0, (i + 1) / 64f, b);
                    length += Math.hypot(a[0] - b[0], a[2] - b[2]);
                }
                Check.near((in ^ out) == 2 ? 1 : RailGraph.CURVE / 1e6, length, 2e-3, "length of a rail");
            }
        }
        RailCurve.sample(W, E, 1, 1, a);
        Check.near(1 + RailCurve.TOP, a[1], 1e-5, "a slope goes up a block");
    }

    static void track() {
        Yard y = new Yard();
        y.track(0, 0, 0, 20, 0, 0);
        y.track(0, 0, 1, 20, 0, 1);
        y.net.settle();
        Check.that(y.net.graph.get(5, 0, 0).link(S) == null, "tracks side by side aren't joined");
        y.track(10, 0, -5, 10, 0, -1);
        y.net.settle();
        Check.that(y.net.graph.get(10, 0, 0).junction(), "a line that ends at another makes a junction");
        Check.that(!y.net.graph.get(9, 0, 0).junction(), "and only there");
        y.track(0, 0, 10, 4, 0, 10, 8, 4, 10, 12, 4, 10, 16, 0, 10, 20, 0, 10);
        y.net.settle();
        Cell c = y.net.graph.get(0, 0, 10);
        int n = 1;
        for (int in = W; ; n++) {
            Cell next = c.link(E);
            if (next == null) break;
            c = next;
        }
        Check.equal(20, c.x, "a line over a hill hangs together");
        Check.equal(21, n, "every rail of it");
        // A powered rail can't be a junction
        Yard p = new Yard();
        for (int x = 0; x <= 10; x++) p.net.graph.put(x, 0, 0, RailGraph.EW, false);
        for (int z = 1; z <= 4; z++) p.net.graph.put(5, 0, z, RailGraph.NS, true);
        p.net.settle();
        Check.that(!p.net.graph.get(5, 0, 0).junction() && p.net.graph.get(5, 0, 1).link(N) == null, "powered rails only run straight");
    }

    /** Building bit by bit ends in the same pieces as building at once. */
    static void edits() {
        Random r = new Random(5);
        for (int round = 0; round < 60; round++) {
            RailGraph a = new RailGraph();
            Map<Long, int[]> rails = new HashMap<>();
            Map<Long, int[]> posts = new HashMap<>();
            for (int step = 0; step < 220; step++) {
                int x = r.nextInt(9), z = r.nextInt(9), y = r.nextInt(6) == 0 ? 1 : 0;
                long k = RailGraph.key(x, y, z);
                int what = r.nextInt(10);
                if (what < 7) {
                    if (posts.containsKey(k)) continue;
                    int shape = r.nextInt(4) == 0 ? r.nextInt(10) : r.nextInt(2);
                    boolean bendy = shape > 5 || r.nextInt(5) > 0;
                    a.put(x, y, z, shape, bendy);
                    rails.put(k, new int[] {x, y, z, shape, bendy ? 1 : 0});
                } else if (what < 9) {
                    a.remove(x, y, z);
                    rails.remove(k);
                } else if (!rails.containsKey(k)) {
                    if (posts.remove(k) != null) {
                        a.removeSignal(x, y, z);
                    } else if (!near(posts, x, z)) {
                        int d = r.nextInt(4), kind = 1 + r.nextInt(2);
                        a.signal(x, y, z, d, kind);
                        posts.put(k, new int[] {x, y, z, d, kind});
                    }
                }
                if (r.nextInt(4) == 0) a.settle();
            }
            a.settle();
            RailGraph b = new RailGraph();
            for (int[] p : posts.values()) b.signal(p[0], p[1], p[2], p[3], p[4]);
            for (int[] c : rails.values()) b.put(c[0], c[1], c[2], c[3], c[4] == 1);
            b.settle();
            String[] want = b.describe().split("\n"), got = a.describe().split("\n");
            Check.equal(want.length, got.length, "as many rails, round " + round);
            for (int i = 0; i < want.length; i++) Check.equal(want[i], got[i], "track built bit by bit, round " + round);
        }
    }

    /** Two posts at the same rail would depend on which came first. */
    private static boolean near(Map<Long, int[]> posts, int x, int z) {
        for (int[] p : posts.values()) if (Math.abs(p[0] - x) + Math.abs(p[2] - z) < 4) return true;
        return false;
    }

    // ------------------------------------------------------------------ one train

    static void oneTrain() {
        Yard y = new Yard();
        y.track(0, 0, 0, 200, 0, 0);
        Station a = y.station(20, 0, E, "A", 0), b = y.station(180, 0, E, "B", 0);
        y.station(4, 0, W, "Home", 0);
        Train t = y.train(20, 0, E, 4);
        Check.equal(5, t.cars().size(), "an engine and four cars");
        Check.near(10, t.length(), 1e-9, "every car takes two rails");
        y.go(t, timed("A", 2), timed("B", 2), timed("Home", 2));
        y.run(50, 1);
        Check.that(t.station() == null && t.speed() > 0, "leaves after its two seconds: " + y.moods());
        double fastest = 0;
        for (int i = 0; i < 700 && t.station() != b; i++) {
            y.run(1, 1);
            fastest = Math.max(fastest, t.speed());
        }
        Check.that(t.station() == b, "gets there: " + y.moods());
        Check.that(fastest > 0.7 && fastest <= Train.TOP, "at a good pace: " + fastest);
        float[] p = Yard.spot(t, t.nose());
        Check.near(181, p[0], 1e-4, "stops with its front at the far edge of the rail beside the post");
        y.run(900, 1);
        y.run(900, 1);
        Check.that(y.arrivals.get(t.id) >= 3, "comes back, its cars in front: " + y.moods());
        Check.that(y.burned > 0 && y.burned < 6, "burns a few pieces of coal: " + y.burned);
        y.fuel = false;
        t.cars().get(0).heat = t.cars().get(t.cars().size() - 1).heat = 0;
        y.arrivals.clear();
        y.run(4200, 7);
        Check.that(y.arrivals.get(t.id) != null, "without fuel it crawls, but gets there: " + y.moods());
        Check.that(a.booked().size() + b.booked().size() <= 1, "and has only one station in mind");
    }

    /** A full train stops exactly where it should from any speed. */
    static void braking() {
        for (int cars = 0; cars <= 19; cars += 6) {
            Yard y = new Yard();
            y.track(0, 0, 0, 300, 0, 0);
            y.station(50, 0, E, "A", 0);
            y.station(290, 0, E, "B", 0);
            Train t = y.train(50, 0, E, cars);
            for (Car c : t.cars()) c.load = 1;
            y.go(t, timed("B", 5), timed("A", 5));
            y.run(1600, 5);
            Check.that(y.arrivals.getOrDefault(t.id, 0) >= 1, cars + " full cars get going: " + y.moods());
        }
        // Over a hill with one engine and more than it can pull up at speed
        Yard y = new Yard();
        y.track(0, 0, 0, 60, 0, 0, 75, 15, 0, 90, 15, 0, 105, 0, 0, 170, 0, 0);
        y.station(50, 0, E, "A", 0);
        y.station(160, 0, E, "B", 0);
        Train t = y.train(50, 0, E, 19);
        for (Car c : t.cars()) c.load = 1;
        y.go(t, timed("B", 5), timed("A", 5));
        y.run(3000, 3);
        Check.that(y.arrivals.getOrDefault(t.id, 0) >= 1, "a long train gets over the hill: " + y.moods());
    }

    static void leaveRules() {
        Yard y = new Yard();
        y.track(0, 0, 0, 60, 0, 0);
        Station a = y.station(20, 0, W, "A", 0);
        y.station(50, 0, E, "B", 0);
        Train t = y.train(20, 0, W, 2);
        y.go(t, new Stop("A", Stop.Leave.FULL, 0, 0), new Stop("B", Stop.Leave.EMPTY, 0, 0), new Stop("A", Stop.Leave.SIGNAL, 0, 0),
                new Stop("B", Stop.Leave.QUIET, 3, 0), new Stop("A", Stop.Leave.FULL, 0, 4));
        y.run(200, 9);
        Check.that(t.station() == a, "waits until it is full");
        for (Car c : t.cars()) c.load = 1;
        y.run(300, 9);
        Check.equal("B", t.station().name, "then goes");
        y.run(100, 9);
        for (Car c : t.cars()) c.load = 0;
        y.run(400, 9);
        Check.that(t.station() == a, "back when empty");
        a.signalled = true;
        for (int i = 0; i < 300 && (t.station() == null || t.station() == a); i++) y.run(1, 9);
        Check.equal("B", t.station().name, "on a signal");
        for (int i = 0; i < 100; i++) {
            t.touched();
            y.run(1, 9);
        }
        Check.equal("B", t.station().name, "stays while things go in and out");
        y.run(70, 9);
        Check.that(t.station() == null, "leaves three seconds after the last");
        y.run(300, 9);
        y.run(100, 9);
        Check.that(t.station() != a || y.arrivals.get(t.id) >= 5, "and never waits longer than it may");
    }

    // ------------------------------------------------------------------ coupling

    static void coupling() {
        Yard y = new Yard();
        y.track(0, 0, 0, 40, 0, 0);
        Train t = y.train(20, 0, E, 5);
        Check.equal(6, t.cars().size(), "coupled as they are put down");
        Check.equal(1, y.net.trains().size(), "one train");
        List<Integer> ids = new ArrayList<>();
        for (Car c : t.cars()) ids.add(c.id);
        Train rest = y.net.split(t, 3);
        Check.that(rest != null, "comes apart");
        y.look();
        Check.equal(3, t.cars().size(), "three in front");
        Check.equal(3, rest.cars().size(), "three behind");
        Train one = y.net.couple(rest, true);
        Check.that(one == t, "the one with the engine stays the same train");
        y.look();
        List<Integer> now = new ArrayList<>();
        for (Car c : one.cars()) now.add(c.id);
        Check.equal(ids, now, "in the same order");
        Train left = y.net.take(one, one.cars().get(2));
        y.look();
        Check.equal(2, one.cars().size(), "one taken out of the middle");
        Check.equal(3, left.cars().size(), "what was behind it stays behind");
        // Front to front, and back to back
        Yard z = new Yard();
        z.track(0, 0, 0, 40, 0, 0);
        Train a = z.train(10, 0, E, 2), b = z.train(11, 0, W, 2);
        Check.that(a != null && b != null, "two trains nose to nose");
        Train both = z.net.couple(a, true);
        Check.that(both != null && both.cars().size() == 6, "couple nose to nose");
        z.look();
        int flipped = 0;
        for (Car c : both.cars()) if (c.flipped) flipped++;
        Check.equal(3, flipped, "half of it looks the other way");
    }

    static void byHand() {
        Yard y = new Yard();
        y.track(0, 0, 0, 60, 0, 0);
        y.track(30, 0, 1, 30, 0, 20);
        Train t = y.train(6, 0, E, 2);
        for (int i = 0; i < 400; i++) {
            y.net.drive(t, 1, 1, 1);
            y.run(1, 1);
        }
        Cell c = t.stepCell(t.noseStep());
        Check.equal(30, c.x, "turns right where the driver holds right");
        Check.equal(20, c.z, "and stops at the end of the line");
        y.net.drive(t, -1, 0, 0.3);
        y.run(1, 1);
        for (int i = 0; i < 600; i++) {
            y.net.drive(t, 1, 0, 0.3);
            y.run(1, 1);
        }
        c = t.stepCell(t.noseStep());
        Check.that(c.z == 0 && (c.x == 0 || c.x == 60), "backs up and out again: " + c);
        y.run(200, 1);
        Check.that(t.speed() == 0 && t.mood() == Mood.PARKED, "stands when nobody drives");
    }

    // ------------------------------------------------------------------ several trains

    /** A ring with two stations and signals all round. */
    static Yard ring(int trains, int cars) {
        Yard y = new Yard();
        y.track(0, 0, 0, 60, 0, 0, 60, 0, 30, 0, 0, 30, 0, 0, 0);
        for (int x = 8; x <= 56; x += 12) y.signal(x, 0, E, false);
        for (int x = 52; x >= 4; x -= 12) y.signal(x, 30, W, false);
        y.signal(60, 8, S, false);
        y.signal(60, 20, S, false);
        y.signal(0, 22, N, false);
        y.signal(0, 10, N, false);
        y.station(42, 0, E, "North", 0);
        y.station(18, 30, W, "South", 0);
        int[][] at = {{18, 0, E}, {42, 0, E}, {42, 30, W}, {18, 30, W}, {30, 0, E}, {30, 30, W}};
        for (int i = 0; i < trains; i++) {
            Train t = y.train(at[i][0], at[i][1], at[i][2], cars);
            Check.equal(cars + 1, t.cars().size(), "room for a train on the ring");
            y.go(t, timed("North", 2), timed("South", 2));
        }
        return y;
    }

    static void loop() {
        for (int trains = 1; trains <= 6; trains++) {
            Yard y = ring(trains, trains > 4 ? 2 : 3);
            y.run(6000, 7);
            y.progress(5, trains + " trains on a ring");
            y.run(6000, 7);
            y.progress(5, trains + " trains still on a ring");
        }
    }

    /** One track with a passing place in the middle and a station at each end; trains both ways. */
    static void passing() {
        for (int trains = 2; trains <= 4; trains++) {
            Yard y = new Yard();
            y.track(0, 0, 0, 120, 0, 0);
            for (int[] p : new int[][] {{14, 32}, {50, 70}, {88, 106}}) {
                y.track(p[0], 0, 1, p[0], 0, 3, p[1], 0, 3, p[1], 0, 1);
                for (int z : new int[] {0, 3}) {
                    y.signal(p[1] - 1, z, E, false);
                    y.signal(p[0] + 1, z, W, false);
                }
            }
            y.station(118, 0, E, "East", 1);
            y.station(2, 0, W, "West", 1);
            for (int i = 0; i < trains; i++) {
                Train t = y.train(new int[] {30, 68, 104, 30}[i], i == 3 ? 3 : 0, E, 3);
                Check.equal(4, t.cars().size(), "room at the passing place");
                y.go(t, timed(i % 2 == 0 ? "East" : "West", 3), timed(i % 2 == 0 ? "West" : "East", 3));
            }
            y.run(8000, 2);
            y.progress(2, trains + " trains on one track");
            y.run(8000, 2);
            y.progress(2, trains + " trains still on one track");
        }
    }

    /** Two rings through one crossing, with nothing but signals in front of it. */
    static void crossing() {
        for (boolean chain : new boolean[] {false, true}) {
            Yard y = new Yard();
            y.track(0, 0, 0, 40, 0, 0, 40, 0, 20, 0, 0, 20, 0, 0, 0);
            y.track(20, 0, -20, 20, 0, 10, 60, 0, 10, 60, 0, -20, 20, 0, -20);
            // The second crosses the first at 20,0 and at 40,10
            y.signal(18, 0, E, chain);
            y.signal(22, 0, E, false);
            y.signal(20, -2, S, chain);
            y.signal(20, 2, S, false);
            y.signal(40, 8, S, chain);
            y.signal(40, 12, S, false);
            y.signal(38, 10, E, chain);
            y.signal(42, 10, E, false);
            y.signal(20, 20, W, false);
            y.signal(0, 10, N, false);
            y.signal(60, -5, N, false);
            y.signal(40, -20, W, false);
            y.station(36, 0, E, "One", 0);
            y.station(8, 20, W, "Two", 0);
            y.station(52, 10, E, "Three", 0);
            y.station(28, -20, W, "Four", 0);
            Train[] t = {y.train(36, 0, E, 2), y.train(8, 20, W, 2), y.train(52, 10, E, 2), y.train(28, -20, W, 2)};
            for (int i = 0; i < 4; i++) y.go(t[i], i < 2 ? new Stop[] {timed("One", 1), timed("Two", 1)} : new Stop[] {timed("Three", 1), timed("Four", 1)});
            y.run(9000, 1);
            y.progress(8, "two rings that cross, " + (chain ? "chain" : "plain") + " signals");
        }
    }

    /**
     * Streets of double track, one way each, that cross in a grid; signals before and after every crossing, stations along the way.
     *
     * @param open no signals in front of crossings but plain ones
     */
    static Yard city(long seed, int across, int down, int trains, int longest, boolean open) {
        Random r = new Random(seed);
        Yard y = new Yard();
        int step = 30, w = across * step, h = down * step;
        // Right hand traffic: eastbound south of westbound, southbound west of northbound
        for (int j = 0; j < down; j++) {
            int z = 15 + j * step;
            y.track(0, 0, z + 1, w, 0, z + 1);
            y.track(w, 0, z - 1, 0, 0, z - 1);
            // Turning places at both ends
            y.track(w, 0, z + 1, w + 3, 0, z + 1, w + 3, 0, z - 1, w, 0, z - 1);
            y.track(0, 0, z - 1, -3, 0, z - 1, -3, 0, z + 1, 0, 0, z + 1);
        }
        for (int i = 0; i < across; i++) {
            int x = 15 + i * step;
            y.track(x - 1, 0, 0, x - 1, 0, h);
            y.track(x + 1, 0, h, x + 1, 0, 0);
            y.track(x - 1, 0, h, x - 1, 0, h + 3, x + 1, 0, h + 3, x + 1, 0, h);
            y.track(x + 1, 0, 0, x + 1, 0, -3, x - 1, 0, -3, x - 1, 0, 0);
        }
        List<int[]> spots = new ArrayList<>();
        for (int i = 0; i < across; i++) {
            for (int j = 0; j < down; j++) {
                int x = 15 + i * step, z = 15 + j * step;
                y.signal(x - 3, z + 1, E, !open);
                y.signal(x + 4, z + 1, E, false);
                y.signal(x + 3, z - 1, W, !open);
                y.signal(x - 4, z - 1, W, false);
                y.signal(x - 1, z - 3, S, !open);
                y.signal(x - 1, z + 4, S, false);
                y.signal(x + 1, z + 3, N, !open);
                y.signal(x + 1, z - 4, N, false);
                spots.add(new int[] {x - 5, z + 1, E});
                spots.add(new int[] {x + 5, z - 1, W});
                spots.add(new int[] {x - 1, z - 5, S});
                spots.add(new int[] {x + 1, z + 5, N});
            }
        }
        java.util.Collections.shuffle(spots, r);
        int names = Math.max(2, Math.min(spots.size() - 1, trains)), n = 0;
        for (int i = 0; i < names; i++) y.station(spots.get(i)[0], spots.get(i)[1], spots.get(i)[2], "S" + i % Math.max(2, names * 3 / 4), 2);
        java.util.Collections.shuffle(spots, r);
        for (int[] s : spots) {
            if (n == trains) break;
            Train t = y.train(s[0], s[1], s[2], r.nextInt(longest + 1));
            if (t == null) continue;
            n++;
            Stop[] stops = new Stop[2 + r.nextInt(3)];
            for (int k = 0; k < stops.length; k++) {
                String name;
                do name = "S" + r.nextInt(Math.max(2, names * 3 / 4)); while (k > 0 && name.equals(stops[k - 1].station) || k == stops.length - 1 && name.equals(stops[0].station) && k > 1);
                stops[k] = timed(name, 1 + r.nextInt(3));
            }
            y.go(t, stops);
        }
        return y;
    }

    static void grid() {
        for (int seed = 0; seed < 14; seed++) {
            boolean open = seed % 2 == 1;
            // At most half of the places in front of crossings are full: a grid with a train in every one can't move at all
            int across = 2 + seed % 3, down = 2 + seed % 2;
            Yard y = city(seed, across, down, Math.min(6 + seed * 2, across * down * 2), seed % 3 == 0 ? 7 : 4, open);
            int cars = y.cars();
            y.run(6000, 17);
            y.progress(1, "city " + seed);
            y.run(10000, 17);
            y.progress(2, "city " + seed + " later");
            Check.equal(cars, y.cars(), "no car is lost or made");
        }
    }

    /** Lines between random towns, single track with passing places here and there, signals wherever: nobody planned this. */
    static Yard tangle(long seed, int size, int trains) {
        Random r = new Random(seed);
        Yard y = new Yard();
        int step = 24;
        List<int[]> spots = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                for (int way = 0; way < 2; way++) {
                    if (way == 0 ? i == size - 1 : j == size - 1) continue;
                    if (r.nextInt(5) == 0) continue;
                    int x = i * step, z = j * step, dx = way == 0 ? 1 : 0, dz = 1 - dx;
                    y.track(x, 0, z, x + dx * step, 0, z + dz * step);
                    int there = way == 0 ? E : S, back = there + 2 & 3;
                    if (r.nextInt(3) > 0) {
                        // A passing place, with signals out of it
                        y.track(x + dx * 5 + dz, 0, z + dz * 5 + dx, x + dx * 5 + dz * 2, 0, z + dz * 5 + dx * 2,
                                x + dx * 19 + dz * 2, 0, z + dz * 19 + dx * 2, x + dx * 19 + dz, 0, z + dz * 19 + dx);
                        for (int side = 0; side <= 2; side += 2) {
                            y.signal(x + dx * 18 + dz * side, z + dz * 18 + dx * side, there, false);
                            y.signal(x + dx * 6 + dz * side, z + dz * 6 + dx * side, back, false);
                        }
                    } else if (r.nextInt(2) == 0) {
                        y.signal(x + dx * 22, z + dz * 22, there, r.nextBoolean());
                        y.signal(x + dx * 2, z + dz * 2, back, r.nextBoolean());
                    }
                    spots.add(new int[] {x + dx * 16, z + dz * 16, there});
                    spots.add(new int[] {x + dx * 8, z + dz * 8, back});
                }
            }
        }
        java.util.Collections.shuffle(spots, r);
        int names = Math.max(3, spots.size() / 4), n = 0;
        for (int i = 0; i < names; i++) y.station(spots.get(i)[0], spots.get(i)[1], spots.get(i)[2], "S" + i, r.nextInt(3));
        for (int i = names; i < spots.size() && n < trains; i++) {
            Train t = y.train(spots.get(i)[0], spots.get(i)[1], spots.get(i)[2], r.nextInt(5));
            if (t == null) continue;
            n++;
            int a = r.nextInt(names), b = (a + 1 + r.nextInt(names - 1)) % names;
            y.go(t, timed("S" + a, 1 + r.nextInt(4)), timed("S" + b, 1 + r.nextInt(4)));
        }
        return y;
    }

    static void tangles() {
        int trains = 0, late = 0;
        for (int seed = 0; seed < 24; seed++) {
            Yard y = tangle(seed, 3 + seed % 3, 3 + seed % 9);
            int cars = y.cars();
            y.run(8000, 13);
            y.arrivals.clear();
            y.run(8000, 13);
            Check.equal(cars, y.cars(), "no car is lost or made");
            for (Train t : y.net.trains()) {
                trains++;
                if (y.arrivals.getOrDefault(t.id, 0) == 0) late++;
            }
        }
        System.out.printf("      random track: %d of %d trains found no way or no room in 400 s%n", late, trains);
    }

    /** The same railway run twice does the same to the last unit. */
    static void sameAgain() {
        Yard a = city(3, 3, 3, 14, 5, true), b = city(3, 3, 3, 14, 5, true);
        for (int i = 0; i < 40; i++) {
            a.run(100, 1000);
            b.run(100, 1000);
            Check.equal(a.hash(), b.hash(), "two runs agree after " + (i + 1) * 100 + " ticks");
        }
    }

    /** Rails and signals taken away and put back while trains run: nothing touches, nothing is lost, and it all gets going again. */
    static void roadworks() {
        for (int seed = 0; seed < 8; seed++) {
            Random r = new Random(seed);
            Yard y = city(seed, 3, 2, 8, 4, seed % 2 == 0);
            int cars = y.cars();
            for (int round = 0; round < 60; round++) {
                List<Cell> all = new ArrayList<>(y.net.graph.cells());
                all.sort((p, q) -> p.x != q.x ? p.x - q.x : p.z - q.z);
                List<int[]> out = new ArrayList<>();
                int n = 1 + r.nextInt(4);
                for (int i = 0; i < n; i++) {
                    Cell c = all.get(r.nextInt(all.size()));
                    if (!y.net.graph.remove(c.x, c.y, c.z)) continue;
                    out.add(new int[] {c.x, c.y, c.z, c.shape()});
                }
                y.run(40 + r.nextInt(60), 3);
                for (int[] c : out) y.net.graph.put(c[0], c[1], c[2], c[3], true);
                y.run(40, 3);
            }
            Check.equal(cars, y.cars(), "no car is lost");
            y.arrivals.clear();
            y.run(9000, 9);
            y.progress(1, "after the roadworks, city " + seed);
        }
    }

    /** Cars coupled, uncoupled, taken out and driven about by hand among trains that run by themselves: nothing touches, nothing is lost. */
    static void shunting() {
        for (int seed = 0; seed < 10; seed++) {
            Random r = new Random(seed);
            Yard y = city(seed, 3, 2, 7, 5, seed % 2 == 0);
            int cars = y.cars(), taken = 0, split = 0, joined = 0;
            Train hand = null;
            for (int step = 0; step < 900; step++) {
                List<Train> all = new ArrayList<>(y.net.trains());
                Train t = all.get(r.nextInt(all.size()));
                switch (r.nextInt(9)) {
                    case 0 -> {
                        if (y.net.split(t, 1 + r.nextInt(Math.max(1, t.cars().size() - 1))) != null) split++;
                    }
                    case 1, 2 -> {
                        if (y.net.couple(t, r.nextBoolean()) != null) joined++;
                    }
                    case 3 -> {
                        if (t.cars().size() > 2 && r.nextInt(4) == 0) {
                            y.net.take(t, t.cars().get(r.nextInt(t.cars().size())));
                            taken++;
                        }
                    }
                    case 4 -> hand = t;
                    case 5 -> {
                        if (t.auto()) y.net.stop(t);
                        else if (!t.stops().isEmpty()) y.net.start(t);
                    }
                    default -> {
                    }
                }
                y.last.clear();
                int push = r.nextInt(5) == 0 ? -1 : 1, steer = r.nextInt(3) - 1, n = 1 + r.nextInt(25);
                for (int i = 0; i < n; i++) {
                    if (hand != null && y.net.train(hand.id) == hand) y.net.drive(hand, push, steer, 0.6);
                    y.run(1, 4);
                }
                int held = 0;
                for (Train o : y.net.trains()) {
                    Check.that(!o.cars().isEmpty(), "no train without cars");
                    for (long i = o.firstStep(); i < o.endStep(); i++) Check.that(o.stepCell(i).user() == o, "the track under a train is its own");
                    held += o.cars().size();
                }
                Check.equal(cars - taken, held, "every car is in one train");
            }
            Check.that(split > 5 && joined > 5, "there was some shunting: " + split + " " + joined);
        }
    }

    static void saving() {
        Yard y = city(7, 3, 2, 9, 5, false);
        y.run(700, 50);
        byte[] kept = y.net.write();
        Yard z = new Yard();
        z.net.read(kept);
        z.net.settle();
        Check.equal(y.net.trains().size(), z.net.trains().size(), "as many trains");
        Check.equal(y.net.graph.size(), z.net.graph.size(), "as much track");
        Check.equal(y.net.graph.describe(), z.net.graph.describe(), "the same pieces");
        for (Train t : y.net.trains()) {
            Train o = z.net.train(t.id);
            Check.equal(t.name, o.name, "name");
            Check.equal(t.stops().size(), o.stops().size(), "route");
            Check.equal(t.auto(), o.auto(), "running");
            Check.equal(t.cars().size(), o.cars().size(), "cars");
            for (int i = 0; i < t.cars().size(); i++) Check.equal(t.cars().get(i).id, o.cars().get(i).id, "the same cars in the same order");
            float[] a = Yard.spot(t, t.nose()), b = Yard.spot(o, o.nose());
            Check.near(0, Math.abs(a[0] - b[0]) + Math.abs(a[2] - b[2]), 1e-3, "in the same place");
        }
        z.look();
        z.run(6000, 5);
        z.progress(1, "after loading");
    }

    static void benchmark() {
        Yard y = city(42, 8, 7, 100, 9, false);
        y.run(1500, 1_000_000);
        long start = System.nanoTime(), worst = 0;
        int n = 4000;
        for (int i = 0; i < n; i++) {
            long t = System.nanoTime();
            y.net.tick();
            worst = Math.max(worst, System.nanoTime() - t);
        }
        double us = (System.nanoTime() - start) / 1e3 / n;
        int going = 0;
        for (Train t : y.net.trains()) if (t.speed() > 0) going++;
        System.out.printf("rail: %d trains, %d cars, %,d rails: %.0f us a tick, slowest %.1f ms, %d moving%n", y.net.trains().size(), y.cars(),
                y.net.graph.size(), us, worst / 1e6, going);
        start = System.nanoTime();
        for (int i = 0; i < 200; i++) {
            y.net.graph.remove(40, 0, 14);
            y.net.settle();
            y.net.graph.put(40, 0, 14, RailGraph.EW, true);
            y.net.settle();
        }
        System.out.printf("rail: one rail taken or put back: %.0f us%n", (System.nanoTime() - start) / 1e3 / 400);
    }

    private RailChecks() {}
}
