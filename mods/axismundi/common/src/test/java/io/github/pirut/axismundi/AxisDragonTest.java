package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.axismundi.dragon.AxisDragon;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class AxisDragonTest {
    @Test
    void arenaFootprintCoversAllRadius96GatewaysAndMargin() {
        for (int i = 0; i < 20; i++) {
            int gx = Mth.floor(96.0 * Math.cos(2.0 * (-Math.PI + (Math.PI / 20.0) * i)));
            int gz = Mth.floor(96.0 * Math.sin(2.0 * (-Math.PI + (Math.PI / 20.0) * i)));
            // EndGatewayFeature touches [gx - 1 .. gx + 1], [gz - 1 .. gz + 1], [713 .. 717]
            int minCx = (gx - 1) >> 4;
            int maxCx = (gx + 1) >> 4;
            int minCz = (gz - 1) >> 4;
            int maxCz = (gz + 1) >> 4;
            int minCy = (AxisDragon.AXIS_GATEWAY_Y - 2) >> 4;
            int maxCy = (AxisDragon.AXIS_GATEWAY_Y + 2) >> 4;

            assertTrue(minCx >= AxisDragon.ARENA_MIN_CX && maxCx <= AxisDragon.ARENA_MAX_CX,
                    "Gateway " + i + " X chunks [" + minCx + "," + maxCx + "] must fit in arena X footprint");
            assertTrue(minCz >= AxisDragon.ARENA_MIN_CZ && maxCz <= AxisDragon.ARENA_MAX_CZ,
                    "Gateway " + i + " Z chunks [" + minCz + "," + maxCz + "] must fit in arena Z footprint");
            assertTrue(minCy >= AxisDragon.ARENA_MIN_CY && maxCy <= AxisDragon.ARENA_MAX_CY,
                    "Gateway " + i + " Y cubes [" + minCy + "," + maxCy + "] must fit in arena Y footprint");
        }
    }

    @Test
    void endAnchorsAndShiftHelpersMatchEndOffset() {
        assertEquals(new BlockPos(0, 640, 0), AxisBands.END_ORIGIN);
        assertEquals(715, AxisDragon.AXIS_GATEWAY_Y);
        assertEquals(new BlockPos(0, 768, 0), AxisDragon.DRAGON_BEAM_TARGET);
        assertEquals(new BlockPos(42, 740, -17), AxisDragon.shiftEndPos(new BlockPos(42, 100, -17)));
    }

    @Test
    void endBandPredicatesAndClampRespectEndBoundaries() {
        assertFalse(AxisDragon.isInEndBandY(639.0));
        assertFalse(AxisDragon.isInEndBandY(639.999));
        assertTrue(AxisDragon.isInEndBandY(640.0));
        assertTrue(AxisDragon.isInEndBandY(710.0));
        assertTrue(AxisDragon.isInEndBandY(895.0));
        assertTrue(AxisDragon.isInEndBandY(895.999));
        assertFalse(AxisDragon.isInEndBandY(896.0));

        assertFalse(AxisDragon.isInEndBandPos(new BlockPos(0, 639, 0)));
        assertTrue(AxisDragon.isInEndBandPos(new BlockPos(0, 640, 0)));
        assertTrue(AxisDragon.isInEndBandPos(new BlockPos(0, 895, 0)));
        assertFalse(AxisDragon.isInEndBandPos(new BlockPos(0, 896, 0)));

        assertEquals(new Vec3(10.0, 640.0, -5.0), AxisDragon.clampToEndBand(new Vec3(10.0, 580.0, -5.0)));
        assertEquals(new Vec3(10.0, 710.0, -5.0), AxisDragon.clampToEndBand(new Vec3(10.0, 710.0, -5.0)));
        assertEquals(new Vec3(10.0, 895.0, -5.0), AxisDragon.clampToEndBand(new Vec3(10.0, 920.0, -5.0)));
    }
}
