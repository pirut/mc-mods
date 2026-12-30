package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.far.Far;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * The held columns the server may have forgotten this player has. It sends an edited column again only to players who
 * have it, and forgets the ones farther from a player than {@link Far#near}; what was built there since would never
 * show, as a held column is not asked for. So a column that was that far away is unsure, and is asked for once more
 * when the view wants it again. Only the planner's thread uses this.
 */
final class FarUnsure {
    /** Columns nearer than the server forgets that count as far already: it and this side never see the player in the same place. */
    static final int MARGIN = 16;
    /** Was far away; and wanted again since, so to be asked for until its answer comes. */
    private static final byte LEFT = 1, ASK = 2;
    private final Long2ByteOpenHashMap state = new Long2ByteOpenHashMap();

    /** Whether the server cannot have forgotten a column by now, the player having stood at bx, bz. */
    static boolean near(long key, int bx, int bz) {
        int level = Far.level(key), reach = Far.SLACK - MARGIN;
        return Math.abs(Far.x(key) - Far.column(bx, level)) <= reach && Math.abs(Far.z(key) - Far.column(bz, level)) <= reach;
    }

    /** The server just sent this column, or it is held no longer. */
    void sure(long key) { state.remove(key); }

    /** Marks those of the columns {@code held} that were far from any of the places the player {@code stood} at, x and z in turn. */
    void stood(LongSet held, int[] stood) {
        for (LongIterator it = held.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            for (int i = 0; i < stood.length; i += 2) {
                if (near(key, stood[i], stood[i + 1])) continue;
                left(key);
                break;
            }
        }
    }

    /** Marks every column: what the server sent of them was lost count of. */
    void all(LongSet held) {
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
}
