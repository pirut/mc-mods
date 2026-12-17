package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.client.SailModels;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
abstract class SailPoseMixin {
    @Shadow @Final private boolean slim;

    // Run before vanilla copies the limbs to the clothing and, later, to the armor layers.
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/client/model/HumanoidModel;setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V"))
    private void microcosm$pilot(LivingEntity entity, float stride, float speed, float age, float yaw, float pitch,
            CallbackInfo info) {
        if (SailModels.piloting(entity)) SailModels.pose((PlayerModel<?>) (Object) this, slim);
    }
}
