package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.swarm.Burrow;
import io.github.pirut.clamorworks.core.swarm.Cave;
import io.github.pirut.clamorworks.core.swarm.CaveField;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;

/** The way through land with a roof over it, on made-up caves: halls and ledges, seas of lava, pillars, walls and sealed rooms. */
final class CaveChecks {
    /** Made-up land. */
    static final class Land implements Cave {
        final int wide, high;
        /** 0 open, 1 flat thing, 2 lava, 3 rock of the world, 4 a built wall, 5 what nobody can break. */
        final byte[] blocks;
        int reads;

        Land(int wide, int high) {
            this.wide = wide;
            this.high = high;
            blocks = new byte[wide * wide * high];
        }

        int i(int x, int y, int z) {
            return (y * wide + z) * wide + x;
        }

        void set(int x, int y, int z, int what) {
            if (x >= 0 && z >= 0 && y >= 0 && x < wide && z < wide && y < high) blocks[i(x, y, z)] = (byte) what;
        }

        void box(int x0, int y0, int z0, int x1, int y1, int z1, int what) {
            for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) set(x, y, z, what);
        }

        int get(int x, int y, int z) {
            return x < 0 || z < 0 || x >= wide || z >= wide ? -1 : y < 0 || y >= high ? 0 : blocks[i(x, y, z)];
        }

        @Override
        public int at(int x, int y, int z) {
            reads++;
            int b = get(x, y, z);
            return b < 0 ? NONE : b >= 3 ? ROCK : b;
        }

        @Override
        public float breaking(int x, int y, int z) {
            int b = get(x, y, z);
            return b == 5 ? CaveField.FAR : b == 4 ? 48 : 9;
        }

        @Override
        public boolean grown(int x, int y, int z) {
            return get(x, y, z) == 3;
        }

        @Override
        public int lowest() {
            return 0;
        }

        @Override
        public int highest() {
            return high;
        }

        /** The floor as skarn.Land finds it for one pair of feet: a height, infinite for a wall. */
        double stand(int x, int z, double y, double step, double tall) {
            int from = (int) Math.floor(y + step + 0.001);
            for (int by = from; by >= Math.max(0, from - 8); by--) {
                int t = at(x, by, z);
                if (t == NONE) return Double.POSITIVE_INFINITY;
                double top;
                if (t == ROCK || t == LOW) {
                    top = by + (t == ROCK ? 1 : 0.2);
                    if (top > y + step + 0.001) return Double.POSITIVE_INFINITY;
                } else if (t == LIQUID) {
                    boolean deep = by < from && at(x, by + 1, z) == LIQUID;
                    top = deep ? by + 1 : by + 0.4;
                    if (top > y + step) continue;
                } else {
                    continue;
                }
                for (int up = (int) Math.floor(top + 0.02); up < top + tall - 0.1; up++) if (up != by && at(x, up, z) == ROCK) return Double.POSITIVE_INFINITY;
                return top;
            }
            return Double.NEGATIVE_INFINITY;
        }

