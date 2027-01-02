package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.heat.Exchange;
import io.github.pirut.clamorworks.core.heat.HeatNet;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.In;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.core.plate.Tuning;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** Tuning plates, the heat network, the ember reactor, how pipes share out what they hold, and endless research. */
final class HeatChecks {
    // ------------------------------------------------------------------ plates

    static void plates() {
        Check.equal(12, Plate.values().length, "four kinds in three tiers");
        for (Plate p : Plate.values()) {
            Check.that(Plate.byId(p.id()) == p, "byId " + p.id());
            Check.equal(Plate.TIERS.get(p.tier) + "_" + p.mark.name().toLowerCase() + "_plate", p.id(), "its name");
            boolean good = p.speed > 0 || p.power < 0 || p.extra > 0 || p.noise < 0, bad = p.speed < 0 || p.power > 0 || p.noise > 0;
            Check.that(good && bad, p.id() + " gives something and takes something");
            if (p.tier == 0) continue;
            Plate less = Plate.values()[p.ordinal() - 4];
            Check.that(less.mark == p.mark && less.tier == p.tier - 1, "tiers in order");
            double now = gift(p), then = gift(less);
            Check.that(now > then * 1.4 && now < then * 3, p.id() + " is worth the step up: " + then + " to " + now);
            // Three of the lower make one of the higher: a slot is what one pays for
            Check.that(now < then * 3, p.id() + " is less than the three it was made of");
        }
        for (Plate p : Plate.values()) {
            // What one thing made costs, beside a machine without plates: every gift has a price that can be felt, at every tier
            Tuning t = Tuning.of(List.of(p), List.of(), 0);
            double made = t.speed() * (1 + t.extra()), power = t.power() / made, noise = t.noise() / made;
            switch (p.mark) {
                case SWIFT -> Check.that(made > 1.1 && power > 1.05 && noise > 1.03, p.id() + ": more, but each costs more power and noise: " + power + " " + noise);
                case THRIFTY -> Check.that(made < 0.98 && power < 0.9 && noise > 1.02, p.id() + ": less power for each, but less of them");
                case PLENTY -> Check.that(made < 0.97 && power > 1.2 && noise > 1.05, p.id() + ": less ore for each, for time, power and noise");
                case QUIET -> Check.that(made < 0.99 && power > 1.05 && noise < 0.9, p.id() + ": quieter, for a little of both");
            }
        }
        Check.equal(Tuning.NONE, Tuning.of(List.of(), List.of(), 0.5), "no plates, no change");
        Tuning fast = Tuning.of(List.of(Plate.IRON_SWIFT, Plate.IRON_SWIFT), List.of(), 0);
        Check.near(1.70, fast.speed(), 1e-9, "speed adds up");
        Check.near(2.10, fast.power(), 1e-9, "and so does its price");
        Check.that(fast.power() > fast.speed(), "speed costs more power for each thing made");
        Tuning rich = Tuning.of(List.of(Plate.DIAMOND_PLENTY, Plate.DIAMOND_PLENTY, Plate.DIAMOND_PLENTY, Plate.DIAMOND_PLENTY), List.of(), 0);
        Check.near(0.48, rich.extra(), 1e-9, "nearly half on top");
        Check.that(rich.speed() == Tuning.LEAST_SPEED && rich.power() > 4, "at a crawl, and hungry");

        // Masts: the best counts in full, more of them less and less, in any order
        List<Plate> strong = List.of(Plate.DIAMOND_SWIFT, Plate.DIAMOND_SWIFT, Plate.DIAMOND_SWIFT), weak = List.of(Plate.STONE_SWIFT);
        Tuning one = Tuning.of(List.of(), List.of(strong), 0);
        Check.near(1 + 2.1 * Tuning.SHARE, one.speed(), 1e-9, "a mast shares part of its plates");
        Check.equal(Tuning.of(List.of(), List.of(strong, weak), 0), Tuning.of(List.of(), List.of(weak, strong), 0), "whichever came first");
        double before = 1;
        List<List<Plate>> many = new ArrayList<>();
        double step = 9;
        for (int i = 0; i < 12; i++) {
            many.add(strong);
            double now = Tuning.of(List.of(), many, 0).speed();
            Check.that(now > before && now - before < step, "each mast helps, and less than the last");
            step = now - before;
            before = now;
        }
        Check.that(before < 1 + 2 * 2.1 * Tuning.SHARE, "a forest of masts is worth two at most: " + before);

        // Research makes plates better at what they are for, never at what they cost
        Tuning fine = Tuning.of(List.of(Plate.IRON_SWIFT, Plate.IRON_SWIFT), List.of(), 0.5);
        Check.near(2.05, fine.speed(), 1e-9, "better");
        Check.near(fast.power(), fine.power(), 1e-9, "for the same price");
        Random r = new Random(4);
        for (int i = 0; i < 20_000; i++) {
            List<Plate> own = some(r, 4);
            many.clear();
            for (int k = r.nextInt(4); k > 0; k--) many.add(some(r, 3));
            Tuning t = Tuning.of(own, many, r.nextDouble() * 3);
            Check.that(t.speed() >= Tuning.LEAST_SPEED && t.power() >= Tuning.LEAST_POWER && t.noise() >= Tuning.LEAST_NOISE && t.extra() >= 0
                    && t.extra() <= Tuning.MOST_EXTRA, "within bounds: " + t);
        }
        int slots = 0;
        for (MachineSpec m : MachineSpec.values()) slots = Math.max(slots, m.plates());
        Check.equal(4, slots, "most plates in a machine");
        Check.that(MachineSpec.STONE_FABRICATOR.plates() < MachineSpec.IRON_FABRICATOR.plates()
                && MachineSpec.IRON_FABRICATOR.plates() < MachineSpec.DIAMOND_FABRICATOR.plates(), "more by tier");
    }

