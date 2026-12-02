package io.github.pirut.bloodfeud.mixin;

import net.minecraft.world.entity.monster.Skeleton;
import io.github.pirut.bloodfeud.game.KeepForm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A skeleton of the feud never starts turning into a stray in powder snow: see {@link KeepForm}. */
@Mixin(Skeleton.class)
abstract class SkeletonFormMixin {
    @Inject(method = "startFreezeConversion", at = @At("HEAD"), cancellable = true)
    private void bloodfeud$keepForm(int conversionTime, CallbackInfo ci) {
        if (KeepForm.kept((Skeleton) (Object) this)) ci.cancel();
    }
}
