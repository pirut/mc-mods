package io.github.pirut.clamorworks.core.drone;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/**
 * Which towers stay awake, and their land loaded, for work in places where nobody is. Never more land than is allowed, and none for work that
 * doesn't get on: whatever is ordered, it ends.
 *
 * @param <W> a piece of work
 * @param <T> a tower
 */
public final class Vigil<W, T> {
    /** Ticks a piece of work may keep land loaded without anything being done for it. */
    public static final int IDLE = 2400;
    /** Chunks each way round a tower's own that it takes. */
    public static final int ROUND = 3;

    /** What has to be remembered of each piece of work. */
    public static final class Watch {
        private int seen = -1;
        private long since;
    }

    private final Function<W, Watch> watch;
    private final Function<W, Integer> left;
    private final Function<W, Collection<T>> towers;
    private final ToLongFunction<T> chunk;

    /**
     * @param left   blocks to go; 0 = done
     * @param towers those it takes, asked only for work that may have some
     * @param chunk  where a tower stands: see {@link #chunk}
     */
    public Vigil(Function<W, Watch> watch, Function<W, Integer> left, Function<W, Collection<T>> towers, ToLongFunction<T> chunk) {
        this.watch = watch;
        this.left = left;
        this.towers = towers;
        this.chunk = chunk;
    }

    public static long chunk(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    /**
     * The towers to be kept awake from now until this is asked again, in a second or so.
     *
     * @param works what there is to do, the oldest first
     * @param most  chunks that all of them may take together
     */
    public Set<T> awake(Iterable<W> works, int most, long now) {
        Set<T> out = new LinkedHashSet<>();
        Set<Long> land = new HashSet<>();
        for (W w : works) {
            Watch o = watch.apply(w);
            int n = left.apply(w);
            if (n <= 0) continue;
            if (n != o.seen) {
                o.seen = n;
                o.since = now;
            }
            if (now - o.since > IDLE) continue;
            boolean got = false;
            for (T t : towers.apply(w)) {
                if (out.contains(t)) continue;
                long at = chunk.applyAsLong(t);
                Set<Long> more = new HashSet<>();
                for (int x = -ROUND; x <= ROUND; x++) {
                    for (int z = -ROUND; z <= ROUND; z++) {
                        long c = chunk((int) (at >> 32) + x, (int) at + z);
                        if (!land.contains(c)) more.add(c);
                    }
                }
                if (land.size() + more.size() > most) break;
                land.addAll(more);
                out.add(t);
                got = true;
            }
            // Its time runs only while it has land of its own. Until then it waits for those before it, which isn't its fault
            if (!got) o.since = now;
        }
        return out;
    }
}