    private static double gift(Plate p) {
        return switch (p.mark) {
            case SWIFT -> p.speed;
            case THRIFTY -> -p.power;
            case PLENTY -> p.extra;
            case QUIET -> -p.noise;
        };
    }

    private static List<Plate> some(Random r, int most) {
        List<Plate> out = new ArrayList<>();
        for (int i = r.nextInt(most + 1); i > 0; i--) out.add(Plate.values()[r.nextInt(Plate.values().length)]);
        return out;
    }

    // ------------------------------------------------------------------ the network

    /** A row of pipes. */
    private static List<HeatNet.Node<String>> row(HeatNet<String> net, int n) {
        List<HeatNet.Node<String>> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(net.add("pipe " + i, Exchange.PIPE_MASS, HeatNet.AIR));
            if (i > 0) net.link(out.get(i - 1), out.get(i));
        }
        return out;
    }

    static void network() {
        HeatNet<String> net = new HeatNet<>();
        List<HeatNet.Node<String>> row = row(net, 30);
        net.heat(row.get(0), 30 * Exchange.PIPE_MASS * 100);
        double all = net.total();
        for (int i = 0; i < 4000; i++) net.tick();
        Check.near(all, net.total(), 1e-6 * all, "heat is neither made nor lost");
        for (HeatNet.Node<String> n : row) Check.near(120, n.temp(), 1, "the same warmth everywhere in the end");
        for (int i = 0; i < 2000; i++) net.tick();
        Check.equal(0, net.awake(), "and then it sleeps");
        net.heat(row.get(15), 5000);
        net.tick();
        Check.equal(1, net.awake(), "until something warms it");

        // Cut in two: each half keeps its heat
        net.unlink(row.get(14), row.get(15));
        double had = net.total();
        net.heat(row.get(29), 60_000);
        for (int i = 0; i < 3000; i++) net.tick();
        Check.near(had + 60_000, net.total(), 1e-3, "nothing is lost by a cut");
        Check.that(row.get(29).temp() > row.get(0).temp() + 20, "no heat over a gap");
        double gone = row.get(20).temp() * row.get(20).mass;
        had = net.total();
        net.remove(row.get(20));
        Check.near(had - gone, net.total(), 1e-3, "a broken pipe takes its heat along");
        net.link(row.get(20), row.get(21));
        net.heat(row.get(20), 1e9);
        for (int i = 0; i < 50; i++) net.tick();
        Check.equal(29, net.size(), "what is gone stays gone");

        // Carrying heat: the same either way round, a drop by distance, and two rows carry more than one
        double there = carry(20, 1, false), back = carry(20, 1, true);
        Check.near(there, back, 0.02 * there, "no better one way than the other");
        double far = carry(40, 1, false), two = carry(20, 2, false);
        Check.that(far > 1.6 * there && far < 2.4 * there, "twice as far, twice the drop");
        Check.that(two < 0.7 * there, "two rows carry more");
        System.out.printf("      400 heat a tick along 20 pipes drops %.0f degrees, along 40 %.0f, along 2 rows of 20 %.0f%n", there, far, two);

        // Anything linked to anything, pulled about: always sound
        Random r = new Random(11);
        net = new HeatNet<>();
        List<HeatNet.Node<String>> nodes = new ArrayList<>();
        double total = 0;
        for (int i = 0; i < 20_000; i++) {
            int what = r.nextInt(10);
            if (nodes.size() < 4 || what < 3) {
                double mass = 50 + r.nextInt(900), t = 20 + r.nextInt(600);
                nodes.add(net.add("n", mass, t));
                total += mass * t;
            } else if (what < 7) {
                HeatNet.Node<String> a = nodes.get(r.nextInt(nodes.size())), b = nodes.get(r.nextInt(nodes.size()));
                if (r.nextInt(3) > 0) net.link(a, b);
                else net.unlink(a, b);
            } else if (what == 7) {
                HeatNet.Node<String> n = nodes.remove(r.nextInt(nodes.size()));
                total -= n.temp() * n.mass;
                net.remove(n);
            } else if (what == 8) {
                double q = r.nextInt(20_000);
                net.heat(nodes.get(r.nextInt(nodes.size())), q);
                total += q;
            }
            net.tick();
            if (i % 50 != 0) continue;
            Check.near(total, net.total(), 1e-6 * Math.abs(total) + 1e-3, "all heat is accounted for");
            for (HeatNet.Node<String> n : nodes) Check.that(n.temp() > 19 && n.temp() < 5000, "a sane temperature: " + n.temp());
        }
    }

    /** How many degrees lie between the ends of {@code rows} rows of pipes that carry 400 heat a tick. */
    private static double carry(int length, int rows, boolean turned) {
        HeatNet<String> net = new HeatNet<>();
        HeatNet.Node<String> hot, cold;
        if (turned) {
            cold = net.add("cold", 400, 20);
            hot = net.add("hot", 900, 20);
        } else {
            hot = net.add("hot", 900, 20);
            cold = net.add("cold", 400, 20);
        }
        for (int i = 0; i < rows; i++) {
            List<HeatNet.Node<String>> row = row(net, length);
            net.link(turned ? cold : hot, row.get(0));
            net.link(turned ? hot : cold, row.get(length - 1));
        }
        for (int i = 0; i < 60_000; i++) {
            net.heat(hot, 400);
            net.heat(cold, -400);
            net.tick();
        }
        return hot.temp() - cold.temp();
    }

    // ------------------------------------------------------------------ the reactor

    static void reactor() {
        for (int d = 1; d <= Reactor.DRIVES; d++) {
            if (d == 1) continue;
            Check.that(Reactor.heatAt(d) - Reactor.heatAt(d - 1) > (d == 2 ? 0 : Reactor.heatAt(d - 1) - Reactor.heatAt(d - 2)), "each drive adds more heat");
            Check.that(Reactor.cellAt(d) < Reactor.cellAt(d - 1), "and gets less out of a cell");
        }
        // Nobody cools it: it cries out, and there is time to cut it, even at full drive
        for (int d = 1; d <= Reactor.DRIVES; d++) {
            Reactor r = new Reactor();
            r.drive(d);
            double temp = HeatNet.AIR;
            int alarm = -1, crack = -1;
            for (int t = 0; t < 400_000 && crack < 0; t++) {
                if (d <= Reactor.GENTLE && alarm >= 0) break;
                if (r.empty()) r.load(false);
                Reactor.Event e = r.tick(temp, false);
                temp += r.made() / Reactor.MASS;
                if (alarm < 0 && temp > Reactor.ALARM) alarm = t;
                if (e == Reactor.Event.CRACKED) crack = t;
            }
            if (d <= Reactor.GENTLE) {
                Check.that(alarm < 0 && r.held() > 0.5 && temp > Reactor.SONG_HIGH, "drive " + d + " holds itself back: " + temp + " degrees");
                continue;
            }
            Check.that(alarm > 0 && crack - alarm >= 150, "at drive " + d + " there is time to act: " + (crack - alarm) + " ticks");
            Check.that(r.cracked() && !r.empty() && r.level() == 0, "cracked, and no longer hungry");
            r.tick(300, false);
            Check.that(r.made() <= 0, "nor hot by itself");
            Reactor.Event e = Reactor.Event.NONE;
            for (int i = 0; i < Reactor.MEND_TICKS; i++) e = r.mend();
            Check.that(e == Reactor.Event.MENDED && r.empty(), "mended");
        }
        for (int d = 1; d <= Reactor.DRIVES; d++) {
            Reactor r = new Reactor();
            r.drive(d);
            double temp = Reactor.ALARM, most = 0;
            for (int i = 0; i < 400; i++) {
                if (r.empty()) r.load(false);
                r.tick(700, false);
            }
            for (int i = 0; i < 20_000; i++) {
                Reactor.Event e = r.tick(temp, true);
                Check.that(e != Reactor.Event.CRACKED, "cut at the alarm, it holds");
                temp += r.made() / Reactor.MASS;
                most = Math.max(most, temp);
            }
            Check.that(most < Reactor.CRACK - 80 && temp < 300, "drive " + d + ": hottest " + most + ", then cool: " + temp);
        }

        // Steady warmth makes it sing; cells then last longer and come out glowing. Without, they are spent.
        int sung = ticksOfCell(660, 3, true), dull = ticksOfCell(450, 3, false);
        Check.that(sung > 1.2 * dull, "a song saves cells: " + sung + " and " + dull);
        // Nudging the drive up and down costs the song
        Reactor r = new Reactor();
        r.drive(3);
        for (int i = 0; i < 6000; i++) {
            if (r.empty()) r.load(false);
            r.tick(660, false);
        }
        Check.near(1, r.song(), 1e-9, "a full song");
        double noise = r.noise(660);
        r.drive(4);
        Check.that(r.song() < 0.8 && noise < r.noise(950), "a jolt spoils it, and heat is loud");
        double[] saved = r.save();
        Reactor s = new Reactor();
        s.restore(saved);
        for (int i = 0; i < 5000; i++) {
            if (r.empty()) r.load(i % 2 == 0);
            if (s.empty()) s.load(i % 2 == 0);
            Check.equal(r.tick(700 + i % 90, i % 900 > 800), s.tick(700 + i % 90, i % 900 > 800), "saving changes nothing");
        }
        Check.equal(r.left(), s.left(), "to the last crumb");
        s.restore(new double[] {Double.NaN, 1, 1, 1, 1, 1, 1, 1, 1});
        s.restore(new double[3]);
        Check.equal(r.left(), s.left(), "nonsense is ignored");
        // Broken down halfway through a cell: that cell goes on in another reactor, as far gone and as well in tune as it was
        r.drive(2);
        r.load(true);
        for (int i = 0; i < 3000; i++) r.tick(660, false);
        double left = r.left(), sang = r.sung();
        Check.that(left > 0 && left < 1 && sang > 0 && r.bright(), "a bright cell is begun");
        s.restore(new Reactor().save());
        s.load(r.bright(), left, sang);
        Check.that(s.left() == left && s.sung() == sang && s.bright(), "a begun cell moves as it is");
        r.unload();
        Check.that(r.empty() && r.left() == 0, "and is no longer where it was");
        s.load(false, 7, Double.NEGATIVE_INFINITY);
        Check.that(s.left() == 1 && s.sung() == 0 && !s.bright(), "never more than a whole one");
    }

    /** How long the fourth cell lasts in a reactor kept at one temperature, and what becomes of it. */
    private static int ticksOfCell(double temp, int drive, boolean glows) {
        Reactor r = new Reactor();
        r.drive(drive);
        int cells = 0, ticks = 0;
        while (true) {
            if (r.empty()) {
                r.load(false);
                cells++;
                ticks = 0;
            }
            ticks++;
            Reactor.Event e = r.tick(temp, false);
            if (e == Reactor.Event.NONE || cells < 4) continue;
            Check.equal(glows ? Reactor.Event.GLOWING : Reactor.Event.SPENT, e, "what is left of a cell at " + temp);
            return ticks;
        }
    }

    // ------------------------------------------------------------------ reactor, pipes, exchangers and turbines together

    /** A plant run for a while. Returns {temperature of the reactor, its song, power made a tick, cells used, glowing ones}. */
    private static double[] run(int drive, int exchangers, int turbines, int pipes, double load, int ticks) {
        HeatNet<String> net = new HeatNet<>();
        HeatNet.Node<String> core = net.add("reactor", Reactor.MASS, HeatNet.AIR);
        List<HeatNet.Node<String>> ex = new ArrayList<>();
        for (int i = 0; i < exchangers; i++) {
            List<HeatNet.Node<String>> row = row(net, pipes);
            net.link(core, row.get(0));
            HeatNet.Node<String> e = net.add("exchanger", Exchange.MASS, HeatNet.AIR);
            net.link(e, row.get(pipes - 1));
            ex.add(e);
        }
        Reactor r = new Reactor();
        r.drive(drive);
        double steam = 0, hot = 0, room = 600.0 * (exchangers + turbines), power = 0, cells = 0, glowing = 0;
        double full = MachineSpec.HEAT_EXCHANGER.speed(), eats = MachineSpec.TURBINE.speed();
        for (int t = 0; t < ticks; t++) {
            if (r.empty()) {
                r.load(false);
                cells++;
            }
            Reactor.Event e = r.tick(core.temp(), false);
            if (e == Reactor.Event.GLOWING) glowing++;
            if (e == Reactor.Event.CRACKED) return new double[] {core.temp(), 0, 0, cells, glowing};
            net.heat(core, r.made());
            for (HeatNet.Node<String> x : ex) {
                double made = Math.min(full * Exchange.pace(x.temp()), room - steam), warm = Math.min(made, hot);
                hot -= warm;
                steam += made;
                net.heat(x, -(warm * Exchange.FROM_HOT + (made - warm) * Exchange.FROM_COLD));
            }
            double eaten = Math.min(steam, eats * turbines * load);
            steam -= eaten;
            hot = Math.min(room, hot + eaten * Exchange.BACK);
            if (t >= ticks / 2) power += eaten / eats * MachineSpec.TURBINE.powerMake();
            net.tick();
        }
        return new double[] {core.temp(), r.song(), power / (ticks - ticks / 2), cells, glowing};
    }

    static void plant() {
        // The plants of the manual: drive, exchangers, turbines
        int[][] good = {{1, 1, 1}, {2, 1, 2}, {3, 2, 2}, {4, 3, 3}, {5, 4, 4}};
        StringBuilder line = new StringBuilder("      plants in tune (drive, exchangers, turbines -> degrees, power):");
        for (int[] g : good) {
            double[] got = run(g[0], g[1], g[2], 3, 1, 80_000);
            line.append(String.format(" [%d %d %d -> %.0f, %.0f, song %.2f]", g[0], g[1], g[2], got[0], got[2], got[1]));
        }
        System.out.println(line);
        for (int[] g : good) {
            double[] got = run(g[0], g[1], g[2], 3, 1, 80_000);
            if (g[0] == 1) continue;
            Check.that(got[1] > 0.95, "drive " + g[0] + " sings with " + g[1] + " exchangers: " + got[0] + " degrees, " + got[1]);
            Check.that(got[4] > 0.5 * got[3], "and most of its cells glow");
            double most = Reactor.heatAt(g[0]) / Exchange.FROM_HOT * 36;
            Check.that(got[2] > 0.8 * most, "little heat is wasted: " + got[2] + " of " + most);
        }
        // Too little cooling cracks it; too much keeps it from singing; nobody using the power ends the same way as no cooling
        Check.that(run(5, 1, 4, 3, 1, 80_000)[2] == 0, "one exchanger can't hold a reactor at full drive");
        Check.that(run(3, 5, 5, 3, 1, 80_000)[1] < 0.05, "five cool it out of tune");
        Check.that(run(4, 3, 3, 3, 0, 80_000)[2] == 0, "steam nobody takes is no cooling");
    }

    /** Everybody on a pipe gets the same, as far as they want it, and nobody is always last. */
    static void sharing() {
        Check.equal("[10, 10, 10]", Arrays.toString(FluidNet.share(30, new int[] {200, 200, 200}, 0)), "one pipe, three stills");
        Check.equal("[5, 13, 12]", Arrays.toString(FluidNet.share(30, new int[] {5, 200, 200}, 1)), "what one doesn't need goes to the others");
        Check.equal("[5, 0, 7]", Arrays.toString(FluidNet.share(100, new int[] {5, 0, 7}, 0)), "nobody gets more than they want");
        Random r = new Random(4);
        for (int round = 0; round < 20_000; round++) {
            int[] wants = new int[r.nextInt(9)];
            long all = 0;
            for (int i = 0; i < wants.length; i++) all += wants[i] = r.nextInt(4) == 0 ? 0 : r.nextInt(r.nextBoolean() ? 8 : 200);
            int amount = r.nextInt(600), sum = 0, most = 0;
            int[] got = FluidNet.share(amount, wants, r.nextInt());
            for (int i = 0; i < wants.length; i++) {
                Check.that(got[i] >= 0 && got[i] <= wants[i], "no more than it wants");
                sum += got[i];
                most = Math.max(most, got[i]);
            }
            Check.equal(Math.min(all, amount), (long) sum, "all of it goes out, and no more than that");
            for (int i = 0; i < wants.length; i++) Check.that(got[i] == wants[i] || got[i] >= most - 1, "whoever is left wanting got as much as anybody");
        }
        // Too little for one each: over time it still comes out even
        int[] total = new int[7];
        for (int turn = 0; turn < 7000; turn++) {
            int[] got = FluidNet.share(3, new int[] {9, 9, 9, 9, 9, 9, 9}, turn);
            for (int i = 0; i < 7; i++) total[i] += got[i];
        }
        for (int t : total) Check.equal(3000, t, "odd units go round");
    }

    /**
     * The plant of the demo world as its machines run it: steam shared out every 4 ticks, a tank in every machine, two turbines beside some
     * steam engines of 60. Returns {the least part of the demand met once it runs, the most degrees the reactor had, its song at the end}.
     */
    private static double[] beside(double demand, int engines, int ticks) {
        HeatNet<String> net = new HeatNet<>();
        HeatNet.Node<String> core = net.add("reactor", Reactor.MASS, 600);
        List<HeatNet.Node<String>> row = row(net, 3);
        net.link(core, row.get(0));
        HeatNet.Node<String> x = net.add("exchanger", Exchange.MASS, 600);
        net.link(row.get(2), x);
        Reactor r = new Reactor();
        r.restore(new double[] {2, 2, 0.2, 1, 0, 0, 0, 0, 0});
        FluidNet pipe = new FluidNet(5 * FluidNet.PIPE);
        int tank = MachineSpec.TURBINE.tank(), made = 0;
        int[] steam = new int[2];
        double[] offered = new double[2], owed = new double[2];
        double part = 0, hot = 200, least = 1, most = 0, eats = MachineSpec.TURBINE.speed();
        for (int t = 0; t < ticks; t++) {
            if (r.empty()) r.load(false);
            Check.that(r.tick(core.temp(), false) != Reactor.Event.CRACKED, "a gentle reactor never cracks");
            most = Math.max(most, core.temp());
            net.heat(core, r.made());
            part += MachineSpec.HEAT_EXCHANGER.speed() * Exchange.pace(x.temp());
            int n = Math.min((int) part, MachineSpec.HEAT_EXCHANGER.tank() - made);
            part = Math.min(1, part - n);
            made += n;
            double warm = Math.min(n, hot);
            hot -= warm;
            net.heat(x, -(warm * Exchange.FROM_HOT + (n - warm) * Exchange.FROM_COLD));
            net.tick();
            if (t % 4 == 1) made -= pipe.push(Fluid.DRY_STEAM, Math.min(200, made));
            if (t % 4 == 0) {
                int[] got = FluidNet.share(pipe.amount(), new int[] {Math.min(200, tank - steam[0]), Math.min(200, tank - steam[1])}, t / 4);
                for (int i = 0; i < 2; i++) steam[i] += pipe.pull(Fluid.DRY_STEAM, got[i]);
            }
            double[] supply = {0, 0, engines * MachineSpec.STEAM_ENGINE.powerMake()};
            for (int i = 0; i < 2; i++) supply[PowerNet.TURBINES] += MachineSpec.TURBINE.powerMake() * (offered[i] = PowerNet.ease(steam[i], eats));
            double all = supply[0] + supply[2];
            PowerNet.Result power = PowerNet.solve(demand, all, 0, 0);
            double load = PowerNet.shares(power.used() * all, supply)[PowerNet.TURBINES];
            for (int i = 0; i < 2; i++) {
                owed[i] += eats * offered[i] * load;
                int used = Math.min((int) owed[i], steam[i]);
                owed[i] = Math.min(1, owed[i] - used);
                steam[i] -= used;
                hot = Math.min(1200, hot + used * Exchange.BACK);
            }
            if (t > 4000) least = Math.min(least, power.satisfaction());
        }
        return new double[] {least, most, r.song()};
    }

    /** Turbines first, then the sun, then whatever burns fuel. */
    private static void order() {
        Random r = new Random(11);
        for (int i = 0; i < 50_000; i++) {
            double[] supply = new double[PowerNet.TURNS];
            double all = 0, got = 0;
            for (int k = 0; k < supply.length; k++) all += supply[k] = r.nextInt(3) == 0 ? 0 : r.nextDouble() * 400;
            double drawn = r.nextDouble() * all;
            double[] load = PowerNet.shares(drawn, supply);
            for (int k = 0; k < supply.length; k++) {
                got += load[k] * supply[k];
                Check.that(load[k] >= 0 && load[k] <= 1, "fractions");
                for (int before = 0; before < k; before++) Check.that(load[k] < 1e-9 || supply[before] == 0 || load[before] > 1 - 1e-9, "nobody before its turn");
            }
            Check.near(drawn, got, 1e-6, "all that is drawn is made");
        }
    }

    /** The demo world's plant: enough power with everything running, and no hotter for it once the chests are full. */
    static void demo() {
        order();
        StringBuilder line = new StringBuilder("      demo plant (demand -> least of it met, degrees):");
        for (double demand : new double[] {414, 463}) {
            double[] got = beside(demand, 2, 72_000);
            line.append(String.format(Locale.ROOT, " [%.0f -> %.2f, %.0f]", demand, got[0], got[1]));
            Check.that(got[0] > 0.94 && got[2] > 0.95, "the demo's plant has enough at " + demand + ": " + Arrays.toString(got));
        }
        // What a player does: more and more steam engines beside the turbines. They only make what the turbines can't
        for (int engines : new int[] {4, 10, 30}) Check.that(beside(360, engines, 40_000)[2] > 0.95, engines + " steam engines don't take the turbines' work");
        // Hardly anybody wants power: in tune with a fifth less than it is set for, dull but whole with next to nothing
        line.append("; little load, no engines:");
        for (double demand : new double[] {285, 200, 100, 0}) {
            double[] got = beside(demand, 0, 72_000);
            line.append(String.format(Locale.ROOT, " [%.0f -> %.0f, song %.2f]", demand, got[1], got[2]));
            Check.that(got[1] < Reactor.ALARM && (demand < 285 || got[2] > 0.95), "with a load of " + demand + " it looks after itself: " + Arrays.toString(got));
        }
        // Wanting more than there is, it gives what it can, without dropping out between two rounds of steam
        double[] over = beside(530, 0, 20_000);
        line.append(String.format(Locale.ROOT, "; overloaded, no engines: [530 -> %.2f, %.0f]", over[0], over[1]));
        System.out.println(line);
        Check.that(over[0] > 0.6, "an overloaded turbine runs evenly: " + over[0]);
    }

    // ------------------------------------------------------------------ oil

    /** A machine of a refinery: one recipe, tanks of its own, and when it may run. Solid things never run short, and go away, but for a still's tar if nobody takes it. */
    private static final class Vat {
        final Recipe recipe;
        final MachineSpec spec;
        final Condition when;
        final int[] in;
        int out, tar, rounds, since;
        double progress;
        boolean on = true, tarTaken = true;

        Vat(String recipe, String when) {
            this.recipe = Recipes.byId(recipe);
            this.when = when == null ? null : Condition.parse(when);
            Check.that(this.recipe != null && (when == null) == (this.when == null), "a recipe and a condition: " + recipe + " " + when);
            spec = this.recipe.category() == Category.REFINE ? MachineSpec.STILL : MachineSpec.MIXER;
            in = new int[this.recipe.fluidIn().size()];
        }

        int wants(int i) {
            return Math.min(200, spec.tank() - in[i]);
        }

        void tick(In cable) {
            since++;
            if (!on || when != null && !when.test(cable)) return;
            for (int i = 0; i < in.length; i++) if (in[i] < recipe.fluidIn().get(i).amount()) return;
            FluidAmount made = recipe.fluidOut();
            boolean still = spec == MachineSpec.STILL, wet = made != null && out + made.amount() > spec.tank();
            int solid = still ? recipe.out().get(0).count() : 0;
            // What a still has no room for it burns off, as long as there is room for the other
            if (wet && (!still || tar + solid > 64)) return;
            if ((progress += spec.speed()) < recipe.ticks()) return;
            progress = 0;
            for (int i = 0; i < in.length; i++) in[i] -= recipe.fluidIn().get(i).amount();
            if (made != null) out = Math.min(spec.tank(), out + made.amount());
            tar = tarTaken ? 0 : Math.min(64, tar + solid);
            rounds++;
            since = 0;
        }
    }

    /** Runs a refinery of one well with a tank for each cut. Every machine in {@code must} that is switched on has to get on with it. */
    private static void refine(String what, List<Vat> vats, List<Vat> must, int ticks, java.util.function.IntConsumer each) {
        Map<Fluid, FluidNet> nets = new java.util.EnumMap<>(Fluid.class);
        for (Fluid f : Fluid.values()) nets.put(f, new FluidNet(f == Fluid.HEAVY || f == Fluid.LIGHT || f == Fluid.VAPOR ? FluidNet.TANK + 8 * FluidNet.PIPE : 12 * FluidNet.PIPE));
        In.Pad pad = new In.Pad();
        In cable = In.of(pad.done());
        double oil = 0, steam = 0;
        for (int t = 0; t < ticks; t++) {
            each.accept(t);
            oil += MachineSpec.SEEP_JACK.speed() * 1.7;
            steam += MachineSpec.BOILER.speed();
            oil -= nets.get(Fluid.CRUDE).push(Fluid.CRUDE, (int) oil);
            steam -= nets.get(Fluid.STEAM).push(Fluid.STEAM, (int) steam);
            oil = Math.min(oil, 400);
            steam = Math.min(steam, 400);
            if (t % 4 == 0) {
                for (Fluid f : nets.keySet()) {
                    FluidNet net = nets.get(f);
                    for (Vat v : vats) if (v.out > 0 && v.recipe.fluidOut().fluid() == f) v.out -= net.push(f, Math.min(200, v.out));
                    int[] wants = new int[2 * vats.size()];
                    for (int i = 0; i < wants.length; i++) {
                        Vat v = vats.get(i / 2);
                        if (i % 2 < v.in.length && v.recipe.fluidIn().get(i % 2).fluid() == f) wants[i] = v.wants(i % 2);
                    }
                    int[] got = FluidNet.share(net.amount(), wants, t / 4);
                    for (int i = 0; i < wants.length; i++) if (got[i] > 0) vats.get(i / 2).in[i % 2] += net.pull(f, got[i]);
                    if (f == Fluid.HEAVY || f == Fluid.LIGHT || f == Fluid.VAPOR) pad.add("fluid:" + f.id(), net.amount());
                }
                cable = In.of(pad.done());
            }
            for (Vat v : vats) {
                v.tick(cable);
                // Somebody always needs grease
                if (must.contains(v)) v.out = 0;
            }
            for (Vat v : must) {
                if (!v.on) v.since = 0;
                Check.that(v.since < 3000, what + ": nothing for " + v.recipe.id() + " at " + t + ", with " + nets.get(Fluid.HEAVY).amount() + " heavy, "
                        + nets.get(Fluid.LIGHT).amount() + " light, " + nets.get(Fluid.VAPOR).amount() + " vapor");
            }
        }
    }

    /** One well, a still for each cut, and crackers that a cable holds back until there is too much: whatever is wanted keeps coming, for hours. */
    static void refinery() {
        int hour = 72_000;
        for (int seed = 0; seed < 6; seed++) {
            List<Vat> vats = new ArrayList<>(List.of(new Vat("heavy_cut", null), new Vat("light_cut", null), new Vat("plain_cut", null),
                    new Vat("heavy_break", "fluid:heavy\tAT_LEAST\t=1500"), new Vat("light_break", "fluid:light\tAT_LEAST\t=1500")));
            List<Vat> use = List.of(new Vat("grease", null), new Vat("fuel_brick", null), new Vat("resin", null), new Vat("sulfur", null), new Vat("pressed_diamond", null));
            vats.addAll(use);
            Random r = new Random(seed);
            refine("refinery " + seed, vats, use, 6 * hour, t -> {
                // Every few minutes something else is wanted, or nothing at all for a long while
                if (t % 9000 == 0) for (Vat v : use) v.on = r.nextInt(3) > 0 && t / hour != 2;
            });
            for (Vat v : vats) Check.that(v.rounds > 100, v.recipe.id() + " ran: " + v.rounds);
        }
        // Every cut, with only its tar wanted, only its fluid, or neither: one product never holds up the other, and with neither it rests
        for (Recipe cut : Recipes.in(Category.REFINE)) {
            for (int wanted = 0; wanted < 3; wanted++) {
                Vat still = new Vat(cut.id(), null);
                still.tarTaken = wanted == 0;
                boolean drained = wanted == 1;
                refine(cut.id() + " " + wanted, List.of(still), wanted < 2 ? List.of(still) : List.of(), 2 * hour, t -> {
                    if (drained) still.out = 0;
                });
                // Two hours flat out are hundreds of rounds; what fills the tank, the pipes and the slot is far fewer
                int flat = (int) (2 * hour * MachineSpec.STILL.speed() / cut.ticks()), filled = (MachineSpec.STILL.tank() + FluidNet.TANK + 8 * FluidNet.PIPE) / cut.fluidOut().amount() + 64;
                Check.that(wanted < 2 ? still.rounds > 0.9 * flat : still.rounds <= filled, cut.id() + ", wanted " + wanted + ": " + still.rounds + " rounds of " + flat);
            }
        }
        // Only one thing is ever wanted. What the other cuts leave goes through the crackers, or is burnt off
        StringBuilder line = new StringBuilder("      one well, only this wanted (with crackers, without), rounds an hour:");
        for (String only : new String[] {"grease", "fuel_brick", "resin", "sulfur"}) {
            int[] rounds = new int[2];
            for (int with = 0; with < 2; with++) {
                Vat use = new Vat(only, null);
                List<Vat> vats = new ArrayList<>(List.of(new Vat("heavy_cut", null), new Vat("light_cut", null), new Vat("plain_cut", null), use));
                if (with == 0) vats.addAll(List.of(new Vat("heavy_break", "fluid:heavy\tAT_LEAST\t=1500"), new Vat("light_break", "fluid:light\tAT_LEAST\t=1500")));
                refine("only " + only, vats, List.of(use), 3 * hour, t -> {});
                rounds[with] = use.rounds / 3;
            }
            line.append(" ").append(only).append(" ").append(rounds[0]).append(", ").append(rounds[1]).append(";");
        }
        System.out.println(line);
    }

    // ------------------------------------------------------------------ ember again, and research

    /** Ember in, ember out: washing never gives back all of it, whatever the plates, but it makes the lode last. */
    static void loop() {
        Recipe cell = Recipes.byId("ember_cell"), spent = Recipes.byId("spent_wash"), glow = Recipes.byId("glow_wash"), bright = Recipes.byId("bright_cell");
        double perCell = count(cell, "ember_grain", true) / count(cell, "ember_cell", false);
        double fromSpent = count(spent, "ember_grain", false) / count(spent, "spent_cell", true);
        double fromGlow = count(glow, "ember_grain", false) / count(glow, "glowing_cell", true);
        double brights = count(glow, "bright_ember", false) / count(glow, "glowing_cell", true);
        double brightTakes = count(bright, "ember_grain", true);
        Check.that(Tuning.stretches(cell) && !Tuning.stretches(spent) && !Tuning.stretches(glow) && !Tuning.stretches(bright), "nothing extra from a used ember");
        // What one grain is worth in plain cells burnt, when its glowing remains are washed and used again and again
        StringBuilder line = new StringBuilder(String.format("      cells burnt for each grain of ember: once %.2f; washed", 1 / perCell));
        double best = 0;
        for (double extra : new double[] {0, 0.21, 0.48, Tuning.MOST_EXTRA}) {
            double grain = 1, glowing = 0, brightEmber = 0, worth = 0;
            for (int i = 0; i < 500; i++) {
                double b = Math.min(brightEmber, grain / brightTakes);
                brightEmber -= b;
                grain -= b * brightTakes;
                worth += b * Reactor.BRIGHT;
                double cells = grain * (1 + extra) / perCell;
                worth += cells;
                glowing = b + cells;
                grain = glowing * fromGlow;
                brightEmber += glowing * brights;
            }
            line.append(String.format(" %.1f (%.0f%% extra)", worth, extra * 100));
            Check.that(grain < 1e-6 && worth < 40, "no ember for nothing: " + worth);
            Check.that(worth > best, "plates help");
            best = worth;
        }
        System.out.println(line);
        Check.that(fromSpent < perCell && fromGlow < perCell, "less comes back than went in");
    }

    private static double count(Recipe r, String item, boolean in) {
        for (Ing i : in ? r.in() : r.out()) if (i.item().equals("clamorworks:" + item)) return i.count();
        throw new AssertionError(r.id() + " has no " + item);
    }

    // ------------------------------------------------------------------ endless research

    static void endless() {
        Research r = new Research();
        for (Tech t : TechTree.all()) if (!TechTree.endless(t.id())) r.done.add(t.id());
        int found = 0;
        for (Tech t : TechTree.all()) {
            // Of any book: what it unlocks the first time and how many bonuses it has is the book's own business
            if (!TechTree.endless(t.id())) continue;
            found++;
            Check.that(!t.bonus().isEmpty(), t.id() + " can be done for ever, so it has to add to some bonus");
            Map<String, Double> before = new HashMap<>();
            for (String key : t.bonus().keySet()) before.put(key, r.bonus(key));
            int last = 0;
            for (int round = 1; round <= 6; round++) {
                Check.that(r.start(t.id()), t.id() + " can be started for round " + round);
                int units = r.units(t);
                Check.that(units > last, t.id() + " is dearer every time: " + units + " after " + last);
                last = units;
                Check.that(!r.work(units - 1) && r.work(1) && r.current == null, t.id() + " is done after " + units);
                Check.equal(round, r.level(t.id()), "level of " + t.id());
                for (Map.Entry<String, Double> e : t.bonus().entrySet()) {
                    Check.near(before.get(e.getKey()) + e.getValue() * round, r.bonus(e.getKey()), 1e-6, t.id() + ": " + e.getKey() + " adds up");
                }
            }
            r.levels.put(t.id(), 500);
            Check.that(r.units(t) > 0 && r.units(t) <= 20_000, "even the five hundredth round of " + t.id() + " can be done");
        }
        Check.that(found >= 4, "endless techs: " + found);
        // Half done, put aside, picked up again at the same level
        Research s = new Research();
        s.done.addAll(TechTree.byId("deeper_still").needs());
        Check.that(s.start("deeper_still") && !s.work(20), "begun");
        s.done.add("opening_bars");
        Check.that(s.start("carbon_bath") || s.progress == 20, "something else, if it can be");
        double was = new Research().bonus(TechTree.WORK_SPEED);
        s.rings = 5;
        Check.near(was + 0.10, s.bonus(TechTree.WORK_SPEED), 1e-9, "every ring of the bell counts");
        Check.equal(0.0, s.bonus(TechTree.FELT), "but not for everything");
    }

    // ------------------------------------------------------------------ speed

    static void benchmark() {
        // 60 plants, each a reactor, 400 pipes in a mesh and 8 exchangers, all running
        HeatNet<String> net = new HeatNet<>();
        List<HeatNet.Node<String>> hot = new ArrayList<>(), cold = new ArrayList<>();
        for (int p = 0; p < 60; p++) {
            HeatNet.Node<String> core = net.add("core", Reactor.MASS, 20);
            hot.add(core);
            @SuppressWarnings("unchecked") HeatNet.Node<String>[][] mesh = new HeatNet.Node[20][20];
            for (int x = 0; x < 20; x++) for (int z = 0; z < 20; z++) {
                mesh[x][z] = net.add("pipe", Exchange.PIPE_MASS, 20);
                if (x > 0) net.link(mesh[x][z], mesh[x - 1][z]);
                if (z > 0) net.link(mesh[x][z], mesh[x][z - 1]);
            }
            net.link(core, mesh[0][0]);
            for (int i = 0; i < 8; i++) {
                HeatNet.Node<String> e = net.add("exchanger", Exchange.MASS, 20);
                net.link(e, mesh[19][i * 2]);
                cold.add(e);
            }
        }
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 30; round++) {
            long start = System.nanoTime();
            for (int t = 0; t < 20; t++) {
                for (HeatNet.Node<String> n : hot) net.heat(n, 1000);
                for (HeatNet.Node<String> n : cold) if (n.temp() > 200) net.heat(n, -120);
                net.tick();
            }
            best = Math.min(best, (System.nanoTime() - start) / 20);
        }
        System.out.printf("heat: %,d nodes, all busy: %.3f ms a tick%n", net.size(), best / 1e6);
    }

    private HeatChecks() {}
}
