package io.github.pirut.chunks3;

import io.github.pirut.chunks3.gen.CubeGenerator;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * When to try a failed cube again (Earth Platform #309's engine half): a failure the generator calls missing data
 * ({@link io.github.pirut.chunks3.gen.CubeGenerator#missingData}, asked of each cause in the chain) backs off from 5 s to
 * 60 s, any other from 30 s to 5 min; never permanently, and never saved. A cube made at last is forgotten. Logging is
 * limited per kind of failure (its root cause's class and top frame). Bounded, oldest first out. Owner thread only.
 */
final class FailureRetries {
    static final int MAX_ENTRIES = 8192;
    static final int LOG_RATE_LIMIT_TICKS = 200;
    private static final int MAX_LOG_SIGNATURES = 64;
    /** 5 s, 10 s, 20 s, 40 s, then 60 s. */
    static final int[] TRANSIENT_BACKOFF_TICKS = {100, 200, 400, 800, 1200};
    /** 30 s, 2 min, then 5 min. */
    static final int[] DETERMINISTIC_BACKOFF_TICKS = {600, 2400, 6000};

    record RetryState(int attempts, int nextRetryTick, boolean deterministic) {}

    private final int maxEntries;
    private final Predicate<Throwable> missingData;
    private final Long2ObjectLinkedOpenHashMap<RetryState> states;
    private final LinkedHashMap<String, Integer> lastLogBySignature = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) { return size() > MAX_LOG_SIGNATURES; }
    };

    /** One that only asks to be asked again is missing something for now, whether or not the generator says that as well. */
    static FailureRetries of(CubeGenerator generator) {
        return new FailureRetries(failure -> generator.missingData(failure) || generator.askAgain(failure));
    }

    FailureRetries(Predicate<Throwable> missingData) { this(missingData, MAX_ENTRIES); }

    FailureRetries(Predicate<Throwable> missingData, int maxEntries) {
        this.missingData = missingData;
        this.maxEntries = Math.max(1, maxEntries);
        this.states = new Long2ObjectLinkedOpenHashMap<>(Math.min(64, this.maxEntries));
    }

    /** Whether any failure in the chain is missing data, by the test given; a cycle in the chain ends the walk. */
    boolean isTransient(@Nullable Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cur = failure; cur != null && seen.add(cur); cur = cur.getCause()) {
            try { if (missingData.test(cur)) return true; }
            catch (RuntimeException broken) { return false; }
        }
        return false;
    }

    /** The deepest cause of a failure, with a cycle guard. */
    static Throwable rootCause(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable deepest = failure;
        for (Throwable cur = failure; cur != null && seen.add(cur); cur = cur.getCause()) deepest = cur;
        return deepest;
    }

    static String signature(@Nullable Throwable failure) {
        if (failure == null) return "null";
        Throwable root = rootCause(failure);
        StackTraceElement[] trace = root.getStackTrace();
        return root.getClass().getName() + "@" + (trace != null && trace.length > 0 ? trace[0].toString() : "no-stack");
    }

    /** Whether a cube that failed must wait still. */
    boolean isBlocked(long key, int tick) {
        RetryState state = states.getAndMoveToLast(key);
        return state != null && tick < state.nextRetryTick();
    }

    /** Records a failure: one more attempt, and the tick after which the cube may be asked for again. */
    RetryState recordFailure(long key, int tick, @Nullable Throwable failure) {
        boolean deterministic = !isTransient(failure);
        RetryState previous = states.get(key);
        int attempts = previous == null ? 1 : previous.attempts() + 1;
        int[] schedule = deterministic ? DETERMINISTIC_BACKOFF_TICKS : TRANSIENT_BACKOFF_TICKS;
        RetryState next = new RetryState(attempts, tick + schedule[Math.min(attempts - 1, schedule.length - 1)], deterministic);
        states.putAndMoveToLast(key, next);
        while (states.size() > maxEntries) states.removeFirst();
        return next;
    }

    /** The cube was made: its next failure starts the backoff over. */
    void recordSuccess(long key) { states.remove(key); }

    /** Whether to log this failure: once per {@link #LOG_RATE_LIMIT_TICKS} for each kind. */
    boolean shouldLog(int tick, @Nullable Throwable failure) {
        String signature = signature(failure);
        Integer last = lastLogBySignature.get(signature);
        if (last != null && tick - last < LOG_RATE_LIMIT_TICKS) return false;
        lastLogBySignature.put(signature, tick);
        return true;
    }

    @Nullable RetryState state(long key) { return states.get(key); }

    int size() { return states.size(); }
}
