package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.Microcosm;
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

@Mixin(ChunkMap.class)
abstract class ChunkMapMixin {
    @Shadow @Final ServerLevel level;
    @Shadow @Final private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

    // A new ticket can reclaim a holder while its unload callback is queued. Vanilla retries
    // before checking ownership, so a reclaimed holder still generating can spin at shutdown.
    @Inject(method = "scheduleUnload(JLnet/minecraft/server/level/ChunkHolder;)V", at = @At("HEAD"), cancellable = true)
    private void microcosm$skipStaleUnload(long chunkPos, ChunkHolder holder, CallbackInfo ci) {
        if (Microcosm.generator(this.level) != null && this.pendingUnloads.get(chunkPos) != holder) {
            ci.cancel();
        }
    }
}
