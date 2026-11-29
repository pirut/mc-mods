package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.AxisWorlds;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents vanilla MC 1.21.1's {@code ChunkMap.processUnloads(() -> true)} shutdown livelock on
 * Axis Mundi levels (both hidden source levels and {@code axismundi:world}) by cancelling stale
 * {@code scheduleUnload} retries for holders already rescued out of {@code pendingUnloads} back
 * into {@code updatingChunkMap} (N3).
 *
 * <p>Vanilla {@code ProtoChunk} saves on hidden source levels are preserved untouched so staggered
 * chunk unloads and server restarts never lose cross-border decorations or structure payloads (N1).
 */
@Mixin(ChunkMap.class)
abstract class AxisChunkMapMixin {
    @Shadow @Final ServerLevel level;
    @Shadow @Final private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

    @Inject(method = "scheduleUnload(JLnet/minecraft/server/level/ChunkHolder;)V", at = @At("HEAD"), cancellable = true)
    private void axismundi$skipStaleUnload(long chunkPos, ChunkHolder chunkHolder, CallbackInfo ci) {
        if ((AxisWorlds.isHiddenSourceLevel(this.level) || AxisWorlds.isAxisWorld(this.level))
                && this.pendingUnloads.get(chunkPos) != chunkHolder) {
            ci.cancel();
        }
    }

    @Inject(method = "hasWork", at = @At("HEAD"), cancellable = true)
    private void axismundi$falseWhenShutdownAbandoned(CallbackInfoReturnable<Boolean> cir) {
        if (AxisWorlds.isShutdownAbandoned(this.level)) {
            cir.setReturnValue(false);
        }
    }
}
