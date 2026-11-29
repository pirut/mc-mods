package io.github.pirut.axismundi.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import java.util.Queue;
import javax.annotation.Nullable;
import net.minecraft.server.level.ChunkGenerationTask;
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

    @Accessor("updatingChunkMap")
    Long2ObjectLinkedOpenHashMap<ChunkHolder> axismundi$updatingChunkMap();

    @Accessor("visibleChunkMap")
    void axismundi$setVisibleChunkMap(Long2ObjectLinkedOpenHashMap<ChunkHolder> map);

    @Accessor("pendingUnloads")
    Long2ObjectLinkedOpenHashMap<ChunkHolder> axismundi$pendingUnloads();

    @Accessor("pendingGenerationTasks")
    List<ChunkGenerationTask> axismundi$pendingGenerationTasks();

    @Accessor("toDrop")
    LongSet axismundi$toDrop();

    @Accessor("unloadQueue")
    Queue<Runnable> axismundi$unloadQueue();
}
