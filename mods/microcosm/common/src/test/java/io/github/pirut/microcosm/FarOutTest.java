package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroTerrain;
import io.github.pirut.microcosm.gen.Profile;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The small world far from the middle of the normal world, out to the edge of an Earth with its home on the equator
 * (20,037,508 blocks each way). Small blocks are numbered by ints, which start again every 2^25 normal blocks; the
 * terrain is asked through a view for the part of the world one is in ({@link MicroTerrain#near}), which says which of
 * the normal blocks with the same numbers is meant.
 */
class FarOutTest {
    private static final int LAND = 10, S = MicroSpace.SCALE;
    /** Where an Earth's zone starts when its home is on the equator: past its ground, on a slot's line. */
    private static final int EARTH_ZONE = 20_037_632;
    private static final long[] SEEDS = {0x5EEDL, 77L, -912_345_678_901L};

    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Slots.layout(EARTH_ZONE);
    }

    @AfterAll static void back() { Slots.layout(Slots.DEFAULT_ZONE_START); }

    /** What a column of the normal world is made of. */
    private interface Land {
        boolean sand(int x, int z);
    }

    /** Flat land at one height: grass over dirt, or sand where the scene says. */
    private static MicroTerrain terrain(Land land, long seed) {
        BlockState air = Blocks.AIR.defaultBlockState(), grass = Blocks.GRASS_BLOCK.defaultBlockState(), dirt = Blocks.DIRT.defaultBlockState(),
                sand = Blocks.SAND.defaultBlockState();
        return new MicroTerrain(new Cells((x, y, z) -> {
            if (y > LAND) return air;
            if (land.sand(x, z)) return sand;
            return y == LAND ? grass : dirt;
        }), seed);
    }

    /** The small-block int of a small block counted from the middle of the world: it wraps. */
    private static int wrapped(long small) { return (int) small; }

    /** The top block of the small ground in a column (grass or sand), looking down from well over the land; null where there is neither. */
    private static Block topBlock(MicroTerrain terrain, int ix, int iz) {
        int floor = (LAND + 1) * S - 1;
        for (int iy = floor + 40; iy > floor - 40; iy--) {
            if (!InPlace.open(terrain, ix, iy, iz)) continue;
            BlockState state = InPlace.made(terrain, ix, iy, iz);
            if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.SAND)) return state.getBlock();
        }
        return null;
    }

    /** The small row of the top of the ground in a column over the flat land: the highest grass, dirt or sand. */
    private static int top(MicroTerrain terrain, int ix, int iz) {
        int floor = (LAND + 1) * S - 1;
        for (int iy = floor + 40; iy > floor; iy--) {
            if (!InPlace.open(terrain, ix, iy, iz)) return iy;
            BlockState state = InPlace.made(terrain, ix, iy, iz);
            if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.SAND)) return iy;
        }
        return floor;
    }

    @Test void aPlaceFarOutAndThePlaceWithTheSameNumbersAreDifferentGround() {
        // Sand out east past 18 million blocks, and south past 18 million; grass everywhere else.
        int place = 19_000_000, alias = place - (1 << 25);
        for (long seed : SEEDS) {
            MicroTerrain all = terrain((x, z) -> x >= 18_000_000 || z >= 18_000_000, seed);
            // Along X: the same small-block ints, taken for the desert from near it and for the grass from near that.
            MicroTerrain east = all.near(place, 0), west = all.near(alias, 0);
            for (int at = 3; at < S; at += 17) {
                int ix = wrapped(((long) place << 7) + at), iz = at;
                assertEquals(ix, wrapped(((long) alias << 7) + at));
                assertEquals(place, east.spaceX(ix));
                assertEquals(alias, west.spaceX(ix));
                assertSame(Blocks.SAND, topBlock(east, ix, iz), "sand far out east, column " + at);
                assertSame(Blocks.GRASS_BLOCK, topBlock(west, ix, iz), "grass at the place with the same numbers, column " + at);
                assertEquals(place + at / (double) S, east.placeX(ix), 1e-9);
            }
            // Along Z the same.
            MicroTerrain south = all.near(0, place), north = all.near(0, alias);
            for (int at = 3; at < S; at += 17) {
                int ix = at, iz = wrapped(((long) place << 7) + at);
                assertEquals(place, south.spaceZ(iz));
                assertEquals(alias, north.spaceZ(iz));
                assertSame(Blocks.SAND, topBlock(south, ix, iz), "sand far out south, column " + at);
                assertSame(Blocks.GRASS_BLOCK, topBlock(north, ix, iz), "grass at the place with the same numbers, column " + at);
            }
            // The terrain's own numbering, which starts at ORIGIN_X, read through the views.
            int mx = MicroSpace.microX(place) + 5;
            assertEquals(place, east.normalX(mx));
            assertEquals(alias, west.normalX(mx));
        }
    }

    @Test void aViewIsTheSameTerrainAndIsKept() {
        MicroTerrain all = terrain((x, z) -> false, 1L);
        assertSame(all, all.near(0, 0));
        assertSame(all, all.near(2_000_000, -2_000_000));
        MicroTerrain far = all.near(19_000_000, -19_000_000);
        assertSame(far, all.near(19_000_100, -19_000_100));
        assertSame(far, far.near(19_000_100, -19_000_100));
        assertSame(all, far.near(5, 5));
        assertSame(all.cells(), far.cells());
        assertEquals(all.seed(), far.seed());
        assertTrue(far.sees(19_000_000, -19_000_000));
        assertTrue(far.sees(20_037_507, -20_037_508));
    }

    @Test void theLandRunsOnOverEveryLineWhereTheNumbersStartAgain() {
        // In-place numbers start again at 2^24 normal blocks each way; the terrain's own X numbers at ORIGIN_X less than
        // that to the east and more to the west. Flat grass everywhere: the small ground must not step at any of them.
        long[] linesX = {1L << 31, -(1L << 31), 16_646_144L << 7, -16_908_288L << 7};
        long[] linesZ = {1L << 31, -(1L << 31)};
        for (long seed : SEEDS) {
            MicroTerrain all = terrain((x, z) -> false, seed);
            for (long line : linesX) {
                MicroTerrain view = all.near((int) (line >> 7), 0);
                for (int iz = 5; iz < 2 * S; iz += 41) {
                    int before = top(view, wrapped(line - 200), iz);
                    for (long x = line - 199; x < line + 200; x++) {
                        int here = top(view, wrapped(x), iz);
                        assertTrue(Math.abs(here - before) <= 3, "a step of " + (here - before) + " small blocks at X " + x + " (line " + line + "), Z " + iz);
                        before = here;
                    }
                }
            }
            for (long line : linesZ) {
                MicroTerrain view = all.near(0, (int) (line >> 7));
                for (int ix = 5; ix < 2 * S; ix += 41) {
                    int before = top(view, ix, wrapped(line - 200));
                    for (long z = line - 199; z < line + 200; z++) {
                        int here = top(view, ix, wrapped(z));
                        assertTrue(Math.abs(here - before) <= 3, "a step of " + (here - before) + " small blocks at Z " + z + " (line " + line + "), X " + ix);
                        before = here;
                    }
                }
            }
        }
    }

    @Test void theGroundNearTheMiddleIsWhatItWas() {
        // A view only says which normal block a number stands for: where the numbers have not wrapped, every view within
        // reach gives the very same blocks.
        MicroTerrain all = terrain((x, z) -> x >= 3 != z >= 3, 0x5EEDL), other = all.near(6_000_000, -6_000_000);
        for (int ix = -300; ix < 700; ix += 13) for (int iz = -300; iz < 700; iz += 29) {
            for (int iy = (LAND + 1) * S - 6; iy < (LAND + 1) * S + 34; iy += 3) {
                assertEquals(InPlace.made(all, ix, iy, iz), InPlace.made(other, ix, iy, iz), ix + " " + iy + " " + iz);
            }
        }
    }

    @Test void everyColumnOfTheWorldHasItsOwnCell() {
        // Two columns whose cells were once filed under one key: one of sand, one of grass.
        Cells cells = terrain((x, z) -> x == 0 && z == 1 << 20, 1L).cells();
        Cells.Cell grass = cells.at(1, LAND, -(1 << 20)), sand = cells.at(0, LAND, 1 << 20);
        assertNotNull(grass.profile());
        assertNotNull(sand.profile());
        assertSame(Profile.MEADOW, grass.profile());
        assertSame(Profile.DESERT, sand.profile());
        // And far out, columns 2^25 apart.
        Cells far = terrain((x, z) -> x >= 18_000_000, 1L).cells();
        assertSame(Profile.DESERT, far.at(19_000_000, LAND, 7).profile());
        assertSame(Profile.MEADOW, far.at(19_000_000 - (1 << 25), LAND, 7).profile());
    }
}
