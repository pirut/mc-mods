package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.ledger.AlertBook;
import io.github.pirut.clamorworks.core.ledger.Ledger;
import io.github.pirut.clamorworks.core.ledger.Series;
import io.github.pirut.clamorworks.core.ledger.Span;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The Works Ledger's numbers over time, and when an alert is news. */
final class LedgerChecks {
    /** Against a list of everything that ever happened. */
    static void series() {
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed);
            Series s = new Series();
            List<long[]> log = new ArrayList<>();
            long now = 0, total = 0;
            for (int step = 0; step < 250; step++) {
                now += r.nextInt(8) == 0 ? r.nextInt(r.nextInt(10) == 0 ? 9000 : 300) : r.nextInt(3);
                if (r.nextInt(3) > 0) {
                    long n = r.nextInt(50);
                    s.add(now, n);
                    log.add(new long[] {now, n});
                    total += n;
                }
                if (r.nextInt(5) == 0) s = Series.load(s.save());
                if (r.nextInt(3) > 0) continue;
                for (Span span : Span.values()) {
                    long[] sums = s.sums(now, span);
                    int[] time = Series.seconds(now, span);
                    // Slots follow on each other up to now and no further
                    long end = now + 1;
                    long whole = 0, secs = 0;
                    for (int i = Span.SLOTS - 1; i >= 0; i--) {
                        long from = end - time[i], want = 0;
                        for (long[] e : log) if (e[0] >= from && e[0] < end) want += e[1];
                        Check.equal(want, sums[i], "seed " + seed + " " + span + " slot " + i + " at " + now);
                        end = from;
                        whole += want;
                        secs += time[i];
                    }
                    Check.near((double) whole / secs, s.perSecond(now, span), 1e-9, "average");
                    if (span == Span.ALL) Check.that(end == 0 && whole == total, "ALL has it all");
                    Check.that(end == 0 || secs > Span.SLOTS * (span == Span.ALL ? 0 : span.ordinal() == 0 ? 0 : span == Span.TEN ? 590 : 3540) / Span.SLOTS, "long enough");
                }
                Check.equal(total, s.total(), "total");
            }
        }
        Check.equal(0L, Series.load(new long[7]).total(), "a broken save is an empty one");
    }

    static void ledger() {
        Ledger l = new Ledger();
        for (int i = 0; i < 300; i++) {
            l.made("clamorworks:cog", 2);
            if (i % 2 == 0) l.used("minecraft:iron_ingot", 3);
            if (i >= 290) l.made("minecraft:stone", 50);
            l.level(Ledger.POWER_MADE, i < 240 ? 60 : 30.5);
            if (i % 100 == 0) l.level(Ledger.NOISE, 2.5);
            l.second();
        }
        List<Ledger.Row> rows = l.rows(Span.MINUTE);
        Check.equal("minecraft:stone", rows.get(0).id(), "the busiest first");
        Check.equal(3, rows.size(), "stats are no goods");
        Check.near(120, rows.get(1).made(), 3, "cogs a minute");
        Check.near(90, rows.get(2).used(), 4, "iron a minute");
        Check.equal(600L, rows.get(1).totalMade(), "cogs in all");
        float[] p = l.levels(Ledger.POWER_MADE, Span.MINUTE);
        Check.near(30.5, p[30], 0.01, "power now");
        p = l.levels(Ledger.POWER_MADE, Span.TEN);
        Check.near(60, p[40], 0.01, "power before");
        Check.that(Float.isNaN(p[0]), "nothing before the beginning");
        Check.near(7.5, l.sum(Ledger.NOISE, Span.HOUR), 1e-9, "noise in all");
        Check.near(0, l.sum(Ledger.NOISE, Span.MINUTE), 1e-9, "quiet lately");
        Ledger copy = new Ledger();
        copy.load(l.now());
        for (Ledger.Entry e : l.entries()) copy.load(e.id, e.made.save(), e.used.save());
        for (Span s : Span.values()) Check.equal(l.rows(s), copy.rows(s), "saved and loaded");
    }

    static void alerts() {
        AlertBook b = new AlertBook();
        Check.that(b.raise(0, 1, 0, 64, 0, "Chest", 100) != null, "news");
        for (int t = 101; t < 1200; t++) Check.that(b.raise(0, 1, t % 20, 64, 5, "Chest", t) == null, "no news");
        Check.that(b.raise(0, 2, 0, 64, 0, "Chest", 200) != null && b.raise(0, 1, 100, 64, 0, "Arm", 200) != null, "another kind, another place");
        Check.equal(1, b.going(0, 1300).size(), "what goes on");
        Check.that(b.raise(0, 1, 3, 64, 0, "Chest", 1310) != null, "still going on: told again");
        b.tidy(1400);
        Check.that(b.raise(0, 1, 100, 64, 0, "Arm", 1500) != null, "over and back again");
        for (int i = 0; i < 500; i++) b.raise(0, 3, i * 100, 0, 0, "x", 2000);
        Check.that(b.going(0, 2000).size() <= 64, "an end to it");
        // Somebody else's trouble at the same place is another matter
        Check.that(b.raise(1, 3, 499 * 100, 0, 0, "x", 2001) != null, "the other team hears of it too");
        Check.equal(1, b.going(1, 2001).size(), "and of nothing else");
    }

    static void benchmark() {
        Ledger l = new Ledger();
        String[] ids = new String[200];
        for (int i = 0; i < ids.length; i++) ids[i] = "minecraft:thing_" + i;
        long start = System.nanoTime(), n = 0;
        for (int s = 0; s < 4000; s++) {
            for (int i = 0; i < 500; i++, n++) l.made(ids[i * 7 % 200], 1);
            l.second();
        }
        double each = (System.nanoTime() - start) / (double) n;
        start = System.nanoTime();
        for (int i = 0; i < 100; i++) Check.that(l.rows(Span.HOUR).size() == 200, "rows");
        System.out.printf("      ledger: %.0f ns to count something, %.2f ms for a page of 200 things%n", each, (System.nanoTime() - start) / 1e8);
        Check.that(each < 3000, "counting is cheap: " + each);
    }

    private LedgerChecks() {}
}
