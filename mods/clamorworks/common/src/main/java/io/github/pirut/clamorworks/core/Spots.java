package io.github.pirut.clamorworks.core;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Block positions as one number, for maps and sets: the same as the game's own {@code BlockPos.asLong} wherever that can tell two positions
 * apart. It has 12 bits for the height, so in worlds taller than 4096 blocks a machine on a mountain would be taken for one in a valley. Heights
 * it can't hold are kept here instead: the 512-block piece of the world such a position lies in gets a number of its own, for as long as the game
 * runs.
 *
 * <p>So these numbers are for this run of the game only. Anything that is saved or sent goes through {@link #out} and {@link #in}, which
 * write the true height; where all heights are ordinary that changes nothing. Any thread.
 */
public final class Spots {
    /** Heights the game's own number can hold; one more, -2048, marks all others. */
    public static final int LOWEST = -2047, HIGHEST = 2047;
    private static final int MARK = -2048;
    private static final long X = 0x3FFFFFFL, Y = 0xFFFL;
    /** Bits of a position inside its piece of the world, for each of the three directions. */
    private static final int IN = 9, MASK = (1 << IN) - 1, MOST = 1 << 52 - 3 * IN;

    private static final ConcurrentHashMap<Long, Integer> NUMBERS = new ConcurrentHashMap<>();
    /** The pieces by their number. Only ever replaced by a longer one or added to at the end, before the number is handed out. */
    private static volatile long[] pieces = new long[64];
    private static int count;

    public static long key(int x, int y, int z) {
        if (y >= LOWEST && y <= HIGHEST) return pack(x, y, z);
        long piece = (long) (x >> IN & 0x1FFFF) << 40 | (long) (z >> IN & 0x1FFFF) << 23 | y >> IN & 0x7FFFFF;
        Integer n = NUMBERS.get(piece);
        if (n == null) n = add(piece);
        return ((long) n << 3 * IN | (long) (x & MASK) << 2 * IN | (long) (y & MASK) << IN | z & MASK) << 12 | MARK & Y;
    }

    private static synchronized int add(long piece) {
        Integer known = NUMBERS.get(piece);
        if (known != null) return known;
        if (count == MOST) throw new IllegalStateException("Too many places above or below the usual heights");
        long[] all = count == pieces.length ? Arrays.copyOf(pieces, count * 2) : pieces;
        all[count] = piece;
        pieces = all;
        NUMBERS.put(piece, count);
        return count++;
    }

    public static int x(long key) {
        if (!tall(key)) return (int) (key >> 38);
        return (int) (pieces[number(key)] << 7 >> 47) << IN | (int) (key >> 12 + 2 * IN) & MASK;
    }

    public static int y(long key) {
        if (!tall(key)) return (int) (key << 52 >> 52);
        return (int) (pieces[number(key)] << 41 >> 41) << IN | (int) (key >> 12 + IN) & MASK;
    }

    public static int z(long key) {
        if (!tall(key)) return (int) (key << 26 >> 38);
        return (int) (pieces[number(key)] << 24 >> 47) << IN | (int) (key >> 12) & MASK;
    }

    /** The position a few blocks from another. */
    public static long move(long key, int dx, int dy, int dz) {
        return key(x(key) + dx, y(key) + dy, z(key) + dz);
    }

    /** Whether it is one of those the game's own number has no room for. */
    public static boolean tall(long key) {
        return (key & Y) == (MARK & Y);
    }

    private static int number(long key) {
        return (int) (key >>> 12 + 3 * IN);
    }

    private static long pack(int x, int y, int z) {
        return (x & X) << 38 | (z & X) << 12 | y & Y;
    }

    // ------------------------------------------------------------------ saving and sending

    /** These positions as they can be saved or sent: one number each, and two for those of unusual height. */
    public static long[] out(long[] keys) {
        int tall = 0;
        for (long k : keys) if (tall(k)) tall++;
        if (tall == 0) return keys;
        long[] out = new long[keys.length + tall];
        int n = 0;
        for (long k : keys) {
            out[n++] = tall(k) ? pack(x(k), MARK, z(k)) : k;
            if (tall(k)) out[n++] = y(k);
        }
        return out;
    }

    /** What {@link #out} was given. */
    public static long[] in(long[] saved) {
        int tall = 0;
        for (int i = 0; i < saved.length; i++) {
            if (!tall(saved[i])) continue;
            tall++;
            i++;
        }
        if (tall == 0) return saved;
        long[] keys = new long[saved.length - tall];
        int n = 0;
        for (int i = 0; i < saved.length; i++) {
            long k = saved[i];
            // A mark with nothing after it: cut off, and worth nothing
            if (tall(k)) k = key((int) (k >> 38), ++i < saved.length ? (int) saved[i] : 0, (int) (k << 26 >> 38));
            keys[n++] = k;
        }
        return keys;
    }

    private Spots() {}
}
