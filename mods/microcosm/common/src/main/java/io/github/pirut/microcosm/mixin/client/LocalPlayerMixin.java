package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.client.MiniWorlds;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a player shrinks, the small world's ground comes up out of the block under them. They ride up on it, so it
 * never closes over them: at the end of each tick they are set on it, before the game tells the server where they are.
 */
@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
    @Inject(method = "aiStep", at = @At("TAIL"))
    private void microcosm$rideTheGround(CallbackInfo info) {
        LocalPlayer self = (LocalPlayer) (Object) this;
        double lift = MiniWorlds.groundLift(self);
        if (lift <= 0) return;
        self.setPos(self.getX(), self.getY() + lift, self.getZ());
        Vec3 motion = self.getDeltaMovement();
        if (motion.y < 0) self.setDeltaMovement(motion.x, 0, motion.z);
        self.setOnGround(true);
        self.resetFallDistance();
    }
}
