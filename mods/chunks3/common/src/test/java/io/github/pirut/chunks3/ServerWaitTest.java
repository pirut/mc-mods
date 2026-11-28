package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.github.pirut.chunks3.util.NamedThreads;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * The shape of {@link ServerCubeWorld#loadNow} on the server thread: the cube is made on a thread of its own while the
 * server thread runs queued tasks, so a generator that waits on server-thread work finishes, even with every worker
 * pool slot taken by work that waits on the server thread too.
 */
class ServerWaitTest {
    @Test void aGeneratorWaitingOnTheServerThreadFinishes() {
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            ConcurrentLinkedQueue<Runnable> serverTasks = new ConcurrentLinkedQueue<>();
            // The generator: asks the server thread for something (a vanilla chunk, say) and waits for it.
            Supplier<String> generate = () -> {
                CompletableFuture<String> chunk = new CompletableFuture<>();
                serverTasks.add(() -> chunk.complete("chunk"));
                return chunk.join() + " made into a cube";
            };
            // Every worker pool slot is taken by work that also waits on the server thread.
            ExecutorService workers = Executors.newFixedThreadPool(1, NamedThreads.daemon("test worker"));
            CountDownLatch busy = new CountDownLatch(1);
            CompletableFuture<String> stuck = CompletableFuture.supplyAsync(() -> { busy.countDown(); return generate.get(); }, workers);
            busy.await();
            ExecutorService sync = Executors.newCachedThreadPool(NamedThreads.daemon("test sync worker"));
            try {
                // The server thread (this one) needs two cubes now.
                CompletableFuture<String> first = CompletableFuture.supplyAsync(generate, sync), second = CompletableFuture.supplyAsync(generate, sync);
                CompletableFuture<Void> both = CompletableFuture.allOf(first, second);
                ServerWait.await(both::isDone, () -> {
                    Runnable task = serverTasks.poll();
                    if (task == null) return false;
                    task.run();
                    return true;
                });
                assertEquals("chunk made into a cube", first.join());
                assertEquals("chunk made into a cube", second.join());
                // The worker's request ran too, as it would between ticks.
                ServerWait.await(stuck::isDone, () -> { Runnable task = serverTasks.poll(); if (task != null) task.run(); return task != null; });
                assertEquals("chunk made into a cube", stuck.join());
            } finally {
                workers.shutdownNow();
                sync.shutdownNow();
            }
        });
    }
}
