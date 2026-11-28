package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hidden vanilla source levels ({@code minecraft:overworld}, {@code minecraft:the_nether},
 * {@code minecraft:the_end}) are purely ephemeral worldgen sources; generated cubes are saved by
 * Chunks3 inside {@code axismundi:world}. Skipping {@code ProtoChunk} serialization on hidden
 * source levels avoids server-thread {@code ChunkSerializer.write} stalls during streaming unloads
 * and server shutdown (S10).
 */
@Mixin(ChunkMap.class)
abstract class AxisChunkMapMixin {
    @Shadow @Final ServerLevel level;

    @Inject(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z", at = @At("HEAD"), cancellable = true)
    private void axismundi$skipHiddenSourceProtoSave(ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir) {
        if (!(chunk instanceof LevelChunk) && AxisWorlds.isHiddenSourceLevel(this.level)) {
            chunk.setUnsaved(false);
            cir.setReturnValue(false);
        }
    }
}
