package io.github.pirut.microcosm.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
