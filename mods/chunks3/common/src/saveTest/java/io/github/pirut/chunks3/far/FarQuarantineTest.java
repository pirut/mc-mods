package io.github.pirut.chunks3.far;

import io.github.pirut.chunks3.CubeCodec;
import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeStorage;
import io.github.pirut.chunks3.SaveTestRegistries;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FarQuarantineTest {
    private static CubeGenerator generator() {
        return new CubeGenerator() {
            public String id() { return "quarantine-fixture"; }
            public int surfaceY(int x, int z) { return 0; }
            public int seaLevel() { return 0; }
            public LevelChunkSection generate(int x, int y, int z) { throw new AssertionError("Unexpected generation"); }
            public void farColumn(int level, int x, int z, FarColumn column) {}
        };
    }

    @Test void badCubeDoesNotHideHealthyBuildsInThisOrAnotherRegion(@TempDir Path world) throws Exception {
        var biomes = SaveTestRegistries.biomes();
        var codec = new CubeCodec(biomes);
        Path saves = world.resolve("cubes");
        CubeStorage seed = new CubeStorage(saves);
        int[] xs = {8000, 8001, 8016};
        LevelChunkSection section = new LevelChunkSection(biomes);
        section.setBlockState(1, 8, 3, Blocks.DIAMOND_BLOCK.defaultBlockState());
        for (int x : xs) {
            var tag = codec.writeGenerated(x, 0, 0, section, List.of());
            tag.remove(CubeCodec.UNTOUCHED);
            if (x == xs[0]) tag.putString("blocks", "undecodable");
            seed.put(CubeKey.pack(x, 0, 0), tag);
        }
        seed.close();
        CubeStorage storage = new CubeStorage(saves);
        FarServer far = new FarServer(generator(), storage, codec, biomes,
                new FarStore(world.resolve("far"), "fixture", 1L << 24, ignored -> {}));
        try {
            far.settle();
            assertTrue(storage.protectedSave(CubeKey.pack(xs[0], 0, 0)));
            FarBuilds index = new FarBuilds(world.resolve("builds"));
            assertFalse(index.scanned());
            for (int x : new int[]{xs[1], xs[2]}) {
                assertEquals(Blocks.DIAMOND_BLOCK.defaultBlockState(), index.in(x, x, 0, 0).get(CubeKey.pack(x, 0, 0)).block());
            }
        } finally {
            far.close();
            storage.close();
        }
    }

    @Test void unattendedStartupAndFarReadsPreserveBuildsAcrossRestart(@TempDir Path world) throws Exception {
        var biomes = SaveTestRegistries.biomes();
        var generator = generator();
        int x = 8000, z = -8000;
        long key = CubeKey.pack(x, 0, z), column = Far.key(0, x, z);
        Path cubes = Files.createDirectory(world.resolve("cubes"));
        Path file = cubes.resolve("r.1000.0.-1000.nbt");
        byte[] damage = {3, 1, 4}, kept = {9, 2, 6}, tops = new byte[256];
        Arrays.fill(tops, (byte) 8);
        long restoredKey = CubeKey.pack(x + 1, 0, z);
        CubeCodec codec = new CubeCodec(biomes);
        LevelChunkSection section = new LevelChunkSection(biomes);
        section.setBlockState(2, 9, 4, Blocks.DIAMOND_BLOCK.defaultBlockState());
        var edited = codec.writeGenerated(x + 1, 0, z, section, List.of());
        edited.remove(CubeCodec.UNTOUCHED);
        CubeStorage oldWorld = new CubeStorage(cubes);
        oldWorld.put(restoredKey, edited);
        oldWorld.close();
        byte[] backup = Files.readAllBytes(file);
        Files.write(file, damage);
        Path index = world.resolve("builds");
        FarBuilds seed = new FarBuilds(index);
        seed.put(key, new FarBuilds.Summary(tops, 3, Blocks.GOLD_BLOCK.defaultBlockState()));
        seed.flush();
        Path cache = world.resolve("far");
        try (FarStore store = new FarStore(cache, "fixture", 1L << 24, ignored -> {})) {
            store.flush();
            store.put(column, store.epoch(column), kept);
        }

        for (int boot = 0; boot < 2; boot++) {
            CubeStorage storage = new CubeStorage(cubes);
            FarStore store = new FarStore(cache, "fixture", 1L << 24, ignored -> {});
            FarServer far = new FarServer(generator, storage, codec, biomes, store);
            try {
                far.settle();
                store.flush();
                assertTrue(storage.protectedSave(key));
                FarBuilds partial = new FarBuilds(index);
                assertFalse(partial.scanned());
                assertFalse(partial.in(x + 1, x + 1, z, z).containsKey(restoredKey));
                assertThrows(UncheckedIOException.class, () -> far.column(column).edited.edited(x, z));
                assertThrows(IOException.class, () -> far.edited(0, x, z));
                assertThrows(IOException.class, () -> far.foldSavedCubes(0, x, z, new FarColumn()));
                assertArrayEquals(kept, store.get(column));
            } finally {
                far.close();
                storage.close();
            }
            try (var files = Files.list(cubes)) { assertEquals(java.util.List.of(file), files.toList()); }
            assertArrayEquals(damage, Files.readAllBytes(file));
            var build = new FarBuilds(index).in(x, x, z, z).get(key);
            assertArrayEquals(tops, build.tops());
            assertEquals(3, build.low());
            assertEquals(Blocks.GOLD_BLOCK.defaultBlockState(), build.block());
        }

        Files.write(file, backup);
        CubeStorage repaired = new CubeStorage(cubes);
        FarServer far = new FarServer(generator, repaired, codec, biomes, new FarStore(cache, "fixture", 1L << 24, ignored -> {}));
        try {
            far.settle();
            FarBuilds complete = new FarBuilds(index);
            assertTrue(complete.scanned());
            var restored = complete.in(x + 1, x + 1, z, z).get(restoredKey);
            assertNotNull(restored);
            assertEquals(Blocks.DIAMOND_BLOCK.defaultBlockState(), restored.block());
            assertEquals(9, restored.low());
            assertEquals(9, restored.tops()[2 + 16 * 4]);
            assertEquals(1, restored.area());
        } finally {
            far.close();
            repaired.close();
        }
    }
}
