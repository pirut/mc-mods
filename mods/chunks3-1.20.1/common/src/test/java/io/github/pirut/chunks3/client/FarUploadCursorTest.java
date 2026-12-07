package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FarUploadCursorTest {
    static final class FakeGpu extends FarUploadCursor<String> {
        final FarArenaRanges arena = new FarArenaRanges(1);
        final List<String> writes = new ArrayList<>();
        boolean signaled;
        final FarUploadFences fences = new FarUploadFences() {
            @Override long insert() { return 1; }
            @Override boolean ready(long sync) { return signaled; }
            @Override void delete(long sync) { assertTrue(signaled); }
        };
        FarArenaRanges.Allocation privateRange, retired;
        @Override void begin() { assertNull(privateRange); privateRange = arena.allocate(1); }
        @Override int units(int part) { return part == 0 ? UploadSlice.BYTES / 16 + 1 : part == 6 ? 1 : 0; }
        @Override int stride(int part) { return 16; }
        @Override void write(String owner, int part, int offset, int count) {
            assertNotNull(privateRange);
            writes.add(part + "/" + offset + "/" + count);
        }
        @Override void discard() { retired = privateRange; privateRange = null; fences.retire(() -> arena.release(retired)); }
    }

    @Test void completionWaitsForTheLastWallAcrossFrames() {
        FakeGpu gpu = new FakeGpu();
        assertEquals(UploadSlice.BYTES, gpu.advance(true, "column"));
        assertFalse(gpu.finished());
        assertEquals(16, gpu.advance(true, "column"));
        assertFalse(gpu.finished());
        assertEquals(16, gpu.advance(true, "column"));
        assertTrue(gpu.finished());
        int first = UploadSlice.BYTES / 16;
        assertEquals(List.of("0/0/" + first, "0/" + first + "/1", "6/0/1"), gpu.writes);
        assertNull(gpu.retired);
    }

    @Test void losingOwnerBetweenFramesRetiresWithoutWritingOrReusingItsRange() {
        FakeGpu gpu = new FakeGpu();
        gpu.advance(true, "old column");
        assertEquals(0, gpu.advance(false, null));
        assertTrue(gpu.finished());
        assertEquals(1, gpu.writes.size());
        assertNull(gpu.privateRange);
        assertNull(gpu.arena.allocate(1));
        gpu.fences.reclaim(Long.MAX_VALUE); // Insert the fence.
        gpu.fences.reclaim(Long.MAX_VALUE); // Poll while the GPU still uses the range.
        assertNull(gpu.arena.allocate(1));
        gpu.signaled = true;
        gpu.fences.reclaim(Long.MAX_VALUE);
        assertNotNull(gpu.arena.allocate(1));
    }
}
