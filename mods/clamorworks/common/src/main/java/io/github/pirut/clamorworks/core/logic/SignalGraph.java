package io.github.pirut.clamorworks.core.logic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * All signal cables of one level and what is tied to them.
 *
 * <p>A node is a block. Calculators and comparers hear on one side and speak on the other ({@link #IN}, {@link #OUT}); everything else
 * does both at the same place. Cables of one colour that hang together are a net, whose numbers are what all nodes on it say, added up.
 *
 * <p>Every tick has two halves. First each net takes up what its nodes said since the last tick; then every node that heard something
 * new thinks, all of them about the same moment. So what goes through a calculator takes exactly one tick, a calculator
 * that hears itself remembers, and the order of things never matters. Nets and nodes where nothing changes cost nothing.
 *
 * <p>Not thread-safe.
 */
public final class SignalGraph {
    public static final int BLUE = 0, YELLOW = 1, COLORS = 2, IN = 0, OUT = 1;

    /** What a node does. */
    public interface Brain {
        /** What to say from the next tick on. May only depend on what it hears and on what it remembers itself; asked when one of them changed. */
        Signals think(In in);

        /** True if it speaks on another side than it hears. */
        default boolean split() {
            return false;
        }

        /** True while it doesn't matter to it what is on the cable, so it can sleep through that. */
        default boolean deaf() {
            return false;
        }
    }

    private static final class End {
        final Node node;
        final int term, color;
        End[] links = new End[2];
        int count;
        Net net;

        End(Node node, int term, int color) {
            this.node = node;
            this.term = term;
            this.color = color;
        }

        boolean hears() {
            return term == IN && !node.brain.deaf();
        }

        boolean speaks() {
            return term == OUT || !node.split;
        }

        boolean join(End o) {
            for (int i = 0; i < count; i++) if (links[i] == o) return false;
            if (count == links.length) links = Arrays.copyOf(links, count * 2);
            links[count++] = o;
            return true;
        }

        boolean leave(End o) {
            for (int i = 0; i < count; i++) {
                if (links[i] != o) continue;
                links[i] = links[--count];
                links[count] = null;
                return true;
            }
            return false;
        }
    }

    public static final class Node {
        public final long id;
        private final boolean split;
        private Brain brain;
        /** What is on the cables from it, and what will be from the next tick on. */
        private Signals said = Signals.NONE, next = Signals.NONE;
        private final End[] ends;
        private boolean awake, spoke, gone;

        private Node(long id, Brain brain) {
            this.id = id;
            this.brain = brain;
            split = brain.split();
            ends = new End[split ? 4 : 2];
            for (int i = 0; i < ends.length; i++) ends[i] = new End(this, i >> 1, i & 1);
        }

        private End end(int color, int term) {
            return ends[split ? term * 2 + color : color];
        }

        public Brain brain() {
            return brain;
        }

        /** What it says, as of the last tick that heard it. */
        public Signals said() {
            return said;
        }

        /** What it will say. */
        public Signals next() {
            return next;
        }

        public int cables() {
            int n = 0;
            for (End e : ends) n += e.count;
            return n;
        }

        /** Visits the other end of every cable: {colour, own side, other node's id, its side}. */
        public void cables(CableVisitor v) {
            for (End e : ends) for (int i = 0; i < e.count; i++) v.cable(e.color, e.term, e.links[i].node.id, e.links[i].term);
        }
    }

    public interface CableVisitor {
        void cable(int color, int side, long other, int otherSide);
    }

    public interface EndVisitor {
        void end(long id, int side);
    }

    static final class Net {
        final Tally total = new Tally();
        final List<End> ends = new ArrayList<>();
        boolean changed;
    }

    private final Map<Long, Node> nodes = new HashMap<>();
    private final List<End> loose = new ArrayList<>();
    private List<Node> awake = new ArrayList<>(), thinking = new ArrayList<>(), spoke = new ArrayList<>();
    private final List<Net> changed = new ArrayList<>();
    private final In in = new In();
    private Consumer<Node> watcher = n -> {};
    private int nets, thoughts;
    private long ticks;

    /** Called for every node that thought, right after it did; not in any order. */
    public void watch(Consumer<Node> watcher) {
        this.watcher = watcher;
    }

    // ------------------------------------------------------------------ building

    /** Adds a node, or gives the one there another brain. A brain with other sides than before loses its cables. */
    public Node put(long id, Brain brain) {
        Node n = nodes.get(id);
        if (n != null && n.split == brain.split()) {
            n.brain = brain;
            wake(n);
            return n;
        }
        if (n != null) remove(id);
        n = new Node(id, brain);
        nodes.put(id, n);
        wake(n);
        return n;
    }

    public Node get(long id) {
        return nodes.get(id);
    }

    public int size() {
        return nodes.size();
    }

    /** Takes a node away with all its cables. */
    public boolean remove(long id) {
        Node n = nodes.remove(id);
        if (n == null) return false;
        n.gone = true;
        for (End e : n.ends) {
            crack(e);
            for (int i = 0; i < e.count; i++) {
                crack(e.links[i]);
                e.links[i].leave(e);
            }
            e.count = 0;
        }
        return true;
    }

    /** False if they are joined already, one of them isn't there, or both are the same side of one node. */
    public boolean link(int color, long a, int sideA, long b, int sideB) {
        Node x = nodes.get(a), y = nodes.get(b);
        if (x == null || y == null) return false;
        End e = x.end(color, sideA), f = y.end(color, sideB);
        if (e == f || !e.join(f)) return false;
        f.join(e);
        crack(e);
        crack(f);
        return true;
    }

    public boolean unlink(int color, long a, int sideA, long b, int sideB) {
        Node x = nodes.get(a), y = nodes.get(b);
        if (x == null || y == null) return false;
        End e = x.end(color, sideA), f = y.end(color, sideB);
        if (!e.leave(f)) return false;
        f.leave(e);
        crack(e);
        crack(f);
        return true;
    }

    public boolean linked(int color, long a, int sideA, long b, int sideB) {
        Node x = nodes.get(a), y = nodes.get(b);
        if (x == null || y == null) return false;
        End e = x.end(color, sideA), f = y.end(color, sideB);
        for (int i = 0; i < e.count; i++) if (e.links[i] == f) return true;
        return false;
    }

    /** The net of an end falls apart into loose ends, to be tied together again before the next tick. */
    private void crack(End e) {
        if (e.net == null) {
            loose.add(e);
            return;
        }
        Net net = e.net;
        nets--;
        for (End o : net.ends) {
            o.net = null;
            loose.add(o);
        }
        net.ends.clear();
        net.changed = true;
    }

    private void settle() {
        if (loose.isEmpty()) return;
        ArrayList<End> queue = new ArrayList<>();
        for (int k = 0; k < loose.size(); k++) {
            End start = loose.get(k);
            if (start.node.gone || start.net != null) continue;
            if (start.hears()) wake(start.node);
            if (start.count == 0) continue;
            Net net = new Net();
            nets++;
            start.net = net;
            queue.add(start);
            while (!queue.isEmpty()) {
                End e = queue.remove(queue.size() - 1);
                net.ends.add(e);
                if (e.speaks()) net.total.add(e.node.said, 1);
                if (e.hears()) wake(e.node);
                for (int i = 0; i < e.count; i++) {
                    End o = e.links[i];
                    if (o.net != null) continue;
                    o.net = net;
                    queue.add(o);
                }
            }
        }
        loose.clear();
    }

    // ------------------------------------------------------------------ running

    /** Makes a node think in the next tick. Call it after changing something its brain goes by. */
    public void wake(Node n) {
        if (n.awake || n.gone) return;
        n.awake = true;
        awake.add(n);
    }

    /** For nodes whose words come from outside: what it says from the next tick on. */
    public void say(Node n, Signals what) {
        if (n.gone || n.next.equals(what)) return;
        n.next = what;
        if (n.spoke) return;
        n.spoke = true;
        spoke.add(n);
    }

    /** Puts back what a node was saying when the game was saved, as if it had never stopped. */
    public void restore(Node n, Signals said) {
        for (End e : n.ends) {
            if (e.net == null || !e.speaks()) continue;
            e.net.total.add(n.said, -1);
            e.net.total.add(said, 1);
        }
        n.said = n.next = said;
        n.spoke = false;
    }

    public void tick() {
        ticks++;
        settle();
        thoughts = 0;
        if (spoke.isEmpty() && awake.isEmpty()) return;
        for (int i = 0; i < spoke.size(); i++) {
            Node n = spoke.get(i);
            if (!n.spoke) continue;
            n.spoke = false;
            if (n.gone || n.next.equals(n.said)) continue;
            for (End e : n.ends) {
                if (e.net == null || !e.speaks()) continue;
                e.net.total.add(n.said, -1);
                e.net.total.add(n.next, 1);
                if (e.net.changed) continue;
                e.net.changed = true;
                changed.add(e.net);
            }
            n.said = n.next;
        }
        spoke.clear();
        for (int i = 0; i < changed.size(); i++) {
            Net net = changed.get(i);
            net.changed = false;
            List<End> ends = net.ends;
            for (int k = 0; k < ends.size(); k++) if (ends.get(k).hears()) wake(ends.get(k).node);
        }
        changed.clear();
        List<Node> now = awake;
        awake = thinking;
        thinking = now;
        for (int i = 0; i < now.size(); i++) {
            Node n = now.get(i);
            n.awake = false;
            if (n.gone) continue;
            thoughts++;
            say(n, n.brain.think(hear(n)));
            watcher.accept(n);
        }
        now.clear();
    }

    private In hear(Node n) {
        Net blue = n.ends[BLUE].net, yellow = n.ends[YELLOW].net;
        return in.over(blue, yellow, !n.split && blue != null && yellow != null ? n.said : Signals.NONE);
    }

    /** What is on the cables at one side of a node, both colours together. */
    public Signals heard(Node n, int side) {
        settle();
        return in.over(n.end(BLUE, side).net, n.end(YELLOW, side).net, !n.split && n.end(BLUE, side).net != null && n.end(YELLOW, side).net != null ? n.said : Signals.NONE).copy();
    }

    /** What is on the cable of one colour there. */
    public Signals heard(Node n, int side, int color) {
        settle();
        return in.over(n.end(color, side).net, null, Signals.NONE).copy();
    }

    /** How many blocks are on the cable of one colour at a side of a node, itself included; 0 for no cable. */
    public int spread(Node n, int side, int color) {
        settle();
        Net net = n.end(color, side).net;
        return net == null ? 0 : net.ends.size();
    }

    /** Visits every block on the cable of one colour at a side of a node, itself included: {id, side}. */
    public void along(Node n, int side, int color, EndVisitor v) {
        settle();
        Net net = n.end(color, side).net;
        if (net != null) for (End e : net.ends) v.end(e.node.id, e.term);
    }

    /** Whether two blocks hang on the same cable of a colour, over however many others. */
    public boolean together(Node a, int sideA, Node b, int sideB, int color) {
        settle();
        Net net = a.end(color, sideA).net;
        return net != null && net == b.end(color, sideB).net;
    }

    public long ticks() {
        return ticks;
    }

    /** Nodes that had to think in the last tick. */
    public int thoughts() {
        return thoughts;
    }

    public int nets() {
        settle();
        return nets;
    }

    /** True if the next tick has nothing to do. */
    public boolean asleep() {
        return spoke.isEmpty() && awake.isEmpty() && loose.isEmpty();
    }

    /** Every node, in the order of their ids. */
    public List<Node> nodes() {
        List<Node> out = new ArrayList<>(nodes.values());
        out.sort(Comparator.comparingLong(n -> n.id));
        return out;
    }
}
