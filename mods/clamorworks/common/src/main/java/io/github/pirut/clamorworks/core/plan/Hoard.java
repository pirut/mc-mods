package io.github.pirut.clamorworks.core.plan;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongConsumer;

/**
 * Packed plans by their number, with an end to the room they take: for all together, and for what one player brought. When there is no room
 * for a new one, those go that weren't used for the longest time: the player's own if their share is used up, else those of whoever keeps
 * the most. So nobody can push out what belongs to others by bringing more and more.
 */
public final class Hoard {
    /** What even the smallest one counts as: so there is an end to their number too. */
    public static final int LEAST = 4096;

    private record Kept(byte[] bytes, UUID owner) {
        long weight() {
            return Math.max(LEAST, bytes.length);
        }
    }

    /** For {@link #each}. {@code owner} may be null. */
    public interface Each {
        void plan(long id, byte[] bytes, UUID owner);
    }

    private final long most, share;
    private final LongConsumer gone;
    /** The one that wasn't used for the longest time first. */
    private final LinkedHashMap<Long, Kept> all = new LinkedHashMap<>(64, 0.75f, true);
    /** Bytes by owner; nobody is one too. */
    private final Map<UUID, Long> has = new HashMap<>();
    private long weight;

    /**
     * @param most  bytes for all
     * @param share bytes for what one player brought
     * @param gone  told the number of each that goes
     */
    public Hoard(long most, long share, LongConsumer gone) {
        this.most = most;
        this.share = share;
        this.gone = gone;
    }

    /** Keeps one; it is there afterwards in any case. False if it was there before: then it stays with whoever brought it first, and counts as used. */
    public boolean put(long id, byte[] bytes, UUID owner) {
        if (all.get(id) != null) return false;
        Kept k = new Kept(bytes, owner);
        long w = k.weight();
        while (owner != null && has.containsKey(owner) && has.get(owner) + w > share) remove(oldest(owner));
        while (!all.isEmpty() && weight + w > most) remove(oldest(richest(owner, w)));
        all.put(id, k);
        has.merge(owner, w, Long::sum);
        weight += w;
        return true;
    }

    /** Who keeps the most of those who keep anything, if {@code owner} is about to bring so much more. */
    private UUID richest(UUID owner, long more) {
        UUID who = null;
        long n = -1;
        for (Map.Entry<UUID, Long> e : has.entrySet()) {
            long k = e.getValue() + (Objects.equals(e.getKey(), owner) ? more : 0);
            if (k <= n) continue;
            n = k;
            who = e.getKey();
        }
        return who;
    }

    private long oldest(UUID owner) {
        for (Map.Entry<Long, Kept> e : all.entrySet()) if (Objects.equals(e.getValue().owner, owner)) return e.getKey();
        throw new IllegalStateException("the sums are wrong");
    }

    public void remove(long id) {
        Kept k = all.remove(id);
        if (k == null) return;
        long w = k.weight();
        weight -= w;
        // Nothing left: then they aren't listed at all
        has.computeIfPresent(k.owner, (o, n) -> n == w ? null : n - w);
        gone.accept(id);
    }

    /** Null if it isn't there. Counts as using it. */
    public byte[] get(long id) {
        Kept k = all.get(id);
        return k == null ? null : k.bytes;
    }

    /** All of them, the one that wasn't used for the longest time first. */
    public void each(Each out) {
        all.forEach((id, k) -> out.plan(id, k.bytes, k.owner));
    }

    public int size() {
        return all.size();
    }

    /** Bytes that count, of all together. */
    public long weight() {
        return weight;
    }
}
