package io.github.pirut.clamorworks.core;

import io.github.pirut.clamorworks.core.gate.GateRules;
import java.util.Random;

/** The Echo Gate: prices, going through, coming out. */
final class GateChecks {
    static void prices() {
        double near = GateRules.price(100, false, 0, 0), far = GateRules.price(5000, false, 0, 0), below = GateRules.price(100, true, 0, 0);
        Check.that(near >= 4000 && near < 5000, "next door costs little: " + near);
        // Power is counted by the tick: a battery that is full in a moment would be none
        Check.that(GateRules.HOLDS / GateRules.DRAWS >= 1200, "a battery fills slowly");
        Check.that(far > near && below > near && far < GateRules.HOLDS, "farther and into another world costs more");
        Check.equal(GateRules.HOLDS, GateRules.price(1e7, true, 9, 0), "a full battery always does");
        Check.that(GateRules.price(5000, true, 0, 0.6) < GateRules.price(5000, true, 0, 0) * 0.64, "research makes it cheaper");
        Check.that(GateRules.price(1000, false, 2, 0) > GateRules.price(1000, false, 0, 0) * 1.45, "company costs");
        Check.near(0, GateRules.distance(800, -1600, 1, 100, -200, 8), 1e-9, "the same place in both worlds");
        Check.near(100, GateRules.distance(100, 0, 8, 1600, 0, 1), 1e-9, "counted in blocks of this side");
        for (int d = 0; d < 40_000; d += 97) Check.that(GateRules.price(d + 97, false, 0, 0) >= GateRules.price(d, false, 0, 0), "never cheaper by being farther");
    }

    /** Somebody walks, runs or drives at any pace and angle: it counts once, whatever the pace, and only inside the ring. */
    static void through() {
        Random r = new Random(4);
        for (int i = 0; i < 20_000; i++) {
            double speed = 0.02 + r.nextDouble() * 1.5, d = -4 - r.nextDouble(), aside = r.nextDouble() * 6 - 3, drift = (r.nextDouble() - 0.5) * 0.3 * speed;
            boolean back = r.nextBoolean();
            int passed = 0;
            double at = 0;
            for (int t = 0; t < 1000 && d < 4; t++) {
                double before = d;
                d += speed;
                aside += drift;
                int way = GateRules.through(back ? -before : before, back ? -d : d, aside, 0.25);
                if (way != 0) {
                    passed++;
                    at = aside;
                    Check.equal(back ? -1 : 1, way, "the way they went");
                }
            }
            Check.that(passed <= 1, "once");
            if (Math.abs(aside) < GateRules.HALF - 1.5 && Math.abs(aside - drift * 1000) >= 0) Check.that(passed == 1, "missed at speed " + speed);
            if (passed == 1) Check.that(Math.abs(at) <= GateRules.HALF, "beside the ring");
        }
        Check.equal(0, GateRules.through(-1, 1, 0, 6), "over it");
        Check.equal(0, GateRules.through(0.5, 0.5, 0, 0), "standing in it");
        Check.equal(0, GateRules.through(0, 0.5, 0, 0), "who starts in the plane has been through before");
    }

    /** Whichever way two gates look: who walks in comes out walking away from the ring, on the side they are put down on. */
    static void comingOut() {
        float[] yaw = {180, -90, 0, 90};
        int[][] front = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
        for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) for (int way : new int[] {1, -1}) for (boolean back : new boolean[] {false, true}) {
            float turn = GateRules.turn(yaw[a], yaw[b], back);
            Check.that(turn >= -180 && turn < 180, "a turn is a turn");
            double[] v = GateRules.turned(front[a][0] * way, front[a][1] * way, turn);
            int side = back ? -way : way;
            Check.near(front[b][0] * side, v[0], 1e-6, "walks on, x");
            Check.near(front[b][1] * side, v[1], 1e-6, "walks on, z");
        }
        for (double w = 0.3; w < 3.6; w += 0.1) Check.that(GateRules.clear(w) - w / 2 >= 0.3, "clear of the ring");
        Check.that(GateRules.fits(0.6, 1.8) && GateRules.fits(1.4, 3.2) && GateRules.fits(2.9, 2.4), "people, horses and a crawler fit");
        Check.that(!GateRules.fits(4, 2) && !GateRules.fits(1, 7), "a ship doesn't");
    }

    private GateChecks() {}
}
