package io.github.pirut.axismundi.mixin;

import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import net.minecraft.server.level.ChunkGenerationTask;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Exposes {@code GenerationChunkHolder} claim/future cleanup for stranded shutdown abandonment (Y1). */
@Mixin(GenerationChunkHolder.class)
public interface GenerationChunkHolderInvoker {
    @Accessor("task")
    AtomicReference<ChunkGenerationTask> axismundi$task();

    @Invoker("failAndClearPendingFuturesBetween")
    void axismundi$failAndClearPendingFuturesBetween(@Nullable ChunkStatus from, ChunkStatus to);
}
