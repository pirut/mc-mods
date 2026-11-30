package io.github.pirut.chunks3.gen;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.util.NamedThreads;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;

/**
 * Layouts made in the background on demand, one at a time on one low-priority daemon thread, and kept: what
 * {@link FarStructures} lays out for far columns. A layout asked for and not known is queued and the asker gets null;
 * once made it is kept (or, when there is nothing to show, its key is) and {@code done} hears of it.
 *
 * <ul>
 *   <li>Bounded to demand: at most {@link #QUEUE} wait, the oldest dropped first, and one nobody asked for again in
 *       {@code staleNanos} is dropped unmade.</li>
 *   <li>One lifecycle: {@link #close} is final and cancels what waits; the layout being made notices at its next
 *       {@link Work#make} check and is thrown away.</li>
 *   <li>Invalidation (a {@code /reload}): {@link #invalidate} drops every layout kept and every key known to have
 *       none, and a layout begun before it is thrown away when done rather than kept.</li>
 *   <li>A layout that fails is discarded whole and its key not tried again until the next invalidation.</li>
 * </ul>
 */
final class FarLayouts<V> {
    /** Most keys waiting; the oldest go first when more are asked for. */
    static final int QUEUE = 256;
    private static final int KEPT = 2048, NONE = 1 << 16;

    /** Makes one layout; checks {@code cancelled} as it goes (between chunks), throwing {@link CancellationException}. */
    interface Work<V> {
        @Nullable V make(long key, BooleanSupplier cancelled);
    }

    private final Work<V> work;
    private final Consumer<V> done;
    private final long staleNanos;
    private final Map<Long, V> kept = new LinkedHashMap<>(256, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, V> eldest) { return size() > KEPT; }
    };
    private final LongOpenHashSet none = new LongOpenHashSet();
    /** Keys waiting, by when last asked for, oldest asked first. */
    private final LinkedHashMap<Long, long[]> queue = new LinkedHashMap<>();
    private final Object lock = new Object();
    private final Thread worker;
    /** Raised by {@link #invalidate}; a layout made under an older one is thrown away. Guarded by {@link #lock}. */
    private long generation;
    /** The key being made, and whether it was asked for meanwhile; guarded by {@link #lock}. */
    private long making = Long.MIN_VALUE;
    private boolean askedWhileMaking;
    private volatile boolean closed;
    /** Made, dropped unasked, failed, and thrown away (cancelled or invalidated), for diagnostics and tests. */
    final AtomicLong made = new AtomicLong(), dropped = new AtomicLong(), failed = new AtomicLong(), discarded = new AtomicLong();

    FarLayouts(String name, Work<V> work, Consumer<V> done, long staleNanos) {
        this.work = work;
        this.done = done;
        this.staleNanos = staleNanos;
        worker = NamedThreads.daemon(name, Thread.MIN_PRIORITY).newThread(this::run);
        worker.start();
    }

    /** The layout for a key if made; otherwise null, and the key is queued (or marked as still wanted). Any thread. */
    @Nullable V get(long key) {
        synchronized (lock) {
            V known = kept.get(key);
            if (known != null || closed || none.contains(key)) return known;
            if (key == making) {
                // Being made already: not queued beside itself; asked again if that make is thrown away.
                askedWhileMaking = true;
                return null;
            }
            long[] asked = queue.get(key);
            if (asked != null) {
                asked[0] = System.nanoTime();
                return null;
            }
            if (queue.size() >= QUEUE) {
                Iterator<long[]> oldest = queue.values().iterator();
                oldest.next();
                oldest.remove();
                dropped.incrementAndGet();
            }
            queue.put(key, new long[]{System.nanoTime()});
            lock.notifyAll();
            return null;
        }
    }

    /** Forgets every layout made and every key known to have none; one being made is thrown away when done. Any thread. */
    void invalidate() {
        synchronized (lock) {
            generation++;
            kept.clear();
            none.clear();
        }
    }

    /** Stops for good: what waits is dropped, the layout being made is cancelled, and the thread ends. Any thread. */
    void close() {
        synchronized (lock) {
            if (closed) return;
            closed = true;
            queue.clear();
            lock.notifyAll();
        }
        worker.interrupt();
    }

    boolean closed() { return closed; }
    int waiting() { synchronized (lock) { return queue.size(); } }
    Thread worker() { return worker; }

    private void run() {
        while (true) {
            long key, startedIn;
            synchronized (lock) {
                while (!closed && queue.isEmpty()) {
                    try { lock.wait(); }
                    catch (InterruptedException stop) { if (closed) return; }
                }
                if (closed) return;
                Iterator<Map.Entry<Long, long[]>> first = queue.entrySet().iterator();
                Map.Entry<Long, long[]> next = first.next();
                first.remove();
                key = next.getKey();
                if (System.nanoTime() - next.getValue()[0] > staleNanos) {
                    dropped.incrementAndGet();
                    continue;
                }
                startedIn = generation;
                making = key;
                askedWhileMaking = false;
            }
            final long started = startedIn;
            BooleanSupplier cancelled = () -> {
                if (closed) return true;
                synchronized (lock) { return generation != started; }
            };
            V layout;
            try {
                layout = work.make(key, cancelled);
            } catch (CancellationException stopped) {
                discarded.incrementAndGet();
                synchronized (lock) { finishMaking(key, true); }
                continue;
            } catch (RuntimeException failure) {
                // Discarded whole: never kept as made, and not tried again until the next invalidation.
                failed.incrementAndGet();
                Cubic.LOGGER.debug("A far layout was left out ({})", String.valueOf(failure));
                synchronized (lock) {
                    boolean current = !closed && generation == started;
                    if (current) addNone(key);
                    finishMaking(key, !current);
                }
                continue;
            }
            synchronized (lock) {
                if (closed || generation != started) {
                    discarded.incrementAndGet();
                    finishMaking(key, true);
                    continue;
                }
                finishMaking(key, false);
                if (layout != null) kept.put(key, layout);
                else addNone(key);
            }
            if (layout != null) {
                made.incrementAndGet();
                done.accept(layout);
            }
        }
    }

    /** The key is made no more; thrown away, it is queued again if it was asked for meanwhile. Holds {@link #lock}. */
    private void finishMaking(long key, boolean thrownAway) {
        boolean again = thrownAway && askedWhileMaking && !closed;
        making = Long.MIN_VALUE;
        askedWhileMaking = false;
        if (again && !queue.containsKey(key)) queue.put(key, new long[]{System.nanoTime()});
    }

    private void addNone(long key) {
        if (none.size() >= NONE) none.clear();
        none.add(key);
    }
}
