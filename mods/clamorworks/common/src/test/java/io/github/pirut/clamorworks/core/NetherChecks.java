package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.echo.Echo;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.core.plate.Tuning;
import java.util.List;

/** The Nether's numbers: what noise is worth there, and that no machine of it makes another one pointless. */
final class NetherChecks {
    private static final double STEAM = MachineSpec.STEAM_ENGINE.powerMake();

    /** Louder is always better, never by leaps, and what the screen says about it is true. */
    static void echo() {
        Check.near(Echo.SLOWEST, Echo.pace(0, true), 1e-9, "silence");
        Check.near(Echo.FASTEST, Echo.pace(1e6, true), 1e-9, "as loud as you like");
        Check.near(Echo.SLOWEST, Echo.pace(1e6, false), 1e-9, "no echo in the open land, however loud");
        double last = 0;
        for (double din = 1; din < 3000; din *= 1.1) {
            double pace = Echo.pace(din, true);
            Check.that(pace >= last && pace <= Math.max(Echo.SLOWEST, last) * 1.07, "a leap at " + din + ": " + last + " to " + pace);
            last = pace;
            if (pace > Echo.SLOWEST && pace < Echo.FASTEST) Check.near(din, Echo.din(pace), din * 1e-6, "and back");
        }
        // One engine and two bores are enough to go at the recipe's own pace
        double yard = works(new DinField(true), (MachineSpec.LAVA_ENGINE.din() + 2 * MachineSpec.BORE.din()) * 20, 900);
        Check.that(Echo.pace(yard, true) > 0.9 && Echo.pace(yard, true) < 2, "a small yard: " + yard + " noise, pace " + Echo.pace(yard, true));
    }

    /** Runs works of this loudness in one chunk for some seconds and says how loud it is there then. */
    private static double works(DinField f, double noise, int seconds) {
        for (int i = 0; i < seconds; i++) {
            f.add(0, 0, noise);
            f.step();
        }
        return f.at(0, 0);
    }

    /** In the Nether noise goes farther and stays longer, but at the works themselves it is about as loud as anywhere. */
    static void din() {
        for (double noise : new double[] {60, 200, 600}) {
            DinField open = new DinField(), nether = new DinField(true);
            double here = works(open, noise, 900), there = works(nether, noise, 900);
            Check.that(there > here * 0.7 && there < here * 1.5, noise + " a second: " + here + " in the open land, " + there + " in the Nether");
            double far = open.at(10, 0), farther = nether.at(10, 0);
            Check.that(farther > 2 * far && farther > 1, "ten chunks off: " + far + " and " + farther);
            for (int i = 0; i < 120; i++) {
                open.step();
                nether.step();
            }
            Check.that(nether.at(0, 0) / there > open.at(0, 0) / here, "two minutes after: " + open.at(0, 0) + " of " + here + " and " + nether.at(0, 0) + " of " + there);
        }
    }

    /** A dynamo is worth four steam engines at the very most, one where little goes on, and two side by side are worth no more than one. */
    static void dynamo() {
        double most = MachineSpec.DIN_DYNAMO.powerMake();
        Check.near(4 * STEAM, most, 1e-9, "four engines");
        Check.near(1, Echo.hum(Echo.FULL, 1), 1e-9, "the loudest yard");
        Check.that(most * Echo.hum(90, 1) < STEAM && most * Echo.hum(320, 1) > 1.5 * STEAM, "a small yard and a big one");
        for (double din : new double[] {10, 90, 400, 2000}) {
            Check.near(Echo.hum(din, 1), 3 * Echo.hum(din, 3), 1e-9, "three share");
            if (din < Echo.FULL) Check.near(din, Echo.hums(Echo.hum(din, 1)), din * 1e-6, "and back");
        }
        // What makes the noise must not run on it: a lava engine is loud, and a dynamo next to it gets less out of that than the engine makes
        double loud = works(new DinField(true), MachineSpec.LAVA_ENGINE.din() * 20, 900);
        Check.that(most * Echo.hum(loud, 1) < MachineSpec.LAVA_ENGINE.powerMake(), "a dynamo beside one lava engine: " + most * Echo.hum(loud, 1));
        // And one that lived on the noise of bores alone could run them, which is what it is for
        loud = works(new DinField(), 10 * MachineSpec.BORE.din() * 20, 900);
        Check.that(most * Echo.hum(loud, 1) > 10 * MachineSpec.BORE.powerUse(), "ten bores feed it");
    }

