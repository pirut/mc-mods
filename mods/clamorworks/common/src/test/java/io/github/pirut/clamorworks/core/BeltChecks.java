package io.github.pirut.clamorworks.core;

import static io.github.pirut.clamorworks.core.belt.BeltGraph.LEFT;
import static io.github.pirut.clamorworks.core.belt.BeltGraph.RIGHT;
import static io.github.pirut.clamorworks.core.belt.BeltGraph.SPACING;
import static io.github.pirut.clamorworks.core.belt.BeltGraph.UNIT;

import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.core.belt.BeltGraph.Cell;
import io.github.pirut.clamorworks.core.belt.BeltGraph.Kind;
import io.github.pirut.clamorworks.core.belt.BeltGraph.Shape;
import io.github.pirut.clamorworks.core.belt.BeltGraph.Slope;
import io.github.pirut.clamorworks.core.belt.BeltGraph.Spec;
import io.github.pirut.clamorworks.core.belt.BeltPath;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

final class BeltChecks {
    static final int N = 0, E = 1, S = 2, W = 3;
    static final int[] SPEEDS = {16, 32, 64, 128};
    private static int serial;

    // ---- helpers ----

    static Cell<Integer> belt(BeltGraph<Integer> g, int x, int y, int z, int dir, int speed) {
        return g.put(x, y, z, Spec.belt(dir, speed));
    }

    static Cell<Integer> put(BeltGraph<Integer> g, int x, int y, int z, Kind k, int dir, Slope s, int speed) {
        return g.put(x, y, z, new Spec(k, dir, s, speed, reach(speed)));
    }

    /** Of a tier's tunnels. */
    static int reach(int speed) {
        return speed == 16 ? 4 : speed == 32 ? 6 : speed == 64 ? 8 : 10;
    }

