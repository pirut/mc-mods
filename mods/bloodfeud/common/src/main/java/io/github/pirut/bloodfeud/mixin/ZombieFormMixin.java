package io.github.pirut.bloodfeud.mixin;

import net.minecraft.world.entity.monster.Zombie;
import io.github.pirut.bloodfeud.game.KeepForm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A zombie of the feud never starts turning into a drowned (a husk into a zombie) under water: see {@link KeepForm}. */
@Mixin(Zombie.class)
abstract class ZombieFormMixin {
    @Inject(method = "startUnderWaterConversion", at = @At("HEAD"), cancellable = true)
    private void bloodfeud$keepForm(int conversionTime, CallbackInfo ci) {
        if (KeepForm.kept((Zombie) (Object) this)) ci.cancel();
    }
}
