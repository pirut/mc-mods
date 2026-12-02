package io.github.pirut.bloodfeud;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.strategy.Tuning;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC-20 and INV-3: by default the layer is on and decided locally, on the server; the engine alone plays the original. */
class ConfigDefaultsTest {
    @Test
    void defaults() {
        Config c = new Config();
        assertTrue(c.strategy);
        assertFalse(c.strategyAsync, "deciding off-thread must be asked for");
        Feud f = new Feud(new Random(1));
        assertNull(f.strategist, "the engine on its own plays the original feud");
        assertFalse(f.deferStrategy);
    }

    @Test
    void everyTuningNumberCanBeSetByName() {
        Tuning t = Tuning.defaults();
        for (String name : t.values().keySet()) assertTrue(t.set(name, 1), name);
        assertFalse(t.set("noSuchThing", 1));
        assertEquals(t.values(), t.copy().values());
    }
}
