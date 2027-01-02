package io.github.pirut.clamorworks.core.access;

import java.util.Objects;
import java.util.function.ObjIntConsumer;

/**
 * Other mods' pipes put things in and take them out. On one loader they do it at once, after asking what would happen; on the other they
 * do a whole chain of it first and then say whether all of it counts. Our machines only know "try" and "do". This stands between: it
 * never promises what the machine wouldn't do, and does nothing before it is sure to count.
 *
 * <p>One of these belongs to each thing that holds something (a machine, a network of pipes, a train), not to each side of it: two pipes
 * at the same tank must not both be promised its last drop.
 */
public final class Exchange<K> {
    /** A machine as pipes see it. Asked the same twice, with nothing in between, it has to answer the same. */
    public interface Port<K> {
        /** Puts up to {@code n} in; returns how many went in, or with {@code simulate} would. */
        int put(K kind, int n, boolean simulate);

        /** Takes up to {@code n} out; returns how many came. */
        int take(K kind, int n, boolean simulate);
    }

    /** What has been promised and not done yet: one kind of thing, one way. */
    public record Deal<K>(Port<K> port, K kind, int in, int out) {
        boolean none() {
            return in == 0 && out == 0;
        }
    }

    private final Deal<K> nothing = new Deal<>(null, null, 0, 0);
    private Deal<K> open = nothing;

    /** How many of {@code n} really go in: what a machine says to many at once need not hold for those it would take. */
    public static <K> int canPut(Port<K> port, K kind, int n) {
        int can = n;
        for (int i = 0; i < 8 && can > 0; i++) {
            int would = Math.max(0, Math.min(can, port.put(kind, can, true)));
            if (would == can) return can;
            can = would;
        }
        return 0;
    }

    public static <K> int canTake(Port<K> port, K kind, int n) {
        int can = n;
        for (int i = 0; i < 8 && can > 0; i++) {
            int would = Math.max(0, Math.min(can, port.take(kind, can, true)));
            if (would == can) return can;
            can = would;
        }
        return 0;
    }

    // ------------------------------------------------------------------ at once

    /** For loaders that ask and then do. Returns how many went in. */
    public static <K> int put(Port<K> port, K kind, int n, boolean simulate) {
        int can = canPut(port, kind, n);
        return simulate || can == 0 ? can : port.put(kind, can, false);
    }

    public static <K> int take(Port<K> port, K kind, int n, boolean simulate) {
        int can = canTake(port, kind, n);
        return simulate || can == 0 ? can : port.take(kind, can, false);
    }

    // ------------------------------------------------------------------ promised first

    /** Whether something else has been promised already, so nothing more can be for now. */
    private boolean busy(Port<K> port, K kind, boolean in) {
        return !open.none() && ((open.in > 0) != in || !Objects.equals(open.port, port) || !Objects.equals(open.kind, kind));
    }

    /** Promises to take up to {@code n} more in; returns how many. */
    public int promiseIn(Port<K> port, K kind, int n) {
        if (n <= 0 || busy(port, kind, true)) return 0;
        int all = canPut(port, kind, (int) Math.min(Integer.MAX_VALUE, (long) open.in + n)), more = all - open.in;
        if (more <= 0) return 0;
        open = new Deal<>(port, kind, all, 0);
        return more;
    }

    public int promiseOut(Port<K> port, K kind, int n) {
        if (n <= 0 || busy(port, kind, false)) return 0;
        int all = canTake(port, kind, (int) Math.min(Integer.MAX_VALUE, (long) open.out + n)), more = all - open.out;
        if (more <= 0) return 0;
        open = new Deal<>(port, kind, 0, all);
        return more;
    }

    /** For going back to if it comes to nothing after all. */
    public Deal<K> now() {
        return open;
    }

    public void back(Deal<K> to) {
        open = to;
    }

    /**
     * It counts: does what was promised. Nothing has happened in between, so it always can. If some machine breaks its word all the same,
     * what it didn't take goes to {@code spill} instead of being lost.
     *
     * @return how many are missing that were given away already; always 0 unless a machine breaks its word
     */
    public int settle(ObjIntConsumer<K> spill) {
        Deal<K> d = open;
        open = nothing;
        if (d.in > 0) {
            int left = d.in - d.port.put(d.kind, d.in, false);
            if (left > 0) spill.accept(d.kind, left);
        }
        return d.out > 0 ? Math.max(0, d.out - d.port.take(d.kind, d.out, false)) : 0;
    }
}
