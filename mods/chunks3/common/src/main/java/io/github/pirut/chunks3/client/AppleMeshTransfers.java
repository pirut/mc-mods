package io.github.pirut.chunks3.client;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.util.NamedThreads;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.annotation.Nullable;
import org.lwjgl.opengl.CGL;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.system.MemoryStack;

/** Writes private mesh ranges from a shared, drawable-less CGL context. The worker never
 * maps a buffer that the draw context can bind. Rendering still owns all allocation and VAOs.
 * A batch owns its source data until its writes complete on the GPU. */
final class AppleMeshTransfers implements AutoCloseable {
    private final ExecutorService worker = Executors.newSingleThreadExecutor(NamedThreads.numbered("Far GL transfers", Thread.NORM_PRIORITY));
    private final ArrayDeque<CompletableFuture<Void>> submitted = new ArrayDeque<>();
    private ArrayList<Runnable> commands = new ArrayList<>();
    private CompletableFuture<Void> completion = new CompletableFuture<>();
    private final long context;
    private boolean newBuffer, fallback;
    private volatile boolean broken;

    /** A mesh can span frames. One failed slice prevents the entire mesh from being published,
     * even if its remaining slices succeed. The same batch needs only one receipt. */
    static final class Receipt {
        private CompletableFuture<Void> all, last;
        private boolean failed;

        void record(CompletableFuture<Void> batch) {
            if (batch == last) return;
            last = batch;
            if (all == null || all.isDone()) {
                if (all != null) failed |= all.isCompletedExceptionally();
                all = batch;
            } else all = CompletableFuture.allOf(all, batch);
        }

        boolean ready() { return all == null || all.isDone(); }

        boolean failed() { return failed || all != null && all.isCompletedExceptionally(); }
    }

    private AppleMeshTransfers(long context) { this.context = context; }

    @Nullable static AppleMeshTransfers open() {
        if (!Boolean.parseBoolean(System.getProperty("chunks3.far.appleTransferWorker", "true"))) return null;
        long share = CGL.CGLGetCurrentContext();
        if (share == 0) return null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var pointer = stack.mallocPointer(1);
            if (CGL.CGLCreateContext(CGL.CGLGetPixelFormat(share), share, pointer) != 0) return null;
            AppleMeshTransfers queue = new AppleMeshTransfers(pointer.get(0));
            try {
                CompletableFuture.runAsync(() -> {
                    if (CGL.CGLSetCurrentContext(queue.context) != 0) throw new IllegalStateException("Cannot activate transfer context");
                    GL.createCapabilities();
                }, queue.worker).join();
                return queue;
            } catch (RuntimeException failed) {
                queue.close();
                Cubic.LOGGER.warn("Far mesh transfers will use the render context", failed);
                return null;
            }
        }
    }

    /** The buffer name and backing store were created on the rendering context. */
    void createdBuffer() { newBuffer = true; }

    boolean hasRoom() {
        while (!submitted.isEmpty() && submitted.peek().isDone()) submitted.remove();
        if (broken) {
            if (!submitted.isEmpty()) return false;
            fallback = true;
        }
        return submitted.size() < 2;
    }

    CompletableFuture<Void> stage(Runnable write) {
        if (fallback) {
            write.run();
            return CompletableFuture.completedFuture(null);
        }
        commands.add(write);
        return completion;
    }

    boolean staged() { return !commands.isEmpty(); }

    void submit() {
        if (commands.isEmpty()) return;
        // Existing ranges have already passed the draw context's retirement fence. Only a
        // newly allocated store needs an additional cross-context creation dependency.
        long created = newBuffer ? GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0) : 0;
        boolean creationFailed = newBuffer && created == 0;
        if (created != 0) GL11C.glFlush();
        newBuffer = false;
        var batch = commands;
        var done = completion;
        commands = new ArrayList<>();
        completion = new CompletableFuture<>();
        if (creationFailed) {
            broken = true;
            done.completeExceptionally(new IllegalStateException("Unable to fence new far mesh storage"));
            Cubic.LOGGER.warn("Far mesh transfer fence unavailable; retrying in the render context");
            return;
        }
        submitted.add(done);
        worker.execute(() -> {
            try {
                if (created != 0) {
                    GL32C.glWaitSync(created, 0, GL32C.GL_TIMEOUT_IGNORED);
                    GL32C.glDeleteSync(created);
                }
                try { for (Runnable write : batch) write.run(); }
                finally { GL11C.glFinish(); }
                done.complete(null);
            } catch (Throwable failure) {
                broken = true;
                Cubic.LOGGER.error("Far mesh transfer batch failed; retrying in the render context", failure);
                done.completeExceptionally(failure);
            }
        });
    }

    /** Used only by flawless capture and teardown. Normal frames never wait for the worker. */
    void finish() {
        submit();
        for (var done : submitted) done.handle((ignored, failure) -> null).join();
        submitted.clear();
    }

    @Override public void close() {
        finish();
        try {
            CompletableFuture.runAsync(() -> {
                GL.setCapabilities(null);
                CGL.CGLSetCurrentContext(0);
            }, worker).join();
        } finally {
            worker.shutdown();
            CGL.CGLReleaseContext(context);
        }
    }
}
