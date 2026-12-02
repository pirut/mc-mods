package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Which zoomed view changes hold the sharpness governor (see FarRenderer#zoom): the zoom's own, not a turn or a move. */
class FarZoomHoldTest {
    private static final double SPREAD = 0.8;

    private static FarZoom view(double zoom, double x, float yaw) {
        return FarZoom.at(zoom, SPREAD, 0, false, 0, x, 1024, 0, 100, yaw, 0, null);
    }

    @Test void zoomingInOrOutHolds() {
        assertTrue(FarRenderer.zoomChanged(null, view(4, 0, 0)));
        assertTrue(FarRenderer.zoomChanged(view(4, 0, 0), null));
        assertTrue(FarRenderer.zoomChanged(view(4, 0, 0), view(8, 0, 0)));
        assertTrue(FarRenderer.zoomChanged(view(8, 0, 0), view(4, 0, 0)));
    }

    @Test void turningOrFlyingWhileZoomedDoesNotHold() {
        FarZoom start = view(8, 0, 0), turned = view(8, 0, 40), flown = view(8, 5000, 0);
        assertNotSame(start, turned);
        assertNotSame(start, flown);
        assertFalse(FarRenderer.zoomChanged(start, turned));
        assertFalse(FarRenderer.zoomChanged(start, flown));
        assertFalse(FarRenderer.zoomChanged(null, null));
    }
}
