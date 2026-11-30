package io.github.pirut.chunks3.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The world's storage, so far terrain can open a template manager of its own (see {@code FarStructures}). */
@Mixin(MinecraftServer.class)
public interface ServerStorageAccess {
    @Accessor("storageSource") LevelStorageSource.LevelStorageAccess chunks3$storageSource();
}
