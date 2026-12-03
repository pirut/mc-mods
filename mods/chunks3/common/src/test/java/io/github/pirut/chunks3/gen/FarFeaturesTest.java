package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.far.FarBuilds;
import io.github.pirut.chunks3.far.FarOverlay;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.placement.CountPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.RarityFilter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Trees for far terrain from the seed: how many a biome grows, where they stand and how canopy lifts the ground. */
class FarFeaturesTest {
    @BeforeAll static void registries() { net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap(); }

    private static final BlockState LEAVES = Blocks.OAK_LEAVES.defaultBlockState(), LOG = Blocks.OAK_LOG.defaultBlockState();
    private static Holder<Biome> plains;

    private static LevelChunkSection emptySection() {
        if (plains == null) plains = net.minecraft.data.registries.VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME)
                .getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS);
        Holder<Biome> biome = plains;
        return new LevelChunkSection(new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES),
                new PalettedContainer<>(new net.minecraft.core.IdMap<>() {
                    @Override public int getId(Holder<Biome> value) { return 0; }
                    @Override public Holder<Biome> byId(int id) { return biome; }
                    @Override public int size() { return 1; }
                    @Override public java.util.Iterator<Holder<Biome>> iterator() { return List.of(biome).iterator(); }
                }, biome, PalettedContainer.Strategy.SECTION_BIOMES));
    }

    private static final FarBuilds.Sections SECTIONS = (column, index) -> {
        while (column.sections.size() <= index) column.sections.add(null);
        if (column.sections.get(index) == null) column.sections.set(index, emptySection());
        return column.sections.get(index);
    };

    /** Grass ground {@code voxels} voxels deep, every voxel column lowered by {@code drop} blocks. */
    private static FarColumn grass(int voxels, double drop) {
        FarColumn column = new FarColumn();
        LevelChunkSection ground = emptySection();
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 0; y < voxels; y++)
            ground.setBlockState(x, y, z, y == voxels - 1 ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.DIRT.defaultBlockState(), false);
        ground.recalcBlockCounts();
        column.sections.add(ground);
        java.util.Arrays.fill(column.drops, (short) Math.round(drop * Far.DROP_UNIT));
        return column;
    }

    @Test void countsComeFromCountAndRarityModifiers() {
        assertEquals(10.0, FarFeatures.expectedCount(List.of(CountPlacement.of(10), InSquarePlacement.spread())), 1e-9);
        assertEquals(0.25, FarFeatures.expectedCount(List.of(RarityFilter.onAverageOnceEvery(4))), 0.15);
        assertEquals(1.0, FarFeatures.expectedCount(List.of(InSquarePlacement.spread())), 1e-9);
    }

    @Test void coverGrowsWithDensityAndCrowns() {
        FarFeatures.Tree oak = new FarFeatures.Tree(LEAVES, LOG, 4, 6, 2, 3, 1);
        double sparse = new FarFeatures.Profile(List.of(oak), 0.05).cover(), forest = new FarFeatures.Profile(List.of(oak), 10).cover();
        assertTrue(sparse < 0.01, "plains keep almost all their ground: " + sparse);
        assertTrue(forest > 0.5, "a forest is mostly under crowns: " + forest);
        assertEquals(1.0, new FarFeatures.Profile(List.of(oak), 10).canopyChance(), 1e-9, "and reads as closed canopy from afar");
        assertEquals(0.0, new FarFeatures.Profile(List.of(oak), 0.05).canopyChance(), 1e-9, "plains read as open");
        assertEquals(0, FarFeatures.Profile.NONE.cover());
    }

    @Test void canopyLiftsTheGroundVoxelWhenTheDropAllows() {
        // Level 5: 32-block voxels. Ground voxels 0..1 (top edge 64) lowered 20: ground at 44. Trees of 7 blocks.
        FarColumn column = grass(2, 20);
        assertTrue(FarFeatures.raise(column, 3, 3, 32, 7, LEAVES, SECTIONS, Integer.MAX_VALUE));
        assertEquals(LEAVES, column.sections.get(0).getBlockState(3, 1, 3));
        assertEquals(13 * Far.DROP_UNIT, Short.toUnsignedInt(column.drops[3 | 3 << 4]), "the top is now 64 - 13 = 51 = 44 + 7");
    }

    @Test void canopyAddsAVoxelWhenTheDropIsShort() {
        // Level 3: 8-block voxels. Ground voxels 0..1 (top edge 16) lowered 2: ground at 14. Trees of 7: canopy top 21.
        FarColumn column = grass(2, 2);
        assertTrue(FarFeatures.raise(column, 0, 0, 8, 7, LEAVES, SECTIONS, Integer.MAX_VALUE));
        assertEquals(LEAVES, column.sections.get(0).getBlockState(0, 2, 0));
        // Voxel 2 spans 16..24 before its drop; 24 - drop = 21, so the drop is 3.
        assertEquals(3 * Far.DROP_UNIT, Short.toUnsignedInt(column.drops[0]));
    }

    @Test void canopyStaysOffWaterAndUnderTheCeiling() {
        FarColumn wet = grass(2, 0);
        wet.sections.get(0).setBlockState(5, 1, 5, Blocks.WATER.defaultBlockState(), false);
        assertFalse(FarFeatures.raise(wet, 5, 5, 8, 7, LEAVES, SECTIONS, Integer.MAX_VALUE));
        FarColumn capped = grass(2, 0);
        assertFalse(FarFeatures.raise(capped, 0, 0, 8, 7, LEAVES, SECTIONS, 16), "no voxel above the ceiling at 16");
    }

    @Test void plantedTreesSkipExploredGroundAndWater() {
        FarColumn column = grass(4, 0);
        FarFeatures.Tree oak = new FarFeatures.Tree(LEAVES, LOG, 5, 5, 2, 3, 1);
        FarOverlay overlay = new FarOverlay(column, 1, 0, 0);
        // Level 1 column covers blocks 0..31; the trunk at 4, 4 stands on ground 7.
        FarFeatures.stand(column, overlay, oak, 4, 4, 7, 5);
        assertTrue(overlay.apply(SECTIONS) > 0);
        // Crown top is 7 + 5 + 1 = 13: voxel 6 (blocks 12..13) at voxel column 2, 2 holds leaves.
        assertEquals(LEAVES, column.sections.get(0).getBlockState(2, 6, 2));
        // Explored everywhere and water nowhere: nothing planted.
        FarColumn edited = grass(4, 0);
        edited.edited = (x, z) -> true;
        FarOverlay none = new FarOverlay(edited, 1, 0, 0);
        FarFeatures.plant(edited, none, FarFeatures.Profiles.of(java.util.List.of(plains)), 1L, (x, z) -> 7, (x, z) -> plains);
        assertTrue(none.isEmpty(), "edited everywhere: no guessed block column stands");
    }

    @Test void guessedCrownsStayOutOfEditedCubes() {
        // Cube column 1, 0 (blocks 16..31) has been edited: a strip a player cleared.
        FarColumn column = grass(4, 0);
        column.edited = (cx, cz) -> cx == 1 && cz == 0;
        FarOverlay overlay = new FarOverlay(column, 1, 0, 0);
        // A guessed oak at 14, 4 with a crown 2 wide reaches over into the strip at 15..16.
        FarFeatures.stand(column, overlay, new FarFeatures.Tree(LEAVES, LOG, 5, 5, 2, 3, 1), 14, 4, 7, 5);
        overlay.apply(SECTIONS);
        // Voxel column 7 (blocks 14..15) keeps the crown; voxel column 8 (blocks 16..17) is the strip's and stays bare.
        assertEquals(LEAVES, column.sections.get(0).getBlockState(7, 6, 2));
        for (int y = 4; y < 16; y++) assertEquals(Blocks.AIR.defaultBlockState(), column.sections.get(0).getBlockState(8, y, 2), "no guessed leaves in the strip at voxel " + y);
        // Canopy too: a voxel over an edited cube column is left as it was.
        assertTrue(column.editedIn(16, 0, 32));
        assertFalse(column.editedIn(0, 0, 16));
    }

    @Test void canopyUnderAnotherLayerLeavesTheSharedDropAlone() {
        // Level 5: 32-block voxels; ground voxels 0..1, End stone at voxel 21 (block 672) over the same voxel column, drop 20.
        FarColumn column = grass(2, 20);
        SECTIONS.section(column, 1).setBlockState(0, 21 & 15, 0, Blocks.END_STONE.defaultBlockState(), false);
        short before = column.drops[0];
        assertTrue(FarFeatures.raise(column, 0, 0, 32, 7, LEAVES, SECTIONS, 320));
        assertEquals(before, column.drops[0], "the End's rendered heights stay exactly where they were");
        assertEquals(Blocks.END_STONE.defaultBlockState(), column.sections.get(1).getBlockState(0, 21 & 15, 0));
        assertEquals(LEAVES, column.sections.get(0).getBlockState(0, 1, 0), "the canopy lies on the ground voxel instead");
        // Without a layer above, the drop lifts the canopy as before.
        FarColumn open = grass(2, 20);
        assertTrue(FarFeatures.raise(open, 0, 0, 32, 7, LEAVES, SECTIONS, 320));
        assertEquals(13 * Far.DROP_UNIT, Short.toUnsignedInt(open.drops[0]));
    }

    @Test void aTallTreeGetsAsManyVoxelsAsItNeeds() {
        // Level 2: 4-block voxels. Ground voxels 0..1 (top edge 8), trees of 9: canopy top 17, three more voxels lowered 3.
        FarColumn column = grass(2, 0);
        assertTrue(FarFeatures.raise(column, 0, 0, 4, 9, LEAVES, SECTIONS, Integer.MAX_VALUE));
        for (int y = 2; y <= 4; y++) assertEquals(LEAVES, column.sections.get(0).getBlockState(0, y, 0), "leaves at voxel " + y);
        assertEquals(Blocks.AIR.defaultBlockState(), column.sections.get(0).getBlockState(0, 5, 0));
        assertEquals(3 * Far.DROP_UNIT, Short.toUnsignedInt(column.drops[0]));
    }

    @Test void widerVoxelsShowTheSeedsOwnTreesWithGapsAndUnevenTops() {
        emptySection();
        FarFeatures.Tree oak = new FarFeatures.Tree(LEAVES, LOG, 4, 7, 2, 3, 1);
        // Four oaks a chunk: about a quarter of the ground under crowns.
        FarFeatures.Profiles woods = FarFeatures.Profiles.of(java.util.Map.of(plains.value(), new FarFeatures.Profile(List.of(oak), 4)));
        for (int level = 2; level <= FarFeatures.TREE_LEVELS; level++) {
            FarColumn column = grass(2, 0);
            int made = FarFeatures.canopy(column, level, 0, 0, woods, 11L, (x, z) -> 7, (x, z) -> plains, SECTIONS, Integer.MAX_VALUE);
            assertTrue(made > 8 && made < 230, "trees with ground between them at level " + level + ": " + made);
            java.util.Set<Short> tops = new java.util.HashSet<>();
            int leaves = 0;
            for (int at = 0; at < 256; at++) if (column.drops[at] != 0 || column.sections.get(0).getBlockState(at & 15, 2, at >> 4) == LEAVES) { leaves++; tops.add(column.drops[at]); }
            assertTrue(leaves > 8, "leaves stand at level " + level);
            assertTrue(tops.size() > 1, "tree tops differ at level " + level);
            // The same trees every time.
            FarColumn again = grass(2, 0);
            assertEquals(made, FarFeatures.canopy(again, level, 0, 0, woods, 11L, (x, z) -> 7, (x, z) -> plains, SECTIONS, Integer.MAX_VALUE));
            assertTrue(java.util.Arrays.equals(column.drops, again.drops));
        }
        // No trees in the biome: bare ground.
        FarColumn bare = grass(2, 0);
        assertEquals(0, FarFeatures.canopy(bare, 2, 0, 0, FarFeatures.Profiles.NONE, 11L, (x, z) -> 7, (x, z) -> plains, SECTIONS, Integer.MAX_VALUE));
    }

    @Test void canopyGathersInGroves() {
        // Neighbouring 8-block voxels mostly agree, and over a wide area about half falls under a 0.5 chance.
        int agree = 0, under = 0, n = 0;
        for (int z = 0; z < 2048; z += 8) for (int x = 0; x < 2048; x += 8) {
            boolean here = FarFeatures.patches(7L, x, z) < 0.5, east = FarFeatures.patches(7L, x + 8, z) < 0.5;
            if (here == east) agree++;
            if (here) under++;
            n++;
        }
        assertTrue(agree > 0.8 * n, "groves, not speckle: " + agree + " of " + n);
        assertTrue(under > 0.35 * n && under < 0.65 * n, "about half: " + under + " of " + n);
    }

    @Test void layoutIsTheSameEveryTime() {
        assertEquals(FarFeatures.chunkSeed(99L, 3, -7), FarFeatures.chunkSeed(99L, 3, -7));
        assertTrue(FarFeatures.chunkSeed(99L, 3, -7) != FarFeatures.chunkSeed(99L, -7, 3));
        double u = FarFeatures.unit(FarFeatures.mix(5L, 1, 2, 3));
        assertTrue(u >= 0 && u < 1);
    }
}
