package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.far.Far;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * The held columns the server may have forgotten this player has. It sends an edited column again only to players who
 * have it, and forgets the ones farther from a player than {@link Far#near}; what was built there since would never
 * show, as a held column is not asked for. So a column that was that far away is unsure.
 *
 * <p>The server counts a player as having a column from when it sends it, and nothing it sent is on its way for longer
 * than {@link FarAsks#LONGEST}. So whatever comes makes a column sure if the player was near it for that long before,
 * and until now. That is why an unsure column is asked for twice: when the view wants it again, which shows what was
 * built meanwhile, and once the player has been near it for that long, which makes it sure. No count is kept of what
 * was asked for and answered: any request may be lost, and columns come unasked. Only the planner's thread uses this.
 */
final class FarUnsure {
    /**
     * Columns nearer than the server forgets that count as far already, and at least this many blocks, as it and this
     * side never see the player in the same place: 16 columns of the finest level are flown over in half a second.
     */
    static final int MARGIN = 16, MARGIN_BLOCKS = 1024;
    /**
     * Was far away; wanted again since, so to be asked for until something comes; and shown as it was after that, so to
     * be asked for once more when the player has been near for long enough.
     */
    private static final int LEFT = 1, ASK = 2, SHOWN = 3;
    /** By key, the tick until which it was far or in doubt, in the upper half, and which of those three it is. */
    private final Long2LongOpenHashMap marks = new Long2LongOpenHashMap();
    /**
     * Where the player has been: the tick of coming to a place, x and z in turn; each held until the next. Up to and at
     * tick {@link #known} it is not known, or does not count.
     */
    private final IntArrayList stood = new IntArrayList();
    private int known = FarAsks.NONE;
    private static final int PLACES = 4096;
    /**
     * Columns held once and thrown away since. The server does not know, and may have sent what was built on one just
     * before it forgot it: what comes of these is not new land. They are let go of once the player has been far from
     * them for {@link #SWEEP} ticks: the least and greatest x and z the player has been at since the last look, at tick
     * {@link #swept}, tell.
     */
    private final LongOpenHashSet dropped = new LongOpenHashSet();
    private static final int SWEEP = 2 * FarAsks.LONGEST;
    private int swept = FarAsks.NONE, minX, maxX, minZ, maxZ;

    private static long pack(int until, int state) { return (long) until << 32 | state; }
    private static int until(long mark) { return (int) (mark >> 32); }
    private static int state(long mark) { return (int) mark; }

    /** How many columns from the player the server cannot have forgotten one by now. */
    static int reach(int level) { return Far.SLACK - Math.max(MARGIN, (MARGIN_BLOCKS - 1 >> 4 + level) + 1); }

    /** Whether the server cannot have forgotten a column by now, the player having stood at bx, bz. */
    static boolean near(long key, int bx, int bz) {
        int level = Far.level(key), reach = reach(level);
        return Math.abs(Far.x(key) - Far.column(bx, level)) <= reach && Math.abs(Far.z(key) - Far.column(bz, level)) <= reach;
    }

    /** It is held no longer. */
    void gone(long key) {
        marks.remove(key);
        dropped.add(key);
    }

    private void sweep(int[] went) {
        for (int i = 0; i < went.length; i += 3) {
            minX = Math.min(minX, went[i + 1]);
            maxX = Math.max(maxX, went[i + 1]);
            minZ = Math.min(minZ, went[i + 2]);
            maxZ = Math.max(maxZ, went[i + 2]);
        }
        int now = went[went.length - 3];
        if (now - swept < SWEEP) return;
        if (swept != FarAsks.NONE) dropped.removeIf(key -> {
            int level = Far.level(key), reach = Far.SLACK + MARGIN, x = Far.x(key), z = Far.z(key);
            return x - reach > Far.column(maxX, level) || x + reach < Far.column(minX, level)
                    || z - reach > Far.column(maxZ, level) || z + reach < Far.column(minZ, level);
        });
        swept = now;
        minX = maxX = went[went.length - 2];
        minZ = maxZ = went[went.length - 1];
    }

    /**
     * The player {@code went} to these places since last told, tick, x and z in turn: marks those of the columns
     * {@code held} that were far from any of them, or from the one before them, which was left only then.
     */
    void stood(LongSet held, int[] went) {
        if (went.length == 0) return;
        int before = stood.size() - 3;
        boolean any = before >= 0;
        int beforeX = any ? stood.getInt(before + 1) : 0, beforeZ = any ? stood.getInt(before + 2) : 0;
        for (int i = 0; i < went.length; i += 3) {
            int end = stood.size();
            if (end == 0 || stood.getInt(end - 2) != went[i + 1] || stood.getInt(end - 1) != went[i + 2]) stood.addElements(end, went, i, 3);
        }
        sweep(went);
        if (stood.size() > 6 * PLACES) {
            doubt(stood.getInt(3 * PLACES));
            stood.removeElements(0, 3 * PLACES);
        }
        for (LongIterator it = held.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            // The last one is what counts.
            int i = went.length - 3;
            while (i >= 0 && near(key, went[i + 1], went[i + 2])) i -= 3;
            if (i >= 0) far(key, i + 3 < went.length ? went[i + 3] : went[i] + 1);
            else if (any && !near(key, beforeX, beforeZ)) far(key, went[0]);
        }
    }

    /**
     * The server sent a column, which came at tick {@code came}: asked for or not, that is all the same. It is sure if
     * the player was near it ever since it can have been sent. New land cannot have been sent before the first request
     * for it ({@link FarAsks#first}); in any other case, a {@link FarAsks#LONGEST} ago is the earliest.
     * If it is not sure and there was no request ({@link FarAsks#last}) since the player came near, it is still to be
     * asked for at once.
     *
     * @param fresh whether no column was held there, or only a stand-in
     */
    void answered(long key, boolean fresh, int first, int last, int came) {
        long mark = marks.get(key);
        // One that is sure stays so, and what is sent of it unasked says nothing else.
        if (mark == 0 && !fresh) return;
        int since = came - FarAsks.LONGEST;
        // Held before, so sent before.
        boolean before = dropped.remove(key);
        if (fresh ? nearSince(key, before || first == FarAsks.NONE ? since : Math.max(first, since)) : since > known && until(mark) <= since) {
            marks.remove(key);
            return;
        }
        int until = fresh ? farUntil(key) : until(mark);
        marks.put(key, pack(until, last != FarAsks.NONE && last >= until ? SHOWN : LEFT));
    }

    /** Whether the player was near it from tick {@code since} on, with nothing in doubt. */
    private boolean nearSince(long key, int since) { return since > known && farUntil(key, since) <= since; }

    private int farUntil(long key) { return Math.max(known + 1, farUntil(key, known)); }

    /** The tick of coming near it for the last time, or {@code since} if that is longer ago. */
    private int farUntil(long key, int since) {
        for (int i = stood.size() - 3; i >= 0; i -= 3) {
            if (!near(key, stood.getInt(i + 1), stood.getInt(i + 2)))
                return i + 3 < stood.size() ? stood.getInt(i + 3) : stood.getInt(stood.size() - 3) + 1;
            if (stood.getInt(i) <= since) break;
        }
        return since;
    }

    /** Nothing that can have been sent until tick {@code now} makes anything sure. */
    void doubt(int now) { known = Math.max(known, now); }

    /** Marks every column: what the server sent of them was lost count of, and where the player was until tick {@code now}. */
    void all(LongSet held, int now) {
        doubt(now);
        for (LongIterator it = held.iterator(); it.hasNext(); ) left(it.nextLong(), now);
    }

    /** Marks one column: nothing that can have been sent until tick {@code now} settles it. */
    void left(long key, int now) { far(key, now + 1); }

    /** Marks one column as far, or in doubt, until the player came near at tick {@code until}. One being asked for goes on being asked for. */
    private void far(long key, int until) {
        long mark = marks.get(key);
        marks.put(key, pack(mark == 0 ? until : Math.max(until, until(mark)), state(mark) == ASK ? ASK : LEFT));
    }

    /**
     * Whether to ask for a held column the view wants, the player at bx, bz at tick {@code now}; {@code kept} if the
     * view had not wanted it for a while. One a zoomed view goes on looking at from afar is not asked for at every plan,
     * though the server forgets it at once.
     */
    boolean ask(long key, boolean kept, int bx, int bz, int now) {
        long mark = marks.get(key);
        switch (state(mark)) {
            case ASK: return true;
            case SHOWN:
                int since = now - FarAsks.LONGEST;
                return since > known && until(mark) <= since;
            case LEFT:
                if (!kept && !near(key, bx, bz)) return false;
                marks.put(key, pack(until(mark), ASK));
                return true;
            default: return false;
        }
    }

    int size() { return marks.size(); }

    LongSet marked() { return marks.keySet(); }
}
