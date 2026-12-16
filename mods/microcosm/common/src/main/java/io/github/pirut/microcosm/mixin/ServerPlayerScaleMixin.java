package io.github.pirut.microcosm.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * How far a player has gone, for hunger and the statistics, is counted in their own size: a small player sprinting
 * tires as a full-size one does, not 128 times more slowly.
 */
@Mixin(ServerPlayer.class)
abstract class ServerPlayerScaleMixin {
    @Unique
    private float microcosm$size() {
        float scale = ((ServerPlayer) (Object) this).getScale();
        return scale < 0.999F ? Math.max(scale, 1.0E-3F) : 1.0F;
    }

    @ModifyVariable(method = "checkMovementStatistics", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private double microcosm$goneX(double by) { return by / microcosm$size(); }

    @ModifyVariable(method = "checkMovementStatistics", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private double microcosm$goneY(double by) { return by / microcosm$size(); }

    @ModifyVariable(method = "checkMovementStatistics", at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private double microcosm$goneZ(double by) { return by / microcosm$size(); }
}
