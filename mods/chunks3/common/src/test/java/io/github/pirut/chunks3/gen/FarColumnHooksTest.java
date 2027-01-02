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

    @Test void farTreesShowWhatTheGeneratorAsksFor() {
        BlockState shown = Blocks.GOLD_BLOCK.defaultBlockState();
        Forest plain = new Forest();
        Forest painted = new Forest() {
            @Override protected BlockState farTreeBlock(BlockState tree, int x, int z, int v) { return shown; }
        };
        Forest none = new Forest() {
            @Override protected int farTreeFill(BlockState leaves, int v, int quarter) { return v * v * v + 1; }
        };
        // Level 4 covers cells by the odds, on the grass it takes for crown ground.
        assertEquals(0, count(plain, 4, shown));
        assertTrue(count(painted, 4, shown) > 0);
        // Level 1 rasterizes the trees themselves; packed mud is a soil they grow on without bound block tags.
        for (Forest forest : new Forest[] {plain, painted, none}) forest.soil = Blocks.PACKED_MUD.defaultBlockState();
        assertEquals(0, count(plain, 1, shown));
        assertTrue(count(painted, 1, shown) > 0);
        FarColumn bare = new FarColumn(), grown = new FarColumn();
        none.farColumn(1, 0, 0, bare);
        plain.farColumn(1, 0, 0, grown);
        assertTrue(solid(bare) < solid(grown), solid(bare) + " >= " + solid(grown));
    }

    private static int count(Forest forest, int level, BlockState wanted) {
        FarColumn column = new FarColumn();
        forest.farColumn(level, 0, 0, column);
        int count = 0;
        for (var section : column.sections) {
            if (section == null) continue;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                if (section.getBlockState(x, y, z) == wanted) count++;
        }
        return count;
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
        trees.place(0, 60, 0, 15, 200, 15, false, (x, y, z, state, kind) -> placed[0]++);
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

    /**
     * Ground whose western and eastern half wait for data of their own. Without it the ground is told otherwise. The
     * tests keep to the hook's word: once one says no it goes on saying so, and one that says yes notes the lack again.
     */
    private static final class Halves extends Forest {
        final java.util.concurrent.atomic.AtomicInteger read = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicIntegerArray come = new java.util.concurrent.atomic.AtomicIntegerArray(2);
        final ThreadLocal<java.util.List<Integer>> noted = ThreadLocal.withInitial(java.util.ArrayList::new);
        /** What is told as {ground, water} without the data and with it. */
        int[] without = {66, 80}, with = {70, DRY};
        /** After so many tests all the data comes; none by itself where negative. */
        final java.util.concurrent.atomic.AtomicInteger testsLeft = new java.util.concurrent.atomic.AtomicInteger(-1);
        volatile boolean failing;
        RegionalTrees.Species species = RegionalTrees.Species.BOREAL_PINE;
        /** The thread named "late" waits here, having found the data missing. */
        final java.util.concurrent.CountDownLatch missed = new java.util.concurrent.CountDownLatch(1),
                resume = new java.util.concurrent.CountDownLatch(1);

        @Override protected void ground(int x, int z, int[] out) {
            if (failing) throw new IllegalStateException("no data");
            read.incrementAndGet();
            int half = (x & 15) >> 3;
            boolean there = come.get(half) != 0;
            if (!there) noted.get().add(half);
            if (!there && "late".equals(Thread.currentThread().getName())) {
                missed.countDown();
                try { resume.await(); }
                catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
            }
            int[] told = there ? with : without;
            out[0] = told[0];
            out[1] = told[1];
        }
        @Override protected RegionalTrees.Species regionalTree(int x, int z, int y, Surface surface, Tree kind, long roll) { return species; }
        @Override protected long lackMark() { return noted.get().size(); }
        @Override protected java.util.function.BooleanSupplier lackedSince(long mark) {
            var all = noted.get();
            if (all.size() == mark) return null;
            var halves = new java.util.TreeSet<>(all.subList((int) mark, all.size()));
            return () -> {
                if (testsLeft.get() >= 0 && testsLeft.getAndDecrement() == 0) arrive();
                for (int half : halves) if (come.get(half) != 0) return false;
                noted.get().addAll(halves);
                return true;
            };
        }
        void arrive() { come.set(0, 1); come.set(1, 1); }
        long told(boolean there) {
            int[] told = there ? with : without;
            return (long) told[0] << 32 | told[1] & 0xFFFFFFFFL;
        }
        /** Every height of the chunk at the origin, asked in each way. */
        void askAll(long expected) {
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                assertEquals(expected, groundAndWater(x, z));
                assertEquals((int) (expected >> 32), surfaceY(x, z));
                assertEquals((int) (expected >> 32), surfaceYIfKnown(x, z));
                assertEquals((int) expected, waterY(x, z));
            }
        }
    }

    @Test void aChunkThatLacksDataIsWorkedOutOnceAndAnewOnceWhenItComes() {
        Halves heights = new Halves(), highest = new Halves();
        for (int i = 0; i < 1000; i++) {
            long mark = heights.lackMark();
            assertEquals(66, heights.surfaceY(3, 3));
            assertNotNull(heights.lackedSince(mark), "whoever uses it is told that it lacks data");
            mark = highest.lackMark();
            assertEquals(66, highest.maxGround(0, 0));
            assertNotNull(highest.lackedSince(mark));
        }
        assertEquals(1, heights.read.get());
        assertEquals(256, highest.read.get());
        for (int i = 0; i < 4; i++) heights.askAll(heights.told(false));
        assertEquals(256, heights.read.get());
        heights.arrive();
        highest.arrive();
        for (int i = 0; i < 1000; i++) assertEquals(70, highest.maxGround(0, 0));
        for (int i = 0; i < 4; i++) heights.askAll(heights.told(true));
        assertEquals(512, heights.read.get());
        assertEquals(512, highest.read.get());
        long mark = heights.lackMark();
        heights.askAll(heights.told(true));
        assertNull(heights.lackedSince(mark), "complete now");
    }

    @Test void cachedFloorsAndCaveFieldsRememberTheirMissingGround() {
        Halves maps = new Halves();
        Underground under = maps.underground();
        under.vanillaCaves(true);
        assertEquals(66, under.floor(0, 0, 90));
        double[] field = under.caveField(0, 64, 0);
        long mark = maps.generationMark();
        assertEquals(66, under.floor(0, 0, 90));
        assertNotEquals(mark, maps.generationMark());
        mark = maps.generationMark();
        assertSame(field, under.caveField(0, 64, 0));
        assertNotEquals(mark, maps.generationMark());
        maps.arrive();
        mark = maps.generationMark();
        assertEquals(70, under.floor(0, 0, 90));
        assertNotSame(field, under.caveField(0, 64, 0));
        assertEquals(mark, maps.generationMark());
    }

    @Test void oneTestStandsForAllThatAChunkLacks() {
        for (int later = 0; later < 2; later++) {
            Halves halves = new Halves();
            assertEquals(66, halves.surfaceY(3, 3));
            assertEquals(66, halves.surfaceY(12, 3));
            // Only one half's data comes, that of the height asked first or last.
            halves.come.set(later, 1);
            assertEquals(later == 0 ? 70 : 66, halves.surfaceY(3, 3));
            assertEquals(later == 0 ? 66 : 70, halves.surfaceY(12, 3));
            halves.arrive();
            halves.askAll(halves.told(true));
        }
    }

    @Test void aKnownHeightAskedBeforeItsColumnIsNotToldOnceItsDataHasCome() {
        Halves halves = new Halves();
        halves.surfaceY(3, 3);
        assertEquals(66, halves.surfaceYIfKnown(3, 3));
        halves.arrive();
        assertEquals(CubeGenerator.UNKNOWN_Y, halves.surfaceYIfKnown(3, 3));
        assertEquals(1, halves.read.get(), "asking what is known reads nothing");
    }

    @Test void threadsThatLackDifferentDataDoNotHideEachOthersLack() throws Exception {
        for (int before = 0; before < 2; before++) {
            Halves halves = new Halves();
            // An array that lacks the western data is there already, or both threads make one.
            if (before == 1) halves.surfaceY(5, 9);
            var late = new Thread(() -> halves.surfaceY(3, 3), "late");
            late.start();
            assertTrue(halves.missed.await(30, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(66, halves.surfaceY(12, 3));
            halves.resume.countDown();
            late.join();
            halves.come.set(1, 1);
            assertEquals(70, halves.surfaceY(12, 3));
            assertEquals(66, halves.surfaceY(3, 3));
        }
    }

    @Test void twoThreadsKeepWhatTheyWorkOutAnew() throws Exception {
        for (int round = 0; round < 200; round++) {
            Halves halves = new Halves();
            halves.askAll(halves.told(false));
            halves.maxGround(0, 0);
            halves.read.set(0);
            var start = new java.util.concurrent.CyclicBarrier(2);
            Runnable asks = () -> {
                try { start.await(); }
                catch (Exception e) { throw new AssertionError(e); }
                for (int i = 0; i < 3; i++) {
                    halves.askAll(halves.told(true));
                    assertEquals(70, halves.maxGround(0, 0));
                }
            };
            halves.arrive();
            both(asks, asks);
            int read = halves.read.get();
            // Neither waits for the other, so at worst each works it out itself, as where nothing is lacking.
            assertTrue(read >= 512 && read <= 1024, read + " reads");
            halves.askAll(halves.told(true));
            assertEquals(70, halves.maxGround(0, 0));
            assertEquals(read, halves.read.get(), "kept, whichever came first");
        }
    }

    @Test void groundAndWaterBelongTogetherWhileTheDataComes() throws Exception {
        for (int round = 0; round < 200; round++) {
            Halves halves = new Halves();
            var come = new java.util.concurrent.atomic.AtomicBoolean();
            Runnable asks = () -> {
                for (int i = 0; i < 6; i++) for (int at = 0; at < 256; at++) {
                    boolean there = come.get();
                    long told = halves.groundAndWater(at & 15, at >> 4);
                    if (there) assertEquals(halves.told(true), told);
                    else assertTrue(told == halves.told(true) || told == halves.told(false), Long.toHexString(told));
                }
            };
            both(asks, () -> {
                asks.run();
                halves.arrive();
                come.set(true);
                asks.run();
            });
            halves.askAll(halves.told(true));
        }
    }

    @Test void whatWasReadBeforeTheDataCameIsNotKeptAsComplete() throws Exception {
        for (int way = 0; way < 4; way++) {
            Halves halves = new Halves();
            boolean highest = way == 0;
            if (way == 3) halves.surfaceY(12, 3);
            var late = new Thread(() -> { if (highest) halves.maxGround(0, 0); else halves.surfaceY(3, 3); }, "late");
            late.start();
            assertTrue(halves.missed.await(30, java.util.concurrent.TimeUnit.SECONDS));
            halves.arrive();
            // Another thread has read the whole chunk with its data, or nobody has.
            if (way == 1) halves.askAll(halves.told(true));
            halves.resume.countDown();
            late.join();
            assertEquals(70, halves.maxGround(0, 0));
            halves.askAll(halves.told(true));
        }
    }

    @Test void columnsMadeWithoutTheirDataKeepNoMoreHighestGroundsThanOthers() throws Exception {
        Forest forest = new Forest();
        forest.flooded = true;
        var field = SurfaceGenerator.class.getDeclaredField("lackingMaxGrounds");
        field.setAccessible(true);
        var kept = (java.util.Map<?, ?>) field.get(forest);
        int cap = io.github.pirut.chunks3.util.MemoryPressure.scaled(32768), most = 0;
        for (int made = 0; made < cap + 500; made++) {
            assertEquals(66, forest.lowestGround(made & 255, made >> 8));
            most = Math.max(most, kept.size());
        }
        assertTrue(most > 0 && most <= cap + 1, most + " kept");
    }

    @Test void aReadThatFailsLeavesNoArrayBehind() throws Exception {
        Halves halves = new Halves();
        var kept = new java.util.ArrayList<java.util.Map<?, ?>>();
        for (String name : new String[]{"grounds", "lackingGrounds"}) {
            var field = SurfaceGenerator.class.getDeclaredField(name);
            field.setAccessible(true);
            kept.add((java.util.Map<?, ?>) field.get(halves));
        }
        halves.failing = true;
        assertThrows(IllegalStateException.class, () -> halves.surfaceY(3, 3));
        assertTrue(kept.stream().allMatch(java.util.Map::isEmpty));
        halves.failing = false;
        halves.surfaceY(3, 3);
        assertEquals(1, kept.get(1).size());
        halves.arrive();
        halves.failing = true;
        assertThrows(IllegalStateException.class, () -> halves.surfaceY(3, 3));
        assertTrue(kept.stream().allMatch(java.util.Map::isEmpty), "one whose data has come is dropped, not left behind");
    }

    @Test void treesAreJudgedByGroundAndWaterOfOneReading() {
        // Dry with the data and without it, but the ground of one reading lies under the water of the other.
        for (int turn = 0; turn < 2; turn++) for (int tests = 0; tests < 8; tests++) {
            Halves halves = halves(turn);
            halves.soil = SurfaceGenerator.GRASS;
            halves.wooded(3, 3);
            halves.testsLeft.set(tests);
            for (int i = 0; i < 8; i++) assertTrue(halves.wooded(3, 3), "turn " + turn + ", data after " + tests);
        }
        // A tree that wants dry ground on all sides, for each moment the data may come at.
        for (int turn = 0; turn < 2; turn++) {
            Halves never = halves(turn);
            int trees = blocks(new Trees(never));
            assertTrue(trees > 0);
            for (int tests = 0; tests < 400; tests++) {
                Halves halves = halves(turn);
                halves.askAll(halves.told(false));
                halves.testsLeft.set(tests);
                assertEquals(trees, blocks(new Trees(halves)), "turn " + turn + ", data after " + tests);
            }
        }
    }

    private static Halves halves(int turn) {
        Halves halves = new Halves();
        halves.soil = Blocks.PACKED_MUD.defaultBlockState();
        halves.species = RegionalTrees.Species.RAINFOREST_CANOPY;
        int[] low = {70, SurfaceGenerator.DRY}, high = {90, 80};
        halves.without = turn == 0 ? low : high;
        halves.with = turn == 0 ? high : low;
        return halves;
    }

    private static void both(Runnable one, Runnable other) throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(one);
            var second = pool.submit(other);
            first.get(60, java.util.concurrent.TimeUnit.SECONDS);
            second.get(60, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private static int solid(FarColumn column) {
        int solid = 0;
        for (var section : column.sections) if (section != null)
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++)
                if (!section.getBlockState(x, y, z).isAir()) solid++;
        return solid;
    }
}
