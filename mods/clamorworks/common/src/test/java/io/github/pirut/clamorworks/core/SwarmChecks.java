package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.swarm.Columns;
import io.github.pirut.clamorworks.core.swarm.Crowd;
import io.github.pirut.clamorworks.core.swarm.FlowField;
import io.github.pirut.clamorworks.core.swarm.Front;
import io.github.pirut.clamorworks.core.swarm.Ground;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** How the Skarn march: the flow field, the crowd and the columns. */
final class SwarmChecks {
    /** Land in an array. */
    private static final class Land implements Ground {
        final int size;
        final int[] y;
        final float[] c;
        int asked;

        Land(int size) {
            this.size = size;
            y = new int[size * size];
            c = new float[size * size];
            Arrays.fill(c, 1);
        }

        @Override
        public int height(int x, int z) {
            asked++;
            return y[z * size + x];
        }

        @Override
        public float cost(int x, int z) {
            return c[z * size + x];
        }

        void wall(int x0, int z0, int x1, int z1, float cost) {
            for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) c[z * size + x] = cost;
        }
    }

    private static FlowField field(Land l, int cell, FlowField.Rules rules) {
        FlowField f = new FlowField(l, l.size, cell, rules);
        f.center(l.size / 2, l.size / 2);
        return f;
    }

    private static void finish(FlowField f) {
        for (int i = 0; !f.work(5000); i++) if (i > 5000) throw new AssertionError("the field never settles");
    }

    /** Walks along the field; returns the steps taken, or -1 if it gets lost. Notes the dearest ground it crossed. */
    private static double walk(Land l, FlowField f, double x, double z, double tx, double tz, float[] dearest) {
        float[] way = new float[2];
        double gone = 0;
        dearest[0] = 0;
        while (Math.hypot(tx - x, tz - z) > 1.5) {
            if (!f.way(x, z, way)) return -1;
            x += way[0] * 0.25;
            z += way[1] * 0.25;
            if (x < 0 || z < 0 || x >= l.size || z >= l.size) return -1;
            dearest[0] = Math.max(dearest[0], l.c[(int) z * l.size + (int) x]);
            gone += 0.25;
            if (gone > 8 * l.size) return -1;
        }
        return gone;
    }

    static void flow() {
        // Open ground: straight there, at any angle.
        for (int cell = 1; cell <= 2; cell++) {
            Land open = new Land(200);
            FlowField f = field(open, cell, FlowField.Rules.WALKER);
            f.target(100, 100, 0);
            finish(f);
            float[] way = new float[2], dear = new float[1];
            for (int a = 0; a < 360; a += 7) {
                double x = 100.5 + 80 * Math.cos(Math.toRadians(a)), z = 100.5 + 80 * Math.sin(Math.toRadians(a));
                Check.that(f.way(x, z, way), "a way from everywhere");
                Check.near(1, Math.hypot(way[0], way[1]), 1e-4, "a unit vector");
                double off = Math.toDegrees(Math.acos(Math.min(1, (way[0] * (100.5 - x) + way[1] * (100.5 - z)) / 80)));
                Check.that(off < 7, "straight for it from " + a + " degrees, but off by " + off);
                Check.near(80, f.distance(x, z), 5, "the distance");
                double gone = walk(open, f, x, z, 100.5, 100.5, dear);
                Check.that(gone > 0 && gone < 84, "a straight march: " + gone);
            }
            Check.that(!f.way(-5, 3, way) && !f.inside(200.5, 3) && f.distance(-5, 3) == FlowField.FAR, "nothing outside");
        }

        // A wall: round it when that is shorter, through it when not.
        float[] dear = new float[1];
        Land l = new Land(120);
        l.wall(10, 60, 109, 61, 20);
        FlowField f = field(l, 1, FlowField.Rules.WALKER);
        f.target(60, 20, 0);
        finish(f);
        Check.that(walk(l, f, 60.5, 100.5, 60.5, 20.5, dear) > 0 && dear[0] == 20, "through the middle of a long wall");
        Check.that(walk(l, f, 12.5, 75.5, 60.5, 20.5, dear) > 0 && dear[0] == 1, "round its end");
        l.wall(10, 60, 109, 61, 400);
        f.changed(10, 60, 109, 61);
        finish(f);
        Check.that(walk(l, f, 60.5, 100.5, 60.5, 20.5, dear) > 0 && dear[0] == 1, "a strong wall is walked round");
        // A hole is found as soon as it is there.
        l.wall(70, 60, 71, 61, 1);
        f.changed(70, 60, 71, 61);
        Check.that(f.busy(), "something to do");
        finish(f);
        double gone = walk(l, f, 60.5, 100.5, 60.5, 20.5, dear);
        Check.that(gone > 0 && gone < 95 && dear[0] == 1, "through the hole: " + gone);

        // Heights: a cliff with one ramp. Giants step higher.
        Land hill = new Land(100);
        for (int z = 0; z < 50; z++) for (int x = 0; x < 100; x++) hill.y[z * 100 + x] = 8;
        for (int i = 1; i < 8; i++) for (int x = 80; x < 84; x++) hill.y[(50 + 7 - i) * 100 + x] = i;
        FlowField up = field(hill, 1, FlowField.Rules.WALKER);
        up.target(20, 20, 0);
        finish(up);
        double[] at = {20.5, 90.5};
        float[] way = new float[2];
        int climbed = 0;
        for (int i = 0; i < 2000 && Math.hypot(at[0] - 20.5, at[1] - 20.5) > 1.5; i++) {
            int before = hill.y[(int) at[1] * 100 + (int) at[0]];
            Check.that(up.way(at[0], at[1], way), "a way up");
            at[0] += way[0] * 0.25;
            at[1] += way[1] * 0.25;
            climbed = Math.max(climbed, hill.y[(int) at[1] * 100 + (int) at[0]] - before);
        }
        Check.that(climbed == 1, "up the ramp, a step at a time: " + climbed);
        Check.that(Math.hypot(at[0] - 20.5, at[1] - 20.5) <= 1.5, "and there");
        FlowField never = field(hill, 1, new FlowField.Rules(1, 3, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY));
        never.target(20, 90, 0);
        finish(never);
        Check.that(never.distance(20.5, 20.5) > 120 && never.distance(20.5, 20.5) < 400, "down by the ramp only");

        // No ground, and two targets, one of them liked less.
        Land pit = new Land(100);
        for (int z = 0; z < 100; z++) pit.y[z * 100 + 50] = Ground.NONE;
        FlowField two = field(pit, 1, FlowField.Rules.WALKER);
        Check.that(two.target(10, 50, 0) && two.target(40, 50, 25) && !two.target(500, 3, 0), "targets inside only");
        finish(two);
        Check.equal(FlowField.FAR, two.distance(70, 50), "no way over nothing");
        Check.that(!two.way(70, 50, way), "and none is claimed");
        Check.that(two.way(29.5, 50.5, way) && way[0] < 0 && two.way(38.5, 50.5, way) && way[0] > 0, "the nearer one, all told");
        float was = two.distance(29.5, 50.5);
        two.clearTargets();
        two.target(40, 50, 0);
        Check.that(two.way(29.5, 50.5, way) && two.distance(29.5, 50.5) == was && was < 30, "the old field can be read until the new one is there");
        finish(two);
        two.clearTargets();
        Check.that(!two.way(29.5, 50.5, way) && two.distance(29.5, 50.5) == FlowField.FAR, "no target, no way");
        two.target(40, 50, 0);
        finish(two);
        Check.that(two.way(29.5, 50.5, way) && way[0] > 0, "then they turn");
    }

    /** After any changes, in any slices, the field is the same as one made from scratch. */
    static void flowChanges() {
        for (int seed = 0; seed < 30; seed++) {
            Random r = new Random(seed);
            Land l = new Land(70);
            for (int i = 0; i < l.c.length; i++) {
                l.y[i] = r.nextInt(8) == 0 ? r.nextInt(6) : 0;
                if (r.nextInt(5) == 0) l.c[i] = 1 + r.nextInt(40);
                if (r.nextInt(25) == 0) l.c[i] = 0;
            }
            FlowField f = field(l, 1, FlowField.Rules.WALKER);
            f.target(20, 20, 0);
            f.target(50, 45, 10);
            for (int round = 0; round < 40; round++) {
                for (int k = 0; k < 1 + r.nextInt(6); k++) {
                    int x = r.nextInt(70), z = r.nextInt(70), w = r.nextInt(8);
                    for (int i = 0; i <= w && x + i < 70; i++) {
                        int at = z * 70 + x + i;
                        l.c[at] = r.nextInt(3) == 0 ? 1 + r.nextInt(60) : r.nextInt(6) == 0 ? -1 : 1;
                        if (r.nextInt(5) == 0) l.y[at] = r.nextInt(30) == 0 ? Ground.NONE : r.nextInt(5);
                        f.changed(x + i, z);
                    }
                    f.work(r.nextInt(300));
                }
                if (round % 4 != 3) continue;
                finish(f);
                FlowField fresh = field(l, 1, FlowField.Rules.WALKER);
                fresh.target(20, 20, 0);
                fresh.target(50, 45, 10);
                finish(fresh);
                for (int z = 0; z < 70; z++) for (int x = 0; x < 70; x++) {
                    float want = fresh.distance(x, z), got = f.distance(x, z);
                    Check.count++;
                    if (want != got && !(Math.abs(want - got) < 0.2f + want * 0.01f)) throw new AssertionError("seed " + seed + " round " + round + " at " + x + "," + z + ": " + got + " instead of " + want);
                }
            }
        }
        // After a restart the land comes back chunk by chunk, long after the field was first worked out.
        for (int seed = 0; seed < 8; seed++) {
            Random r = new Random(seed);
            Land there = new Land(160), late = new Land(160);
            for (int i = 0; i < there.c.length; i++) {
                there.y[i] = r.nextInt(9) == 0 ? r.nextInt(4) : 0;
                if (r.nextInt(6) == 0) there.c[i] = 1 + r.nextInt(30);
            }
            Arrays.fill(late.y, Ground.NONE);
            FlowField f = field(late, 2, FlowField.Rules.WALKER);
            f.target(80, 80, 0);
            finish(f);
            Check.that(!f.busy() && !f.way(30, 30, new float[2]), "nothing known of land that isn't there");
            List<Integer> chunks = new java.util.ArrayList<>();
            for (int i = 0; i < 100; i++) chunks.add(i);
            java.util.Collections.shuffle(chunks, r);
            for (int i : chunks) {
                int cx = i % 10 * 16, cz = i / 10 * 16;
                for (int z = cz; z < cz + 16; z++) for (int x = cx; x < cx + 16; x++) {
                    late.y[z * 160 + x] = there.y[z * 160 + x];
                    late.c[z * 160 + x] = there.c[z * 160 + x];
                }
                f.changed(cx, cz, cx + 15, cz + 15);
                f.work(r.nextInt(400));
            }
            finish(f);
            FlowField whole = field(there, 2, FlowField.Rules.WALKER);
            whole.target(80, 80, 0);
            finish(whole);
            for (int z = 1; z < 160; z += 2) for (int x = 1; x < 160; x += 2) {
                float want = whole.distance(x, z), got = f.distance(x, z);
                Check.that(want == got || Math.abs(want - got) < 0.3f + want * 0.01f, "as if it had always been there: " + got + " instead of " + want);
            }
        }
        // A wall falls far out: next to nothing to do.
        Land l = new Land(400);
        for (int x = 0; x < 400; x++) l.c[100 * 400 + x] = x == 300 ? 1 : 300;
        FlowField f = field(l, 1, FlowField.Rules.WALKER);
        f.target(200, 200, 0);
        finish(f);
        l.asked = 0;
        l.c[50 * 400 + 50] = 9;
        f.changed(50, 50);
        int cells = 0;
        while (!f.work(1)) cells++;
        Check.that(cells < 4000 && l.asked < 5, "a small change far out is cheap: " + cells + " cells, " + l.asked + " looks");
    }

    static void crowd() {
        // Everyone in one heap comes apart, and then stands still.
        Random r = new Random(4);
        int n = 500;
        double[] x = new double[n], z = new double[n];
        float[] rad = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = 30_000_000 + r.nextDouble() * 6;
            z[i] = -12_345 + r.nextDouble() * 6;
            rad[i] = i < 4 ? 2 : i < 40 ? 0.9f : 0.45f;
        }
        Crowd c = new Crowd(64);
        for (int t = 0; t < 400; t++) {
            c.clear();
            for (int i = 0; i < n; i++) Check.equal(i, c.add(x[i], 64, z[i], rad[i], rad[i] * rad[i]), "numbered in order");
            c.solve();
            double sx = 0, sz = 0, most = 0;
            for (int i = 0; i < n; i++) {
                x[i] += c.pushX(i);
                z[i] += c.pushZ(i);
                most = Math.max(most, Math.hypot(c.pushX(i), c.pushZ(i)));
                Check.that(Float.isFinite(c.pushX(i)) && Float.isFinite(c.pushZ(i)), "sound numbers");
            }
            Check.that(most < 1.2, "no leaps: " + most);
            if (t == 399) Check.that(most < 0.02, "it comes to rest: " + most);
        }
        double deepest = 0;
        for (int i = 0; i < n; i++) for (int j = 0; j < i; j++) deepest = Math.max(deepest, rad[i] + rad[j] - Math.hypot(x[i] - x[j], z[i] - z[j]));
        Check.that(deepest < 0.3, "nobody stands in anybody: " + deepest);

        // Against the plain way of doing it, pair by pair.
        for (int seed = 0; seed < 60; seed++) {
            r = new Random(seed);
            int m = 2 + r.nextInt(150);
            float[] px = new float[m], pz = new float[m], py = new float[m], pr = new float[m], w = new float[m];
            double[] wantX = new double[m], wantZ = new double[m];
            c.clear();
            for (int i = 0; i < m; i++) {
                px[i] = i == 0 ? 0 : r.nextFloat() * 50 - 25;
                pz[i] = i == 0 ? 0 : r.nextFloat() * 50 - 25;
                py[i] = r.nextInt(3) * 2;
                pr[i] = 0.2f + r.nextFloat() * (r.nextInt(10) == 0 ? 4 : 0.6f);
                w[i] = r.nextInt(8) == 0 ? 0 : 1 + r.nextFloat() * 5;
                c.add(px[i], py[i], pz[i], pr[i], w[i]);
            }
            c.solve();
            if (seed == 0) {
                Crowd same = new Crowd(4);
                double[] ax = new double[m], az = new double[m];
                for (int i = 0; i < m; i++) {
                    ax[i] = px[i];
                    az[i] = pz[i];
                }
                same.solve(ax, az, pr, m);
                Check.equal(m, same.size(), "from arrays");
            }
            int[] out = new int[m];
            int got = c.near(3, 4, 7, out), want = 0;
            Set<Integer> found = new HashSet<>();
            for (int i = 0; i < got; i++) Check.that(found.add(out[i]), "found once");
            for (int i = 0; i < m; i++) {
                boolean in = Math.hypot(px[i] - 3, pz[i] - 4) < 7 + pr[i];
                if (in) want++;
                Check.equal(in, found.contains(i), "who is near");
                for (int j = 0; j < m; j++) {
                    double dx = px[i] - px[j], dz = pz[i] - pz[j], d = Math.hypot(dx, dz), deep = pr[i] + pr[j] - d;
                    if (i == j || deep <= 0 || Math.abs(py[i] - py[j]) > 2.5 || w[i] + w[j] == 0) continue;
                    double part = w[i] == 0 ? 0 : w[j] == 0 ? 1 : w[j] / (w[i] + w[j]);
                    wantX[i] += dx / d * deep * 0.5 * part;
                    wantZ[i] += dz / d * deep * 0.5 * part;
                }
                if (w[i] == 0) Check.that(c.pushX(i) == 0 && c.pushZ(i) == 0, "what has no mass is a rock");
            }
            Check.equal(want, got, "how many are near");
            // A list longer than what was asked for
            int[] roomy = new int[m + 50];
            Arrays.fill(roomy, -1);
            Check.equal(Math.min(3, want), c.near(3, 4, 7, roomy, 3), "no more than asked for");
            Check.equal(-1, roomy[3], "and nothing beyond");
            for (int i = 0; i < m; i++) {
                double most = 0.5 * pr[i] + 0.15, p = Math.hypot(wantX[i], wantZ[i]), k = p > most ? most / p : 1;
                Check.near(wantX[i] * k, c.pushX(i), 2e-3, "push x");
                Check.near(wantZ[i] * k, c.pushZ(i), 2e-3, "push z");
            }
        }
    }

    static void columns() {
        for (int seed = 0; seed < 3000; seed++) {
            Random r = new Random(seed);
            Waking.Wave w = Waking.wave(r.nextDouble(), 90 + r.nextInt(300), seed);
            double home = r.nextDouble() * 9 - 4.5;
            List<Columns.Column> cs = Columns.split(w, home, seed);
            Check.equal(cs, Columns.split(w, home, seed), "the same seed, the same columns");
            Check.that(cs.size() == Columns.count(w.size()), "as many as wanted");
            int c = 0, m = 0, l = 0, o = 0, last = -1;
            for (Columns.Column k : cs) {
                c += k.wave().chippers();
                m += k.wave().rams();
                l += k.wave().lobbers();
                o += k.wave().monoliths();
                Check.that(k.arrives() > last && k.arrives() < 20 * 90, "one after the other, within a minute and a half");
                Check.that(k.wave().size() >= w.size() / (3 * cs.size()) && k.wave().grade() == w.grade(), "no column of two");
                Check.that(k.wave().size() <= cs.get(0).wave().size() + 1, "the first is the largest");
                last = k.arrives();
            }
            Check.equal(w, new Waking.Wave(c, m, l, o, w.grade()), "nobody is lost");
            Check.that(Math.cos(cs.get(0).angle() - home) > 0.97, "the first comes straight from the nests");
            for (int i = 0; i < cs.size(); i++) for (int j = 0; j < i; j++) {
                Check.that(Math.cos(cs.get(i).angle() - cs.get(j).angle()) < Math.cos(Math.toRadians(35)), "each from a side of its own");
            }
        }
        for (int seed = 0; seed < 3000; seed++) {
            Random r = new Random(seed);
            int n = 1 + r.nextInt(7), all = 0;
            double[] fx = new double[n], fz = new double[n];
            int[] free = new int[n];
            for (int i = 0; i < n; i++) {
                double a = r.nextDouble() * 7, d = 60 + r.nextInt(250);
                fx[i] = 500 + Math.cos(a) * d;
                fz[i] = -80 + Math.sin(a) * d;
                all += free[i] = r.nextInt(5) == 0 ? 0 : r.nextInt(120);
            }
            Waking.Wave w = Waking.wave(r.nextDouble(), 200, seed);
            List<Columns.Start> plan = Columns.plan(500, -80, fx, fz, free, w, 0.2, seed);
            Check.equal(plan, Columns.plan(500, -80, fx, fz, free, w, 0.2, seed), "the same plan");
            int sent = 0, soonest = Integer.MAX_VALUE;
            for (Columns.Start s : plan) {
                sent += s.wave().size();
                soonest = Math.min(soonest, s.delay());
                double d = Math.hypot(s.x() - 500, s.z() + 80);
                Check.that(free[s.field()] > 0 && d >= 40 && d <= 310 && s.delay() < 20 * 180, "a sound start: " + s);
            }
            Check.equal(Math.min(all, w.size()), sent, "all that can be spared and no more");
            Check.that(plan.isEmpty() || soonest == 0, "someone goes at once");
            if (sent > 60) {
                double widest = 1;
                for (Columns.Start s : plan) for (Columns.Start o : plan) {
                    widest = Math.min(widest, Math.cos(Math.atan2(s.z() + 80, s.x() - 500) - Math.atan2(o.z() + 80, o.x() - 500)));
                }
                Check.that(widest < 0.3, "large attacks come from several sides: " + widest);
            }
        }
        Columns.Column k = new Columns.Column(new Waking.Wave(1, 0, 0, 0, 0), Math.PI / 2, 100);
        Check.near(210, k.z(10, 200), 1e-9, "where it starts");
        Check.equal(100 + 500, k.departs(100, 200, 0.2), "a shorter way leaves later");
        Check.equal(1, Columns.split(new Waking.Wave(1, 0, 0, 0, 0), 0, 6, 1).size(), "one alone is one column");
        Check.equal(0, Columns.split(new Waking.Wave(0, 0, 0, 0, 0), 0, 1).size(), "nobody, no column");
    }

    /** Marches a column of n on (100, 100) from the south, to a wall at z = 112 or as far as {@code ticks} go. Returns where they ended. */
    private static double[][] march(Land l, int n, int ticks, boolean broad, long seed) {
        FlowField f = field(l, 2, FlowField.Rules.WALKER);
        f.target(100, 100, 0);
        finish(f);
        Random r = new Random(seed);
        double[] x = new double[n], z = new double[n];
        float[] rad = new float[n];
        float[][] want = new float[n][2];
        for (int i = 0; i < n; i++) {
            double a = r.nextDouble() * 7, d = Math.sqrt(r.nextDouble()) * (3 + 0.9 * Math.sqrt(n));
            x[i] = 100 + Math.cos(a) * d;
            z[i] = 175 + Math.sin(a) * d;
            rad[i] = i % 8 == 7 ? 0.69f : 0.37f;
        }
        Crowd c = new Crowd(n);
        for (int t = 0; t < ticks; t++) {
            c.solve(x, z, rad, n);
            for (int i = 0; i < n; i++) {
                float[] w = want[i];
                if ((t + i) % 5 == 0) {
                    if (!f.way(x[i], z[i], w)) {
                        if (Math.hypot(x[i] - 100, z[i] - 100) > 4) throw new AssertionError("lost at " + x[i] + ", " + z[i]);
                        w[0] = w[1] = 0;
                        continue;
                    }
                    if (broad) {
                        Front.abreast(w, x[i] - 100, z[i] - 100, 0, 1, Front.place(i) * Front.half(n));
                        Front.spill(w, c.crush(i), c.pushX(i), c.pushZ(i), (i & 1) == 0);
                    }
                    Check.near(1, Math.hypot(w[0], w[1]), 1e-3, "a unit vector");
                }
                double speed = 0.235 / (1 + 0.6 * Math.min(2, c.crush(i))), dx = w[0] * speed + c.pushX(i), dz = w[1] * speed + c.pushZ(i);
                if (l.cost((int) (x[i] + dx), (int) z[i]) < 300) x[i] += dx;
                if (l.cost((int) x[i], (int) (z[i] + dz)) < 300) z[i] += dz;
            }
        }
        return new double[][] {x, z};
    }

    /** The width that holds the middle eight of ten. */
    private static double width(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        return s[s.length * 9 / 10] - s[s.length / 10];
    }

    static void front() {
        for (int n : new int[] {10, 35, 100, 120}) {
            double least = 1;
            double[] p = new double[n];
            for (int i = 0; i < n; i++) p[i] = Front.place(1000 + i);
            Arrays.sort(p);
            for (int i = 1; i < n; i++) least = Math.min(least, p[i] - p[i - 1]);
            Check.that(p[0] >= -1 && p[n - 1] <= 1 && least > 0.5 / n, "places abreast are spread evenly: " + least);
            Check.that(Front.half(n) > Front.half(n - 1) && Front.half(100000) <= 32, "more are broader, within reason");
        }
        StringBuilder out = new StringBuilder("      fronts at a wall:");
        for (int n : new int[] {30, 100}) {
            Land l = new Land(200);
            l.wall(0, 110, 199, 112, 400);
            double file = width(march(l, n, 900, false, n)[0]), broad = width(march(l, n, 900, true, n)[0]);
            out.append(String.format(" [%d Skarn: %.0f blocks wide, %.0f without places]", n, broad, file));
            Check.that(broad > 1.2 * Front.half(n) && broad > file * (n < 50 ? 1.1 : 1.25), "a broad front of " + n + ": " + broad + ", not " + file);
        }
        // Something big in the way: round it on both sides, and nobody stays behind
        Land l = new Land(200);
        l.wall(85, 130, 115, 140, 400);
        double[][] at = march(l, 120, 900, true, 3);
        int there = 0;
        for (int i = 0; i < 120; i++) if (Math.hypot(at[0][i] - 100, at[1][i] - 100) < 24) there++;
        Check.that(there == 120, "all of them get round a house: " + there);
        // One gap in a long wall: all through it
        l = new Land(200);
        l.wall(0, 130, 199, 132, 400);
        l.wall(96, 130, 103, 132, 1);
        at = march(l, 120, 1400, true, 4);
        there = 0;
        for (int i = 0; i < 120; i++) if (at[1][i] < 130) there++;
        Check.that(there >= 115, "through a gap: " + there);
        System.out.println(out);
    }

    /** Times a 400 x 400 field and crowds. Only printed. */
    static void benchmark() {
        Random r = new Random(1);
        Land l = new Land(400);
        for (int z = 0; z < 400; z++) for (int x = 0; x < 400; x++) {
            l.y[z * 400 + x] = (int) (8 * Math.sin(x * 0.05) * Math.cos(z * 0.043));
            if (r.nextInt(12) == 0) l.c[z * 400 + x] = 1 + r.nextInt(30);
        }
        for (int cell = 1; cell <= 2; cell++) {
            FlowField f = field(l, cell, FlowField.Rules.WALKER);
            long best = Long.MAX_VALUE, worst = 0, whole = 0;
            int ticks = 0;
            for (int round = 0; round < 12; round++) {
                f.center(200, 200);
                f.target(200, 200, 0);
                f.target(230, 190, 0);
                long slowest = 0, sum = 0;
                ticks = 0;
                for (boolean done = false; !done; ticks++) {
                    long a = System.nanoTime();
                    done = f.work(4000);
                    long t = System.nanoTime() - a;
                    slowest = Math.max(slowest, t);
                    sum += t;
                }
                if (sum < best) {
                    best = sum;
                    worst = slowest;
                }
                whole = sum;
            }
            long a = System.nanoTime();
            for (int i = 0; i < 2000; i++) {
                int x = 190 + r.nextInt(20), z = 150 + r.nextInt(20);
                l.c[z * 400 + x] = l.c[z * 400 + x] > 1 ? 1 : 25;
                f.changed(x, z);
                f.work(1_000_000);
            }
            long change = System.nanoTime() - a;
            float[] way = new float[2];
            float sink = 0;
            a = System.nanoTime();
            for (int i = 0; i < 1_000_000; i++) {
                f.way(r.nextDouble() * 400, r.nextDouble() * 400, way);
                sink += way[0];
            }
            long ask = System.nanoTime() - a;
            System.out.printf("  flow field 400x400, cells of %d: whole field %.1f ms over %d ticks (slowest slice %.2f ms), one wall block near the works %.3f ms, one question %.0f ns%s%n",
                    cell, best / 1e6, ticks, worst / 1e6, change / 2000e6, ask / 1e6, sink == 42 ? "!" : "");
        }
        for (int n : new int[] {100, 500, 800, 2000}) {
            Crowd c = new Crowd(n);
            double[] x = new double[n], z = new double[n];
            double side = Math.sqrt(n) * 1.1;
            for (int i = 0; i < n; i++) {
                x[i] = r.nextDouble() * side;
                z[i] = r.nextDouble() * side;
            }
            int ticks = 3000;
            long a = 0;
            for (int t = 0; t < ticks; t++) {
                if (t == ticks / 2) a = System.nanoTime();
                c.clear();
                for (int i = 0; i < n; i++) c.add(x[i], 0, z[i], i % 100 == 0 ? 2 : i % 10 == 0 ? 0.9f : 0.45f, 1);
                c.solve();
                for (int i = 0; i < n; i++) {
                    // Pressed towards the middle, as they are at a wall.
                    x[i] += c.pushX(i) + (side / 2 - x[i]) * 0.01;
                    z[i] += c.pushZ(i) + (side / 2 - z[i]) * 0.01;
                }
            }
            double each = (System.nanoTime() - a) / (ticks / 2.0);
            System.out.printf("  crowd of %d, packed: %.3f ms a tick, %.2f us each%n", n, each / 1e6, each / n / 1e3);
        }
    }

    private SwarmChecks() {}
}
