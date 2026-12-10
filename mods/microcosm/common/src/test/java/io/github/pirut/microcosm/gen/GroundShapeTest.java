package io.github.pirut.microcosm.gen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** The small ground over a patch of mixed blocks: it has to run on from block to block with no step at a block's edge. */
class GroundShapeTest {
    private static final int SCALE = 128, SIZE = 14, DEEPEST = 28;
    private static final long SEED = 0x5EEDL;

    /** A patch of the normal world: for each block what it is to the ground beside it, and how deep and hilly its own ground is. */
    private final int[][] kind = new int[SIZE][SIZE];
    private final double[][] depth = new double[SIZE][SIZE], relief = new double[SIZE][SIZE];

    GroundShapeTest() {
        Random random = new Random(7);
        double[][] profiles = {{5, 15}, {4, 19}, {3, 22}, {2, 6}, {2, 5}, {4, 20}};
        for (int x = 0; x < SIZE; x++) for (int z = 0; z < SIZE; z++) {
            int roll = random.nextInt(10);
            kind[x][z] = roll < 6 ? GroundShape.PEER : roll == 6 ? GroundShape.WATER : roll == 7 ? GroundShape.WALL : roll == 8 ? GroundShape.BRINK : GroundShape.NONE;
            double[] profile = profiles[random.nextInt(profiles.length)];
            depth[x][z] = profile[0];
            relief[x][z] = profile[1];
        }
    }

    private int kind(int nx, int nz) { return nx < 0 || nz < 0 || nx >= SIZE || nz >= SIZE ? GroundShape.BRINK : kind[nx][nz]; }

    private boolean ground(int x, int z) { return kind(x >> 7, z >> 7) == GroundShape.PEER; }

    /** As the terrain works a column out: from its own block and the three nearest it. */
    private double sunk(int x, int z) {
        int nx = x >> 7, nz = z >> 7;
        double fx = ((x & 127) + 0.5) / SCALE - 0.5, fz = ((z & 127) + 0.5) / SCALE - 0.5;
        int sx = fx < 0 ? -1 : 1, sz = fz < 0 ? -1 : 1;
        double wx = Math.abs(fx), wz = Math.abs(fz);
        int kx = kind(nx + sx, nz), kz = kind(nx, nz + sz), kc = kind(nx + sx, nz + sz);
        boolean px = kx == GroundShape.PEER, pz = kz == GroundShape.PEER, pc = kc == GroundShape.PEER;
        double d = GroundShape.blend(depth[nx][nz], px, px ? depth[nx + sx][nz] : 0, pz, pz ? depth[nx][nz + sz] : 0, pc, pc ? depth[nx + sx][nz + sz] : 0, wx, wz);
        double r = GroundShape.blend(relief[nx][nz], px, px ? relief[nx + sx][nz] : 0, pz, pz ? relief[nx][nz + sz] : 0, pc, pc ? relief[nx + sx][nz + sz] : 0, wx, wz);
        return GroundShape.sunk(SEED, x, z, wx, wz, d, r, kx, kz, kc, DEEPEST);
    }

    @Test void theGroundRunsOnAcrossEveryEdgeWithNoStep() {
        double worst = 0;
        for (int x = 0; x < SIZE * SCALE - 1; x++) for (int z = 0; z < SIZE * SCALE - 1; z++) {
            if (!ground(x, z)) continue;
            double here = sunk(x, z);
            assertTrue(here >= 0 && here <= DEEPEST, "ground out of range at " + x + " " + z + ": " + here);
            if (ground(x + 1, z)) worst = Math.max(worst, check(here, sunk(x + 1, z), x, z));
            if (ground(x, z + 1)) worst = Math.max(worst, check(here, sunk(x, z + 1), x, z));
        }
        assertTrue(worst > 0.2, "the ground is flat: nothing was tested");
    }

    private static double check(double here, double there, int x, int z) {
        double step = Math.abs(here - there);
        // A slope a small player walks up: never more than two blocks from one column to the next.
        assertTrue(step <= 2, "a step of " + step + " small blocks in the ground at " + x + " " + z);
        return step;
    }

    @Test void theGroundComesDownToItsBlocksTopWhereTheLandEndsAndAtWater() {
        int edges = 0;
        for (int x = 0; x < SIZE * SCALE; x++) for (int z = 0; z < SIZE * SCALE; z++) {
            if (!ground(x, z)) continue;
            for (int[] step : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int k = kind((x + step[0]) >> 7, (z + step[1]) >> 7);
                if ((x + step[0]) >> 7 == x >> 7 && (z + step[1]) >> 7 == z >> 7 || k != GroundShape.BRINK && k != GroundShape.WATER) continue;
                edges++;
                double sunk = sunk(x, z);
                assertTrue(Math.round(sunk) == DEEPEST - 1, "a wall of earth " + (DEEPEST - sunk) + " small blocks high on the edge at " + x + " " + z);
            }
        }
        assertTrue(edges > 1000, "no edges were tested");
    }
}
