package io.github.pirut.axismundi.mixin;

import io.github.pirut.axismundi.portal.AxisSourceGuard;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No entity is moved into a hidden source level of an Axis Mundi save (see {@link AxisSourceGuard}). */
@Mixin(Entity.class)
abstract class AxisSourceGuardMixin {
    @Inject(method = "changeDimension", at = @At("HEAD"), cancellable = true)
    private void axismundi$keepOutOfSources(DimensionTransition transition, CallbackInfoReturnable<Entity> cir) {
        if (AxisSourceGuard.refuse((Entity) (Object) this, transition)) cir.setReturnValue(null);
    }
}
