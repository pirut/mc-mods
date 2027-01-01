package io.github.pirut.clamorworks.core.heat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Heat running along pipes and through machines. Every node is a lump with a {@code mass} (heat units it takes to warm it by one
 * degree) and a temperature; joined nodes even out a little every tick, so heat runs from hot to cold, a long pipe is cooler at its
 * far end, and a thick bundle carries more than a single line. Heat is never lost in here: what goes in comes out somewhere.
 *
 * <p>Nodes that hang together form an island. Islands are put together again when a link changes, and sleep while nothing in them
 * moves, so finished lines cost nothing.
 */
public final class HeatNet<T> {
    /** Degrees of the air, and of everything that has just been placed. */
    public static final double AIR = 20;
    /** How far two joined nodes come together in one pass: 1 would be all the way. */
    private static final double EASE = 0.9;
    /** An island whose largest step between neighbours stays below this (degrees) for a while goes to sleep. */
    private static final double STILL = 0.02;
    private static final int DROWSY = 40;

    /** One lump. */
    public static final class Node<T> {
        public final T tag;
        public final double mass;
        private double temp;
        private final List<Node<T>> links = new ArrayList<>(6);
        private Island<T> island;
        private int index;
        private boolean in;

        private Node(T tag, double mass, double temp) {
            this.tag = tag;
            this.mass = mass;
            this.temp = temp;
        }

        /** Degrees. */
        public double temp() {
            return island == null ? temp : island.t[index];
        }

        public int links() {
            return links.size();
        }
    }

    private static final class Island<T> {
        Node<T>[] nodes;
        double[] t;
        /** Per edge: its ends, and what part of the difference each end gives or takes. */
        int[] a, b;
        double[] wa, wb;
        int still;
        boolean awake = true;
        boolean back;
    }

    private final Set<Node<T>> all = new LinkedHashSet<>();
    private final Set<Node<T>> loose = new LinkedHashSet<>();
    private final Set<Island<T>> islands = new LinkedHashSet<>();
    private final List<Island<T>> awake = new ArrayList<>();

    public Node<T> add(T tag, double mass, double temp) {
        if (!(mass > 0) || Double.isNaN(temp)) throw new IllegalArgumentException("mass " + mass + ", temperature " + temp);
        Node<T> n = new Node<>(tag, mass, temp);
        n.in = true;
        all.add(n);
        loose.add(n);
        return n;
    }

    /** Joins two nodes; nothing happens if they are already, or one is gone. */
    public void link(Node<T> a, Node<T> b) {
        if (a == b || !a.in || !b.in || a.links.contains(b)) return;
        a.links.add(b);
        b.links.add(a);
        loosen(a);
        loosen(b);
    }

    public void unlink(Node<T> a, Node<T> b) {
        if (!a.links.remove(b)) return;
        b.links.remove(a);
        loosen(a);
        loosen(b);
    }

    /** Takes all of a node's links away. */
    public void unlink(Node<T> n) {
        if (n.links.isEmpty()) return;
        loosen(n);
        for (Node<T> m : n.links) m.links.remove(n);
        n.links.clear();
    }

    /** Takes a node out, with its links and the heat in it. */
    public void remove(Node<T> n) {
        if (!n.in) return;
        loosen(n);
        for (Node<T> m : n.links) m.links.remove(n);
        n.links.clear();
        n.in = false;
        all.remove(n);
        loose.remove(n);
    }

    /** Puts heat into a node, or takes it out (below zero). */
    public void heat(Node<T> n, double units) {
        if (units == 0 || !n.in) return;
        Island<T> i = n.island;
        if (i == null) {
            n.temp += units / n.mass;
            return;
        }
        i.t[n.index] += units / n.mass;
        i.still = 0;
        if (!i.awake) {
            i.awake = true;
            awake.add(i);
        }
    }

    public int size() {
        return all.size();
    }

    /** Islands that had something to do last tick. */
    public int awake() {
        return awake.size();
    }

    /** All the heat there is, counted from zero degrees. */
    public double total() {
        double sum = 0;
        for (Node<T> n : all) sum += n.temp() * n.mass;
        return sum;
    }

    public void tick() {
        if (!loose.isEmpty()) gather();
        for (int k = awake.size() - 1; k >= 0; k--) {
            Island<T> i = awake.get(k);
            if (i.awake && !pass(i)) continue;
            i.awake = false;
            awake.set(k, awake.get(awake.size() - 1));
            awake.remove(awake.size() - 1);
        }
    }

    /** Evens out along every edge once, from one end and the other in turn. True when it may sleep. */
    private static <T> boolean pass(Island<T> i) {
        double[] t = i.t, wa = i.wa, wb = i.wb;
        int[] a = i.a, b = i.b;
        int n = a.length;
        double most = 0;
        i.back = !i.back;
        for (int k = 0; k < n; k++) {
            int e = i.back ? n - 1 - k : k, x = a[e], y = b[e];
            double d = t[x] - t[y];
            t[x] -= d * wa[e];
            t[y] += d * wb[e];
            most = Math.max(most, Math.abs(d));
        }
        i.still = most < STILL ? i.still + 1 : 0;
        return i.still > DROWSY;
    }

    // ------------------------------------------------------------------ islands

    private void loosen(Node<T> n) {
        Island<T> i = n.island;
        if (i == null) {
            loose.add(n);
            return;
        }
        for (Node<T> m : i.nodes) {
            m.temp = i.t[m.index];
            m.island = null;
            loose.add(m);
        }
        islands.remove(i);
        // Dropped from the list of those awake at the next tick
        i.awake = false;
    }

    private void gather() {
        awake.removeIf(i -> !i.awake);
        ArrayDeque<Node<T>> queue = new ArrayDeque<>();
        List<Node<T>> found = new ArrayList<>();
        for (Node<T> start : loose) {
            if (start.island != null) continue;
            Island<T> isle = new Island<>();
            found.clear();
            take(start, isle, found, queue);
            for (Node<T> n; (n = queue.poll()) != null; ) {
                for (Node<T> m : n.links) if (m.island == null) take(m, isle, found, queue);
            }
            build(isle, found);
            islands.add(isle);
            if (isle.a.length > 0) awake.add(isle);
            else isle.awake = false;
        }
        loose.clear();
    }

    private static <T> void take(Node<T> n, Island<T> isle, List<Node<T>> found, ArrayDeque<Node<T>> queue) {
        n.island = isle;
        n.index = found.size();
        found.add(n);
        queue.add(n);
    }

    @SuppressWarnings("unchecked")
    private static <T> void build(Island<T> isle, List<Node<T>> found) {
        int n = found.size(), edges = 0;
        isle.nodes = found.toArray(new Node[0]);
        isle.t = new double[n];
        for (Node<T> x : found) {
            isle.t[x.index] = x.temp;
            edges += x.links.size();
        }
        isle.a = new int[edges / 2];
        isle.b = new int[edges / 2];
        isle.wa = new double[edges / 2];
        isle.wb = new double[edges / 2];
        int e = 0;
        for (Node<T> x : found) {
            for (Node<T> y : x.links) {
                if (y.index < x.index) continue;
                double both = EASE * x.mass * y.mass / (x.mass + y.mass);
                isle.a[e] = x.index;
                isle.b[e] = y.index;
                isle.wa[e] = both / x.mass;
                isle.wb[e] = both / y.mass;
                e++;
            }
        }
    }
}
