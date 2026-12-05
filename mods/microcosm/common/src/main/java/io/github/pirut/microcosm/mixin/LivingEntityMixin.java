package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.GliderItem;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Gliding on the Dandelion Glider. Each tick the game ends a glide whose player wears no elytra; a player gliding on
 * the glider is left gliding instead, until they land or put it away.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    @Inject(method = "updateFallFlying", at = @At("HEAD"), cancellable = true)
    private void microcosm$glide(CallbackInfo info) {
        if ((Object) this instanceof Player player && player.isFallFlying() && GliderItem.canGlide(player)) info.cancel();
    }
}
