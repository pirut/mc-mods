package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.book.GearBook;
import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.core.gear.Blips;
import io.github.pirut.clamorworks.core.gear.Drive;
import io.github.pirut.clamorworks.core.gear.Ear;
import io.github.pirut.clamorworks.core.gear.Flight;
import io.github.pirut.clamorworks.core.gear.Floor;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.core.gear.Hull;
import io.github.pirut.clamorworks.core.gear.Leash;
import io.github.pirut.clamorworks.core.gear.Legs;
import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.gear.PlugGrid;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.core.gear.Suit;
import io.github.pirut.clamorworks.core.gear.Trigger;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Guns, plugs, vehicles and their recipes. */
final class GearChecks {
    static void guns() {
        Set<String> items = Set.of(new GearBook().items().trim().split("\\s+"));
        for (Gun g : Gun.values()) {
            Check.that(Gun.byId(g.id) == g && items.contains(g.id), "gun " + g.id);
            for (Gun.Load l : g.loads) {
                Check.that(g.load(l.item()) == l && l.shots() > 0 && l.damage() > 0 && l.pellets() > 0, g.id + " with " + l.item());
                Check.that(items.contains(l.item()) || Set.of("bolt_clip", "hard_clip", "diamond_clip", "netherite_clip").contains(l.item()), "ammo " + l.item());
            }
            Check.that(g.load("teapot") == null, "no teapots");
            // Dearer clips of the same kind never do less
            for (int i = 1; i < g.loads.size(); i++) {
                Gun.Load a = g.loads.get(i - 1), b = g.loads.get(i);
                Check.that(!a.item().equals(b.item()), "twice " + b.item());
                if (a.shots() == b.shots() && a.pellets() == b.pellets()) Check.that(b.damage() > a.damage() && b.pierce() >= a.pierce(), b.item() + " beats " + a.item());
            }
            Check.near(1, g.atDistance(0), 1e-9, "full force up close");
            double last = 1;
            for (double d = 0; d <= g.range; d += 0.5) {
                Check.that(g.atDistance(d) <= last + 1e-9 && g.atDistance(d) > 0.3, g.id + " weakens with distance");
                last = g.atDistance(d);
            }
        }
        // A blast covers its circle: the first pellet true, all inside, both sides about equal
        double[] out = new double[2];
        for (double roll = 0; roll < 1; roll += 0.05) {
            int left = 0;
            for (int i = 0; i < 10; i++) {
                Gun.stray(i, 10, 6.5, roll, out);
                Check.that(Math.hypot(out[0], out[1]) <= 6.5 + 1e-9, "pellet inside");
                if (i == 0) Check.that(out[0] == 0 && out[1] == 0, "the first is true");
                if (out[0] < 0) left++;
            }
            Check.that(left >= 2 && left <= 7, "both sides: " + left);
            Gun.stray(0, 1, 1.1, roll, out);
            Check.that(Math.hypot(out[0], out[1]) <= 1.1 + 1e-9, "bolt inside");
        }

        // The pace: what was asked for, no more, whatever the messages do
        for (double rate : new double[]{1, 1.25, 1.9}) {
            Trigger t = new Trigger();
            int shots = 0;
            for (int i = 0; i < 600; i++) {
                if (i % 10 == 0) t.press();
                shots += t.tick(3, rate);
            }
            Check.near(600 / 3.0 * rate, shots, 3, "shots in half a minute at " + rate);
        }
        Trigger t = new Trigger();
        t.press();
        t.release();
        Check.equal(1, t.tick(13, 1), "a tap fires once");
        int more = 0;
        for (int i = 0; i < 40; i++) more += t.tick(13, 1);
        Check.equal(0, more, "and only once");
        // Tapping as fast as one can is no faster than holding
        int taps = 0;
        t = new Trigger();
        for (int i = 0; i < 260; i++) {
            t.press();
            t.release();
            taps += t.tick(13, 1);
        }
        Check.that(taps <= 21, "no faster by tapping: " + taps);
        t = new Trigger();
        t.press();
        int n = 0;
        for (int i = 0; i < 300; i++) n += t.tick(3, 1);
        Check.that(n <= Trigger.STALE / 3 + 2, "a lost release ends by itself: " + n);
    }

