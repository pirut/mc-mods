package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.Shrinking;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A player changing size is held still by taking their walking speed away, and the game narrows the view of a slowed
 * player: the view would zoom in hard the moment the Shrink Ray fires. It keeps its width instead.
 */
@Mixin(AbstractClientPlayer.class)
abstract class AbstractClientPlayerMixin {
    @Inject(method = "getFieldOfViewModifier", at = @At("HEAD"), cancellable = true)
    private void microcosm$steadyView(CallbackInfoReturnable<Float> info) {
        AttributeInstance speed = ((AbstractClientPlayer) (Object) this).getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.hasModifier(Shrinking.HOLD)) info.setReturnValue(1.0F);
    }
}
