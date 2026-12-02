package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Feud;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Decides one night's snapshot away from the server thread (blueprint F6). The server starts it after the night,
 * applies what it returns on a later tick, and never waits longer than the time limit: if the job fails or is late,
 * the same snapshot is decided where the server is, with the same seed, so nothing is lost and nothing differs.
 */
public final class StrategyRunner {
    private final Feud.PendingStrategy job;
    private final Strategist local;
    private final CompletableFuture<List<Strategist.Decision>> future;
    /** Why the last {@link #result} fell back to deciding locally, or null. */
    private String fellBack;

    private StrategyRunner(Feud.PendingStrategy job, Strategist local, CompletableFuture<List<Strategist.Decision>> future) {
        this.job = job;
        this.local = local;
        this.future = future;
    }

    /** Starts deciding {@code job} with {@code remote} on {@code executor}; {@code local} is the fallback. */
    public static StrategyRunner start(Feud.PendingStrategy job, Strategist remote, Strategist local, Executor executor) {
        return new StrategyRunner(job, local, CompletableFuture.supplyAsync(() -> job.decide(remote), executor));
    }

    public static StrategyRunner start(Feud.PendingStrategy job, Strategist strategist) {
        return start(job, strategist, strategist, java.util.concurrent.ForkJoinPool.commonPool());
    }

    public Feud.PendingStrategy job() {
        return job;
    }

    public boolean ready() {
        return future.isDone();
    }

    /**
     * The decisions: the job's, if it finishes within {@code timeoutMillis}, or else the same snapshot decided here.
     */
    public List<Strategist.Decision> result(long timeoutMillis) {
        try {
            List<Strategist.Decision> got = future.get(Math.max(0, timeoutMillis), TimeUnit.MILLISECONDS);
            if (got != null) return got;
            fellBack = "no answer";
        } catch (TimeoutException e) {
            future.cancel(true);
            fellBack = "too slow";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fellBack = "interrupted";
        } catch (Exception e) {
            fellBack = String.valueOf(e.getCause() != null ? e.getCause() : e);
        }
        return job.decide(local);
    }

    public String fellBack() {
        return fellBack;
    }
}
