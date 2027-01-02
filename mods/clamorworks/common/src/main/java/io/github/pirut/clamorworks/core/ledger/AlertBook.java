package io.github.pirut.clamorworks.core.ledger;

import java.util.ArrayList;
import java.util.List;

/** The latest troubles, and which of them are worth telling. Kinds are small numbers, places are blocks, time is in ticks. */
public final class AlertBook {
    /** Blocks within which two of a kind are one and the same, ticks before it is told again, and after which it is over. */
    public static final int NEAR = 24, AGAIN = 20 * 60, OVER = 20 * 12;
    private static final int MOST = 64;

    public static final class Entry {
        /** Whose trouble it is. */
        public final int team;
        public final int kind, x, y, z;
        public final String what;
        public final long since;
        long last, told;
        int times = 1;

        private Entry(int team, int kind, int x, int y, int z, String what, long now) {
            this.team = team;
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.z = z;
            this.what = what;
            since = last = told = now;
        }

        /** The last time it happened, and how often it did. */
        public long last() {
            return last;
        }

        public int times() {
            return times;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    /** Notes it. Returns the entry if the players should be told now, null if they have been lately. */
    public Entry raise(int team, int kind, int x, int y, int z, String what, long now) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry e = entries.get(i);
            if (e.kind != kind || e.team != team || Math.abs(e.x - x) > NEAR || Math.abs(e.z - z) > NEAR || Math.abs(e.y - y) > NEAR) continue;
            e.last = now;
            e.times++;
            if (now - e.told < AGAIN) return null;
            e.told = now;
            return e;
        }
        Entry e = new Entry(team, kind, x, y, z, what, now);
        if (entries.size() == MOST) entries.remove(0);
        entries.add(e);
        return e;
    }

    /** Forgets what hasn't happened for so long that the next one is news again. */
    public void tidy(long now) {
        entries.removeIf(e -> now - e.last > AGAIN || e.last > now);
    }

    /** What is going on at the moment for a team, the newest last. */
    public List<Entry> going(int team, long now) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) if (e.team == team && now - e.last <= OVER) out.add(e);
        return out;
    }
}
