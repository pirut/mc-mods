package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hidden vanilla source levels ({@code minecraft:overworld}, {@code minecraft:the_nether},
 * {@code minecraft:the_end}) are purely ephemeral worldgen sources; generated cubes are saved by
 * Chunks3 inside {@code axismundi:world}.
 *
 * <ul>
 *   <li>Skips {@code ProtoChunk} serialization on hidden source levels to avoid server-thread
 *       {@code ChunkSerializer.write} stalls during streaming unloads and server shutdown (S10).</li>
 *   <li>Cancels stale {@code scheduleUnload} retries for holders already rescued out of
 *       {@code pendingUnloads} back into {@code updatingChunkMap}, preventing vanilla's
 *       {@code processUnloads(() -> true)} shutdown livelock when a rescued holder has
 *       {@code generationRefCount > 0} (N3).</li>
 * </ul>
 */
@Mixin(ChunkMap.class)
abstract class AxisChunkMapMixin {
    @Shadow @Final ServerLevel level;
    @Shadow @Final private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

    @Inject(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z", at = @At("HEAD"), cancellable = true)
    private void axismundi$skipHiddenSourceProtoSave(ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir) {
        if (!(chunk instanceof LevelChunk) && AxisWorlds.isHiddenSourceLevel(this.level)) {
            chunk.setUnsaved(false);
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "scheduleUnload(JLnet/minecraft/server/level/ChunkHolder;)V", at = @At("HEAD"), cancellable = true)
    private void axismundi$skipStaleHiddenSourceUnload(long chunkPos, ChunkHolder chunkHolder, CallbackInfo ci) {
        if (AxisWorlds.isHiddenSourceLevel(this.level) && this.pendingUnloads.get(chunkPos) != chunkHolder) {
            ci.cancel();
        }
    }
}
