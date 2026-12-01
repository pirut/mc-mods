package io.github.pirut.chunks3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CubeStorageTest {
    @Test void findsOnlyCubesHighEnoughAfterAReopen(@TempDir Path directory) throws Exception {
        CubeStorage storage = new CubeStorage(directory);
        long ground = CubeKey.pack(3, 10, -4), justBelow = CubeKey.pack(-70, 561, 12), sky = CubeKey.pack(-70, 562, 12), high = CubeKey.pack(9000, 700, -9000);
        for (long key : new long[]{ground, justBelow, sky, high}) storage.put(key, new CompoundTag());
        storage.close();

        var found = new CubeStorage(directory).savedFrom(562);
        assertEquals(2, found.size(), "found " + found);
        assertTrue(found.contains(sky) && found.contains(high));
    }

    private static final long CUBE = CubeKey.pack(3, 10, -4), OTHER = CubeKey.pack(40, 10, -4);

    private static CompoundTag marked(int value) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("mark", value);
        return tag;
    }

    private static List<String> names(Path directory) throws Exception {
        try (Stream<Path> files = Files.list(directory)) { return files.map(file -> file.getFileName().toString()).sorted().toList(); }
    }

    @Test void undecodablePaletteSurvivesConcurrentPutFlushAndRestart(@TempDir Path directory) throws Exception {
        var biomes = SaveTestRegistries.biomes();
        CubeCodec codec = new CubeCodec(biomes);
        CompoundTag original = codec.writeGenerated(CubeKey.x(CUBE), CubeKey.y(CUBE), CubeKey.z(CUBE),
                new net.minecraft.world.level.chunk.LevelChunkSection(biomes), List.of());
        original.remove(CubeCodec.UNTOUCHED);
        original.putInt("sentinel", 17);
        original.putString("blocks", "not a palette");
        CubeStorage seed = new CubeStorage(directory);
        seed.put(CUBE, original);
        seed.close();
        Path file = directory.resolve(names(directory).getFirst());
        byte[] bytes = Files.readAllBytes(file);
        CubeStorage cold = new CubeStorage(directory);
        cold.beforeReplacement(codec::read);
        cold.put(CUBE, marked(99));
        cold.close();
        assertArrayEquals(bytes, Files.readAllBytes(file), "a cold write must validate the existing cube first");
        long west = CubeKey.pack(2, 10, -4), east = CubeKey.pack(4, 10, -4);
        LevelChunkSection edits = new LevelChunkSection(biomes);
        edits.setBlockState(1, 2, 3, Blocks.GOLD_BLOCK.defaultBlockState());
        CompoundTag westEdit = codec.writeGenerated(2, 10, -4, edits, List.of());
        westEdit.remove(CubeCodec.UNTOUCHED);
        edits.setBlockState(1, 2, 3, Blocks.DIAMOND_BLOCK.defaultBlockState());
        CompoundTag eastEdit = codec.writeGenerated(4, 10, -4, edits, List.of());
        eastEdit.remove(CubeCodec.UNTOUCHED);
        for (boolean shared : List.of(false, true)) {
            CubeStorage storage = new CubeStorage(directory);
            assertEquals(original, storage.read(CUBE));
            try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
                var started = new java.util.concurrent.CountDownLatch(1);
                var queued = new java.util.concurrent.CountDownLatch(1);
                var load = executor.submit(() -> assertThrows(IOException.class, () -> storage.read(CUBE, raw -> {
                    started.countDown();
                    try { assertTrue(queued.await(5, java.util.concurrent.TimeUnit.SECONDS)); }
                    catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
                    return codec.read(CUBE, raw);
                })));
                assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
                try {
                    storage.put(CUBE, marked(99));
                    if (shared) {
                        storage.put(west, westEdit);
                        storage.put(east, eastEdit);
                    }
                    storage.flushLater();
                } finally { queued.countDown(); }
                load.get();
            }
            assertFalse(ServerCubeWorld.absent(storage, CUBE));
            assertThrows(IOException.class, () -> storage.put(CUBE, marked(3)));
            storage.close();
            if (!shared) assertArrayEquals(bytes, Files.readAllBytes(file));
        }
        CubeStorage reopened = new CubeStorage(directory);
        assertEquals(original, reopened.read(CUBE));
        assertThrows(IOException.class, () -> reopened.read(CUBE, raw -> codec.read(CUBE, raw)));
        assertEquals(Blocks.GOLD_BLOCK.defaultBlockState(), reopened.read(west, raw -> codec.read(west, raw)).section().getBlockState(1, 2, 3));
        assertEquals(Blocks.DIAMOND_BLOCK.defaultBlockState(), reopened.read(east, raw -> codec.read(east, raw)).section().getBlockState(1, 2, 3));
        reopened.close();
    }

    @Test void scanKeepsHealthyRegionsAndRetriesRecoveredRegionAfterRestart(@TempDir Path directory) throws Exception {
        CubeStorage seed = new CubeStorage(directory);
        seed.put(CUBE, marked(1));
        seed.put(OTHER, marked(2));
        seed.close();
        Path file = directory.resolve("r.0.1.-1.nbt");
        byte[] original = Files.readAllBytes(file);
        byte[] damaged = {1, 2, 3};
        Files.write(file, damaged);
        CubeStorage scanning = new CubeStorage(directory);
        List<Long> visited = new ArrayList<>();
        assertThrows(IOException.class, () -> scanning.forEachSaved((key, raw) -> visited.add(key)));
        assertEquals(List.of(OTHER), visited);
        assertThrows(IOException.class, () -> scanning.savedIn(3, 3, -4, -4));
        scanning.close();
        assertArrayEquals(damaged, Files.readAllBytes(file));
        Files.write(file, original);
        CubeStorage recovered = new CubeStorage(directory);
        visited.clear();
        recovered.forEachSaved((key, raw) -> visited.add(key));
        assertEquals(java.util.Set.of(CUBE, OTHER), java.util.Set.copyOf(visited));
        recovered.close();
    }

    @Test void quarantineAfterScanPreventsPublishingItsMarker(@TempDir Path directory) throws Exception {
        CubeStorage seed = new CubeStorage(directory);
        seed.put(CUBE, marked(1));
        seed.close();

        CubeStorage storage = new CubeStorage(directory);
        try {
            List<Long> visited = new ArrayList<>();
            storage.forEachSaved((key, raw) -> visited.add(key));
            assertEquals(List.of(CUBE), visited);
            Files.write(directory.resolve("r.0.1.-1.nbt"), new byte[]{1, 2, 3});
            assertThrows(IOException.class, () -> storage.read(CUBE));
            Path marker = directory.resolve("scanned");
            assertThrows(IOException.class, () -> storage.completeScan(() -> Files.createFile(marker)));
            assertFalse(Files.exists(marker));
        } finally {
            storage.close();
        }
    }

    @Test void leavesAnUnreadableRegionAloneUntilRestart(@TempDir Path directory) throws Exception {
        CubeStorage first = new CubeStorage(directory);
        first.put(CUBE, marked(1));
        first.close();
        Path region = directory.resolve(names(directory).get(0));
        byte[] original = Files.readAllBytes(region);
        // Tests run as any user, so stand in for a file without read permission with one that can't be read as a file.
        Path aside = directory.resolveSibling(directory.getFileName() + "-held");
        Files.move(region, aside);
        Files.createDirectory(region);

        CubeStorage blocked = new CubeStorage(directory);
        List<CubeStorage.Problem> problems = new ArrayList<>();
        blocked.onProblem(problems::add);
        assertThrows(IOException.class, () -> blocked.read(CUBE));
        assertEquals(1, problems.size());
        assertNull(problems.get(0).cube(), "an unreadable file is not renamed");
        assertThrows(IOException.class, () -> blocked.put(CUBE, marked(2)));
        // Fixed while the game runs: still never written over.
        Files.delete(region);
        Files.move(aside, region);
        blocked.flush();
        blocked.close();
        assertArrayEquals(original, Files.readAllBytes(region));
        assertEquals(1, names(directory).size(), "files " + names(directory));

        assertEquals(1, new CubeStorage(directory).read(CUBE).getInt("mark"), "after a restart the original contents load");
    }
}
