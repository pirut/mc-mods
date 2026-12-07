package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A worker's result for a cube loadNow loaded meanwhile never overwrites the live cube, nor lets a newer one in first (S6). */
class PendingCubesTest {
    private static final long CUBE = CubeKey.pack(2, 40, -3);

    @Test void aStaleResultIsDroppedAndHoldsItsPlace() {
        PendingCubes pending = new PendingCubes();
        assertTrue(pending.add(CUBE), "a worker is asked for the cube");
        // loadNow loads it meanwhile; it is settled, saved and unloaded.
        pending.supersede(CUBE);
        assertFalse(pending.add(CUBE), "no newer request while the stale one is out, so none can finish first");
        assertFalse(pending.result(CUBE), "the stale result is dropped");
        assertTrue(pending.add(CUBE), "then the cube can be asked for again");
        assertTrue(pending.result(CUBE), "and that result is adopted");
        assertTrue(pending.isEmpty());
    }

    @Test void aDroppedRequestClearsItsMark() {
        PendingCubes pending = new PendingCubes();
        pending.add(CUBE);
        pending.supersede(CUBE);
        pending.dropped(CUBE);
        pending.add(CUBE);
        assertTrue(pending.result(CUBE), "a fresh request is not taken for the stale one");
        pending.supersede(CUBE);
        assertTrue(pending.isEmpty(), "nothing to supersede without a request out");
        assertTrue(pending.add(CUBE) && pending.result(CUBE));
    }
}
