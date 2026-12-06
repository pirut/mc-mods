package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.GliderItem;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Shrinking;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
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

    /** A small player walks as fast as a small thing does. (Not by the speed attribute: the game widens and narrows the view by that.) */
    @Inject(method = "getSpeed", at = @At("RETURN"), cancellable = true)
    private void microcosm$smallPace(CallbackInfoReturnable<Float> info) {
        if (!((Object) this instanceof Player player)) return;
        float scale = player.getScale();
        if (scale < 0.999F) info.setReturnValue(info.getReturnValueF() * scale);
    }

    /** A sprinting jump throws a small player as far forward as a small jump goes, not a full-size one. */
    @Inject(method = "jumpFromGround", at = @At("TAIL"))
    private void microcosm$smallLeap(CallbackInfo info) {
        LivingEntity self = (LivingEntity) (Object) this;
        float scale = self.getScale();
        if (scale > 0.999F || !self.isSprinting()) return;
        float turn = self.getYRot() * (float) (Math.PI / 180.0);
        double back = 0.2 * (1 - scale);
        self.setDeltaMovement(self.getDeltaMovement().add(net.minecraft.util.Mth.sin(turn) * back, 0, -net.minecraft.util.Mth.cos(turn) * back));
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

    /**
     * The game stops any movement slower than 0.003 blocks a tick, which is every movement of
     * someone 1/128 of their size: they would hang in the air and creep. The limit shrinks with them.
     */
    @ModifyConstant(method = "aiStep", constant = @Constant(doubleValue = 0.003))
    private double microcosm$smallMovesCount(double limit) {
        if (!((Object) this instanceof Player player)) return limit;
        float scale = player.getScale();
        return scale < 0.999F ? limit * scale : limit;
    }

    /** A cow that brushes past someone 1/128 of its size would throw them a block away: the small are not shoved. */
    @Inject(method = "isPushable", at = @At("RETURN"), cancellable = true)
    private void microcosm$smallAreNotShoved(CallbackInfoReturnable<Boolean> info) {
        if (info.getReturnValueZ() && (Object) this instanceof Player player && player.getScale() <= InPlace.WALKS) info.setReturnValue(false);
    }

    /**
     * Legs swing by how far the body went in a tick, counted in full-size blocks: a small player's steps are 128 times
     * shorter, so without this they slide along with their legs nearly still. Counted in their own size instead.
     */
    @ModifyVariable(method = "updateWalkAnimation", at = @At("HEAD"), argsOnly = true)
    private float microcosm$smallStrides(float distance) {
        if (!((Object) this instanceof Player player)) return distance;
        float scale = player.getScale();
        return scale < 0.999F ? distance / Math.max(scale, 1.0E-3F) : distance;
    }
}
