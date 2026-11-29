package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FarDecodeQueueTest {
    private static final long MS = 1_000_000L;
    private long now;

    /** Reads under a budget of {@code nanos}; each read takes {@code cost} on the fake clock. */
    private List<String> drain(FarDecodeQueue<String> queue, long nanos, long cost) {
        List<String> read = new ArrayList<>();
        queue.drain(new CubeWorkBudget(now, nanos, Integer.MAX_VALUE), () -> now, payload -> { read.add(payload); now += cost; });
        return read;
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

    @Test void standInsWaitWhileRealColumnsUseTheWholeShare() {
        FarDecodeQueue<String> queue = new FarDecodeQueue<>();
        queue.offer(1, "stand-in", true);
        for (int i = 2; i < 100; i++) queue.offer(i, "c" + i, false);
        List<String> read = drain(queue, 4 * MS, MS);
        assertEquals(4, read.size());
        assertFalse(read.contains("stand-in"));
        // Nothing dropped: every one is read in the end, the stand-in last.
        List<String> all = new java.util.ArrayList<>(read);
        while (queue.size() > 0) all.addAll(drain(queue, 4 * MS, MS));
        assertEquals(99, all.size());
        assertEquals("stand-in", all.get(98));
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
