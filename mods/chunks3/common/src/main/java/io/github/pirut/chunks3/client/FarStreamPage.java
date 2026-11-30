package io.github.pirut.chunks3.client;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import javax.annotation.Nullable;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.system.MemoryUtil;

/** CPU backing for small Apple GL mesh pages. Replace the store so an earlier draw can
 * finish reading its own version. Oversized private meshes use fenced, sliced maps. */
final class FarStreamPage implements AutoCloseable {
    private final int buffer;
    private final ByteBuffer bytes;
    private final IntBuffer ints;

    FarStreamPage(int buffer, int capacity) {
        this.buffer = buffer;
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

    void publish() {
        GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, buffer);
        try { GL15C.glBufferData(GL31C.GL_COPY_WRITE_BUFFER, bytes, GL15C.GL_STREAM_DRAW); }
        finally { GL15C.glBindBuffer(GL31C.GL_COPY_WRITE_BUFFER, 0); }
    }

    @Override public void close() { MemoryUtil.memFree(bytes); }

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
