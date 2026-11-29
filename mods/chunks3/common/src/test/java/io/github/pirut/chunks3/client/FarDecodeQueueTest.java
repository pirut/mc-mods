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
        queue.offer(1, "stand-in 1", true);
        queue.offer(2, "column 2", false);
        // The real column replaces its stand-in where the stand-in stood; a second copy of column 2 replaces the first.
        assertTrue(queue.offer(1, "column 1", false));
        assertTrue(queue.offer(2, "column 2 again", false));
        // A stand-in never takes the place of a real column.
        assertFalse(queue.offer(1, "late stand-in 1", true));
        assertEquals(2, queue.size());
        assertEquals(List.of("column 1", "column 2 again"), drain(queue, Long.MAX_VALUE, 0));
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