    /** What a walker takes for a floor, and how far a driver is believed. */
    static void ground() {
        // Ground with its top at 64; then things on it, each given as {from, to} in blocks, both filled
        Check.near(64, Floor.find(column(), 64.85, 3), 1e-9, "kneeling on flat land");
        Check.near(64, Floor.find(column(67, 67), 64.85, 3), 1e-9, "a roof right over a kneeling one is no floor");
        Check.near(64, Floor.find(column(72, 90), 68.8, 3), 1e-9, "nor one over a standing one, however thick");
        Check.near(67, Floor.find(column(64, 66), 68.8, 3), 1e-9, "a wall lower than the cabin");
        Check.near(80, Floor.find(column(64, 79), 68.8, 3), 1e-9, "a hill higher than it: over it");
        Check.near(74, Floor.find(column(70, 73), 68.8, 3), 1e-9, "a tree that only its head runs into: over it");
        Check.near(74, Floor.find(column(64, 66, 69, 69, 72, 73), 68.8, 3), 1e-9, "two blocks between two floors are no room for three");
        Check.near(70, Floor.find(column(64, 66, 69, 69, 73, 80), 68.8, 3), 1e-9, "three are");
        Check.that(Double.isNaN(Floor.find(column(64, 200), 68.8, 3)), "a wall without an end");
        Check.that(Double.isNaN(Floor.find(y -> -1, 68.8, 3)), "nothing below");
        Check.near(64.5, Floor.find(y -> y < 64 ? 1 : y == 64 ? 0.5 : -1, 68.8, 1), 1e-9, "a slab");

        // Blocks a second: 12. Believed: that, half a second too early or late, three seconds at once after a stutter
        for (double top : new double[]{12.4, 5.4, 4.8}) {
            Leash honest = new Leash();
            Random r = new Random(7);
            double owed = 0;
            for (int s = 0; s < 2000; s++) {
                owed += top;
                // The line holds some of it back, and sends it later
                double goes = r.nextInt(12) == 0 ? 0 : owed > top * 2 ? owed : Math.min(owed, top * (0.8 + r.nextDouble() * 0.6));
                owed -= goes;
                if (owed > top * 2) goes += owed - top * 2;
                owed = Math.min(owed, top * 2);
                Check.that(honest.passes(1, goes, top), "an honest driver is believed: " + goes + " of " + top);
            }
            // One that is half as fast again gets no farther than a good fifth more, whatever second it is
            Leash not = new Leash();
            double far = 0;
            int caught = 0;
            for (int s = 0; s < 600; s++) {
                if (not.passes(1, top * 1.5, top)) far += top * 1.5;
                else caught++;
            }
            Check.that(caught > 90 && far < 600 * top * Leash.SLACK + top * 5, "a fast one is held back: " + caught + " times, " + far / (600 * top));
            Check.that(!new Leash().passes(1, top * 5, top), "a leap is not believed at all");
        }
    }

    /** The echo plug-in: groups as one would tell them. */
    static void ear() {
        Ear ear = new Ear();
        Check.that(ear.groups().isEmpty(), "silence");
        Random r = new Random(11);
        // Two columns and a few loose ones, whichever way, and wherever the circle is cut
        for (int turn = 0; turn < 360; turn += 5) {
            double a = Math.toRadians(turn), b = Math.toRadians(turn + 130);
            ear.clear();
            for (int i = 0; i < 90; i++) ear.add(Math.sin(a) * 110 + r.nextGaussian() * 6, Math.cos(a) * 110 + r.nextGaussian() * 6, 1);
            for (int i = 0; i < 20; i++) ear.add(Math.sin(b) * 55 + r.nextGaussian() * 3, Math.cos(b) * 55 + r.nextGaussian() * 3, 1);
            ear.add(Math.sin(b + 2) * 90, Math.cos(b + 2) * 90, 2);
            ear.add(5, 5, 30);
            ear.add(300, 0, 30);
            java.util.List<Ear.Group> g = ear.groups();
            Check.equal(2, g.size(), "two groups at " + turn);
            Check.that(g.get(0).size() >= 88 && g.get(1).size() >= 19, "nobody lost at " + turn);
            Check.near(0, Math.hypot(g.get(0).x() - Math.sin(a) * 110, g.get(0).z() - Math.cos(a) * 110), 4, "where the large one is");
            Check.near(55, g.get(1).far(), 4, "how far the small one is");
        }
        // Skarn on all sides: only so many marks
        ear.clear();
        for (int i = 0; i < 2000; i++) ear.add(r.nextDouble() * 300 - 150, r.nextDouble() * 300 - 150, 1);
        Check.that(ear.groups().size() <= Ear.MOST, "no more than one can read");
    }

    /** Ground up to 64, and blocks from..to on top of it. */
    private static Floor.Column column(int... fromTo) {
        return y -> {
            if (y < 64) return 1;
            for (int i = 0; i < fromTo.length; i += 2) if (y >= fromTo[i] && y <= fromTo[i + 1]) return 1;
            return -1;
        };
    }

