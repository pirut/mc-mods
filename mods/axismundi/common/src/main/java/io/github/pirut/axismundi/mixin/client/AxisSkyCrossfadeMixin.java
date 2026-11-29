package io.github.pirut.axismundi.mixin.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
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
 * it is already opaque when the End look takes over at Y 640. Going down through the lower transition the sky,
 * sun, stars and dark lower half are veiled by the fog colour, more the deeper the camera, so at the Nether roof the
 * background is the fog colour alone, as the Nether look's (no sky, cleared to the fog colour) is.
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

    @Inject(method = "renderSky", at = @At("RETURN"))
    private void axismundi$netherFogVeil(Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick, Camera camera,
            boolean isFoggy, Runnable skyFogSetup, CallbackInfo ci) {
        if (isFoggy || !AxisClientLook.active(level)) return;
        FogType fluid = camera.getFluidInCamera();
        if (fluid == FogType.POWDER_SNOW || fluid == FogType.LAVA || doesMobEffectBlockSky(camera)) return;
        float alpha = AxisAtmosphere.netherSkyVeil(camera.getPosition().y);
        if (alpha <= 0.0F) return;
        float[] fog = RenderSystem.getShaderFogColor();
        Matrix4f pose = new Matrix4f(frustumMatrix);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionShader);
        RenderSystem.setShaderColor(fog[0], fog[1], fog[2], alpha);
        // A box round the camera, as the End sky's, covers every direction.
        BufferBuilder box = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        float d = 100.0F;
        float[][] faces = {
                {-d, -d, -d, d, -d, -d, d, -d, d, -d, -d, d}, {-d, d, -d, -d, d, d, d, d, d, d, d, -d},
                {-d, -d, -d, -d, d, -d, d, d, -d, d, -d, -d}, {-d, -d, d, d, -d, d, d, d, d, -d, d, d},
                {-d, -d, -d, -d, -d, d, -d, d, d, -d, d, -d}, {d, -d, -d, d, d, -d, d, d, d, d, -d, d}};
        for (float[] f : faces) for (int i = 0; i < 12; i += 3) box.addVertex(pose, f[i], f[i + 1], f[i + 2]);
        BufferUploader.drawWithShader(box.buildOrThrow());
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }
}
