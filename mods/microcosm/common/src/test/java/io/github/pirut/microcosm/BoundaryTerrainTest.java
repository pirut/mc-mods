package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.microcosm.gen.Edits;
import io.github.pirut.microcosm.gen.MicroGenerator;
import io.github.pirut.microcosm.gen.Seas;
import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BoundaryTerrainTest {
    private static MappedRegistry<Biome> biomes() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var biomes = new MappedRegistry<Biome>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> biomes.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes.freeze();
        return biomes;
    }

    private static MicroGenerator platform(Path folder) {
        var biomes = biomes();
        var air = new LevelChunkSection(biomes);
        var empty = new CubeGenerator() {
            public String id() { return "empty"; }
            public LevelChunkSection generate(int x, int y, int z) { return air; }
            public int surfaceY(int x, int z) { return 0; }
            public int seaLevel() { return 0; }
            public void farColumn(int level, int x, int z, FarColumn out) {}
        };
        var edits = Edits.load(folder);
        for (int x = -8; x <= 0; x++) for (int z = -4; z <= 3; z++) {
            edits.put(x, 84, z, Blocks.STONE.defaultBlockState());
            edits.put(x, 85, z, (z < 0 ? Blocks.GRASS_BLOCK : Blocks.SAND).defaultBlockState());
        }
        return new MicroGenerator("microcosm".hashCode(), biomes, empty, edits);
    }

    @Test void firstViewAcrossZeroGeneratesTheSandOnTheRaisedPlatform(@TempDir Path folder) {
        var generator = platform(folder);
        var slots = generator.slots();
        var home = slots.give(-4, 86, -1);
        int x = (int) home.toRealX(-3.5), y = (int) home.toRealY(86), z = (int) home.toRealZ(0) + 16;
        assertEquals(0, generator.revision(x >> 4, y >> 4, z >> 4));
        assertNotNull(TravelSite.inSlot(slots, home, -3.5, 86, -0.2, TravelSite.Search.ENTRY));

        // The first view extends beyond the landing search. Keep the first two cubes just as the server does.
        var lower = generator.generate(x >> 4, y >> 4, z >> 4);
        var upper = generator.generate(x >> 4, (y >> 4) + 1, z >> 4);
        var sand = slots.of(-4, 86, 0);
        assertNotNull(sand);
        assertEquals(sand, slots.atReal(x, z));
        assertNotEquals(0, generator.revision(x >> 4, y >> 4, z >> 4));
        for (int dz : new int[]{0, 6, 12}) {
            int expected = 0, actual = 0;
            for (int dy = 0; dy <= InPlace.RELIEF; dy++) {
                if (generator.real(sand, x, y + dy, z + dz, true).is(Blocks.SAND)) expected++;
                if ((dy < 16 ? lower : upper).getBlockState(x & 15, dy & 15, dz).is(Blocks.SAND)) actual++;
            }
            assertEquals(5, expected);
            assertEquals(expected, actual, "first view at z=" + (z + dz));
        }
    }

    @Test void coarseMeadowKeepsItsGrassAcrossASectionBoundary(@TempDir Path folder) {
        var generator = platform(folder);
        var slot = generator.slots().give(-4, 86, -1);
        int x0 = slot.realX(-4 * MicroSpace.SCALE), y0 = slot.realY(86 * MicroSpace.SCALE), z0 = slot.realZ(-4 * MicroSpace.SCALE);
        // At level 4 these centres straddle two sections. At level 5 each voxel spans four cube columns.
        for (int level : new int[]{4, 5}) {
            int half = 1 << (level - 1), x = x0 + half, z = z0 + half, y = y0 - half;
            assertTrue(generator.real(slot, x, y, z, false).is(Blocks.DIRT));
            assertTrue(generator.real(slot, x, y0 + half, z, false).isAir());
            boolean grass = false;
            for (int h = y + 1; h < y0 + half; h++) grass |= generator.real(slot, x, h, z, false).is(Blocks.GRASS_BLOCK);
            assertTrue(grass, "the centres must miss a real grass block");

            var far = new FarColumn();
            int shift = level + 4;
            generator.farColumn(level, x >> shift, z >> shift, far);
            var section = far.sections.get((y >> shift) - far.bottom);
            assertTrue(section.getBlockState(0, y >> level & 15, 0).is(Blocks.GRASS_BLOCK));
            assertTrue(generator.real(slot, x, y, z, false).is(Blocks.DIRT));

            // An edit in the corner protects the whole voxel, even if its centre lies in another cube.
            far.edited = (cx, cz) -> cx == (x0 >> 4) && cz == (z0 >> 4);
            generator.farColumn(level, x >> shift, z >> shift, far);
            section = far.sections.get((y >> shift) - far.bottom);
            assertTrue(section.getBlockState(0, y >> level & 15, 0).is(Blocks.DIRT));
        }

        // Grass under a roof must not turn the dirt in the cave green.
        generator.normalBlockChanged(new BlockPos(-4, 87, -4), Blocks.STONE.defaultBlockState());
        var cave = new FarColumn();
        generator.farColumn(4, x0 >> 8, z0 >> 8, cave);
        assertTrue(cave.sections.get((y0 >> 8) - 1 - cave.bottom).getBlockState(0, 15, 0).is(Blocks.DIRT));
    }

    private static BlockState sample(FarColumn far, int level, int x, int y, int z) {
        int index = (y >> (level + 4)) - far.bottom;
        if (index < 0 || index >= far.sections.size() || far.sections.get(index) == null) return Blocks.AIR.defaultBlockState();
        return far.sections.get(index).getBlockState(x >> level & 15, y >> level & 15, z >> level & 15);
    }

    @Test void exposedLakeKeepsItsWaterLineAcrossSampleSizes(@TempDir Path folder) {
        var generator = platform(folder);
        var slot = generator.slots().give(-4, 87, -3);
        var still = Blocks.WATER.defaultBlockState();
        for (int nx = -5; nx <= -3; nx++) for (int nz = -4; nz <= -2; nz++) {
            generator.edits().put(nx, 86, nz, still);
            generator.edits().put(nx, 87, nz, still);
        }
        int x = slot.realX(-4 * MicroSpace.SCALE + 64), z = slot.realZ(-3 * MicroSpace.SCALE + 64);
        int base = slot.realY(87 * MicroSpace.SCALE), top = base + Seas.TOP;
        assertSame(still, generator.real(slot, x, top, z, false));
        assertTrue(generator.real(slot, x, top + 1, z, false).isAir());

        // This fixture has no normal far blocks, so level 7 still samples the micro-world.
        float[] heights = {114, 113.875F, 114, 114, 114, 114, 112, 112};
        for (int level = 0; level < heights.length; level++) {
            int voxel = 1 << level, shift = level + 4;
            var far = new FarColumn();
            generator.farColumn(level, x >> shift, z >> shift, far);
            var water = sample(far, level, x, top, z);
            assertTrue(water.is(Blocks.WATER), "level " + level);
            assertEquals(heights[level], (Seas.TOP / voxel + Far.fill(water)) * voxel, "level " + level);
            assertSame(still, sample(far, level, x, top - voxel, z));
            assertTrue(sample(far, level, x, top + voxel, z).isAir());
            assertEquals(0, far.drops[(x >> level & 15) + 16 * (z >> level & 15)]);

            if (level == 4 || level == 5) {
                far.edited = (cx, cz) -> cx == (x >> 4) && cz == (z >> 4);
                generator.farColumn(level, x >> shift, z >> shift, far);
                assertSame(level == 4 ? Blocks.AIR.defaultBlockState() : still, sample(far, level, x, top, z));
            }
        }
        assertSame(still, generator.real(slot, x, top, z, false));
        assertTrue(generator.real(slot, x, top + 1, z, false).isAir());

        generator.normalBlockChanged(new BlockPos(-5, 87, -3), Blocks.STONE.defaultBlockState());
        var beach = new FarColumn();
        generator.farColumn(5, x >> 9, z >> 9, beach);
        var bank = generator.real(slot, x - 48, base + 112, z + 16, false);
        assertTrue(bank.blocksMotion());
        assertSame(bank, sample(beach, 5, x - 64, top, z));

        generator.normalBlockChanged(new BlockPos(-4, 89, -3), Blocks.STONE.defaultBlockState());
        var cave = new FarColumn();
        generator.farColumn(5, x >> 9, z >> 9, cave);
        assertSame(still, sample(cave, 5, x, top, z));

        // A flowing normal block also makes still micro water, but at a lower line.
        generator.normalBlockChanged(new BlockPos(-4, 89, -3), Blocks.AIR.defaultBlockState());
        generator.normalBlockChanged(new BlockPos(-4, 87, -3), still.setValue(LiquidBlock.LEVEL, 1));
        var stream = new FarColumn();
        generator.farColumn(6, x >> 10, z >> 10, stream);
        assertSame(still, sample(stream, 6, x, top, z));

        generator.normalBlockChanged(new BlockPos(-4, 87, -3), Blocks.LAVA.defaultBlockState());
        var lava = new FarColumn();
        generator.farColumn(5, x >> 9, z >> 9, lava);
        assertSame(Blocks.LAVA.defaultBlockState(), sample(lava, 5, x, top, z));
    }

    @Test void normalSeaDropChangesOnlyExposedUneditedWater(@TempDir Path folder) {
        var biomes = biomes();
        var still = Blocks.WATER.defaultBlockState();
        var flowing = still.setValue(LiquidBlock.LEVEL, 1);
        var stone = Blocks.STONE.defaultBlockState();
        for (int level : new int[]{7, 8}) {
            int v = 1 << (level - MicroSpace.SHIFT), row = 62 / v & 15;
            var sea = new LevelChunkSection(biomes);
            var roof = new LevelChunkSection(biomes);
            for (int x = 0; x < 8; x++) {
                sea.setBlockState(x, row, 0, still, false);
                sea.setBlockState(x, row - 1, 0, stone, false);
            }
            sea.setBlockState(3, row, 0, flowing, false);
            roof.setBlockState(4, 1, 0, stone, false);
            sea.setBlockState(5, row, 0, Blocks.SAND.defaultBlockState(), false);
            // Air, stone, sand and two water states plus eleven lava levels fill the 4-bit palette.
            // The edit at level 7 and the water adjustment at level 8 each need a 17th state.
            for (int i = 0; i < 11; i++) {
                sea.setBlockState(i, 0, 15, Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, i), false);
            }
            int sourceSize = sea.getStates().getSerializedSize();
            var main = new CubeGenerator() {
                public String id() { return "sea"; }
                public LevelChunkSection generate(int x, int y, int z) { throw new AssertionError("unexpected near generation"); }
                public int surfaceY(int x, int z) { return 60; }
                public int seaLevel() { return 62; }
                public boolean farBlocks() { return true; }
                public void farColumn(int l, int x, int z, FarColumn out) {
                    out.bottom = 62 >> (l + 4);
                    out.sections.add(sea);
                    out.sections.add(roof);
                    java.util.Arrays.fill(out.drops, (short) (l == 0 ? 28 : 284));
                    out.drops[1] = 0;
                    out.drops[2] = 27;
                }
            };
            var generator = new MicroGenerator(42, biomes, main, Edits.load(folder));
            var slot = generator.slots().give(-32, 62, -32);
            int x = slot.realX(-32 * MicroSpace.SCALE), z = slot.realZ(-32 * MicroSpace.SCALE);
            int y = slot.realY(62 * MicroSpace.SCALE), voxel = 1 << level;
            // A normal edit and a micro edit each protect the entire footprint, including its far corner.
            var grass = Blocks.GRASS_BLOCK.defaultBlockState();
            generator.normalBlockChanged(new BlockPos(-32 + 7 * v - 1, 62, -32 + v - 1), grass);
            var far = new FarColumn();
            far.edited = (cx, cz) -> cx == (x + 8 * voxel - 1 >> 4) && cz == (z + voxel - 1 >> 4);
            generator.farColumn(level, x >> (level + 4), z >> (level + 4), far);
            assertEquals(112, Far.fill(sample(far, level, x, y, z)) * voxel);
            assertEquals(sourceSize, sea.getStates().getSerializedSize(), "the source palette must not grow");
            assertSame(sea.getBiomes(), far.sections.getFirst().getBiomes());
            for (int i = 0; i < 11; i++) {
                var lava = Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, i);
                assertSame(lava, sea.getBlockState(i, 0, 15));
                assertSame(lava, far.sections.getFirst().getBlockState(i, 0, 15));
            }
            assertSame(still, sea.getBlockState(0, row, 0));
            assertSame(still, sea.getBlockState(6, row, 0));
            for (int i = 0; i < 8; i++) {
                assertEquals(0, far.drops[i]);
                assertSame(stone, sample(far, level, x + i * voxel, y - voxel, z));
                if (i == 0) continue;
                var expected = i == 6 && level == 7 ? grass : sea.getBlockState(i, row, 0);
                assertSame(expected, sample(far, level, x + i * voxel, y, z), "level " + level + ", column " + i);
            }
        }
    }
}
