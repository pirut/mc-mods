package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.portal.AxisSourceGuard;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** {@code ServerPlayer.changeDimension} doesn't call its super; the same guard as {@link AxisSourceGuardMixin}. */
@Mixin(ServerPlayer.class)
abstract class AxisSourceGuardPlayerMixin {
    @Inject(method = "changeDimension", at = @At("HEAD"), cancellable = true)
    private void axismundi$keepOutOfSources(DimensionTransition transition, CallbackInfoReturnable<Entity> cir) {
        if (AxisSourceGuard.refuse((ServerPlayer) (Object) this, transition)) cir.setReturnValue(null);
    }
}
