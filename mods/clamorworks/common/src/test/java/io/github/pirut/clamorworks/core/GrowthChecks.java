package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** A day of play on many made-up lands, heard by nests laid out as worlds lay them: attacks have to grow as {@link Growth} says on all of them. */
final class GrowthChecks {
    private static final int SEEDS = 80, HOURS = 34, STEP = 10;

    /** What the land soaks up: bare, mixed, all woods, and worse than any land can be. */
    private static final double[] LANDS = {0, 2.5, 5, 9};

    /** Fields of nests round a start, in chunks: as skarn.NestFields does it, one in three of four squares of 18 chunks, and none nearer than 294 blocks. */
    private static List<int[]> nests(long seed) {
        SplittableRandom r = new SplittableRandom(seed);
        int sx = r.nextInt(18), sz = r.nextInt(18);
        List<int[]> out = new ArrayList<>();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            int cx = x * 18 + 4 + r.nextInt(10) - sx, cz = z * 18 + 4 + r.nextInt(10) - sz;
            double d = Math.hypot(cx, cz) * 16;
            if (r.nextDouble() < 0.75 && d > 294 && d < 480) out.add(new int[] {cx, cz});
        }
        return out;
    }

    static void growth() {
        List<List<int[]>> worlds = new ArrayList<>();
        for (long seed = 0; worlds.size() < SEEDS; seed++) {
            List<int[]> n = nests(seed);
            if (!n.isEmpty()) worlds.add(n);
        }
        double[] noise = Growth.game(HOURS);
        List<String> wrong = new ArrayList<>();
        for (double land : LANDS) {
            DinField field = new DinField();
            SplittableRandom r = new SplittableRandom(7);
            for (int x = -50; x <= 50; x++) for (int z = -50; z <= 50; z++) field.soak(x, z, land == 2.5 ? 5 * r.nextDouble() : land);
            List<Listening> all = new ArrayList<>();
            for (List<int[]> w : worlds) all.add(new Listening(w));
            for (int s = 0; s < HOURS * 3600; s += STEP) {
                // It settles within minutes, and then stays what it is for the rest of the hour
                boolean fresh = s % 3600 < 600;
                for (int i = 0; fresh && i < STEP; i++) {
                    field.add(0, 0, noise[s / 3600]);
                    field.step();
                }
                for (Listening l : all) l.step(field, s, fresh);
            }
            Sums first = new Sums(), second = new Sums(), third = new Sums(), horde = new Sums(), most = new Sums();
            for (int i = 0; i < all.size(); i++) {
                List<Growth.Attack> came = all.get(i).came, day = came.stream().filter(a -> a.hours() < Growth.HOURS).toList();
                for (String f : Growth.faults(day, worlds.get(i).size())) wrong.add("land " + land + ", nests at " + all.get(i).near() + " blocks: " + f);
                Growth.Attack top = Growth.first(came, 0, 501);
                // A single field so far off never sends quite so many
                if (top == null && worlds.get(i).size() > 1) wrong.add("land " + land + ", nests at " + all.get(i).near() + " blocks: never more than 500 in " + HOURS + " hours");
                first.add(Growth.first(day, 0, 0));
                second.add(Growth.first(day, 1, 0));
                third.add(Growth.first(day, 2, 0));
                horde.add(Growth.first(day, 0, 301));
                most.add(top);
                Check.count += came.size();
            }
            System.out.printf("      land that soaks up %.1f: first %s, grade 2 %s, grade 3 %s, over 300 %s, over 500 %s%n", land, first, second, third, horde, most);
        }
        if (!wrong.isEmpty()) throw new AssertionError(wrong.size() + " wrong with how attacks grow:\n  - " + String.join("\n  - ", wrong.subList(0, Math.min(20, wrong.size()))));
    }

    /** The nests of one world and their attacks: the sums of skarn.SkarnWorld. */
    private static final class Listening {
        final List<int[]> nests;
        final double[] loud, fill;
        final Waking waking = new Waking();
        final SplittableRandom random = new SplittableRandom(3);
        final List<Growth.Attack> came = new ArrayList<>();
        double rest;

        Listening(List<int[]> nests) {
            this.nests = nests;
            loud = new double[nests.size()];
            fill = new double[nests.size()];
        }

        void step(DinField field, int s, boolean fresh) {
            waking.timePassed(STEP * 20);
            double full = waking.fill(), most = 0, gathered = 0;
            int ready = -1;
            for (int i = 0; i < fill.length; i++) {
                if (fresh) loud[i] = field.rumble(nests.get(i)[0], nests.get(i)[1]);
                double felt = loud[i] < Waking.wakesAt(s * 20.0) ? 0 : Waking.feels(loud[i]);
                most = Math.max(most, felt);
                fill[i] = felt > 0 ? Math.min(full * 4, fill[i] + Waking.fills(felt) * STEP) : Math.max(0, fill[i] - 0.05 * STEP);
                if (fill[i] >= full && (ready < 0 || fill[i] > fill[ready])) ready = i;
            }
            waking.stir(most, STEP);
            if (ready < 0 || s < rest) return;
            for (int i = 0; i < fill.length; i++) {
                if (i != ready && fill[i] < full * 0.3) continue;
                gathered += fill[i];
                fill[i] = 0;
            }
            came.add(new Growth.Attack(s / 3600.0, waking.wave(gathered, random.nextLong()).size(), waking.grade()));
            rest = s + waking.pause(random.nextLong()) / 20.0;
        }

        int near() {
            return (int) nests.stream().mapToDouble(n -> Math.hypot(n[0], n[1]) * 16).min().orElse(0);
        }
    }

    /** From when to when, and how many. */
    private static final class Sums {
        double from = 99, to;
        int least = 9999, most;

        void add(Growth.Attack a) {
            if (a == null) return;
            from = Math.min(from, a.hours());
            to = Math.max(to, a.hours());
            least = Math.min(least, a.size());
            most = Math.max(most, a.size());
        }

        @Override
        public String toString() {
            return most == 0 ? "never" : String.format("%.1f-%.1f h with %d-%d", from, to, least, most);
        }
    }

    private GrowthChecks() {}
}
