package io.github.pirut.axismundi.mixin;

import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Exposes package-private/private source-level scheduling hooks uniformly on NeoForge and Fabric. */
@Mixin(ServerChunkCache.class)
public interface ServerChunkCacheAccessor {
    @Accessor("distanceManager")
    DistanceManager axismundi$distanceManager();

    @Invoker("runDistanceManagerUpdates")
    boolean axismundi$runDistanceManagerUpdates();
}
