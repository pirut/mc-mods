package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FarUploadBudgetTest {
    private static final long MS = 1_000_000L, KB = 1024;
    private long now;

    /** A finished mesh: its bytes (0 for one thrown away, failed or empty) and how long taking it costs. */
    private record Result(String name, long bytes, long cost) {}

    /** One frame's uploads under a budget from {@code now}, on the fake clock; the names taken, in order. */
    private List<String> frame(ArrayDeque<Result> queue, long nanos, long bytes) {
        List<String> taken = new ArrayList<>();
        FarUploadBudget.drain(queue, new FarUploadBudget(now, nanos, bytes), () -> now, Result::bytes, result -> {
            taken.add(result.name());
            now += result.cost();
        });
        return taken;
    }

    @Test void signaledReleasesYieldAndNeverRunTwice() {
        long[] now = {0};
        var tasks = java.util.List.<Runnable>of(() -> now[0]++, () -> now[0]++, () -> now[0]++);
        int next = FarUploadBudget.release(tasks, 0, 2, () -> now[0]);
        assertEquals(2, next);
        assertEquals(3, FarUploadBudget.release(tasks, next, 4, () -> now[0]));
        assertEquals(3, now[0]);
    }

    @Test void theFirstUploadAlwaysGoesHoweverBigOrLate() {
        FarUploadBudget budget = new FarUploadBudget(0, 3 * MS, 2048 * KB);
        assertTrue(budget.mayStart(50 * MS, 64 * 1024 * KB));
        budget.spend(64 * 1024 * KB);
        assertFalse(budget.mayStart(50 * MS, 1));
        assertFalse(budget.mayStart(50 * MS, 0));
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
        ArrayDeque<Result> queue = new ArrayDeque<>();
        for (int i = 0; i < 100; i++) queue.add(new Result("u" + i, KB, MS / 4));
        // Each takes a quarter of a millisecond: twelve start inside three, the thirteenth would start at the deadline.
        assertEquals(12, frame(queue, 3 * MS, 2048 * KB).size());
        assertEquals(88, queue.size());
    }

    @Test void smallResultsAreNoLongerHeldToEightAFrame() {
        ArrayDeque<Result> queue = new ArrayDeque<>();
        for (int i = 0; i < 1000; i++) queue.add(new Result("u" + i, 4 * KB, 1_000));
        assertEquals(512, frame(queue, 3 * MS, 2048 * KB).size(), "stopped by bytes, not a count");
    }

    @Test void aBacklogOfThrownAwayAndEmptyResultsIsHeldToTheDeadlineToo() {
        ArrayDeque<Result> queue = new ArrayDeque<>();
        // After a zoom or an eviction: a thousand results for columns gone or sent again, and empty meshes, each 50 us.
        for (int i = 0; i < 1000; i++) queue.add(new Result("stale" + i, 0, 50_000));
        List<String> taken = frame(queue, 3 * MS, 2048 * KB);
        assertEquals(60, taken.size());
        // Another frame, another share; nothing is lost.
        int total = taken.size();
        while (!queue.isEmpty()) {
            now += 16 * MS;
            int n = frame(queue, 3 * MS, 2048 * KB).size();
            assertTrue(n > 0, "every frame makes progress");
            total += n;
        }
        assertEquals(1000, total);
    }

    @Test void theFirstResultGoesEvenWhenTheFrameStartsLate() {
        ArrayDeque<Result> queue = new ArrayDeque<>();
        queue.add(new Result("stale", 0, 0));
        queue.add(new Result("stale2", 0, 0));
        List<String> taken = new ArrayList<>();
        FarUploadBudget.drain(queue, new FarUploadBudget(0, 3 * MS, 2048 * KB), () -> 10 * MS, Result::bytes, result -> taken.add(result.name()));
        assertEquals(List.of("stale"), taken);
    }

    @Test void aRealMeshBehindAStaleBacklogGoesWithinAFrameOrTwo() {
        ArrayDeque<Result> queue = new ArrayDeque<>();
        // Stale ones that take the whole share, then a real mesh: it still goes this frame, the first upload with bytes.
        for (int i = 0; i < 5; i++) queue.add(new Result("stale" + i, 0, MS));
        queue.add(new Result("real", 512 * KB, MS));
        queue.add(new Result("real2", KB, MS));
        List<String> taken = frame(queue, 3 * MS, 2048 * KB);
        assertEquals(List.of("stale0", "stale1", "stale2"), taken);
        // Next frame: the two stale ones left go within the share; then the real one, then the deadline.
        now += 16 * MS;
        assertEquals(List.of("stale3", "stale4", "real"), frame(queue, 3 * MS, 2048 * KB));
        now += 16 * MS;
        assertEquals(List.of("real2"), frame(queue, 3 * MS, 2048 * KB));
    }

    @Test void aRealUploadPastTheDeadlineStillGoesIfNoneHasYet() {
        FarUploadBudget budget = new FarUploadBudget(0, 3 * MS, 2048 * KB);
        budget.spend(0);
        budget.spend(0);
        // The share is spent on thrown-away results: another of those waits, but the frame's first real upload goes.
        assertFalse(budget.mayStart(4 * MS, 0));
        assertTrue(budget.mayStart(4 * MS, KB));
        budget.spend(KB);
        assertFalse(budget.mayStart(4 * MS, KB));
    }

    @Test void aFlawlessFrameTakesEverything() {
        ArrayDeque<Result> queue = new ArrayDeque<>();
        for (int i = 0; i < 50; i++) queue.add(new Result("u" + i, 64 * 1024 * KB, 10 * MS));
        assertEquals(50, FarUploadBudget.drain(queue, null, () -> now, Result::bytes, result -> now += result.cost()));
    }
}
