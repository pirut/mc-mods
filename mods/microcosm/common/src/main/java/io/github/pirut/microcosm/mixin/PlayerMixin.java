package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A small player steers through the air as a small thing does: the game gives everyone a full-size push. */
@Mixin(Player.class)
abstract class PlayerMixin {
    @Inject(method = "getFlyingSpeed", at = @At("RETURN"), cancellable = true)
    private void microcosm$smallAir(CallbackInfoReturnable<Float> info) {
        float scale = ((Player) (Object) this).getScale();
        if (scale < 0.999F) info.setReturnValue(info.getReturnValueF() * scale);
    }

    /** And walks as one: a player's pace is asked of the player, not of living things in general. */
    @Inject(method = "getSpeed", at = @At("RETURN"), cancellable = true)
    private void microcosm$smallPace(CallbackInfoReturnable<Float> info) {
        float scale = ((Player) (Object) this).getScale();
        if (scale < 0.999F) info.setReturnValue(info.getReturnValueF() * scale);
    }
}
