package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.util.Java17;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.far.Far;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A zoom patch's ring in the far plan (see {@link FarZoom.Ring}): flat ground at Y 64, the camera 36 blocks over it. */
class FarZoomRingTest {
    private static final double SPREAD = Math.tan(Math.toRadians(35)) * Math.hypot(16 / 9.0, 1), WIDE = 16 / 9.0, EYE = 36;

    private record Flat(double voxel) implements FarZoom.Box {
        @Override public double lowY() { return 64; }
        @Override public double highY() { return 65; }
    }

    @BeforeEach void blocks() {
        FarZoom.finest = Far.FINEST_LEVEL;
        FarZoom.nearBlocks = 12 * 16;
    }

    @AfterEach void reset() { FarZoom.finest = Far.MIN_LEVEL; }

    /** A patch round block (0, 3000), its ring 96 blocks; {@code drawn} the level-1 column whose cube columns it draws. */
    private static FarZoom.Ring ring(int drawnX, int drawnZ) {
        return new FarZoom.Ring() {
            @Override public boolean near(int level, int x, int z) {
                int width = Far.width(level);
                double nx = Java17.clamp(0, (double) x * width, (double) (x + 1) * width), nz = Java17.clamp(3000, (double) z * width, (double) (z + 1) * width);
                return nx * nx + (nz - 3000) * (nz - 3000) <= 96 * 96;
            }
            @Override public boolean covered(int level, int x, int z) { return level == 1 && x == drawnX && z == drawnZ; }
        };
    }

    private static LongOpenHashSet plan(double zoom, FarZoom.Ring ring) {
        float pitch = (float) Math.toDegrees(Math.atan(EYE / 3000));
        FarZoom view = FarZoom.at(zoom, SPREAD, WIDE, false, 0, 0, 64 + EYE, 0, EYE, 0, pitch, null);
        LongOpenHashSet split = new LongOpenHashSet();
        int outer = Far.outer(), hole = Far.hole();
        LongArrayList asked = view.plan(null, 0, 64 + EYE, 0, 0, pitch, 0, 0, outer, (level, x, z) -> new Flat(Far.voxel(level)),
                key -> Far.kept(key, 0, 0, Far.MIN_LEVEL, hole, outer), FarZoom.MAX_COLUMNS, split, ring);
        return split;
    }

    @Test void theRingComesDownToSingleBlocksRoundThePatch() {
        // At a low zoom the spot 3 km off stays coarse on its own; the ring brings the ground round the patch to level 0.
        int x = Far.column(40, 1), z = Far.column(3040, 1);
        assertFalse(plan(2, null).contains(Far.key(1, x, z)), "without a patch");
        assertTrue(plan(2, ring(Integer.MIN_VALUE, 0)).contains(Far.key(1, x, z)), "split into its single-block columns");
    }

    @Test void noSingleBlockColumnsWhereThePatchDrawsThemAll() {
        int x = Far.column(0, 1), z = Far.column(3000, 1);
        assertTrue(plan(2, ring(Integer.MIN_VALUE, 0)).contains(Far.key(1, x, z)));
        assertFalse(plan(2, ring(x, z)).contains(Far.key(1, x, z)), "the patch draws its four cube columns");
    }
}