    static void blasts() {
        Check.near(1, Blast.falloff(0, 4), 1e-9, "middle");
        Check.near(0.3, Blast.falloff(3.99999, 4), 1e-3, "rim");
        Check.equal(0.0, Blast.falloff(4, 4), "outside");
        // The big one: chippers of every grade fall out to its rim (the toughest has 23.4), a young monolith (300) hardly survives it and an old one does;
        // whoever stands right on it is dead without armour, and nobody is hurt as far off as it kills
        double ember = Gun.LAUNCHER.load("ember_shell").damage();
        Check.that(ember * 0.3 > 23.4 && ember > 300 * 0.7 && ember < 1000 * 0.5, "ember shell " + ember);
        Check.that(Blast.SELF > 20 && Blast.SELF * Blast.falloff(Blast.SELF_REACH * 0.9, Blast.SELF_REACH) < 20 && Blast.SELF_REACH < 9, "it can hurt who fires it");
        // What lob() promises is where it comes down
        Random r = new Random(3);
        for (int k = 0; k < 200; k++) {
            double dx = r.nextDouble() * 60 - 30, dy = r.nextDouble() * 20 - 10, dz = r.nextDouble() * 60 - 30;
            int ticks = 10 + r.nextInt(50);
            double[] v = Blast.lob(dx, dy, dz, ticks);
            double x = 0, y = 0, z = 0, vx = v[0], vy = v[1], vz = v[2];
            for (int i = 0; i < ticks; i++) {
                x += vx;
                y += vy;
                z += vz;
                vx *= Blast.DRAG;
                vy = vy * Blast.DRAG - Blast.GRAVITY;
                vz *= Blast.DRAG;
            }
            Check.near(dx, x, 1e-6, "lob x");
            Check.near(dy, y, 1e-6, "lob y");
            Check.near(dz, z, 1e-6, "lob z");
        }
        for (double d = 20; d < 400; d += 10) {
            Check.that(Blast.flight(d) > 0 && Blast.elevation(d) >= 30 && Blast.elevation(d) <= 76, "long shot of " + d);
            Check.near(0, Blast.rise(d, 0), 1e-9, "starts on the line");
            Check.near(0, Blast.rise(d, 1), 1e-9, "ends on the line");
        }
    }

    static void plugs() {
        for (Plug p : Plug.values()) Check.that(Plug.byId(p.id) == p && p.w > 0 && p.h > 0, "plug " + p);
        for (PlugGrid.Piece piece : PlugGrid.Piece.values()) {
            for (int t = 1; t < 4; t++) {
                Check.that(PlugGrid.width(piece, t) * PlugGrid.height(piece, t) > PlugGrid.width(piece, t - 1) * PlugGrid.height(piece, t - 1), piece + " grows");
                // So that moving up a material never leaves a plug without room
                Check.that(PlugGrid.width(piece, t) >= PlugGrid.width(piece, t - 1) && PlugGrid.height(piece, t) >= PlugGrid.height(piece, t - 1), piece + " only grows");
            }
        }
        // Leather, chain, iron, gold, diamond, netherite as the game has them
        int[][] vanilla = {{3, 0, 0}, {5, 0, 0}, {6, 0, 1}, {5, 0, 0}, {8, 2, 2}, {8, 3, 3}};
        for (int[] v : vanilla) Check.equal(v[2], PlugGrid.tier(v[0], v[1]), "tier of armour " + v[0]);

        Random r = new Random(5);
        for (int k = 0; k < 300; k++) {
            int w = 2 + r.nextInt(6), h = 2 + r.nextInt(4);
            PlugGrid g = PlugGrid.EMPTY;
            boolean[][] used = new boolean[w][h];
            for (int i = 0; i < 30; i++) {
                Plug p = Plug.values()[r.nextInt(Plug.values().length)];
                int x = r.nextInt(w + 1) - 1, y = r.nextInt(h + 1) - 1;
                boolean free = x >= 0 && y >= 0 && x + p.w <= w && y + p.h <= h;
                if (free) for (int a = x; a < x + p.w; a++) for (int b = y; b < y + p.h; b++) free &= !used[a][b];
                PlugGrid next = g.with(p, x, y, w, h);
                Check.that(free == (next != null), "room as counted by hand");
                if (next == null) continue;
                g = next;
                for (int a = x; a < x + p.w; a++) for (int b = y; b < y + p.h; b++) used[a][b] = true;
            }
            for (int a = 0; a < w; a++) for (int b = 0; b < h; b++) Check.that(used[a][b] == g.at(a, b) >= 0, "cells know who covers them");
            for (int i = 0; i < g.spots().size(); i++) if (r.nextBoolean()) g = g.flip(i);
            Check.equal(g, PlugGrid.read(g.write()), "saved and read");
            int[] room = g.room(Plug.CELL, w, h);
            Check.that((room == null) == allUsed(used), "room for one more");
            if (!g.isEmpty()) Check.equal(g.spots().size() - 1, g.without(0).spots().size(), "taken out");
        }
        Check.equal(PlugGrid.EMPTY, PlugGrid.read("teapot:0:0:1 plug_cell:x:0:1 plug_cell:-1:0:1 "), "nonsense is left out");
        Check.equal(1, PlugGrid.read("plug_cell:0:0:1 plug_big_cell:0:0:1").spots().size(), "no overlaps from a save");
        Check.that(!PlugGrid.EMPTY.with(Plug.CELL, 0, 0, 2, 2).flip(0).spots().get(0).plug().hasSwitch() && PlugGrid.EMPTY.with(Plug.CELL, 0, 0, 2, 2).flip(0).spots().get(0).on(), "cells stay on");
    }

