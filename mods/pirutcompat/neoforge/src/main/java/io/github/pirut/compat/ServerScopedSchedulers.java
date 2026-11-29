package io.github.pirut.compat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;

/**
 * Tracks daemon schedulers per owner (a server instance in production) so stopping one owner can never touch another
 * owner's schedulers, and so a scheduler created for an owner that is already closed is born shut down and quiet.
 *
 * <p>Free of Minecraft types on purpose, so it can be unit tested with plain executors.
 *
 * @param <K> the owner key, compared by identity-like {@code equals} (a {@code MinecraftServer} does not override it)
 */
final class ServerScopedSchedulers<K> {
    private static final class Group {
        final List<ScheduledExecutorService> schedulers = new ArrayList<>();
        boolean closed;
    }

    private final Logger logger;
    private final String threadPrefix;
    private final AtomicInteger threadId = new AtomicInteger(1);
    // Weak keys so a finished server is never kept alive by this registry, even if its stopped event never fired.
    private final Map<K, Group> groups = Collections.synchronizedMap(new WeakHashMap<>());

    ServerScopedSchedulers(Logger logger, String threadPrefix) {
        this.logger = logger;
        this.threadPrefix = threadPrefix;
    }

    /**
     * Creates a daemon scheduler owned by {@code owner}. A {@code null} owner (no server known) gets an untracked
     * daemon scheduler, which still cannot block JVM exit. An owner that is already closed gets a scheduler that is
     * already shut down: submitting to it is a quiet no-op, never a {@code RejectedExecutionException}.
     */
    ScheduledExecutorService create(K owner, int corePoolSize) {
        ScheduledThreadPoolExecutor scheduler = newScheduler(corePoolSize);
        if (owner == null) {
            return scheduler;
        }
        synchronized (groups) {
            Group group = groups.computeIfAbsent(owner, key -> new Group());
            if (group.closed) {
                scheduler.shutdownNow();
                logger.debug("Owner already closed; created a shut-down scheduler that ignores submissions");
            } else {
                group.schedulers.removeIf(ScheduledExecutorService::isShutdown);
                group.schedulers.add(scheduler);
            }
        }
        return scheduler;
    }

    /** Shuts down the owner's current schedulers but still accepts new ones. Returns how many were stopped. */
    int sweep(K owner) {
        return shutdownAll(owner, false);
    }

    /**
     * Final cleanup: shuts down the owner's schedulers and marks it closed, so later {@link #create} calls for it get
     * a shut-down scheduler. Other owners are untouched. Returns how many live schedulers were stopped.
     */
    int close(K owner) {
        return shutdownAll(owner, true);
    }

    private int shutdownAll(K owner, boolean markClosed) {
        if (owner == null) {
            return 0;
        }
        List<ScheduledExecutorService> toStop;
        synchronized (groups) {
            Group group = groups.get(owner);
            if (group == null) {
                if (markClosed) {
                    group = new Group();
                    group.closed = true;
                    groups.put(owner, group);
                }
                return 0;
            }
            if (markClosed) {
                group.closed = true;
            }
            toStop = new ArrayList<>(group.schedulers);
            group.schedulers.clear();
        }
        int stopped = 0;
        for (ScheduledExecutorService scheduler : toStop) {
            if (!scheduler.isShutdown()) {
                scheduler.shutdownNow();
                stopped++;
            }
        }
        return stopped;
    }

    private ScheduledThreadPoolExecutor newScheduler(int corePoolSize) {
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, threadPrefix + threadId.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        RejectedExecutionHandler quiet = (task, executor) -> {
            // Submitted after shutdown: drop it and cancel the returned future instead of throwing.
            if (task instanceof Future<?> future) {
                future.cancel(false);
            }
            logger.debug("Ignored a task submitted to a shut-down scheduler");
        };
        return new ScheduledThreadPoolExecutor(corePoolSize, factory, quiet);
    }
}
