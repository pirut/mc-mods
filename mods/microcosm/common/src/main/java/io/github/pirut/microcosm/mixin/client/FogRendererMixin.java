package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.client.Waters;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * How far a small eye sees under water. The game's water hides what is 96 blocks off: 96 of a small player's own
 * blocks is three quarters of one full-size block, and with the game's own distance a small sea was as clear as air,
 * with the whole bed in sight under a flat blue ceiling.
 */
@Mixin(FogRenderer.class)
abstract class FogRendererMixin {
    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void microcosm$smallEyeInWater(Camera camera, FogRenderer.FogMode mode, float far, boolean foggy, float partialTick, CallbackInfo info) {
        Waters.fog(camera);
    }
}