    private static boolean allUsed(boolean[][] used) {
        for (boolean[] col : used) for (boolean b : col) if (!b) return false;
        return true;
    }

    static void suit() {
        Suit s = new Suit();
        s.add(PlugGrid.read("plug_big_cell:0:0:1 plug_shield:2:0:1 plug_sun:0:2:1 plug_runner:4:0:0"));
        Check.equal(0, s.count(Plug.RUNNER), "off is off");
        Check.equal(Plug.BIG_CELL_HOLDS, s.holds(), "holds");
        for (int i = 0; i < 20000; i++) s.tick(0, true);
        Check.near(Plug.SHIELD_HOLDS, s.shield, 1e-6, "shield full");
        Check.near(Plug.BIG_CELL_HOLDS, s.charge, 1e-6, "charge full");
        Check.equal(0.0, s.take(5), "swallowed");
        Check.near(Plug.SHIELD_HOLDS - 5, s.shield, 1e-9, "and paid for");
        Check.equal(0.0, s.take(4), "the same blow again");
        Check.near(Plug.SHIELD_HOLDS - 5, s.shield, 1e-9, "costs nothing");
        for (int i = 0; i < 11; i++) s.tick(0, false);
        Check.near(3, s.take(Plug.SHIELD_HOLDS - 5 + 3), 1e-9, "what is left over gets through");
        Check.near(0, s.shield, 1e-9, "shield gone");
        double charge = s.charge;
        for (int i = 0; i < Plug.SHIELD_WAITS - 1; i++) s.tick(0, false);
        Check.near(0, s.shield, 1e-9, "waits");
        for (int i = 0; i < 2000; i++) s.tick(0, false);
        Check.near(Plug.SHIELD_HOLDS, s.shield, 1e-6, "grows back");
        Check.near(Plug.SHIELD_HOLDS * Plug.SHIELD_COSTS, charge - s.charge, 1e-6, "for its price");
        Check.that(!s.spend(s.charge + 1) && s.spend(1), "spend what is there");
        Suit bare = new Suit();
        Check.equal(7.0, bare.take(7), "no shield, no help");
        bare.gain(50);
        Check.equal(0.0, bare.charge, "nowhere to keep it");
        Check.that(bare.pace() == 0 && bare.loud() == 1 && !bare.any(), "plain armour does nothing");
    }

