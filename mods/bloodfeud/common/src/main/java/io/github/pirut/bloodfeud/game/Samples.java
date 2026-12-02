package io.github.pirut.bloodfeud.game;

import java.util.Arrays;

/** Test bridge only: times in nanoseconds, one per tick, since the last perf reset. */
final class Samples {
    private long[] values = new long[4096];
    private int count;

    void add(long nanos) {
        if (count == values.length) values = Arrays.copyOf(values, values.length * 2);
        values[count++] = nanos;
    }

    void reset() {
        count = 0;
    }

    int count() {
        return count;
    }

    /** {p50, p95, p99, max} in milliseconds. */
    double[] millis() {
        long[] s = Arrays.copyOf(values, count);
        Arrays.sort(s);
        if (s.length == 0) return new double[4];
        return new double[]{at(s, 0.50), at(s, 0.95), at(s, 0.99), s[s.length - 1] / 1e6};
    }

    private static double at(long[] s, double q) {
        return s[Math.min(s.length - 1, (int) Math.floor(q * s.length))] / 1e6;
    }
}
