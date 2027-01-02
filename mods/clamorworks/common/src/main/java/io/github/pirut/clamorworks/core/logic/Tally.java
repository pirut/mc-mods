package io.github.pirut.clamorworks.core.logic;

import java.util.Arrays;

/** Running totals by signal. Exact: what was added can be taken away again. */
final class Tally {
    private static final int EMPTY = -1;
    int[] keys = new int[8];
    long[] sums = new long[8];
    private int used;
    /** Signals whose total isn't 0, and all totals added up. */
    int live;
    long all;

    Tally() {
        Arrays.fill(keys, EMPTY);
    }

    void add(Signals s, int times) {
        for (int i = 0; i < s.keys.length; i++) add(s.keys[i], (long) s.counts[i] * times);
    }

    private void add(int key, long n) {
        int i = find(key);
        if (keys[i] == EMPTY) {
            if (used * 2 >= keys.length) {
                grow();
                i = find(key);
            }
            keys[i] = key;
            used++;
        }
        long before = sums[i], now = before + n;
        sums[i] = now;
        all += n;
        if (before == 0 && now != 0) live++;
        else if (before != 0 && now == 0) live--;
    }

    long get(int key) {
        return sums[find(key)];
    }

    /** The place of a key, or the empty one it would go to. The total there is 0 if it is empty. */
    private int find(int key) {
        int mask = keys.length - 1, i = key * 0x9E3779B1 >>> 7 & mask;
        while (keys[i] != key && keys[i] != EMPTY) i = i + 1 & mask;
        return i;
    }

    /** Signals come and go: what has gone back to 0 is left behind here. */
    private void grow() {
        int[] k = keys;
        long[] s = sums;
        int size = 8;
        while (size < (live + 1) * 4) size *= 2;
        keys = new int[size];
        sums = new long[size];
        Arrays.fill(keys, EMPTY);
        used = 0;
        for (int i = 0; i < k.length; i++) {
            if (k[i] == EMPTY || s[i] == 0) continue;
            int at = find(k[i]);
            keys[at] = k[i];
            sums[at] = s[i];
            used++;
        }
    }
}
