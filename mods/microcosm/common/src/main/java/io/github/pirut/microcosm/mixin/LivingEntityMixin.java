package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Shrinking;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * How a player moves and is hurt at a size other than their own: in proportion, and no harm from changing size.
 */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    /**
     * The root of moving in proportion. A small player's motion is kept in their own size: speeds, gravity, jumps,
     * flying, swimming, climbing, knockback, elytra and rockets all work in body lengths as they do for anyone, and only
     * where the body actually moves through the world is that motion made as small as the body. So everything the game
     * adds to a player's motion, now or in any other mod, is in proportion without being scaled one by one.
     */
    @ModifyArg(method = {"travel", "handleRelativeFrictionAndCalculateMovement"}, index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private net.minecraft.world.phys.Vec3 microcosm$inOwnSize(net.minecraft.world.phys.Vec3 motion) {
        LivingEntity self = (LivingEntity) (Object) this;
        float scale = self.getScale();
        // Players at any size on the way down; anything else only once it is a thing of the small world.
        return (self instanceof Player ? scale < 0.999F : scale <= InPlace.WALKS) ? motion.scale(scale) : motion;
    }

    /**
     * A player changing size is not hurt by the walls they grow into or the ground they are set down on.
     */
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void microcosm$soft(DamageSource source, float amount, CallbackInfoReturnable<Boolean> info) {
        if (!((Object) this instanceof Player player)) return;
        if (Shrinking.onTrip(player) && (source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.FALL) || source.is(DamageTypes.CRAMMING))) info.setReturnValue(false);
    }

    /** A cow that brushes past someone 1/128 of its size would throw them a block away: the small are not shoved. */
    @Inject(method = "isPushable", at = @At("RETURN"), cancellable = true)
    private void microcosm$smallAreNotShoved(CallbackInfoReturnable<Boolean> info) {
        if (info.getReturnValueZ() && ((LivingEntity) (Object) this).getScale() <= InPlace.WALKS) info.setReturnValue(false);
    }

    /**
     * Nor do the small shove anything: a full-size player or mob standing where a small player is would be pushed
     * aside by them, as by anyone their own size.
     */
    @Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
    private void microcosm$smallShoveNothing(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        if (((LivingEntity) (Object) this).getScale() <= InPlace.WALKS) info.cancel();
    }

    /**
     * Legs swing by how far the body went in a tick, counted in full-size blocks: a small player's steps are 128 times
     * shorter, so without this they slide along with their legs nearly still. Counted in their own size instead.
     */
    @ModifyVariable(method = "updateWalkAnimation", at = @At("HEAD"), argsOnly = true)
    private float microcosm$smallStrides(float distance) {
        LivingEntity self = (LivingEntity) (Object) this;
        float scale = self.getScale();
        return (self instanceof Player ? scale < 0.999F : scale <= InPlace.WALKS) ? distance / Math.max(scale, 1.0E-3F) : distance;
    }

    /** The size a player was shown at when their size last changed, and the size it is going to: for easing between ticks. */
    @Unique private double microcosm$from = -1, microcosm$to = -1;
    /** When the size last changed, and how far apart such changes come, in milliseconds. */
    @Unique private long microcosm$since, microcosm$every = 50;

    /**
     * The server changes a player's size once a tick, twenty times a second, which looks like a stepped zoom at any
     * frame rate above that. In the game seen on screen the size is eased between one change and the next instead,
     * at the same steady rate the change goes at. (The server, and the game's own sums, keep the exact size.)
     */
    @Inject(method = "getScale", at = @At("RETURN"), cancellable = true)
    private void microcosm$smoothSize(CallbackInfoReturnable<Float> info) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self instanceof Player) || !self.level().isClientSide()) return;
        double size = info.getReturnValueF();
        long now = net.minecraft.Util.getMillis();
        if (microcosm$to < 0 || size <= 0) {
            microcosm$from = microcosm$to = size;
            microcosm$since = now;
            return;
        }
        if ((float) microcosm$to != (float) size) {
            double shown = microcosm$shown(now);
            long gap = now - microcosm$since;
            if (gap > 0 && gap < 400) microcosm$every = (microcosm$every * 3 + gap) / 4;
            // A jump in size (a log-in, a command) is shown at once; only the ray's steady change is eased.
            microcosm$from = Math.max(shown, size) / Math.min(shown, size) > 1.25 ? size : shown;
            microcosm$to = size;
            microcosm$since = now;
        }
        info.setReturnValue((float) microcosm$shown(now));
    }

    @Unique
    private double microcosm$shown(long now) {
        double t = Math.min(1, (now - microcosm$since) / (double) Math.max(1, microcosm$every));
        return microcosm$from * Math.pow(microcosm$to / microcosm$from, t);
    }
}