    /** The Skyship: slow to go and slow to stop, and the same picture of it on every side. */
    static void flying() {
        Flight f = new Flight();
        double x = 0, y = 0, z = 0, yaw = 0, before = 0, jerk = 0;
        int to90 = 0;
        for (int i = 0; i < 900; i++) {
            f.tick(0, 1, 0, 0, true);
            jerk = Math.max(jerk, Math.abs(f.speed - before));
            before = f.speed;
            if (f.speed < Flight.TOP * 0.9) to90 = i;
            Check.that(f.speed <= Flight.TOP + 1e-9, "never faster than it can");
            Check.near(0, f.moveX, 1e-9, "straight on");
            Check.equal(0.0, f.moveY, "level");
        }
        Check.that(to90 > 80 && to90 < 180, "it takes its time to get going: " + to90);
        Check.that(jerk < 0.0095, "no jolts: " + jerk);
        Check.near(Flight.TOP, f.speed, 0.005, "and gets there");
        // The pilot lets go: it runs on, and comes to rest
        int ticks = 0;
        while (f.speed > 0 && ticks < 3000) {
            f.tick(0, 0, 0, 0, true);
            z += f.moveZ;
            ticks++;
        }
        Check.that(z > 15 && z < 45 && ticks < 400, "runs on for " + z + " blocks, " + ticks + " ticks");
        for (int i = 0; i < 900; i++) f.tick(0, 1, 0, 0, true);
        z = 0;
        ticks = 0;
        while (f.speed > 0 && ticks < 3000) {
            f.tick(0, -1, 0, 0, true);
            z += f.moveZ;
            ticks++;
        }
        Check.that(z > 8 && z < 25, "backs its propeller and stops in " + z + " blocks, " + ticks + " ticks");

        // Up, and then no more: it rises on a little
        f.stop();
        ticks = 0;
        while (f.rise < Flight.CLIMB * 0.9 && ticks < 500) {
            f.tick(0, 0, 0, 1, true);
            ticks++;
        }
        Check.that(ticks > 30 && ticks < 90, "rises after " + ticks + " ticks");
        while (f.rise > 0 && ticks < 2000) {
            f.tick(0, 0, 0, 0, true);
            y += f.moveY;
            ticks++;
        }
        Check.that(y > 1.5 && y < 5, "and " + y + " blocks on");
        for (int i = 0; i < 400; i++) f.tick(0, 0, 0, -1, true);
        Check.near(-Flight.DIVE, f.rise, 1e-3, "comes down");

        // No fire: no thrust, no help from the key, and slowly down
        f.stop();
        for (int i = 0; i < 400; i++) {
            f.tick(0, 1, 0, 1, false);
            Check.that(f.speed == 0 && f.rise <= 0 && f.rise >= -Flight.FALLS - 1e-9, "sinks without a fire");
        }
        Check.near(-Flight.FALLS, f.rise, 1e-3, "as slowly as it should");

        // Full rudder at full speed closes a circle to the right, and the ship goes aslant in it but never faster
        f.stop();
        for (int i = 0; i < 900; i++) f.tick(0, 1, 0, 0, true);
        double minX = 0, maxX = 0, slip = 0;
        x = z = 0;
        ticks = 0;
        while (yaw < 360 && ticks < 3000) {
            f.tick(yaw, 1, 1, 0, true);
            yaw += f.turned;
            x += f.moveX;
            z += f.moveZ;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            slip = Math.max(slip, Math.abs(f.drift));
            Check.that(Math.hypot(f.moveX, f.moveZ) <= Flight.TOP + 1e-9, "never faster in a turn");
            ticks++;
        }
        Check.that(maxX < 2 && minX < -25 && minX > -50, "a circle to the right (-x) of " + minX + " blocks");
        Check.that(slip > 0.05 && slip < 0.35, "it slips outwards: " + slip);
        System.out.printf("      a skyship's full circle: %.0f blocks across in %.0f s, top speed %.0f blocks/s%n", -minX, ticks / 20.0, Flight.TOP * 20);

        // Another takes the wheel: it goes on as it went
        Random r = new Random(5);
        for (int k = 0; k < 300; k++) {
            Flight a = new Flight(), b = new Flight();
            double at = r.nextDouble() * 720 - 360;
            int th = r.nextInt(3) - 1, tu = r.nextInt(3) - 1, li = r.nextInt(3) - 1;
            for (int i = 0; i < 20 + r.nextInt(200); i++) {
                a.tick(at, th, tu, li, true);
                at += a.turned;
            }
            b.follow(a.moveX, a.moveY, a.moveZ, at, a.turned);
            Check.near(a.speed, b.speed, 1e-6, "speed is taken over");
            Check.near(a.drift, b.drift, 1e-6, "drift");
            Check.near(a.rise, b.rise, 1e-9, "rise");
            a.tick(at, th, tu, li, true);
            b.tick(at, th, tu, li, true);
            Check.near(a.moveX, b.moveX, 1e-6, "and goes on the same way");
            Check.near(a.moveZ, b.moveZ, 1e-6, "and goes on the same way");
        }
        f.follow(Double.NaN, Double.NaN, Double.NaN, 0, Double.NaN);
        Check.that(f.speed == 0 && f.rise == 0 && f.turned == 0, "nonsense is nothing");

        // It leans into turns, smoothly, and back
        Flight.Lean l = new Flight.Lean();
        double was = 0, most = 0, quick = 0;
        for (int i = 0; i < 300; i++) {
            l.tick(Flight.TOP, 0, Flight.TURN);
            quick = Math.max(quick, Math.abs(l.bank - was));
            was = l.bank;
            most = Math.max(most, was);
        }
        Check.near(Flight.BANK, l.bank, 0.3, "leans to the right in a turn to the right");
        Check.that(most <= Flight.BANK * 1.2 + 1e-9 && quick < 0.6, "never far over: " + most + ", nor at a jerk: " + quick);
        for (int i = 0; i < 600; i++) l.tick(0, 0, 0);
        Check.near(0, l.bank, 0.05, "and comes upright");
        Check.near(0, l.nose, 0.05, "and level");
        for (int i = 0; i < 300; i++) l.tick(0, Flight.CLIMB, 0);
        Check.that(l.nose > 4 && l.nose <= Flight.NOSE, "nose up when it rises: " + l.nose);

        double[] p = {1, 1.5, 0};
        Flight.Lean.hang(p, 10, 0, 1.5);
        Check.that(p[1] < 1.5 && p[0] > 0.9, "right side down");
        p = new double[]{0, 1.5, -4};
        Flight.Lean.hang(p, 0, 5, 1.5);
        Check.that(p[1] > 1.5 && p[2] < -3.9, "nose up");
        for (int k = 0; k < 200; k++) {
            double[] q = {r.nextDouble() * 6 - 3, r.nextDouble() * 9, r.nextDouble() * 12 - 6}, o = q.clone();
            Flight.Lean.hang(q, r.nextDouble() * 28 - 14, r.nextDouble() * 16 - 8, 1.5);
            Check.near(o[0] * o[0] + (o[1] - 1.5) * (o[1] - 1.5) + o[2] * o[2], q[0] * q[0] + (q[1] - 1.5) * (q[1] - 1.5) + q[2] * q[2], 1e-9, "nothing is stretched");
        }
    }

