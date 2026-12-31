package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.pirut.chunks3.gen.FarColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

/** Level 0 columns with saved cubes folded in: each voxel column's drop follows what now stands on top. */
class FarBlockDropsTest {
    @Test void waterOnTopDropsANinthOfABlockAndGroundNone() {
        LevelChunkSection section = new LevelChunkSection(io.github.pirut.chunks3.gen.SurfacePacketFixtures.biomes());
        // A pond a player filled, over stone; and grass where a pond was drained.
        section.setBlockState(0, 4, 0, Blocks.STONE.defaultBlockState(), false);
        section.setBlockState(0, 5, 0, Blocks.WATER.defaultBlockState(), false);
        section.setBlockState(1, 3, 0, Blocks.GRASS_BLOCK.defaultBlockState(), false);
        section.recalcBlockCounts();
        FarColumn column = new FarColumn();
        column.sections.add(section);
        java.util.Arrays.fill(column.drops, (short) 99);
        FarServer.blockDrops(column);
        assertEquals(Math.round((1 - Far.WATER_SURFACE) * Far.DROP_UNIT), column.drops[0]);
        assertEquals(0, column.drops[1]);
        assertEquals(0, column.drops[2], "an empty voxel column has no drop");
    }

    /** A waterfall saved in a cube: falling water (vanilla's level 8) down a cliff, under its source, a block wide. */
    @Test void aWaterfallStandsAsFullWaterVoxelsUnderItsSurface() {
        LevelChunkSection section = new LevelChunkSection(io.github.pirut.chunks3.gen.SurfacePacketFixtures.biomes());
        var falling = Blocks.WATER.defaultBlockState().setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 8);
        var flowing = Blocks.WATER.defaultBlockState().setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 3);
        section.setBlockState(0, 0, 0, Blocks.STONE.defaultBlockState(), false);
        for (int y = 1; y < 12; y++) section.setBlockState(0, y, 0, FarServer.blockVoxel(falling), false);
        section.setBlockState(0, 12, 0, FarServer.blockVoxel(Blocks.WATER.defaultBlockState()), false);
        section.setBlockState(1, 1, 0, FarServer.blockVoxel(flowing), false);
        var waterlogged = Blocks.OAK_FENCE.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true);
        section.setBlockState(2, 1, 0, FarServer.blockVoxel(waterlogged), false);
        section.recalcBlockCounts();
        for (int y = 1; y <= 12; y++) assertEquals(1.0F, Far.fill(section.getBlockState(0, y, 0)), "every waterfall cell a whole voxel, so their sides meet");
        assertEquals(Blocks.WATER.defaultBlockState(), section.getBlockState(1, 1, 0), "flowing water a whole voxel too");
        assertEquals(waterlogged, section.getBlockState(2, 1, 0), "a waterlogged block stays one");
        FarColumn column = new FarColumn();
        column.sections.add(section);
        FarServer.blockDrops(column);
        assertEquals(Math.round((1 - Far.WATER_SURFACE) * Far.DROP_UNIT), column.drops[0], "the surface from the top water alone");
        assertEquals(0, column.drops[2], "a fence on top: no drop");
    }

    /** A meadow in a saved cube stood as a grid of cubes, one for each flower, seen from above. */
    @Test void smallPlantsStandAsNoBlockFromAfar() {
        var grass = Blocks.GRASS_BLOCK.defaultBlockState();
        for (var plant : new net.minecraft.world.level.block.Block[] {Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY, Blocks.POPPY, Blocks.ALLIUM,
                Blocks.SHORT_GRASS, Blocks.TALL_GRASS, Blocks.FERN, Blocks.DEAD_BUSH, Blocks.OAK_SAPLING, Blocks.WHEAT, Blocks.BROWN_MUSHROOM, Blocks.SUGAR_CANE,
                Blocks.VINE, Blocks.GLOW_LICHEN, Blocks.MOSS_CARPET, Blocks.CAVE_VINES, Blocks.CAVE_VINES_PLANT, Blocks.HANGING_ROOTS, Blocks.BAMBOO_SAPLING}) {
            assertEquals(Blocks.AIR.defaultBlockState(), FarServer.blockVoxel(plant.defaultBlockState()), plant.toString());
            for (int size : new int[] {2, 4, 8}) {
                // Ground up to the middle of the box, and the plant on every column of it: the ground still shows.
                LevelChunkSection cube = new LevelChunkSection(io.github.pirut.chunks3.gen.SurfacePacketFixtures.biomes());
                for (int z = 0; z < size; z++) for (int x = 0; x < size; x++) {
                    for (int y = 0; y < size / 2; y++) cube.setBlockState(x, y, z, grass, false);
                    cube.setBlockState(x, size / 2, z, plant.defaultBlockState(), false);
                }
                assertEquals(grass, FarServer.downsample(cube, 0, 0, 0, size), plant + " at " + size);
                // A box of nothing but plants is empty.
                LevelChunkSection above = new LevelChunkSection(io.github.pirut.chunks3.gen.SurfacePacketFixtures.biomes());
                for (int z = 0; z < size; z++) for (int x = 0; x < size; x++) above.setBlockState(x, 0, z, plant.defaultBlockState(), false);
                assertEquals(Blocks.AIR.defaultBlockState(), FarServer.downsample(above, 0, 0, 0, size), plant + " alone at " + size);
            }
        }
        // What has a body stays.
        for (var block : new net.minecraft.world.level.block.Block[] {Blocks.AZALEA, Blocks.OAK_LEAVES, Blocks.OAK_FENCE, Blocks.SNOW}) {
            assertEquals(block.defaultBlockState(), FarServer.blockVoxel(block.defaultBlockState()), block.toString());
        }
    }

    /**
     * Saved/touched shallow-water cubes (1..11 blocks deep, as in the Florida Keys) must downsample to water
     * at every edit LOD level (L1..L4) rather than turning into dry sand/stone land because of submerged seabed
     * blocks underneath, while dry islands, piers/bridges standing above water, and fully solid seabed cubes stay solid.
     */
    @Test void shallowWaterDownsamplesToWaterNotDryLandWhileBuildsAboveWaterStaySolid() {
        var sand = Blocks.SAND.defaultBlockState();
        var water = Blocks.WATER.defaultBlockState();
        var kelp = Blocks.SEAGRASS.defaultBlockState();
        var bricks = Blocks.STONE_BRICKS.defaultBlockState();
        var grass = Blocks.GRASS_BLOCK.defaultBlockState();

        // 1. 1-block and 2-block shallow water over sand at L2 (size=4), L3 (size=8), and L4 (size=16).
        for (int size : new int[] {2, 4, 8, 16}) {
            for (int depth : new int[] {1, Math.min(2, size - 1), Math.min(5, size - 1)}) {
                LevelChunkSection cube = new LevelChunkSection(io.github.pirut.chunks3.gen.SurfacePacketFixtures.biomes());
                int waterTop = size - 1;
                int bedTop = waterTop - depth;
                for (int z = 0; z < size; z++) for (int x = 0; x < size; x++) {
                    for (int y = 0; y <= bedTop; y++) cube.setBlockState(x, y, z, sand, false);
                    for (int y = bedTop + 1; y <= waterTop; y++) {
                        cube.setBlockState(x, y, z, y == bedTop + 1 && depth >= 2 && ((x + z) & 1) == 0 ? kelp : water, false);
                    }
                }
                var result = FarServer.downsample(cube, 0, 0, 0, size);
                assertEquals(Blocks.WATER, result.getBlock(),
                        "shallow water (depth=" + depth + ", size=" + size + ") must stay water, got " + result);
            }
        }

        // 2. Underwater solid seabed cube (no water inside the box) stays solid sand.
        LevelChunkSection solidBed = new LevelChunkSection(io.github.pirut.chunks3.gen.SurfacePacketFixtures.biomes());
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) solidBed.setBlockState(x, y, z, sand, false);
        assertEquals(sand, FarServer.downsample(solidBed, 0, 0, 0, 16), "solid submerged seabed box with no water stays solid");

        // 3. Bridge deck standing above shallow water stays solid stone bricks.
        LevelChunkSection bridge = new LevelChunkSection(io.github.pirut.chunks3.gen.SurfacePacketFixtures.biomes());
        for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
            bridge.setBlockState(x, 0, z, sand, false);
            bridge.setBlockState(x, 1, z, water, false);
            bridge.setBlockState(x, 3, z, bricks, false);
        }
        assertEquals(bricks, FarServer.downsample(bridge, 0, 0, 0, 4), "bridge deck over water must stay solid");

        // 4. Shoreline box: half dry grass island + half shallow water -> dry grass (never submerged seabed sand).
        LevelChunkSection shore = new LevelChunkSection(io.github.pirut.chunks3.gen.SurfacePacketFixtures.biomes());
        for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
            if (x < 2) {
                for (int y = 0; y < 3; y++) shore.setBlockState(x, y, z, sand, false);
                shore.setBlockState(x, 3, z, grass, false);
            } else {
                shore.setBlockState(x, 0, z, sand, false);
                shore.setBlockState(x, 1, z, sand, false);
                shore.setBlockState(x, 2, z, water, false);
            }
        }
        assertEquals(grass, FarServer.downsample(shore, 0, 0, 0, 4), "shoreline box picks dry island top, not submerged sand");
    }
}
