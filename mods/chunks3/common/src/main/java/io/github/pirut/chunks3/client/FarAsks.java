package io.github.pirut.chunks3.client;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;

/**
 * Which request an answer belongs to: the oldest it can. A request let go of (too old, or for a place left behind) may
 * still be answered, after the same column was asked for again, and that answer was made for the first request: what it
 * holds may be older than what the server has forgotten since (see {@link FarUnsure}). Taken for an older request than
 * it was made for, a column is asked for once more than it need be. Render thread only.
 */
final class FarAsks {
    /** No request, as {@code FarRenderer}'s table of open ones has it: longer ago than any. */
    static final int NONE = Integer.MIN_VALUE / 2;
    /** No answer is on its way for longer than this, a minute: a connection silent for half of that is closed. */
    static final int LONGEST = 1200;
    /** By key, the ticks of the oldest and the newest request let go of and not answered. */
    private final Long2LongOpenHashMap late = new Long2LongOpenHashMap();
    private int pruned = 1 << 14;

    /** A request made at tick {@code asked} is not waited for any more. */
    void letGo(long key, int asked, int now) {
        int oldest = asked;
        if (late.containsKey(key)) {
            int before = (int) (late.get(key) >> 32);
            if (now - before <= LONGEST) oldest = Math.min(oldest, before);
        }
        late.put(key, pack(oldest, asked));
        if (late.size() < pruned) return;
        late.long2LongEntrySet().removeIf(entry -> now - (int) entry.getLongValue() > LONGEST);
        pruned = Math.max(1 << 14, 2 * late.size());
    }

    /** An answer came: the tick of the request it is taken for, {@code asked} being that of the open one, or {@link #NONE}. */
    int answered(long key, int asked, int now) {
        if (late.isEmpty() || !late.containsKey(key)) return asked;
        long ticks = late.remove(key);
        int oldest = (int) (ticks >> 32), newest = (int) ticks;
        if (now - newest > LONGEST) return asked;
        if (now - oldest > LONGEST) oldest = newest;
        // The requests after it may be answered yet.
        if (asked != NONE) late.put(key, pack(oldest == newest ? asked : newest, asked));
        else if (oldest != newest) late.put(key, pack(newest, newest));
        return oldest;
    }

    private static long pack(int oldest, int newest) { return (long) oldest << 32 | newest & 0xFFFFFFFFL; }
}
