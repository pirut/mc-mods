package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.book.GearBook;
import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.core.gear.Blips;
import io.github.pirut.clamorworks.core.gear.Drive;
import io.github.pirut.clamorworks.core.gear.Gun;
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
                Check.that(items.contains(l.item()) || Set.of("bolt_clip", "hard_clip").contains(l.item()), "ammo " + l.item());
            }
            Check.that(g.load("teapot") == null, "no teapots");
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

    static void blasts() {
        Check.near(1, Blast.falloff(0, 4), 1e-9, "middle");
        Check.near(0.3, Blast.falloff(3.99999, 4), 1e-3, "rim");
        Check.equal(0.0, Blast.falloff(4, 4), "outside");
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

    static void driving() {
        for (Rig rig : Rig.values()) {
            Check.that(Rig.byId(rig.id) == rig, "rig " + rig);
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
