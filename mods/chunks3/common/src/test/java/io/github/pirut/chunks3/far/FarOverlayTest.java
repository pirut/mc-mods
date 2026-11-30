package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.FarColumn;
import java.nio.file.Path;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Downsampling features standing on far ground into a column's voxels at each level, and the summaries they come from. */
class FarOverlayTest {
    @BeforeAll static void registries() { net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap(); }

    private static final BlockState LEAVES = Blocks.OAK_LEAVES.defaultBlockState(), LOG = Blocks.OAK_LOG.defaultBlockState(),
            ROOF = Blocks.SPRUCE_PLANKS.defaultBlockState(), WALL = Blocks.COBBLESTONE.defaultBlockState(), DIRT = Blocks.DIRT.defaultBlockState();

    private static Holder<Biome> plains;

    static LevelChunkSection emptySection() {
        if (plains == null) {
            var biomes = net.minecraft.data.registries.VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME);
            plains = biomes.getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS);
        }
        Holder<Biome> biome = plains;
        return new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES),
                new PalettedContainer<>(new net.minecraft.core.IdMap<>() {
                    @Override public int getId(Holder<Biome> value) { return 0; }
                    @Override public Holder<Biome> byId(int id) { return biome; }
                    @Override public int size() { return 1; }
                    @Override public java.util.Iterator<Holder<Biome>> iterator() { return java.util.List.of(biome).iterator(); }
                }, biome, PalettedContainer.Strategy.SECTION_BIOMES));
    }

    /** A column whose ground is {@code groundVoxels} voxels of dirt from voxel 0 up, every voxel column dropped by {@code drop} blocks. */
    private static FarColumn column(int groundVoxels, float drop) {
        FarColumn column = new FarColumn();
        column.bottom = 0;
        LevelChunkSection ground = emptySection();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 0; y < groundVoxels; y++) ground.setBlockState(x, y, z, DIRT, false);
        ground.recalcBlockCounts();
        column.sections.add(ground);
        java.util.Arrays.fill(column.drops, (short) Math.round(drop * Far.DROP_UNIT));
        return column;
    }

    private static final FarBuilds.Sections SECTIONS = (column, index) -> {
        while (column.sections.size() <= index) column.sections.add(null);
        if (column.sections.get(index) == null) column.sections.set(index, emptySection());
        return column.sections.get(index);
    };

    private static BlockState at(FarColumn column, int vx, int k, int vz) {
        int index = (k >> 4) - column.bottom;
        LevelChunkSection section = index < column.sections.size() ? column.sections.get(index) : null;
        return section == null ? Blocks.AIR.defaultBlockState() : section.getBlockState(vx, k & 15, vz);
    }

    @Test void aTreeAtTwoBlockVoxelsIsACrownOnATrunk() {
        // Level 1: 2-block voxels; ground fills voxels 0..3, so blocks up to y 7 are ground and y 8 is the first above.
        FarColumn column = column(4, 0);
        FarOverlay overlay = new FarOverlay(column, 1, 0, 0);
        assertEquals(7, overlay.groundY(5, 5));
        // A trunk from 8 to 11 at x 10, z 10 and a 3x3 crown from 12 to 15 round it.
        overlay.column(10, 10, 8, 11, LOG, LOG);
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) overlay.column(10 + dx, 10 + dz, 12, 15, LEAVES, LEAVES);
        assertTrue(overlay.apply(SECTIONS) > 0);
        // Voxel column x 5, z 5 (blocks 10..11): logs in voxels 4 and 5 (blocks 8..11), leaves in 6 and 7 (blocks 12..15).
        assertEquals(LOG, at(column, 5, 4, 5));
        assertEquals(LEAVES, at(column, 5, 6, 5));
        assertEquals(LEAVES, at(column, 5, 7, 5));
        assertEquals(Blocks.AIR.defaultBlockState(), at(column, 5, 8, 5));
        // Ground is never cut into.
        assertEquals(DIRT, at(column, 5, 3, 5));
    }

    @Test void aLoneTreeStaysOutOfEightBlockVoxelsButAForestShows() {
        FarColumn lone = column(2, 0), forest = column(2, 0);
        // Level 3: 8-block voxels, 512 blocks each; a voxel needs 64 blocks standing in it. Ground tops at y 15.
        FarOverlay one = new FarOverlay(lone, 3, 0, 0), many = new FarOverlay(forest, 3, 0, 0);
        // One trunk of 6 blocks in voxel column 0, 0.
        one.column(3, 3, 16, 21, LOG, LEAVES);
        assertEquals(0, one.apply(SECTIONS));
        // A closed canopy over the whole voxel column: 64 block columns, each 3 blocks of leaves at 18..20.
        for (int z = 0; z < 8; z++) for (int x = 0; x < 8; x++) many.column(x, z, 18, 20, LEAVES, LEAVES);
        assertEquals(1, many.apply(SECTIONS));
        assertEquals(LEAVES, at(forest, 0, 2, 0));
    }

    @Test void topsTakeTheRoofAndBodiesTheWalls() {
        FarColumn column = column(2, 0);
        FarOverlay overlay = new FarOverlay(column, 2, 0, 0);
        // Level 2: 4-block voxels, ground tops at y 7. A house over voxel column 1, 1 (blocks 4..7): walls 8..11, roof 12..15.
        for (int z = 4; z < 8; z++) for (int x = 4; x < 8; x++) overlay.column(x, z, 8, 15, WALL, ROOF);
        overlay.apply(SECTIONS);
        assertEquals(WALL, at(column, 1, 2, 1));
        assertEquals(ROOF, at(column, 1, 3, 1));
    }

    @Test void featuresStandOnDroppedGround() {
        // Level 2: 4-block voxels, ground voxels 0..1, dropped 3 blocks: the ground's top block is y 4, not 7.
        FarColumn column = column(2, 3);
        FarOverlay overlay = new FarOverlay(column, 2, 0, 0);
        assertEquals(4, overlay.groundY(0, 0));
        // Blocks 5..8 lie in voxel 2 once lowered: floor((5 + 0.5 + 3) / 4) = 2 .. floor((8 + 0.5 + 3) / 4) = 2.
        for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) overlay.column(x, z, 5, 8, LEAVES, LEAVES);
        overlay.apply(SECTIONS);
        assertEquals(LEAVES, at(column, 0, 2, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), at(column, 0, 3, 0));
    }

    @Test void groundStopsUnderTheCeiling() {
        // End stone far above (voxel 40 at level 1, y 80) is not this ground: features still stand on the dirt.
        FarColumn column = column(4, 0);
        SECTIONS.section(column, 2).setBlockState(0, 40 & 15, 0, Blocks.END_STONE.defaultBlockState(), false);
        FarOverlay capped = new FarOverlay(column, 1, 0, 0, 64), open = new FarOverlay(column, 1, 0, 0);
        assertEquals(7, capped.groundY(0, 0));
        assertEquals(81, open.groundY(0, 0));
    }

    @Test void neededFillGrowsWithTheVoxel() {
        assertEquals(1, FarOverlay.needed(1));
        assertEquals(8, FarOverlay.needed(2));
        assertEquals(64, FarOverlay.needed(3));
        assertEquals(512, FarOverlay.needed(4));
    }

    // Summaries of generated cubes ---------------------------------------------------------------

    private static PalettedContainer<BlockState> cube() {
        return new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
    }

    @Test void featureSummariesKeepTreesAndBuildingsButNotGround() {
        PalettedContainer<BlockState> states = cube();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 4; y++) states.set(x, y, z, Blocks.STONE.defaultBlockState());
            states.set(x, 4, z, Blocks.GRASS_BLOCK.defaultBlockState());
            states.set(x, 5, z, Blocks.SHORT_GRASS.defaultBlockState());
        }
        // A tree: trunk 5..8 at 2, 2 with a crown 9..11 round it; a hut of cobblestone 5..7 with a plank roof at 8.
        for (int y = 5; y <= 8; y++) states.set(2, y, 2, LOG);
        for (int z = 1; z <= 3; z++) for (int x = 1; x <= 3; x++) for (int y = 9; y <= 11; y++) states.set(x, y, z, LEAVES);
        for (int z = 10; z <= 11; z++) for (int x = 10; x <= 11; x++) { for (int y = 5; y <= 7; y++) states.set(x, y, z, WALL); states.set(x, 8, z, ROOF); }
        FarBuilds.Summary summary = FarBuilds.summarizeFeatures(states);
        assertTrue(summary != null);
        assertEquals(13, summary.area(), "nine crown columns and four hut columns");
        assertEquals(5, summary.low());
        assertEquals(11, summary.tops()[2 + 16 * 2]);
        assertEquals(8, summary.tops()[11 + 16 * 11]);
        assertEquals(-1, summary.tops()[6 + 16 * 6], "bare grass is ground");
        assertEquals(LEAVES, summary.block(), "the tops are mostly leaves (9 against 4 roof)");
        PalettedContainer<BlockState> bare = cube();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) bare.set(x, 0, z, Blocks.SAND.defaultBlockState());
        assertEquals(null, FarBuilds.summarizeFeatures(bare));
    }

    @Test void exploredColumnsSurviveReopening(@TempDir Path folder) {
        FarBuilds builds = new FarBuilds(folder.resolve("builds"));
        assertTrue(builds.markExplored(300, -5));
        assertTrue(!builds.markExplored(300, -5), "already known");
        builds.flush();
        FarBuilds again = new FarBuilds(folder.resolve("builds"));
        assertTrue(again.explored(300, -5));
        assertTrue(!again.explored(301, -5));
        assertTrue(!again.explored(300 + 256, -5), "another square");
    }

    @SuppressWarnings("unused") private static final Object UNUSED = BuiltInRegistries.BLOCK;
}