    /** The Skyship between things: nothing solid ever gets into it, it lands, slides along walls, and gets out of what was built into it. */
    static void hull() {
        // Solid below 64, a wall from x = 20 on, and a box
        Hull.Room land = (x0, y0, z0, x1, y1, z1) -> y0 >= 64 && x1 <= 20 && !(x1 > -40 && x0 < -30 && z1 > -5 && z0 < 5 && y0 < 90);
        Hull h = new Hull();
        Flight f = new Flight();
        double[] at = {0, 80, 0, 30};
        int ticks = 0;
        do {
            f.tick(at[3], 0, 0, -Flight.SETTLES / Flight.DIVE, true);
            h.go(f, land, at[0], at[1], at[2], at[3], f.moveY);
            at[1] += h.dy;
            ticks++;
        } while ((h.dx != 0 || h.dy != 0 || h.dz != 0 || h.turned != 0) && ticks < 2000);
        Check.that(ticks > 120 && ticks < 400, "settles on the ground and rests, after " + ticks + " ticks");
        Check.near(64, at[1], 0.06, "with its keel on it");
        Check.that(Hull.fits(land, at[0], at[1], at[2], at[3]), "and nothing in it");
        // Off again
        for (int i = 0; i < 100; i++) sail(f, h, land, at, 0, 0, 1);
        Check.that(at[1] > 74, "and up again");

        // Straight at the wall (yaw -90 looks along +x): it stops in front of it, hard the first time
        at = new double[]{-20, 80, 0, -90};
        f.stop();
        int bumps = 0;
        for (int i = 0; i < 600; i++) if (sail(f, h, land, at, 1, 0, 0)) bumps++;
        Check.that(at[0] > 13 && at[0] < 15 && bumps >= 1 && bumps < 4, "stops at a wall: " + at[0] + ", " + bumps + " bumps");
        // And aslant: along it
        at = new double[]{-20, 80, 0, -45};
        f.stop();
        for (int i = 0; i < 900; i++) sail(f, h, land, at, 1, 0, 0);
        Check.that(at[2] > 100, "slides along it: " + at[2]);

        // Somebody has built into it: it still gets away, and is whole from then on
        at = new double[]{-33, 70, 0, 180};
        f.stop();
        Check.that(!Hull.fits(land, at[0], at[1], at[2], at[3]), "something is in it");
        for (int i = 0; i < 300; i++) sail(f, h, land, at, 1, 0, 0);
        Check.that(at[2] < -20 && Hull.fits(land, at[0], at[1], at[2], at[3]), "out of it: " + at[2]);

        // Among pillars, beams and hills, with a hand on the wheel that knows no better
        Random r = new Random(9);
        int held = 0;
        double went = 0;
        for (int k = 0; k < 14; k++) {
            long seed = r.nextLong();
            Hull.Room maze = (x0, y0, z0, x1, y1, z1) -> {
                for (int x = (int) Math.floor(x0); x < x1; x++) for (int z = (int) Math.floor(z0); z < z1; z++) for (int y = (int) Math.floor(y0); y < y1; y++) if (solid(seed, x, y, z)) return false;
                return true;
            };
            at = new double[]{0, 100, 0, r.nextInt(360)};
            f.stop();
            for (int i = 0; i < 20 && !Hull.fits(maze, at[0], at[1], at[2], at[3]); i++) at[1] += 9;
            if (!Hull.fits(maze, at[0], at[1], at[2], at[3])) continue;
            int th = 1, tu = 0, li = 0;
            for (int i = 0; i < 1500; i++) {
                if (r.nextInt(40) == 0) {
                    th = r.nextInt(4) == 0 ? -1 : 1;
                    tu = r.nextInt(3) - 1;
                    li = r.nextInt(3) - 1;
                }
                double x = at[0], z = at[2];
                if (sail(f, h, maze, at, th, tu, li)) held++;
                went += Math.hypot(at[0] - x, at[2] - z);
                Check.that(Hull.fits(maze, at[0], at[1], at[2], at[3]), "nothing gets into it");
            }
        }
        Check.that(held > 8 && went > 1000, "it did run into things, and did get about: " + held + ", " + went);
    }

    private static boolean sail(Flight f, Hull h, Hull.Room room, double[] at, double throttle, double turn, double lift) {
        f.tick(at[3], throttle, turn, lift, true);
        h.go(f, room, at[0], at[1], at[2], at[3], f.moveY);
        at[0] += h.dx;
        at[1] += h.dy;
        at[2] += h.dz;
        at[3] += h.turned;
        return h.bumped;
    }

