package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.microcosm.InPlace;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

class SmallCameraGeometryTest {
    private static final double UNIT = InPlace.SMALL;

    @Test void risingMeadowAtThreeQuartersOfATick() {
        double size = 0.0152, sink = 2.546 * UNIT;
        double ground = 17 * UNIT - sink;
        Vec3 feet = new Vec3(2.5, 69 + ground * 0.75, 2.5);
        Vec3 boom = Vec3.directionFromRotation(20, -45).scale(-4 * size);
        SmallCamera.Obstacles meadow = (x, y, z) -> y < 69 * 128 + 17 ? Shapes.block() : null;
        Vec3 buried = feet.add(0, 1.62 * size - sink, 0);
        assertEquals(buried, SmallCamera.trace(buried, buried.add(boom), sink, meadow));
        Vec3 eye = feet.add(0, 1.62 * size + ground * 0.25, 0);
        assertNull(SmallCamera.trace(eye, eye.add(boom), sink, meadow));
        assertNull(SmallCamera.trace(eye, eye.subtract(boom), sink, meadow));
    }

    @Test void theNearPlaneCannotSlipAlongsideAWallOrExtendPastVanillaZoom() {
        Vec3 eye = new Vec3(0.95 * UNIT, 0.5 * UNIT, 0);
        SmallCamera.Obstacles wall = (x, y, z) -> x == 1 && z == 2 ? Shapes.block() : null;
        assertNull(SmallCamera.trace(eye, eye.add(0, 0, UNIT), 0, wall));
        Vec3 hit = SmallCamera.trace(eye, eye.add(0, 0, 4 * UNIT), 0, wall);
        assertNotNull(hit);
        assertTrue(hit.z > UNIT && hit.z < 2 * UNIT);
    }

    @Test void aThinShapeHasRoomBesideItAtOneOver128() {
        var rod = Shapes.box(0.375, 0, 0.375, 0.625, 1, 0.625);
        SmallCamera.Obstacles stalk = (x, y, z) -> x == 0 && z == 2 ? rod : null;
        Vec3 gap = new Vec3(0.15 * UNIT, 0.5 * UNIT, 0);
        Vec3 centre = new Vec3(0.5 * UNIT, 0.5 * UNIT, 0);
        assertNull(SmallCamera.trace(gap, gap.add(0, 0, 4 * UNIT), 0, stalk));
        Vec3 hit = SmallCamera.trace(centre, centre.add(0, 0, 4 * UNIT), 0, stalk);
        assertNotNull(hit);
        assertTrue(hit.z > 2 * UNIT && hit.z < 2.5 * UNIT);
    }

    @Test void mirroredAndRearCameraKeepThePlayerUntilInside() {
        Vec3 eye = new Vec3(0, 1.62 * UNIT, 0);
        AABB anchor = new AABB(-0.3 * UNIT, 0, -0.3 * UNIT, 0.3 * UNIT, 1.8 * UNIT, 0.3 * UNIT);
        var model = SmallCamera.project(anchor, Vec3.ZERO, new Vec3(0, 3 * UNIT, 0), -3 * UNIT);
        for (int side : new int[] {-1, 1}) {
            Vec3 end = eye.add(0, 0, side * 4 * UNIT);
            Vec3 near = SmallCamera.trace(eye, end, 0, (x, y, z) -> z == (side > 0 ? 0 : -1) ? Shapes.block() : null);
            Vec3 far = SmallCamera.trace(eye, end, 0, (x, y, z) -> z == (side > 0 ? 2 : -3) ? Shapes.block() : null);
            assertTrue(model.contains(near));
            assertFalse(model.contains(far));
        }
    }
}
