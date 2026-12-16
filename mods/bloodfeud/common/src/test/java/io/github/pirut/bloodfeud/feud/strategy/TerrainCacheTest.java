package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** AC-25 (engine side): the ground is read once per home and kept; an answer not ready yet is never kept. */
class TerrainCacheTest {
    @Test
    void groundIsReadOncePerHome() {
        Feud f = StrategyTesting.strategic(1);
        AtomicInteger reads = new AtomicInteger();
        double[] rich = {2, 1, 2, 2, 1, 1, 0, 0};
        f.terrain = (d, x, z) -> {
            reads.incrementAndGet();
            return rich.clone();
        };
        Pack p = StrategyTesting.pack(f, Family.NETHER, 0, 0, 1, 5);
        for (int n = 1; n <= 10; n++) f.night(n * Feud.DAY, StrategyTesting.at(0, 0), StrategyTesting.PLACES);
        assertEquals(1, reads.get());
        assertArrayEquals(rich, f.yields(p));
        f.moveHome(p, 900, 900);
        f.yields(p);
        assertEquals(2, reads.get(), "a new home is read again");
    }

    @Test
    void notReadyIsAverageAndNotKept() {
        Feud f = StrategyTesting.strategic(1);
        AtomicInteger asks = new AtomicInteger();
        f.terrain = (d, x, z) -> asks.incrementAndGet() < 3 ? null : new double[]{0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0, 0};
        Pack p = StrategyTesting.pack(f, Family.NETHER, 0, 0, 1, 5);
        assertArrayEquals(Terrain.AVERAGE, f.yields(p));
        assertArrayEquals(Terrain.AVERAGE, f.yields(p));
        assertArrayEquals(new double[]{0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0, 0}, f.yields(p));
        assertEquals(3, asks.get());
    }
}
