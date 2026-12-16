package io.github.pirut.microcosm.mixin;

import io.github.pirut.microcosm.InPlace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A ladder or a vine is climbed by anyone standing in its block. For a small player that block is a hall 128 of their
 * blocks wide, and they would hang in the air anywhere in it: they climb only what they touch.
 */
@Mixin(LivingEntity.class)
abstract class LivingScaleMixin {
    @Inject(method = "onClimbable", at = @At("RETURN"), cancellable = true)
    private void microcosm$touchTheLadder(CallbackInfoReturnable<Boolean> info) {
        if (!info.getReturnValueZ()) return;
        LivingEntity self = (LivingEntity) (Object) this;
        float scale = self.getScale();
        if (scale > InPlace.WALKS) return;
        BlockPos at = self.blockPosition();
        VoxelShape shape = self.level().getBlockState(at).getShape(self.level(), at);
        if (shape.isEmpty()) return;
        AABB body = self.getBoundingBox().inflate(2.0 * scale).move(-at.getX(), -at.getY(), -at.getZ());
        for (AABB part : shape.toAabbs()) if (part.intersects(body)) return;
        info.setReturnValue(false);
    }

    /** The experience a small creature leaves is small: the orbs made while it leaves it take its size. */
    @Inject(method = "dropExperience", at = @At("HEAD"))
    private void microcosm$leavingSmallExperience(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        float scale = ((LivingEntity) (Object) this).getScale();
        io.github.pirut.microcosm.SmallShots.leaving = scale <= InPlace.WALKS && io.github.pirut.microcosm.Extras.SMALL_ITEMS.on() ? scale : 1.0F;
    }

    @Inject(method = "dropExperience", at = @At("RETURN"))
    private void microcosm$leftExperience(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        io.github.pirut.microcosm.SmallShots.leaving = 1.0F;
    }

    /**
     * No puff of smoke when a small creature dies: the game's puffs are each a good part of a block across, and twenty of
     * them over a creature 1/128 the size are a white wall across a small player's whole view.
     */
    @Inject(method = "makePoofParticles", at = @At("HEAD"), cancellable = true)
    private void microcosm$noGiantPuff(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        if (((LivingEntity) (Object) this).getScale() <= InPlace.WALKS) info.cancel();
    }

    /**
     * A small player's fall is counted in their own blocks: four small blocks down starts to hurt and the drop off the
     * edge of a full-size block is the end, as a fall of 128 blocks is. (JR's choice, 2026-12-08. Players only: the small
     * animals wander off ledges all day.)
     */
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "causeFallDamage", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float microcosm$ownSizeFall(float fallDistance) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self instanceof net.minecraft.world.entity.player.Player)) return fallDistance;
        float scale = self.getScale();
        return scale <= InPlace.WALKS && io.github.pirut.microcosm.Extras.SMALL_FALLS.on() ? fallDistance / scale : fallDistance;
    }
}
