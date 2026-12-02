package io.github.pirut.bloodfeud.feud.strategy;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-07: feelings stay in bounds, fade steadily without events, and each event applies its documented delta. */
class RelationBoundsTest {
    @Test
    void feelingsStayInBounds() {
        Random r = new Random(3);
        Tie t = new Tie();
        Tie.Event[] events = Tie.Event.values();
        for (int i = 0; i < 10_000; i++) {
            if (r.nextInt(4) == 0) t.decay(r.nextDouble() * 0.2);
            else t.apply(events[r.nextInt(events.length)]);
            assertTrue(t.grudge >= 0 && t.grudge <= Tie.MAX_GRUDGE, "grudge " + t.grudge);
            assertTrue(t.trust >= 0 && t.trust <= 1, "trust " + t.trust);
            assertTrue(t.fear >= 0 && t.fear <= 1, "fear " + t.fear);
        }
    }

    @Test
    void feelingsFadeSteadilyWithoutEvents() {
        Tie t = new Tie();
        t.grudge = 1.7;
        t.trust = 0.8;
        t.fear = 0.6;
        double g = t.grudge, tr = t.trust, f = t.fear;
        for (int i = 0; i < 200; i++) {
            t.decay(0.03);
            assertTrue(t.grudge < g || g == 0);
            assertTrue(t.trust < tr || tr == 0);
            assertTrue(t.fear < f || f == 0);
            assertEquals(g * 0.97, t.grudge, 1e-12);
            g = t.grudge;
            tr = t.trust;
            f = t.fear;
        }
    }

    @Test
    void eachEventAppliesItsDelta() {
        for (Tie.Event e : Tie.Event.values()) {
            Tie t = new Tie();
            t.grudge = 0.5;
            t.trust = 0.4;
            t.fear = 0.3;
            t.apply(e);
            assertEquals(clamp((0.5 + e.grudgeAdd) * e.grudgeTimes, Tie.MAX_GRUDGE), t.grudge, 1e-12, e + " grudge");
            assertEquals(clamp((0.4 + e.trustAdd) * e.trustTimes, 1), t.trust, 1e-12, e + " trust");
            assertEquals(clamp((0.3 + e.fearAdd) * e.fearTimes, 1), t.fear, 1e-12, e + " fear");
        }
        // and the documented table itself, for the ones the strategic layer leans on most
        assertEquals(0.5, Tie.Event.BEATEN_BY.grudgeAdd);
        assertEquals(0.3, Tie.Event.PACT_SWORN.trustAdd);
        assertEquals(0.0, Tie.Event.BETRAYED.trustTimes);
    }

    private static double clamp(double v, double max) {
        return Math.max(0, Math.min(max, v));
    }
}
