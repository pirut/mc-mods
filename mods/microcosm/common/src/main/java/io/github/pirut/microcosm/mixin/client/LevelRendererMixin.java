package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.client.Backdrop;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The normal world is drawn behind the small one with the sky: before anything of the small world itself. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "renderSky", at = @At("RETURN"))
    private void microcosm$backdrop(Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick, Camera camera, boolean isFoggy,
                                    Runnable skyFogSetup, CallbackInfo info) {
        Backdrop.sky(frustumMatrix, camera.getPosition());
    }
}
