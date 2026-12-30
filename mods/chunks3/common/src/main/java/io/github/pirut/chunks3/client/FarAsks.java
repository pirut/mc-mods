package io.github.pirut.chunks3.client;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.Arrays;

/**
 * Every request sent for a column and not accounted for, whether it is still waited for or not: one repeated for its
 * place in the server's queue, or let go of as too old or left behind, may be answered all the same. Which of them an
 * answer is for cannot be told, so it is taken for the oldest, until as many answers have come as requests went out or
 * the oldest is a minute old. Taken for too old a one, a column is asked for once more than it need be (see
 * {@link FarUnsure}); taken for too new a one, what was built meanwhile would never show. Render thread only.
 */
final class FarAsks {
    /** No request: longer ago than any. */
    static final int NONE = Integer.MIN_VALUE / 2;
    /**
     * A request a minute old is not waited for: the server never answers it, or has it waiting still. No answer is on
     * its way for that long, as a connection silent for half of it is closed.
     */
    static final int LONGEST = 1200;
    /** By key, the ticks of its requests, oldest first. */
    private final Long2ObjectOpenHashMap<int[]> out = new Long2ObjectOpenHashMap<>();
    private int pruned = 1 << 14;

    void asked(LongList keys, int now) {
        for (int i = 0; i < keys.size(); i++) {
            long key = keys.getLong(i);
            int[] before = live(out.get(key), now), ticks = Arrays.copyOf(before, before.length + 1);
            ticks[before.length] = now;
            out.put(key, ticks);
        }
        if (out.size() < pruned) return;
        out.long2ObjectEntrySet().removeIf(entry -> live(entry.getValue(), now).length == 0);
        pruned = Math.max(1 << 14, 2 * out.size());
    }

    /** An answer came: the tick of the request it is taken for, or {@link #NONE} if there is none it can be for. */
    int answered(long key, int now) {
        int[] ticks = live(out.remove(key), now);
        if (ticks.length == 0) return NONE;
        // It may have been for any of them. The newest is struck off, so those left are each no newer than what is out.
        if (ticks.length > 1) out.put(key, Arrays.copyOf(ticks, ticks.length - 1));
        return ticks[0];
    }

    /** Whether a request made less than {@code within} ticks ago is not accounted for. */
    boolean recent(long key, int within, int now) {
        int[] ticks = out.get(key);
        return ticks != null && now - ticks[ticks.length - 1] < within;
    }

    int size() { return out.size(); }

    private static final int[] NOTHING = {};

    private static int[] live(int[] ticks, int now) {
        if (ticks == null) return NOTHING;
        int old = 0;
        while (old < ticks.length && now - ticks[old] > LONGEST) old++;
        return old == 0 ? ticks : Arrays.copyOfRange(ticks, old, ticks.length);
    }
}