    /** Hills, and a pillar or a beam in every ninth cell of a wide grid. */
    private static boolean solid(long seed, int x, int y, int z) {
        if (y < 64 + 8 * Math.sin(x * 0.07 + seed % 7) + 6 * Math.cos(z * 0.09)) return true;
        int cx = Math.floorDiv(x, 24), cz = Math.floorDiv(z, 24);
        long mixed = (seed ^ cx * 341873128712L ^ cz * 132897987541L) * 0x9E3779B97F4A7C15L;
        int roll = (int) (mixed >>> 33) % 3;
        int ix = Math.floorMod(x, 24), iz = Math.floorMod(z, 24);
        return roll == 0 && ix < 2 && iz < 2 && y < 130 || roll == 1 && iz < 2 && y / 2 % 20 == 0;
    }

    static void driving() {
        for (Rig rig : Rig.values()) {
            Check.that(Rig.byId(rig.id) == rig, "rig " + rig);
            if (rig == Rig.SKYSHIP) continue;
            Drive d = new Drive(rig);
            int to90 = 0;
            for (int i = 0; i < 600; i++) {
                d.tick(0, 1, 0, false, 1, 1, true);
                if (d.speed < rig.top * 0.9) to90 = i;
                Check.that(d.speed <= rig.top + 1e-9, rig + " stays below its top speed");
            }
            Check.near(rig.top, d.speed, rig.top * 0.03, rig + " reaches it");
            Check.that(to90 > 15 && to90 < 120, rig + " takes a moment to get there: " + to90);
            Check.near(0, d.moveX, 1e-9, "straight ahead");
            Check.near(d.speed, d.moveZ, 1e-9, "yaw 0 is +z");
            int stop = 0;
            while (d.speed > 0 && stop < 1000) {
                d.tick(0, -1, 0, false, 1, 1, true);
                stop++;
            }
            Check.that(stop < 40, rig + " brakes: " + stop);
            for (int i = 0; i < 400; i++) d.tick(0, -1, 0, false, 1, 1, true);
            Check.near(-rig.back, d.speed, rig.back * 0.05, rig + " backs up");
            for (int i = 0; i < 400; i++) d.tick(0, 0, 0, false, 1, 1, true);
            Check.equal(0.0, d.speed, rig + " rolls out");
            for (int i = 0; i < 100; i++) d.tick(0, 1, 1, false, 1, 1, false);
            Check.that(d.speed == 0 && d.turned == 0, rig + " needs its engine");
        }
        // Full lock at speed: a circle that closes, to the right, of a size that fits a yard
        for (boolean hand : new boolean[]{false, true}) {
            Drive d = new Drive(Rig.BUGGY);
            double yaw = 0, x = 0, z = 0, minX = 0, maxX = 0;
            for (int i = 0; i < 100; i++) d.tick(yaw, 1, 0, false, 1, 1, true);
            int ticks = 0;
            while (yaw < 360 && ticks < 2000) {
                d.tick(yaw, 1, 1, hand, 1, 1, true);
                yaw += d.turned;
                x += d.moveX;
                z += d.moveZ;
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                ticks++;
            }
            Check.that(ticks < 400, "comes round: " + ticks);
            Check.that(maxX - minX > 2 && maxX - minX < 24, "turning circle " + (maxX - minX));
            Check.that(-minX > maxX, "right of +z is -x");
        }
        Drive slip = new Drive(Rig.BUGGY);
        Random r = new Random(11);
        double yaw = 0;
        for (int i = 0; i < 20000; i++) {
            slip.tick(yaw, r.nextInt(3) - 1, r.nextInt(3) - 1, r.nextInt(4) == 0, 0.3 + r.nextDouble() * 0.7, r.nextInt(5) == 0 ? 0 : r.nextDouble(), r.nextInt(9) > 0);
            yaw += slip.turned;
            double go = Math.hypot(slip.moveX, slip.moveZ);
            Check.that(go < Rig.BUGGY.top * 1.25, "never runs away: " + go);
            if (r.nextInt(50) == 0) slip.bumped(r.nextDouble());
        }
        Drive spin = new Drive(Rig.CRAWLER);
        for (int i = 0; i < 30; i++) spin.tick(0, 0, 1, false, 1, 1, true);
        Check.that(spin.turned > 2 && spin.speed == 0, "tracks turn on the spot");
    }

    static void legs() {
        double[] out = new double[3];
        Random r = new Random(2);
        for (int i = 0; i < 500; i++) {
            double dx = r.nextDouble() * 6 - 3, dz = r.nextDouble() * 6 - 3, dy = -0.3 - r.nextDouble() * 4.5;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d > Legs.THIGH + Legs.SHIN - 0.01) continue;
            Legs.bend(dx, dy, dz, out);
            // Put it back together the way the model does
            double a = Math.toRadians(out[1]), b = Math.toRadians(out[1] + out[2]), yaw = Math.toRadians(out[0]);
            double far = Legs.THIGH * Math.sin(a) + Legs.SHIN * Math.sin(b), down = -Legs.THIGH * Math.cos(a) - Legs.SHIN * Math.cos(b);
            Check.near(dy, down, 1e-6, "ankle height");
            Check.near(dx, -Math.sin(yaw) * far, 1e-6, "ankle x");
            Check.near(dz, -Math.cos(yaw) * far, 1e-6, "ankle z");
            Check.that(out[1] >= Math.toDegrees(Math.atan2(Math.hypot(dx, dz), -dy)) - 1e-6, "the knee stands out, not in");
        }
        Legs.bend(0, -99, 0, out);
        Check.that(Math.abs(out[1]) < 3 && Math.abs(out[2]) < 5, "out of reach is just straight");

