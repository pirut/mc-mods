package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Power poles and the wires between them: which ones a new pole is wired to, and which hang together. */
public final class PoleGraph {
    /** Wires strung from one new pole, and the most any pole takes. */
    public static final int NEW_WIRES = 5, MOST_WIRES = 10;

    public interface Pole {
        int poleX();

        int poleY();

        int poleZ();

        /** Longest wire it takes, in blocks. */
        int reach();

        int wireCount();

        boolean wiredTo(Pole other);

        /** A player took the wire between the two down. One of them may know while the other doesn't. */
        boolean cutFrom(Pole other);

        /** A player put a wire between the two. */
        boolean tiedTo(Pole other);

        /** False while it is switched off: nothing goes along its wires then. */
        boolean conducts();

        /** What it hung together with before; null if it is new. */
        Object net();
    }

    public static double distSqr(Pole a, Pole b) {
        double x = a.poleX() - b.poleX(), y = a.poleY() - b.poleY(), z = a.poleZ() - b.poleZ();
        return x * x + y * y + z * z;
    }

    /** Whether a wire between the two is short enough. */
    public static boolean inReach(Pole a, Pole b) {
        double r = Math.min(a.reach(), b.reach());
        return a != b && distSqr(a, b) <= r * r;
    }

    /**
     * Whether a pole that powers {@code supply} blocks around it reaches any part of something: as far up and down as to the sides.
     *
     * @param radius blocks it stands out to each side of its middle. @param height blocks it is high
     */
    public static boolean covers(int poleX, int poleY, int poleZ, int supply, int x, int y, int z, int radius, int height) {
        return Math.abs(x - poleX) <= supply + radius && Math.abs(z - poleZ) <= supply + radius && y <= poleY + supply && y + height - 1 >= poleY - supply;
    }

    public static boolean cut(Pole a, Pole b) {
        return a.cutFrom(b) || b.cutFrom(a);
    }

    /**
     * What a new pole is wired to: those it was tied to by hand, then the nearest, leaving out those it reaches by way of a nearer one
     * and those a player cut it from.
     */
    public static <P extends Pole> List<P> string(P pole, Iterable<P> all) {
        List<P> near = new ArrayList<>(), out = new ArrayList<>();
        for (P p : all) {
            if (p == pole || !inReach(pole, p) || p.wireCount() >= MOST_WIRES) continue;
            boolean tied = pole.tiedTo(p) || p.tiedTo(pole);
            if (tied && !pole.wiredTo(p) && pole.wireCount() + out.size() < MOST_WIRES) out.add(p);
            else near.add(p);
        }
        near.sort((a, b) -> Double.compare(distSqr(a, pole), distSqr(b, pole)));
        int strung = 0;
        for (int i = 0; i < near.size() && strung < NEW_WIRES && pole.wireCount() + out.size() < MOST_WIRES; i++) {
            P p = near.get(i);
            // The one it was cut from still counts as standing between: the far side of a cut is not to be had round the corner
            if (pole.wiredTo(p) || cut(pole, p)) continue;
            boolean joined = false;
            for (int j = 0; j < i && !joined; j++) joined = between(pole, near.get(j), p);
            if (joined) continue;
            out.add(p);
            strung++;
        }
        return out;
    }

    /** Whether b stands between a and c, nearer to both than they are to each other, and is or will be joined to c. */
    private static boolean between(Pole a, Pole b, Pole c) {
        double direct = distSqr(a, c), last = distSqr(b, c);
        int reach = Math.min(b.reach(), c.reach());
        return last < direct && last <= reach * reach && (b.net() == null || c.net() == null || b.net() == c.net());
    }

    /**
     * Sorts poles into networks. One that is switched off is a network of its own, whatever its wires lead to. Those come last, so that a
     * machine in reach of two poles goes to the one that is on.
     *
     * @param wired the poles at the other ends of a pole's wires, as far as they are there
     */
    public static <P extends Pole> List<List<P>> nets(Collection<P> poles, Function<P, ? extends Iterable<P>> wired) {
        List<List<P>> on = new ArrayList<>(), off = new ArrayList<>();
        Set<P> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (P start : poles) {
            if (!seen.add(start)) continue;
            List<P> net = new ArrayList<>();
            net.add(start);
            (start.conducts() ? on : off).add(net);
            // The list is also the queue
            for (int i = 0; i < net.size(); i++) {
                P p = net.get(i);
                if (!p.conducts()) continue;
                for (P other : wired.apply(p)) if (other.conducts() && seen.add(other)) net.add(other);
            }
        }
        on.addAll(off);
        return on;
    }

    private PoleGraph() {}
}
