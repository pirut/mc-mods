package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.pirut.chunks3.portal.CubicPortals;
import net.minecraft.BlockUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A portal frame read across cube edges is never cut short by a cube that isn't loaded (S11). */
class PortalFrameTest {
    @BeforeAll static void boot() { SkylightPolicyTest.registries(); }

    @Test void aWideFrameAcrossThreeCubesIsWholeOrNothing() {
        for (Direction.Axis axis : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z}) {
            SkylightPolicyTest.TestWorld world = new SkylightPolicyTest.TestWorld(SkylightPolicy.DEFAULT);
            // A legal 21-wide, 21-high frame whose lowest corner is at local 15: it spans three cubes along its axis.
            Direction along = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE);
            BlockPos anchor = new BlockPos(15, 79, 15);
            for (int c = 0; c <= 2; c++) for (int cy = 4; cy <= 6; cy++) {
                // Leave the third cube along the axis out.
                if (c == 2) continue;
                world.put(axis == Direction.Axis.X ? c : 0, cy, axis == Direction.Axis.Z ? c : 0);
            }
            for (int d = -1; d <= 1; d++) for (int cy = 4; cy <= 6; cy++) {
                world.put(axis == Direction.Axis.X ? -1 : d, cy, axis == Direction.Axis.Z ? -1 : d);
                world.put(axis == Direction.Axis.X ? d : 0, cy, axis == Direction.Axis.Z ? d : 0);
            }
            BlockState portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, axis);
            for (int i = 0; i < 21; i++) for (int k = 0; k < 21; k++) {
                BlockPos pos = anchor.relative(along, i).above(k);
                if (world.isLoaded(pos)) world.set(pos.getX(), pos.getY(), pos.getZ(), portal);
            }
            assertNull(CubicPortals.frame(world, anchor), axis + ": the frame runs into an unloaded cube, so it is unknown, not 17 wide");

            // Load the third cube and finish the frame: the whole frame, anchored where it was.
            for (int cy = 4; cy <= 6; cy++) world.put(axis == Direction.Axis.X ? 2 : 0, cy, axis == Direction.Axis.Z ? 2 : 0);
            for (int i = 0; i < 21; i++) for (int k = 0; k < 21; k++) {
                BlockPos pos = anchor.relative(along, i).above(k);
                world.set(pos.getX(), pos.getY(), pos.getZ(), portal);
            }
            BlockUtil.FoundRectangle frame = CubicPortals.frame(world, anchor.relative(along, 20).above(20));
            assertNotNull(frame, axis.toString());
            assertEquals(anchor, CubicPortals.anchor(frame));
            assertEquals(21, frame.axis1Size);
            assertEquals(21, frame.axis2Size);
        }
    }
}
