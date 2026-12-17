package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.microcosm.client.SailControls;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SailFlightTest {
    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void everyCombinationOfChaptersCountsOnlyItsFourCompleteStamps() {
        for (int chapters = 0; chapters < 256; chapters++) {
            // Fill even the incomplete chapters with three stamps. Ignore all bits beyond journal_v1.
            long seen = 0xffff_ffff_0000_0000L;
            for (int i = 0; i < 8; i++) seen |= ((chapters & 1 << i) == 0 ? 7L : 15L) << (i * 4);
            int n = Integer.bitCount(chapters);
            assertEquals(n, SailProgress.completed(seen));
            assertEquals(n < 2 ? 0 : n < 4 ? 1 : n < 8 ? 2 : 3, SailProgress.rank(seen));
        }
        assertEquals(0, SailProgress.completed(0));
        for (int i = 0; i < 32; i++) assertEquals(7, SailProgress.completed(~(1L << i)));
    }

    @Test void launchSurvivesVanillaPacketQuantizationAndTheFinalRankOnlyAddsColour() {
        double[] heights = new double[4];
        for (int rank = 0; rank <= 3; rank++) {
            double lift = SailFlight.lift(rank);
            var packet = new ClientboundSetEntityMotionPacket(42, new Vec3(0, lift, 0));
            assertEquals(lift, packet.getYa());
            assertEquals(rank >= 2, packet.getYa() == SailFlight.lift(2));
            Vec3 motion = new Vec3(0, packet.getYa(), 0);
            for (int i = 0; i < 30 && motion.y > 0; i++) {
                Vec3 step = SailFlight.steer(motion, 0);
                assertEquals(motion.y, step.y);
                heights[rank] += step.y;
                motion = afterTravel(step);
            }
            assertTrue(motion.y <= 0);
        }
        assertTrue(heights[0] > 3 && heights[0] < 5);
        assertTrue(heights[1] > heights[0] + 2);
        assertTrue(heights[2] > heights[1] + 2);
        assertEquals(heights[2], heights[3]);
    }

    private static Vec3 afterTravel(Vec3 step) {
        return new Vec3(step.x * 0.91F, (step.y - 0.08) * 0.98F, step.z * 0.91F);
    }

    @Test void glideCrossesAGapAndTurnsWithoutGainingAltitude() {
        Vec3 motion = new Vec3(0, -2.5, 0);
        double distance = 0;
        for (int tick = 0; tick < 150; tick++) {
            Vec3 step = SailFlight.steer(motion, tick < 100 ? 0 : 90);
            assertEquals(-0.16, step.y, 1e-9);
            assertTrue(step.horizontalDistance() <= 0.42);
            distance += step.z;
            if (tick == 29) assertTrue(distance > 8);
            if (tick == 100) assertTrue(step.x < 0 && step.z > 0);
            if (tick == 110) assertTrue(step.x < -0.30 && step.z < 0.01);
            motion = afterTravel(step);
        }
        assertTrue(afterTravel(motion).y < -0.3);
        assertTrue(SailFlight.steer(new Vec3(3, -4, -3), -45).horizontalDistance() <= 0.42);
    }

    // The control latch tracks the stack in the pressed hand, independently of the sail model.
    private final ItemStack sail = new ItemStack(Items.FEATHER);

    @Test void holdingBeforeTheLedgeGetsOneAirborneAttemptAfterAGroundRefusal() {
        var input = new SailControls();
        assertTrue(input.press(true, false, sail));
        for (int tick = 1; tick <= 100; tick++) {
            assertFalse(input.release(true, false, true, sail));
            if (tick % 4 == 0) assertFalse(input.press(true, false, sail));
        }
        assertTrue(input.press(true, true, sail));
        assertFalse(input.press(true, true, sail));
        assertFalse(input.press(true, false, sail));
    }

    @Test void aLaunchOrGlideCannotReopenAfterAHandChangeWhileUseIsHeld() {
        for (boolean airborne : new boolean[]{false, true}) {
            var input = new SailControls();
            assertTrue(input.press(true, airborne, sail));
            assertFalse(input.release(true, true, false, sail));
            assertFalse(input.release(true, false, false, ItemStack.EMPTY));
            assertFalse(input.release(true, false, true, sail));
            assertFalse(input.press(true, true, sail));
            assertFalse(input.press(true, false, sail));
            assertFalse(input.release(false, false, false, sail));
            assertTrue(input.press(true, true, sail));
        }
    }

    @Test void aShortDropBeforeTheLedgeDoesNotSpendTheNextGlide() {
        for (boolean airborne : new boolean[]{false, true}) {
            var input = new SailControls();
            assertTrue(input.press(true, airborne, sail));
            if (!airborne) assertTrue(input.press(true, true, sail));
            for (int fall = 0; fall < 4; fall++) {
                assertFalse(input.release(true, true, false, sail));
                assertFalse(input.press(true, true, sail));
                // The sail folds after touching down. A held press can glide again but never launch.
                assertFalse(input.release(true, false, true, sail));
                assertFalse(input.press(true, false, sail));
                assertTrue(input.press(true, true, sail));
                assertFalse(input.press(true, true, sail));
            }
        }
    }

    @Test void aClimbableCanInterruptAGlideWithoutSpendingTheRestOfTheFall() {
        var input = new SailControls();
        assertTrue(input.press(true, true, sail));
        assertFalse(input.release(true, true, false, sail));
        // A vine folds the sail. A held retry must wait for clear air, even across multiple ticks.
        for (int tick = 0; tick < 12; tick++) {
            assertFalse(input.release(true, false, false, sail));
            assertFalse(input.press(true, false, sail));
        }
        assertTrue(input.press(true, true, sail));
        // An attempt that never opened must not repeat.
        assertFalse(input.release(true, false, false, sail));
        assertFalse(input.press(true, true, sail));
    }

    @Test void launchImpulseBeforeTheUseFlagDoesNotSendAnotherPress() {
        var input = new SailControls();
        assertTrue(input.press(true, false, sail));
        for (int risingTick = 0; risingTick < 6; risingTick++) {
            assertFalse(input.release(true, false, false, sail));
            assertFalse(input.press(true, false, sail));
        }
        assertFalse(input.release(true, true, false, sail));
        assertFalse(input.press(true, true, sail));
        // The feet can touch the ground before the use flag clears.
        assertFalse(input.release(true, true, true, sail));
        assertFalse(input.press(true, false, sail));
        assertFalse(input.release(true, false, false, sail));
        assertTrue(input.press(true, true, sail));
    }

    @Test void landingBeforeOrAfterCooldownCannotLaunchAgainOnAHeldPress() {
        for (int landing : new int[] {35, 150}) {
            SailControls input = new SailControls();
            assertTrue(input.press(true, false, sail));
            for (int tick = 1; tick <= 240; tick++) {
                assertFalse(input.release(true, tick < landing, tick >= landing, sail));
                if (tick >= landing && tick % 4 == 0) assertFalse(input.press(true, false, sail));
            }
            assertFalse(input.release(false, false, false, sail));
            assertTrue(input.press(true, false, sail));
        }
    }

    @Test void aHoldSeenFirstThroughTheUseFlagAlsoNeedsARelease() {
        SailControls input = new SailControls();
        assertFalse(input.release(true, true, false, sail));
        assertFalse(input.release(true, false, false, sail));
        assertFalse(input.press(true, false, sail));
        assertFalse(input.release(false, false, false, sail));
        assertTrue(input.press(true, false, sail));
    }

    @Test void tapReleasedBeforeUseFlagStillReleasesTheLateSail() {
        SailControls input = new SailControls();
        assertTrue(input.press(true, false, sail));
        assertFalse(input.release(false, false, false, sail));
        assertTrue(input.release(false, true, false, sail));
        assertFalse(input.release(false, false, false, sail));
        assertTrue(input.press(true, false, sail));
        assertTrue(input.release(false, true, false, sail));
    }

    @Test void changingSailsAtTheEdgeRequiresAFreshPressEvenIfTheItemsMatch() {
        var input = new SailControls();
        var replacement = sail.copy();
        assertTrue(input.press(true, false, sail));
        assertFalse(input.press(true, true, replacement));
        assertFalse(input.release(true, false, true, replacement));
        assertFalse(input.release(true, false, true, sail));
        assertFalse(input.press(true, true, sail));
        assertFalse(input.release(false, false, false, sail));
        assertTrue(input.press(true, true, replacement));
    }

    @Test void mappedHeightAndSeamsAreCheckedWithoutAssigningSlots() {
        Slots slots = new Slots(null);
        assertFalse(SailFlight.mapped(slots, Slots.originX(0), 0, Slots.originZ(0)));
        assertEquals(0, slots.version());
        var west = slots.give(-1, 80, 3);
        var east = slots.give(0, 80, 3);
        assertTrue(slots.joined(west, 1, 0));
        int x = (int) east.toRealX(0);
        int z = (int) east.toRealZ(3);
        assertTrue(SailFlight.mapped(slots, x - 1, 4096, z));
        assertTrue(SailFlight.mapped(slots, x, 4096, z));
        assertFalse(SailFlight.mapped(slots, x, CubeWorld.MIN_Y - 1, z));
        assertFalse(SailFlight.mapped(slots, x, CubeWorld.MAX_Y + 1, z));
        var top = slots.give(0, 2047, 3);
        x = (int) top.toRealX(0);
        z = (int) top.toRealZ(3);
        int y = (int) top.toRealY(2048);
        assertTrue(SailFlight.mapped(slots, x, y - 1, z));
        assertFalse(SailFlight.mapped(slots, x, y, z));
        assertEquals(3, slots.version());
    }

    @Test void launchRequiresAnActualDrySafeSurfaceAtTheFootHeight() {
        Vec3 feet = new Vec3(-0.5, 1, 0.5);
        assertTrue(SailFlight.supported(new Floor(Blocks.STONE.defaultBlockState()), feet));
        var slab = new Floor(Blocks.OAK_SLAB.defaultBlockState());
        assertFalse(SailFlight.supported(slab, feet));
        assertTrue(SailFlight.supported(slab, feet.add(0, -0.5, 0)));
        for (var hazard : new Block[]{Blocks.AIR, Blocks.WATER, Blocks.LAVA,
                Blocks.MAGMA_BLOCK, Blocks.CAMPFIRE, Blocks.POWDER_SNOW, Blocks.FIRE, Blocks.CACTUS}) {
            assertFalse(SailFlight.supported(new Floor(hazard.defaultBlockState()), feet));
        }
    }

    @Test void aFenceOrWallCanSupportThePilotAboveItsOwnBlock() {
        Vec3 feet = new Vec3(-0.5, 1.5, 0.5);
        for (var block : new Block[]{Blocks.OAK_FENCE, Blocks.COBBLESTONE_WALL}) {
            var dry = block.defaultBlockState();
            var floor = new Floor(dry);
            assertTrue(SailFlight.supported(floor, feet));
            assertFalse(SailFlight.supported(floor, feet.add(0, 0.01, 0)));
            assertFalse(SailFlight.supported(floor, feet.add(0.45, 0, 0.45)));
            assertFalse(SailFlight.supported(new Floor(dry.setValue(BlockStateProperties.WATERLOGGED, true)), feet));
            assertFalse(SailFlight.supported(new Floor(dry, Blocks.FIRE.defaultBlockState()), feet));
        }
        assertFalse(SailFlight.supported(new Floor(Blocks.STONE.defaultBlockState()), feet));
    }

    private record Floor(BlockState state, BlockState above) implements BlockGetter {
        private Floor(BlockState state) { this(state, Blocks.AIR.defaultBlockState()); }

        @Override public BlockState getBlockState(BlockPos pos) {
            return pos.getY() == 0 ? state : pos.getY() == 1 ? above : Blocks.AIR.defaultBlockState();
        }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return CubeWorld.MAX_Y - CubeWorld.MIN_Y + 1; }
        @Override public int getMinBuildHeight() { return CubeWorld.MIN_Y; }
    }
}
