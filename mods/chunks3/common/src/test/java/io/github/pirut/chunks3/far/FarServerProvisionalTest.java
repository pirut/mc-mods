package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeStorage;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Columns made with a guessed input, and remakes that fail for missing data. */
class FarServerProvisionalTest {
    private static Registry<Biome> biomes;
    private static Holder<Biome> plains;

    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> registry.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes = registry.freeze();
        plains = biomes.getHolderOrThrow(Biomes.PLAINS);
    }

    private enum Data { THERE, GUESSED, DOWN }

    private static final class NoData extends RuntimeException {}

    /** One section of ground, grass where the data is there and stone where it is guessed. */
    private static final class Land implements CubeGenerator {
        volatile Data data = Data.THERE;
        volatile boolean ready;
        final AtomicInteger made = new AtomicInteger();
        /** The column X of each column made, in turn. */
        final Queue<Integer> order = new ConcurrentLinkedQueue<>();
        @Override public String id() { return "provisional-test"; }
        @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) { return section(); }
        @Override public int surfaceY(int x, int z) { return 63; }
        @Override public int seaLevel() { return 0; }
        @Override public boolean missingData(Throwable failure) { return failure instanceof NoData; }
        @Override public boolean farDataReady(int level, int x, int z) { return ready; }
        @Override public void farColumn(int level, int columnX, int columnZ, FarColumn out) {
            made.incrementAndGet();
            order.add(columnX);
            Data now = data;
            if (now == Data.DOWN) throw new NoData();
            out.provisional = now == Data.GUESSED;
            out.bottom = 0;
            LevelChunkSection section = section();
            for (int y = 0; y < 8; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                section.setBlockState(x, y, z, (out.provisional ? Blocks.STONE : Blocks.GRASS_BLOCK).defaultBlockState(), false);
            section.recalcBlockCounts();
            out.sections.add(section);
        }
    }

    private static LevelChunkSection section() {
        return new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES),
                new PalettedContainer<>(biomes.asHolderIdMap(), plains, PalettedContainer.Strategy.SECTION_BIOMES));
    }

    private static final long KEY = Far.key(3, 0, 0);

    /** A server with its players' sessions driven by hand: no game, so no ServerPlayer. */
    private static final class World implements AutoCloseable {
        final Land land;
        final CubeStorage storage;
        final CubeCodec codec = new CubeCodec(biomes);
        final FarServer server;
        final FarStore store;

        World(Path directory, Land land) throws Exception {
            this.land = land;
            storage = new CubeStorage(directory.resolve("cubes"));
            server = new FarServer(land, storage, codec, biomes);
            // Development builds keep no columns on disk; this one does, to show what would be.
            store = new FarStore(directory.resolve("kept"), "test", 0, message -> {});
            store.flush();
            field(server, "store").set(server, store);
            server.settle();
        }

        @Override public void close() throws Exception { server.close(); storage.close(); }

        final class Player {
            final UUID id = UUID.randomUUID();
            final Object session;

            @SuppressWarnings("unchecked") Player() throws Exception {
                var constructor = Class.forName(FarServer.class.getName() + "$Session").getDeclaredConstructor(UUID.class);
                constructor.setAccessible(true);
                session = constructor.newInstance(id);
                ((Map<UUID, Object>) field(server, "sessions").get(server)).put(id, session);
            }

            @SuppressWarnings("unchecked") Set<Long> set(String name) throws Exception { return (Set<Long>) field(session, name).get(session); }

            /** Asks for a column and makes it at once, as a far worker would. */
            void ask(long key) throws Exception {
                set("queued").add(key);
                var make = FarServer.class.getDeclaredMethod("make", UUID.class, session.getClass(), long.class, boolean.class);
                make.setAccessible(true);
                make.invoke(server, id, session, key, false);
            }

            ArrayDeque<?> outgoing() throws Exception { return (ArrayDeque<?>) field(session, "outgoing").get(session); }

            Map<?, ?> later() throws Exception { return (Map<?, ?>) field(session, "later").get(session); }

            /** What the server's tick would send now: what was asked for and edits, then the remade provisional ones. */
            List<FarServer.Entry> received() throws Exception {
                List<FarServer.Entry> got = new ArrayList<>();
                for (Object next; (next = outgoing().poll()) != null; ) got.add((FarServer.Entry) next);
                for (Object next : later().values()) got.add((FarServer.Entry) next);
                later().clear();
                for (FarServer.Entry entry : got) {
                    set("queued").remove(entry.key);
                    set("sent").add(entry.key);
                }
                return got;
            }
        }

        /** Ticks, each time waiting for what it sent to the far workers. */
        void tick(int ticks) throws Exception {
            var remaking = (AtomicInteger) field(server, "remaking").get(server);
            for (int i = 0; i < ticks; i++) {
                server.tickColumns();
                long end = System.nanoTime() + 20_000_000_000L;
                while (remaking.get() != 0) {
                    assertTrue(System.nanoTime() < end, "a remake never finished");
                    Thread.sleep(2);
                }
            }
        }

        /** A saved gold cube on the ground under the test column, and word of it. */
        void build() throws Exception {
            LevelChunkSection cube = section();
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                cube.setBlockState(x, y, z, Blocks.GOLD_BLOCK.defaultBlockState(), false);
            cube.recalcBlockCounts();
            var tag = codec.writeGenerated(0, 4, 0, cube, List.of());
            tag.remove(CubeCodec.UNTOUCHED);
            storage.put(CubeKey.pack(0, 4, 0), tag);
            server.edited(0, 0);
        }
    }

    private static Field field(Object of, String name) throws Exception {
        Field field = of.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static boolean has(FarServer.Entry entry, Block block) {
        for (LevelChunkSection section : entry.sections) {
            if (section == null) continue;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                if (section.getBlockState(x, y, z).is(block)) return true;
        }
        return false;
    }

    @Test void aProvisionalColumnIsSentAndKeptNowhere(@TempDir Path directory) throws Exception {
        Land land = new Land();
        long real = Far.key(3, 1, 0);
        try (World world = new World(directory, land)) {
            World.Player player = world.new Player();
            player.ask(real);
            land.data = Data.GUESSED;
            player.ask(KEY);
            world.tick(1);
            assertEquals(2, player.received().size());
            assertTrue(world.server.cache.containsKey(real), "precondition: a real column is kept");
            assertFalse(world.server.cache.containsKey(KEY));
            assertEquals(0, ((AtomicInteger) field(world.server, "failures").get(world.server)).get());
        }
        FarStore again = new FarStore(directory.resolve("kept"), "test", 0, message -> {});
        again.flush();
        try {
            assertNotNull(again.get(real), "precondition: a real column is on disk");
            assertNull(again.get(KEY));
        } finally { again.close(); }
    }

    @Test void itIsMadeAgainOnceTheDataIsThereAndSentOnceToEveryHolder(@TempDir Path directory) throws Exception {
        Land land = new Land();
        land.data = Data.GUESSED;
        try (World world = new World(directory, land)) {
            World.Player near = world.new Player(), far = world.new Player();
            near.ask(KEY);
            far.ask(KEY);
            world.tick(1);
            assertEquals(1, near.received().size());
            assertEquals(1, far.received().size());
            int made = land.made.get();
            world.tick(200);
            assertEquals(made, land.made.get(), "not ready, so not made");
            land.ready = true;
            world.tick(200);
            assertTrue(land.made.get() > made, "made again");
            assertTrue(near.received().isEmpty(), "provisional again and the same: not sent");
            land.data = Data.THERE;
            world.tick(250);
            for (World.Player player : List.of(near, far)) {
                List<FarServer.Entry> got = player.received();
                assertEquals(1, got.size());
                assertTrue(has(got.get(0), Blocks.GRASS_BLOCK));
            }
            made = land.made.get();
            world.tick(200);
            assertEquals(made, land.made.get(), "no longer followed");
        }
    }

    @Test void oneNobodyHoldsIsForgotten(@TempDir Path directory) throws Exception {
        Land land = new Land();
        land.data = Data.GUESSED;
        try (World world = new World(directory, land)) {
            World.Player player = world.new Player();
            player.ask(KEY);
            world.tick(1);
            player.received();
            player.set("sent").clear();
            land.ready = true;
            int made = land.made.get();
            world.tick(100);
            assertEquals(made, land.made.get());
            assertTrue(((Map<?, ?>) field(world.server, "provisional").get(world.server)).isEmpty());
        }
    }

    @Test void anEditShowsOnAProvisionalColumn(@TempDir Path directory) throws Exception {
        Land land = new Land();
        land.data = Data.GUESSED;
        try (World world = new World(directory, land)) {
            World.Player player = world.new Player();
            player.ask(KEY);
            world.tick(1);
            player.received();
            world.build();
            world.tick(1);
            world.tick(1);
            List<FarServer.Entry> got = player.received();
            assertEquals(1, got.size());
            assertTrue(has(got.get(0), Blocks.GOLD_BLOCK));
        }
    }

    @Test void theRealColumnAfterAProvisionalOneIsNeverTakenAsUnchanged(@TempDir Path directory) throws Exception {
        Land land = new Land();
        try (World world = new World(directory, land)) {
            World.Player first = world.new Player(), second = world.new Player();
            first.ask(KEY);
            world.tick(1);
            first.received();
            // An edit while it is held leaves the print of how it looks.
            world.server.edited(0, 0);
            world.tick(2);
            first.set("sent").clear();
            world.server.cache.clear();
            world.store.remove(KEY);
            land.data = Data.GUESSED;
            second.ask(KEY);
            world.tick(1);
            second.received();
            land.data = Data.THERE;
            // An edit that changes nothing from afar remakes it: it comes out as the first player had it.
            world.server.edited(0, 0);
            world.tick(2);
            List<FarServer.Entry> got = second.received();
            assertEquals(1, got.size());
            assertTrue(has(got.get(0), Blocks.GRASS_BLOCK));
        }
    }

    @Test void anEditWhoseRemakeHasNoDataIsTriedAgainSlowly(@TempDir Path directory) throws Exception {
        Land land = new Land();
        try (World world = new World(directory, land)) {
            World.Player player = world.new Player();
            player.ask(KEY);
            world.tick(1);
            player.received();
            land.data = Data.DOWN;
            int made = land.made.get();
            world.build();
            world.tick(300);
            int tries = land.made.get() - made;
            assertTrue(tries >= 3 && tries <= 4, tries + " tries in 300 ticks");
            assertTrue(player.received().isEmpty());
            land.data = Data.THERE;
            world.tick(101);
            List<FarServer.Entry> got = player.received();
            assertEquals(1, got.size());
            assertTrue(has(got.get(0), Blocks.GOLD_BLOCK));
            // Given up on once nobody holds it.
            land.data = Data.DOWN;
            world.server.edited(0, 0);
            world.tick(1);
            player.set("sent").clear();
            made = land.made.get();
            world.tick(300);
            assertEquals(made, land.made.get());
        }
    }

    /** A player holding these columns provisional, their data now there. */
    private static World.Player holding(World world, long[] keys) throws Exception {
        World.Player player = world.new Player();
        world.land.data = Data.GUESSED;
        for (long key : keys) player.ask(key);
        // Taken as the server's tick would, without one, so the first look at them is the test's.
        var provisional = (Long2LongLinkedOpenHashMap) field(world.server, "provisional").get(world.server);
        var made = (java.util.Queue<?>) field(world.server, "made").get(world.server);
        for (Object done; (done = made.poll()) != null; ) {
            var column = done.getClass().getDeclaredMethod("column");
            column.setAccessible(true);
            FarServer.Entry entry = (FarServer.Entry) column.invoke(done);
            provisional.put(entry.key, entry.guessPrint);
        }
        for (long key : keys) player.set("sent").add(key);
        player.set("queued").clear();
        world.land.data = Data.THERE;
        world.land.ready = true;
        world.land.order.clear();
        return player;
    }

    private static long[] row(int count) {
        long[] keys = new long[count];
        for (int i = 0; i < count; i++) keys[i] = Far.key(3, count - 1 - i, 0); // farthest first
        return keys;
    }

    @Test void theNearestAreRemadeFirst(@TempDir Path directory) throws Exception {
        try (World world = new World(directory, new Land())) {
            holding(world, row(100));
            world.tick(5);
            int batch = world.land.order.size();
            assertTrue(batch > 0 && batch <= FarServer.WORKERS, batch + " at once");
            assertTrue(world.land.order.stream().allMatch(x -> x < batch), "made first: " + world.land.order);
        }
    }

    @Test void thousandsAreAllRemadeSoonBehindWhatIsAskedForAndEdits(@TempDir Path directory) throws Exception {
        try (World world = new World(directory, new Land())) {
            long[] keys = new long[3400];
            for (int i = 0; i < keys.length; i++) keys[i] = Far.key(3, i % 59 - 29, i / 59 - 29);
            World.Player player = holding(world, keys);
            // 20 s of ticks: two far workers, the fewest there can be, make two a tick here.
            world.tick(keys.length / FarServer.WORKERS + 100);
            assertEquals(keys.length, world.land.order.size());
            assertEquals(keys.length, player.later().size());
            assertTrue(player.outgoing().isEmpty());
        }
    }

    @Test void onlyACoupleAreRemadeWhileColumnsAPlayerAskedForWait(@TempDir Path directory) throws Exception {
        Land land = new Land();
        try (World world = new World(directory, land)) {
            World.Player player = holding(world, row(100));
            FarSchedule waiting = (FarSchedule) field(player.session, "waiting").get(player.session);
            synchronized (waiting) { waiting.put(Far.key(3, 500, 0), false); }
            world.tick(5);
            assertEquals(2, land.order.size());
        }
    }

    @Test void aRemakeAnEditOvertookIsNotSent(@TempDir Path directory) throws Exception {
        Land land = new Land();
        try (World world = new World(directory, land)) {
            World.Player player = holding(world, row(1));
            land.ready = false;
            var remake = FarServer.class.getDeclaredMethod("remake", long.class);
            remake.setAccessible(true);
            remake.invoke(world.server, KEY);
            var remaking = (AtomicInteger) field(world.server, "remaking").get(world.server);
            while (remaking.get() != 0) Thread.sleep(2);
            world.build();
            world.tick(1);
            assertTrue(player.later().isEmpty(), "made from the ground before the edit");
            world.tick(1);
            List<FarServer.Entry> got = player.received();
            assertEquals(1, got.size());
            assertTrue(has(got.get(0), Blocks.GOLD_BLOCK));
        }
    }
}
