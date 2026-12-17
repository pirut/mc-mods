package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.microcosm.Slots;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class LensMathTest {
    @Test void aFullSizeEyeSeesAsEver() {
        assertEquals(0, LensMath.smallness(1, false));
        assertEquals(0, LensMath.smallness(4, false));
        assertEquals(70, LensMath.fov(70, 0));
    }

    @Test void theLensComesOnEvenlyThroughTheShrinkAndIsFullInTheSmallWorld() {
        assertEquals(1, LensMath.smallness(1.0 / 128, false), 1.0E-6);
        assertEquals(1, LensMath.smallness(1.0 / 500, false), 1.0E-6);
        assertEquals(1, LensMath.smallness(1, true));
        // Half the halvings done, half the lens.
        assertEquals(0.5, LensMath.smallness(1 / Math.sqrt(128), false), 1.0E-6);
        float before = 0;
        for (double scale = 1; scale >= 1.0 / 128; scale /= 1.1) {
            float now = LensMath.smallness(scale, false);
            assertTrue(now >= before, "never back the way it came");
            before = now;
        }
    }

    @Test void aSmallEyeSeesWiderButNeverNarrowerOrAbsurdlyWide() {
        assertEquals(84, LensMath.fov(70, 1), 1.0E-9);
        assertEquals(77, LensMath.fov(70, 0.5F), 1.0E-9);
        assertEquals(LensMath.WIDEST, LensMath.fov(105, 1), 1.0E-9);
        // Who plays wider than the lens goes keeps their own.
        assertEquals(120, LensMath.fov(120, 1), 1.0E-9);
        assertEquals(30, LensMath.fov(30, 0), 1.0E-9);
    }

    @Test void whatIsNearIsSharpAndWhatIsLookedAtComesIntoFocus() {
        double usual = LensMath.sharpTo(Double.NaN);
        assertEquals(LensMath.SHARP, usual);
        assertEquals(LensMath.SHARP, LensMath.sharpTo(5));
        // Everything within reach and building distance is untouched.
        for (double d = 0; d <= LensMath.SHARP; d += 4) assertEquals(0, LensMath.soft(d, usual));
        // A giant block a block away (128 small blocks) is soft until it is looked at.
        assertTrue(LensMath.soft(128, usual) > 0.1);
        assertEquals(0, LensMath.soft(128, LensMath.sharpTo(128)));
        assertEquals(1, LensMath.soft(usual * LensMath.SOFTENS, usual), 1.0E-9);
        assertEquals(1, LensMath.soft(5000, LensMath.sharpTo(5000)), 1.0E-9);
    }

    @Test void aPassingGiantUsesItsNearFaceAndTheSlotsScaleEvenAtTheBorder() {
        var slot = new Slots.Slot(Slots.count() - 1, -14648, 3, 7000);
        double x = slot.baseX() + 10.125, y = slot.baseY() + 70.5, z = slot.baseZ() + 5.25;
        Vec3 eye = new Vec3(slot.toRealX(x), slot.toRealY(y), slot.toRealZ(z));
        var ray = GiantsClient.FocusRay.inSlot(slot, eye, new Vec3(0, 0, 1), 1400);
        AABB cow = new AABB(x - 0.45, y - 0.5, z + 2.5, x + 0.45, y + 0.9, z + 3.4);
        double far = ray.nearer(cow.move(0, 0, 2), Double.POSITIVE_INFINITY);
        assertEquals(576, far, 1e-6);
        assertEquals(320, ray.nearer(cow, far), 1e-6);
        assertEquals(320, ray.nearer(cow.move(0, 0, 2), 320));
        // The edge of the moving box crosses the sight line by less than one small block.
        assertEquals(320, ray.nearer(cow.move(0.449, 0, 0), far), 1e-6);
        assertEquals(far, ray.nearer(cow.move(0.451, 0, 0), far));
        assertEquals(far, ray.nearer(cow.move(0, 1, 0), far));
        assertEquals(far, ray.nearer(cow.move(0, 0, -5), far));
        assertEquals(Double.POSITIVE_INFINITY, ray.nearer(cow.move(0, 0, 10), Double.POSITIVE_INFINITY));
    }

    @Test void aCowAcrossTheSurvivalStripComesIntoFocusOnlyWhileUnderTheCrosshair() {
        var slot = new Slots.Slot(0, 0, 0, 0);
        Vec3 eye = new Vec3(slot.toRealX(0.5), slot.toRealY(75.1), slot.toRealZ(0.8));
        double up = Math.toRadians(12);
        var ray = GiantsClient.FocusRay.inSlot(slot, eye, new Vec3(0, Math.sin(up), Math.cos(up)), 1400);
        AABB cow = new AABB(0.05, 75, 3.05, 0.95, 76.4, 3.95);
        double distance = ray.nearer(cow, Double.POSITIVE_INFINITY);
        assertEquals(2.25 * 128 / Math.cos(up), distance, 1e-6);
        assertEquals(Double.POSITIVE_INFINITY, ray.nearer(cow.move(-0.9, 0, 0), Double.POSITIVE_INFINITY));
        double focus = LensMath.SHARP;
        for (int i = 0; i < 6; i++) focus = LensMath.refocus(focus, LensMath.sharpTo(Double.NaN, distance));
        assertEquals(0, LensMath.soft(2.7 * 128 / Math.cos(up), focus));
    }

    @Test void nearerOutlinesWinAndMissingGiantsKeepOrdinaryFocus() {
        assertFalse(LensMath.giantFirst(106, 106));
        assertFalse(LensMath.giantFirst(0, 350));
        assertEquals(LensMath.SHARP, LensMath.sharpTo(9, 350));
        assertEquals(LensMath.sharpTo(106), LensMath.sharpTo(106, 350));
        assertEquals(LensMath.sharpTo(106), LensMath.sharpTo(210, 106));
        assertEquals(LensMath.sharpTo(106), LensMath.sharpTo(106, Double.NaN));
        assertEquals(LensMath.SHARP, LensMath.sharpTo(Double.NaN, Double.POSITIVE_INFINITY));
        assertEquals(LensMath.SHARP, LensMath.sharpTo(Double.NaN, Double.NaN));
    }

    @Test void aDistantGiantComesIntoFocusThenSoftensAgainAsItPasses() {
        double distance = 640, target = LensMath.sharpTo(Double.NaN, distance);
        assertTrue(LensMath.soft(distance, LensMath.sharpTo(distance)) > 0);
        double focus = LensMath.refocus(LensMath.SHARP, target);
        assertTrue(focus > LensMath.SHARP && focus < distance);
        for (int i = 1; i < 6; i++) focus = LensMath.refocus(focus, target);
        assertEquals(0, LensMath.soft(distance, focus));
        double leaving = LensMath.refocus(focus, LensMath.SHARP);
        assertTrue(leaving < focus && leaving > LensMath.SHARP);
        for (int i = 0; i < 20; i++) leaving = LensMath.refocus(leaving, LensMath.SHARP);
        assertEquals(1, LensMath.soft(distance, leaving));
    }

    @Test void theFocusSettlesWithoutOvershooting() {
        double focus = LensMath.SHARP;
        for (int tick = 0; tick < 40; tick++) {
            double next = LensMath.refocus(focus, 192);
            assertTrue(next >= focus && next <= 192);
            focus = next;
        }
        assertEquals(192, focus, 0.01);
    }
}
