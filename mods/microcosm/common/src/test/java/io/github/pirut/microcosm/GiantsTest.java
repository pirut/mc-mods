package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class GiantsTest {
    @Test void oldCowImpulseReproducesThreePointsOfDamageOnLevelGrass() {
        var packet = new ClientboundSetEntityMotionPacket(42, new Vec3(-2.4, 1.0, 0));
        assertEquals(3, land(packet, 0).damage());
    }

    @Test void cowSweepsPlayerClearOnGrassOrOneBlockDown() {
        var packet = new ClientboundSetEntityMotionPacket(42, Giants.brushMotion(-0.42, 0, -0.1, 0));
        assertEquals(-2.4, packet.getXa());
        assertEquals(0.52, packet.getYa());
        assertEquals(0, packet.getZa());
        for (int drop : new int[] {0, 1}) {
            Landing landing = land(packet, drop);
            assertTrue(landing.west > 12);
            assertTrue(landing.peak > 1.7 && landing.peak + drop < 2.9, "peak " + landing.peak);
            assertEquals(0, landing.damage());
        }
    }

    @Test void aCliffStillHurtsEvenWhenTheFootLandsDeadCentre() {
        var packet = new ClientboundSetEntityMotionPacket(42, Giants.brushMotion(0, 0, -0.1, 0));
        assertEquals(-2.4, packet.getXa());
        assertTrue(land(packet, 6).damage() > 0);
    }

    @Test void cooldownCannotRelaunchAFallingPlayerOrInterruptASailLaunch() {
        assertTrue(Giants.canBrush(true, 0, false, 10, null));
        assertFalse(Giants.canBrush(true, 0, false, 24, 10));
        assertTrue(Giants.canBrush(true, 0, false, 25, 10));
        assertFalse(Giants.canBrush(false, 0, false, 25, 10));
        assertFalse(Giants.canBrush(false, 6, false, 25, 10));
        assertFalse(Giants.canBrush(true, 6, false, 25, 10));
        assertFalse(Giants.canBrush(true, 0, true, 25, 10));
    }

    private record Landing(double west, double peak, float fall) {
        int damage() { return Math.max(0, (int) Math.ceil(fall - 3)); }
    }

    // Vanilla moves first, then applies gravity and drag. Only the takeoff tick uses grass friction.
    private static Landing land(ClientboundSetEntityMotionPacket packet, int drop) {
        double vx = packet.getXa(), vy = packet.getYa(), west = 0, y = 0, peak = 0;
        float fall = 0;
        for (int tick = 0; tick < 60; tick++) {
            west -= vx;
            y += vy;
            peak = Math.max(peak, y);
            // checkFallDamage uses the accumulated descent before the ground contact tick.
            if (y <= -drop) return new Landing(west, peak, fall);
            if (vy < 0) fall -= (float) vy;
            vx *= tick == 0 ? 0.6F * 0.91F : 0.91F;
            vy = (vy - 0.08) * 0.98F;
        }
        throw new AssertionError("missed the landing");
    }
}
