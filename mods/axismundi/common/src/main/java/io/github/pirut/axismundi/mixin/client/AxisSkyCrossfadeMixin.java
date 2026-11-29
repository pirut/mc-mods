package io.github.pirut.axismundi.mixin.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Over the last 32 blocks below the End floor the End skybox fades in over the normal sky, stars and sun, so
 * it is already opaque when the End look takes over at Y 640.
 */
@Mixin(LevelRenderer.class)
abstract class AxisSkyCrossfadeMixin {
    @Shadow private ClientLevel level;

    @Shadow
    private void renderEndSky(PoseStack poseStack) {
        throw new AssertionError();
    }

    @Shadow
    private boolean doesMobEffectBlockSky(Camera camera) {
        throw new AssertionError();
    }

    @Inject(method = "renderSky", at = @At("RETURN"))
    private void axismundi$endSkyFadeIn(Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick, Camera camera,
            boolean isFoggy, Runnable skyFogSetup, CallbackInfo ci) {
        if (isFoggy || !AxisClientLook.active(level)) return;
        FogType fluid = camera.getFluidInCamera();
        if (fluid == FogType.POWDER_SNOW || fluid == FogType.LAVA || doesMobEffectBlockSky(camera)) return;
        float alpha = AxisAtmosphere.endSkyFade(camera.getPosition().y);
        if (alpha <= 0.0F) return;
        PoseStack pose = new PoseStack();
        pose.mulPose(frustumMatrix);
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        renderEndSky(pose);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
