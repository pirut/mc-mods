package io.github.pirut.clamorworks.core.ledger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the works made and used. Things are told apart by the same names as signals: item ids, {@code fluid:water}, and for
 * the rest the {@code stat:} names below, which count in hundredths.
 */
public final class Ledger {
    /** Averages over time, told once a second with {@link #level}. */
    public static final String POWER_MADE = "stat:power_made", POWER_WANTED = "stat:power_wanted", POWER_USED = "stat:power_used",
            POWER_STORED = "stat:power_stored", POWER_ROOM = "stat:power_room", POWER_DRONES = "stat:power_drones";
    /** Added up as it happens. */
    public static final String NOISE = "stat:noise", LOST = "stat:lost", FELLED = "stat:felled";
    private static final double FINE = 100;

    /** Made and used of one thing. */
    public static final class Entry {
        public final String id;
        public final Series made, used;

        private Entry(String id, Series made, Series used) {
            this.id = id;
            this.made = made;
            this.used = used;
        }
    }

    /** One line of the ledger: amounts a minute. */
    public record Row(String id, double made, double used, long totalMade, long totalUsed) {}

    private final Map<String, Entry> entries = new TreeMap<>();
    private long now;

    /** Seconds since the beginning. */
    public long now() {
        return now;
    }

    /** Once a second. */
    public void second() {
        now++;
    }

    public Entry entry(String id) {
        return entries.computeIfAbsent(id, k -> new Entry(k, new Series(), new Series()));
    }

    /** Null if nothing was ever counted. */
    public Entry find(String id) {
        return entries.get(id);
    }

    public void made(String id, long n) {
        entry(id).made.add(now, n);
    }

    public void used(String id, long n) {
        entry(id).used.add(now, n);
    }

    /** For the stats: this much now, be it for a second (power) or once (noise). */
    public void level(String stat, double value) {
        entry(stat).made.add(now, Math.round(value * FINE));
    }

    public static boolean isStat(String id) {
        return id.startsWith("stat:");
    }

    /** Everything but the stats, the busiest first. What has been quiet for the whole span comes last, by name. */
    public List<Row> rows(Span span) {
        List<Row> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (isStat(e.id)) continue;
            out.add(new Row(e.id, e.made.perSecond(now, span) * 60, e.used.perSecond(now, span) * 60, e.made.total(), e.used.total()));
        }
        out.sort((a, b) -> {
            int c = Double.compare(Math.max(b.made, b.used), Math.max(a.made, a.used));
            return c != 0 ? c : a.id.compareTo(b.id);
        });
        return out;
    }

    /** A line for the graph: amounts a minute, oldest first; NaN before the beginning. */
    public float[] graph(String id, boolean made, Span span) {
        return graph(id, made, span, 60);
    }

    /** The same for a stat told with {@link #level}: its average value. */
    public float[] levels(String stat, Span span) {
        return graph(stat, true, span, 1 / FINE);
    }

    private float[] graph(String id, boolean made, Span span, double times) {
        Entry e = entries.get(id);
        int[] time = Series.seconds(now, span);
        long[] sums = e == null ? new long[time.length] : (made ? e.made : e.used).sums(now, span);
        float[] out = new float[time.length];
        for (int i = 0; i < out.length; i++) out[i] = time[i] == 0 ? Float.NaN : (float) (sums[i] * times / time[i]);
        return out;
    }

    /** A stat that is added up as it happens, over the span. */
    public double sum(String stat, Span span) {
        Entry e = entries.get(stat);
        if (e == null) return 0;
        long n = 0;
        for (long s : e.made.sums(now, span)) n += s;
        return n / FINE;
    }

    public double total(String stat) {
        Entry e = entries.get(stat);
        return e == null ? 0 : e.made.total() / FINE;
    }

    // ------------------------------------------------------------------ saving

    public Iterable<Entry> entries() {
        return entries.values();
    }

    public void load(long now) {
        this.now = Math.max(0, now);
        entries.clear();
    }

    public void load(String id, long[] made, long[] used) {
        entries.put(id, new Entry(id, Series.load(made), Series.load(used)));
    }
}
