package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Power, fluids, Din and the waking of the Skarn. */
final class NetChecks {
    static void power() {
        PowerNet.Result r = PowerNet.solve(100, 60, 0, 0);
        Check.near(0.6, r.satisfaction(), 1e-9, "short of power");
        Check.near(1, r.used(), 1e-9, "all of it is used");
        r = PowerNet.solve(30, 60, 0, 0);
        Check.near(1, r.satisfaction(), 1e-9, "plenty");
        Check.near(0.5, r.used(), 1e-9, "only half is drawn");
        r = PowerNet.solve(30, 60, 1990, 2000);
        Check.near(10, r.storedDelta(), 1e-9, "the rest is stored, as far as it fits");
        r = PowerNet.solve(100, 60, 25, 2000);
        Check.near(0.85, r.satisfaction(), 1e-9, "storage helps out");
        Check.near(-25, r.storedDelta(), 1e-9, "until it is empty");
        r = PowerNet.solve(0, 0, 0, 0);
        Check.near(1, r.satisfaction(), 1e-9, "nothing wanted, nothing missing");
        Random rnd = new Random(5);
        for (int i = 0; i < 100_000; i++) {
            double d = rnd.nextInt(4) == 0 ? 0 : rnd.nextDouble() * 500, s = rnd.nextInt(4) == 0 ? 0 : rnd.nextDouble() * 500;
            double c = rnd.nextInt(3) == 0 ? 0 : rnd.nextDouble() * 900, h = rnd.nextDouble() * c;
            r = PowerNet.solve(d, s, h, c);
            Check.near(r.used() * s, r.satisfaction() * d + r.storedDelta(), 1e-6, "what is made is used or stored");
            Check.that(r.satisfaction() >= 0 && r.satisfaction() <= 1 && r.used() >= 0 && r.used() <= 1, "fractions");
            Check.that(h + r.storedDelta() >= -1e-9 && h + r.storedDelta() <= c + 1e-9, "storage stays in bounds");
            Check.that(r.satisfaction() > 1 - 1e-9 || h + r.storedDelta() < 1e-9, "no shortage while there is a store");
        }
    }

    static void fluids() {
        FluidNet n = new FluidNet(3 * FluidNet.PIPE);
        Check.equal(300, n.push(Fluid.WATER, 1000), "full");
        Check.equal(0, n.push(Fluid.STEAM, 10), "one fluid only");
        Check.equal(0, n.pull(Fluid.STEAM, 10), "no steam in there");
        Check.equal(300, n.pull(null, 999), "all out");
        Check.that(n.fluid() == null && n.push(Fluid.ACID, 7) == 7, "empty pipes take anything");
        Random r = new Random(9);
        for (int round = 0; round < 3000; round++) {
            List<FluidNet> nets = new ArrayList<>();
            long total = 0;
            for (int i = 0; i < 1 + r.nextInt(6); i++) {
                FluidNet f = new FluidNet(r.nextInt(20) * FluidNet.PIPE + r.nextInt(3) * FluidNet.TANK);
                total += f.push(Fluid.CRUDE, r.nextInt(6000));
                nets.add(f);
            }
            FluidNet all = FluidNet.join(nets);
            Check.equal(total, (long) all.amount(), "joining keeps it all");
            int[] parts = new int[nets.size()];
            for (int i = 0; i < parts.length; i++) parts[i] = nets.get(i).capacity();
            long after = 0;
            for (FluidNet f : all.split(parts)) {
                after += f.amount();
                Check.that(f.amount() <= f.capacity() && (f.amount() == 0) == (f.fluid() == null), "a sound piece");
                if (f.capacity() > 0) Check.near(all.level(), f.level(), 0.011, "the same level everywhere");
            }
            Check.equal(total, after, "splitting keeps it all");
            // One pipe is broken: only what no longer fits is lost.
            int cut = all.capacity() - FluidNet.PIPE, had = all.amount();
            if (cut > 0) Check.equal(had, all.resize(cut) + all.amount(), "what does not fit is spilled, and counted");
        }
        FluidNet w = new FluidNet(100), c = new FluidNet(100);
        w.push(Fluid.WATER, 60);
        c.push(Fluid.CRUDE, 20);
        Check.that(!FluidNet.canJoin(w, c) && FluidNet.canJoin(w, new FluidNet(5)), "different fluids stay apart");
    }

