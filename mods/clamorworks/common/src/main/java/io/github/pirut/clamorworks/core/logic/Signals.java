package io.github.pirut.clamorworks.core.logic;

import java.util.Arrays;
import java.util.function.ObjIntConsumer;

/**
 * A number for each of some signals, never changed once made. What isn't there is 0, and nothing that is there is 0. Numbers stop at
 * plus and minus {@link #MOST}. Names are those of {@link Sig}.
 */
public final class Signals {
    public static final int MOST = 2_000_000_000;
    public static final Signals NONE = new Signals(new int[0], new int[0]);

    /** Sorted. */
    final int[] keys;
    final int[] counts;

    Signals(int[] keys, int[] counts) {
        this.keys = keys;
        this.counts = counts;
    }

    public static Signals of(String signal, long n) {
        return of(Sig.key(signal), n);
    }

    static Signals of(int key, long n) {
        return n == 0 ? NONE : new Signals(new int[] {key}, new int[] {clamp(n)});
    }

    static int clamp(long n) {
        return n > MOST ? MOST : n < -MOST ? -MOST : (int) n;
    }

    /** 0 if it isn't there. */
    public int get(String signal) {
        int k = Sig.find(signal);
        return k < 0 ? 0 : get(k);
    }

    int get(int key) {
        int i = Arrays.binarySearch(keys, key);
        return i < 0 ? 0 : counts[i];
    }

    /** How many different signals. */
    public int size() {
        return keys.length;
    }

    public boolean isEmpty() {
        return keys.length == 0;
    }

    public String signal(int i) {
        return Sig.name(keys[i]);
    }

    public int count(int i) {
        return counts[i];
    }

    /** In no particular order. */
    public void forEach(ObjIntConsumer<String> each) {
        for (int i = 0; i < keys.length; i++) each.accept(Sig.name(keys[i]), counts[i]);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Signals s && (s == this || Arrays.equals(keys, s.keys) && Arrays.equals(counts, s.counts));
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(keys) * 31 + Arrays.hashCode(counts);
    }

    @Override
    public String toString() {
        StringBuilder b = new StringBuilder("{");
        for (int i = 0; i < keys.length; i++) b.append(i == 0 ? "" : ", ").append(signal(i)).append(" ").append(counts[i]);
        return b.append("}").toString();
    }
}
