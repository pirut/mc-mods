package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.far.Far;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * The held columns the server may have forgotten this player has. It sends an edited column again only to players who
 * have it, and forgets the ones farther from a player than {@link Far#near}; what was built there since would never
 * show, as a held column is not asked for. So a column that was that far away is unsure, and is asked for once more
 * when the view wants it again, until an answer comes to a request made since. Only the planner's thread uses this.
 */
final class FarUnsure {
    /**
     * Columns nearer than the server forgets that count as far already, and at least this many blocks, as it and this
     * side never see the player in the same place: 16 columns of the finest level are flown over in half a second.
     */
    static final int MARGIN = 16, MARGIN_BLOCKS = 1024;
    /** Was far away; and wanted again since, so to be asked for until its answer comes. */
    private static final byte LEFT = 1, ASK = 2;
    private final Long2ByteOpenHashMap state = new Long2ByteOpenHashMap();
    /**
     * Where the player has been: the tick of coming to a place, x and z in turn; each held until the next. Up to and at
     * tick {@link #known} it is not known, or does not count.
     */
    private final IntArrayList stood = new IntArrayList();
    private int known = FarAsks.NONE;
    private static final int PLACES = 4096;

    /** How many columns from the player the server cannot have forgotten one by now. */
    static int reach(int level) { return Far.SLACK - Math.max(MARGIN, (MARGIN_BLOCKS - 1 >> 4 + level) + 1); }

    /** Whether the server cannot have forgotten a column by now, the player having stood at bx, bz. */
    static boolean near(long key, int bx, int bz) {
        int level = Far.level(key), reach = reach(level);
        return Math.abs(Far.x(key) - Far.column(bx, level)) <= reach && Math.abs(Far.z(key) - Far.column(bz, level)) <= reach;
    }

    /** It is held no longer. */
    void gone(long key) { state.remove(key); }

    /**
     * The player {@code went} to these places since last told, tick, x and z in turn: marks those of the columns
     * {@code held} that were far from any of them.
     */
    void stood(LongSet held, int[] went) {
        for (int i = 0; i < went.length; i += 3) {
            int end = stood.size();
            if (end == 0 || stood.getInt(end - 2) != went[i + 1] || stood.getInt(end - 1) != went[i + 2]) stood.addElements(end, went, i, 3);
        }
        if (stood.size() > 6 * PLACES) {
            doubt(stood.getInt(3 * PLACES));
            stood.removeElements(0, 3 * PLACES);
        }
        for (LongIterator it = held.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            for (int i = 0; i < went.length; i += 3) {
                if (near(key, went[i + 1], went[i + 2])) continue;
                left(key);
                break;
            }
        }
    }

    /**
     * The server sent a column asked for at tick {@code asked}. It is sure if the player was near it when asking and
     * ever since. In any doubt it is not, and is asked for once more.
     */
    void answered(long key, int asked) {
        if (nearSince(key, asked)) state.remove(key);
        else state.put(key, LEFT);
    }

    /** From the last place back to the one held when tick {@code asked} came. */
    private boolean nearSince(long key, int asked) {
        if (asked <= known) return false;
        for (int i = stood.size() - 3; i >= 0; i -= 3) {
            if (!near(key, stood.getInt(i + 1), stood.getInt(i + 2))) return false;
            if (stood.getInt(i) <= asked) return true;
        }
        return true;
    }

    /** No request made until tick {@code now} makes anything sure. */
    void doubt(int now) { known = Math.max(known, now); }

    /** Marks every column: what the server sent of them was lost count of, and where the player was until tick {@code now}. */
    void all(LongSet held, int now) {
        doubt(now);
        for (LongIterator it = held.iterator(); it.hasNext(); ) left(it.nextLong());
    }

    /** Marks one column. */
    void left(long key) { state.putIfAbsent(key, LEFT); }

    /**
     * Whether to ask for a held column the view wants, the player at bx, bz; {@code kept} if the view had not wanted it
     * for a while. One a zoomed view goes on looking at from afar is not asked for at every plan, though the server
     * forgets it at once.
     */
    boolean ask(long key, boolean kept, int bx, int bz) {
        byte now = state.get(key);
        if (now == LEFT && (kept || near(key, bx, bz))) state.put(key, now = ASK);
        return now == ASK;
    }

    int size() { return state.size(); }

    LongSet marked() { return state.keySet(); }
}
