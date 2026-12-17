package io.github.pirut.microcosm.mixin.client;

import io.github.pirut.microcosm.client.Depths;
import io.github.pirut.microcosm.client.GiantsClient;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** For a small eye the world is drawn in two depths: see {@link Depths}. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererDepthMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void microcosm$aim(DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer, LightTexture lightTexture,
            Matrix4f frustumMatrix, Matrix4f projectionMatrix, CallbackInfo info) {
        Depths.begin(deltaTracker.getGameTimeDeltaPartialTick(false));
    }

    // Chunks3 copies the main depth at the end of the cutout layer on both loaders.
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/RenderType;cutout()Lnet/minecraft/client/renderer/RenderType;", ordinal = 0), require = 0)
    private void microcosm$beforeCutout(DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer, LightTexture lightTexture,
            Matrix4f frustumMatrix, Matrix4f projectionMatrix, CallbackInfo info) {
        GiantsClient.beforeCutout(frustumMatrix, camera, deltaTracker.getGameTimeDeltaPartialTick(false));
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void microcosm$nearSlice(DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera, GameRenderer gameRenderer, LightTexture lightTexture,
            Matrix4f frustumMatrix, Matrix4f projectionMatrix, CallbackInfo info) {
        GiantsClient.endPass();
        io.github.pirut.microcosm.client.Shadows.render(frustumMatrix, camera, deltaTracker.getGameTimeDeltaPartialTick(false));
        // The small eye's lens goes over the world as drawn so far; the near slice, right by the eye, is drawn sharp over it.
        io.github.pirut.microcosm.client.TinyLens.render(deltaTracker.getGameTimeDeltaPartialTick(false));
        Depths.end(frustumMatrix, camera, deltaTracker.getGameTimeDeltaPartialTick(false));
        io.github.pirut.microcosm.client.Handoff.afterWorld();
    }
}
