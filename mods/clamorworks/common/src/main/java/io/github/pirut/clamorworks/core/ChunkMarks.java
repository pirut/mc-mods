package io.github.pirut.clamorworks.core;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** One mark for each chunk of a world that has it, 32 x 32 of them at a time, so that a world somebody has travelled far in stays small. */
public final class ChunkMarks {
    private static final int WORDS = 16;
    private final Map<Long, long[]> regions = new HashMap<>();

    public boolean has(int cx, int cz) {
        long[] bits = regions.get(region(cx, cz));
        int i = place(cx, cz);
        return bits != null && (bits[i >> 6] >>> i & 1) != 0;
    }

    public void put(int cx, int cz) {
        int i = place(cx, cz);
        regions.computeIfAbsent(region(cx, cz), k -> new long[WORDS])[i >> 6] |= 1L << i;
    }

    public int size() {
        int n = 0;
        for (long[] bits : regions.values()) for (long b : bits) n += Long.bitCount(b);
        return n;
    }

    public long[] save() {
        long[] out = new long[regions.size() * (WORDS + 1)];
        int n = 0;
        for (Map.Entry<Long, long[]> e : regions.entrySet()) {
            out[n++] = e.getKey();
            for (long b : e.getValue()) out[n++] = b;
        }
        return out;
    }

    /** Replaces everything by what {@link #save} gave. */
    public void load(long[] saved) {
        regions.clear();
        for (int i = 0; i + WORDS < saved.length; i += WORDS + 1) regions.put(saved[i], Arrays.copyOfRange(saved, i + 1, i + 1 + WORDS));
    }

    private static long region(int cx, int cz) {
        return (long) (cx >> 5) << 32 | cz >> 5 & 0xFFFFFFFFL;
    }

    private static int place(int cx, int cz) {
        return (cz & 31) << 5 | cx & 31;
    }
}