        /** The highest floor in a column at or under a height with room over it, or -1. */
        int floor(int x, int z, int from) {
            for (int y = from; y > 0; y--) if (at(x, y - 1, z) >= LIQUID && at(x, y, z) < LIQUID && at(x, y + 1, z) < LIQUID) return y;
            return -1;
        }
    }

    /** One that walks as skarn.Swarm walks them, alone. */
    private static final class Walker {
        static final double HALF = 0.4, TALL = 0.8, STEP = 1.05, SPEED = 0.235;
        static final double RISE = 0.13;
        double x, y, z, fall;
        float[] climb;
        /** It stands on its floor, and isn't on its way up a step or down. */
        boolean settled;
        double lastX, lastZ, markX, markZ;
        int markDigs, idle, aside;
        int dug, digs, ticks, still, climbing, careful;
        final float[] way = new float[5];
        final int[] hit = new int[3];

        Walker(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /** One tick. */
        void go(Land land, CaveField field, double tx, double ty, double tz) {
            ticks++;
            if (climbing > 0) {
                climb(land);
                return;
            }
            int lead = field.way(x, y, z, way);
            if (lead == CaveField.CLIMB) {
                climbing = 40 + (int) ((way[2] - y) / RISE);
                climb = way.clone();
                climb(land);
                return;
            }
            if (lead == CaveField.LOST) {
                double d = Math.hypot(tx - x, tz - z);
                way[0] = (float) ((tx - x) / Math.max(0.1, d));
                way[1] = (float) ((tz - z) / Math.max(0.1, d));
                // Straight for it, through whatever is there
                lead = ty - y > 1.5 ? CaveField.UP : ty - y < -1.5 ? CaveField.DOWN : CaveField.LEVEL;
            } else if (lead == CaveField.WALK && careful > 0) {
                careful--;
                field.careful(x, y, z, way);
            }
            // As Swarm.unstick does: one that hasn't moved for two seconds steps aside for a moment
            if (ticks % 40 == 0) {
                boolean stays = Math.hypot(x - markX, z - markZ) < 0.8 && digs == markDigs;
                idle = stays ? idle + 1 : 0;
                if (idle % 3 == 2) aside = 15;
                markX = x;
                markZ = z;
                markDigs = digs;
            }
            if (aside > 0) {
                aside--;
                float wx = way[0], turn = idle % 6 == 2 ? 1 : -1;
                way[0] = -way[1] * turn;
                way[1] = wx * turn;
                lead = CaveField.WALK;
            }
            if (lead >= CaveField.LEVEL && lead <= CaveField.DOWN && settled && Burrow.next(land, x, y, z, way[0], way[1], lead, HALF, TALL, hit)) {
                if (++dug >= 20) {
                    dug = 0;
                    digs++;
                    land.set(hit[0], hit[1], hit[2], 0);
                }
                return;
            }
            double nx = x + way[0] * SPEED, nz = z + way[1] * SPEED, floor = floor(land, nx, nz, way[0], way[1]);
            if (floor == Double.POSITIVE_INFINITY) {
                double alongX = floor(land, nx, z, Math.signum(way[0]), 0), alongZ = floor(land, x, nz, 0, Math.signum(way[1]));
                if (alongX != Double.POSITIVE_INFINITY && Math.abs(way[0]) > 0.01 && (alongZ == Double.POSITIVE_INFINITY || Math.abs(way[0]) >= Math.abs(way[1]))) {
                    nz = z;
                    floor = alongX;
                } else if (alongZ != Double.POSITIVE_INFINITY && Math.abs(way[1]) > 0.01) {
                    nx = x;
                    floor = alongZ;
                } else {
                    if (++still > 5 && careful == 0) careful = 30;
                    // Nothing helps: what is in the way goes, as with a wall in the open
                    if (still > 25 && settled && Burrow.next(land, x, y, z, way[0], way[1], CaveField.UP, HALF, TALL, hit)) {
                        still = 0;
                        digs++;
                        land.set(hit[0], hit[1], hit[2], 0);
                    }
                    nx = x;
                    nz = z;
                    floor = floor(land, x, z, 0, 0);
                    // Under a low roof it has to come down first
                    if (floor == Double.POSITIVE_INFINITY) floor = land.stand((int) Math.floor(x), (int) Math.floor(z), y, 0, TALL);
                    if (floor == Double.POSITIVE_INFINITY) floor = y;
                }
            }
            x = nx;
            z = nz;
            if (floor < y - 0.001) {
                fall = Math.min(1.5, fall + 0.08);
                y = Math.max(floor, y - fall);
                if (y == floor) fall = 0;
            } else {
                fall = 0;
                y = Math.min(floor, y + 0.45);
            }
            settled = y == floor;
            if (Math.hypot(x - lastX, z - lastZ) > 2) {
                lastX = x;
                lastZ = z;
                still = 0;
            }
        }

        /** Straight up where there is room, then over the edge. */
        private void climb(Land land) {
            climbing--;
            fall = 0;
            if (y < climb[2]) {
                x += Math.max(-SPEED, Math.min(SPEED, climb[3] - x));
                z += Math.max(-SPEED, Math.min(SPEED, climb[4] - z));
                if (Math.hypot(climb[3] - x, climb[4] - z) > 0.3) return;
                if (land.at((int) Math.floor(x), (int) Math.floor(y + TALL + RISE), (int) Math.floor(z)) == Cave.ROCK && land.at((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)) != Cave.ROCK) climbing = 0;
                else y = Math.min(climb[2], y + RISE);
                return;
            }
            x += climb[0] * SPEED;
            z += climb[1] * SPEED;
            if (land.stand((int) Math.floor(x), (int) Math.floor(z), y, 0.5, TALL) >= climb[2] - 0.1) climbing = 0;
        }

        private double floor(Land land, double px, double pz, double ux, double uz) {
            double here = land.stand((int) Math.floor(px), (int) Math.floor(pz), y, STEP, TALL);
            double d = Math.hypot(ux, uz);
            if (here == Double.POSITIVE_INFINITY || d < 1e-4) return here;
            int ex = (int) Math.floor(px + ux / d * HALF), ez = (int) Math.floor(pz + uz / d * HALF);
            if (ex == (int) Math.floor(px) && ez == (int) Math.floor(pz)) return here;
            double there = land.stand(ex, ez, y, STEP, TALL);
            return there == Double.POSITIVE_INFINITY ? there : there > here && there > y ? there : here;
        }
    }

    private static CaveField field(Land land, int x, int y, int z) {
        CaveField f = new CaveField(land, land.wide, 120_000);
        f.center(land.wide / 2, y, land.wide / 2);
        Check.that(f.target(x, y, z, 0), "a target inside");
        f.work(Integer.MAX_VALUE);
        Check.that(!f.busy(), "done in the end");
        return f;
    }

    /** Sends one and says how many ticks it took, or -1. */
    private static int send(Land land, CaveField f, Walker w, int tx, int ty, int tz, int most) {
        int dug = 0, read = 0;
        while (w.ticks < most) {
            w.go(land, f, tx + 0.5, ty, tz + 0.5);
            // As the swarm does it: what is dug on the way changes little, so that is read anew only now and then
            if (w.digs != dug && w.ticks - read > 1200 && !f.busy()) {
                dug = w.digs;
                read = w.ticks;
                f.reread();
            }
            f.work(900);
            if (Math.hypot(w.x - tx - 0.5, w.z - tz - 0.5) < 2.6 && Math.abs(w.y - ty) < 2.6) return w.ticks;
        }
        return -1;
    }

    /** Two storeys joined by a ramp on the far side; a gap, a cliff, a wall. */
    static void storeys() {
        // A hall of two floors: the upper one is a slab with a ramp at the left edge only. Built, so that nobody climbs or digs for choice
        Land land = new Land(96, 48);
        land.box(0, 0, 0, 95, 3, 95, 5);
        land.box(0, 40, 0, 95, 47, 95, 5);
        land.box(20, 20, 0, 95, 21, 95, 5);
        for (int i = 0; i < 18; i++) land.box(2 + i, 4, 0, 2 + i, 4 + i, 8, 5);
        CaveField f = field(land, 80, 22, 80);
        float[] way = new float[5];
        Check.equal(CaveField.WALK, f.way(80.5, 4, 80.5, way), "right below it there is a way, and it is long");
        Check.that(f.distance(80.5, 4, 80.5) > 200 && f.distance(80.5, 22, 60.5) < 24, "two floors, two distances: " + f.distance(80.5, 4, 80.5));
        int t = send(land, f, new Walker(80.5, 4, 80.5), 80, 22, 80, 6000);
        Check.that(t > 0 && t < 2200, "up the ramp to the floor above: " + t);
        Check.equal(22, f.floor(70.5, 70.5, 30), "the nearest floor, above");
        Check.equal(4, f.floor(70.5, 70.5, 9), "and below");
        // And down again, over the edge
        f = field(land, 5, 4, 80);
        t = send(land, f, new Walker(40.5, 22, 80.5), 5, 4, 80, 3000);
        Check.that(t > 0 && t < 300, "down over the edge: " + t);
    }

    static void cliffs() {
        // A cliff of 14 blocks of natural rock, and the same as a built wall with a gate far off
        for (int kind = 3; kind <= 4; kind++) {
            Land land = new Land(96, 48);
            land.box(0, 0, 0, 95, 3, 95, 3);
            land.box(0, 40, 0, 95, 47, 95, 3);
            land.box(50, 4, 0, 95, 17, 95, kind);
            for (int i = 0; i < 14; i++) land.box(49 - i, 4, 0, 49 - i, 17 - i - 1, 5, kind);
            CaveField f = field(land, 70, 18, 70);
            Walker w = new Walker(20.5, 4, 70.5);
            int t = send(land, f, w, 70, 18, 70, 4000);
            Check.that(t > 0 && w.digs == 0, "over the cliff: " + t + ", dug " + w.digs);
            Check.that(kind == 3 ? t < 450 : t > 550 && t < 1600, "climbs what has grown, walks round what was built: " + t);
        }
    }

    static void holes() {
        // A room with no door, 9 blocks of rock on each side
        Land land = new Land(96, 48);
        land.box(0, 0, 0, 95, 47, 95, 3);
        land.box(10, 10, 10, 40, 16, 85, 0);
        land.box(50, 10, 40, 60, 14, 50, 0);
        CaveField f = field(land, 55, 10, 45);
        Walker w = new Walker(20.5, 10, 20.5);
        int t = send(land, f, w, 55, 10, 45, 8000);
        Check.that(t > 0 && w.digs >= 16 && w.digs <= 26, "through the thinnest wall, two blocks high: " + t + ", " + w.digs + " blocks");
        // The same room eight blocks higher, and eight lower: a stair
        for (int off : new int[] {7, -7}) {
            land = new Land(96, 48);
            land.box(0, 0, 0, 95, 47, 95, 3);
            land.box(10, 14, 10, 40, 18, 85, 0);
            land.box(48, 14 + off, 40, 60, 18 + off, 50, 0);
            f = field(land, 55, 14 + off, 45);
            w = new Walker(20.5, 14, 20.5);
            t = send(land, f, w, 55, 14 + off, 45, 9000);
            Check.that(t > 0 && w.digs < 40, "a stair of " + off + ": " + t + ", " + w.digs + " blocks");
        }
        // A wall that can't be broken all round: no way, and it says so
        land = new Land(64, 32);
        land.box(0, 0, 0, 63, 3, 63, 3);
        land.box(20, 4, 20, 40, 31, 40, 5);
        land.box(21, 4, 21, 39, 30, 39, 0);
        land.box(20, 0, 20, 40, 3, 40, 5);
        f = field(land, 30, 4, 30);
        Check.equal(CaveField.LOST, f.way(5, 4, 5, new float[5]), "no way in");
        Check.that(f.distance(25, 4, 25) < 12, "and one inside");
    }

    static void lava() {
        // A lake on the way, with a shore: round it. A lake from wall to wall: through it
        for (int shore : new int[] {0, 12}) {
            Land land = new Land(128, 48);
            land.box(0, 0, 0, 127, 7, 127, 3);
            land.box(0, 40, 0, 127, 47, 127, 3);
            land.box(40, 4, shore, 80, 7, 127, 2);
            CaveField f = field(land, 110, 8, 40);
            Walker w = new Walker(10.5, 8, 40.5);
            boolean wet = false;
            while (w.ticks < 4000 && Math.hypot(w.x - 110.5, w.z - 40.5) > 2.6) {
                w.go(land, f, 110.5, 8, 40.5);
                wet |= land.get((int) w.x, (int) Math.floor(w.y), (int) w.z) == 2;
            }
            Check.that(w.ticks < 1500 && wet == (shore == 0), "lava with a shore of " + shore + ": " + w.ticks + " ticks, wet " + wet);
        }
    }

    /** Halls, pillars, ledges and a sea of lava, out of noise. */
    static Land halls(long seed, int wide) {
        Land land = new Land(wide, 128);
        Noise a = new Noise(seed), b = new Noise(seed + 77);
        for (int y = 0; y < 128; y++) {
            // Solid at the bottom and the top, wide open in between
            double edge = Math.max(0, (34 - y) / 24.0) + Math.max(0, (y - 96) / 20.0);
            for (int z = 0; z < wide; z++) for (int x = 0; x < wide; x++) {
                double v = a.at(x / 46.0, y / 22.0, z / 46.0) + 0.5 * b.at(x / 17.0, y / 11.0, z / 17.0) + edge * 1.4 - 0.12;
                land.set(x, y, z, y < 3 || y > 124 ? 5 : v > 0 ? 3 : y < 32 ? 2 : 0);
            }
        }
        return land;
    }

    private static final class Noise {
        final long seed;

        Noise(long seed) {
            this.seed = seed;
        }

        private double corner(int x, int y, int z) {
            long h = seed ^ x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
            h = (h ^ h >>> 31) * 0xBF58476D1CE4E5B9L;
            h = (h ^ h >>> 29) * 0x94D049BB133111EBL;
            return ((h ^ h >>> 32) & 0xFFFFFF) / (double) 0x7FFFFF - 1;
        }

        double at(double x, double y, double z) {
            int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
            double fx = soft(x - ix), fy = soft(y - iy), fz = soft(z - iz), v = 0;
            for (int k = 0; k < 8; k++) {
                v += corner(ix + (k & 1), iy + (k >> 1 & 1), iz + (k >> 2)) * ((k & 1) == 0 ? 1 - fx : fx) * ((k >> 1 & 1) == 0 ? 1 - fy : fy) * (k >> 2 == 0 ? 1 - fz : fz);
            }
            return v;
        }

        private static double soft(double t) {
            return t * t * (3 - 2 * t);
        }
    }

    /** From everywhere in a made-up nether to works on some floor of it. */
    private static final int SEEDS = 5;

    static void nether() {
        int sent = 0, came = 0, dug = 0, floors = 0, cutOff = 0;
        long time = 0, reads = 0;
        double longest = 0;
        List<String> lost = new ArrayList<>();
        for (int seed = 0; seed < SEEDS; seed++) {
            Land land = halls(seed, 320);
            SplittableRandom r = new SplittableRandom(seed);
            int tx, ty, tz;
            do {
                tx = 130 + r.nextInt(60);
                tz = 130 + r.nextInt(60);
                ty = land.floor(tx, tz, 40 + r.nextInt(60));
            } while (ty < 33);
            byte[] before = land.blocks.clone();
            CaveField warm = field(land, tx, ty, tz);
            land.reads = 0;
            long t0 = System.nanoTime();
            CaveField f = field(land, tx, ty, tz);
            time += System.nanoTime() - t0;
            reads += land.reads;
            floors += f.size();
            for (int k = 0; k < 20; k++) {
                int x, y, z, tries = 0;
                // Where the swarm would let a column come up: on a floor from which there is a way
                do {
                    x = 20 + r.nextInt(280);
                    z = 20 + r.nextInt(280);
                    y = warm.floor(x, z, 34 + r.nextInt(80));
                } while (++tries < 4000 && (y < 30 || Math.hypot(x - tx, z - tz) < 50));
                if (tries == 4000) {
                    cutOff++;
                    break;
                }
                System.arraycopy(before, 0, land.blocks, 0, before.length);
                Walker w = new Walker(x + 0.5, y, z + 0.5);
                float far = warm.distance(w.x, w.y, w.z);
                // By the field's own reckoning, and as much again for corners and digging
                int most = far < 5000 ? 600 + (int) (far / Walker.SPEED * 2.5) : 12_000, t = send(land, k % 2 == 0 ? warm : f, w, tx, ty, tz, most);
                sent++;
                if (t > 0) {
                    came++;
                    longest = Math.max(longest, t * Walker.SPEED / Math.max(1, far));
                } else {
                    lost.add(String.format("seed %d from %d %d %d (%.0f blocks) to %d %d %d: stuck at %.1f %.1f %.1f, %.0f left", seed, x, y, z, far, tx, ty, tz, w.x, w.y, w.z, warm.distance(w.x, w.y, w.z)));
                }
                dug += w.digs;
                if (w.digs > 0) {
                    warm = field(land, tx, ty, tz);
                    f = field(land, tx, ty, tz);
                }
            }
        }
        System.out.printf("      caves: %d of %d get there, %d blocks dug; %d of " + SEEDS + " places hang free over the lava; a field has %,d floors, takes %.0f ms and %,d looks at a block%n", came, sent, dug, cutOff, floors / SEEDS, time / 1e6 / SEEDS, reads / SEEDS);
        for (String s : lost.subList(0, Math.min(12, lost.size()))) System.out.println("        " + s);
        Check.that(sent >= 60 && came >= sent * 0.98, "nearly everybody gets there: " + came + " of " + sent);
    }

    private CaveChecks() {}
}
