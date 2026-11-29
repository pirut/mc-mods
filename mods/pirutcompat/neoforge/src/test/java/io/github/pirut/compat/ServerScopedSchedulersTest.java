package io.github.pirut.compat;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class ServerScopedSchedulersTest {
    private final ServerScopedSchedulers<Object> registry =
        new ServerScopedSchedulers<>(LoggerFactory.getLogger("test"), "test-sched-");
    private final Object serverA = new Object();
    private final Object serverB = new Object();

    @AfterEach
    void cleanUp() {
        registry.close(serverA);
        registry.close(serverB);
    }

    /** Documents the bug being fixed: a plain pool throws when cleanup lands between creation and first schedule. */
    @Test
    void plainExecutorThrowsWhenShutDownBeforeFirstSchedule() {
        ScheduledExecutorService plain = Executors.newScheduledThreadPool(1);
        plain.shutdownNow();
        assertThrows(
            RejectedExecutionException.class,
            () -> plain.scheduleAtFixedRate(() -> {}, 0, 10, TimeUnit.MILLISECONDS)
        );
    }

    /** The reviewer's race: cleanup runs after pool creation but before the first scheduleAtFixedRate. */
    @Test
    void cleanupBetweenCreateAndFirstScheduleIsAQuietNoOp() throws Exception {
        ScheduledExecutorService scheduler = registry.create(serverA, 1);
        assertEquals(1, registry.close(serverA));

        AtomicBoolean ran = new AtomicBoolean();
        ScheduledFuture<?> future = assertDoesNotThrow(
            () -> scheduler.scheduleAtFixedRate(() -> ran.set(true), 0, 10, TimeUnit.MILLISECONDS)
        );
        Thread.sleep(60);
        assertFalse(ran.get(), "a task submitted after shutdown must never run");
        assertNotNull(future);
        assertTrue(future.isCancelled());
        assertDoesNotThrow(() -> scheduler.schedule(() -> {}, 1, TimeUnit.MILLISECONDS));
        assertDoesNotThrow(() -> scheduler.execute(() -> {}));
    }

    /** A broadcast created after the final cleanup for its server must not poll or hold the server. */
    @Test
    void schedulerCreatedAfterCloseIsBornShutDownAndQuiet() throws Exception {
        registry.close(serverA);
        ScheduledExecutorService late = registry.create(serverA, 1);
        assertTrue(late.isShutdown());

        AtomicInteger runs = new AtomicInteger();
        assertDoesNotThrow(() -> late.scheduleAtFixedRate(runs::incrementAndGet, 0, 5, TimeUnit.MILLISECONDS));
        Thread.sleep(60);
        assertEquals(0, runs.get());
    }

    /** Singleplayer: the old world's stop must never touch the next world's schedulers. */
    @Test
    void closingOneServerNeverTouchesANewerServer() throws Exception {
        ScheduledExecutorService forA = registry.create(serverA, 1);
        ScheduledExecutorService forB = registry.create(serverB, 1);

        assertEquals(1, registry.close(serverA));
        assertTrue(forA.isShutdown());
        assertFalse(forB.isShutdown());

        CountDownLatch ticked = new CountDownLatch(3);
        forB.scheduleAtFixedRate(ticked::countDown, 0, 5, TimeUnit.MILLISECONDS);
        assertTrue(ticked.await(2, TimeUnit.SECONDS), "server B's scheduler must keep running");

        // And a late create for A after B started is still scoped to A.
        assertTrue(registry.create(serverA, 1).isShutdown());
        assertFalse(registry.create(serverB, 1).isShutdown());
    }

    @Test
    void sweepStopsCurrentSchedulersButKeepsTheServerOpen() {
        ScheduledExecutorService first = registry.create(serverA, 1);
        assertEquals(1, registry.sweep(serverA));
        assertTrue(first.isShutdown());
        assertFalse(registry.create(serverA, 1).isShutdown(), "stopping alone is not final");
        assertEquals(1, registry.close(serverA));
        assertEquals(0, registry.close(serverA), "close is idempotent");
    }

    @Test
    void threadsAreDaemonSoTheJvmCanAlwaysExit() throws Exception {
        for (Object owner : new Object[] {serverA, null}) {
            ScheduledExecutorService scheduler = registry.create(owner, 1);
            AtomicBoolean daemon = new AtomicBoolean();
            CountDownLatch done = new CountDownLatch(1);
            scheduler.execute(() -> {
                daemon.set(Thread.currentThread().isDaemon());
                done.countDown();
            });
            assertTrue(done.await(2, TimeUnit.SECONDS));
            assertTrue(daemon.get());
            scheduler.shutdownNow();
        }
    }

    @Test
    void ownerlessSchedulerIsUntrackedButUsable() throws Exception {
        ScheduledExecutorService scheduler = registry.create(null, 1);
        CountDownLatch ran = new CountDownLatch(1);
        scheduler.execute(ran::countDown);
        assertTrue(ran.await(2, TimeUnit.SECONDS));
        assertEquals(0, registry.close(null));
        assertFalse(scheduler.isShutdown());
        scheduler.shutdownNow();
    }
}
