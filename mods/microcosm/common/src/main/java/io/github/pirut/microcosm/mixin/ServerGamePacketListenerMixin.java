package io.github.pirut.microcosm.mixin;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A server kicks a player who seems to float with no blocks round them for four seconds. A small player stands on the
 * small world's blocks, which the game's own check does not see, and a shrinking one rides up on its rising ground:
 * neither is flying.
 */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerGamePacketListenerMixin {
    @Inject(method = "noBlocksAround", at = @At("HEAD"), cancellable = true)
    private void microcosm$smallGround(Entity entity, CallbackInfoReturnable<Boolean> info) {
        if (entity instanceof LivingEntity living && living.getScale() < 0.999F) info.setReturnValue(false);
    }
}
