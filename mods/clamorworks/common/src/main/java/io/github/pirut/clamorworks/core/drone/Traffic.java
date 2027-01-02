package io.github.pirut.clamorworks.core.drone;

import io.github.pirut.clamorworks.core.drone.DroneGrid.Net;
import io.github.pirut.clamorworks.core.drone.DroneGrid.Spot;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What carriers brought from where to where in the last two minutes, and what that cost. It tells what a piece costs by drone, and finds
 * the one thing that goes the same way all the time and should be on a belt. Not saved: it is all known again two minutes later.
 */
final class Traffic<K> {
    /** Ticks in one slot, and slots kept: the newest one is still being filled. */
    private static final int SLOT = 200, SLOTS = 13;
    /** Of the full slots, this many must have seen a delivery, and this many pieces a minute must go, for it to be a habit. */
    private static final int STEADY = 11, BRISK = 60;

    private record Key<K>(long from, long to, K item) {}

    /** One item from one chest to another. */
    static final class Route<K> {
        final Spot<K> from, to;
        final K item;
        private final int[] pieces = new int[SLOTS];
        private final double[] power = new double[SLOTS];
        private long slot;

        Route(Spot<K> from, Spot<K> to, K item, long slot) {
            this.from = from;
            this.to = to;
            this.item = item;
            this.slot = slot;
        }

        private void turn(long now) {
            for (int i = (int) Math.min(SLOTS, now - slot); i > 0; i--) {
                int at = Math.floorMod(now - i + 1, SLOTS);
                pieces[at] = 0;
                power[at] = 0;
            }
            slot = now;
        }
    }

    private final Map<Key<K>, Route<K>> routes = new LinkedHashMap<>();

    /** Something was brought; {@code power} is what was flown for it so far. */
    Route<K> brought(Spot<K> from, Spot<K> to, K item, int n, double power, long tick) {
        long slot = tick / SLOT;
        Key<K> key = new Key<>(from.id, to.id, item);
        Route<K> r = routes.get(key);
        // Another chest may stand there by now
        if (r == null || r.from != from || r.to != to) routes.put(key, r = new Route<>(from, to, item, slot));
        add(r, n, power, tick);
        return r;
    }

    /** More flown for it: the way home. */
    void add(Route<K> r, int n, double power, long tick) {
        r.turn(tick / SLOT);
        int at = Math.floorMod(r.slot, SLOTS);
        r.pieces[at] += n;
        r.power[at] += power;
    }

    /** Adds up what each net's drones brought and used, and finds its habit. Once a second. */
    void tally(Iterable<Net<K>> nets, long tick) {
        for (Net<K> n : nets) {
            n.pieces = 0;
            n.power = 0;
            n.habit = null;
        }
        long slot = tick / SLOT;
        for (Iterator<Route<K>> i = routes.values().iterator(); i.hasNext(); ) {
            Route<K> r = i.next();
            r.turn(slot);
            int pieces = 0, steady = 0, full = 0;
            double power = 0, paid = 0;
            for (int k = 0; k < SLOTS; k++) {
                pieces += r.pieces[k];
                power += r.power[k];
                if (k == Math.floorMod(slot, SLOTS)) continue;
                full += r.pieces[k];
                paid += r.power[k];
                if (r.pieces[k] > 0) steady++;
            }
            if (pieces == 0) {
                i.remove();
                continue;
            }
            Net<K> net = r.to.net;
            if (net == null) continue;
            net.pieces += pieces;
            net.power += power;
            if (steady < STEADY || r.from.gone || r.to.gone || r.from.walks || r.to.walks) continue;
            double minutes = (SLOTS - 1) * SLOT / 1200.0, a = full / minutes, b = paid / ((SLOTS - 1) * SLOT);
            if (a >= BRISK && (net.habit == null || b > net.habit.power())) net.habit = new DroneGrid.Habit<>(r.from, r.to, r.item, a, b);
        }
    }
}
