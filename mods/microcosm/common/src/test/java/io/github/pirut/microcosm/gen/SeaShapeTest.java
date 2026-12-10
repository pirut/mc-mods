package io.github.pirut.microcosm.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * The water of the small seas is real water: made beside open air it would run out over the small world at the first
 * block update, and made over a drop it would fall. However the blocks of the normal world lie, it has to be made so
 * that it stays put.
 */
class SeaShapeTest {
    private static final int N = SeaShape.SCALE;

    /** A few blocks of the normal world each way; open air all round. */
    private static final class Patch implements SeaShape.World {
        final int w, h, d;
        final int[] what;

        Patch(int w, int h, int d) {
            this.w = w;
            this.h = h;
            this.d = d;
            what = new int[w * h * d];
        }

        Patch set(int x, int y, int z, int to) {
            what[(y * d + z) * w + x] = to;
            return this;
        }

        @Override public int what(int x, int y, int z) { return x < 0 || y < 0 || z < 0 || x >= w || y >= h || z >= d ? SeaShape.OPEN : what[(y * d + z) * w + x]; }

        /** Every small block of the patch: rock is bed through and through, open blocks are air. */
        byte[][] made(long seed) {
            byte[][] cells = new byte[what.length][];
            SeaShape.Shape shape = new SeaShape.Shape();
            for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) for (int x = 0; x < w; x++) {
                byte[] cell = cells[(y * d + z) * w + x] = new byte[N * N * N];
                if (what(x, y, z) == SeaShape.ROCK) {
                    java.util.Arrays.fill(cell, (byte) SeaShape.BED);
                    continue;
                }
                shape.of(this, seed, x, y, z);
                for (int lz = 0; lz < N; lz++) for (int lx = 0; lx < N; lx++) for (int ly = 0; ly < N; ly++) cell[(ly * N + lz) * N + lx] = (byte) shape.at(lx, ly, lz);
            }
            return cells;
        }

        int at(byte[][] cells, int gx, int gy, int gz) {
            int x = Math.floorDiv(gx, N), y = Math.floorDiv(gy, N), z = Math.floorDiv(gz, N);
            if (x < 0 || y < 0 || z < 0 || x >= w || y >= h || z >= d) return SeaShape.AIR;
            return cells[(y * d + z) * w + x][((gy & N - 1) * N + (gz & N - 1)) * N + (gx & N - 1)];
        }

