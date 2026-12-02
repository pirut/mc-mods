package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.portal.AxisBandTracker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla runs its dimension-change criteria only once a move to another level has succeeded: that is when Axis
 * Mundi's band tracking ends (N8), even if the player comes back before the next tick.
 */
@Mixin(ServerPlayer.class)
abstract class AxisBandTransferMixin {
    @Inject(method = "triggerDimensionChangeTriggers", at = @At("HEAD"))
    private void axismundi$endBandTracking(ServerLevel origin, CallbackInfo ci) {
        AxisBandTracker.transferred((ServerPlayer) (Object) this);
    }
}