        // A walk over a building and round a corner: feet stay on the land, legs are never overstretched, at least two stand
        Legs.Land land = (x, z, from) -> x > 20 && x < 32 && z > -6 && z < 6 ? 3 : Math.floor(Math.sin(x * 0.2) * 1.5);
        Legs legs = new Legs();
        double x = 0, z = 0, y = Rig.STANDS, yaw = -90, longest = 0;
        int landed = 0, tooFar = 0;
        for (int i = 0; i < 500; i++) {
            double a = Math.toRadians(yaw), vx = -Math.sin(a) * Rig.WALKER.top, vz = Math.cos(a) * Rig.WALKER.top;
            if (i > 250) yaw += 1.2;
            x += vx;
            z += vz;
            double high = -99, sum = 0;
            for (int c = 0; c < 9; c++) {
                double h = land.height(x + (c % 3 - 1) * 2 + vx * 8, z + (c / 3 - 1) * 2 + vz * 8, 0);
                high = Math.max(high, h);
                sum += h;
            }
            y += Math.max(-0.15, Math.min(0.2, Legs.ride(high, sum / 9) - y));
            legs.tick(x, y, z, yaw, vx, vz, land);
            if (legs.landed >= 0) landed++;
            int standing = 0;
            double[] hip = new double[3];
            for (int k = 0; k < 4; k++) {
                double fx = legs.foot[k * 3], fy = legs.foot[k * 3 + 1], fz = legs.foot[k * 3 + 2];
                if (Math.abs(fy - land.height(fx, fz, 99)) < 1e-9) standing++;
                Check.that(fy >= land.height(fx, fz, 99) - 1.5, "a foot deep in the ground");
                Legs.hip(k, x, y, z, yaw, hip);
                double reach = Math.sqrt(sq(fx - hip[0]) + sq(fy + Legs.ANKLE - hip[1]) + sq(fz - hip[2]));
                longest = Math.max(longest, reach);
                if (reach > Legs.THIGH + Legs.SHIN) tooFar++;
                Check.that(Math.abs(fx - legs.before[k * 3]) + Math.abs(fz - legs.before[k * 3 + 2]) < 2.2, "feet don't jump");
            }
            Check.that(standing >= 1, "stands on something at tick " + i);
        }
        Check.that(landed > 30, "it walks: " + landed);
        System.out.printf("      a walker's longest reach: %.2f of %.2f blocks, %d steps%n", longest, Legs.THIGH + Legs.SHIN, landed);
        Check.that(longest < 7.5 && tooFar < 60, "legs reach their feet: " + longest + ", not " + tooFar + " times in 2000");
        legs.tick(x + 500, y, z, yaw, 0, 0, land);
        Check.that(Math.abs(legs.foot[0] - x - 500) < 4, "moved with the body when it is put elsewhere");
    }

    private static double sq(double v) {
        return v * v;
    }

    static void blips() {
        Blips b = new Blips();
        Random r = new Random(8);
        double[] xz = new double[2000];
        int id = -1;
        for (int look = 0; look < 30; look++) {
            int n = 0;
            for (int i = 0; i < 240; i++) {
                xz[n * 2] = 300 - look * 3 + r.nextGaussian() * 8;
                xz[n++ * 2 + 1] = -200 + r.nextGaussian() * 8;
            }
            for (int i = 0; i < 90; i++) {
                xz[n * 2] = -150 + r.nextGaussian() * 6;
                xz[n++ * 2 + 1] = 90 + look * 2 + r.nextGaussian() * 6;
            }
            List<Blips.Column> cols = b.look(xz, n);
            int all = 0;
            for (Blips.Column c : cols) all += c.size;
            Check.equal(n, all, "everyone is counted");
            Blips.Column big = cols.get(0);
            Check.that(big.size > 200 && big.size <= 240, "the big one: " + big.size);
            if (look == 0) id = big.id;
            Check.equal(id, big.id, "still the same one");
            if (look > 12) {
                Check.near(-3, big.goX, 1.2, "where it goes");
                Check.near(0, big.goZ, 1.2, "and where not");
            }
        }
        Check.that(b.look(xz, 0).isEmpty(), "nobody there");
        Check.that(Arrays.asList(1, 2).size() == 2 && b.last().isEmpty(), "and nobody remembered");
    }

    private GearChecks() {}
}
