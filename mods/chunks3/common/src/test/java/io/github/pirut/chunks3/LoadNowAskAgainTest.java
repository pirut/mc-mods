package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.SharedConstants;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link ServerCubeWorld#loadNow} with a generator that asks to be asked again, on a world with just enough in it to load a
 * cube, whose server thread is the test's own.
 */
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class LoadNowAskAgainTest {
    private static final long KEY = CubeKey.pack(1, 2, 3);
    @TempDir Path save;
    private CubeStorage storage;
    private final ExecutorService workers = Executors.newCachedThreadPool();

    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach void close() throws Exception {
        workers.shutdownNow();
        if (storage != null) storage.close();
    }

    private static final class Again extends RuntimeException { Again() { super("still loading"); } }

    /** Never has a cube: it asks to be asked again, and answers nothing else of the engine's questions about failures. */
    private static class Asks implements CubeGenerator {
        final AtomicInteger calls = new AtomicInteger();
        @Override public String id() { return "asks"; }
        @Override public LevelChunkSection generate(int x, int y, int z) { calls.incrementAndGet(); throw new Again(); }
        @Override public boolean askAgain(Throwable failure) { return failure instanceof Again; }
        @Override public int surfaceY(int x, int z) { return 0; }
        @Override public void farColumn(int level, int x, int z, FarColumn out) {}
        @Override public int seaLevel() { return 0; }
    }

    private MinecraftServer server;

    private ServerCubeWorld world(CubeGenerator generator) throws Exception {
        server = make(GameTestServer.class);
        set(MinecraftServer.class, "serverThread", server, Thread.currentThread());
        set(MinecraftServer.class, "running", server, true);
        set(MinecraftServer.class, "levels", server, new HashMap<>());
        set(MinecraftServer.class, "profiler", server, InactiveProfiler.INSTANCE);
        set(MinecraftServer.class, "tickRateManager", server, make(ServerTickRateManager.class));
        set(BlockableEventLoop.class, "pendingRunnables", server, new java.util.concurrent.ConcurrentLinkedQueue<>());
        ServerLevel level = make(ServerLevel.class);
        set(ServerLevel.class, "server", level, server);
        ServerCubeWorld world = make(ServerCubeWorld.class);
        storage = new CubeStorage(save);
        set(CubeWorld.class, "cubes", world, new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>());
        set(ServerCubeWorld.class, "server", world, level);
        set(ServerCubeWorld.class, "generator", world, generator);
        set(ServerCubeWorld.class, "storage", world, storage);
        set(ServerCubeWorld.class, "untouchedStores", world, new ServerCubeWorld.UntouchedStoreQueue<Object>(() -> false, key -> null, null, entry -> true, (key, failure) -> { }));
        set(ServerCubeWorld.class, "syncRetries", world, new SyncRetries<>(new SyncRetries.Allowance(System::nanoTime, line -> { }), world.new Asking()));
        set(ServerCubeWorld.class, "pending", world, new PendingCubes());
        set(ServerCubeWorld.class, "failureRetries", world, FailureRetries.of(generator));
        set(ServerCubeWorld.class, "syncLoads", world, new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>());
        set(ServerCubeWorld.class, "syncWorkers", world, workers);
        set(ServerCubeWorld.class, "serverTasks", world, new ServerTasks(() -> { }));
        return world;
    }

    private static int failures(ServerCubeWorld world) throws Exception {
        var field = ServerCubeWorld.class.getDeclaredField("failures");
        field.setAccessible(true);
        return field.getInt(world);
    }

    private static PendingCubes pending(ServerCubeWorld world) throws Exception {
        var field = ServerCubeWorld.class.getDeclaredField("pending");
        field.setAccessible(true);
        return (PendingCubes) field.get(world);
    }

    @Test void aWorkersAnswerIsStillTakenAfterALoadGaveUp() throws Exception {
        Asks generator = new Asks();
        ServerCubeWorld world = world(generator);
        assertTrue(pending(world).add(KEY));
        assertNull(world.loadNow(1, 2, 3));
        assertTrue(generator.calls.get() > 1 && failures(world) == 1);
        assertTrue(pending(world).contains(KEY), "still asked for");
        assertTrue(pending(world).result(KEY), "and not stale when it comes");
    }

    @Test void aWorkersAnswerIsStillTakenAfterALoadFailed() throws Exception {
        ServerCubeWorld world = world(new Asks() {
            @Override public LevelChunkSection generate(int x, int y, int z) { calls.incrementAndGet(); throw new IllegalStateException("broken"); }
        });
        assertTrue(pending(world).add(KEY));
        assertNull(world.loadNow(1, 2, 3));
        assertEquals(1, failures(world));
        assertTrue(pending(world).result(KEY));
    }

    /** A task of the server's own, run while a try hangs, wants the same cube: it waits no longer than the one around it. */
    @Test void aNestedLoadKeepsToTheLimitOfTheOneAroundIt() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        List<Object> nested = new ArrayList<>();
        ServerCubeWorld[] world = new ServerCubeWorld[1];
        Asks generator = new Asks() {
            @Override public LevelChunkSection generate(int x, int y, int z) {
                if (calls.incrementAndGet() == 1) throw new Again();
                server.tell(new TickTask(0, () -> nested.add(world[0].loadNow(1, 2, 3) == null)));
                try { never.await(); } catch (InterruptedException stopped) { /* the test is over */ }
                throw new Again();
            }
        };
        world[0] = world(generator);
        long began = System.nanoTime();
        assertNull(world[0].loadNow(1, 2, 3));
        long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began);
        assertEquals(List.of(true), nested);
        // Some room for a busy machine.
        assertTrue(took < 10_000, took + " ms");
        assertEquals(2, generator.calls.get(), "one try between them");
        assertEquals(1, failures(world[0]), "one failure, not one of each load");
    }

    /** A task of the server's own, run while the first try is still waited for, loads the same cube: one failure between them. */
    @Test void aLoadNestedInTheFirstWaitLeavesTheFailureToTheOneAroundIt() throws Exception {
        for (boolean broken : new boolean[] {false, true}) {
            CountDownLatch inside = new CountDownLatch(1);
            List<Object> nested = new ArrayList<>();
            ServerCubeWorld[] world = new ServerCubeWorld[1];
            Asks generator = new Asks() {
                @Override public LevelChunkSection generate(int x, int y, int z) {
                    if (calls.incrementAndGet() == 1) {
                        server.tell(new TickTask(0, () -> {
                            inside.countDown();
                            nested.add(world[0].loadNow(1, 2, 3) == null);
                        }));
                        try {
                            assertTrue(inside.await(20, TimeUnit.SECONDS));
                            // The nested load comes to its own wait.
                            Thread.sleep(200);
                        } catch (InterruptedException stopped) { /* the test is over */ }
                    }
                    if (broken) throw new IllegalStateException("broken");
                    throw new Again();
                }
            };
            world[0] = world(generator);
            long began = System.nanoTime();
            assertNull(world[0].loadNow(1, 2, 3));
            long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began);
            assertEquals(List.of(true), nested);
            assertEquals(1, failures(world[0]), broken ? "told once that it is broken" : "one failure, not one of each load");
            assertTrue(broken ? generator.calls.get() == 1 : generator.calls.get() > 1, generator.calls + " tries");
            assertTrue(took < 10_000, took + " ms");
            storage.close();
        }
    }

    /** What only asks to be asked again is missing for now: 5 s to 60 s, not the 30 s to 5 min of a broken generator. */
    @Test void askingAgainBacksOffAsMissingDataDoes() {
        Throwable wrapped = new IllegalStateException("wrapped", new Again());
        assertFalse(FailureRetries.of(new Asks()).recordFailure(KEY, 0, wrapped).deterministic());
        assertTrue(new Asks().missingData(new Again()), "said once, it holds for both");
        // And for a generator with an answer of its own about missing data.
        CubeGenerator other = new Asks() {
            @Override public boolean missingData(Throwable failure) { return failure instanceof java.io.UncheckedIOException; }
        };
        assertFalse(FailureRetries.of(other).recordFailure(KEY, 0, wrapped).deterministic());
        assertTrue(FailureRetries.of(other).recordFailure(KEY, 0, new IllegalStateException("broken")).deterministic());
    }

    private static <T> T make(Class<T> of) throws Exception { return of.cast(unsafe().allocateInstance(of)); }
    private static void set(Class<?> owner, String name, Object target, Object value) throws Exception {
        long at = unsafe().objectFieldOffset(owner.getDeclaredField(name));
        if (value instanceof Boolean flag) unsafe().putBoolean(target, at, flag);
        else unsafe().putObject(target, at, value);
    }
    private static sun.misc.Unsafe unsafe() throws Exception {
        var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }
}
