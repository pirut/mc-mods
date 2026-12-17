package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroTerrain;
import java.util.function.Function;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SmallCameraTest {
    private static final double UNIT = InPlace.SMALL;
    private Function<Level, MicroTerrain> previousTerrain;
    private InPlace.Changes previousChanges;

    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach void meadow() {
        previousTerrain = InPlace.clientTerrain;
        previousChanges = InPlace.clientChanges;
        Cells cells = new Cells((x, y, z) -> (y == 68 ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState());
        MicroTerrain terrain = new MicroTerrain(cells, MicroTerrain.seedOf("microcosm".hashCode()));
        InPlace.clientTerrain = level -> terrain;
        InPlace.clientChanges = (level, space, local) -> null;
    }

    @AfterEach void restore() {
        InPlace.clientTerrain = previousTerrain;
        InPlace.clientChanges = previousChanges;
    }

    @Test void pinnedFeetAndRisingGroundDoNotCollapseTheCameraIntoTheLegs() {
        double size = 0.0152;
        double sink = InPlace.RELIEF * (1 - Math.log(1 / size) / Math.log(100)) * UNIT;
        double surface = 69 + 17 * UNIT - sink;
        Vec3 feet = new Vec3(2.5, 69 + 0.75 * (surface - 69), 2.5);
        Vec3 boom = Vec3.directionFromRotation(20, -45).scale(-4 * size);

        // The old pivot subtracted sink from feet still interpolating up from the server's anchor.
        Vec3 buried = feet.add(0, 1.62 * size - sink, 0);
        assertTrue(buried.y < surface);
        assertEquals(buried, SmallCamera.clip(null, buried, buried.add(boom), sink));

        for (double y : new double[] {69, feet.y, surface, surface + sink}) {
            Vec3 at = new Vec3(feet.x, y, feet.z);
            double lift = SmallCamera.lift(null, at, -sink, sink);
            assertEquals(surface, y + lift, 1e-9);
            Vec3 eye = at.add(0, 1.62 * size + lift, 0);
            assertNull(SmallCamera.clip(null, eye, eye.add(boom), sink));
            assertFalse(model(at, size, lift).contains(eye.add(boom)));
        }
    }

    @Test void theLastStepsRemainClippedInBothDirectionsEvenWhenSinkIsZero() {
        for (double size : new double[] {0.009, UNIT}) {
            Vec3 feet = new Vec3(2.5, 69, 2.5);
            double lift = SmallCamera.lift(null, feet, 0, 0);
            assertEquals(17 * UNIT, lift, 1e-9);
            Vec3 eye = feet.add(0, lift + 1.62 * size, 0);
            for (int side : new int[] {-1, 1}) {
                Vec3 camera = eye.add(0, 0, side * 4 * size);
                InPlace.clientChanges = (level, space, local) -> null;
                assertNull(SmallCamera.clip(null, eye, camera, 0));
                int wall = side > 0 ? 66 : 61;
                InPlace.clientChanges = (level, space, local) -> (local >> 7 & 127) == wall ? Blocks.STONE.defaultBlockState() : null;
                Vec3 clipped = SmallCamera.clip(null, eye, camera, 0);
                assertNotNull(clipped);
                assertTrue(side * (clipped.z - eye.z) > UNIT && clipped.distanceTo(eye) < 2 * UNIT);
                assertFalse(model(feet, size, lift).contains(clipped));
            }
        }
    }

    @Test void onlyAnEyeInsideTheProjectedPlayerNeedsTheModelHidden() {
        Vec3 feet = new Vec3(2.5, 69.5, 2.5);
        double sink = 2.5 * UNIT;
        Vec3 eye = feet.add(0, 1.62 * UNIT - sink, 0);
        AABB model = model(feet, UNIT, -sink);
        InPlace.clientChanges = (level, space, local) -> local == Builds.local(64, 65, 64) ? Blocks.STONE.defaultBlockState() : null;
        Vec3 clipped = SmallCamera.clip(null, eye, eye.add(0, 0, 4 * UNIT), sink);
        assertNotNull(clipped);
        assertTrue(model.contains(clipped));
        assertFalse(model.contains(eye.add(0, 0, 0.4 * UNIT)));
        assertFalse(model.contains(eye.add(0, 0.3 * UNIT, 0)));
    }

    @Test void aThinStalkStopsTheCameraOnlyAcrossItsShape() {
        InPlace.clientChanges = (level, space, local) -> local == Builds.local(64, 64, 66) ? Blocks.END_ROD.defaultBlockState() : null;
        Vec3 edge = new Vec3(2.5 + 0.15 * UNIT, 69.5 + 0.5 * UNIT, 2.5);
        Vec3 centre = edge.add(0.35 * UNIT, 0, 0);
        assertNull(SmallCamera.clip(null, edge, edge.add(0, 0, 4 * UNIT), 0));
        Vec3 hit = SmallCamera.clip(null, centre, centre.add(0, 0, 4 * UNIT), 0);
        assertNotNull(hit);
        assertTrue(hit.z > centre.z + 2 * UNIT && hit.z < centre.z + 2.5 * UNIT);
    }

    @Test void crossingTheSignedSmallBlockSeamUsesTheActualFarColumn() {
        int seam = 1 << 24;
        Vec3 eye = new Vec3(seam - 2 * UNIT, 69.5, 2.5);
        long wall = BlockPos.asLong(seam, 69, 2);
        InPlace.clientChanges = (level, space, local) -> space == wall && (local & 127) == 0 ? Blocks.STONE.defaultBlockState() : null;
        Vec3 hit = SmallCamera.clip(null, eye, eye.add(4 * UNIT, 0, 0), 0);
        assertNotNull(hit);
        assertTrue(hit.x > seam - UNIT && hit.x < seam);
    }

    @Test void aDugColumnDoesNotLiftTheCameraThroughItsCeiling() {
        InPlace.clientChanges = (level, space, local) -> local == Builds.local(64, 14, 64) ? Blocks.AIR.defaultBlockState() : null;
        assertEquals(0, SmallCamera.lift(null, new Vec3(2.5, 69 + 14 * UNIT, 2.5), 0, 0));
        assertEquals(14 * UNIT, SmallCamera.lift(null, new Vec3(2.5, 69, 2.5), 0, 0));
    }

    private static AABB model(Vec3 feet, double size, double lift) {
        AABB bounds = new AABB(feet, feet.add(0, 1.8 * size, 0)).inflate(0.3 * size, 0, 0.3 * size);
        return SmallCamera.project(bounds, feet, feet, lift);
    }
}