        /**
         * What the game would move at the first block update, as the first few places found: a source with air beside
         * or under it; falling water over air, or standing on something with air beside it; falling water with none
         * over it; a bed of sand with nothing under it.
         */
        String spills(long seed) {
            byte[][] cells = made(seed);
            SeaShape.Shape shape = new SeaShape.Shape();
            StringBuilder found = new StringBuilder();
            int count = 0;
            for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) for (int x = 0; x < w; x++) {
                if (what(x, y, z) < SeaShape.FALL) continue;
                boolean firm = shape.of(this, seed, x, y, z).firm(0);
                for (int ly = 0; ly < N; ly++) for (int lz = 0; lz < N; lz++) for (int lx = 0; lx < N; lx++) {
                    int gx = x * N + lx, gy = y * N + ly, gz = z * N + lz, here = at(cells, gx, gy, gz);
                    String why = null;
                    if (here == SeaShape.BED) {
                        if (ly == 0 && !firm && at(cells, gx, gy - 1, gz) != SeaShape.BED) why = "loose bed over nothing firm";
                    } else if (here != SeaShape.AIR) {
                        int below = at(cells, gx, gy - 1, gz), above = at(cells, gx, gy + 1, gz);
                        boolean open = at(cells, gx - 1, gy, gz) == SeaShape.AIR || at(cells, gx + 1, gy, gz) == SeaShape.AIR
                                || at(cells, gx, gy, gz - 1) == SeaShape.AIR || at(cells, gx, gy, gz + 1) == SeaShape.AIR;
                        if (below == SeaShape.AIR) why = "water over air";
                        else if (here == SeaShape.WATER && open) why = "a source beside air";
                        else if (here != SeaShape.WATER && below == SeaShape.BED && open) why = "the foot of falling water beside air";
                        else if (here == SeaShape.FALLING && above < SeaShape.WATER) why = "falling water with none over it";
                    }
                    if (why != null && count++ < 5) found.append(why).append(" in block ").append(x).append(' ').append(y).append(' ').append(z)
                            .append(" (").append(what(x, y, z)).append(") at ").append(lx).append(' ').append(ly).append(' ').append(lz).append("; ");
                }
            }
            return count == 0 ? "" : count + " places: " + found;
        }
    }

    private static Patch mixed(long seed, int style) {
        Random random = new Random(seed);
        Patch patch = new Patch(3, 3, 3);
        for (int i = 0; i < patch.what.length; i++) {
            int roll = random.nextInt(100);
            patch.what[i] = switch (style) {
                // Everything at once; mostly sea; waterfalls and streams; streams running over land.
                case 0 -> roll < 30 ? SeaShape.OPEN : roll < 50 ? SeaShape.ROCK : roll < 65 ? SeaShape.FALL : roll < 85 ? SeaShape.STILL : SeaShape.pool(1 + random.nextInt(7));
                case 1 -> roll < 10 ? SeaShape.OPEN : roll < 20 ? SeaShape.ROCK : roll < 30 ? SeaShape.FALL : SeaShape.STILL;
                case 2 -> roll < 40 ? SeaShape.FALL : roll < 60 ? SeaShape.OPEN : SeaShape.pool(1 + random.nextInt(8));
                default -> roll < 50 ? SeaShape.pool(1 + random.nextInt(8)) : roll < 75 ? SeaShape.OPEN : SeaShape.ROCK;
            };
        }
        return patch;
    }

    @Test void waterStaysPutHoweverTheNormalBlocksLie() {
        for (int run = 0; run < 12; run++) assertEquals("", mixed(run, run % 4).spills(40 + run), "run " + run);
    }

    @Test void aSeaBesideOpenAirHasABankToItsWaterLine() {
        // Two blocks of still water on rock, open air on every side.
        Patch patch = new Patch(2, 2, 1).set(0, 0, 0, SeaShape.ROCK).set(1, 0, 0, SeaShape.ROCK).set(0, 1, 0, SeaShape.STILL).set(1, 1, 0, SeaShape.STILL);
        SeaShape.Shape shape = new SeaShape.Shape().of(patch, 5, 0, 1, 0);
        assertEquals(113, shape.line());
        for (int along = 0; along < N; along++) {
            assertTrue(shape.bed(0, along) >= 113, "the open west side is banked");
            assertTrue(shape.bed(along, 0) >= 113 && shape.bed(along, N - 1) >= 113, "the open north and south sides are banked");
        }
        // The side it shares with the other block of water is open water, well out from the banks.
        assertEquals(SeaShape.WATER, shape.at(N - 1, 100, 64));
        assertEquals(SeaShape.WATER, shape.at(64, 100, 64));
        assertEquals(SeaShape.AIR, shape.at(64, 114, 64));
        assertEquals("", patch.spills(5));
    }

    @Test void flowingWaterIsAFlightOfPools() {
        int last = 128;
        for (int amount = 8; amount >= 1; amount--) {
            Patch patch = new Patch(1, 2, 1).set(0, 0, 0, SeaShape.ROCK).set(0, 1, 0, SeaShape.pool(amount));
            int line = SeaShape.line(patch, 0, 1, 0);
            assertTrue(line < last && line >= 13, "each step from the spring lies lower: " + amount + " at " + line);
            // The game's own height for that water, in small blocks: the top small block of water is 8/9 full.
            assertEquals(128 * amount / 9.0, line + 8 / 9.0, 0.8);
            last = line;
        }
        // A stream down a slope: each pool is banked against the next one down, and none runs out.
        Patch stream = new Patch(4, 2, 1);
        for (int x = 0; x < 4; x++) stream.set(x, 0, 0, SeaShape.ROCK).set(x, 1, 0, SeaShape.pool(8 - 2 * x));
        assertEquals("", stream.spills(11));
        SeaShape.Shape upper = new SeaShape.Shape().of(stream, 11, 1, 1, 0);
        assertTrue(upper.bed(N - 1, 64) >= upper.line(), "banked against the lower pool");
        assertTrue(upper.bed(0, 64) < upper.line(), "open to the higher pool");
    }

    @Test void aWaterfallIsAColumnOfFallingWaterWithNoWalls() {
        // A spring on a pillar... of water: still water over three blocks of falling water, into a pool, in open air.
        Patch patch = new Patch(3, 6, 3);
        for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) patch.set(x, 0, z, SeaShape.ROCK).set(x, 1, z, SeaShape.STILL);
        for (int y = 2; y <= 4; y++) patch.set(1, y, 1, SeaShape.FALL);
        patch.set(1, 5, 1, SeaShape.STILL);
        SeaShape.Shape shape = new SeaShape.Shape().of(patch, 3, 1, 3, 1);
        assertTrue(shape.wet() && shape.falls());
        for (int ly = 0; ly < N; ly += 9) {
            assertEquals(SeaShape.FALLING, shape.at(0, ly, 0), "falling water right to the open side");
            assertEquals(SeaShape.FALLING, shape.at(64, ly, 64));
        }
        assertEquals("", patch.spills(3));
    }

    @Test void aWaterfallWithNoSpringIsLeftDry() {
        Patch patch = new Patch(1, 4, 1).set(0, 0, 0, SeaShape.ROCK).set(0, 1, 0, SeaShape.FALL).set(0, 2, 0, SeaShape.FALL);
        assertFalse(SeaShape.watery(patch, 0, 1, 0));
        assertFalse(new SeaShape.Shape().of(patch, 1, 0, 2, 0).wet());
        assertEquals("", patch.spills(1));
        patch.set(0, 3, 0, SeaShape.STILL);
        assertTrue(SeaShape.watery(patch, 0, 1, 0));
        assertEquals("", patch.spills(1));
    }

    @Test void aSeaOverNothingFirmBringsAFloorThatDoesNotFall() {
        // Water held up by a fence, or by nothing at all.
        Patch patch = new Patch(1, 2, 1).set(0, 1, 0, SeaShape.STILL);
        SeaShape.Shape shape = new SeaShape.Shape().of(patch, 9, 0, 1, 0);
        assertTrue(shape.firm(0));
        for (int at = 0; at < N; at += 7) assertTrue(shape.bed(at, N - 1 - at) >= 0);
        assertEquals("", patch.spills(9));
    }
}