    /** Packs a cell: 4 items a lane. */
    static void pack(Cell<Integer> c) {
        for (int lane = 0; lane < 2; lane++) {
            int n = 4 * (c.length() / UNIT);
            int[] pos = new int[n];
            List<Integer> items = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                pos[i] = c.length() - SPACING * (i + 1);
                items.add(serial++);
            }
            c.set(lane, pos, items);
        }
    }

    /** Keeps the start of a line packed. Returns how many went in. */
    static int feed(Cell<Integer> c, int lane) {
        int n = c.count(lane), in = 0;
        int p = n == 0 ? 0 : c.pos(lane, n - 1) - SPACING;
        for (; p >= 0; p -= SPACING) if (c.insert(lane, p, serial++)) in++;
        return in;
    }

    /** Takes what has passed the middle of the last cell. */
    static List<Integer> drain(Cell<Integer> c, int lane) {
        List<Integer> out = new ArrayList<>();
        while (c.count(lane) > 0 && c.pos(lane, 0) >= 128) out.add(c.take(lane, 0));
        return out;
    }

    static int total(BeltGraph<Integer> g) {
        int[] n = {0};
        g.forEach(c -> n[0] += c.count(0) + c.count(1));
        return n[0];
    }

    /** Order, spacing and range in every cell; with {@code across}, spacing over the edges too. */
    static void sane(BeltGraph<Integer> g, boolean across, String when) {
        Set<Integer> ids = new HashSet<>();
        g.forEach(c -> {
            for (int lane = 0; lane < 2; lane++) {
                int n = c.count(lane);
                for (int i = 0; i < n; i++) {
                    Check.count++;
                    if (!ids.add(c.item(lane, i))) throw new AssertionError(when + ": an item is there twice, " + c);
                    if (c.pos(lane, i) < 0) throw new AssertionError(when + ": below 0, " + c);
                    if (across && c.pos(lane, i) >= c.length()) throw new AssertionError(when + ": past the end, " + c);
                    if (i > 0 && c.pos(lane, i - 1) - c.pos(lane, i) < SPACING) throw new AssertionError(when + ": overlap in " + c);
                }
                Cell<Integer> to = c.next();
                // Where several wait to get into a divider, those whose turn it isn't stand right at its edge
                if (across && n > 0 && to != null && c.spec.kind() != Kind.DIVIDER && !to.sideFed() && through(c, to) && to.count(lane) > 0) {
                    Check.count++;
                    if (c.length() + to.pos(lane, to.count(lane) - 1) - c.pos(lane, 0) < SPACING) {
                        throw new AssertionError(when + ": overlap from " + c + " to " + to);
                    }
                }
            }
        });
    }

    /** True if c carries on into to, false if it side-loads. */
    static boolean through(Cell<Integer> c, Cell<Integer> to) {
        return to.spec.dir() == c.spec.dir() || to.shape() != Shape.STRAIGHT || to.spec.kind() == Kind.DIVIDER;
    }

    static String dump(BeltGraph<Integer> g) {
        List<String> rows = new ArrayList<>();
        g.forEach(c -> {
            StringBuilder b = new StringBuilder(String.format("%4d %4d %4d %s ", c.x, c.y, c.z, c.shape()));
            for (int lane = 0; lane < 2; lane++) {
                b.append('|');
                for (int i = 0; i < c.count(lane); i++) b.append(c.item(lane, i)).append('@').append(c.pos(lane, i)).append('<').append(c.prevPos(lane, i)).append(' ');
            }
            rows.add(b.append(c.phase()).toString());
        });
        Collections.sort(rows);
        return String.join("\n", rows);
    }

    // ---- flow ----

    /** A packed belt delivers exactly 8 items a block times its speed, past every kind of cell. */
    static void throughput() {
        for (int speed : SPEEDS) {
            BeltGraph<Integer> straight = new BeltGraph<>();
            List<Cell<Integer>> a = new ArrayList<>();
            for (int i = 0; i < 40; i++) a.add(belt(straight, 0, 0, -i, N, speed));
            flowsFully(straight, a.get(0), a.get(39), speed, "straight");

            // North, right turn, up, over, down, a dive, a divider with one way out, left turn, out.
            BeltGraph<Integer> g = new BeltGraph<>();
            Cell<Integer> first = belt(g, 0, 0, 3, N, speed);
            belt(g, 0, 0, 2, N, speed);
            belt(g, 0, 0, 1, N, speed);
            Cell<Integer> turn = belt(g, 0, 0, 0, E, speed);
            put(g, 1, 0, 0, Kind.BELT, E, Slope.UP, speed);
            put(g, 2, 1, 0, Kind.BELT, E, Slope.UP, speed);
            belt(g, 3, 2, 0, E, speed);
            put(g, 4, 1, 0, Kind.BELT, E, Slope.DOWN, speed);
            put(g, 5, 0, 0, Kind.BELT, E, Slope.DOWN, speed);
            put(g, 6, 0, 0, Kind.DIVE_IN, E, Slope.FLAT, speed);
            put(g, 10, 0, 0, Kind.DIVE_OUT, E, Slope.FLAT, speed);
            put(g, 11, 0, 0, Kind.DIVIDER, E, Slope.FLAT, speed);
            belt(g, 12, 0, 0, E, speed);
            Cell<Integer> back = belt(g, 13, 0, 0, N, speed);
            belt(g, 13, 0, -1, N, speed);
            Cell<Integer> last = belt(g, 13, 0, -2, N, speed);
            Check.equal(Shape.RIGHT, turn.shape(), "fed from its right");
            Check.equal(Shape.LEFT, back.shape(), "fed from its left");
            flowsFully(g, first, last, speed, "every kind of cell");
        }
    }

    private static void flowsFully(BeltGraph<Integer> g, Cell<Integer> first, Cell<Integer> last, int speed, String what) {
        int ticks = 50 * UNIT / speed, block = Math.max(1, 64 / speed);
        List<List<Integer>> in = List.of(new ArrayList<>(), new ArrayList<>()), out = List.of(new ArrayList<>(), new ArrayList<>());
        for (int t = 0; t < 2 * ticks; t++) {
            for (int lane = 0; lane < 2; lane++) {
                int from = serial;
                feed(first, lane);
                for (int i = from; i < serial; i++) in.get(lane).add(i);
            }
            if (t >= ticks && (t - ticks) % block == 0) {
                Check.equal((t - ticks) * speed / 64, out.get(LEFT).size(), what + " at speed " + speed + ", left lane");
                Check.equal((t - ticks) * speed / 64, out.get(RIGHT).size(), what + " at speed " + speed + ", right lane");
            }
            g.tick();
            sane(g, true, what);
            for (int lane = 0; lane < 2; lane++) {
                List<Integer> got = drain(last, lane);
                if (t >= ticks) out.get(lane).addAll(got);
                // Lanes stay apart and in order.
                for (int id : got) Check.that(in.get(lane).contains(id), what + ": an item changed lanes");
            }
        }
        for (int lane = 0; lane < 2; lane++) {
            List<Integer> sorted = new ArrayList<>(out.get(lane));
            Collections.sort(sorted);
            Check.equal(sorted, out.get(lane), what + ": order kept");
        }
    }

    /** How single cells find each other. */
    static void links() {
        BeltGraph<Integer> g = new BeltGraph<>();
        Cell<Integer> c = belt(g, 0, 0, 0, N, 16);
        Check.equal(Shape.STRAIGHT, c.shape(), "alone");
        Cell<Integer> l = belt(g, -1, 0, 0, E, 16);
        Check.equal(Shape.LEFT, c.shape(), "one side feeder");
        Check.that(l.next() == c, "the left one feeds it");
        Cell<Integer> r = belt(g, 1, 0, 0, W, 16);
        Check.equal(Shape.STRAIGHT, c.shape(), "two side feeders");
        g.remove(-1, 0, 0);
        Check.equal(Shape.RIGHT, c.shape(), "only the right one");
        belt(g, 0, 0, 1, N, 16);
        Check.equal(Shape.STRAIGHT, c.shape(), "one behind too");
        Check.that(r.next() == c, "still fed from the right");
        Cell<Integer> front = belt(g, 0, 0, -1, S, 16);
        Check.that(c.next() == null && front.next() == null, "head-on belts do not link");
        int v = c.version();
        belt(g, 0, 0, -1, N, 16);
        Check.that(c.next() == g.get(0, 0, -1), "turned round, it links");
        g.tick();
        Check.that(c.version() > v || g.get(0, 0, -1).version() > 0, "building counts as a change");

        // Slopes.
        g = new BeltGraph<>();
        Cell<Integer> up = put(g, 0, 0, 0, Kind.BELT, N, Slope.UP, 16);
        Cell<Integer> low = belt(g, 0, 0, -1, N, 16);
        Check.that(up.next() == null, "a slope up does not feed at its own level");
        Cell<Integer> high = belt(g, 0, 1, -1, N, 16);
        Check.that(up.next() == high, "a slope up feeds one higher");
        Cell<Integer> down = put(g, 0, 0, -2, Kind.BELT, N, Slope.DOWN, 16);
        Check.that(high.next() == down, "a slope down takes from one higher");
        Check.that(low.next() == null, "and not from its own level");
        Cell<Integer> over = belt(g, 0, 1, -2, N, 16);
        Check.that(high.next() == over, "a belt at the same level goes first");
        g.remove(0, 1, -2);
        Check.that(high.next() == down, "and the slope is next in line");
        Cell<Integer> side = belt(g, -1, 0, 0, E, 16);
        Check.that(side.next() == null, "slopes take nothing from the side");
        g.remove(0, 1, -1);
        Cell<Integer> hump = put(g, 0, 0, -1, Kind.BELT, N, Slope.DOWN, 16);
        Check.that(up.next() == hump, "up and straight down again");

        // Dividers take from behind and from belts at their sides, and never give back.
        g = new BeltGraph<>();
        Cell<Integer> d = put(g, 0, 0, 0, Kind.DIVIDER, N, Slope.FLAT, 16);
        Cell<Integer> behind = belt(g, 0, 0, 1, N, 16);
        Cell<Integer> toSide = belt(g, -1, 0, 0, E, 16);
        Check.that(behind.next() == d && toSide.next() == d && d.next() == null && d.sideFed(), "divider inputs");
        Cell<Integer> bend = belt(g, 1, 0, 0, N, 16);
        Check.equal(Shape.LEFT, bend.shape(), "a divider can feed a curve");
        put(g, 0, 0, 1, Kind.DIVIDER, N, Slope.FLAT, 16);
        Check.that(toSide.next() == null && !d.sideFed(), "no sides behind another divider");
        belt(g, 0, 0, 1, N, 16);
        put(g, -1, 0, 0, Kind.DIVIDER, E, Slope.FLAT, 16);
        Check.that(!d.sideFed() && g.get(0, 0, 1).next() == d, "no divider at the side");
    }

    /** prevPos: where an item came from, also over an edge. */
    static void interpolation() {
        BeltGraph<Integer> g = new BeltGraph<>();
        Cell<Integer> a = belt(g, 0, 0, 1, N, 32), b = belt(g, 0, 0, 0, N, 32);
        a.insert(LEFT, 240, 1);
        g.tick();
        Check.equal(0, a.count(LEFT), "it has left");
        Check.equal(16, b.pos(LEFT, 0), "new place");
        Check.equal(-16, b.prevPos(LEFT, 0), "old place, seen from the new cell");
        g.tick();
        Check.equal(16, b.prevPos(LEFT, 0), "then as usual");
        for (int i = 0; i < 20; i++) g.tick();
        Check.equal(255, b.pos(LEFT, 0), "waits at the end");
        Check.equal(255, b.prevPos(LEFT, 0), "and stands still");
        Check.that(!b.moving(LEFT) && b.moving(RIGHT), "backed up; an empty lane is not");
        Check.that(!g.busy(), "all asleep");
        Check.that(!b.insert(LEFT, 200, 2), "no room");
        Check.that(b.insert(LEFT, 191, 2), "just enough room");
        Check.that(!a.insert(LEFT, 250, 3) == (191 + 256 - 250 < 64), "room over the edge");
        Check.equal(127, b.fit(LEFT, 128), "the nearest gap");

        // Two steps a tick, and one way for the eye: over an edge, from a slower belt onto a faster one, and up against what is in the way
        BeltGraph<Integer> q = new BeltGraph<>();
        Cell<Integer> slow = belt(q, 0, 0, 2, N, 32), fast = belt(q, 0, 0, 1, N, 128), end = belt(q, 0, 0, 0, N, 128);
        fast.insert(LEFT, 200, 1);
        slow.insert(LEFT, 240, 2);
        q.tick();
        Check.equal(72, end.pos(LEFT, 0), "128 on");
        Check.equal(-56, end.prevPos(LEFT, 0), "all of it in one");
        Check.equal(80, fast.pos(LEFT, 0), "32 to get there and 64 more");
        Check.equal(-16, fast.prevPos(LEFT, 0), "from where it was on the slow one");
        q.tick();
        q.tick();
        Check.equal(255, end.pos(LEFT, 0), "the first waits at the end");
        Check.equal(200, end.prevPos(LEFT, 0), "where it got to before");
        for (int i = 0; i < 5; i++) q.tick();
        Check.equal(191, end.pos(LEFT, 1), "the other behind it");
        Check.that(end.prevPos(LEFT, 1) == 191 && end.prevPos(LEFT, 0) == 255 && !q.busy(), "and both stand still");

        // In any works: what stays on its belt, or goes on to the next, is drawn from where it was
        for (int seed = 0; seed < 40; seed++) {
            Random r = new Random(seed);
            BeltGraph<Integer> w = new BeltGraph<>();
            for (int i = 0; i < 50; i++) w.put(r.nextInt(SIZE), 0, r.nextInt(SIZE), randomSpec(r));
            for (int t = 0; t < 300; t++) {
                for (int k = 0; k < 5; k++) {
                    Cell<Integer> c = randomCell(w, r);
                    if (c == null) continue;
                    int lane = r.nextInt(2), at = c.fit(lane, r.nextInt(UNIT));
                    if (at >= 0) c.insert(lane, at, serial++);
                }
                Map<Integer, Cell<Integer>> cells = new HashMap<>();
                Map<Integer, Integer> was = new HashMap<>();
                w.forEach(c -> {
                    for (int lane = 0; lane < 2; lane++) for (int i = 0; i < c.count(lane); i++) {
                        cells.put(c.item(lane, i), c);
                        was.put(c.item(lane, i), c.pos(lane, i));
                    }
                });
                w.tick();
                String when = "seed " + seed + " tick " + t;
                w.forEach(c -> {
                    for (int lane = 0; lane < 2; lane++) for (int i = 0; i < c.count(lane); i++) {
                        int id = c.item(lane, i), before = was.get(id);
                        Cell<Integer> from = cells.get(id);
                        if (from == c) Check.equal(before, c.prevPos(lane, i), when + ", the same belt " + c);
                        else if (from.next() == c && through(from, c) && from.spec.kind() != Kind.DIVIDER && before < from.length()) {
                            Check.equal(before - from.length(), c.prevPos(lane, i), when + ", from " + from + " to " + c);
                        }
                        Check.that(c.pos(lane, i) - c.prevPos(lane, i) <= 128, when + ": too far in one tick");
                    }
                });
            }
        }
    }

    /** Takes and inserts in the middle of a belt. */
    static void midBelt() {
        BeltGraph<Integer> g = new BeltGraph<>();
        Cell<Integer> c = belt(g, 0, 0, 0, N, 16);
        Check.that(c.insert(RIGHT, 100, 1) && c.insert(RIGHT, 200, 2) && c.insert(RIGHT, 20, 3), "three go on");
        Check.equal(2, c.item(RIGHT, 0), "furthest along first");
        Check.equal(3, c.item(RIGHT, 2), "the last one last");
        Check.that(!c.insert(RIGHT, 50, 4), "overlap refused");
        Check.equal(1, c.take(RIGHT, 1), "the middle one comes off");
        Check.equal(2, c.count(RIGHT), "two left");
        int v = c.version();
        g.tick();
        Check.equal(v, c.version(), "flow does not count as a change");
        c.set(LEFT, new int[] {10, 200, 90}, List.of(7, 8, 9));
        Check.equal(8, c.item(LEFT, 0), "set sorts");
        Check.that(c.version() > v, "set counts as a change");
        Check.equal(List.of(8, 9, 7, 2, 3), g.remove(0, 0, 0), "remove returns what was on it");
        Check.equal(0, g.size(), "gone");
        Check.equal(List.of(), g.remove(0, 0, 0), "nothing there");
    }

    static void sideLoad() {
        for (int speed : SPEEDS) {
            BeltGraph<Integer> g = new BeltGraph<>();
            for (int z = 3; z >= -6; z--) belt(g, 0, 0, z, N, speed);
            for (int x = -4; x < 0; x++) belt(g, x, 0, 0, E, speed);
            Cell<Integer> first = g.get(-4, 0, 0), last = g.get(0, 0, -6);
            int[] from = new int[2];
            Map<Integer, Integer> lanes = new HashMap<>();
            int out = 0, warm = 20 * UNIT / speed;
            for (int t = 0; t < 3 * warm; t++) {
                for (int lane = 0; lane < 2; lane++) {
                    int a = serial;
                    feed(first, lane);
                    for (int i = a; i < serial; i++) lanes.put(i, lane);
                }
                g.tick();
                sane(g, true, "side-load");
                Check.equal(0, last.count(RIGHT), "only the near lane is used");
                for (int id : drain(last, LEFT)) {
                    if (t < warm) continue;
                    out++;
                    from[lanes.get(id)]++;
                }
            }
            Check.equal(2 * warm * speed / 64, out, "the near lane is packed at speed " + speed);
            Check.that(Math.abs(from[0] - from[1]) <= 1, "both lanes get their turn");

            // A packed belt does not let anything in, and is not disturbed.
            BeltGraph<Integer> full = new BeltGraph<>();
            for (int z = 3; z >= -3; z--) belt(full, 0, 0, z, N, speed);
            Cell<Integer> side = belt(full, 1, 0, 0, W, speed);
            full.tick();
            for (int z = 3; z >= -3; z--) pack(full.get(0, 0, z));
            pack(side);
            int count = 0;
            for (int t = 0; t < 10 * UNIT / speed; t++) {
                full.tick();
                sane(full, true, "side-load onto a full belt");
                for (int lane = 0; lane < 2; lane++) {
                    count += drain(full.get(0, 0, -3), lane).size();
                    feed(full.get(0, 0, 3), lane);
                }
                Check.equal(8, side.count(0) + side.count(1), "nothing squeezes in");
            }
            Check.near(10 * 8, count, 4, "the main belt runs at full speed");

            // From both sides, onto both lanes.
            BeltGraph<Integer> both = new BeltGraph<>();
            belt(both, 0, 0, 0, N, speed);
            Cell<Integer> end = belt(both, 0, 0, -1, N, speed);
            Cell<Integer> l = belt(both, -1, 0, 0, E, speed), r = belt(both, 1, 0, 0, W, speed);
            l.insert(RIGHT, 200, 1);
            r.insert(RIGHT, 200, 2);
            for (int t = 0; t < 3 * UNIT / speed; t++) both.tick();
            Check.equal(1, end.item(LEFT, 0), "from the left to the left lane");
            Check.equal(2, end.item(RIGHT, 0), "from the right to the right lane");
        }
    }

    static void dives() {
        for (int speed : SPEEDS) {
            int reach = reach(speed);
            for (int hidden = 0; hidden <= reach + 1; hidden++) {
                BeltGraph<Integer> g = new BeltGraph<>();
                Cell<Integer> in = put(g, 0, 0, 0, Kind.DIVE_IN, E, Slope.FLAT, speed);
                Cell<Integer> out = put(g, hidden + 1, 0, 0, Kind.DIVE_OUT, E, Slope.FLAT, speed);
                Cell<Integer> end = belt(g, hidden + 2, 0, 0, E, speed);
                BeltGraph<Integer> plain = new BeltGraph<>();
                for (int x = 0; x <= hidden + 2; x++) belt(plain, x, 0, 0, E, speed);
                if (hidden > reach) {
                    Check.that(in.next() == null, "too far apart");
                    continue;
                }
                Check.that(in.next() == out && out.next() == end, "the ends find each other");
                Check.equal(UNIT * (hidden + 1), in.length(), "length");
                in.insert(LEFT, 3, 1);
                plain.get(0, 0, 0).insert(LEFT, 3, 1);
                // As slow as a belt of that length.
                for (int t = 0; t < (hidden + 3) * UNIT / speed; t++) {
                    g.tick();
                    plain.tick();
                    Check.equal(plain.get(hidden + 2, 0, 0).count(LEFT), end.count(LEFT), "arrives at the same time");
                }
                // Backed up, it holds as much as a belt of that length.
                for (int t = 0; t < 400; t++) {
                    feed(in, LEFT);
                    feed(plain.get(0, 0, 0), LEFT);
                    g.tick();
                    plain.tick();
                    sane(g, true, "dive");
                }
                Check.equal(total(plain), total(g), "same room");
                Check.equal(4 * (hidden + 3), total(g), "4 items a block");
                int held = in.count(LEFT);
                // Losing the far end does not lose the items; getting it back sets them free.
                List<Integer> dropped = g.remove(hidden + 1, 0, 0);
                Check.equal(4, dropped.size(), "only what was on the end");
                g.tick();
                Check.equal(held, in.count(LEFT), "the rest waits");
                put(g, 1, 0, 0, Kind.DIVE_OUT, E, Slope.FLAT, speed);
                for (int x = 2; x < 20; x++) belt(g, x, 0, 0, E, speed);
                for (int t = 0; t < 20 * UNIT / speed; t++) {
                    g.tick();
                    sane(g, false, "shorter dive");
                }
                Check.equal(0, in.count(LEFT), "all came out");
            }
        }
        BeltGraph<Integer> g = new BeltGraph<>();
        Cell<Integer> a = put(g, 0, 0, 0, Kind.DIVE_IN, N, Slope.FLAT, 16), b = put(g, 0, 0, -1, Kind.DIVE_IN, N, Slope.FLAT, 32);
        Cell<Integer> bo = put(g, 0, 0, -3, Kind.DIVE_OUT, N, Slope.FLAT, 32), ao = put(g, 0, 0, -4, Kind.DIVE_OUT, N, Slope.FLAT, 16);
        Check.that(a.next() == ao && b.next() == bo, "different speeds cross");
        Cell<Integer> mid = put(g, 0, 0, -2, Kind.DIVE_IN, N, Slope.FLAT, 16);
        Check.that(mid.next() == ao && a.next() == null, "the nearest one wins");
        g.remove(0, 0, -2);
        Check.that(a.next() == ao, "and gives it back");
        Cell<Integer> side = belt(g, 1, 0, 0, W, 16);
        Check.that(side.next() == null, "no side-loading into a dive");
    }

    /** Priorities, side inputs, and belts that are held. */
    static void dividerRules() {
        for (int speed : SPEEDS) {
            // Three belts run into a divider with one way out
            for (int first = -1; first < 3; first++) {
                BeltGraph<Integer> g = new BeltGraph<>();
                List<Cell<Integer>> from = List.of(belt(g, 0, 0, 2, N, speed), belt(g, -2, 0, 0, E, speed), belt(g, 2, 0, 0, W, speed));
                belt(g, 0, 0, 1, N, speed);
                belt(g, -1, 0, 0, E, speed);
                belt(g, 1, 0, 0, W, speed);
                Cell<Integer> d = put(g, 0, 0, 0, Kind.DIVIDER, N, Slope.FLAT, speed);
                d.rule(-1, 0, first);
                belt(g, 0, 0, -1, N, speed);
                Cell<Integer> end = belt(g, 0, 0, -2, N, speed);
                int[] got = new int[3];
                Map<Integer, Integer> source = new HashMap<>();
                int ticks = 160 * UNIT / speed;
                for (int t = 0; t < ticks; t++) {
                    for (int k = 0; k < 3; k++) for (int lane = 0; lane < 2; lane++) {
                        // The one that goes first runs dry half way through
                        if (k == first && t > ticks / 2) continue;
                        int a = serial;
                        feed(from.get(k), lane);
                        for (int i = a; i < serial; i++) source.put(i, k);
                    }
                    g.tick();
                    sane(g, true, "three in one");
                    for (int lane = 0; lane < 2; lane++) for (int id : drain(end, lane)) {
                        got[source.get(id)]++;
                        if (first >= 0 && t > ticks / 8 && t < ticks / 2) Check.equal(first, source.get(id), "only the first one while it has any");
                    }
                }
                Check.near(8.0 * ticks * speed / UNIT, got[0] + got[1] + got[2], 8 * 5, "the way out is kept full");
                if (first < 0) Check.that(Math.abs(got[0] - got[1]) <= 2 && Math.abs(got[1] - got[2]) <= 2, "in turn: " + got[0] + " " + got[1] + " " + got[2]);
                else Check.that(Math.abs(got[(first + 1) % 3] - got[(first + 2) % 3]) <= 2 && got[(first + 1) % 3] > 50, "then the others in turn");
            }
            // One in, three out: the left one first, and the others only get what it can't take
            BeltGraph<Integer> g = new BeltGraph<>();
            Cell<Integer> in = belt(g, 0, 0, 1, N, speed), d = put(g, 0, 0, 0, Kind.DIVIDER, N, Slope.FLAT, speed);
            List<Cell<Integer>> ends = List.of(belt(g, 0, 0, -1, N, speed), belt(g, -1, 0, 0, W, speed), belt(g, 1, 0, 0, E, speed));
            d.rule(1, 2, -1);
            int ticks = 80 * UNIT / speed;
            int[] got = new int[3];
            for (int t = 0; t < 2 * ticks; t++) {
                for (int lane = 0; lane < 2; lane++) feed(in, lane);
                g.tick();
                for (int k = 0; k < 3; k++) {
                    if (k == 1 && t >= ticks) continue;
                    for (int lane = 0; lane < 2; lane++) got[k] += drain(ends.get(k), lane).size();
                }
                if (t == ticks - 1) Check.that(got[0] + got[2] == 0 && got[1] > 500, "all to the left: " + got[0] + " " + got[1] + " " + got[2]);
            }
            Check.that(Math.abs(got[0] - got[2]) <= 2 && got[0] > 250, "left is full: shared by the others");
            // What the filter lets through goes right now
            d.filter = i -> i % 2 == 0;
            for (int t = 0; t < ticks; t++) {
                for (int lane = 0; lane < 2; lane++) feed(in, lane);
                g.tick();
                for (int k = 0; k < 3; k++) for (int lane = 0; lane < 2; lane++) for (int id : drain(ends.get(k), lane)) {
                    if (t > ticks / 4) Check.equal(id % 2 == 0, k == 2, "sorted to the right");
                }
            }
            // Held
            BeltGraph<Integer> line = new BeltGraph<>();
            in = belt(line, 0, 0, 3, N, speed);
            belt(line, 0, 0, 2, N, speed);
            Cell<Integer> gate = belt(line, 0, 0, 1, N, speed), end = belt(line, 0, 0, 0, N, speed);
            int out = 0;
            for (int t = 0; t < ticks; t++) {
                if (t == ticks / 2) gate.stop(true);
                for (int lane = 0; lane < 2; lane++) feed(in, lane);
                line.tick();
                sane(line, true, "held");
                for (int lane = 0; lane < 2; lane++) out += drain(end, lane).size();
                if (t == ticks * 3 / 4) out = 0;
            }
            Check.that(out == 0 && gate.count(0) > 0 && !line.busy(), "nothing gets past, and all is asleep");
            gate.stop(false);
            for (int t = 0; t < ticks; t++) {
                line.tick();
                for (int lane = 0; lane < 2; lane++) out += drain(end, lane).size();
            }
            Check.that(out >= 20 && total(line) == 0, "and on it goes: " + out);
        }
    }

    static void dividers() {
        for (int speed : SPEEDS) {
            BeltGraph<Integer> g = new BeltGraph<>();
            Cell<Integer> first = belt(g, 0, 0, 2, N, speed);
            belt(g, 0, 0, 1, N, speed);
            Cell<Integer> d = put(g, 0, 0, 0, Kind.DIVIDER, N, Slope.FLAT, speed);
            List<Cell<Integer>> ends = new ArrayList<>();
            belt(g, 0, 0, -1, N, speed);
            ends.add(belt(g, 0, 0, -2, N, speed));
            belt(g, -1, 0, 0, W, speed);
            ends.add(belt(g, -2, 0, 0, W, speed));
            belt(g, 1, 0, 0, E, speed);
            ends.add(belt(g, 2, 0, 0, E, speed));
            int[][] got = new int[3][2];
            Map<Integer, Integer> lanes = new HashMap<>();
            int ticks = 120 * UNIT / speed;
            for (int t = 0; t < ticks; t++) {
                for (int lane = 0; lane < 2; lane++) {
                    int a = serial;
                    feed(first, lane);
                    for (int i = a; i < serial; i++) lanes.put(i, lane);
                }
                g.tick();
                sane(g, true, "divider");
                // The third exit stands still in the middle of the run.
                for (int k = 0; k < 3; k++) {
                    if (k == 2 && t > ticks / 3 && t < 2 * ticks / 3) continue;
                    for (int lane = 0; lane < 2; lane++) for (int id : drain(ends.get(k), lane)) {
                        Check.equal(lanes.get(id), lane, "lanes kept");
                        got[k][lane]++;
                    }
                }
            }
            int sum = 0;
            for (int[] k : got) sum += k[0] + k[1];
            Check.near(8.0 * ticks * speed / UNIT, sum, 8 * 6, "nothing is held up by one full exit");
            Check.that(Math.abs(got[0][0] - got[1][0]) <= 1 && Math.abs(got[0][1] - got[1][1]) <= 1, "fair shares");
            Check.that(got[2][0] > sum / 2 / 6 && got[2][0] < got[0][0], "the one that stood still got less");

            // A filter: even numbers go ahead, the rest to the sides.
            int[] wrong = {0, 0};
            d.filter = i -> i % 2 == 0;
            int even = 0;
            for (int t = 0; t < ticks; t++) {
                for (int lane = 0; lane < 2; lane++) feed(first, lane);
                g.tick();
                sane(g, true, "filter");
                for (int k = 0; k < 3; k++) for (int lane = 0; lane < 2; lane++) for (int id : drain(ends.get(k), lane)) {
                    if (t < ticks / 4) continue;
                    if (id % 2 == 0) even++;
                    if ((id % 2 == 0) != (k == 0)) wrong[k == 0 ? 0 : 1]++;
                }
            }
            Check.that(wrong[0] == 0 && wrong[1] == 0 && even > 50, "sorted: " + wrong[0] + " " + wrong[1] + " " + even);

            // Nowhere to go at all: it stops, and starts again.
            d.filter = null;
            for (int t = 0; t < ticks; t++) {
                for (int lane = 0; lane < 2; lane++) feed(first, lane);
                g.tick();
            }
            int full = total(g);
            g.tick();
            Check.equal(full, total(g), "full");
            Check.that(!d.moving(0) && !first.moving(1), "backed up");
            int freed = 0;
            for (int t = 0; t < ticks; t++) {
                g.tick();
                for (int lane = 0; lane < 2; lane++) freed += drain(ends.get(1), lane).size();
            }
            Check.equal(full - freed, total(g), "runs again");
            Check.that(freed > 16, "through the one free exit: " + freed);
        }
        // With a filter and only the way ahead, everything goes ahead. Matching items wait if there is no way ahead.
        BeltGraph<Integer> g = new BeltGraph<>();
        Cell<Integer> d = put(g, 0, 0, 0, Kind.DIVIDER, N, Slope.FLAT, 16);
        Cell<Integer> ahead = belt(g, 0, 0, -1, N, 16);
        d.filter = i -> i == 7;
        d.insert(LEFT, 250, 5);
        g.tick();
        Check.equal(1, ahead.count(LEFT), "the only way out");
        g.remove(0, 0, -1);
        belt(g, 1, 0, 0, E, 16);
        d.insert(LEFT, 250, 7);
        for (int i = 0; i < 9; i++) g.tick();
        Check.equal(1, d.count(LEFT), "waits for its own way");
    }

    // ---- loops ----

    /** A rectangle of belts that runs clockwise. */
    static List<Cell<Integer>> ring(BeltGraph<Integer> g, int x0, int z0, int w, int h, int... speeds) {
        List<Cell<Integer>> out = new ArrayList<>();
        int i = 0;
        for (int x = 0; x < w - 1; x++) out.add(belt(g, x0 + x, 0, z0, E, speeds[i++ % speeds.length]));
        for (int z = 0; z < h - 1; z++) out.add(belt(g, x0 + w - 1, 0, z0 + z, S, speeds[i++ % speeds.length]));
        for (int x = w - 1; x > 0; x--) out.add(belt(g, x0 + x, 0, z0 + h - 1, W, speeds[i++ % speeds.length]));
        for (int z = h - 1; z > 0; z--) out.add(belt(g, x0, 0, z0 + z, N, speeds[i++ % speeds.length]));
        return out;
    }

    static void loops() {
        for (int speed : SPEEDS) for (int size : new int[] {2, 3, 9}) {
            BeltGraph<Integer> g = new BeltGraph<>();
            List<Cell<Integer>> ring = ring(g, 0, 0, size, size, speed);
            for (Cell<Integer> c : ring) pack(c);
            int n = total(g);
            Check.equal(ring.size() * 8, n, "packed");
            String before = null;
            for (int t = 0; t < 3 * ring.size() * UNIT / speed; t++) {
                g.tick();
                if (t == 0) before = dump(g);
                sane(g, true, "packed loop");
                g.forEach(c -> {
                    for (int lane = 0; lane < 2; lane++) for (int i = 0; i < 4; i++) {
                        Check.equal(speed, c.pos(lane, i) - c.prevPos(lane, i), "every item moves a full step");
                    }
                });
                if (t == ring.size() * UNIT / speed) Check.equal(before, dump(g), "once round and back in place");
            }
        }

        // Mixed speeds: as fast as the slowest part, and never stuck.
        BeltGraph<Integer> mixed = new BeltGraph<>();
        for (Cell<Integer> c : ring(mixed, 0, 0, 6, 5, 64, 16, 128, 32)) pack(c);
        int n = total(mixed);
        for (int t = 0; t < 500; t++) {
            mixed.tick();
            sane(mixed, true, "mixed loop");
            mixed.forEach(c -> Check.that(c.moving(0) && c.moving(1), "it keeps going round"));
        }
        Check.equal(n, total(mixed), "all still there");

        for (int speed : SPEEDS) {
            // A dive, two slopes and a divider in a packed loop. The divider's other exit is a dead end.
            BeltGraph<Integer> g = new BeltGraph<>();
            List<Cell<Integer>> ring = ring(g, 0, 0, 12, 4, speed);
            for (int x = 2; x < 5; x++) g.remove(x, 0, 0);
            put(g, 1, 0, 0, Kind.DIVE_IN, E, Slope.FLAT, speed);
            put(g, 5, 0, 0, Kind.DIVE_OUT, E, Slope.FLAT, speed);
            put(g, 7, 0, 0, Kind.DIVIDER, E, Slope.FLAT, speed);
            Cell<Integer> dead = belt(g, 7, 0, -1, N, speed);
            put(g, 9, 0, 3, Kind.BELT, W, Slope.UP, speed);
            g.remove(8, 0, 3);
            belt(g, 8, 1, 3, W, speed);
            put(g, 7, 0, 3, Kind.BELT, W, Slope.DOWN, speed);
            Check.equal(Shape.RIGHT, g.get(0, 0, 0).shape(), "a right turn is fed from the right");
            g.forEach(BeltChecks::pack);
            int all = total(g);
            for (int t = 0; t < 60 * UNIT / speed; t++) {
                g.tick();
                sane(g, true, "loop with everything");
                g.forEach(c -> {
                    if (c == dead) return;
                    Check.that(c.moving(0) && c.moving(1), "packed loop stands still at " + c);
                });
            }
            Check.equal(all, total(g), "all still there");

            // A loop that is fed from the side fills up completely and keeps turning.
            BeltGraph<Integer> fed = new BeltGraph<>();
            ring = ring(fed, 0, 0, 5, 5, speed);
            Cell<Integer> first = belt(fed, 2, 0, -3, S, speed);
            belt(fed, 2, 0, -2, S, speed);
            belt(fed, 2, 0, -1, S, speed);
            for (int t = 0; t < 60 * UNIT / speed; t++) {
                feed(first, 0);
                feed(first, 1);
                fed.tick();
                sane(fed, true, "fed loop");
            }
            int near = 0;
            for (Cell<Integer> c : ring) near += c.count(LEFT);
            Check.that(near >= ring.size() * 4 - 1, "the near lane fills up: " + near + " of " + ring.size() * 4);
            for (Cell<Integer> c : ring) Check.that(c.moving(LEFT), "and turns");
        }
    }

    /** Four belts in a circle, each fed from behind as well, so the circle closes only through side-loads. */
    static void pinwheel() {
        for (int speed : SPEEDS) for (int seed = 0; seed < 40; seed++) {
            Random r = new Random(seed);
            BeltGraph<Integer> g = new BeltGraph<>();
            int[][] ring = {{0, 0, E}, {1, 0, S}, {1, 1, W}, {0, 1, N}};
            List<Cell<Integer>> feeders = new ArrayList<>();
            for (int[] c : ring) {
                int dx = c[2] == E ? -1 : c[2] == W ? 1 : 0, dz = c[2] == S ? -1 : c[2] == N ? 1 : 0;
                feeders.add(belt(g, c[0] + dx, 0, c[1] + dz, c[2], SPEEDS[r.nextInt(SPEEDS.length)]));
                belt(g, c[0], 0, c[1], c[2], speed);
            }
            int in = 0, out = 0;
            for (int t = 0; t < 1500; t++) {
                for (Cell<Integer> f : feeders) if (r.nextInt(3) == 0 && f.insert(r.nextInt(2), r.nextInt(UNIT), serial++)) in++;
                if (t % 3 == 0) {
                    int[] c = ring[r.nextInt(4)];
                    Cell<Integer> from = g.get(c[0], 0, c[1]);
                    int lane = r.nextInt(2);
                    if (from.count(lane) > 0) {
                        from.take(lane, r.nextInt(from.count(lane)));
                        out++;
                    }
                }
                g.tick();
                sane(g, true, "pinwheel");
                Check.equal(in - out, total(g), "all there");
            }
            Check.that(out > 200, "it turns: " + out);
        }
    }

    // ---- random belts ----

    static final int SIZE = 9;

    static Spec randomSpec(Random r) {
        int speed = SPEEDS[r.nextInt(SPEEDS.length)];
        int k = r.nextInt(20);
        Kind kind = k < 15 ? Kind.BELT : k < 17 ? Kind.DIVIDER : k == 17 ? Kind.DIVE_OUT : Kind.DIVE_IN;
        int s = r.nextInt(12);
        Slope slope = kind != Kind.BELT || s > 1 ? Slope.FLAT : s == 0 ? Slope.UP : Slope.DOWN;
        if (kind != Kind.BELT && kind != Kind.DIVIDER) speed = 16;
        return new Spec(kind, r.nextInt(4), slope, speed, 4);
    }

    static Cell<Integer> randomCell(BeltGraph<Integer> g, Random r) {
        for (int i = 0; i < 30; i++) {
            Cell<Integer> c = g.get(r.nextInt(SIZE), r.nextInt(2), r.nextInt(SIZE));
            if (c != null) return c;
        }
        return null;
    }

    /** Building, tearing down, dropping and grabbing at random: nothing is ever lost, doubled or overlapping, and two graphs stay the same. */
    static void fuzz() {
        for (int seed = 0; seed < 60; seed++) {
            BeltGraph<Integer> g = new BeltGraph<>(), twin = new BeltGraph<>();
            Random r = new Random(seed);
            Set<Integer> there = new HashSet<>();
            for (int t = 0; t < 2500; t++) {
                int edits = t < 100 ? 3 : r.nextInt(25) == 0 ? 1 : 0;
                for (int e = 0; e < edits; e++) {
                    int x = r.nextInt(SIZE), y = r.nextInt(6) == 0 ? 1 : 0, z = r.nextInt(SIZE);
                    if (r.nextInt(5) == 0) {
                        List<Integer> out = g.remove(x, y, z);
                        Check.equal(out, twin.remove(x, y, z), "twins drop the same");
                        for (int id : out) Check.that(there.remove(id), "dropped something that was not there");
                    } else {
                        Spec s = randomSpec(r);
                        Cell<Integer> c = g.put(x, y, z, s), d = twin.put(x, y, z, s);
                        if (s.kind() == Kind.DIVIDER && r.nextInt(3) == 0) c.filter = d.filter = i -> i % 3 == 0;
                        else c.filter = d.filter = null;
                        int out = r.nextInt(5) - 2, sort = r.nextInt(3), in = r.nextInt(5) - 2;
                        c.rule(out, sort, in);
                        d.rule(out, sort, in);
                        boolean halt = r.nextInt(12) == 0;
                        c.stop(halt);
                        d.stop(halt);
                    }
                }
                for (int k = 0; k < 4; k++) {
                    Cell<Integer> c = randomCell(g, r);
                    if (c == null) continue;
                    Cell<Integer> d = twin.get(c.x, c.y, c.z);
                    int lane = r.nextInt(2);
                    if (r.nextInt(4) > 0) {
                        int pos = r.nextInt(UNIT), id = serial++;
                        if (r.nextBoolean()) pos = c.fit(lane, pos);
                        boolean in = c.insert(lane, pos, id);
                        Check.equal(in, d.insert(lane, pos, id), "twins accept the same");
                        if (in) there.add(id);
                    } else if (c.count(lane) > 0) {
                        int i = r.nextInt(c.count(lane)), id = c.take(lane, i);
                        Check.equal(id, d.take(lane, i), "twins give the same");
                        Check.that(there.remove(id), "took something that was not there");
                    }
                }
                g.tick();
                twin.tick();
                sane(g, false, "seed " + seed + " tick " + t);
                Check.equal(there.size(), total(g), "seed " + seed + " tick " + t + ": items lost or made");
                if (t % 100 == 0) Check.equal(dump(g), dump(twin), "twins, seed " + seed + " tick " + t);
            }
            Set<Integer> left = new HashSet<>();
            g.forEach(c -> {
                for (int lane = 0; lane < 2; lane++) for (int i = 0; i < c.count(lane); i++) left.add(c.item(lane, i));
            });
            Check.equal(there, left, "the very same items");
        }
    }

    /**
     * Random belts that stay as they are. The outcome must not depend on the order of building or on which cells are asleep, items stay
     * apart over the edges too, and when all is quiet there is really nothing left that could move.
     */
    static void orderAndSleep() {
        int loops = 0, quiet = 0;
        long[] wasted = new long[2];
        for (int seed = 0; seed < 400; seed++) {
            Random r = new Random(1000 + seed);
            Map<Integer, Spec> plan = new HashMap<>();
            int cells = 20 + r.nextInt(70);
            for (int i = 0; i < cells; i++) plan.put(r.nextInt(SIZE) * 100 + r.nextInt(SIZE) * 10 + (r.nextInt(8) == 0 ? 1 : 0), randomSpec(r));
            if (r.nextInt(2) == 0) {
                // Lay a few loops over it.
                for (int k = 0; k < 2; k++) {
                    int x = r.nextInt(4), z = r.nextInt(4), w = 2 + r.nextInt(4), h = 2 + r.nextInt(4), speed = SPEEDS[r.nextInt(SPEEDS.length)];
                    for (int i = 0; i < w - 1; i++) {
                        plan.put((x + i) * 100 + z * 10, Spec.belt(E, speed));
                        plan.put((x + w - 1 - i) * 100 + (z + h - 1) * 10, Spec.belt(W, speed));
                    }
                    for (int i = 0; i < h - 1; i++) {
                        plan.put((x + w - 1) * 100 + (z + i) * 10, Spec.belt(S, speed));
                        plan.put(x * 100 + (z + h - 1 - i) * 10, Spec.belt(N, speed));
                    }
                    if (r.nextBoolean()) plan.put(x * 100 + z * 10, new Spec(Kind.BELT, E, Slope.FLAT, speed, 0));
                    if (r.nextBoolean() && w > 2) plan.put((x + 1) * 100 + z * 10, new Spec(Kind.DIVIDER, E, Slope.FLAT, speed, 0));
                }
                loops++;
            }
            List<Integer> keys = new ArrayList<>(plan.keySet());
            List<BeltGraph<Integer>> graphs = new ArrayList<>();
            for (int k = 0; k < 3; k++) {
                BeltGraph<Integer> g = new BeltGraph<>();
                Collections.shuffle(keys, r);
                for (int key : keys) g.put(key / 100, key % 10, key / 10 % 10, plan.get(key));
                graphs.add(g);
                Random same = new Random(seed);
                plan.keySet().stream().sorted().forEach(key -> {
                    Cell<Integer> c = g.get(key / 100, key % 10, key / 10 % 10);
                    c.rule(same.nextInt(5) - 2, same.nextInt(3), same.nextInt(5) - 2);
                    if (c.spec.kind() == Kind.DIVIDER && same.nextInt(4) == 0) c.filter = i -> i % 3 == 0;
                    c.stop(same.nextInt(60) == 0);
                });
            }
            BeltGraph<Integer> a = graphs.get(0), b = graphs.get(1), awake = graphs.get(2);
            boolean dense = r.nextBoolean();
            for (int t = 0; t < 400; t++) {
                int drops = t < 150 ? dense ? 30 : 3 : 0;
                for (int k = 0; k < drops; k++) {
                    Cell<Integer> c = randomCell(a, r);
                    if (c == null) continue;
                    int lane = r.nextInt(2), pos = c.fit(lane, r.nextInt(UNIT)), id = serial++;
                    boolean in = c.insert(lane, pos, id);
                    Check.equal(in, b.get(c.x, c.y, c.z).insert(lane, pos, id), "same room");
                    Check.equal(in, awake.get(c.x, c.y, c.z).insert(lane, pos, id), "same room");
                }
                // Later on, let a full works go quiet and then take something out here and there.
                if (t > 200 && t < 350 && t % 12 == 0) {
                    Cell<Integer> c = randomCell(a, r);
                    int lane = r.nextInt(2);
                    if (c != null && c.count(lane) > 0) {
                        int i = r.nextInt(c.count(lane)), id = c.take(lane, i);
                        Check.equal(id, b.get(c.x, c.y, c.z).take(lane, i), "same item");
                        Check.equal(id, awake.get(c.x, c.y, c.z).take(lane, i), "same item");
                    }
                }
                awake.forEach(Cell::touch);
                a.tick();
                b.tick();
                awake.tick();
                sane(a, true, "seed " + seed + " tick " + t);
                a.forEach(c -> wasted(c, wasted));
                if (t % 7 == 0 || t > 390) {
                    Check.equal(dump(a), dump(b), "building order matters, seed " + seed + " tick " + t);
                    Check.equal(dump(a), dump(awake), "sleep matters, seed " + seed + " tick " + t);
                }
            }
            // Quiet means: one more tick with everything awake changes nothing.
            boolean[] still = {true};
            a.forEach(c -> {
                for (int lane = 0; lane < 2; lane++) for (int i = 0; i < c.count(lane); i++) still[0] &= c.pos(lane, i) == c.prevPos(lane, i);
            });
            if (still[0]) {
                quiet++;
                a.forEach(BeltChecks::stuck);
            }
        }
        Check.that(loops > 100 && quiet > 50, "the seeds cover both: " + loops + " " + quiet);
        // In a loop with side-loads, or with a divider that others feed or that has a first exit, the look ahead guesses low now and then.
        Check.that(wasted[0] * 6_000 < wasted[1], "steps cut short without need: " + wasted[0] + " of " + wasted[1]);
    }

    /** Counts items that made less than a full step although nothing stood right in front of them. */
    private static void wasted(Cell<Integer> c, long[] tally) {
        for (int lane = 0; lane < 2; lane++) for (int i = 0; i < c.count(lane); i++) {
            int p = c.pos(lane, i), step = p - c.prevPos(lane, i);
            tally[1]++;
            if (step >= c.spec.speed() || c.prevPos(lane, i) < 0 || c.stopped()) continue;
            // Side-loaded just now from a slower belt.
            if (p >= BeltGraph.MERGE && p < BeltGraph.MERGE + SPACING && (step == 16 || step == 32)) continue;
            Cell<Integer> to = c.next();
            int room;
            if (i > 0) room = c.pos(lane, i - 1) - SPACING - p;
            else if (c.spec.kind() == Kind.DIVIDER || to == null || to.sideFed() || !through(c, to)) room = c.length() - 1 - p;
            else room = to.count(lane) == 0 ? SPACING : c.length() + to.pos(lane, to.count(lane) - 1) - SPACING - p;
            if (room > 0) {
                tally[0]++;
            }
        }
    }

    /** Checks by its own simple rules that the front items of a cell really cannot go on. */
    private static void stuck(Cell<Integer> c) {
        if (c.spec.kind() == Kind.DIVIDER || c.stopped()) return;
        for (int lane = 0; lane < 2; lane++) {
            if (c.count(lane) == 0) continue;
            int p = c.pos(lane, 0), want = c.length() - 1;
            Cell<Integer> to = c.next();
            if (to != null && through(c, to)) {
                Check.that(to.count(lane) > 0, "nothing in the way at " + c);
                want = Math.min(want, c.length() + to.pos(lane, to.count(lane) - 1) - SPACING);
            }
            // At a divider with others it may have been their turn when this one was already further on
            if (to != null && to.sideFed()) Check.that(p >= want, "the front item at " + c);
            else Check.equal(want, p, "the front item at " + c);
            for (int i = 1; i < c.count(lane); i++) Check.equal(SPACING, c.pos(lane, i - 1) - c.pos(lane, i), "closed up at " + c);
        }
    }

    // ---- path ----

    static void path() {
        float[] p = new float[5], q = new float[5];
        for (Shape shape : Shape.values()) for (int lane = 0; lane < 2; lane++) {
            BeltPath.sample(shape, Slope.FLAT, lane, 1, p);
            Check.near(lane == 0 ? 5 / 16.0 : 11 / 16.0, p[0], 1e-6, "leaves on its lane");
            Check.near(0, p[2], 1e-6, "leaves at the north edge");
            Check.near(0, p[3], 1e-6, "heading north");
            BeltPath.sample(shape, Slope.FLAT, lane, 0, p);
            double inner = 5 / 16.0, outer = 11 / 16.0;
            if (shape == Shape.LEFT) {
                Check.near(0, p[0], 1e-6, "comes in from the west");
                Check.near(lane == LEFT ? inner : outer, p[2], 1e-6, "left lane is the inner one");
                Check.near(-90, p[3], 1e-6, "heading east");
            } else if (shape == Shape.RIGHT) {
                Check.near(1, p[0], 1e-6, "comes in from the east");
                Check.near(lane == LEFT ? outer : inner, p[2], 1e-6, "left lane is the outer one");
                Check.near(90, p[3], 1e-6, "heading west");
            } else {
                Check.near(1, p[2], 1e-6, "comes in from the south");
            }
            // No jumps, and the cell before joins up.
            for (double t = -0.5; t < 1.5; t += 0.01) {
                BeltPath.sample(shape, Slope.FLAT, lane, t, p);
                BeltPath.sample(shape, Slope.FLAT, lane, t + 0.01, q);
                Check.near(0, Math.hypot(p[0] - q[0], p[2] - q[2]), 0.012, "smooth at " + t);
                Check.near(0.25, p[1], 1e-6, "flat");
            }
            int from = shape == Shape.LEFT ? E : shape == Shape.RIGHT ? W : N;
            BeltPath.sample(Shape.STRAIGHT, Slope.FLAT, lane, 0.9, p);
            BeltPath.turn(from, p);
            BeltPath.sample(shape, Slope.FLAT, lane, -0.1, q);
            int dx = from == E ? -1 : from == W ? 1 : 0, dz = from == N ? 1 : 0;
            Check.near(p[0] + dx, q[0], 1e-6, "x before the edge");
            Check.near(p[2] + dz, q[2], 1e-6, "z before the edge");
            Check.near(p[3], q[3], 1e-6, "yaw before the edge");
        }
        BeltPath.sample(Shape.STRAIGHT, Slope.UP, 0, 0, p);
        Check.near(0.25, p[1], 1e-6, "starts low");
        BeltPath.sample(Shape.STRAIGHT, Slope.UP, 0, 0.5, p);
        Check.near(0.75, p[1], 1e-6, "half way up");
        Check.near(45, p[4], 1e-6, "nose up");
        BeltPath.sample(Shape.STRAIGHT, Slope.DOWN, 0, 0, p);
        Check.near(1.25, p[1], 1e-6, "starts high");
        BeltPath.sample(Shape.STRAIGHT, Slope.DOWN, 0, 1, p);
        Check.near(0.25, p[1], 1e-6, "ends low");
    }

    // ---- speed ----

    /** Times 20,000 packed belts. Only printed. */
    static void benchmark() {
        for (int kind = 0; kind < 5; kind++) {
            String[] names = {"moving, 100 lines of 200", "moving, 20 closed loops of 1000", "blocked", "empty", "moving, freshly rebuilt each tick"};
            BeltGraph<Integer> g = new BeltGraph<>();
            List<Cell<Integer>> firsts = new ArrayList<>(), lasts = new ArrayList<>();
            long build = System.nanoTime();
            if (kind == 1) {
                for (int k = 0; k < 20; k++) ring(g, 0, k * 10, 496, 6, 64);
            } else {
                for (int k = 0; k < 100; k++) for (int i = 0; i < 200; i++) {
                    Cell<Integer> c = belt(g, k * 2, 0, -i, N, 64);
                    if (i == 0) firsts.add(c);
                    if (i == 199) lasts.add(c);
                }
            }
            g.tick();
            build = System.nanoTime() - build;
            if (kind != 3) g.forEach(BeltChecks::pack);
            int ticks = 1200;
            long[] times = new long[ticks];
            for (int t = 0; t < ticks; t++) {
                if (kind == 0 || kind == 4) {
                    for (Cell<Integer> c : lasts) for (int lane = 0; lane < 2; lane++) drain(c, lane);
                    for (Cell<Integer> c : firsts) for (int lane = 0; lane < 2; lane++) feed(c, lane);
                }
                if (kind == 4) g.put(1, 0, 0, Spec.belt(t & 1, 64));
                long a = System.nanoTime();
                g.tick();
                times[t] = System.nanoTime() - a;
            }
            long[] late = java.util.Arrays.copyOfRange(times, ticks / 2, ticks);
            java.util.Arrays.sort(late);
            System.out.printf("  %d belts, %d items, %s: %.3f ms a tick (median), %.3f ms (99%%); built in %.1f ms%n",
                    g.size(), total(g), names[kind], late[late.length / 2] / 1e6, late[late.length * 99 / 100] / 1e6, build / 1e6);
        }
    }

    private BeltChecks() {}
}
