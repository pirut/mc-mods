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
}
