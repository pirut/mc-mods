package io.github.pirut.clamorworks.core.logic;

import java.util.Arrays;

/** What a node hears: the cables of both colours added up. Only good while the node is thinking; {@link #copy} lasts. */
public final class In {
    private static final Tally SILENT = new Tally();

    private Tally a = SILENT, b = SILENT;
    /** Counted twice, as it is on both cables and comes from the listener itself. */
    private Signals twice = Signals.NONE;
    private final Walk walk = new Walk();

    In over(SignalGraph.Net blue, SignalGraph.Net yellow, Signals own) {
        a = blue == null ? SILENT : blue.total;
        b = yellow == null ? SILENT : yellow.total;
        twice = own;
        return this;
    }

    /** For tests and screens: hears exactly this. */
    public static In of(Signals s) {
        In in = new In();
        in.a = new Tally();
        in.a.add(s, 1);
        return in;
    }

    private long raw(int key) {
        long n = a.get(key) + (b == SILENT ? 0 : b.get(key));
        return twice.isEmpty() ? n : n - twice.get(key);
    }

    public int get(int key) {
        return Signals.clamp(raw(key));
    }

    public int sum() {
        long n = a.all + b.all;
        for (int c : twice.counts) n -= c;
        return Signals.clamp(n);
    }

    public int kinds() {
        if (b == SILENT && twice.isEmpty()) return a.live;
        int n = 0;
        for (Walk w = walk(); w.next(); ) n++;
        return n;
    }

    /** 0 on an empty cable. */
    public int most() {
        int m = Integer.MIN_VALUE;
        for (Walk w = walk(); w.next(); ) m = Math.max(m, w.count);
        return m == Integer.MIN_VALUE ? 0 : m;
    }

    public int least() {
        int m = Integer.MAX_VALUE;
        for (Walk w = walk(); w.next(); ) m = Math.min(m, w.count);
        return m == Integer.MAX_VALUE ? 0 : m;
    }

    /** Goes through every signal that isn't 0. One walk at a time. */
    public Walk walk() {
        walk.at = -1;
        return walk;
    }

    public final class Walk {
        private int at;
        public int key, count;

        public boolean next() {
            int na = a.keys.length, nb = b == SILENT ? 0 : b.keys.length;
            while (++at < na + nb) {
                int k = at < na ? a.keys[at] : b.keys[at - na];
                if (k < 0) continue;
                // On both: told of when its turn comes in the first
                if (at >= na && a.get(k) != 0) continue;
                if (at < na && a.sums[at] == 0) continue;
                long n = raw(k);
                if (n == 0) continue;
                key = k;
                count = Signals.clamp(n);
                return true;
            }
            return false;
        }
    }

    public Signals copy() {
        Pad p = new Pad();
        for (Walk w = walk(); w.next(); ) p.add(w.key, w.count);
        return p.done();
    }

    /** Collects numbers and makes them into {@link Signals}. */
    public static final class Pad {
        private int[] keys = new int[8];
        private long[] counts = new long[8];
        private int n;

        public void add(String signal, long count) {
            add(Sig.key(signal), count);
        }

        void add(int key, long count) {
            if (count == 0) return;
            if (n == keys.length) {
                keys = Arrays.copyOf(keys, n * 2);
                counts = Arrays.copyOf(counts, n * 2);
            }
            keys[n] = key;
            counts[n++] = count;
        }

        public void clear() {
            n = 0;
        }

        /** Sorted, each signal once. Empties the pad. */
        public Signals done() {
            if (n == 0) return Signals.NONE;
            if (n == 1) {
                n = 0;
                return Signals.of(keys[0], counts[0]);
            }
            sort(0, n - 1);
            int out = 0;
            int[] k = new int[n], c = new int[n];
            for (int i = 0; i < n; ) {
                int key = keys[i];
                long sum = 0;
                for (; i < n && keys[i] == key; i++) sum += counts[i];
                if (sum == 0) continue;
                k[out] = key;
                c[out++] = Signals.clamp(sum);
            }
            int had = n;
            n = 0;
            if (out == 0) return Signals.NONE;
            return out == had ? new Signals(k, c) : new Signals(Arrays.copyOf(k, out), Arrays.copyOf(c, out));
        }

        private void sort(int from, int to) {
            while (to - from > 12) {
                int mid = keys[from + to >>> 1], i = from, j = to;
                while (i <= j) {
                    while (keys[i] < mid) i++;
                    while (keys[j] > mid) j--;
                    if (i <= j) swap(i++, j--);
                }
                if (j - from < to - i) {
                    sort(from, j);
                    from = i;
                } else {
                    sort(i, to);
                    to = j;
                }
            }
            for (int i = from + 1; i <= to; i++) for (int j = i; j > from && keys[j - 1] > keys[j]; j--) swap(j, j - 1);
        }

        private void swap(int i, int j) {
            int k = keys[i];
            keys[i] = keys[j];
            keys[j] = k;
            long c = counts[i];
            counts[i] = counts[j];
            counts[j] = c;
        }
    }
}
