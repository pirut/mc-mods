package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.*;

import javax.annotation.Nullable;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The hooks a generator may use to ask more of its near columns than of its far ones. Forest on flat ground. */
class FarColumnHooksTest {
    @BeforeAll static void boot() { SurfacePacketFixtures.biomes(); }

    private static class Forest extends SurfaceGenerator {
        /** The cover cannot be had for single columns, as when data for the trees is not there. */
        boolean lacking, without;
        int near, woodedKept, woodedAsked;
        BlockState soil = GRASS;
        /** Near cover is made without data: counted up, and what was made so is used while {@link #stillGood}. */
        boolean without_data, stillGood = true;
        long lacked;
        int reused;
        /** The cover for trees cannot be had: none grow there, and that is noted. */
        volatile boolean treeless;
        /** The thread named "late" waits here once it has listed the chunk at the origin without its trees. */
        final java.util.concurrent.CountDownLatch listed = new java.util.concurrent.CountDownLatch(1),
                go = new java.util.concurrent.CountDownLatch(1);
        final ThreadLocal<Boolean> atOrigin = ThreadLocal.withInitial(() -> false);

        Forest() { super(5L, SurfacePacketFixtures.biomes(), RandomSource.create(5L)); }

        Surface cover(int trees) {
            return new Surface(holder(SurfacePacketFixtures.biomes(), Biomes.FOREST), soil, DIRT, trees, 0, 0, 0, 0, false);
        }
        /** The ground cannot be told from a lake for want of data. */
        boolean flooded;
        @Override protected void ground(int x, int z, int[] out) {
            out[0] = flooded ? 66 : 70;
            out[1] = flooded ? 80 : DRY;
            if (flooded) lacked++;
        }
        @Override protected Surface surface(int x, int z, int ground, int water, int slope) { return cover(100); }
        @Override protected Surface placementSurface(int x, int z, int ground, int water, int slope) {
            if (lacking) throw new IllegalStateException("no data");
            atOrigin.set(x >> 4 == 0 && z >> 4 == 0);
            if (treeless) {
                lacked++;
                return cover(0);
            }
            return super.placementSurface(x, z, ground, water, slope);
        }
        @Override protected Surface nearSurface(int x, int z, int ground, int water, int slope) {
            near++;
            if (without_data) lacked++;
            return super.nearSurface(x, z, ground, water, slope);
        }
        @Override protected long lackMark() { return lacked; }
        @Override protected java.util.function.BooleanSupplier lackedSince(long mark) {
            if (lacked != mark && atOrigin.get() && "late".equals(Thread.currentThread().getName())) {
                listed.countDown();
                try { go.await(); }
                catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
            }
            return lacked == mark ? null : () -> {
                reused++;
                return stillGood;
            };
        }
        @Override protected boolean farWithout(RuntimeException failure) { return without; }
        @Override protected Surface woodedSurface(int x, int z, int ground, int water, @Nullable Surface kept) {
            if (kept == null) woodedAsked++; else woodedKept++;
            return super.woodedSurface(x, z, ground, water, kept);
        }
        // Its own shapes: the fixtures' biomes carry no vanilla tree features to grow.
        @Override protected boolean customTrees() { return true; }
        @Override protected RegionalTrees.Species regionalTree(int x, int z, int y, Surface surface, Tree kind, long roll) {
            return RegionalTrees.Species.BOREAL_PINE;
        }
        @Override public String id() { return "test_forest"; }
        @Override public int seaLevel() { return 62; }
        @Override protected int shoreLevel() { return 62; }
        @Override protected boolean emeralds(int maxGround) { return false; }
    }

    @Test void onlyNearColumnsAskForNearCover() {
        Forest forest = new Forest();
        forest.farColumn(3, 0, 0, new FarColumn());
        assertEquals(0, forest.near);
        forest.highestSurface(0, 0);
        assertEquals(256, forest.near);
    }

    @Test void treesAreAnsweredFromTheKeptColumnWhereThereIsOne() {
        Forest forest = new Forest();
        assertTrue(forest.wooded(3, 3));
        assertEquals(1, forest.woodedAsked);
        forest.highestSurface(0, 0);
        assertTrue(forest.wooded(3, 3));
        assertEquals(1, forest.woodedKept);
    }

