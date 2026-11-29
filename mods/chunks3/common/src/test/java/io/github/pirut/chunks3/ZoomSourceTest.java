package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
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
        registry.bindTags(Map.of(
                BiomeTags.IS_FOREST, List.of(registry.getHolderOrThrow(Biomes.FOREST)),
                BiomeTags.IS_JUNGLE, List.of(registry.getHolderOrThrow(Biomes.JUNGLE)),
                BiomeTags.IS_TAIGA, List.of(registry.getHolderOrThrow(Biomes.TAIGA))
        ));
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
        @Nullable Holder<Biome> surfaceBiome;
        final Map<Long, RuntimeException> corruptSaved = new HashMap<>();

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
            long key = tag.getLong("key");
            RuntimeException corrupt = corruptSaved.get(key);
            if (corrupt != null) throw corrupt;
            LevelChunkSection section = savedSections.get(key);
            return new LevelChunkSection(section.getStates().copy(), section.getBiomes());
        }
        @Override public LevelChunkSection generate(int x, int y, int z) {
            if (failure != null) throw failure;
            generated++;
            return marked(GENERATED);
        }
        @Override public int skyTop(int x, int z) { return 70; }
        @Nullable @Override public Holder<Biome> biome(int x, int y, int z) { return surfaceBiome; }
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

    @Test void slabsStairsFencesAndRoofBlocksKeepExposedBlocksVisible() throws Exception {
        Fake world = new Fake();
        // Fill cubes 4 and 5 (the whole tile range) with stone; place real partial blocks beside/over ores and a roof at localY 15.
        LevelChunkSection lower = new LevelChunkSection(biomes);
        LevelChunkSection upper = new LevelChunkSection(biomes);
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            lower.setBlockState(x, y, z, Blocks.STONE.defaultBlockState());
            upper.setBlockState(x, y, z, Blocks.STONE.defaultBlockState());
        }
        // Beside/under real non-full-cube blocks that still return canOcclude() == true:
        lower.setBlockState(2, 8, 2, Blocks.DIAMOND_ORE.defaultBlockState());
        lower.setBlockState(2, 9, 2, Blocks.OAK_SLAB.defaultBlockState());
        lower.setBlockState(4, 8, 2, Blocks.DIAMOND_ORE.defaultBlockState());
        lower.setBlockState(4, 9, 2, Blocks.OAK_STAIRS.defaultBlockState());
        lower.setBlockState(6, 8, 2, Blocks.DIAMOND_ORE.defaultBlockState());
        lower.setBlockState(6, 9, 2, Blocks.OAK_FENCE.defaultBlockState());
        lower.setBlockState(8, 8, 2, Blocks.DIAMOND_ORE.defaultBlockState());
        lower.setBlockState(8, 9, 2, Blocks.OAK_FENCE_GATE.defaultBlockState());
        // Truly sealed ore in stone:
        lower.setBlockState(10, 8, 2, Blocks.DIAMOND_ORE.defaultBlockState());
        // Roof block at localY 15 of the top cube (cube 5):
        upper.setBlockState(5, 15, 5, Blocks.DIAMOND_ORE.defaultBlockState());
        world.live.put(CubeKey.pack(0, 4, 0), new Cube(0, 4, 0, lower));
        world.live.put(CubeKey.pack(0, 5, 0), new Cube(0, 5, 0, upper));

        ZoomTileData data = tile(world, 12);
        var lowCube = data.states()[ZoomTileData.index(4, 4, 0, 0)];
        var highCube = data.states()[ZoomTileData.index(4, 5, 0, 0)];
        assertEquals(Blocks.DIAMOND_ORE.defaultBlockState(), lowCube.get(2, 8, 2), "under a slab");
        assertEquals(Blocks.DIAMOND_ORE.defaultBlockState(), lowCube.get(4, 8, 2), "under stairs");
        assertEquals(Blocks.DIAMOND_ORE.defaultBlockState(), lowCube.get(6, 8, 2), "under a fence");
        assertEquals(Blocks.DIAMOND_ORE.defaultBlockState(), lowCube.get(8, 8, 2), "under a fence gate");
        assertEquals(Blocks.STONE.defaultBlockState(), lowCube.get(10, 8, 2), "sealed in full stone");
        assertEquals(Blocks.DIAMOND_ORE.defaultBlockState(), highCube.get(5, 15, 5), "roof at localY 15 opens to sky");
    }

    @Test void liveBiomesAreCopiedWithoutFlattening() throws Exception {
        Fake world = new Fake();
        Holder<Biome> plains = biomes.getHolderOrThrow(Biomes.PLAINS);
        Holder<Biome> desert = biomes.getHolderOrThrow(Biomes.DESERT);
        PalettedContainer<Holder<Biome>> biomeContainer = new PalettedContainer<>(biomes.asHolderIdMap(), plains, PalettedContainer.Strategy.SECTION_BIOMES);
        biomeContainer.set(2, 1, 3, desert);
        LevelChunkSection section = new LevelChunkSection(marked(LIVE).getStates().copy(), biomeContainer);
        Cube live = new Cube(0, 4, 0, section);
        world.live.put(live.key, live);

        ZoomTileData data = tile(world, 12);
        var copied = data.biomes()[ZoomTileData.index(4, 4, 0, 0)];
        assertEquals(plains, copied.get(0, 0, 0));
        assertEquals(desert, copied.get(2, 1, 3), "second biome preserved");
        // Mutating the live cube afterwards must not alter the snapshot.
        biomeContainer.set(2, 1, 3, plains);
        assertEquals(desert, copied.get(2, 1, 3), "snapshot is an independent copy");
    }

    @Test void corruptSavedTagsAboveAndInsideRangeAreSkipped() throws Exception {
        Fake world = new Fake();
        world.save(0, 9, 0, marked(SAVED), false);
        world.corruptSaved.put(CubeKey.pack(0, 9, 0), new IllegalArgumentException("corrupt above"));
        world.save(1, 4, 0, marked(SAVED), false);
        world.corruptSaved.put(CubeKey.pack(1, 4, 0), new IllegalArgumentException("corrupt inside"));

        ZoomTileData data = tile(world, 12);
        assertEquals(ZoomTileData.Status.READY, data.status());
        assertEquals(5, data.maxY(), "corrupt tag above did not raise range");
        assertEquals(GENERATED, marker(data, 4, 1, 0), "corrupt tag inside fell back to generator");
    }

    @Test void forestAndJungleBiomesGetTwoCanopyCubesWhenCapAllows() throws Exception {
        Fake plainsWorld = new Fake();
        plainsWorld.surfaceBiome = biomes.getHolderOrThrow(Biomes.PLAINS);
        assertEquals(5, tile(plainsWorld, 12).maxY(), "plains: 1 canopy cube");

        Fake forestWorld = new Fake();
        forestWorld.surfaceBiome = biomes.getHolderOrThrow(Biomes.FOREST);
        assertEquals(6, tile(forestWorld, 12).maxY(), "forest: 2 canopy cubes");
        assertEquals(5, tile(forestWorld, 2).maxY(), "tight cap keeps tile READY at 1 canopy cube");

        Fake jungleWorld = new Fake();
        jungleWorld.surfaceBiome = biomes.getHolderOrThrow(Biomes.JUNGLE);
        assertEquals(6, tile(jungleWorld, 12).maxY(), "jungle: 2 canopy cubes");

        Fake taigaWorld = new Fake();
        taigaWorld.surfaceBiome = biomes.getHolderOrThrow(Biomes.TAIGA);
        assertEquals(6, tile(taigaWorld, 12).maxY(), "taiga: 2 canopy cubes");
    }

    @Test void outsideRangeLiveHalosAreReducedToOpacityAndLightWithoutRealBlockIds() throws Exception {
        Fake world = new Fake();
        // Place diamond ore and glowstone in live cube ABOVE maxY (y = 6) and BELOW minY (y = 3).
        LevelChunkSection above = new LevelChunkSection(biomes);
        above.setBlockState(4, 0, 4, Blocks.DIAMOND_ORE.defaultBlockState(), false);
        above.setBlockState(5, 0, 5, Blocks.GLOWSTONE.defaultBlockState(), false);
        Cube liveAbove = new Cube(0, 6, 0, above);
        // Leave liveAbove.edited = false so it stays outside [minY=4, maxY=5] as topHalo!
        world.live.put(liveAbove.key, liveAbove);

        LevelChunkSection below = new LevelChunkSection(biomes);
        below.setBlockState(4, 15, 4, Blocks.DIAMOND_ORE.defaultBlockState(), false);
        Cube liveBelow = new Cube(0, 3, 0, below);
        world.live.put(liveBelow.key, liveBelow);

        ZoomTileData data = tile(world, 12);
        assertEquals(ZoomTileData.Status.READY, data.status());
        assertEquals(4, data.minY());
        assertEquals(5, data.maxY());
        assertNotNull(data.topHalo());
        assertNotNull(data.bottomHalo());

        // Center column index in 3x3 is 4.
        var topCenter = data.topHalo()[4];
        assertNotNull(topCenter);
        assertNotEquals(Blocks.DIAMOND_ORE.defaultBlockState(), topCenter.get(4, 0, 4), "no real ore id in reduced topHalo");
        assertTrue(topCenter.get(4, 0, 4).isSolidRender(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO), "opacity preserved");
        assertEquals(15, topCenter.get(5, 0, 5).getLightEmission(), "block light preserved");

        var bottomCenter = data.bottomHalo()[4];
        assertNotNull(bottomCenter);
        assertNotEquals(Blocks.DIAMOND_ORE.defaultBlockState(), bottomCenter.get(4, 15, 4), "no real ore id in reduced bottomHalo");
        assertTrue(bottomCenter.get(4, 15, 4).isSolidRender(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO));
    }

    @Test void cancelledSnapshotSkipsLiveCopyAndGeneration() throws Exception {
        Fake world = new Fake();
        int[] copies = {0};
        var result = ZoomSource.tile(world, 0, 0, 12, () -> true, () -> 42L, r -> { copies[0]++; r.run(); })
                .get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(ZoomTileData.Status.FAILED, result.data().status());
        assertEquals(0, copies[0], "cancelled snapshot must not consume server-thread copy budget");
        assertEquals(0, world.generated, "cancelled snapshot must not generate cubes");
    }
}
