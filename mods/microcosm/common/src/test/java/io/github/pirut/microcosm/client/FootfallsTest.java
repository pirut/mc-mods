package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.*;

import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Slots;
import org.junit.jupiter.api.Test;

class FootfallsTest {
    @Test void footstepsFollowTheInterpolatedWalkRatherThanPacketArrival() {
        Footfalls feet = new Footfalls();
        double x = 0;
        int heard = 0;
        for (int packet = 1; packet <= 10; packet++) {
            feet.target(63.5, 0, 0.45, 2);
            for (int remaining = 3; remaining >= 2; remaining--) {
                double dx = (packet * 0.45 - x) / remaining;
                x += dx;
                if (feet.advance(dx, 0, 0.6) > 0) heard++;
                assertEquals((int) x, heard);
            }
        }
        assertEquals(4, heard);
    }

    @Test void aWalkingCowKeepsItsStrideBetweenBatchesOfPositions() {
        Footfalls feet = new Footfalls();
        int heard = 0;
        // The Survival cow walks 0.1 blocks per server tick. Four packets arrive before a slow frame.
        for (int frame = 0; frame < 6; frame++) {
            for (int packet = 0; packet < 4; packet++) feet.target(70, 0, 0.2, 2);
            for (int tick = 0; tick < 3; tick++) {
                if (feet.advance(0.8 / 3, 0, 0.9) > 0) heard++;
            }
            for (int tick = 3; tick < 8; tick++) assertEquals(0, feet.advance(0, 0, 0.9));
        }
        assertEquals(4, heard);
    }

    @Test void aStopAndRestartInOneBatchCannotFinishThePreviousStride() {
        Footfalls feet = new Footfalls();
        feet.target(70, 0, 0.9, 2);
        for (int tick = 0; tick < 3; tick++) assertEquals(0, feet.advance(0.3, 0, 0.9));
        // Six stationary server ticks, then a move, all before the next client tick.
        for (int packet = 0; packet < 3; packet++) feet.target(70, 0, 0, 2);
        feet.target(70, 0, 0.3, 2);
        for (int tick = 0; tick < 3; tick++) assertEquals(0, feet.advance(0.1, 0, 0.9));
    }

    @Test void catchingUpAfterAConfirmedStopDoesNotBankDistanceForLater() {
        Footfalls feet = new Footfalls();
        for (int packet = 0; packet < 4; packet++) feet.target(70, 0, 0.2, 2);
        for (int packet = 0; packet < 3; packet++) feet.target(70, 0, 0, 2);
        for (int tick = 0; tick < 3; tick++) assertEquals(0, feet.advance(0.8 / 3, 0, 0.9));
        feet.target(70, 0, 0.4, 2);
        for (int tick = 0; tick < 3; tick++) assertEquals(0, feet.advance(0.4 / 3, 0, 0.9));
    }

    @Test void largerGiantsTakeLongerStrides() {
        Footfalls feet = new Footfalls();
        feet.target(-23, 0, 0.25, 1);
        for (int tick = 0; tick < 7; tick++) assertEquals(0, feet.advance(0.25, 0, 1.6));
        assertEquals(1, feet.advance(0.25, 0, 1.6));
    }

    @Test void restingHoveringAndTeleportingCannotFinishAnOldStride() {
        Footfalls feet = new Footfalls();
        feet.target(70, 0, 0.3, 1);
        for (int tick = 0; tick < 3; tick++) feet.advance(0.3, 0, 0.6);
        for (int tick = 0; tick < 200; tick++) assertEquals(0, feet.advance(0.005, 0, 0.6));
        feet.target(70, 0, 0.3, 1);
        assertEquals(0, feet.advance(0.3, 0, 0.6));
        feet.target(70.318, 0.318, 0, 2);
        feet.target(70.318, 0, 0, 2);
        for (int tick = 0; tick < 20; tick++) assertEquals(0, feet.advance(0.25, 0, 0.6));
        assertTrue(Footfalls.discontinuity(-6, 0, 1));
        assertTrue(Footfalls.discontinuity(0, -5, 0));
        assertFalse(Footfalls.discontinuity(0.5, 0.75, 0));
        feet.reset();
        assertEquals(0, feet.advance(10, 0, 0.6));
    }

    @Test void onlyAConfirmedFallLandsOnceWhenTheFeetReachTheGround() {
        Footfalls feet = new Footfalls();
        feet.target(65, -1, 0, 2);
        feet.target(65, 0, 0, 2);
        assertEquals(0, feet.advance(0, 0, 0.6));
        feet.target(64.6, -0.4, 0, 2);
        feet.target(64, -0.6, 0, 2);
        assertEquals(0, feet.advance(0, 0, 0.6));
        feet.target(64, 0, 0, 2);
        assertEquals(0, feet.advance(0, -0.2, 0.6));
        feet.target(64, 0, 0, 2);
        assertTrue(feet.advance(0, -0.02, 0.6) > 1);
        assertEquals(0, feet.advance(0, 0, 0.6));
    }

    @Test void aDistantGiantKeepsItsDirectionButSoundsFromWithinEarshot() {
        Slots.Slot slot = new Slots.Slot(0, -7, 3, 21);
        double dx = slot.toRealX(-14001.75) - slot.toRealX(-13998.75);
        double dz = slot.toRealZ(43004.5) - slot.toRealZ(43000.5);
        double real = Math.hypot(dx, dz);
        double scale = Footfalls.projection(real);
        assertEquals(-2.4, dx * scale, 1e-6);
        assertEquals(3.2, dz * scale, 1e-6);
        assertEquals(0, Footfalls.projection(0));
        assertEquals(1, Footfalls.projection(0.1));
        float step = Footfalls.strength(real / MicroSpace.SCALE, 1);
        assertTrue(step > 0 && step < Footfalls.strength(2, 1));
        assertTrue(step > Footfalls.strength(5, 0.25F));
        assertEquals(0, Footfalls.strength(9, 2));
        assertEquals(1, Footfalls.strength(0.1, 4));
    }
}
