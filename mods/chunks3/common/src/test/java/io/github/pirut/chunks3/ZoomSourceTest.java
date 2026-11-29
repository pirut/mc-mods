package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.gen.CubePending;
import io.github.pirut.chunks3.zoom.ZoomTileData;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Zoom patch snapshots (see {@link ZoomSource}) against a world that records what is asked of it: ground and water
 * from Y 64 to 70 everywhere (cubes 4 to 5 with the headroom), each cube marked by where it came from.
 */
class ZoomSourceTest {
    private static Registry<Biome> biomes;

    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> registry.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes = registry.freeze();
    }

    private static final BlockState LIVE = Blocks.GOLD_BLOCK.defaultBlockState(), SAVED = Blocks.IRON_BLOCK.defaultBlockState(),
            GENERATED = Blocks.DIAMOND_BLOCK.defaultBlockState();

    /** A cube of air with one marker block at its corner, which air beside it keeps from the anti-xray filter. */
    private static LevelChunkSection marked(BlockState marker) {
        LevelChunkSection section = new LevelChunkSection(biomes);
        section.setBlockState(0, 0, 0, marker);
        return section;
    }

    private static final class Fake implements ZoomSource.World {
        final Map<Long, Cube> live = new HashMap<>();
        final Map<Long, CompoundTag> saved = new HashMap<>();
        final Map<Long, LevelChunkSection> savedSections = new HashMap<>();
        int generated;
        @Nullable RuntimeException failure;

        void save(int x, int y, int z, LevelChunkSection section, boolean untouched) {
            long key = CubeKey.pack(x, y, z);
            CompoundTag tag = new CompoundTag();
            tag.putLong("key", key);
            if (untouched) tag.putBoolean(CubeCodec.UNTOUCHED, true);
            saved.put(key, tag);
            savedSections.put(key, section);
        }

        @Override public int lowestTop(int cx, int cz) { return 64; }
        @Override public int highestTop(int cx, int cz) { return 70; }
        @Override public LongList savedIn(int minX, int maxX, int minZ, int maxZ) {
            LongArrayList keys = new LongArrayList();
            for (long key : saved.keySet()) {
                if (CubeKey.x(key) >= minX && CubeKey.x(key) <= maxX && CubeKey.z(key) >= minZ && CubeKey.z(key) <= maxZ) keys.add(key);
            }
            return keys;
        }
        @Nullable @Override public CompoundTag read(long key) { return saved.get(key); }
        @Override public LevelChunkSection decode(CompoundTag tag) {
            LevelChunkSection section = savedSections.get(tag.getLong("key"));
            return new LevelChunkSection(section.getStates().copy(), section.getBiomes());
        }
        @Override public LevelChunkSection generate(int x, int y, int z) {
            if (failure != null) throw failure;
            generated++;
            return marked(GENERATED);
        }
        @Override public int skyTop(int x, int z) { return 70; }
        @Nullable @Override public Cube live(long key) { return live.get(key); }
        @Nullable @Override public int[] liveTops(int cx, int cz) { return null; }
        @Override public void onServerThread(Runnable task) { task.run(); }
        @Override public boolean missingData(Throwable failure) { return false; }
    }

    private static ZoomTileData tile(Fake world, int cap) throws Exception {
        CompletableFuture<ZoomTileData> future = ZoomSource.tile(world, 0, 0, cap);
        return future.get(30, TimeUnit.SECONDS);
    }

    private static BlockState marker(ZoomTileData data, int y, int dx, int dz) {
        return data.states()[ZoomTileData.index(data.minY(), y, dx, dz)].get(0, 0, 0);
    }

    @Test void eachCubeComesLiveThenSavedThenGenerated() throws Exception {
        Fake world = new Fake();
        Cube live = new Cube(0, 4, 0, marked(LIVE));
        world.live.put(live.key, live);
        world.save(0, 4, 0, marked(SAVED), true);
        world.save(1, 4, 0, marked(SAVED), true);
        ZoomTileData data = tile(world, 12);
        assertEquals(ZoomTileData.Status.READY, data.status());
        assertEquals(4, data.minY());
        assertEquals(5, data.maxY());
        assertEquals(LIVE, marker(data, 4, 0, 0), "a loaded cube, unsaved edits and all");
        assertEquals(SAVED, marker(data, 4, 1, 0), "a saved one");
        assertEquals(GENERATED, marker(data, 4, -1, 0), "the rest generated");
        // 3x3 columns of two cubes, less the two that were had.
        assertEquals(16, world.generated);
    }

    @Test void aSnapshotNeverTouchesTheWorldsCubes() throws Exception {
        Fake world = new Fake();
        Cube live = new Cube(0, 4, 0, marked(LIVE));
        world.live.put(live.key, live);
        ZoomTileData data = tile(world, 12);
        // A copy: the loaded cube is never shared, and nothing was put in the world or saved (the World can't).
        assertNotSame(live.section.getStates(), data.states()[ZoomTileData.index(4, 4, 0, 0)]);
        assertEquals(1, world.live.size());
        assertTrue(world.saved.isEmpty());
        live.section.setBlockState(0, 0, 0, Blocks.AIR.defaultBlockState());
        assertEquals(LIVE, marker(data, 4, 0, 0));
    }

    @Test void editedCubesAboveRaiseTheRangeAndUntouchedOnesDoNot() throws Exception {
        Fake world = new Fake();
        world.save(1, 9, 0, marked(SAVED), true);
        assertEquals(5, tile(world, 12).maxY(), "untouched");
        world.save(1, 9, 0, marked(SAVED), false);
        assertEquals(9, tile(world, 12).maxY(), "a saved build");
        Fake live = new Fake();
        Cube tower = new Cube(-1, 8, 1, marked(LIVE));
        tower.edited = true;
        live.live.put(tower.key, tower);
        assertEquals(8, tile(live, 12).maxY(), "a live build");
        assertEquals(LIVE, marker(tile(live, 12), 8, -1, 1));
    }

    @Test void aTilePastTheCapStaysFarTerrain() throws Exception {
        Fake world = new Fake();
        world.save(0, 30, 0, marked(SAVED), false);
        assertEquals(ZoomTileData.Status.TALL, tile(world, 12).status());
        assertEquals(0, world.generated, "nothing made for it");
    }

    @Test void pendingDataIsAskedForAgainLater() throws Exception {
        Fake world = new Fake();
        world.failure = new CubePending(new CompletableFuture<>());
        assertEquals(ZoomTileData.Status.PENDING, tile(world, 12).status());
        world.failure = new IllegalStateException("broken");
        assertEquals(ZoomTileData.Status.FAILED, tile(world, 12).status());
    }

    @Test void oresNoFaceShowsTakeTheRocksIdAndTopsFoldInBuilds() throws Exception {
        Fake world = new Fake();
        // A cube of stone with an ore sealed in its middle, and a build reaching Y 79 in the next column.
        LevelChunkSection rock = new LevelChunkSection(biomes);
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) rock.setBlockState(x, y, z, Blocks.STONE.defaultBlockState());
        rock.setBlockState(8, 8, 8, Blocks.DIAMOND_ORE.defaultBlockState());
        rock.setBlockState(8, 15, 3, Blocks.DIAMOND_ORE.defaultBlockState());
        Cube live = new Cube(0, 4, 0, rock);
        world.live.put(live.key, live);
        LevelChunkSection build = new LevelChunkSection(biomes);
        build.setBlockState(5, 15, 5, Blocks.OAK_PLANKS.defaultBlockState());
        world.save(1, 4, 0, build, false);
        ZoomTileData data = tile(world, 12);
        var cube = data.states()[ZoomTileData.index(4, 4, 0, 0)];
        assertEquals(Blocks.STONE.defaultBlockState(), cube.get(8, 8, 8), "sealed in");
        assertEquals(Blocks.DIAMOND_ORE.defaultBlockState(), cube.get(8, 15, 3), "air above it shows it");
        assertEquals(Blocks.DIAMOND_ORE.defaultBlockState(), live.section.getBlockState(8, 8, 8), "the world's own cube keeps it");
        assertTrue(data.hidden() > 0);
        // The east column's tops: 70 from the generator, 79 where the build stands.
        int[] east = data.tops()[1 * 3 + 2];
        assertEquals(79, east[5 << 4 | 5]);
        assertEquals(70, east[3 << 4 | 3]);
    }
}
