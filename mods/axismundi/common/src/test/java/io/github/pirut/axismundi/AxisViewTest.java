package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.VerticalView;
import org.junit.jupiter.api.Test;

class AxisViewTest {
    private static final AxisView VIEW = AxisView.INSTANCE;

    @Test
    void theOverworldSeesOnlyItsOwnHeights() {
        for (double camera : new double[]{-64, 0, 65.62, 101.62, 201.62, 319}) {
            VerticalView v = VIEW.near(camera);
            assertEquals(1.0, v.seen(-64), "floor from " + camera);
            assertEquals(1.0, v.seen(320), "build limit from " + camera);
            assertEquals(0.0, v.seen(328), "islets above 328 from " + camera);
            assertEquals(0.0, v.seen(500), "islets from " + camera);
            assertEquals(0.0, v.seen(700), "the End from " + camera);
            assertEquals(0.0, v.seen(-72), "the lower transition from " + camera);
            assertEquals(0.0, v.seen(-300), "the Nether from " + camera);
        }
    }

    @Test
    void theEndSeesTheVoidBelowItsFloor() {
        for (double camera : new double[]{640, 641.62, 701.62, 760}) {
            VerticalView near = VIEW.near(camera), far = VIEW.far(camera);
            assertEquals(1.0, near.seen(640), "End floor from " + camera);
            assertEquals(1.0, near.seen(895), "End top from " + camera);
            assertEquals(0.0, near.seen(632), "islets under the End from " + camera);
            assertEquals(0.0, near.seen(63), "the Overworld from " + camera);
            assertEquals(0.0, far.seen(63), "far Overworld from " + camera);
            assertEquals(0.0, far.seen(700), "far End silhouettes from " + camera);
        }
    }

    @Test
    void theNetherSeesUpToItsRoofOnly() {
        for (double camera : new double[]{-272, -298.38, -348.38, -399}) {
            VerticalView v = VIEW.near(camera);
            assertEquals(1.0, v.seen(-400), "Nether floor from " + camera);
            assertEquals(1.0, v.seen(-272), "Nether roof from " + camera);
            assertEquals(0.0, v.seen(-264), "the lower transition from " + camera);
            assertEquals(0.0, v.seen(63), "the Overworld from " + camera);
        }
    }

    @Test
    void farTerrainNeverShowsTheEnd() {
        for (double camera = -420; camera <= 920; camera += 0.5) {
            assertEquals(0.0, VIEW.far(camera).seen(640), "camera " + camera);
            assertEquals(0.0, VIEW.far(camera).seen(656), "camera " + camera);
        }
        // From the Overworld the far Overworld is all there.
        assertEquals(1.0, VIEW.far(100).seen(63));
        assertEquals(1.0, VIEW.far(100).seen(271));
    }

    @Test
    void climbingTheUpperTransitionBringsTheIsletsInAndTheOverworldOut() {
        // Islets just overhead come into view first.
        assertTrue(VIEW.near(340).seen(360) > 0.0);
        assertEquals(0.0, VIEW.near(340).seen(500));
        assertEquals(1.0, VIEW.near(500).seen(600));
        // The Overworld ground stays in view a while, then drops out bottom first.
        assertEquals(1.0, VIEW.near(400).seen(63));
        assertEquals(0.0, VIEW.near(520).seen(63));
        assertTrue(VIEW.near(520).seen(260) > 0.0);
        assertEquals(0.0, VIEW.near(620).seen(260));
    }

    @Test
    void goingDownTheLowerTransitionLeavesTheOverworldBehind() {
        assertEquals(1.0, VIEW.near(-100).seen(63));
        assertEquals(0.0, VIEW.near(-180).seen(63));
        assertEquals(0.0, VIEW.near(-180).seen(400));
        assertEquals(1.0, VIEW.near(-180).seen(-250));
        assertEquals(1.0, VIEW.near(-260).seen(-380));
    }

    @Test
    void theCamerasOwnHeightAlwaysShows() {
        for (double camera = -420; camera <= 920; camera += 0.25) {
            assertEquals(1.0, VIEW.near(camera).seen(camera), "camera " + camera);
        }
    }

    /** No height in the world pops in or out as the camera moves: a tenth of a block changes what shows by little. */
    @Test
    void whatShowsChangesSmoothlyWithTheCamera() {
        double step = 0.1;
        for (double camera = -420; camera <= 920; camera += 1.0) {
            VerticalView a = VIEW.near(camera), b = VIEW.near(camera + step);
            VerticalView fa = VIEW.far(camera), fb = VIEW.far(camera + step);
            for (int y = AxisBands.WORLD_MIN_Y; y <= AxisBands.WORLD_MAX_Y + 1; y++) {
                assertEquals(a.seen(y), b.seen(y), 0.06, "near: camera " + camera + " height " + y);
                // Far terrain has nothing in the transitions (only the Overworld, and End silhouettes it never shows).
                if (y <= AxisBands.OVERWORLD_MAX_Y + 1 || y >= AxisBands.END_MIN_Y) {
                    assertEquals(fa.seen(y), fb.seen(y), 0.06, "far: camera " + camera + " height " + y);
                }
            }
        }
    }
}
