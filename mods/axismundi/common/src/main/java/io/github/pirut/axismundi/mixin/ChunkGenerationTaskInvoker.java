package io.github.pirut.axismundi.mixin;

import net.minecraft.server.level.ChunkGenerationTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Exposes {@code ChunkGenerationTask.releaseClaim()} so stranded shutdown tasks can be abandoned cleanly (Y1). */
@Mixin(ChunkGenerationTask.class)
public interface ChunkGenerationTaskInvoker {
    @Invoker("releaseClaim")
    void axismundi$releaseClaim();
}
