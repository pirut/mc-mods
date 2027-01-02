package io.github.pirut.clamorworks.core.ledger;

import java.util.Arrays;

/** What came together of one thing over time. Time is told to it in whole seconds and never goes back. */
public final class Series {
    private static final int N = Span.SLOTS, RINGS = Span.values().length, ALL = Span.ALL.ordinal();
    private static final Span[] SPANS = Span.values();

    private long total;
    /** One ring of slots after the other; slot k of a ring is for seconds k * slot .. and again N slots later. */
    private final long[] slots = new long[N * RINGS];
    /** The second these are true for, and how long the slots of ALL are. */
    private long at;
    private int stride = 1;

    /** How long a slot of ALL is when this many seconds have passed. */
    static int longSlot(long now) {
        int len = 1;
        while (now >= (long) len * N) len *= 2;
        return len;
    }

    private static int length(int ring, long now) {
        return ring == ALL ? longSlot(now) : SPANS[ring].slot;
    }

    /** Makes room for a new second. */
    private void catchUp(long now) {
        if (now <= at) return;
        for (int want = longSlot(now); stride < want; stride *= 2) {
            int base = ALL * N;
            for (int i = 0; i < N / 2; i++) slots[base + i] = slots[base + 2 * i] + slots[base + 2 * i + 1];
            Arrays.fill(slots, base + N / 2, base + N, 0);
        }
        for (int r = 0; r < ALL; r++) {
            long from = at / SPANS[r].slot, to = now / SPANS[r].slot;
            if (to - from >= N) Arrays.fill(slots, r * N, r * N + N, 0);
            else for (long s = from + 1; s <= to; s++) slots[r * N + (int) (s % N)] = 0;
        }
        at = now;
    }

    public void add(long now, long n) {
        catchUp(now);
        total += n;
        for (int r = 0; r < ALL; r++) slots[r * N + (int) (at / SPANS[r].slot % N)] += n;
        slots[ALL * N + (int) (at / stride)] += n;
    }

    public long total() {
        return total;
    }

    /** The sums of the slots, oldest first, the running one last. Those before the beginning are 0. */
    public long[] sums(long now, Span span) {
        catchUp(now);
        long[] out = new long[N];
        int r = span.ordinal();
        if (span == Span.ALL) {
            int have = (int) (at / stride) + 1;
            System.arraycopy(slots, ALL * N, out, N - have, have);
            return out;
        }
        long s = at / span.slot;
        for (int i = 0; i < N; i++) {
            long k = s - N + 1 + i;
            if (k >= 0) out[i] = slots[r * N + (int) (k % N)];
        }
        return out;
    }

    /** Seconds in each of those slots that have passed, the running second included; 0 for slots before the beginning. */
    public static int[] seconds(long now, Span span) {
        int len = length(span.ordinal(), now);
        int[] out = new int[N];
        long s = now / len;
        for (int i = 0; i < N; i++) {
            long k = s - N + 1 + i;
            if (k >= 0) out[i] = k == s ? (int) (now - s * len) + 1 : len;
        }
        return out;
    }

    /** On average in a second of the whole span. */
    public double perSecond(long now, Span span) {
        long sum = 0, time = 0;
        for (long n : sums(now, span)) sum += n;
        for (int n : seconds(now, span)) time += n;
        return (double) sum / Math.max(1, time);
    }

    /** True if nothing has come in over the last hour. */
    public boolean quiet(long now) {
        for (long n : sums(now, Span.HOUR)) if (n != 0) return false;
        return true;
    }

    // ------------------------------------------------------------------ saving

    public long[] save() {
        long[] out = new long[slots.length + 3];
        out[0] = total;
        out[1] = at;
        out[2] = stride;
        System.arraycopy(slots, 0, out, 3, slots.length);
        return out;
    }

    /** An empty one if the numbers are no good. */
    public static Series load(long[] s) {
        Series out = new Series();
        if (s.length != out.slots.length + 3 || s[1] < 0 || s[2] != longSlot(s[1])) return out;
        out.total = s[0];
        out.at = s[1];
        out.stride = (int) s[2];
        System.arraycopy(s, 3, out.slots, 0, out.slots.length);
        return out;
    }
}