    @Test void aChunkWhoseTreesCannotBeListedIsLeftOutOfAFarColumnOnlyWhereTheGeneratorSaysSo() {
        Forest forest = new Forest();
        // Block tags are not bound in unit tests, so grass is no soil there; packed mud is named outright.
        forest.soil = Blocks.PACKED_MUD.defaultBlockState();
        forest.lacking = true;
        assertThrows(IllegalStateException.class, () -> forest.farColumn(1, 0, 0, new FarColumn()));
        forest.without = true;
        FarColumn bare = new FarColumn();
        bare.provisional = true;
        forest.farColumn(1, 0, 0, bare);
        assertFalse(bare.provisional, "each making starts afresh; the generator says so again itself");
        // The failed lists were not kept: with the data there, the trees stand.
        forest.lacking = false;
        FarColumn grown = new FarColumn();
        forest.farColumn(1, 0, 0, grown);
        assertTrue(solid(grown) > solid(bare), solid(grown) + " <= " + solid(bare));
    }

    @Test void aColumnMadeWithoutItsDataIsUsedOnlyWhileTheGeneratorSaysSo() {
        Forest forest = new Forest();
        forest.without_data = true;
        forest.highestSurface(0, 0);
        forest.highestSurface(0, 0);
        assertEquals(256, forest.near, "kept for now");
        assertTrue(forest.reused > 0);
        forest.without_data = false;
        forest.stillGood = false;
        forest.highestSurface(0, 0);
        assertEquals(512, forest.near, "made again");
        forest.highestSurface(0, 0);
        assertEquals(512, forest.near, "and then kept as usual");
    }

    @Test void heightsAndWaterReadWithoutTheirDataAreReadAnewOnceItIsThere() {
        // Asked about before the cube column is made, once it is made, and by its highest ground alone.
        for (int way = 0; way < 3; way++) {
            Forest forest = new Forest();
            forest.flooded = true;
            if (way == 1) forest.highestSurface(0, 0);
            if (way < 2) assertHeights(forest, 66, 80);
            assertEquals(66, forest.maxGround(0, 0));
            forest.flooded = false;
            forest.stillGood = false;
            assertHeights(forest, 70, SurfaceGenerator.DRY);
            assertEquals(70, forest.maxGround(0, 0), "way " + way);
        }
    }

    @Test void aKnownHeightIsNotToldOnceItsDataHasCome() {
        Forest forest = new Forest();
        forest.flooded = true;
        forest.highestSurface(0, 0);
        assertEquals(66, forest.surfaceYIfKnown(3, 3));
        forest.stillGood = false;
        assertEquals(CubeGenerator.UNKNOWN_Y, forest.surfaceYIfKnown(3, 3));
        forest.flooded = false;
        forest.highestSurface(0, 0);
        assertEquals(70, forest.surfaceYIfKnown(3, 3));
    }

    @Test void treesListedAgainStandOnTheGroundTheDataTells() {
        Forest forest = new Forest();
        forest.soil = Blocks.PACKED_MUD.defaultBlockState();
        Trees trees = new Trees(forest);
        forest.flooded = true;
        assertEquals(0, blocks(trees), "none grow in a lake");
        forest.flooded = false;
        forest.stillGood = false;
        assertTrue(blocks(trees) > 0);
    }

    private static void assertHeights(Forest forest, int ground, int water) {
        assertEquals(ground, forest.surfaceY(3, 3));
        assertEquals(water, forest.waterY(3, 3));
        assertEquals((long) ground << 32 | water & 0xFFFFFFFFL, forest.groundAndWater(3, 3));
    }

    @Test void aListThatLacksDataNeverReplacesOneThatLacksNothing() throws Exception {
        Forest forest = new Forest();
        forest.soil = Blocks.PACKED_MUD.defaultBlockState();
        Trees trees = new Trees(forest);
        forest.treeless = true;
        var late = new Thread(() -> blocks(trees), "late");
        late.start();
        assertTrue(forest.listed.await(30, java.util.concurrent.TimeUnit.SECONDS));
        forest.treeless = false;
        int grown = blocks(trees);
        forest.go.countDown();
        late.join();
        assertTrue(grown > 0);
        assertEquals(grown, blocks(trees), "the list made with the data is the one kept");
    }

    /** How many tree blocks stand in the chunk at the origin. */
    private static int blocks(Trees trees) {
        int[] placed = new int[1];
        trees.place(0, 60, 0, 15, 120, 15, false, (x, y, z, state, kind) -> placed[0]++);
        return placed[0];
    }

    @Test void aStructuresBaseCubeMadeWithoutItsDataIsNotKept() {
        Forest forest = new Forest();
        forest.without_data = true;
        var lacking = forest.structureCube(0, 4, 0);
        assertNotNull(lacking);
        forest.without_data = false;
        forest.stillGood = false;
        var whole = forest.structureCube(0, 4, 0);
        assertNotSame(lacking, whole, "made again once the data is there");
        assertSame(whole, forest.structureCube(0, 4, 0), "and then kept");
    }

    private static int solid(FarColumn column) {
        int solid = 0;
        for (var section : column.sections) if (section != null)
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                if (!section.getBlockState(x, y, z).isAir()) solid++;
        return solid;
    }
}