    static void din() {
        // One drill, a middling works and a monster, each left running for hours.
        StringBuilder out = new StringBuilder("      Din a second -> at the works, 4 and 12 chunks off, chunks reached:");
        for (double perStep : new double[] {10, 120, 1500, 20_000}) {
            DinField f = new DinField();
            double last = 0;
            for (int i = 0; i < 8000; i++) {
                f.add(0, 0, perStep);
                double before = f.total();
                f.step();
                Check.that(f.total() < before, "every step loses some");
                if (i == 7000) last = f.total();
            }
            Check.near(last, f.total(), 0.03 * last, "it settles");
            Check.that(f.size() < 3000, "the loud area is bounded: " + f.size());
            Check.near(f.at(5, 2), f.at(-2, 5), 1e-9 * (1 + f.at(5, 2)), "the same in every direction");
            Check.that(f.at(0, 0) > f.at(1, 0) && f.at(1, 0) >= f.at(2, 0), "loudest in the middle");
            out.append(String.format(" [%.0f -> %.0f, %.1f, %.2f, %d]", perStep, f.at(0, 0), f.at(4, 0), f.at(12, 0), f.size()));

            // Felt between here and there helps, and so does felt at the source.
            DinField quiet = new DinField();
            for (int z = -40; z <= 40; z++) quiet.soak(2, z, 30);
            for (int i = 0; i < 2000; i++) {
                quiet.add(0, 0, perStep);
                quiet.step();
            }
            Check.that(quiet.at(4, 0) < f.at(4, 0) || f.at(4, 0) == 0, "a felt wall keeps Din out");

            int steps = 0;
            while (f.size() > 0) {
                f.step();
                Check.that(++steps < 1000, "silence falls in the end");
            }
        }
        System.out.println(out);
        DinField f = new DinField();
        f.add(3, -4, 50);
        Check.near(20, f.absorb(3, -4, 20), 1e-9, "a geode takes its sip");
        Check.near(30, f.absorb(3, -4, 99), 1e-9, "and no more than there is");
        Check.equal(0, f.size(), "empty");
        f.add(Integer.MIN_VALUE, Integer.MAX_VALUE, Double.POSITIVE_INFINITY);
        f.add(0, 0, Double.NaN);
        f.add(0, 0, -5);
        Check.equal(0.0, f.total(), "nonsense is ignored");
        // Through the ground: far works are heard where no noise arrives, less so the farther off they are and the more wool is round them.
        DinField far = new DinField(), padded = new DinField();
        Check.equal(0.0, far.rumble(3, 3), "silence");
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) padded.soak(x, z, 25);
        for (int i = 0; i < 600; i++) {
            far.add(0, 0, 600);
            padded.add(0, 0, 600);
            far.step();
            padded.step();
        }
        Check.that(far.at(18, 0) == 0 && far.rumble(18, 0) > 5, "heard where nothing arrives: " + far.rumble(18, 0));
        for (int d = 0; d < 40; d++) Check.that(far.rumble(d + 1, 0) < far.rumble(d, 0), "softer with distance");
        Check.that(padded.rumble(18, 0) < 0.7 * far.rumble(18, 0), "wool helps: " + padded.rumble(18, 0) + " to " + far.rumble(18, 0));
        // Save and load.
        Random r = new Random(3);
        for (int i = 0; i < 500; i++) f.add(r.nextInt(60) - 30, r.nextInt(60) - 30, r.nextDouble() * 90);
        DinField g = new DinField();
        f.forEach(g::set);
        for (int i = 0; i < 5; i++) {
            f.step();
            g.step();
        }
        Check.near(f.total(), g.total(), 1e-6, "a copy behaves the same");
        // Many works over a wide land: still cheap and still capped.
        DinField wide = new DinField();
        long start = 0;
        for (int i = 0; i < 400; i++) {
            if (i == 200) start = System.nanoTime();
            for (int k = 0; k < 100; k++) wide.add((k % 10) * 40, k / 10 * 40, 5000);
            wide.step();
        }
        System.out.printf("      Din over %,d chunks: %.2f ms a step%n", wide.size(), (System.nanoTime() - start) / 200e6);
        Check.that(wide.size() <= DinField.MAX_CHUNKS * 1.05, "a hard limit: " + wide.size());
    }

    static void waking() {
        Waking w = new Waking();
        Check.that(w.grade() == 0 && w.wave(20, 1).size() == 0 && w.wave(60, 1).size() > 0, "a quiet start");
        double last = 0, gain = 1;
        for (int i = 0; i < 2000; i++) {
            w.heard(2000);
            Check.that(w.level > last && w.level < 1, "grows and never gets there");
            Check.that(w.level - last <= gain, "each bit counts for less");
            gain = w.level - last;
            last = w.level;
        }
        Check.equal(3, w.grade(), "wide awake");
        Waking a = new Waking(0.3), b = new Waking(0.3);
        a.heard(5000);
        for (int i = 0; i < 1000; i++) b.heard(5);
        Check.near(a.level, b.level, 1e-9, "small sips or one gulp");
        a.timePassed(100);
        b.geodeBroken();
        Check.that(a.level > 0.3 && b.level > a.level, "time and broken geodes wake them too");
        a.heard(Double.NaN);
        a.heard(-5);
        Check.that(a.level > 0.3 && a.level < 1, "nonsense is ignored");

        for (int seed = 0; seed < 400; seed++) {
            for (double din : new double[] {40, 90, 180, 250, 1000, 6000}) {
                Waking.Wave before = null, guard = null;
                for (double level = 0; level <= 1.0001; level += 0.01) {
                    Waking.Wave v = Waking.wave(level, din, seed);
                    Check.equal(v, Waking.wave(level, din, seed), "the same seed, the same wave");
                    Check.that(v.size() >= 12 && v.size() <= 600, "a fair size: " + v);
                    if (before != null) Check.that(noLess(v, before) && v.might() >= before.might(), "more awake, never fewer: " + before + " then " + v);
                    before = v;
                    Waking.Wave g = Waking.guard(level, 6 + seed % 15, seed);
                    Check.that(g.size() >= 50 && g.size() <= 120, "guards of a field: " + g);
                    if (guard != null) Check.that(noLess(g, guard), "guards, never fewer: " + guard + " then " + g);
                    guard = g;
                }
            }
            Waking.Wave before = Waking.wave(0.6, 40, seed);
            for (double din = 50; din < 4000; din *= 1.1) {
                Waking.Wave v = Waking.wave(0.6, din, seed);
                Check.that(noLess(v, before), "more Din, never fewer");
                before = v;
            }
            // The sizes of the three ages, for nests that send as soon as they are full.
            size(0.02, 15, 35, seed);
            size(0.2, 15, 35, seed);
            size(0.45, 90, 220, seed);
            size(0.62, 90, 220, seed);
            size(0.82, 300, 600, seed);
            size(1, 300, 600, seed);
            Waking.Wave horde = Waking.wave(1, 225, seed);
            Check.that(horde.chippers() < 0.74 * horde.size() && horde.monoliths() >= 10, "a horde is not only chippers: " + horde);
            double longer = Double.MAX_VALUE;
            for (double level = 0; level <= 1.0001; level += 0.05) {
                int p = Waking.pause(level, seed);
                Check.that(p < longer && p > 2 * 1200 && p < 18 * 1200, "attacks come oftener as it goes on: " + p);
                Check.that(Waking.fill(level) >= Waking.WAVE_MIN, "full nests send someone");
                longer = p;
            }
            int spires = 0;
            for (double level = 0; level <= 1.0001; level += 0.1) {
                int n = Waking.spires(level, 12, level * 20, seed);
                Check.that(n >= spires && n <= Waking.SPIRES && n <= Waking.spires(level, 20, level * 20, seed) && n <= Waking.spires(level, 12, level * 20 + 9, seed), "older nests, never fewer spires: " + n);
                spires = n;
            }
            Check.that(Waking.spires(0, 6, 0, seed) <= 1 && Waking.spires(1, 20, 30, seed) >= 6 && Waking.spires(1, 0, 30, seed) == 0, "few at first, many at the end");
            Waking.Wave late = Waking.wave(0.9, 200, seed);
            Check.that(late.capped(100).size() == 100 && late.capped(100).monoliths() == late.monoliths() && late.capped(9999).equals(late) && late.capped(0).size() == 0, "capped");
            Check.that(late.times(1).equals(late) && late.times(0).size() == 0 && Math.abs(late.times(0.5).size() * 2 - late.size()) < 8, "times");
        }
        long kinds = java.util.stream.LongStream.range(0, 50).mapToObj(s -> Waking.wave(0.5, 300, s)).distinct().count();
        Check.that(kinds > 1, "seeds differ");
        StringBuilder out = new StringBuilder("      waves:");
        for (double l : new double[] {0.02, 0.2, 0.35, 0.5, 0.65, 0.8, 0.97}) {
            Waking.Wave v = Waking.wave(l, Waking.fill(l), 77);
            out.append(String.format(" [%.2f: %dc %dr %dl %dm g%d, every %.1f min]", l, v.chippers(), v.rams(), v.lobbers(), v.monoliths(), v.grade(), Waking.pause(l, 77) / 1200.0));
        }
        System.out.println(out);
    }

    private static void size(double level, int from, int to, long seed) {
        int n = Waking.wave(level, Waking.fill(level), seed).size();
        Check.that(n >= from && n <= to, "at level " + level + ": " + n);
    }

    private static boolean noLess(Waking.Wave a, Waking.Wave b) {
        return a.chippers() >= b.chippers() && a.rams() >= b.rams() && a.lobbers() >= b.lobbers() && a.monoliths() >= b.monoliths() && a.grade() >= b.grade();
    }

    private NetChecks() {}
}
