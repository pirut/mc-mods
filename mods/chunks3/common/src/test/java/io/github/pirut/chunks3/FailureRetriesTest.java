package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Failed cubes back off (Earth Platform #309): missing data from 5 s to 60 s, anything else from 30 s to 5 min. */
class FailureRetriesTest {
    private static final long A = CubeKey.pack(1, 2, 3), B = CubeKey.pack(-4, 5, 6);

    /** The generator's missingData, as the engine passes it: here, any IllegalStateException is missing data. */
    private static FailureRetries retries(int max) { return new FailureRetries(failure -> failure instanceof IllegalStateException, max); }

    @Test void missingDataBacksOffFromFiveSecondsToAMinute() {
        FailureRetries retries = retries(16);
        int tick = 1000;
        int[] expected = {100, 200, 400, 800, 1200, 1200, 1200};
        for (int attempt = 1; attempt <= expected.length; attempt++) {
            FailureRetries.RetryState state = retries.recordFailure(A, tick, new IllegalStateException("tile server down"));
            assertEquals(attempt, state.attempts());
            assertFalse(state.deterministic());
            assertEquals(tick + expected[attempt - 1], state.nextRetryTick(), "attempt " + attempt);
            assertTrue(retries.isBlocked(A, tick));
            assertTrue(retries.isBlocked(A, state.nextRetryTick() - 1));
            assertFalse(retries.isBlocked(A, state.nextRetryTick()), "free again once its wait is over");
            tick = state.nextRetryTick();
        }
    }

    @Test void otherFailuresBackOffFromThirtySecondsToFiveMinutes() {
        FailureRetries retries = retries(16);
        int[] expected = {600, 2400, 6000, 6000};
        for (int attempt = 1; attempt <= expected.length; attempt++) {
            FailureRetries.RetryState state = retries.recordFailure(B, 0, new ArithmeticException("a bug"));
            assertTrue(state.deterministic());
            assertEquals(expected[attempt - 1], state.nextRetryTick(), "attempt " + attempt);
        }
        // Never permanent.
        assertFalse(retries.isBlocked(B, 6000));
    }

    @Test void aCubeMadeAtLastStartsOver() {
        FailureRetries retries = retries(16);
        retries.recordFailure(A, 0, new IllegalStateException());
        retries.recordFailure(A, 100, new IllegalStateException());
        retries.recordSuccess(A);
        assertNull(retries.state(A));
        assertFalse(retries.isBlocked(A, 101));
        assertEquals(1, retries.recordFailure(A, 200, new IllegalStateException()).attempts());
    }

    @Test void missingDataIsFoundAnywhereInTheCauseChain() {
        FailureRetries retries = retries(16);
        assertTrue(retries.isTransient(new RuntimeException("outer", new RuntimeException("middle", new IllegalStateException("root")))));
        assertFalse(retries.isTransient(new RuntimeException("outer", new ArithmeticException("root"))));
        assertFalse(retries.isTransient(null));
        // A cycle in the chain ends the walk.
        RuntimeException first = new RuntimeException("first"), second = new RuntimeException("second", first);
        first.initCause(second);
        assertFalse(retries.isTransient(first));
        assertSame(second, FailureRetries.rootCause(first));
        // A missingData test that throws counts as not missing data.
        FailureRetries broken = new FailureRetries(failure -> { throw new IllegalArgumentException(); }, 4);
        assertTrue(broken.recordFailure(A, 0, new IllegalStateException()).deterministic());
    }

    @Test void boundedOldestFirst() {
        FailureRetries retries = retries(2);
        long c = CubeKey.pack(9, 9, 9);
        retries.recordFailure(A, 0, null);
        retries.recordFailure(B, 0, null);
        retries.isBlocked(A, 1); // A is touched, so B is now the oldest
        retries.recordFailure(c, 0, null);
        assertEquals(2, retries.size());
        assertNull(retries.state(B));
        assertTrue(retries.state(A) != null && retries.state(c) != null);
    }

    @Test void logsEachKindOfFailureAtMostEveryTenSeconds() {
        FailureRetries retries = retries(16);
        RuntimeException one = new IllegalStateException("one"), other = new ArithmeticException("other");
        assertTrue(retries.shouldLog(0, one));
        assertFalse(retries.shouldLog(199, one));
        assertTrue(retries.shouldLog(0, other), "another kind logs at once");
        assertTrue(retries.shouldLog(200, one));
    }
}
