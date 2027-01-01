package io.github.pirut.clamorworks.mixin;

import io.github.pirut.clamorworks.gear.Lining;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lava carries a player in a working cinder lining as it does a strider: the game's own question, answered for one more. */
@Mixin(LivingEntity.class)
public abstract class LavaWalkMixin {
    @Inject(method = "canStandOnFluid(Lnet/minecraft/world/level/material/FluidState;)Z", at = @At("HEAD"), cancellable = true)
    private void clamorworks$lined(FluidState fluid, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player p && fluid.is(FluidTags.LAVA) && Lining.holds(p)) cir.setReturnValue(true);
    }
}
