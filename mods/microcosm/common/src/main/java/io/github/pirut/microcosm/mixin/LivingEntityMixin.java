package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.GliderItem;
import io.github.pirut.microcosm.Shrinking;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gliding on the Dandelion Glider, and no harm from changing size. Each tick the game ends a glide whose player wears no elytra; a player gliding on
 * the glider is left gliding instead, until they land or put it away.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    @Inject(method = "updateFallFlying", at = @At("HEAD"), cancellable = true)
    private void microcosm$glide(CallbackInfo info) {
        if ((Object) this instanceof Player player && player.isFallFlying() && GliderItem.canGlide(player)) info.cancel();
    }

    /**
     * A player changing size is not hurt by the walls they grow into or the ground they are set down on, and one
     * holding the glider in the micro-world is not hurt by flying into things: it is a dandelion seed.
     */
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void microcosm$soft(DamageSource source, float amount, CallbackInfoReturnable<Boolean> info) {
        if (!((Object) this instanceof Player player)) return;
        if (Shrinking.onTrip(player) && (source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.FALL) || source.is(DamageTypes.CRAMMING))
                || source.is(DamageTypes.FLY_INTO_WALL) && GliderItem.holding(player)) info.setReturnValue(false);
    }
}
