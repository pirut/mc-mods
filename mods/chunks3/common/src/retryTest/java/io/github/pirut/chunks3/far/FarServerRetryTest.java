package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.CubeStorage;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.CubePending;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.chunks3.net.CubePayloads;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs unchanged against each loader's common engine; no Earth dependency or real zoom opt-in. */
class FarServerRetryTest {
    private static Registry<Biome> biomes;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> registry.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes = registry.freeze();
    }

    /** Earth supplies this classification hook; the engine must not depend on its exception class. */
    private static class MissingTerrainException extends RuntimeException {}

    private static class Tiles implements CubeGenerator {
        final CompletableFuture<Void> ready = new CompletableFuture<>();
        final AtomicInteger real = new AtomicInteger(), previews = new AtomicInteger();
        final int shape;
        Tiles(int shape) { this.shape = shape; }
        @Override public String id() { return "far-retry-test"; }
        @Override public LevelChunkSection generate(int x, int y, int z) { throw new UnsupportedOperationException(); }
        @Override public int surfaceY(int x, int z) { return 0; }
        @Override public int seaLevel() { return 0; }
        @Override public boolean farPreviews(int level) { return true; }
        @Override public boolean missingData(Throwable failure) {
            Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (; failure != null && seen.add(failure); failure = failure.getCause())
                if (failure instanceof MissingTerrainException) return true;
            return false;
        }
        private void read(AtomicInteger calls) {
            calls.incrementAndGet();
            if (ready.isDone()) return;
            RuntimeException failure = shape < 2 ? CubePending.until(ready) : new MissingTerrainException();
            throw (shape % 2 == 0 ? failure : new CompletionException(failure));
        }
        @Override public void farColumn(int level, int x, int z, FarColumn out) { read(real); out.drops[0] = 42; }
        @Override public void farPreview(int level, int x, int z, FarColumn out) { read(previews); out.drops[0] = 21; }
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(5);
        assertTrue(condition.getAsBoolean(), "worker did not settle");
    }
    private static void submit(FarServer server, long key) throws Exception {
        Method method = FarServer.class.getDeclaredMethod("submit", UUID.class,
                Class.forName(FarServer.class.getName() + "$Session"), long.class, boolean.class);
        method.setAccessible(true);
        method.invoke(server, UUID.randomUUID(), null, key, false);
    }
    private static void preview(FarServer server, long key) throws Exception {
        Method method = FarServer.class.getDeclaredMethod("submitPreview", long.class, boolean.class);
        method.setAccessible(true);
        method.invoke(server, key, true);
    }

    @Test void directAndWrappedPendingAndMissingTilesRecoverRealAndPreview(@TempDir Path world) throws Exception {
        for (int shape = 0; shape < 8; shape++) {
            Tiles tiles = new Tiles(shape % 4);
            FarServer server = new FarServer(tiles, new CubeStorage(world.resolve("case" + shape).resolve("cubes")), new CubeCodec(biomes), biomes);
            try {
                long key = Far.key(Far.MAX_LEVEL, 0, 0);
                Queue<?> missing = (Queue<?>) field(server, "missing");
                Queue<?> failed = (Queue<?>) field(server, "failed");
                Queue<?> made = (Queue<?>) field(server, "made");
                Set<?> previewMissing = (Set<?>) field(server, "previewMissing");
                Map<?, ?> making = (Map<?, ?>) field(server, "previewMaking");
                Map<?, ?> cached = (Map<?, ?>) field(server, "previewCache");
                Class<?> sessionType = Class.forName(FarServer.class.getName() + "$Session");
                var constructor = sessionType.getDeclaredConstructor();
                constructor.setAccessible(true);
                Object session = constructor.newInstance();
                LongOpenHashSet queued = (LongOpenHashSet) field(session, "queued");
                LongOpenHashSet wanted = (LongOpenHashSet) field(session, "previewsWanted");
                queued.add(key);
                wanted.add(key);
                @SuppressWarnings("unchecked") Map<UUID, Object> sessions = (Map<UUID, Object>) field(server, "sessions");
                UUID player = UUID.randomUUID();
                submit(server, key);
                preview(server, key);
                await(() -> missing.contains(key) && previewMissing.contains(key) && making.isEmpty());
                assertTrue(failed.isEmpty(), "transient failure must use the bounded retry lane");
                assertTrue(made.isEmpty());
                for (int tick = 0; tick < 99; tick++) {
                    sessions.put(player, session);
                    server.tick(List.of());
                    preview(server, key);
                }
                assertEquals(1, tiles.real.get());
                assertEquals(1, tiles.previews.get(), "repeat preview requests must not spin on missing data");
                assertTrue(missing.contains(key));
                assertTrue(queued.contains(key), "missing real column remains queued during cooldown");
                if (shape < 4) tiles.ready.complete(null);
                else tiles.ready.completeExceptionally(new java.io.IOException("download interrupted; retry succeeds"));
                sessions.put(player, session);
                server.tick(List.of());
                assertFalse(queued.contains(key), "client can request the real column again");
                assertTrue(missing.isEmpty(), "real requests become eligible at tick 100");
                assertTrue(previewMissing.isEmpty());
                await(() -> cached.containsKey(key) && making.isEmpty());
                Queue<?> previewsMade = (Queue<?>) field(server, "previewsMade");
                assertTrue(!previewsMade.isEmpty() || !((Queue<?>) field(session, "previews")).isEmpty(),
                        "wanted stand-in is automatically retried and ready for delivery");
                CubePayloads.FarColumnData standIn = (CubePayloads.FarColumnData) cached.get(key);
                assertTrue(standIn.preview());
                assertEquals(21, standIn.drops()[0]);
                submit(server, key);
                await(() -> !made.isEmpty());
                CubePayloads.FarColumnData real = (CubePayloads.FarColumnData) field(made.peek(), "column");
                assertFalse(real.preview());
                assertEquals(key, real.key());
                assertEquals(42, real.drops()[0]);
                assertEquals(2, tiles.real.get());
                assertEquals(2, tiles.previews.get());
                assertFalse(tiles.farBlocks(), "existing real-zoom default stays off");
            } finally { server.close(); }
        }
    }

    @Test void permanentFaultsStayFailuresAndCloseStopsPreviewAdmission(@TempDir Path world) throws Exception {
        Tiles tiles = new Tiles(0) {
            @Override public void farColumn(int l, int x, int z, FarColumn out) { throw new IllegalStateException("permanent"); }
            @Override public void farPreview(int l, int x, int z, FarColumn out) { previews.incrementAndGet(); throw new IllegalStateException("permanent"); }
        };
        FarServer server = new FarServer(tiles, new CubeStorage(world.resolve("cubes")), new CubeCodec(biomes), biomes);
        try {
            long key = Far.key(Far.MAX_LEVEL, 0, 0);
            Queue<?> failed = (Queue<?>) field(server, "failed");
            submit(server, key);
            preview(server, key);
            Map<?, ?> making = (Map<?, ?>) field(server, "previewMaking");
            await(() -> failed.contains(key) && tiles.previews.get() == 1 && making.isEmpty());
            assertTrue(((Queue<?>) field(server, "missing")).isEmpty());
            assertTrue(((Set<?>) field(server, "previewMissing")).isEmpty());
        } finally { server.close(); }
        preview(server, Far.key(Far.MAX_LEVEL, 1, 0));
        assertEquals(1, tiles.previews.get());
    }
}
