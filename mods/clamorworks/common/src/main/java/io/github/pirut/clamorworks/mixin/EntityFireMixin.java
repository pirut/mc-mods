package io.github.pirut.clamorworks.mixin;

import io.github.pirut.clamorworks.gear.Lining;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player in a working cinder lining is as fireproof as a blaze: no harm, no flames before the eyes. */
@Mixin(Entity.class)
public abstract class EntityFireMixin {
    @Inject(method = "fireImmune()Z", at = @At("HEAD"), cancellable = true)
    private void clamorworks$lined(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player p && Lining.holds(p)) cir.setReturnValue(true);
    }
}
