package io.github.pirut.chunks3.client;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FarStreamPageTest {
    @Test void busyStoresWaitAcrossFramesAndOnlySignaledStoresReturn() {
        var ring = new FarStreamPage.StoreRing();
        assertEquals(0, ring.destination(1, false));
        assertEquals(-1, ring.published(1));
        assertEquals(0, ring.destination(1, false));
        assertEquals(-1, ring.published(1));
        assertEquals(1, ring.destination(2, false));
        assertEquals(0, ring.published(2));
        assertEquals(2, ring.destination(3, false));
        assertEquals(1, ring.published(3));
        assertEquals(-1, ring.destination(4, false));
        assertEquals(2, ring.destination(4, true));
        assertTrue(ring.orphan);
        assertEquals(-1, ring.published(4));
        ring.release(1);
        assertEquals(1, ring.destination(5, false));
        assertFalse(ring.orphan);
        assertEquals(2, ring.published(5));
    }

    @Test void switchingPagesPublishesAllSlicesAndPreservesUntouchedRanges() {
        List<Integer> snapshots = new ArrayList<>();
        FarStreamPage.Batch batch = new FarStreamPage.Batch(page -> snapshots.add(
                page.contents().order(ByteOrder.nativeOrder()).getInt(8)));
        try (var faces = new FarStreamPage(0, 32, name -> {}, Runnable::run); var water = new FarStreamPage(0, 64, name -> {}, Runnable::run)) {
            batch.touch(faces);
            faces.put(2, new int[] {71, 81}, 1, 1);
            batch.touch(faces);
            faces.put(0, new int[] {11}, 0, 1);
            assertEquals(32, batch.takeBytes());
            batch.touch(water);
            ByteBuffer source = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
            source.putInt(4, 51).position(4);
            water.put(8, source);
            assertEquals(4, source.position());
            assertEquals(List.of(81), snapshots);
            batch.touch(faces);
            faces.put(1, new int[] {21}, 0, 1);
            assertEquals(96, batch.takeBytes());
            assertTrue(batch.flush());
            assertFalse(batch.flush());
            assertEquals(List.of(81, 51, 81), snapshots);
            assertEquals(0, batch.takeBytes());
        }
    }
}
