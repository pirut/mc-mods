package io.github.pirut.clamorworks.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Power poles: what a new one is wired to, what hangs together, switches, and wires a player cut or tied. And how much an arm takes at a swing. */
final class PoleChecks {
    private static final class Post implements PoleGraph.Pole {
        final int x, z, reach;
        final Set<Post> wires = new HashSet<>(), cut = new HashSet<>(), tied = new HashSet<>();
        boolean on = true;
        Object net;

        Post(int x, int z, int reach) {
            this.x = x;
            this.z = z;
            this.reach = reach;
        }

        @Override public int poleX() { return x; }
        @Override public int poleY() { return 0; }
        @Override public int poleZ() { return z; }
        @Override public int reach() { return reach; }
        @Override public int wireCount() { return wires.size(); }
        @Override public boolean wiredTo(PoleGraph.Pole o) { return wires.contains(o); }
        @Override public boolean cutFrom(PoleGraph.Pole o) { return cut.contains(o); }
        @Override public boolean tiedTo(PoleGraph.Pole o) { return tied.contains(o); }
        @Override public boolean conducts() { return on; }
        @Override public Object net() { return net; }
    }

    private static final class Field {
        final List<Post> posts = new ArrayList<>();

        Post put(int x, int z, int reach) {
            return put(new Post(x, z, reach));
        }

        Post put(Post p) {
            posts.add(p);
            for (Post o : PoleGraph.string(p, posts)) wire(p, o, true);
            nets();
            return p;
        }

        void wire(Post a, Post b, boolean there) {
            if (there) {
                a.wires.add(b);
                b.wires.add(a);
            } else {
                a.wires.remove(b);
                b.wires.remove(a);
            }
        }

        void remove(Post p) {
            for (Post o : new ArrayList<>(p.wires)) wire(p, o, false);
            posts.remove(p);
            nets();
        }

        List<List<Post>> nets() {
            List<List<Post>> out = PoleGraph.nets(posts, p -> p.wires);
            for (List<Post> n : out) for (Post p : n) p.net = n;
            return out;
        }
    }

