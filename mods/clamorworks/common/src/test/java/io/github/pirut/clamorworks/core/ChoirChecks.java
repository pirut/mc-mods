package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.choir.Dig;
import io.github.pirut.clamorworks.core.choir.Giant;
import io.github.pirut.clamorworks.core.choir.Hide;
import io.github.pirut.clamorworks.core.choir.Howl;
import io.github.pirut.clamorworks.core.choir.Seams;
import io.github.pirut.clamorworks.core.choir.Watch;
import java.util.List;
import java.util.Random;

/** The Howler, the Mother Seam with its Colossus, and the Stone Guard. */
final class ChoirChecks {
    static void howler() {
        // Louder works fill it faster, and quiet ones never do
        Check.that(Howl.draws(Howl.LEAST - 0.01, 1) == 0 && Double.isInfinite(Howl.seconds(3)), "too quiet to fill");
        Check.near(Howl.SLOWEST, Howl.seconds(Howl.LEAST), 1e-6, "slowest");
        Check.near(Howl.FASTEST, Howl.seconds(1e6), 1e-6, "fastest");
        double last = Double.MAX_VALUE;
        for (double din = Howl.LEAST; din < 2000; din *= 1.3) {
            double s = Howl.seconds(din);
            Check.that(s <= last && s >= Howl.FASTEST - 1e-9, "louder is never slower: " + din);
            last = s;
        }
        Check.near(Howl.seconds(20) / Howl.seconds(40), Howl.seconds(100) / Howl.seconds(200), 1e-9, "twice the noise is always the same step");
        // A yard of one drill, of some machines, of a whole works
        Check.that(Howl.seconds(30) > 20 && Howl.seconds(30) < 35, "one drill: " + Howl.seconds(30));
        Check.that(Howl.seconds(150) > 8 && Howl.seconds(150) < 15, "a small works: " + Howl.seconds(150));
        double full = 0;
        int ticks = 0;
        while (full < 1) {
            full += Howl.draws(150, 0.5);
            ticks++;
        }
        Check.near(2 * 20 * Howl.seconds(150), ticks, 2, "half the power, twice the time");
        Check.that(Howl.SHOUTS > Howl.DRINKS, "the land gets back more than it gave: a Howler is no hush post");

        // What a shout does. Chippers of every grade have 6, 10.2, 16.2 and 23.4 health, a ram 44 and more, a monolith 300 and more, the giant thousands
        double near = Howl.damage(Howl.Body.SMALL, 6, Howl.RANGE, 0), rim = Howl.damage(Howl.Body.SMALL, Howl.RANGE, Howl.RANGE, 0);
        Check.that(near > 23.4 && rim > 10.2 && rim < 16.2, "breaks small ones of every grade close by, lighter ones up to the rim: " + near + ", " + rim);
        Check.that(Howl.damage(Howl.Body.HEAVY, 4, Howl.RANGE, 0) < 44 / 2.0, "a ram gets up again");
        Check.that(300 / Howl.damage(Howl.Body.HUGE, 4, Howl.RANGE, 0) * Howl.FASTEST > 150, "one monolith alone takes it minutes, even in the loudest yard");
        Check.that(Howl.damage(Howl.Body.GIANT, 4, Howl.RANGE, 0) < 8, "the giant hardly looks round");
        Check.equal(0.0, Howl.damage(Howl.Body.SMALL, Howl.RANGE + 0.1, Howl.RANGE, 5), "nothing beyond its reach");
        for (Howl.Body b : Howl.Body.values()) Check.that(Howl.pace(b, 1) < 1, b + " never goes a whole block in a tick: walls hold");

        // Worth a breath
        Check.that(!Howl.worth(0, 0, 99, 1000) && !Howl.worth(2, 0, 15, 10), "not at nobody, nor at two far off");
        Check.that(Howl.worth(Howl.PACK, 0, 17, 0) && Howl.worth(1, 0, 3, 0) && Howl.worth(1, 0, 17, Howl.PATIENCE) && Howl.worth(0, 3, 99, 0), "a pack, one close by, one that stays, stones");

        // Which way: at the thick of them, wherever that is and however the circle is cut
        Random r = new Random(5);
        double[] angle = new double[60], far = new double[60];
        for (int turn = -180; turn < 180; turn += 7) {
            for (int i = 0; i < 40; i++) {
                angle[i] = turn + (r.nextDouble() - 0.5) * 30 + (i % 2) * 360;
                far[i] = 8 + r.nextDouble() * 8;
            }
            for (int i = 40; i < 60; i++) {
                angle[i] = turn + 180 + (r.nextDouble() - 0.5) * 60;
                far[i] = 10 + r.nextDouble() * 8;
            }
            double aim = Howl.aim(angle, far, 60);
            Check.that(Howl.apart(aim, turn) < 8, "aims at the pack at " + turn + ", not " + aim);
        }
        Check.that(Double.isNaN(Howl.aim(angle, far, 0)), "nobody, no way");
        Check.near(10, Howl.apart(-175, 175), 1e-9, "round the back");

        // Walls: open to the left, shut to the right
        Howl.Fan fan = new Howl.Fan();
        for (int i = 0; i < Howl.Fan.ACROSS * Howl.Fan.UP; i++) fan.set(i, Howl.Fan.aside(i) < 0 ? Howl.RANGE : 4);
        Check.that(fan.reaches(-20, 0, 15) && !fan.reaches(20, 0, 15) && fan.reaches(20, 0, 5), "behind a wall one hears nothing");
    }

