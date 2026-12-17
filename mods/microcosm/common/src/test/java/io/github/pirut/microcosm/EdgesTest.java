package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.GardenFixtures;
import io.github.pirut.microcosm.gen.MicroTerrain;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The small world as it is made ({@link InPlace#made}, which is also what the real blocks of a small world are), walked
 * along and across the edges of blocks in a few small scenes of the normal world: the land has to run on over an edge
 * between two blocks at one height, end in a shoulder and not a wall of earth where it steps down, and have a whole
 * rock face down the side of every block that stands higher.
 */
class EdgesTest {
    /** The height of the scenes' flat land in the normal world, and the small row its top is. */
    private static final int LAND = 10, S = MicroSpace.SCALE;
    private static final long[] SEEDS = {0x5EEDL, 77L, -912_345_678_901L};

    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** What stands on the flat land at a normal column: how many blocks higher its top is, of sand or of grass, or water in place of its top block. */
    private interface Scene {
        int raised(int x, int z);
        default boolean sand(int x, int z) { return false; }
        default boolean water(int x, int z) { return false; }
    }

    private static MicroTerrain terrain(Scene scene, long seed) {
        BlockState air = Blocks.AIR.defaultBlockState(), grass = Blocks.GRASS_BLOCK.defaultBlockState(), dirt = Blocks.DIRT.defaultBlockState(),
                sand = Blocks.SAND.defaultBlockState(), water = Blocks.WATER.defaultBlockState();
        return GardenFixtures.planted(new Cells((x, y, z) -> {
            int top = LAND + scene.raised(x, z);
            if (y > top) return air;
            if (scene.water(x, z) && y == top) return water;
            if (scene.sand(x, z) || scene.water(x, z)) return sand;
            return y == top ? grass : dirt;
        }), seed);
    }

    /** Whether a small block is ground: solid and outside the vegetation standing on it. */
    private static boolean ground(MicroTerrain terrain, int ix, int iy, int iz) {
        if (!InPlace.open(terrain, ix, iy, iz)) return terrain.cells().at(ix >> 7, iy >> 7, iz >> 7).kind() == Cells.Kind.SOLID;
        BlockState state = InPlace.made(terrain, ix, iy, iz);
        BlockState part = terrain.garden(terrain.spaceX(ix), iy >> 7, terrain.spaceZ(iz)).at(Builds.local(ix & 127, iy & 127, iz & 127));
        if (part != null) {
            assertSame(part, state);
            assertTrue(InPlace.made(terrain, ix, iy, iz, false).isAir(), "garden displaced terrain");
            return false;
        }
        return state.blocksMotion() && !(state.getBlock() instanceof RotatedPillarBlock) && !(state.getBlock() instanceof LeavesBlock)
                && !(state.getBlock() instanceof CactusBlock);
    }

    /** The small row of the top of the ground in a column, looking from 40 rows over the top of a block at height {@code y} down to its top row. */
    private static int top(MicroTerrain terrain, int ix, int iz, int y) {
        int floor = (y + 1) * S - 1;
        for (int iy = floor + 40; iy > floor; iy--) if (ground(terrain, ix, iy, iz)) return iy;
        return floor;
    }

    /** The ground from one column to the next along a line never steps more than three small blocks, and has no hole under its top. */
    private static void runsOn(MicroTerrain terrain, String what, int fromX, int toX, int iz, int y) {
        int before = top(terrain, fromX, iz, y);
        for (int ix = fromX + 1; ix <= toX; ix++) {
            int here = top(terrain, ix, iz, y);
            assertTrue(Math.abs(here - before) <= 3, what + ": a step of " + (here - before) + " small blocks at " + ix + " " + iz);
            for (int iy = (y + 1) * S; iy < here; iy++) assertTrue(ground(terrain, ix, iy, iz), what + ": a hole under the ground at " + ix + " " + iy + " " + iz);
            before = here;
        }
    }

    /** The ground in a column stands no more than three small blocks over the top of its block: the land has come down to its edge. */
    private static void low(MicroTerrain terrain, String what, int ix, int iz, int y) {
        int over = top(terrain, ix, iz, y) - ((y + 1) * S - 1);
        assertTrue(over <= 3, what + ": earth " + over + " small blocks high on the edge at " + ix + " " + iz);
    }

    /** A column right against the side of a block is rock for the whole height of the block. */
    private static void faced(MicroTerrain terrain, String what, int ix, int iz, int y) {
        for (int iy = y * S; iy < (y + 1) * S; iy++) {
            assertTrue(InPlace.made(terrain, ix, iy, iz).blocksMotion(), what + ": no rock on the block's side at " + ix + " " + iy + " " + iz);
        }
    }

    /** A leaf or a bend over an air gap used to count as the terrain top. Check the original five reports. */
    private static void underOverhang(MicroTerrain terrain, int x, int y, int z, BlockState cover) {
        int land = (y >> 7) - 1;
        assertEquals(y - 1, top(terrain, x, z, land));
        assertSame(cover, InPlace.made(terrain, x, y, z, false));
        assertSame(Blocks.GRASS_BLOCK.defaultBlockState(), InPlace.made(terrain, x, y - 1, z, false));
        for (int at = (land + 1) * S; at < y; at++) {
            BlockState bare = InPlace.made(terrain, x, at, z, false);
            assertTrue(bare.blocksMotion());
            assertSame(bare, InPlace.made(terrain, x, at, z));
        }
    }

    @Test void twoBlocksAtOneHeightAreOneLand() {
        for (long seed : SEEDS) {
            MicroTerrain terrain = terrain(new Scene() {
                @Override public int raised(int x, int z) { return 0; }
                @Override public boolean sand(int x, int z) { return x >= 1 != z >= 1; }
            }, seed);
            if (seed == SEEDS[0]) underOverhang(terrain, -79, 1427, -100, Blocks.SHORT_GRASS.defaultBlockState());
            for (int iz = -100; iz < 228; iz += 7) runsOn(terrain, "grass to sand", -100, 228, iz, LAND);
        }
    }

    @Test void aStepDownEndsInAShoulderOverAWholeRockFace() {
        for (long seed : SEEDS) {
            // Higher by a block where x is 0 or less; sand to one side of z, grass to the other.
            MicroTerrain terrain = terrain(new Scene() {
                @Override public int raised(int x, int z) { return x <= 0 ? 1 : 0; }
                @Override public boolean sand(int x, int z) { return z >= 1; }
            }, seed);
            if (seed == SEEDS[0]) underOverhang(terrain, 100, 1544, -60, Blocks.AIR.defaultBlockState());
            for (int iz = -60; iz < 188; iz += 5) {
                runsOn(terrain, "up on the step", 0, 127, iz, LAND + 1);
                for (int ix = 124; ix < 128; ix++) low(terrain, "the step's edge", ix, iz, LAND + 1);
                // Out past the edge nothing of the upper ground hangs higher than its lip.
                for (int ix = 128; ix < 128 + InPlace.CLIFF; ix++) low(terrain, "past the step's edge", ix, iz, LAND + 1);
                faced(terrain, "the step", 128, iz, LAND + 1);
                runsOn(terrain, "at the step's foot", 128 + InPlace.CLIFF + 1, 255, iz, LAND);
            }
        }
    }

    @Test void aWallTwoBlocksHighIsOneFaceFromFootToTop() {
        for (long seed : SEEDS) {
            MicroTerrain terrain = terrain((x, z) -> x >= 1 ? 2 : 0, seed);
            if (seed == SEEDS[0]) underOverhang(terrain, 75, 1423, 28, Blocks.AIR.defaultBlockState());
            for (int iz = 3; iz < 128; iz += 5) {
                runsOn(terrain, "at the wall's foot", 0, 127 - InPlace.CLIFF - 1, iz, LAND);
                faced(terrain, "the wall low", 127, iz, LAND + 1);
                faced(terrain, "the wall high", 127, iz, LAND + 2);
                for (int ix = 128; ix < 132; ix++) low(terrain, "the wall's top edge", ix, iz, LAND + 2);
            }
        }
    }

    @Test void aCornerHasFacesOnBothSidesAndAShoulderRound() {
        for (long seed : SEEDS) {
            // A block standing out cornerwise, and a block-sized bay cut into higher land.
            MicroTerrain out = terrain((x, z) -> x >= 1 && z >= 1 ? 1 : 0, seed), bay = terrain((x, z) -> x >= 1 || z >= 1 ? 1 : 0, seed);
            if (seed == SEEDS[0]) underOverhang(bay, 75, 1423, 28, Blocks.AIR.defaultBlockState());
            for (int i = 128; i < 256; i += 5) {
                faced(out, "the corner's side across x", 127, i, LAND + 1);
                faced(out, "the corner's side across z", i, 127, LAND + 1);
                for (int edge = 128; edge < 132; edge++) {
                    low(out, "the corner's edge across x", edge, i, LAND + 1);
                    low(out, "the corner's edge across z", i, edge, LAND + 1);
                }
            }
            for (int i = 2; i < 128; i += 5) {
                faced(bay, "the bay's side across x", 127, i, LAND + 1);
                faced(bay, "the bay's side across z", i, 127, LAND + 1);
            }
            for (int i = 0; i < 128 - InPlace.CLIFF - 1; i += 7) runsOn(bay, "in the bay", 0, 127 - InPlace.CLIFF - 1, i, LAND);
        }
    }

    @Test void landComesDownToTheSeaAndTheSeaBedTakesOver() {
        for (long seed : SEEDS) {
            MicroTerrain terrain = terrain(new Scene() {
                @Override public int raised(int x, int z) { return 0; }
                @Override public boolean water(int x, int z) { return x >= 1; }
            }, seed);
            if (seed == SEEDS[0]) underOverhang(terrain, 75, 1423, 28, Blocks.AIR.defaultBlockState());
            for (int iz = 3; iz < 128; iz += 5) {
                runsOn(terrain, "down to the beach", 0, 127, iz, LAND);
                for (int ix = 124; ix < 128; ix++) low(terrain, "the water's edge", ix, iz, LAND);
                // The bed of the sea starts within a few small blocks of the land's own top.
                int bed = (LAND + 1) * S - 1;
                while (bed > LAND * S && !InPlace.made(terrain, 128, bed, iz).blocksMotion()) bed--;
                assertTrue((LAND + 1) * S - 1 - bed <= 10, "the sea bed lies " + ((LAND + 1) * S - 1 - bed) + " small blocks under the land at its edge, at " + iz);
            }
        }
    }
}
