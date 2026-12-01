package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.AxisBands;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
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

    @Unique private long axismundi$lastFrame;
    @Unique private float axismundi$bossProgress;
    @Unique private float axismundi$bossFog;

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void axismundi$resetBossFog(CallbackInfo ci) {
        axismundi$lastFrame = 0;
        axismundi$bossProgress = axismundi$bossFog = 0;
    }

    // The dimension's own thick fog short-circuits the boss-overlay query (e.g. in the Nether).
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void axismundi$beginFrame(CallbackInfo ci) {
        axismundi$bossFog = 0;
    }

    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/BossHealthOverlay;shouldCreateWorldFog()Z"))
    private boolean axismundi$easeBossFog(boolean present, @Local(argsOnly = true) Camera camera) {
        if (!AxisClientLook.active(level)) return present;
        long now = System.nanoTime();
        float elapsed = axismundi$lastFrame == 0 ? 0 : (now - axismundi$lastFrame) * 1.0e-9F;
        axismundi$lastFrame = now;
        axismundi$bossProgress = AxisAtmosphere.advanceBossFog(axismundi$bossProgress, present, elapsed);
        double y = camera.getPosition().y;
        float end = y >= AxisBands.END_MIN_Y ? 1 : AxisAtmosphere.endSkyFade(y);
        if (end == 0 || camera.getFluidInCamera() != FogType.NONE
                || camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) return present;
        axismundi$bossFog = end * AxisAtmosphere.smoothstep(axismundi$bossProgress);
        // Keep the sky drawable until the fog-coloured veil is fully opaque.
        return axismundi$bossFog >= 1;
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/FogRenderer;setupFog(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/FogRenderer$FogMode;FZF)V"))
    private void axismundi$blendTerrainFog(Camera camera, FogRenderer.FogMode mode, float distance, boolean thick,
            float partialTick, Operation<Void> original) {
        original.call(camera, mode, distance, thick, partialTick);
        // Both loader hooks have now written the actual clear range. Fabric can overwrite even full boss fog.
        if (axismundi$bossFog > 0) {
            RenderSystem.setShaderFogStart(AxisAtmosphere.lerp(axismundi$bossFog, RenderSystem.getShaderFogStart(),
                    AxisAtmosphere.netherFogStart(distance)));
            RenderSystem.setShaderFogEnd(AxisAtmosphere.lerp(axismundi$bossFog, RenderSystem.getShaderFogEnd(),
                    AxisAtmosphere.netherFogEnd(distance)));
        }
    }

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
    private void axismundi$fogVeil(Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick, Camera camera,
            boolean isFoggy, Runnable skyFogSetup, CallbackInfo ci) {
        if (isFoggy || !AxisClientLook.active(level)) return;
        FogType fluid = camera.getFluidInCamera();
        if (fluid == FogType.POWDER_SNOW || fluid == FogType.LAVA || doesMobEffectBlockSky(camera)) return;
        float alpha = Math.max(axismundi$bossFog, AxisAtmosphere.netherSkyVeil(camera.getPosition().y));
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
