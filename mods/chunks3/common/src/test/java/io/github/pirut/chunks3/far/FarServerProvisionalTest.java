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
import io.github.pirut.chunks3.net.CubePayloads;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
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
        final AtomicInteger made = new AtomicInteger(), asked = new AtomicInteger();
        /** The column X of each column made, in turn. */
        final Queue<Integer> order = new ConcurrentLinkedQueue<>();
        @Override public String id() { return "provisional-test"; }
        @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) { return section(); }
        @Override public int surfaceY(int x, int z) { return 63; }
        @Override public int seaLevel() { return 0; }
        @Override public boolean missingData(Throwable failure) { return failure instanceof NoData; }
        @Override public boolean farDataReady(int level, int x, int z) {
            asked.incrementAndGet();
            return ready;
        }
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

    private static final long KEY = Far.key(3, 0, 0), OTHER = Far.key(3, 1, 0);

    private static final class World implements AutoCloseable {
        final Land land = new Land();
        final CubeStorage storage;
        final CubeCodec codec = new CubeCodec(biomes);
        final FarServer server;
        final List<FakeViewer> players = new ArrayList<>();

        World(Path directory) throws Exception {
            storage = new CubeStorage(directory.resolve("cubes"));
            server = new FarServer(land, storage, codec, biomes);
            server.settle();
        }

        @Override public void close() throws Exception { server.close(); storage.close(); }

        FakeViewer join() {
            FakeViewer player = FakeViewer.at(0, 0, true);
            players.add(player);
            return player;
        }

        /** Server ticks, each once all the workers were given is done. */
        void tick(int ticks) throws Exception {
            for (int i = 0; i < ticks; i++) {
                FakeViewer.settle(server);
                server.tick(new ArrayList<>(players));
            }
        }

        /** Asks, and waits for it to arrive. */
        List<CubePayloads.FarColumnData> ask(FakeViewer player, long... keys) throws Exception {
            server.request(player, keys);
            tick(2);
            return columns(player);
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

    private static Object field(Object of, String name) throws Exception {
        Field field = of.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(of);
    }

    private static List<CubePayloads.FarColumnData> columns(FakeViewer player) {
        List<CubePayloads.FarColumnData> columns = new ArrayList<>();
        for (var payload : player.take()) if (payload instanceof CubePayloads.FarColumnData column) columns.add(column);
        return columns;
    }

    private static boolean has(CubePayloads.FarColumnData column, Block block) throws Exception {
        for (byte[] bytes : column.sections()) {
            if (bytes.length == 0) continue;
            LevelChunkSection section = CubeCodec.readSection(bytes, biomes);
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                if (section.getBlockState(x, y, z).is(block)) return true;
        }
        return false;
    }

    private static CubePayloads.FarColumnData only(List<CubePayloads.FarColumnData> columns) {
        assertEquals(1, columns.size(), "columns sent");
        return columns.get(0);
    }

    @Test void aProvisionalColumnIsSentAndKeptNowhere(@TempDir Path directory) throws Exception {
        long real = OTHER;
        try (World world = new World(directory)) {
            FarStore store = new FarStore(directory.resolve("kept"), "test", 0, message -> {});
            store.flush();
            Field field = FarServer.class.getDeclaredField("store");
            field.setAccessible(true);
            field.set(world.server, store); // development builds keep none on disk; this one does, to show what would be
            FakeViewer player = world.join();
            world.ask(player, real);
            world.land.data = Data.GUESSED;
            assertTrue(has(only(world.ask(player, KEY)), Blocks.STONE));
            assertTrue(world.server.cache.containsKey(real), "precondition: a real column is kept");
            assertFalse(world.server.cache.containsKey(KEY));
            assertEquals(0, ((AtomicInteger) field(world.server, "failures")).get());
        }
        FarStore again = new FarStore(directory.resolve("kept"), "test", 0, message -> {});
        again.flush();
        try {
            assertNotNull(again.get(real), "precondition: a real column is on disk");
            assertNull(again.get(KEY));
        } finally { again.close(); }
    }

    @Test void itIsMadeAgainOnceTheDataIsThereAndSentOnceToEveryHolder(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.land.data = Data.GUESSED;
            FakeViewer near = world.join(), far = world.join();
            only(world.ask(near, KEY));
            only(world.ask(far, KEY));
            int made = world.land.made.get();
            world.tick(300);
            assertEquals(made, world.land.made.get(), "not ready, so not made");
            world.land.ready = true;
            world.tick(300);
            assertTrue(world.land.made.get() > made, "made again");
            assertTrue(columns(near).isEmpty(), "provisional again and the same: not sent");
            world.land.data = Data.THERE;
            world.tick(900);
            for (FakeViewer player : world.players) assertTrue(has(only(columns(player)), Blocks.GRASS_BLOCK));
            made = world.land.made.get();
            world.tick(900);
            assertEquals(made, world.land.made.get(), "no longer followed");
        }
    }

    @Test void oneThatStaysProvisionalIsGivenUpOnInTheEnd(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.land.data = Data.GUESSED;
            world.land.ready = true;
            FakeViewer player = world.join();
            only(world.ask(player, KEY));
            int made = world.land.made.get();
            world.tick(1000);
            int early = world.land.made.get() - made;
            assertTrue(early >= 2 && early <= 4, early + " remakes in the first 1,000 ticks: each waits twice as long");
            world.tick(40_000);
            made = world.land.made.get();
            int asked = world.land.asked.get();
            world.tick(20_000);
            assertEquals(made, world.land.made.get());
            assertEquals(asked, world.land.asked.get());
        }
    }

    @Test void anEditShowsOnAProvisionalColumnForBothPlayersWhoHoldIt(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            FakeViewer first = world.join(), second = world.join();
            world.land.data = Data.GUESSED;
            only(world.ask(first, KEY));
            only(world.ask(second, KEY));
            world.build();
            world.tick(3);
            for (FakeViewer player : world.players) assertTrue(has(only(columns(player)), Blocks.GOLD_BLOCK));
        }
    }

    /** The second player's guess already shows the build; the first holds the column from before it. */
    @Test void anotherPlayersGuessNeverStandsForWhatTheFirstWasSent(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            FakeViewer first = world.join(), second = world.join();
            world.land.data = Data.GUESSED;
            only(world.ask(first, KEY));
            LevelChunkSection cube = section();
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                cube.setBlockState(x, y, z, Blocks.GOLD_BLOCK.defaultBlockState(), false);
            cube.recalcBlockCounts();
            var tag = world.codec.writeGenerated(0, 4, 0, cube, List.of());
            tag.remove(CubeCodec.UNTOUCHED);
            world.storage.put(CubeKey.pack(0, 4, 0), tag);
            world.server.cache.clear();
            var edited = FarServer.class.getDeclaredMethod("markColumnEdited", int.class, int.class);
            edited.setAccessible(true);
            edited.invoke(world.server, 0, 0);
            assertTrue(has(only(world.ask(second, KEY)), Blocks.GOLD_BLOCK));
            world.server.edited(0, 0);
            world.tick(3);
            assertTrue(has(only(columns(first)), Blocks.GOLD_BLOCK), "the first has not seen it");
            assertTrue(columns(second).isEmpty(), "the second has");
        }
    }

    @Test void onlyWhatIsOrWasProvisionalIsFollowed(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            FakeViewer player = world.join(), waiting = world.join();
            waiting.writable(false);
            world.land.ready = true;
            only(world.ask(player, KEY));
            world.server.request(waiting, new long[] {KEY});
            world.server.edited(0, 0);
            int made = world.land.made.get();
            world.tick(1000);
            assertTrue(world.land.made.get() - made <= 2, (world.land.made.get() - made) + " makes");
            assertEquals(0, world.server.guesses.size());
        }
    }

    @Test void theRealColumnAfterAProvisionalOneIsNeverTakenAsUnchanged(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            FakeViewer first = world.join();
            only(world.ask(first, KEY));
            // An edit while it is held leaves the print of how it looks.
            world.server.edited(0, 0);
            world.tick(3);
            first.move(1_000_000, 0);
            world.tick(200);
            first.take();
            world.server.cache.clear();
            world.land.data = Data.GUESSED;
            FakeViewer second = world.join();
            only(world.ask(second, KEY));
            world.land.data = Data.THERE;
            // An edit that changes nothing from afar remakes it: it comes out as the first player had it.
            world.server.edited(0, 0);
            world.tick(3);
            assertTrue(has(only(columns(second)), Blocks.GRASS_BLOCK));
        }
    }

    @Test void aRemakeWaitsForTheConnectionAndNeverGoesAfterWhatReplacedIt(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join();
            only(world.ask(player, KEY));
            only(world.ask(player, OTHER));
            player.writable(false);
            world.land.data = Data.THERE;
            world.land.ready = true;
            world.tick(150);
            assertTrue(columns(player).isEmpty());
            // An edit while the remake waits: the build goes out, and the remake from before it never does.
            world.land.ready = false;
            world.build();
            world.tick(3);
            player.writable(true);
            world.tick(3);
            List<CubePayloads.FarColumnData> got = columns(player);
            assertEquals(2, got.size());
            assertTrue(got.get(0).key() == KEY && has(got.get(0), Blocks.GOLD_BLOCK), "the edit first");
            assertEquals(OTHER, got.get(1).key(), "then the remake still good");
            world.tick(3);
            assertTrue(columns(player).isEmpty());
        }
    }

    /** The edit's own remake finds no data, so nothing replaces the one waiting. */
    @Test void aRemakeFromBeforeAnEditNeverGoes(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join();
            only(world.ask(player, KEY));
            player.writable(false);
            world.land.data = Data.THERE;
            world.land.ready = true;
            world.tick(150);
            world.land.data = Data.DOWN;
            world.build();
            world.tick(3);
            player.writable(true);
            world.tick(3);
            assertTrue(columns(player).isEmpty());
            world.land.data = Data.THERE;
            world.tick(600);
            assertTrue(has(only(columns(player)), Blocks.GOLD_BLOCK));
        }
    }

    @Test void aRemakeNeverGoesAfterTheSameColumnSentFromMemory(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join(), other = world.join();
            only(world.ask(player, KEY));
            player.writable(false);
            world.land.data = Data.THERE;
            world.land.ready = true;
            world.tick(150);
            only(world.ask(other, KEY));
            world.server.request(player, new long[] {KEY});
            player.writable(true);
            world.tick(3);
            only(columns(player));
        }
    }

    @Test void oneAZoomedViewLookedAtIsStillFollowedPastWhereItsLevelReaches(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            long zoomed = Far.key(3, 500, 0);
            assertTrue(!Far.near(zoomed, 0, 0) && Far.inReach(zoomed, 0, 0), "precondition");
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join();
            only(world.ask(player, zoomed));
            world.tick(2000);
            world.land.data = Data.THERE;
            world.land.ready = true;
            world.tick(200);
            assertTrue(has(only(columns(player)), Blocks.GRASS_BLOCK));
        }
    }

    @Test void aPlayerBackWithinTheMinuteStillGetsIt(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join();
            only(world.ask(player, KEY));
            player.move(1_000_000, 0);
            world.tick(600);
            player.move(0, 0);
            world.land.data = Data.THERE;
            world.land.ready = true;
            world.tick(400);
            assertTrue(has(only(columns(player)), Blocks.GRASS_BLOCK));
            // Gone for good, it is forgotten.
            world.land.data = Data.GUESSED;
            world.server.cache.clear();
            only(world.ask(player, OTHER));
            world.land.ready = false;
            player.move(1_000_000, 0);
            world.tick(2500);
            assertEquals(0, world.server.guesses.size());
        }
    }

    @Test void pastTheCapTheFarthestFromEveryPlayerGo(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.server.guesses.most = 64;
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join();
            long[] keys = new long[96];
            for (int i = 0; i < keys.length; i++) keys[i] = Far.key(3, i, 0);
            // The farther two thirds fill it, then the nearest come.
            world.ask(player, java.util.Arrays.copyOfRange(keys, 32, 96));
            assertTrue(world.server.guesses.follows(keys[95]), "precondition");
            world.ask(player, java.util.Arrays.copyOfRange(keys, 0, 32));
            assertTrue(world.server.guesses.size() <= 64);
            assertTrue(world.server.guesses.follows(keys[0]), "the nearest is kept");
            assertFalse(world.server.guesses.follows(keys[95]), "the farthest is not");
        }
    }

    private static long[] row(int count) {
        long[] keys = new long[count];
        for (int i = 0; i < count; i++) keys[i] = Far.key(3, count - 1 - i, 0); // farthest first
        return keys;
    }

    @Test void theNearestAreRemadeFirstAndOnlyACoupleWhileColumnsAskedForWait(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join();
            world.ask(player, row(90));
            world.land.data = Data.THERE;
            world.land.order.clear();
            world.land.ready = true;
            var waiting = (AtomicInteger) field(world.server, "waitingColumns");
            waiting.incrementAndGet();
            while (world.land.order.isEmpty()) {
                world.tick(1);
                FakeViewer.settle(world.server);
            }
            assertEquals(2, world.land.order.size());
            waiting.decrementAndGet();
            world.tick(1);
            FakeViewer.settle(world.server);
            List<Integer> made = new ArrayList<>(world.land.order);
            assertTrue(made.size() > 2 && made.size() <= 2 + FarServer.WORKERS, "made: " + made);
            assertTrue(made.stream().allMatch(x -> x < made.size() + 2), "made first: " + made);
        }
    }

    @Test void thousandsAreAllRemadeSoonAndAskedAboutAHundredATick(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            long[] keys = new long[3400];
            for (int i = 0; i < keys.length; i++) keys[i] = Far.key(3, i % 59 - 29, i / 59 - 29);
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join();
            var got = new LongOpenHashSet();
            for (int from = 0; from < keys.length; from += 500)
                world.server.request(player, java.util.Arrays.copyOfRange(keys, from, Math.min(keys.length, from + 500)));
            for (int i = 0; got.size() < keys.length && i < 2000; i++) {
                world.tick(1);
                for (var column : columns(player)) got.add(column.key());
            }
            assertEquals(keys.length, got.size());
            world.land.data = Data.THERE;
            world.land.ready = true;
            got.clear();
            for (int i = 0; got.size() < keys.length && i < keys.length / FarServer.WORKERS + 400; i++) {
                int asked = world.land.asked.get();
                world.tick(1);
                assertTrue(world.land.asked.get() - asked <= FarGuesses.ASKED);
                for (var column : columns(player)) got.add(column.key());
            }
            assertEquals(keys.length, got.size(), "all remade and sent");
        }
    }

    @Test void aRefusedJobIsGivenBack(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            world.land.data = Data.GUESSED;
            FakeViewer player = world.join();
            only(world.ask(player, KEY));
            FakeViewer.pools(world.server).get(0).shutdown();
            world.land.ready = true;
            for (int i = 0; i < 300; i++) world.server.tick(new ArrayList<>(world.players));
            assertEquals(0, ((AtomicInteger) field(world.server, "remaking")).get());
            assertEquals(1, world.server.guesses.size(), "still followed");
        }
    }

    @Test void anEditWhoseRemakeHasNoDataIsTriedAgainEverMoreSlowly(@TempDir Path directory) throws Exception {
        try (World world = new World(directory)) {
            FakeViewer player = world.join();
            only(world.ask(player, KEY));
            world.land.data = Data.DOWN;
            int made = world.land.made.get();
            world.build();
            world.tick(1000);
            int tries = world.land.made.get() - made;
            assertTrue(tries >= 3 && tries <= 5, tries + " tries in 1,000 ticks");
            assertTrue(columns(player).isEmpty());
            world.land.data = Data.THERE;
            world.tick(1800);
            assertTrue(has(only(columns(player)), Blocks.GOLD_BLOCK));
            // Given up on once nobody holds it.
            world.land.data = Data.DOWN;
            world.server.edited(0, 0);
            world.tick(2);
            player.move(1_000_000, 0);
            world.tick(400);
            made = world.land.made.get();
            world.tick(3000);
            assertEquals(made, world.land.made.get());
        }
    }

    @Test void nothingIsMadeAfterClose(@TempDir Path directory) throws Exception {
        World world = new World(directory);
        world.land.data = Data.GUESSED;
        FakeViewer player = world.join();
        only(world.ask(player, KEY));
        world.land.ready = true;
        world.server.close();
        int made = world.land.made.get();
        for (int i = 0; i < 100; i++) world.server.tick(new ArrayList<>(world.players));
        assertEquals(made, world.land.made.get());
        world.storage.close();
    }
}
