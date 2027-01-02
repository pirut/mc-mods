package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Course;
import io.github.pirut.clamorworks.core.rail.Mood;
import io.github.pirut.clamorworks.core.rail.Portals;
import io.github.pirut.clamorworks.core.rail.RailCurve;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.RailGraph.Cell;
import io.github.pirut.clamorworks.core.rail.RailGraph.Station;
import io.github.pirut.clamorworks.core.rail.RailNet;
import io.github.pirut.clamorworks.core.rail.Ride;
import io.github.pirut.clamorworks.core.rail.Squares;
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

    /** What the next yards are built of. */
    private enum Laying {
        PLAIN, FAST,
        /** Now this, now that. */
        PATCHY;

        boolean fast(int x, int z) {
            return this == FAST || this == PATCHY && ((x >> 4) * 31 + (z >> 4) * 17 & 3) > 0;
        }
    }

    private static Laying laying = Laying.PLAIN;
    /** The next yards have a portal in place of every rail at these x, in order; what lies behind each is another world, by turns. */
    private static int[] cuts = {};

    /** A place to stand on: a rail, or half a portal. */
    private record Place(int w, int x, int y, int z, int mouth) {
        static Place of(Cell c) {
            return new Place(c.w, c.x, c.y, c.z, c.mouth());
        }
    }

    /** A railway under test: builds track from rows of points, runs it and watches it. */
    private static final class Yard implements RailNet.Host {
        final RailNet net = new RailNet(this);
        final Map<Integer, Integer> arrivals = new HashMap<>();
        final Map<Integer, Station> last = new HashMap<>();
        final Map<Long, Integer> shapes = new HashMap<>();
        boolean fuel = true, low;
        /** Nobody meddles with trains or track: brakes never have to do more than they can, and signals hold. */
        boolean calm;
        long burned;
        int ticks;
        final int[] cut = cuts;
        final Map<Integer, double[]> stood = new HashMap<>();

        int w(int x) {
            int n = 0;
            for (int c : cut) if (x > c) n++;
            return n % 2;
        }

        boolean cut(int x) {
            for (int c : cut) if (x == c) return true;
            return false;
        }

        /** The portal in place of a rail. */
        boolean portal(int x, int y, int z) {
            return net.graph.join(w(x - 1), x - 1, y, z, E, w(x + 1), x + 1, y, z, W);
        }

        @Override
        public int fuel(Train train, Car engine) {
            if (!fuel) return 0;
            burned++;
            return 1600;
        }

        @Override
        public boolean low(Train train) {
            return low;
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
                if (cut(c[0])) {
                    Check.equal(RailGraph.EW, shape, "portals only on a straight");
                    portal(c[0], y, c[2]);
                } else if (net.graph.get(w(c[0]), c[0], y, c[2]) == null) {
                    net.graph.put(w(c[0]), c[0], y, c[2], shape, true, laying.fast(c[0], c[2]));
                }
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
            net.graph.signal(w(x), x + DX[r], 0, z + DZ[r], dir, chain ? RailGraph.CHAIN : RailGraph.PLAIN);
        }

        Station station(int x, int z, int dir, String name, int limit) {
            int r = dir + 1 & 3;
            Station s = net.graph.station(w(x), x + DX[r], 0, z + DZ[r], dir);
            s.name = name;
            s.limit = limit;
            return s;
        }

        /** An engine and some cars, its front on a rail. Null if there is no room. */
        Train train(int x, int z, int dir, int cars) {
            net.settle();
            Cell c = net.graph.get(w(x), x, 0, z);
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
                Map<Integer, Double> speeds = new HashMap<>();
                for (Train t : net.trains()) {
                    noses.put(t.id, t.nose());
                    laid.put(t.id, t.relaid());
                    speeds.put(t.id, t.speed());
                }
                net.tick();
                ticks++;
                if (cut.length > 0) roll();
                for (Train t : net.trains()) {
                    Station s = t.station();
                    if (s != last.get(t.id)) {
                        if (s != null) arrivals.merge(t.id, 1, Integer::sum);
                        last.put(t.id, s);
                    }
                    if (laid.get(t.id) == t.relaid()) {
                        long by = t.nose() - noses.get(t.id);
                        Check.that(by >= 0 && by <= net.top(true) * 1.16 * RailGraph.BLOCK, "no train jumps: " + by);
                    }
                    if (calm && speeds.containsKey(t.id)) {
                        double brake = Train.BRAKE * net.brakes;
                        Check.that(t.onFast() || t.speed() <= t.top(net, false) + brake + 1e-9, "fast only on fast track: " + t.speed());
                        Check.that(speeds.get(t.id) - t.speed() <= brake * 2 + 1e-9, "brakes in time: " + speeds.get(t.id) + " to " + t.speed());
                    }
                }
                if (ticks % lookEvery == 0) look();
            }
        }

        /** Cars go through portals in one piece: no jump but the one from the middle of one portal to the middle of the other. */
        void roll() {
            double[] f = new double[3], b = new double[3], m = new double[3];
            for (Train t : net.trains()) {
                Course way = new Course.Of().on(t);
                long at = t.nose();
                for (Car c : t.cars()) {
                    long middle = at - c.kind.length / 2, step = way.step(middle);
                    at -= c.kind.length;
                    way.point(step, middle + RailGraph.BLOCK / 2, f);
                    way.point(step, middle - RailGraph.BLOCK / 2, b);
                    way.point(step, middle, m);
                    double long_ = Math.sqrt((f[0] - b[0]) * (f[0] - b[0]) + (f[1] - b[1]) * (f[1] - b[1]) + (f[2] - b[2]) * (f[2] - b[2]));
                    Check.that(long_ > 0.6 && long_ < 1.25, "a car stays as long as it is: " + long_);
                    int w = t.stepCell(step).w;
                    double[] was = stood.put(c.id, new double[] {m[0], m[1], m[2], w});
                    if (was == null) continue;
                    if (was[3] == w) {
                        double by = Math.sqrt((was[0] - m[0]) * (was[0] - m[0]) + (was[1] - m[1]) * (was[1] - m[1]) + (was[2] - m[2]) * (was[2] - m[2]));
                        Check.that(by <= 3.6, "a car jumps by " + by + " at " + t.stepCell(step));
                    } else {
                        // Both sides of a yard's portals have the same numbers
                        double by = Math.abs(was[0] - m[0]) + Math.abs(was[2] - m[2]);
                        Check.that(by <= 3.6 && Math.abs(was[1] - m[1]) < 1e-3, "through a portal and on: " + by);
                        crossings++;
                    }
                }
            }
        }

        int crossings;

        /** The same railway after the game was saved and loaded. */
        Yard again() {
            Yard z = new Yard();
            z.net.read(net.write(), c -> {
                throw new AssertionError("car " + c.id + " is lost");
            });
            z.net.top = net.top;
            z.net.pull = net.pull;
            z.arrivals.putAll(arrivals);
            z.stood.putAll(stood);
            z.crossings = crossings;
            for (Train t : net.trains()) if (t.station() == last.get(t.id)) z.last.put(t.id, z.net.train(t.id).station());
            return z;
        }

        /** Looks at the trains from outside: no rail under two of them, no two cars near each other, every car on the rails. */
        void look() {
            Map<Place, Train> under = new HashMap<>();
            List<float[]> spots = new ArrayList<>();
            List<Train> whose = new ArrayList<>();
            for (Train t : net.trains()) {
                Check.that(t.endStep() > t.firstStep(), "a train has track");
                for (long i = t.firstStep(); i < t.endStep(); i++) {
                    Cell c = t.stepCell(i);
                    if (i > t.firstStep() && t.mood() != Mood.BROKEN_TRACK) Check.that(t.stepCell(i - 1).link(t.stepWay(i - 1) >> 2 & 3) == c, "its track hangs together");
                    if (t.stepStart(i) >= t.nose()) continue;
                    Train o = under.put(Place.of(c), t);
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
            if (calm) for (RailGraph.Signal s : net.graph.signals()) if (s.section() != null) Check.that(s.section().trains().size() <= 1, "nobody goes past a red signal");
            for (int i = 0; i < spots.size(); i++) {
                for (int k = i + 1; k < spots.size(); k++) {
                    if (whose.get(i) == whose.get(k)) continue;
                    float[] a = spots.get(i), b = spots.get(k);
                    if (a[3] != b[3]) continue;
                    double d = (a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]);
                    Check.that(d > 0.49, "cars keep apart: " + whose.get(i) + " " + whose.get(k) + " " + Math.sqrt(d));
                }
            }
        }

        static float[] spot(Train t, long at) {
            Course.Of way = new Course.Of().on(t);
            double[] p = new double[3];
            way.point(way.step(at), at, p);
            return new float[] {(float) p[0], (float) p[1], (float) p[2], way.world(way.step(at))};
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
            List<int[]> gates = new ArrayList<>();
            for (int step = 0; step < 220; step++) {
                int x = r.nextInt(9), z = r.nextInt(9), y = r.nextInt(6) == 0 ? 1 : 0;
                long k = RailGraph.key(x, y, z);
                int what = r.nextInt(10);
                if (what < 7) {
                    if (posts.containsKey(k)) continue;
                    int shape = r.nextInt(4) == 0 ? r.nextInt(10) : r.nextInt(2);
                    boolean bendy = shape > 5 || r.nextInt(5) > 0, fast = r.nextInt(3) == 0;
                    a.put(x, y, z, shape, bendy, fast);
                    rails.put(k, new int[] {x, y, z, shape, bendy ? 1 : 0, fast ? 1 : 0});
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
                if (round % 2 == 0 && r.nextInt(6) == 0) {
                    // Portals between any two places, in the same world or in two; whatever was there leads nowhere any more
                    int[] g = {0, r.nextInt(9), 0, r.nextInt(9), r.nextInt(4), 0, r.nextInt(9), 0, r.nextInt(9), r.nextInt(4)};
                    if (g[1] == g[6] && g[3] == g[8]) continue;
                    gates.removeIf(o -> touch(o, 0, g, 0) || touch(o, 0, g, 5) || touch(o, 5, g, 0) || touch(o, 5, g, 5));
                    a.join(g[0], g[1], g[2], g[3], g[4], g[5], g[6], g[7], g[8], g[9]);
                    gates.add(g);
                } else if (!gates.isEmpty() && r.nextInt(12) == 0) {
                    int[] g = gates.remove(r.nextInt(gates.size()));
                    int o = r.nextInt(2) * 5;
                    Check.that(a.unjoin(g[o], g[o + 1], g[o + 2], g[o + 3], g[o + 4]), "there was a portal");
                }
                if (r.nextInt(4) == 0) a.settle();
            }
            a.settle();
            RailGraph b = new RailGraph();
            java.util.Collections.shuffle(gates, r);
            for (int[] g : gates) b.join(g[5], g[6], g[7], g[8], g[9], g[0], g[1], g[2], g[3], g[4]);
            for (int[] p : posts.values()) b.signal(p[0], p[1], p[2], p[3], p[4]);
            for (int[] c : rails.values()) b.put(c[0], c[1], c[2], c[3], c[4] == 1, c[5] == 1);
            b.settle();
            String[] want = b.describe().split("\n"), got = a.describe().split("\n");
            Check.equal(want.length, got.length, "as many rails, round " + round);
            for (int i = 0; i < want.length; i++) Check.equal(want[i], got[i], "track built bit by bit, round " + round);
        }
    }

    private static boolean touch(int[] a, int i, int[] b, int k) {
        for (int n = 0; n < 5; n++) if (a[i + n] != b[k + n]) return false;
        return true;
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
        Check.that(fastest > 0.85 && fastest <= Train.PLAIN, "at a good pace: " + fastest);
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

    /** Runs a full train some way from station to station: ticks to plain top speed, to high-speed top speed (0 if it never was that fast), and all in all. */
    private static int[] dash(Laying on, int length, int cars, double top, double pull, double brakes) {
        laying = on;
        try {
            Yard y = new Yard();
            y.calm = true;
            y.net.top = top;
            y.net.pull = pull;
            y.net.brakes = brakes;
            y.track(0, 0, 0, length + 60, 0, 0);
            y.station(40, 0, E, "A", 0);
            Station b = y.station(length + 40, 0, E, "B", 0);
            Train t = y.train(40, 0, E, cars);
            for (Car c : t.cars()) c.load = 1;
            y.go(t, timed("A", 1), timed("B", 9));
            while (t.speed() == 0) y.run(1, 1);
            int[] out = new int[3];
            while (t.station() != b) {
                y.run(1, 3);
                out[2]++;
                if (out[0] == 0 && t.speed() >= y.net.top(false) * 0.995) out[0] = out[2];
                if (out[1] == 0 && t.speed() >= y.net.top(true) * 0.995) out[1] = out[2];
                Check.that(out[2] < 6000, "gets there: " + y.moods());
            }
            Check.near(length + 41, Yard.spot(t, t.nose())[0], 1e-4, "stops on the mark");
            return out;
        } finally {
            laying = Laying.PLAIN;
        }
    }

    /** How quick trains feel: what the spec asks of one engine with two full cars, and of research. */
    static void speeds() {
        int[] plain = dash(Laying.PLAIN, 600, 2, 1, 1, 1), fast = dash(Laying.FAST, 600, 2, 1, 1, 1);
        String said = String.format("plain top speed after %.1f s, high-speed after %.1f s; 600 blocks in %.1f and %.1f s", plain[0] / 20.0, fast[1] / 20.0, plain[2] / 20.0, fast[2] / 20.0);
        System.out.println("      " + said);
        Check.that(plain[0] > 64 && plain[0] < 92, said);
        Check.that(fast[1] > 150 && fast[1] < 200, said);
        Check.that(plain[1] == 0 && plain[2] >= 1.75 * fast[2], said);
        // All there is to research, and with a longer train
        int[] best = dash(Laying.FAST, 600, 2, 1.5, 2, 1.5), old = dash(Laying.PLAIN, 600, 2, 1.5, 2, 1.5), ten = dash(Laying.FAST, 600, 10, 1, 1, 1), slow = dash(Laying.PLAIN, 600, 10, 1, 1, 1);
        // Getting going and stopping cost the quick one more: the longer the line, the better
        double far = dash(Laying.PLAIN, 1000, 2, 1, 1, 1)[2] / (double) dash(Laying.FAST, 1000, 2, 1, 1, 1)[2];
        Check.that(far >= 1.9, "twice as quick on a long line: " + far);
        System.out.printf("      with all research 600 blocks in %.1f and %.1f s, high-speed top after %.1f s; ten full cars in %.1f and %.1f s; over 1000 blocks %.2f times as quick%n", old[2] / 20.0, best[2] / 20.0, best[1] / 20.0,
                slow[2] / 20.0, ten[2] / 20.0, far);
        Check.that(best[1] > 0 && best[2] < fast[2] && old[2] < plain[2], "research makes both quicker");
        Check.that(ten[2] * 1.2 < slow[2], "a long train gains by it too");
        // The way it takes to stop
        laying = Laying.FAST;
        Yard y = new Yard();
        y.calm = true;
        y.track(0, 0, 0, 600, 0, 0);
        laying = Laying.PLAIN;
        Train t = y.train(40, 0, E, 2);
        while (t.speed() < Train.FAST - 1e-9) {
            y.net.drive(t, 1, 0, 99);
            y.run(1, 5);
        }
        long from = t.nose();
        y.run(1, 1);
        while (t.speed() > 0) y.run(1, 1);
        double way = (t.nose() - from) / (double) RailGraph.BLOCK;
        Check.that(way > 44 && way < 50, "a stop from high speed takes " + way + " blocks");
    }

    /** Lines of both kinds of rail with bends and hills in them, all sorts of trains, research and fuel: never fast on the wrong track, never past the mark. */
    static void fastAndSlow() {
        for (int seed = 0; seed < 40; seed++) {
            Random r = new Random(seed);
            laying = seed % 4 == 0 ? Laying.FAST : Laying.PATCHY;
            Yard y = new Yard();
            y.calm = true;
            y.net.top = 1 + r.nextInt(4) * 0.25;
            y.net.pull = 1 + r.nextInt(5) * 0.5;
            y.net.brakes = 1 + r.nextInt(3) * 0.25;
            int a = 60 + r.nextInt(200), b = 30 + r.nextInt(120);
            y.track(0, 0, 0, a, 0, 0, a, 0, b, a + 40, 0, b, a + 60, 6, b, a + 90, 6, b, a + 120, 0, b, a + 300, 0, b);
            laying = Laying.PLAIN;
            y.station(34, 0, E, "A", 0);
            y.station(34, 0, W, "A", 0);
            y.station(a + 120 + r.nextInt(180), b, E, "B", 0);
            int cars = r.nextInt(14);
            Train t = y.train(34, 0, E, cars);
            if (r.nextInt(3) == 0) y.net.place(y.net.graph.get(34 - 2 * cars - 2, 0, 0), E, y.net.newCar(CarKind.ENGINE));
            y.net.couple(t, false);
            for (Car c : t.cars()) {
                c.load = r.nextDouble();
                c.pull = 1 + r.nextDouble() * 0.3;
                c.top = 1 + r.nextDouble() * 0.15;
            }
            y.go(t, timed("B", 1), timed("A", 1));
            for (int i = 0; i < 4000; i++) {
                y.run(1, 11);
                Station s = t.station();
                if (s != null) Check.near(s.dir == E ? s.x + 1 : s.x, Yard.spot(t, t.nose())[0], 1e-4, "its front is at the end of the rail beside the post");
            }
            Check.that(y.arrivals.getOrDefault(t.id, 0) >= 2, "goes there and back: " + seed + " " + y.moods());
        }
    }

    /** Signals that are shut at any moment, before trains as fast as they get: those that can't stop any more have the track behind it already, the others stop. */
    static void redAhead() {
        for (int seed = 0; seed < 30; seed++) {
            Random r = new Random(seed);
            laying = Laying.FAST;
            Yard y = new Yard();
            y.calm = true;
            y.net.top = 1.5;
            y.net.pull = 3;
            y.net.brakes = 1 + seed % 3 * 0.25;
            y.track(0, 0, 0, 900, 0, 0);
            laying = Laying.PLAIN;
            y.station(30, 0, E, "A", 0);
            Station b = y.station(890, 0, E, "B", 0);
            List<RailGraph.Signal> all = new ArrayList<>();
            for (int x = 50; x < 880; x += 4 + r.nextInt(60)) {
                y.signal(x, 0, E, r.nextInt(4) == 0);
                all.add(y.net.graph.signalAt(x, 0, 1));
            }
            Train t = y.train(30, 0, E, r.nextInt(8));
            y.go(t, timed("A", 1), timed("B", 30));
            for (int i = 0; i < 2400; i++) {
                if (i % 7 == 0) {
                    RailGraph.Signal s = all.get(r.nextInt(all.size()));
                    s.shut = !s.shut && i < 1200;
                }
                Map<RailGraph.Signal, Boolean> mine = new HashMap<>();
                for (RailGraph.Signal s : all) if (s.shut) mine.put(s, s.cell().user() == t);
                y.run(1, 1);
                for (RailGraph.Signal s : mine.keySet()) Check.that(mine.get(s) || s.cell().user() != t, "a shut signal keeps the track behind it");
                if (i == 1200) for (RailGraph.Signal s : all) s.shut = false;
            }
            Check.that(t.station() == b, "and gets there when all are open: " + y.moods());
        }
    }

    /** Two ways to the same place: the one that takes less time is picked, not the shorter one. */
    static void byTime() {
        for (int round = 0; round < 12; round++) {
            int way = 120 + round * 40, off = 4 + round * 12;
            int[] took = new int[2];
            boolean[] first = new boolean[3];
            for (int which = 0; which < 3; which++) {
                // Straight on over plain rail, or round by high-speed rail; then each of them alone
                Yard y = new Yard();
                y.calm = true;
                y.track(0, 0, 0, 40, 0, 0);
                if (which != 1) y.track(40, 0, 0, 40 + way, 0, 0);
                y.track(40 + way, 0, 0, 90 + way, 0, 0);
                laying = Laying.FAST;
                if (which != 0) {
                    y.track(40, 0, 1, 40, 0, off, 40 + way, 0, off, 40 + way, 0, 1);
                    if (which == 1) {
                        y.net.graph.put(40, 0, 0, RailGraph.SW, true);
                        y.net.graph.put(40 + way, 0, 0, RailGraph.SE, true);
                    }
                }
                laying = Laying.PLAIN;
                y.station(20, 0, E, "A", 0);
                Station b = y.station(80 + way, 0, E, "B", 0);
                Train t = y.train(20, 0, E, 3);
                y.go(t, timed("A", 1), timed("B", 50));
                int n = 0;
                boolean round2 = false;
                for (; t.station() != b; n++) {
                    y.run(1, 9);
                    round2 |= t.stepCell(t.noseStep()).z > 2;
                    Check.that(n < 4000, "gets there " + which + ": " + y.moods());
                }
                if (which == 2) Check.that(n <= Math.min(took[0], took[1]) * 1.1 + 5, "takes the quicker way: " + n + " of " + took[0] + " and " + took[1]);
                else took[which] = n;
                first[which] = round2;
            }
            if (round == 0) Check.that(!first[2] || took[1] < took[0], "not round a corner for nothing");
        }
    }

    /** What the game asks about the track before a train: its cells hang together, and it can be held back in time from any place on them. */
    static void ahead() {
        laying = Laying.FAST;
        Yard y = city(23, 3, 2, 8, 4, false);
        laying = Laying.PLAIN;
        y.net.top = 1.5;
        y.net.pull = 2;
        int seen = 0;
        for (int i = 0; i < 400; i++) {
            y.run(7, 50);
            for (Train t : y.net.trains()) {
                List<Cell> way = new ArrayList<>();
                y.net.ahead(t, 60, way::add);
                Check.that(way.get(0) == t.stepCell(t.noseStep()) && way.size() <= 60, "begins under the front");
                for (int k = 1; k < way.size(); k++) {
                    boolean joined = false;
                    for (int s = 0; s < 4; s++) joined |= way.get(k - 1).link(s) == way.get(k);
                    Check.that(joined, "one rail after the other: " + way.get(k - 1) + " " + way.get(k));
                }
                seen += way.size();
                if (t.goal() != null && way.size() < 60) Check.that(way.get(way.size() - 1) == t.goal().cell(), "up to the station");
            }
        }
        Check.that(seen > 50_000, "most of them know where they go");
        // Land that is only there up to some block, and further with every second
        Yard z = new Yard();
        z.calm = true;
        z.net.top = 1.5;
        z.net.pull = 3;
        laying = Laying.FAST;
        z.track(0, 0, 0, 900, 0, 0);
        laying = Laying.PLAIN;
        Train t = z.train(20, 0, E, 1);
        double edge = 60;
        for (int i = 0; i < 2000; i++) {
            if (i % 40 == 39 && edge < 800) edge += 16 * (i / 40 % 5);
            z.net.drive(t, 1, 0, 99);
            z.net.stopWithin(t, edge - Yard.spot(t, t.nose())[0]);
            z.run(1, 20);
            Check.that(Yard.spot(t, t.nose())[0] <= edge + Train.BRAKE, "not past the edge");
        }
        Check.near(edge, Yard.spot(t, t.nose())[0], Train.BRAKE, "but up to it");
    }

    /** Lines of a route that are only for now and then. */
    static void nowAndThen() {
        Yard y = new Yard();
        y.track(0, 0, 0, 60, 0, 0, 60, 0, 30, 0, 0, 30, 0, 0, 0);
        y.station(20, 0, E, "A", 0);
        y.station(50, 0, E, "B", 0);
        y.station(40, 30, W, "Coal", 0);
        Station c = y.station(10, 30, W, "Yard", 0);
        Train t = y.train(20, 0, E, 2);
        y.go(t, timed("A", 1), timed("B", 1), new Stop("Coal", Stop.Leave.TIME, 1, 0, Stop.When.LOW_FUEL), new Stop("Yard", Stop.Leave.TIME, 1, 0, Stop.When.SIGNAL));
        List<String> been = new ArrayList<>();
        for (int i = 0; i < 9000; i++) {
            y.run(1, 50);
            y.low = i >= 3000 && i < 6000;
            c.signalled = i >= 6000;
            if (t.station() != null && (been.isEmpty() || !been.get(been.size() - 1).equals(t.station().name))) been.add(t.station().name);
        }
        String all = String.join(" ", been);
        int coal = all.indexOf("Coal"), yard = all.indexOf("Yard");
        Check.that(all.startsWith("A B A B") && coal > 0 && yard > coal && all.indexOf("Coal", yard) < 0, "goes there only when it should: " + all);
        Check.that(all.contains("B Coal A") && all.contains("B Yard A"), "in the order of the route: " + all);
        y.low = true;
        Yard z = new Yard();
        z.net.read(y.net.write());
        Check.that(z.net.train(t.id).stops().get(2).when == Stop.When.LOW_FUEL && z.net.train(t.id).stops().get(3).when == Stop.When.SIGNAL, "and that is saved");
        // Nowhere else to go: it stays
        Yard w = new Yard();
        w.track(0, 0, 0, 100, 0, 0);
        Station a = w.station(20, 0, E, "A", 0);
        w.station(80, 0, E, "Coal", 0);
        Train s = w.train(20, 0, E, 1);
        w.go(s, timed("A", 1), new Stop("Coal", Stop.Leave.TIME, 1, 0, Stop.When.LOW_FUEL));
        w.run(600, 20);
        Check.that(s.station() == a, "stays where it is");
        w.low = true;
        w.run(300, 20);
        Check.that(s.station() != a, "until there is a reason to go");
    }

    /** Cities of high-speed rail and of both kinds, with everything researched: nothing touches, nobody passes a red signal, all get on. */
    static void fastCity() {
        for (int seed = 20; seed < 28; seed++) {
            laying = seed % 2 == 0 ? Laying.FAST : Laying.PATCHY;
            Yard y = city(seed, 2 + seed % 3, 2 + seed % 2, 9, seed % 3 == 0 ? 7 : 4, seed % 4 > 1);
            laying = Laying.PLAIN;
            y.calm = true;
            y.net.top = 1.5;
            y.net.pull = 2;
            y.net.brakes = seed % 3 == 0 ? 1 : 1.5;
            int cars = y.cars();
            y.run(5000, 5);
            y.progress(2, "fast city " + seed);
            y.run(7000, 13);
            y.progress(4, "fast city " + seed + " later");
            Check.equal(cars, y.cars(), "no car is lost or made");
            // Rails swapped for the other kind while trains run on them
            y.calm = false;
            Random r = new Random(seed);
            List<Cell> all = new ArrayList<>(y.net.graph.cells());
            for (int i = 0; i < 400; i++) {
                Cell c = all.get(r.nextInt(all.size()));
                y.net.graph.put(c.x, c.y, c.z, c.shape(), true, !c.fast());
                y.run(5, 5);
            }
            y.progress(1, "after the swaps");
            RailNet again = new RailNet(y);
            again.read(y.net.write());
            Check.equal(y.net.graph.describe(), again.graph.describe(), "swapped rails make the same pieces as new ones");
        }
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
            cuts = seed % 2 == 0 ? new int[] {} : new int[] {30, 60};
            Yard y = city(seed, 3, 2, 8, 4, seed % 4 < 2);
            cuts = new int[] {};
            int cars = y.cars();
            for (int round = 0; round < 60; round++) {
                List<Cell> all = new ArrayList<>(y.net.graph.cells());
                all.sort((p, q) -> p.x != q.x ? p.x - q.x : p.z - q.z);
                int shut = y.cut.length == 0 || r.nextInt(3) > 0 ? -1 : r.nextInt(4), cx = y.cut.length == 0 ? 0 : y.cut[r.nextInt(2)], cz = shut < 0 ? 0 : 15 + shut / 2 * 30 + (shut % 2 * 2 - 1);
                if (shut >= 0) Check.that(y.net.graph.unjoin(y.w(cx - 1), cx - 1, 0, cz, E), "there was a portal");
                List<int[]> out = new ArrayList<>();
                int n = 1 + r.nextInt(4);
                for (int i = 0; i < n; i++) {
                    Cell c = all.get(r.nextInt(all.size()));
                    if (!y.net.graph.remove(c.w, c.x, c.y, c.z)) continue;
                    out.add(new int[] {c.x, c.y, c.z, c.shape()});
                }
                y.run(40 + r.nextInt(60), 3);
                for (int[] c : out) y.net.graph.put(y.w(c[0]), c[0], c[1], c[2], c[3], true, false);
                if (shut >= 0) y.portal(cx, 0, cz);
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

    /**
     * Rails taken from under trains, and then everything one can do to those, in any order, with saving and loading in between: nothing is thrown, no car is
     * lost and none loses what is in it.
     */
    static void tornTrack() {
        int saves = 0, torn = 0, split = 0, joined = 0, taken = 0, healed = 0;
        for (int seed = 0; seed < 150; seed++) {
            Random r = new Random(seed);
            cuts = seed % 3 == 0 ? new int[] {} : new int[] {-10, 1, 9, 27};
            Yard y = new Yard();
            // Bends, a slope and a crossing, on which a long train lies twice
            laying = seed % 2 == 0 ? Laying.PLAIN : Laying.PATCHY;
            y.track(0, 0, 0, 12, 0, 0, 12, 0, 8, 6, 0, 8, 6, 0, -8, 0, 0, -8, -6, 3, -8, -20, 3, -8);
            y.track(12, 0, 20, 40, 0, 20);
            laying = Laying.PLAIN;
            y.signal(10, 0, E, false);
            y.station(3, 0, E, "A", 0);
            y.station(30, 20, E, "B", 0);
            Map<Integer, Object> inside = new HashMap<>();
            List<Integer> have = new ArrayList<>();
            int[][] at = {{2 + r.nextInt(9), 0, E}, {6, -2 - r.nextInt(5), N}, {24 + r.nextInt(12), 20, r.nextBoolean() ? E : W}};
            for (int[] a : at) {
                Train t = y.train(a[0], a[1], a[2], r.nextInt(6));
                if (t != null && r.nextBoolean()) y.go(t, timed("A", 1), timed("B", 1));
            }
            for (Train t : y.net.trains()) {
                for (Car c : t.cars()) {
                    c.box = new Object();
                    inside.put(c.id, c.box);
                    have.add(c.id);
                }
            }
            List<int[]> out = new ArrayList<>();
            Map<Long, Integer> shapes = new HashMap<>();
            for (Cell c : y.net.graph.cells()) shapes.put(RailGraph.key(c.x, c.y, c.z), c.shape());
            for (int c : y.cut) for (int z = -8; z <= 20; z++) for (int h = 0; h <= 3; h++) shapes.put(RailGraph.key(c, h, z), -1);
            for (int step = 0; step < 60; step++) {
                List<Train> all = new ArrayList<>(y.net.trains());
                if (all.isEmpty()) break;
                Train t = all.get(r.nextInt(all.size()));
                switch (r.nextInt(12)) {
                    case 0, 1, 2 -> {
                        // One of the rails it stands on, or right before it
                        long i = t.firstStep() + r.nextInt((int) (t.endStep() - t.firstStep()));
                        Cell c = t.stepCell(i);
                        if (c.mouth() < 0 ? !y.net.graph.remove(c.w, c.x, c.y, c.z) : !y.net.graph.unjoin(c.w, c.x + DX[c.mouth()], c.y, c.z + DZ[c.mouth()], c.mouth() + 2 & 3)) break;
                        out.add(new int[] {c.x, c.y, c.z, shapes.get(RailGraph.key(c.x, c.y, c.z))});
                    }
                    case 3 -> {
                        // Put back, now and then lying another way, or as a rail that doesn't bend
                        if (out.isEmpty()) break;
                        int[] c = out.remove(r.nextInt(out.size()));
                        int odd = r.nextInt(8);
                        if (c[3] < 0) {
                            y.portal(c[0], c[1], c[2]);
                            break;
                        }
                        y.net.graph.put(y.w(c[0]), c[0], c[1], c[2], odd == 0 ? r.nextInt(2) : c[3], odd != 1 || c[3] > 5, false);
                        if (odd < 2) out.add(c);
                    }
                    case 4, 5 -> {
                        if (t.cars().size() > 1 && y.net.split(t, 1 + r.nextInt(t.cars().size() - 1)) != null) split++;
                    }
                    case 6 -> {
                        if (y.net.couple(t, r.nextBoolean()) != null) joined++;
                    }
                    case 7 -> {
                        if (r.nextInt(3) > 0) break;
                        Car c = t.cars().get(r.nextInt(t.cars().size()));
                        y.net.take(t, c);
                        have.remove((Integer) c.id);
                        taken++;
                    }
                    case 8 -> {
                        if (t.auto()) y.net.stop(t);
                        else if (!t.stops().isEmpty()) y.net.start(t);
                    }
                    case 9 -> {
                        for (int i = 0; i < 20; i++) {
                            if (y.net.train(t.id) == t) y.net.drive(t, r.nextInt(3) - 1, r.nextInt(3) - 1, 0.5);
                            y.net.tick();
                        }
                    }
                    default -> {
                        if (r.nextInt(3) == 0) y.net.settle();
                        Yard z = new Yard();
                        z.net.read(y.net.write(), c -> {
                            throw new AssertionError("car " + c.id + " is lost");
                        });
                        for (Train o : z.net.trains()) {
                            for (Car c : o.cars()) c.box = inside.get(c.id);
                            Train was = y.net.train(o.id);
                            float[] p = Yard.spot(was, was.nose()), q = Yard.spot(o, o.nose());
                            Check.near(0, Math.abs(p[0] - q[0]) + Math.abs(p[1] - q[1]) + Math.abs(p[2] - q[2]), 1e-3, "stands where it stood");
                        }
                        y = z;
                        saves++;
                    }
                }
                int n = r.nextInt(4);
                for (int i = 0; i < n; i++) y.net.tick();
                List<Integer> now = new ArrayList<>();
                for (Train o : y.net.trains()) {
                    Check.that(!o.cars().isEmpty(), "no train without cars");
                    for (Car c : o.cars()) {
                        now.add(c.id);
                        Check.that(c.box != null && c.box == inside.get(c.id), "with what was in it");
                    }
                    if (n > 0 && o.mood() == Mood.BROKEN_TRACK) torn++;
                }
                now.sort(null);
                List<Integer> want = new ArrayList<>(have);
                want.sort(null);
                Check.equal(want, now, "every car is there, once: seed " + seed + " step " + step);
                if (n > 0) y.look();
            }
            // All rails back as they were: whoever stands there can go on
            for (int[] c : out) {
                if (c[3] < 0) y.portal(c[0], c[1], c[2]);
                else y.net.graph.put(y.w(c[0]), c[0], c[1], c[2], c[3], true, false);
            }
            y.net.settle();
            cuts = new int[] {};
            for (int i = 0; i < 5; i++) y.net.tick();
            for (Train t : y.net.trains()) {
                Check.that(t.mood() != Mood.BROKEN_TRACK, "the track is whole again: seed " + seed + " " + y.moods());
                healed++;
            }
            y.look();
        }
        Check.that(saves > 250 && torn > 500 && split > 100 && joined > 10 && taken > 50 && healed > 150, "all of it happened: " + saves + " " + torn + " " + split + " " + joined + " " + taken + " " + healed);
    }

    // ------------------------------------------------------------------ portals

    /** Which rail goes on at which: the same seen from either side and in any order, straight on where that can be, nobody twice and nobody left out. */
    static void portalPairs() {
        Random r = new Random(9);
        for (int round = 0; round < 2000; round++) {
            List<Portals.Rail> a = new ArrayList<>(), b = new ArrayList<>();
            for (List<Portals.Rail> l : List.of(a, b)) {
                int n = r.nextInt(5);
                for (int i = 0; i < n; i++) {
                    Portals.Rail rail = new Portals.Rail(r.nextInt(2), r.nextInt(2), r.nextInt(4));
                    if (!l.contains(rail)) l.add(rail);
                }
            }
            List<Portals.Pair> there = Portals.match(a, b), back = Portals.match(b, a);
            Check.equal(Math.min(a.size(), b.size()), there.size(), "as many ways through as both sides have rails");
            java.util.Set<Portals.Rail> left = new java.util.HashSet<>(), right = new java.util.HashSet<>();
            for (Portals.Pair p : there) {
                Check.that(a.contains(p.a()) && b.contains(p.b()) && left.add(p.a()) && right.add(p.b()), "each rail once");
                Check.that(back.contains(new Portals.Pair(p.b(), p.a())), "the same way back");
                Portals.Rail on = new Portals.Rail(1 - p.a().face(), p.a().height(), p.a().column());
                Check.that(!b.contains(on) || p.b().equals(on), "straight on if there is a rail");
            }
            java.util.Collections.shuffle(a, r);
            java.util.Collections.shuffle(b, r);
            Check.equal(new java.util.HashSet<>(there), new java.util.HashSet<>(Portals.match(a, b)), "in whatever order they were found");
        }
    }

    /**
     * One line through portals that look any way, between two worlds: a train goes there and back whole, is never anywhere but on its rails or in the
     * portals, stops in the middle of one, and comes out the same if the game is saved and loaded at any moment, or the portal goes out under it.
     */
    static void portals() {
        int within = 0;
        for (int sides = 0; sides < 16; sides++) {
            int sa = sides & 3, sb = sides >> 2;
            Yard y = new Yard();
            int[] a = {0, 0}, b = {200, 90};
            for (int k = 0; k <= 30; k++) {
                y.net.graph.put(0, a[0] - DX[sa] * k, 0, a[1] - DZ[sa] * k, sa % 2 == 0 ? RailGraph.NS : RailGraph.EW, true, false);
                y.net.graph.put(1, b[0] - DX[sb] * k, 5, b[1] - DZ[sb] * k, sb % 2 == 0 ? RailGraph.NS : RailGraph.EW, true, false);
            }
            Check.that(y.net.graph.join(0, a[0], 0, a[1], sa, 1, b[0], 5, b[1], sb), "news");
            Check.that(!y.net.graph.join(1, b[0], 5, b[1], sb, 0, a[0], 0, a[1], sa), "no news the other way round");
            Station home = y.net.graph.station(0, a[0] - DX[sa] * 29 + DX[sa + 3 & 3], 0, a[1] - DZ[sa] * 29 + DZ[sa + 3 & 3], sa + 2 & 3);
            home.name = "Home";
            Station away = y.net.graph.station(1, b[0] - DX[sb] * 29 + DX[sb + 3 & 3], 5, b[1] - DZ[sb] * 29 + DZ[sb + 3 & 3], sb + 2 & 3);
            away.name = "Away";
            y.net.settle();
            Train t = null;
            for (int k = 0; k < 4; k++) {
                int at = 12 + 2 * k;
                Train n = y.net.place(y.net.graph.get(0, a[0] - DX[sa] * at, 0, a[1] - DZ[sa] * at), sa, y.net.newCar(k == 0 ? CarKind.ENGINE : CarKind.CARGO));
                t = t == null ? n : y.net.couple(t, false);
                Check.that(t != null, "room in front of the portal");
            }
            y.go(t, timed("Away", 1), timed("Home", 1));
            int id = t.id;
            double[] p = new double[3];
            Map<Integer, double[]> was = new HashMap<>();
            java.util.Set<Integer> beyond = new java.util.HashSet<>();
            // Each time it stands again: nearly always, in one of them
            for (int i = 0; i < (sides == 5 ? 6000 : 1500); i++) {
                if (i % (sides == 5 ? 2 : 11) == 0) {
                    Yard z = y.again();
                    Check.equal(y.net.graph.describe(), z.net.graph.describe(), "the same track after loading");
                    Train o = z.net.train(id);
                    Check.that(o != null && o.mood() != Mood.BROKEN_TRACK && o.cars().size() == 4, "the train is on it");
                    Course c = new Course.Of().on(t), d = new Course.Of().on(o);
                    double[] q = new double[3];
                    for (int k = 0; k <= 8; k++) {
                        long x = t.nose() - k * RailGraph.BLOCK, w = o.nose() - k * RailGraph.BLOCK;
                        c.point(c.step(x), x, p);
                        d.point(d.step(w), w, q);
                        Check.near(0, Math.abs(p[0] - q[0]) + Math.abs(p[1] - q[1]) + Math.abs(p[2] - q[2]), 1e-5, "stands where it stood");
                        Check.equal(t.stepCell(c.step(x)).w, o.stepCell(d.step(w)).w, "in the same world");
                    }
                    // Goes on in the loaded one
                    y = z;
                    t = o;
                }
                y.run(1, 1);
                Course way = new Course.Of().on(t);
                long at = t.nose();
                for (Car c : t.cars()) {
                    long middle = at - c.kind.length / 2, step = way.step(middle);
                    at -= c.kind.length;
                    way.point(step, middle, p);
                    int w = t.stepCell(step).w;
                    boolean in = t.stepCell(step).mouth() >= 0;
                    if (in) within++;
                    if (w == 1) beyond.add(c.id);
                    int[] o = w == 0 ? a : b;
                    int s = w == 0 ? sa : sb;
                    // Along the line, 0 at the last rail and 1 in the middle of the portal; across it, nothing
                    double along = (p[0] - 0.5 - o[0]) * DX[s] + (p[2] - 0.5 - o[1]) * DZ[s], off = (p[0] - 0.5 - o[0]) * DZ[s] + (p[2] - 0.5 - o[1]) * DX[s];
                    Check.near(0, off, 1e-6, "on the line");
                    Check.near(w == 0 ? 0 : 5, p[1] - RailCurve.TOP, 1e-6, "at its height");
                    Check.that(along <= 1 + 1e-6 && in == along > 0.5 + 1e-9 || Math.abs(along - 0.5) < 1e-6, "in the portal or before it: " + along);
                    // One line over both worlds: 0 at home, past 62 away
                    double line = w == 0 ? along : 2 - along;
                    double[] before = was.put(c.id, new double[] {line});
                    if (before != null) Check.that(Math.abs(before[0] - line) < 1, "no jump on the way: " + before[0] + " " + line);
                }
                if (i % 50 == 49 && t.speed() > 0) {
                    // The portal goes out, and is lit again
                    boolean through = false;
                    for (long s = t.firstStep(); s <= t.noseStep(); s++) through |= t.stepCell(s).mouth() >= 0;
                    Check.that(y.net.graph.unjoin(1, b[0], 5, b[1], sb), "out");
                    y.run(5, 1);
                    Check.that(through == (t.mood() == Mood.BROKEN_TRACK), "a train in it stands: " + t.mood());
                    Check.equal(4, t.cars().size(), "and is whole");
                    Check.that(y.net.graph.join(1, b[0], 5, b[1], sb, 0, a[0], 0, a[1], sa), "lit");
                    y.run(2, 1);
                    Check.that(t.mood() != Mood.BROKEN_TRACK, "and it goes on");
                    was.clear();
                }
            }
            Check.equal(4, beyond.size(), "all cars were in the other world");
            Check.that(y.arrivals.getOrDefault(id, 0) >= 2, "there and back: " + sides + " " + y.moods());
        }
        Check.that(within > 1000, "some of them were in the portal when looked at: " + within);
    }

    /** Whole cities and tangles over several worlds: as much gets through as without portals, and saving and loading now and then changes nothing. */
    static void portalCity() {
        int crossed = 0, trains = 0, late = 0;
        for (int seed = 0; seed < 12; seed++) {
            boolean planned = seed % 2 == 0;
            laying = seed % 3 == 0 ? Laying.PATCHY : Laying.PLAIN;
            cuts = planned ? seed % 4 == 0 ? new int[] {30} : new int[] {30, 60} : new int[] {12, 36};
            Random r = new Random(seed);
            Yard y = planned ? city(seed, 3, 2 + seed % 3, 6 + seed / 3, 4, false) : tangle(seed, 3 + seed % 3, 3 + seed % 9);
            laying = Laying.PLAIN;
            y.net.top = 1 + seed % 3 * 0.25;
            y.net.pull = 1.5;
            Map<Integer, Double> loads = new HashMap<>();
            for (Train t : y.net.trains()) {
                for (Car c : t.cars()) {
                    c.load = r.nextInt(5) / 4.0;
                    loads.put(c.id, c.load);
                }
            }
            for (int part = 0; part < 30; part++) {
                if (part == 10) y.arrivals.clear();
                y.run(200 + r.nextInt(400), 3);
                if (part % 3 != 2) continue;
                y = y.again();
            }
            Map<Integer, Double> now = new HashMap<>();
            for (Train t : y.net.trains()) for (Car c : t.cars()) Check.that(now.put(c.id, c.load) == null, "no car twice");
            Check.equal(loads, now, "every car is there with its load");
            crossed += y.crossings;
            if (planned) {
                y.progress(2, "city over several worlds " + seed);
                continue;
            }
            for (Train t : y.net.trains()) {
                trains++;
                if (y.arrivals.getOrDefault(t.id, 0) == 0) late++;
            }
        }
        cuts = new int[] {};
        Check.that(crossed > 1000, "cars went through portals: " + crossed);
        System.out.printf("      over several worlds: %,d times a car went through a portal; on random track %d of %d trains found no way or no room%n", crossed, late, trains);
    }

    /** A ring of 24 by 8 with two trains on it, as the version before portals saved it, packed. */
    private static final String OLD = "eNqVlD1Ow0AQhWe9ttd/SeyQONAABT2yLDok5wJ0qegoiBQpSpET0HAGlAvQ5Rj0lEhcgFuA9w/NkywkLK2Vz2/HM28yXiIKiChy67Zfi34t+yVK/UQ6Uk2mnzmiipPVfFxg4jxJoBAo" +
            "AooNzSGD12hR9LcT0CqgCdAIKAdKgSTQfNCROk1ZdqtVQBOgEVAOlAIpoAhqiQZ3Wi0ALQSNoPMEnSfoPEHnPakzycj+m/VgBjshM9CmQCXQGKgAyoCSQbeYneqYebediIESoAyoABoD" +
            "lUBToBlQPZjd1hmy6kTEXiv4NMWKFWogYBMkBIV3m+2W2vXBfXDeRiy1tHukw7p1c6wj38w2tdo/bHaXjQ6g7/4yqnlV4Dbq6nQ8Y/tDeKDly/nx86O87p6I9NIbRPdOcDEx4rOo+EAr" +
            "3h3Fx5nbN9Dfn1fOiPRGWl2U+KcRyYw0+4ub+yOrNRTd159Gal7U7zmU8wMy4aceB5lYI1evP/SYS4E=";

    /**
     * Somebody rides, and land is there only where somebody is or where the train asked for it, a while after that and not for long: every train gets through
     * every portal, from wherever it starts and however long it has to wait, and never with its front on land that isn't there.
     */
    static void riders() {
        int waited = 0;
        for (int seed = 0; seed < 240; seed++) {
            Random r = new Random(seed);
            boolean all = seed % 3 > 0, hand = seed % 4 == 3;
            int late = 1 + r.nextInt(90), from = seed % 8, hold = r.nextInt(3) * 200;
            Yard y = new Yard();
            // Out through one portal and back through another, with a bend between them
            for (int k = 0; k <= 60; k++) y.net.graph.put(0, -k, 0, 0, RailGraph.EW, true, false);
            for (int k = 0; k < 20; k++) y.net.graph.put(1, 200 + k, 0, 5, RailGraph.EW, true, false);
            y.net.graph.put(1, 220, 0, 5, RailGraph.SW, true, false);
            for (int k = 6; k <= 30; k++) y.net.graph.put(1, 220, 0, k, RailGraph.NS, true, false);
            for (int k = 0; k <= 60; k++) y.net.graph.put(0, 900, 0, k, RailGraph.NS, true, false);
            y.net.graph.join(0, 0, 0, 0, E, 1, 200, 0, 5, W);
            y.net.graph.join(1, 220, 0, 30, S, 0, 900, 0, 0, N);
            y.net.graph.station(0, -from, 0, 1, E).name = "Near";
            y.net.graph.station(0, 899, 0, 55, S).name = "Far";
            // Behind a portal the train has to wait, longer than land stays loaded
            RailGraph.Signal s = y.net.graph.signal(1, 200 + 1 + r.nextInt(12), 0, 6, E, RailGraph.PLAIN);
            y.net.settle();
            Train t = null;
            int cars = r.nextInt(4);
            for (int c = 0; c <= cars; c++) {
                Train n = y.net.place(y.net.graph.get(0, -14 - 2 * c, 0, 0), E, y.net.newCar(c == 0 ? CarKind.ENGINE : CarKind.CARGO));
                t = t == null ? n : y.net.couple(t, false);
            }
            Train ride = t;
            Car seat = t.cars().get(r.nextInt(t.cars().size()));
            if (!hand) y.go(t, timed("Near", 2), timed("Far", 2));
            Map<Place, int[]> asked = new HashMap<>();
            int[] now = {0};
            Ride.Land land = new Ride.Land() {
                @Override
                public boolean there(Cell c) {
                    Course way = new Course.Of().on(ride);
                    long at = ride.nose() - ride.offset(seat) - seat.kind.length / 2;
                    Cell on = ride.stepCell(way.step(at));
                    if (on.w == c.w && Math.abs(on.x - c.x) < 100 && Math.abs(on.z - c.z) < 100) return true;
                    int[] a = asked.get(piece(c));
                    return a != null && now[0] - a[1] < 120 && now[0] - a[0] >= late;
                }

                @Override
                public void ask(Cell c) {
                    int[] a = asked.get(piece(c));
                    if (a == null || now[0] - a[1] >= 120) asked.put(piece(c), new int[] {now[0], now[0]});
                    else a[1] = now[0];
                }

                private Place piece(Cell c) {
                    return new Place(c.w, c.x >> 4, 0, c.z >> 4, 0);
                }
            };
            int held = -1, end = -1;
            for (; now[0] < 9000 && end < 0; now[0]++) {
                if (hand) y.net.drive(t, 1, 0, 2);
                // Shut until it has waited before it for a while
                if (held < 0 && t.speed() == 0 && (t.mood() == Mood.HELD || hand && t.stepCell(t.noseStep()).w == 1)) held = now[0];
                s.shut = hold > 0 && (held < 0 || now[0] < held + hold);
                Ride.hold(y.net, t, land);
                y.net.tick();
                if (now[0] % 10 == 0) Ride.ask(y.net, t, land, all);
                Cell nose = t.stepCell(t.noseStep());
                Check.that(land.there(nose), "nobody rides onto land that isn't there: " + nose);
                if (nose.w == 0 && nose.x == 900 && nose.z > 40) end = now[0];
            }
            if (held >= 0) waited++;
            Check.that(end >= 0, "a ridden train gets through: seed " + seed + " start " + from + " " + y.moods());
        }
        Check.that(waited > 80, "some had to wait behind a portal: " + waited);
    }

    /** However many places are asked for, no more chunks than allowed are taken, and each is counted once. */
    static void squares() {
        Random r = new Random(3);
        for (int round = 0; round < 300; round++) {
            Squares s = new Squares();
            int most = r.nextInt(400), refused = 0;
            java.util.Set<Long> want = new java.util.HashSet<>();
            for (int i = 0; i < 60; i++) {
                int x = r.nextInt(40) - 20, z = r.nextInt(40) - 20;
                boolean must = r.nextInt(20) == 0;
                int before = s.size();
                if (!s.take(x, z, most, must)) {
                    refused++;
                    Check.that(!must && s.size() == before, "refused, and nothing taken");
                    continue;
                }
                for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) want.add((x + a) * 1000L + z + b);
                Check.equal(want.size(), s.size(), "every chunk once");
                Check.that(must || s.size() <= most || s.size() == before, "no more than allowed");
            }
            Check.that(most >= 25 || refused > 0, "a small budget runs out");
        }
    }

    /** Railways that were kept for each world by itself become one: everything is where it was, every car is what it was, all numbers are its own. */
    static void merging() {
        byte[] old;
        try (java.io.InputStream in = new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(OLD)))) {
            old = in.readAllBytes();
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        Yard y = new Yard();
        java.util.Set<Integer> numbers = new java.util.HashSet<>(), cars = new java.util.HashSet<>();
        int[] worlds = {0, 3, 5};
        for (int w : worlds) {
            RailNet.Moved moved = y.net.read(old, w, c -> {
                throw new AssertionError("car " + c.id + " is lost");
            });
            Check.equal(java.util.Set.of(1, 3), moved.trains().keySet(), "the trains it had");
            for (int id : new int[] {1, 3}) {
                Train t = moved.trains().get(id);
                Check.that(y.net.train(t.id) == t && numbers.add(t.id), "a number of its own");
                if (w == 0) Check.equal(id, t.id, "the first ones keep theirs");
                Check.equal("Train " + id, t.name, "and all their names");
                Check.equal(2, t.cars().size(), "its cars");
                Check.that(t.auto() && t.stops().size() == 2 && t.mood() != Mood.BROKEN_TRACK, "on its route");
                for (int k = 0; k < 2; k++) {
                    Car c = t.cars().get(k);
                    Check.that(cars.add(c.id), "a number of its own");
                    Check.equal(moved.cars().get(id + k), c.id, "and it is told which");
                    Check.equal(k == 0 ? CarKind.ENGINE : CarKind.CARGO, c.kind, "what it was");
                    Check.near(k == 0 ? 0 : id == 1 ? 0.25 : 0.75, c.load, 0, "as full as it was");
                }
                float[] p = Yard.spot(t, t.nose());
                Check.near(0, Math.abs(p[0] - (id == 1 ? 8.507116 : 23.5)) + Math.abs(p[1] - 64.0625) + Math.abs(p[2] - (id == 1 ? 0.5 : 3.531866)), 1e-4, "where it was");
                Check.near(w, p[3], 0, "in its own world");
            }
            Check.that(y.net.graph.get(w, 10, 64, 7).fast() && !y.net.graph.get(w, 10, 64, 0).fast(), "the rails it had");
            Check.that(y.net.graph.stationAt(w, 13, 64, 1).name.equals("Mill") && y.net.graph.signalAt(w, 16, 64, 1).kind == RailGraph.CHAIN, "and the posts");
        }
        Check.equal(4 * worlds.length, y.net.graph.signals().size(), "all signals");
        Check.that(y.net.newCar(CarKind.CART).id > java.util.Collections.max(cars), "no number twice later on");
        y.look();
        y.run(4000, 7);
        y.progress(3, "after they were put together");
        // Stations have one name in all worlds, but nobody gets from one of these to the others
        for (Train t : y.net.trains()) Check.equal(worlds[(t.id - 1) / 4 + ((t.id - 1) % 4 < 0 ? 1 : 0)], t.stepCell(t.noseStep()).w, "still in its own world");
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

        // What a newer version has saved is not taken for nothing
        for (int format : new int[] {0, -1, 4, 99}) {
            byte[] other = kept.clone();
            java.nio.ByteBuffer.wrap(other).putInt(0, format);
            boolean thrown = false;
            try {
                new Yard().net.read(other);
            } catch (RuntimeException e) {
                thrown = true;
            }
            Check.that(thrown, "a railway of format " + format + " is refused, not read as empty");
        }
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
