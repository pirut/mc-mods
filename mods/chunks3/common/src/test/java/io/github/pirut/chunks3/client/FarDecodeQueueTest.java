package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FarDecodeQueueTest {
    private static final long MS = 1_000_000L;
    private long now;

    /** Reads under a budget of {@code nanos}, a quarter of it the stand-ins', as FarRenderer does; each read takes {@code cost} on the fake clock. */
    private List<String> drain(FarDecodeQueue<String> queue, long nanos, long cost) {
        List<String> read = new ArrayList<>();
        queue.drain(now, nanos, nanos / 4, () -> now, payload -> { read.add(payload); now += cost; });
        return read;
    }

    @Test void dispatchYieldsBetweenJobsAndResumesWithTheOtherLane() {
        var queue = new FarDecodeQueue<Integer>();
        queue.offer(0, 10, false);
        queue.offer(1, 20, true);
        var starts = new java.util.ArrayList<Integer>();
        long[] clock = {0};
        queue.prepare(2, 1, () -> clock[0], job -> { starts.add(job); clock[0]++; });
        assertEquals(List.of(10), starts);
        queue.prepare(2, 2, () -> clock[0], job -> { starts.add(job); clock[0]++; });
        assertEquals(List.of(10, 20), starts);
    }

    @Test void unfinishedRealDoesNotBlockPreparedPreviewOrLoseItsPlace() {
        FarDecodeQueue<Integer> queue = new FarDecodeQueue<>();
        queue.offer(1, 1, false);
        queue.offer(2, 2, false);
        queue.offer(3, 3, true);
        List<Integer> prepared = new ArrayList<>(), installed = new ArrayList<>();
        queue.prepare(1, 4, () -> 0, prepared::add);
        assertEquals(List.of(1, 3), prepared);
        queue.drainReady(0, 4, 1, () -> 0, value -> value != 1, value -> { installed.add(value); return 1; });
        assertEquals(List.of(3), installed);
        assertTrue(queue.waitingReal(1));
        queue.drainReady(0, 4, 1, () -> now, value -> true, value -> {
            installed.add(value);
            now = 4;
            return 1;
        });
        assertEquals(List.of(3, 1), installed);
        assertTrue(queue.waitingReal(2));
    }

    @Test void expensiveWorkerDecodesLeaveOtherRealJobsQueuedAndReservePreviews() {
        FarDecodeQueue<Integer> queue = new FarDecodeQueue<>();
        queue.offer(1, 1, false);
        queue.offer(2, 2, false);
        queue.offer(3, 3, true);
        List<Integer> installed = new ArrayList<>();
        queue.drainReady(0, 4, 1, () -> 0, value -> true, value -> { installed.add(value); return 5; });
        assertEquals(List.of(1, 3), installed);
        assertTrue(queue.waitingReal(2));
    }

    @Test void writesStayWithinByteBudgetAndCoverEveryQuadOnce() {
        for (int stride : new int[]{16, 96, 128, 144}) {
            int remaining = 10001;
            while (remaining > 0) {
                int quads = UploadSlice.count(remaining, stride);
                assertTrue(quads > 0 && quads <= remaining);
                assertTrue((long) quads * stride <= UploadSlice.BYTES);
                remaining -= quads;
            }
            assertEquals(0, UploadSlice.count(0, stride));
        }
    }

    @Test void aTickReadsWhileItsShareLastsAndTheRestWait() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        for (int i = 0; i < 1000; i++) queue.offer(i, "s" + i, true);
        List<String> first = drain(queue, 4 * MS, MS / 10);
        assertEquals(40, first.size());
        assertEquals(960, queue.size());
        // Nothing is dropped: tick after tick, every one is read.
        int total = first.size();
        while (queue.size() > 0) total += drain(queue, 4 * MS, MS / 10).size();
        assertEquals(1000, total);
    }

    @Test void theFirstAlwaysGoesHoweverSlow() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(1, "big", false);
        queue.offer(2, "next", false);
        assertEquals(List.of("big"), drain(queue, 4 * MS, 30 * MS));
        assertEquals(List.of("next"), drain(queue, 4 * MS, MS));
    }

    @Test void theyAreReadInTheOrderTheyCame() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        long[] keys = {9, 3, 7, 1, 5};
        for (long key : keys) queue.offer(key, "k" + key, false);
        assertEquals(List.of("k9", "k3", "k7", "k1", "k5"), drain(queue, Long.MAX_VALUE, 0));
    }

    @Test void oneSentAgainTakesThePlaceOfTheOneWaiting() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(1, "column 1", false);
        queue.offer(2, "column 2", false);
        queue.offer(3, "stand-in 3", true);
        queue.offer(4, "stand-in 4", true);
        // A second copy takes the first one's place, where it stood.
        assertTrue(queue.offer(1, "column 1 again", false));
        assertTrue(queue.offer(3, "stand-in 3 again", true));
        // A stand-in never takes the place of a real column.
        assertFalse(queue.offer(2, "late stand-in 2", true));
        assertEquals(4, queue.size());
        assertEquals(List.of("column 1 again", "column 2", "stand-in 3 again", "stand-in 4"), drain(queue, Long.MAX_VALUE, 0));
    }

    @Test void realColumnsAreReadBeforeTheStandInsTheyCameBehind() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        // A zoom: a thousand stand-ins, then the real columns in the crosshair.
        for (int i = 0; i < 1000; i++) queue.offer(i, "s" + i, true);
        for (int i = 1000; i < 1010; i++) queue.offer(i, "c" + i, false);
        List<String> first = drain(queue, 4 * MS, MS / 10);
        assertEquals(40, first.size());
        for (int i = 0; i < 10; i++) assertEquals("c" + (1000 + i), first.get(i));
        assertEquals("s0", first.get(10));
        assertEquals(970, queue.size());
    }

    @Test void aRealColumnTakesItsStandInOutOfTheQueue() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(1, "stand-in 1", true);
        queue.offer(2, "stand-in 2", true);
        queue.offer(1, "column 1", false);
        assertEquals(2, queue.size());
        // Read once, as the real column; its stand-in is gone, not read after it.
        assertEquals(List.of("column 1", "stand-in 2"), drain(queue, Long.MAX_VALUE, 0));
    }

    @Test void whatIsDroppedIsNeverReadAndTheRestKeepsItsPlace() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        for (int i = 0; i < 10; i++) queue.offer(i, "c" + i, false);
        for (int i = 10; i < 20; i++) queue.offer(i, "s" + i, true);
        queue.prepare(8, Long.MAX_VALUE, () -> now, job -> {});
        List<String> gone = new ArrayList<>();
        queue.drop(key -> key % 2 == 0, (key, preview) -> gone.add((preview ? "s" : "c") + key));
        assertEquals(List.of("c0", "c2", "c4", "c6", "c8", "s10", "s12", "s14", "s16", "s18"), gone);
        assertEquals(5, queue.waiting(false));
        assertEquals(5, queue.waiting(true));
        // Four of each lane's first eight are left, and only those are looked at.
        List<String> read = new ArrayList<>();
        queue.drainReady(0, MS, MS / 4, () -> now, job -> true, job -> { read.add(job); return 1; });
        assertEquals(List.of("c1", "c3", "c5", "c7", "s11", "s13", "s15", "s17"), read);
    }

    @Test void onlyARealColumnWaitingCountsAsOnItsWay() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(1, "stand-in 1", true);
        queue.offer(2, "column 2", false);
        assertTrue(queue.contains(1));
        assertFalse(queue.waitingReal(1));
        assertTrue(queue.contains(2));
        assertTrue(queue.waitingReal(2));
        assertFalse(queue.contains(3) || queue.waitingReal(3));
    }

    @Test void standInsGetAShareWhileRealColumnsWait() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(1, "stand-in", true);
        for (int i = 2; i < 100; i++) queue.offer(i, "c" + i, false);
        // Three milliseconds of real columns first, then the stand-in in the last one.
        assertEquals(List.of("c2", "c3", "c4", "stand-in"), drain(queue, 4 * MS, MS));
        // Nothing dropped: every one is read in the end.
        int total = 4;
        while (queue.size() > 0) total += drain(queue, 4 * MS, MS).size();
        assertEquals(99, total);
    }

    @Test void standInsKeepComingWhileTheRealLaneStaysFull() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        for (int i = 0; i < 300; i++) queue.offer(i, "s" + i, true);
        long next = 1000;
        int standIns = 0, reals = 0;
        for (int tick = 0; tick < 20; tick++) {
            // A long fill: more real columns come every tick than a tick reads.
            for (int i = 0; i < 40; i++, next++) queue.offer(next, "c" + next, false);
            List<String> read = drain(queue, 4 * MS, MS / 10);
            long these = read.stream().filter(name -> name.startsWith("s")).count();
            assertTrue(these >= 1, "tick " + tick + " read no stand-in");
            assertEquals("c", read.get(0).substring(0, 1), "real columns still first");
            standIns += (int) these;
            reals += read.size() - (int) these;
        }
        // A quarter of each tick is the stand-ins': 10 of its 40 reads.
        assertEquals(200, standIns);
        assertEquals(600, reals);
    }

    @Test void aSlowStandInStillGoesOnceAtLeast() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(1, "c1", false);
        queue.offer(2, "s2", true);
        queue.offer(3, "s3", true);
        // The real column alone runs past the whole share: a stand-in still goes, but only one.
        assertEquals(List.of("c1", "s2"), drain(queue, 4 * MS, 10 * MS));
    }

    @Test void aRealReadPastTheDeadlineLeavesTheStandInsOnlyTheirOne() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(0, "c0", false);
        for (int i = 1; i <= 10; i++) queue.offer(i, "s" + i, true);
        // One 10 ms real read, then stand-ins of a tenth of a millisecond: one stand-in, not a millisecond more of them.
        List<String> read = new ArrayList<>();
        queue.drain(now, 4 * MS, MS, () -> now, payload -> { read.add(payload); now += payload.startsWith("c") ? 10 * MS : MS / 10; });
        assertEquals(List.of("c0", "s1"), read);
        assertEquals(10_100_000L, now);
    }

    @Test void standInsGetAboutAMillisecondBesideABusyRealLane() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        for (int i = 0; i < 100; i++) queue.offer(i, "c" + i, false);
        for (int i = 100; i < 200; i++) queue.offer(i, "s" + i, true);
        List<String> read = drain(queue, 4 * MS, MS / 10);
        // The real lane stops a millisecond before the deadline; the stand-ins read up to it.
        assertEquals(30, read.stream().filter(name -> name.startsWith("c")).count());
        assertEquals(10, read.stream().filter(name -> name.startsWith("s")).count());
        assertEquals(4 * MS, now);
    }

    @Test void aKeyCountsAsWaitingUntilItIsRead() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(1, "a", false);
        queue.offer(2, "b", false);
        assertTrue(queue.contains(1) && queue.contains(2));
        drain(queue, 1, 5);
        assertFalse(queue.contains(1));
        assertTrue(queue.contains(2));
    }

    @Test void thePeakIsTheMostThatWaitedSinceItWasLastRead() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        for (int i = 0; i < 10; i++) queue.offer(i, "x", true);
        drain(queue, Long.MAX_VALUE, 0);
        assertEquals(10, queue.takePeak());
        assertEquals(0, queue.takePeak());
    }
}
