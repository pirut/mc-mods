package io.github.pirut.chunks3.client;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javax.annotation.Nullable;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.system.MemoryUtil;

/** CPU backing for small Apple GL mesh pages. Replace the store so an earlier draw can
 * finish reading its own version. Oversized private meshes use fenced, sliced maps. */
final class FarStreamPage implements AutoCloseable {
    private final StoreRing ring = new StoreRing();
    private final int[] buffers = new int[StoreRing.COUNT];
    private final IntConsumer attach;
    private final Consumer<Runnable> retire;
    private long frame;
    private final ByteBuffer bytes;
    private final IntBuffer ints;

    FarStreamPage(int buffer, int capacity, IntConsumer attach, Consumer<Runnable> retire) {
        buffers[0] = buffer;
        this.attach = attach;
        this.retire = retire;
        bytes = MemoryUtil.memCalloc(capacity);
        ints = bytes.asIntBuffer();
    }

    void put(int byteOffset, ByteBuffer source) {
        bytes.put(byteOffset, source, source.position(), source.remaining());
    }

    void put(int intOffset, int[] source, int offset, int count) {
        ints.put(intOffset, source, offset, count);
    }

    ByteBuffer contents() { return bytes.asReadOnlyBuffer(); }

    boolean writable(long frame, boolean flawless) {
        this.frame = frame;
        return ring.destination(frame, flawless) >= 0;
    }

    void publish() {
        int slot = ring.pending;
        boolean fresh = buffers[slot] == 0;
        if (fresh) buffers[slot] = GL15C.glGenBuffers();
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, buffers[slot]);
        try {
            if (fresh || ring.orphan) GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, bytes, GL15C.GL_STREAM_DRAW);
            else GL15C.glBufferSubData(GL31C.GL_COPY_WRITE_BUFFER, 0, bytes);
        } finally { GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0); }
        if (slot != ring.current) attach.accept(buffers[slot]);
        int previous = ring.published(frame);
        if (previous >= 0) retire.accept(() -> ring.release(previous));
    }

    @Override public void close() {
        // The owning texture buffer or vertex array deletes its current buffer.
        for (int i = 0; i < buffers.length; i++)
            if (i != ring.current && buffers[i] != 0) GL15C.glDeleteBuffers(buffers[i]);
        MemoryUtil.memFree(bytes);
    }

    /** A rendered store cannot be updated until its fence signals. Repeated publications
     * before the next draw share one store. When every spare is busy, the source stays
     * queued for the next frame. Only an explicitly flawless drain may orphan in place. */
    static final class StoreRing {
        static final int COUNT = 3;
        private final boolean[] busy = new boolean[COUNT];
        private long publishedFrame = Long.MIN_VALUE;
        int current, pending = -1;
        boolean orphan;

        int destination(long frame, boolean flawless) {
            if (pending >= 0) return pending;
            if (publishedFrame == Long.MIN_VALUE || frame == publishedFrame) return pending = current;
            for (int i = 1; i < COUNT; i++) {
                int slot = (current + i) % COUNT;
                if (!busy[slot]) return pending = slot;
            }
            if (flawless) {
                orphan = true;
                pending = current;
            }
            return pending;
        }

        int published(long frame) {
            int previous = current;
            current = pending;
            pending = -1;
            publishedFrame = frame;
            orphan = false;
            if (previous == current) return -1;
            busy[previous] = true;
            return previous;
        }

        void release(int slot) { busy[slot] = false; }
    }

    /** At most one pending publication at the end of admission, even if water and
     * faces alternate. Charge the full replacement when its first slice is written. */
    static final class Batch {
        @Nullable private FarStreamPage pending;
        private long admitted;
        private final java.util.function.Consumer<FarStreamPage> publish;

        Batch(java.util.function.Consumer<FarStreamPage> publish) { this.publish = publish; }

        void touch(FarStreamPage page) {
            if (page == pending) return;
            flush();
            pending = page;
            admitted += page.bytes.capacity();
        }

        long takeBytes() {
            long result = admitted;
            admitted = 0;
            return result;
        }

        boolean flush() {
            if (pending == null) return false;
            publish.accept(pending);
            pending = null;
            return true;
        }
    }
}
