package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class FarUploadBudgetTest {
    private static final long MS = 1_000_000L, KB = 1024;

    @Test void theFirstUploadAlwaysGoesHoweverBigOrLate() {
        FarUploadBudget budget = new FarUploadBudget(0, 3 * MS, 2048 * KB);
        assertTrue(budget.mayStart(50 * MS, 64 * 1024 * KB));
        budget.spend(64 * 1024 * KB);
        assertFalse(budget.mayStart(50 * MS, 1));
    }

    @Test void oneBigResultWaitsForTheNextFrameInsteadOfRunningPastTheDeadline() {
        FarUploadBudget budget = new FarUploadBudget(0, 3 * MS, 2048 * KB);
        budget.spend(300 * KB);
        assertTrue(budget.mayStart(MS, 1700 * KB));
        assertFalse(budget.mayStart(MS, 1800 * KB), "would pass the frame's bytes");
        // The next frame takes it first.
        FarUploadBudget next = new FarUploadBudget(16 * MS, 3 * MS, 2048 * KB);
        assertTrue(next.mayStart(16 * MS, 1800 * KB));
    }

    @Test void uploadsStopAtTheDeadline() {
        FarUploadBudget budget = new FarUploadBudget(100, 3 * MS, 2048 * KB);
        budget.spend(KB);
        long now = 100;
        int n = 1;
        // Each upload of a kilobyte takes a quarter of a millisecond on the fake clock.
        while (budget.mayStart(now, KB)) {
            budget.spend(KB);
            now += MS / 4;
            n++;
        }
        assertEquals(13, n);
        assertEquals(13 * KB, budget.spent());
    }

    @Test void smallResultsAreNoLongerHeldToEightAFrame() {
        FarUploadBudget budget = new FarUploadBudget(0, 3 * MS, 2048 * KB);
        int n = 0;
        while (n < 1000 && budget.mayStart(n * 1_000L, 4 * KB)) { budget.spend(4 * KB); n++; }
        assertEquals(512, n, "stopped by bytes, not a count");
    }
}