    // ------------------------------------------------------------------ the Colossus

    /** One way to hurt it: so much a hit, every so many ticks, from where, and for what share of the time. */
    private record Arms(String name, int people, double damage, double every, double aside, double share, int many) {}

    private static double seconds(Arms a, long seed) {
        Hide hide = new Hide();
        hide.against(a.people, 1);
        Giant giant = new Giant(seed);
        Giant.Eye eye = new Giant.Eye();
        Random r = new Random(seed);
        double[] next = new double[a.many];
        int kneels = 0;
        for (int t = 0; t < 20 * 3600; t++) {
            // People dance round it: now near, now far
            eye.gap = 3 + 9 * Math.abs(Math.sin(t / 140.0));
            eye.aside = 0;
            eye.turrets = a.aside != a.aside ? a.many : 0;
            giant.tick(eye, hide.phase());
            hide.part(giant.phase());
            hide.tick();
            if (giant.move() == Giant.Move.STAGGER && giant.at() == 1) kneels++;
            boolean deaf = false;
            if (giant.move() == Giant.Move.ROAR && giant.at() >= Giant.Move.ROAR.from) for (int i = 0; i < a.many; i++) if (Double.isNaN(a.aside)) next[i] = Math.max(next[i], t + Giant.DEAF);
            for (int i = 0; i < a.many && !deaf; i++) {
                if (t < next[i]) continue;
                next[i] = t + a.every;
                if (r.nextDouble() < a.share) hide.hit(a.damage, a.aside, giant.kneels());
            }
            if (hide.health() <= 0) {
                Check.equal(2, kneels, "it goes down on its knee twice, whoever fights it");
                return t / 20.0;
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    static void fight() {
        // Research at the time: guns hit 1.65 times as hard and 1.45 times as fast, turrets 1.95 times as hard
        List<Arms> all = List.of(
                new Arms("one, repeater, iron clips", 1, 9 * 1.65, 3 / 1.45, 30, 0.55, 1),
                new Arms("one, repeater, diamond clips", 1, 15 * 1.65, 3 / 1.45, 30, 0.55, 1),
                new Arms("four, repeater, diamond clips", 4, 15 * 1.65, 3 / 1.45, 30, 0.55, 4),
                new Arms("one, blast launcher", 1, 34 * 1.65, 24 / 1.45, 30, 0.7, 1),
                new Arms("one, netherite sword", 1, 11, 12.5, 30, 0.5, 1),
                new Arms("6 long guns", 1, 150 * 1.95, 190, Double.NaN, 0.75, 6),
                new Arms("10 crossbow turrets, diamond clips", 1, 10 * 1.95, 12 / 5.0, Double.NaN, 0.5, 10),
                new Arms("40 crossbow turrets, diamond clips", 1, 10 * 1.95, 12 / 5.0, Double.NaN, 0.5, 40),
                new Arms("4 Howlers in a loud yard", 1, Howl.damage(Howl.Body.GIANT, 6, Howl.RANGE, 0), 100, Double.NaN, 1, 4));
        for (Arms a : all) {
            double s = 0;
            for (int seed = 0; seed < 5; seed++) s += seconds(a, seed) / 5;
            System.out.printf("      %-38s %5.0f s%n", a.name, s);
            switch (a.name) {
                case "one, repeater, diamond clips" -> Check.that(s > 180 && s < 480, "one good shot, three to eight minutes: " + s);
                case "four, repeater, diamond clips" -> Check.that(s > 120 && s < 360, "a party, two to six: " + s);
                case "6 long guns" -> Check.that(s > 120 && s < 420, "long guns alone can do it: " + s);
                case "40 crossbow turrets, diamond clips" -> Check.that(s > 30, "it can't be blown away: " + s);
                case "one, netherite sword", "4 Howlers in a loud yard" -> Check.that(s > 900, a.name + " is no way to do it: " + s);
                default -> {}
            }
        }

        // One blow never ends more than one part of the fight
        Hide h = new Hide();
        h.hit(1e9, 0, false);
        Check.near(Hide.PHASES[0], h.health(), 1e-9, "the first part");
        Check.equal(2, h.phase(), "the second");
        for (int i = 0; i < 4000; i++) h.hit(1e9, 0, false);
        Check.near(Hide.PHASES[0], h.health(), 1e-9, "however many come before it has knelt");
        h.part(2);
        for (int i = 0; i < 4000; i++) h.hit(1e9, 0, false);
        Check.near(Hide.PHASES[1], h.health(), 1e-9, "then the next");
        // More people: tougher, not healthier
        double was = h.health();
        h.against(3, 1);
        Check.near(was, h.health(), 1e-12, "no jump when somebody joins");
        Check.near(Hide.HEALTH * 2.2, h.points(), 1e-6, "two more, each worth six tenths");
        h.against(1, 1);
        Check.equal(3, h.people(), "and nobody makes it weaker by leaving");
        h.rest();
        Check.that(h.health() == 1 && h.people() == 1, "fresh");
        double a = new Hide().hit(50, 0, false), b = new Hide().hit(50, 170, false), c = new Hide().hit(50, 0, true);
        Check.that(b < a && Math.abs(c - 2 * a) < 0.1 && new Hide().hit(4, 0, false) > 0, "its seam, its back, its knee, and something is always left");
        h.health(0.5);
        h.mend(1 / Hide.MENDS);
        Check.near(1, h.health(), 1e-9, "left alone it mends");
    }

    /** That every blow is announced, that there is time between them, and that nobody gets round it. */
    static void giant() {
        for (Giant.Move m : Giant.Move.values()) if (m.strikes()) Check.that(m.from >= 28 && m.to < m.length, m + " is announced well before");
        for (int seed = 0; seed < 20; seed++) {
            for (int phase = 1; phase <= 3; phase++) {
                Giant g = new Giant(seed);
                g.phase(phase);
                Giant.Eye eye = new Giant.Eye();
                Random r = new Random(seed);
                int lastHit = -1000, same = 0, deaf = 0, deafUntil = -1, struck = 0, ticks = 20 * 600;
                Giant.Move last = null;
                int[] count = new int[Giant.Move.values().length];
                for (int t = 0; t < ticks; t++) {
                    eye.gap = 0.5 + 11 * Math.abs(Math.sin(t / 130.0 + seed));
                    eye.aside = r.nextInt(40) - 20;
                    eye.turrets = 6;
                    if (g.tick(eye, phase) && g.move() != Giant.Move.WALK) {
                        count[g.move().ordinal()]++;
                        same = g.move() == last ? same + 1 : 1;
                        last = g.move();
                        Check.that(same < 3 || last == Giant.Move.RAIN, "never three times the same: " + last);
                    }
                    if (g.lands()) {
                        if (g.at() == g.move().from) {
                            Check.that(t - lastHit >= 40, "two seconds from one blow to the next: " + (t - lastHit));
                            struck++;
                        }
                        lastHit = t;
                        if (g.move() == Giant.Move.ROAR) deafUntil = t + Giant.DEAF;
                    }
                    if (t < deafUntil) deaf++;
                }
                Check.that(count[Giant.Move.STOMP.ordinal()] > 3 && count[Giant.Move.SWEEP.ordinal()] > 3, "stomps and sweeps: " + count[1] + ", " + count[2]);
                Check.that(phase == 1 ? count[Giant.Move.ROAR.ordinal()] == 0 : count[Giant.Move.ROAR.ordinal()] > 8 && count[Giant.Move.RAIN.ordinal()] > 8, "rain and roar from the second part on");
                Check.that(deaf < ticks * 0.34, "turrets shoot two thirds of the time at least: " + deaf * 100 / ticks + "%");
                Check.that(struck > ticks / 400, "it isn't idle: " + struck);
            }
        }

        // From out of its reach: it rains, in every part of the fight. And where it can't go it comes apart and stands up elsewhere
        for (int phase = 1; phase <= 3; phase++) {
            Giant g = new Giant(3);
            g.phase(phase);
            Giant.Eye eye = new Giant.Eye();
            eye.gap = 60;
            int rains = 0, first = -1;
            for (int t = 0; t < 20 * 60; t++) {
                if (g.tick(eye, phase) && g.move() == Giant.Move.RAIN) {
                    rains++;
                    if (first < 0) first = t;
                }
            }
            Check.that(rains >= 3 && first <= 110, "rains on those far off: " + rains + ", first after " + first);
            eye.gap = 4;
            eye.high = eye.stuck = true;
            g = new Giant(4);
            g.phase(phase);
            int sinks = 0, gathers = 0;
            for (int t = 0; t < 20 * 60; t++) {
                if (!g.tick(eye, phase)) continue;
                if (g.move() == Giant.Move.SINK) sinks++;
                if (g.move() == Giant.Move.GATHER) gathers++;
            }
            Check.that(sinks >= 1 && Math.abs(sinks - gathers) <= 1, "up on a pillar, behind a wall: it comes round, " + sinks);
        }
        Giant alone = new Giant(1);
        for (int t = 0; t < 2000; t++) alone.tick(new Giant.Eye(), 1);
        Check.equal(Giant.Move.WALK, alone.move(), "nobody there, nothing to strike at");

        // A new part of the fight breaks off whatever it was at
        Giant g = new Giant(9);
        Giant.Eye eye = new Giant.Eye();
        eye.gap = 2;
        while (g.move() != Giant.Move.STOMP) g.tick(eye, 1);
        for (int i = 0; i < 20; i++) g.tick(eye, 1);
        g.tick(eye, 2);
        Check.that(g.move() == Giant.Move.STAGGER && g.phase() == 2, "down on its knee in the middle of a stomp");
        int open = 0;
        while (g.move() == Giant.Move.STAGGER) {
            if (g.kneels()) open++;
            g.tick(eye, 2);
        }
        Check.near(56, open, 1, "nearly three seconds to hit it");

        // The sweep: passes everybody in front once, leaves those at its legs and behind it alone
        for (int aside = -180; aside < 180; aside += 5) {
            int hit = 0, close = 0;
            for (int at = 0; at <= Giant.Move.SWEEP.length; at++) {
                if (Giant.swept(at, 8.5, aside, 0)) hit++;
                if (Giant.swept(at, 5, aside, 0) || Giant.swept(at, 14, aside, 0) || Giant.swept(at, 8.5, aside, 6)) close++;
            }
            Check.that(aside >= -60 && aside <= 90 ? hit >= 1 && hit <= 2 : aside < -80 || aside > 110 ? hit == 0 : true, "swept at " + aside + ": " + hit);
            Check.equal(0, close, "safe at its legs, out of reach, and up high");
        }
        // The ring of a stomp is slower than somebody who runs, but not than one who walks: jump
        Check.that(Giant.RING_PACE > 0.28 && Giant.ring(Giant.ringTicks()) >= Giant.RING_REACH, "ring");

        // A pipe: starts at its back, falls straight down on its mark, never jumps about
        double[] from = {0, 9, 0}, to = {30, -4, 12}, p = new double[3], q = new double[3];
        Giant.pipe(from, to, Giant.PIPE_HIGH, 0, p);
        Check.that(Math.abs(p[0]) + Math.abs(p[1] - 9) + Math.abs(p[2]) < 1e-9, "leaves its back");
        for (double t = 0.5; t <= Giant.PIPE_FLIES; t += 0.5) {
            Giant.pipe(from, to, Giant.PIPE_HIGH, t, q);
            Check.that(Math.abs(q[0] - p[0]) + Math.abs(q[1] - p[1]) + Math.abs(q[2] - p[2]) < 3.5, "no jumps at " + t);
            if (t > Giant.PIPE_FLIES - Giant.PIPE_FALLS) Check.that(q[0] == to[0] && q[2] == to[2] && q[1] <= p[1], "straight down");
            System.arraycopy(q, 0, p, 0, 3);
        }
        Check.near(-4, p[1], 1e-9, "on the mark");
    }

    /** Where the Mother Seams lie, and their halls. */
    static void seams() {
        for (long seed : new long[] {1, -77, 123456789L}) {
            int none = 0;
            for (int x = -4; x < 4; x++) {
                for (int z = -4; z < 4; z++) {
                    Seams.Place a = Seams.at(seed, x, z, 0, 0, 0), b = Seams.at(seed, x, z, 1, 0, 0);
                    if (a == null || b == null) {
                        none++;
                        continue;
                    }
                    Check.that(Seams.square(a.x()) == x && Seams.square(a.z()) == z && Math.hypot(a.x(), a.z()) >= Seams.CALM, "in its square, and far off");
                    Check.equal(a, Seams.at(seed, x, z, 0, 0, 0), "always the same");
                    Check.that(Math.hypot(a.x() - b.x(), a.z() - b.z()) > 1, "the next one is elsewhere");
                }
            }
            Check.equal(0, none, "one in each square, those round the start too");
        }
        int opened = 0;
        for (long seed = 0; seed < 12; seed++) {
            Seams hall = new Seams(seed);
            int[] n = new int[4];
            for (int x = -Seams.REACH; x <= Seams.REACH; x++) {
                for (int z = -Seams.REACH; z <= Seams.REACH; z++) {
                    double inner = hall.roof(x, z, 0), outer = hall.roof(x, z, 2);
                    for (int y = -Seams.FLOOR - 1; y <= Seams.HIGH + 3; y++) n[Seams.part(y, inner, outer).ordinal()]++;
                }
            }
            opened = n[Seams.Part.OPEN.ordinal()];
            Check.that(opened > 35_000 && opened < 75_000, "room in the hall: " + opened);
            Check.that(hall.part(0, 13, 6) == Seams.Part.OPEN && hall.part(0, -1, 0) == Seams.Part.GROUND && hall.part(Seams.REACH, 0, Seams.REACH) == Seams.Part.KEEP, "a giant can stand up in it");
            for (int k = 0; k < 360; k++) {
                int x = (int) Math.round(Math.cos(k) * (Seams.REACH + 1)), z = (int) Math.round(Math.sin(k) * (Seams.REACH + 1));
                Check.equal(Seams.Part.KEEP, hall.part(x, 1, z), "nothing beyond its reach");
            }
            List<int[]> geodes = hall.geodes(seed);
            Check.that(geodes.size() >= 27 && geodes.size() <= 42, "geodes: " + geodes.size());
            for (int[] g : geodes) {
                Check.that(hall.part(g[0], 0, g[1]) == Seams.Part.OPEN && hall.part(g[0], -1, g[1]) == Seams.Part.GROUND, "on the floor");
                // Those of one hall are one field, the seam and the other halls are none of theirs
                Check.that(Math.hypot(g[0], g[1]) >= 27, "apart from the seam");
                for (int[] o : geodes) {
                    double d = Math.hypot(g[0] - o[0], g[1] - o[1]);
                    Check.that(g == o || d >= Seams.APART - 1e-9 && (d < 2 * Seams.SIDE || d > 27), "halls are apart: " + d);
                }
            }
        }
        System.out.println("      a hall has " + opened + " open blocks");
        // Nobody can stand in a hall while it is dug, and all of it, with its walls, is looked at before
        for (long seed = 0; seed < 4; seed++) {
            Seams hall = new Seams(seed);
            for (int x = -Seams.REACH - 30; x <= Seams.REACH + 30; x++) {
                for (int z = -Seams.REACH - 30; z <= Seams.REACH + 30; z++) {
                    if (hall.roof(x, z, 2 + Dig.ROUND) < 0) continue;
                    Check.that(Math.max(Math.abs(x), Math.abs(z)) <= Seams.REACH && Math.hypot(x, z) < Dig.GOES_ON, "what is looked at lies in the square, and nobody is near it");
                }
            }
        }
    }

    /** How a hall is dug: nothing is touched before all of it is looked at, or while somebody is about. */
    static void dig() {
        double far = 1e9;
        // Nobody there: looks at every column once, then digs every column once
        Dig d = new Dig();
        int[] looked = new int[Dig.ALL], dug = new int[Dig.ALL];
        int ticks = 0;
        for (Dig.Now now; (now = d.now(far)) != Dig.Now.FURNISH; ticks++) {
            Check.that(now == Dig.Now.LOOK || now == Dig.Now.DIG, "goes on");
            for (int n = d.columns(); n > 0; n--, d.done()) (now == Dig.Now.LOOK ? looked : dug)[(d.z() + Seams.REACH) * Dig.SIDE + d.x() + Seams.REACH]++;
        }
        for (int i = 0; i < Dig.ALL; i++) Check.that(looked[i] == 1 && dug[i] == 1, "each column once");
        Check.that(ticks < 130, "done in time: " + ticks);
        // From where it begins somebody has to run so fast to see it: five blocks and a half a second is a runner
        double left = (Dig.COMES - Dig.BEGINS) / 5.6 * 20 - ticks - 60;
        Check.that(left > 300, "a runner sees nothing of it, and the land has some time to load: " + left);
        // Somebody's things in the last column of all: not one block has been touched
        d = new Dig();
        while (d.now(far) == Dig.Now.LOOK) {
            for (int n = d.columns(); n > 0; n--, d.done()) if (d.x() == Seams.REACH && d.z() == Seams.REACH) d.sees(Dig.Sign.HOME);
        }
        Check.equal(Dig.Now.LEAVE, d.now(far), "a home in the last column");
        Check.that(d.home(), "a home");
        // A few stones are left of something; a row of them is a house
        d = new Dig();
        for (int i = 0; i < Dig.ENOUGH - 1; i++) d.sees(Dig.Sign.BUILT);
        for (int i = 0; i < 9999; i++) d.sees(Dig.Sign.LAND);
        Check.equal(Dig.Now.LOOK, d.now(far), "ruins");
        d.sees(Dig.Sign.BUILT);
        Check.equal(Dig.Now.LEAVE, d.now(far), "a house");
        // Somebody comes while it digs: it stops at once, and when they have gone looks at all of it again before it goes on
        d = new Dig();
        while (d.now(far) != Dig.Now.DIG) for (int n = d.columns(); n > 0; n--) d.done();
        for (int n = d.columns(); n > 0; n--) d.done();
        Check.equal(Dig.Now.DIG, d.now(Dig.GOES_ON + 1), "on the way, not there");
        Check.equal(Dig.Now.WAIT, d.now(Dig.GOES_ON - 1), "there");
        Check.equal(Dig.Now.WAIT, d.now(Dig.BEGINS - 1), "still near");
        Check.that(d.now(Dig.BEGINS + 1) == Dig.Now.LOOK && d.first(), "looks at all of it again");
        for (int n = d.columns(); n > 0; n--, d.done()) if (n == 1) d.sees(Dig.Sign.HOME);
        Check.equal(Dig.Now.LEAVE, d.now(far), "they have built there meanwhile");
        // Somebody who stays
        d = new Dig();
        int waits = 0;
        while (d.now(50) == Dig.Now.WAIT) waits++;
        Check.equal(Dig.PATIENCE, waits, "their land, then");
    }

    // ------------------------------------------------------------------ the Stone Guard

    private static String up(int[] teams, boolean[] monoliths, int most) {
        StringBuilder out = new StringBuilder();
        for (boolean b : Watch.up(teams, monoliths, most)) out.append(b ? '1' : '0');
        return out.toString();
    }

    static void guards() {
        Check.that(Watch.Order.STAY.next(false) == Watch.Order.FOLLOW && Watch.Order.FOLLOW.next(false) == Watch.Order.STAY
                && Watch.Order.FOLLOW.next(true) == Watch.Order.PATROL && Watch.Order.PATROL.next(true) == Watch.Order.STAY, "a hand on it: the next order, a patrol only if it has a way");
        Check.that(Watch.Order.of(-3) == Watch.Order.STAY && Watch.Order.of(99) == Watch.Order.STAY && Watch.Order.of(2) == Watch.Order.PATROL, "whatever was saved");
        // The limit: twelve rams, or four monoliths, or some of both
        int have = 0, n = 0;
        while (Watch.fits(have, true, 12)) {
            have += Watch.weight(true);
            n++;
        }
        Check.that(n == 4 && !Watch.fits(have, false, 12) && Watch.fits(11, false, 12) && !Watch.fits(10, true, 12) && !Watch.fits(0, false, 0), "limit");
        // Two teams that become one: those that were woken first stay up, the others rest, and come back when one falls
        boolean[] kinds = {true, true, false, true, true, false, false, true};
        int[] two = {1, 1, 1, 2, 2, 2, 1, 2}, one = new int[8];
        Check.equal("11111111", up(two, kinds, 12), "each team within its limit");
        Check.equal("11110100", up(one, kinds, 11), "together too many, and a small one still fits");
        Check.equal("11110110", up(one, kinds, 12), "together too many");
        Check.equal("00000000", up(two, kinds, 0), "none allowed");
        for (int most = 0; most < 30; most++) {
            boolean[] up = Watch.up(one, kinds, most);
            int sum = 0;
            for (int i = 0; i < up.length; i++) if (up[i]) sum += Watch.weight(kinds[i]);
            Check.that(sum <= most && (most < 18 || sum == 18), "never more than it may: " + sum + " of " + most);
        }
        // Whom it goes for, and that it lets go later than it begins
        Check.that(Watch.goes(20, 20, false) && !Watch.goes(20, 30, false) && Watch.goes(20, 30, true) && !Watch.goes(10, 40, true), "not led away from its post");
        Check.that(Watch.score(10, 5, true) < Watch.score(8, 5, false) && Watch.score(10, 5, true) > Watch.score(4, 5, false), "stays with the one it is at, unless somebody is much nearer");
        // Places: nobody on top of anybody else
        for (int i = 0; i < 40; i++) {
            for (int k = 0; k < i; k++) {
                double[] a = Watch.place(i, 2.5), b = Watch.place(k, 2.5);
                Check.that(Math.hypot(a[0] - b[0], a[1] - b[1]) > 2.4, "room for each: " + i + ", " + k);
            }
        }
        // There and back along a line, round and round in a ring, every point each time
        List<double[]> line = List.of(new double[] {0, 0}, new double[] {60, 0}, new double[] {120, 10}), ring = List.of(new double[] {0, 0}, new double[] {60, 0}, new double[] {60, 60}, new double[] {5, 12});
        Check.that(!Watch.loops(line) && Watch.loops(ring), "line and ring");
        int[] at = {0, 1};
        StringBuilder walk = new StringBuilder("0");
        for (int i = 0; i < 8; i++) walk.append((at = Watch.next(at[0], at[1], line))[0]);
        Check.equal("012101210", walk.toString(), "there and back");
        at = new int[] {0, 1};
        walk = new StringBuilder("0");
        for (int i = 0; i < 8; i++) walk.append((at = Watch.next(at[0], at[1], ring))[0]);
        Check.equal("012301230", walk.toString(), "round and round");
        Check.near(5, Watch.off(30, 5, line.get(0), line.get(1)), 1e-9, "beside its way");
        Check.near(5, Watch.off(63, 4, line.get(0), line.get(1)), 1e-9, "past its end");
        Check.near(5, Watch.off(3, 4, line.get(0), line.get(0)), 1e-9, "a way of one point");
    }
}