    /** Lava is free, so its engine pays in noise: for the same power it is louder than steam, and a lake in the Overworld runs a third of one. */
    static void lava() {
        MachineSpec e = MachineSpec.LAVA_ENGINE;
        Check.that(e.din() / e.powerMake() > 1.1 * (MachineSpec.STEAM_ENGINE.din() + MachineSpec.BOILER.din() * 5 / 7) / STEAM, "louder than steam");
        Check.near(2, Echo.LAVA_NETHER / e.speed(), 1e-9, "a pump feeds two in the Nether");
        Check.that(Echo.LAVA_ELSEWHERE / e.speed() * e.powerMake() < STEAM, "and less than a steam engine's worth anywhere else");
    }

    /**
     * Hush posts and quiet plates: plates cost pace, posts cost crystals and power. For a small yard plates are the cheaper way, a big one can't do
     * without posts, and with plates in its machines a post's crystals last longer: neither makes the other pointless.
     */
    static void hush() {
        double post = MachineSpec.HUSH_POST.speed(), crystal = Echo.DIN_PER_CRYSTAL;
        Tuning quiet = Tuning.of(List.of(Plate.DIAMOND_QUIET, Plate.DIAMOND_QUIET, Plate.DIAMOND_QUIET), List.of(), 0);
        Check.that(quiet.noise() < 0.6, "plates do a lot: " + quiet.noise());
        Check.that(quiet.speed() < 0.9, "and they cost pace: " + quiet.speed());
        // Nothing that makes power takes plates, and that is the loudest there is
        for (MachineSpec m : new MachineSpec[] {MachineSpec.STEAM_ENGINE, MachineSpec.LAVA_ENGINE, MachineSpec.TURBINE}) Check.that(m.plates() == 0 && m.din() * 20 * 30 > post, m + " is for posts");
        double yard = 30 * MachineSpec.DIAMOND_FABRICATOR.din() * 20;
        Check.that(yard > post, "thirty diamond fabricators are more than one post can take: " + yard);
        Check.that(yard * quiet.noise() < post, "with quiet plates it can");
        // At full load a crystal is gone in well under a minute, and a chamber at its recipe's pace grows enough for it
        double eats = post / crystal, grows = 2 / 360.0 * 20;
        Check.that(crystal / post >= 30 && crystal / post <= 120, "a crystal lasts " + crystal / post + " s");
        Check.that(eats < grows && eats > grows / 10, "a post eats " + eats + " a second, a chamber grows " + grows);
    }

    /** The deep drill: never more than a handful of bores, and the more it is worth the slower it comes. */
    static void deep() {
        double bore = MachineSpec.BORE.speed() / MachineSpec.DRILL_TICKS;
        for (Recipe r : Recipes.in(Category.DEEP)) {
            double rate = r.out().get(0).count() / (double) r.ticks();
            Check.that(r.in().isEmpty() && r.fluidIn().size() == 1 && r.fluidIn().get(0).fluid() == Fluid.GREASE, r.id() + " takes grease and nothing else");
            Check.that(rate < 4.5 * bore, r.id() + " gives " + rate / bore + " bores' worth");
        }
        double iron = rate("deep_iron"), gold = rate("deep_gold"), diamond = rate("deep_diamond"), scrap = rate("deep_ancient");
        Check.that(iron > gold && gold > diamond && diamond > scrap, "the better the slower");
        Check.that(iron > 1.5 * bore && iron < 3 * bore, "about two bores of iron: " + iron / bore);
        // A bore on an ancient lode is quicker while that lasts
        Check.that(bore / Echo.ANCIENT_TOIL > scrap, "an ancient lode is worth finding");
        for (MachineSpec m : MachineSpec.values()) {
            if (m != MachineSpec.GREAT_BELL && m != MachineSpec.DEEP_DRILL) Check.that(m.din() < MachineSpec.DEEP_DRILL.din(), m + " is louder than the deep drill");
        }
    }

    private static double rate(String id) {
        Recipe r = Recipes.byId(id);
        return r.out().get(0).count() / (double) r.ticks();
    }

    /** The way through: everything after the Colossus hangs on his fall, which no cards buy, and nothing before it does. */
    static void way() {
        Research r = new Research();
        for (Tech t : TechTree.all()) if (r.canStart(t.id())) r.done.add(t.id());
        for (String id : new String[] {"ours_now", "hot_air", "one_note_two_worlds"}) {
            Check.that(!r.done.contains(id) && TechTree.byId(id).needs().contains(NetherBook.COLOSSUS), id + " takes the Colossus");
        }
        int open = 0;
        for (Tech t : TechTree.all()) if (!r.done.contains(t.id())) open++;
        Check.equal(5, open, "only the deed, three steps and an endless one are left without it");
        r.done.add(NetherBook.COLOSSUS);
        for (Tech t : TechTree.all()) if (r.canStart(t.id())) r.done.add(t.id());
        Check.equal(TechTree.all().size(), r.done.size(), "and with it all of them");
    }

    private NetherChecks() {}
}
