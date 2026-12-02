package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.StrategyLab;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC-19 (for the off-thread engine; the remote engine of F7 is not built): if the decider fails or is late, the
 * server decides the same snapshot itself, with the same result, within the time limit and without losing state.
 */
class RunnerFallbackTest {
    static Feud.PendingStrategy job() {
        StrategyLab lab = StrategyLab.of(30, 2, 2, true, 1500, false);
        lab.feud().deferStrategy = true;
        lab.night();
        return lab.feud().pendingStrategy();
    }

    @Test
    void aFailingDeciderFallsBackToTheLocalOne() {
        Feud.PendingStrategy job = job();
        Strategist broken = (s, r) -> {
            throw new IllegalStateException("no service");
        };
        StrategyRunner runner = StrategyRunner.start(job, broken, new UtilityStrategist(), Runnable::run);
        List<Strategist.Decision> got = runner.result(1000);
        assertNotNull(runner.fellBack());
        assertEquals(job.decide(new UtilityStrategist()), got);
    }

    @Test
    void aLateDeciderFallsBackWithinTheLimit() {
        Feud.PendingStrategy job = job();
        Strategist slow = (s, r) -> {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return List.of();
        };
        StrategyRunner runner = StrategyRunner.start(job, slow, new UtilityStrategist(), r -> new Thread(r).start());
        long start = System.nanoTime();
        List<Strategist.Decision> got = runner.result(100);
        assertTrue(System.nanoTime() - start < 3_000_000_000L, "waited past the time limit");
        assertEquals("too slow", runner.fellBack());
        assertEquals(job.decide(new UtilityStrategist()), got);
    }

    @Test
    void aWorkingDeciderIsUsed() {
        Feud.PendingStrategy job = job();
        StrategyRunner runner = StrategyRunner.start(job, new UtilityStrategist());
        List<Strategist.Decision> got = runner.result(5000);
        assertNull(runner.fellBack());
        assertEquals(job.decide(new UtilityStrategist()), got);
        assertEquals(new UtilityStrategist().decide(job.snapshot(), new Random(job.seed())), got);
    }
}
