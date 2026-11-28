package io.github.pirut.axismundi.mixin;

import javax.annotation.Nullable;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTaskPriorityQueueSorter;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.util.thread.ProcessorHandle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Exposes {@code ChunkMap} internals uniformly on NeoForge and Fabric. */
@Mixin(ChunkMap.class)
public interface ChunkMapInvoker {
    @Nullable
    @Invoker("getVisibleChunkIfPresent")
    ChunkHolder axismundi$getVisibleChunkIfPresent(long chunkPos);

    @Accessor("mainThreadExecutor")
    BlockableEventLoop<Runnable> axismundi$mainThreadExecutor();

    @Accessor("worldgenMailbox")
    ProcessorHandle<ChunkTaskPriorityQueueSorter.Message<Runnable>> axismundi$worldgenMailbox();
}
