package io.github.pirut.axismundi;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AxisRulesTest {
    /** The heights every band rule is checked at: Nether, lower transition, Overworld, upper transition, End. */
    static final int[] SAMPLE_YS = {-350, -150, 64, 480, 700};

    @Test
    void rulesBySampleHeight() {
        boolean[] ultrawarm = {true, false, false, false, false};
        boolean[] beds = {false, true, true, true, false};
        boolean[] anchors = {true, false, false, false, false};
        boolean[] weather = {false, false, true, false, false};
        boolean[] piglinSafe = {true, false, false, false, false};
        boolean[] netherLight = {true, false, false, false, false};
        boolean[] phantoms = {false, false, true, true, false};
        for (int i = 0; i < SAMPLE_YS.length; i++) {
            int y = SAMPLE_YS[i];
            assertEquals(ultrawarm[i], AxisRules.ultrawarm(y), "ultrawarm y=" + y);
            assertEquals(beds[i], AxisBands.bedsWork(y), "beds y=" + y);
            assertEquals(anchors[i], AxisBands.respawnAnchorsWork(y), "anchors y=" + y);
            assertEquals(weather[i], AxisBands.hasWeather(y), "weather y=" + y);
            assertEquals(piglinSafe[i], AxisRules.piglinSafe(y), "piglinSafe y=" + y);
            assertEquals(netherLight[i], AxisRules.netherSpawnLight(y), "netherSpawnLight y=" + y);
            assertEquals(phantoms[i], AxisRules.phantomsSpawn(y), "phantoms y=" + y);
        }
    }

    @Test
    void rulesFlipExactlyAtBandEdges() {
        assertTrue(AxisRules.ultrawarm(-273));
        assertFalse(AxisRules.ultrawarm(-272));
        assertTrue(AxisRules.piglinSafe(-273));
        assertFalse(AxisRules.piglinSafe(-272));
        assertFalse(AxisRules.phantomsSpawn(-65));
        assertTrue(AxisRules.phantomsSpawn(-64));
        assertTrue(AxisRules.phantomsSpawn(639));
        assertFalse(AxisRules.phantomsSpawn(640));
        assertFalse(AxisRules.phantomsSpawn(630, 655), "a phantom above a player near the End floor would land in the End");
        assertTrue(AxisRules.phantomsSpawn(64, 90));
    }

    @Test
    void fluidContextDefaultsToOverworldAndRestoresInFinally() {
        assertEquals(AxisRules.FluidContext.NONE, AxisRules.FluidContext.current());
        assertFalse(AxisRules.FluidContext.ultrawarm(), "no context means Overworld lava");

        int inner = AxisRules.withFluidY(-350, () -> {
            assertTrue(AxisRules.FluidContext.ultrawarm());
            // Nesting restores the outer value.
            int nested = AxisRules.withFluidY(64, () -> AxisRules.FluidContext.ultrawarm() ? 1 : 0);
            assertEquals(0, nested);
            assertTrue(AxisRules.FluidContext.ultrawarm(), "outer context restored after nested call");
            return AxisRules.FluidContext.current();
        });
        assertEquals(-350, inner);
        assertEquals(AxisRules.FluidContext.NONE, AxisRules.FluidContext.current());

        assertThrows(IllegalStateException.class, () -> AxisRules.runWithFluidY(-350, () -> {
            throw new IllegalStateException("boom");
        }));
        assertEquals(AxisRules.FluidContext.NONE, AxisRules.FluidContext.current(), "restored after a throw");
    }

    @Test
    void fluidContextIsPerThread() throws Exception {
        AtomicInteger seen = new AtomicInteger(0);
        AxisRules.runWithFluidY(-350, () -> {
            Thread t = new Thread(() -> seen.set(AxisRules.FluidContext.current()));
            t.start();
            try {
                t.join();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        assertEquals(AxisRules.FluidContext.NONE, seen.get());
    }
}