    static void string() {
        Field f = new Field();
        for (int i = 0; i < 6; i++) f.put(i * 4, 0, 8);
        for (Post p : f.posts) Check.that(p.wireCount() <= 2, "no cobweb in a row: " + p.wireCount());
        Check.equal(1, f.nets().size(), "one line, one network");
        Post far = f.put(40, 0, 8);
        Check.equal(0, far.wireCount(), "out of reach");
        Check.equal(0, f.put(50, 0, 20).wireCount(), "the shorter reach counts");
        // Whatever is built, nobody has too many, every wire is known at both ends, and poles in reach of each other hang together
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed);
            Field g = new Field();
            for (int i = 0; i < 80; i++) {
                if (g.posts.size() > 10 && r.nextInt(5) == 0) g.remove(g.posts.get(r.nextInt(g.posts.size())));
                int x = r.nextInt(60), z = r.nextInt(60);
                if (g.posts.stream().anyMatch(p -> p.x == x && p.z == z)) continue;
                g.put(x, z, r.nextInt(3) == 0 ? 20 : 8);
            }
            for (Post p : g.posts) {
                Check.that(p.wireCount() <= PoleGraph.MOST_WIRES, "too many wires");
                for (Post o : p.wires) Check.that(o.wires.contains(p) && PoleGraph.inReach(p, o), "a wire has two ends, and is not too long");
            }
            Post last = new Post(30, 30, 8);
            if (g.posts.stream().anyMatch(p -> p.x == 30 && p.z == 30)) continue;
            g.put(last);
            for (Post o : g.posts) {
                if (PoleGraph.inReach(last, o) && o.wireCount() < PoleGraph.MOST_WIRES) Check.that(o.net == last.net || last.wireCount() >= PoleGraph.NEW_WIRES, "a new pole joins what it reaches, seed " + seed);
            }
        }
    }

    static void switches() {
        Field f = new Field();
        for (int i = 0; i < 5; i++) f.put(i * 7, 0, 8);
        Post mid = f.posts.get(2);
        mid.on = false;
        List<List<Post>> nets = f.nets();
        Check.equal(3, nets.size(), "a pole that is off parts the line in two, and is alone");
        Check.equal(List.of(mid), nets.get(2), "the one that is off comes last");
        Check.equal(2, mid.wireCount(), "its wires stay up");
        mid.on = true;
        Check.equal(1, f.nets().size(), "and joins it again");
        for (Post p : f.posts) p.on = false;
        Check.equal(5, f.nets().size(), "all off: everyone for itself");
    }

    static void byHand() {
        Field f = new Field();
        Post a = f.put(0, 0, 8), b = f.put(6, 0, 8), c = f.put(12, 0, 8);
        f.wire(b, c, false);
        b.cut.add(c);
        Check.equal(2, f.nets().size(), "cut in two");
        // Built again with only one end knowing: not joined, and not round the corner either
        f.remove(c);
        Post again = new Post(12, 0, 8);
        b.cut.clear();
        b.cut.add(again);
        f.put(again);
        Check.equal(0, again.wireCount(), "a cut wire stays down when a pole is built again");
        // Tied ones come first, whatever stands between
        Field g = new Field();
        Post d = g.put(0, 0, 20), e = g.put(8, 0, 20), t = new Post(16, 0, 20);
        d.tied.add(t);
        g.put(t);
        Check.that(t.wires.contains(d) && t.wires.contains(e), "tied by hand, and strung as usual");
        Post loose = new Post(30, 0, 8);
        d.tied.add(loose);
        g.put(loose);
        Check.that(!loose.wires.contains(d), "no longer than it may be");
        Check.that(a.wires.contains(b), "nobody else touched");
    }

    /** Block by block: a pole covers a machine if one of the machine's blocks lies in its cube. */
    static void covers() {
        Random r = new Random(3);
        for (int i = 0; i < 4000; i++) {
            int supply = r.nextBoolean() ? 3 : 5, x = r.nextInt(17) - 8, y = r.nextInt(17) - 8, z = r.nextInt(17) - 8, radius = r.nextInt(3), height = 1 + r.nextInt(6);
            boolean want = false;
            for (int a = x - radius; a <= x + radius; a++) {
                for (int b = y; b < y + height; b++) {
                    for (int c = z - radius; c <= z + radius; c++) want |= Math.abs(a) <= supply && Math.abs(b) <= supply && Math.abs(c) <= supply;
                }
            }
            Check.equal(want, PoleGraph.covers(40, 7, -9, supply, 40 + x, 7 + y, z - 9, radius, height), "covered");
        }
    }

    static void hands() {
        Check.equal(1, Hand.size(1, 1, 0), "one by one");
        Check.equal(3, Hand.size(1, 1, 2), "three with everything");
        Check.equal(24, Hand.size(12, 6, 2), "a bulk arm's");
        Check.equal(12, Hand.size(12, 6, -3), "never less than it starts with");
        double steps = 0;
        for (Tech t : TechTree.all()) steps += t.bonus().getOrDefault(TechTree.ARM_LOAD, 0.0);
        Check.equal(2.0, steps, "the book has two steps");
        // Something that comes every n ticks: it waits for a fuller hand, but always goes
        for (int every = 1; every < 60; every++) {
            int has = 1, quiet = 0, waited = 0;
            while (!Hand.full(has, 12, quiet, 8, waited)) {
                waited++;
                quiet++;
                if (waited % every == 0) {
                    has++;
                    quiet = 0;
                }
            }
            Check.that(waited <= Hand.LONGEST, "waits for ever at one in " + every);
            Check.that(every > 2 || has >= 12, "fills up at one in " + every + ": " + has);
            Check.that(every <= 8 || waited <= 8, "doesn't wait for what is slow: " + every);
        }
        Check.that(Hand.full(5, 5, 0, 8, 0) && Hand.full(1, 1, 0, 0, 0), "nothing more to come, nothing to wait for");
    }

    private PoleChecks() {}
}
