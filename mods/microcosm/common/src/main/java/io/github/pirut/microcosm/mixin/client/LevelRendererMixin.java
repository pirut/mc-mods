package io.github.pirut.microcosm.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.microcosm.client.SmallCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The clouds of a small player. The near distance of a small eye is hundreds of times smaller, and the depth of what is
 * far off is then too coarse to keep a cloud's top and bottom apart: they flicker through each other. For a small eye
 * the clouds are as far off as the sky, so they are drawn with it: right after the sky, with the usual near distance,
 * and their depth is then wiped, so the world is drawn over them as over the sky.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    private static final float NEAR = 0.05F;

    @Unique private boolean microcosm$early, microcosm$drawing;

    /** Draw the local model on the same rising surface as the camera. Only omit it if the wall left the eye inside. */
    @WrapOperation(method = "renderEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void microcosm$localModel(EntityRenderDispatcher dispatcher, Entity entity, double x, double y, double z,
            float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, Operation<Void> render) {
        Minecraft mc = Minecraft.getInstance();
        if (entity == mc.player) {
            Camera camera = mc.gameRenderer.getMainCamera();
            var model = SmallCamera.model(camera);
            if (model != null && camera.getEntity() == entity) {
                if (model.contains(camera.getPosition())) return;
                y = model.minY - camera.getPosition().y;
            }
        }
        render.call(dispatcher, entity, x, y, z, yaw, partialTick, pose, buffers, light);
    }

    @Shadow
    public abstract void renderClouds(PoseStack poseStack, Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick, double camX, double camY, double camZ);

    @Inject(method = "renderSky", at = @At("HEAD"))
    private void microcosm$newFrame(Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick, Camera camera,
            boolean isFoggy, Runnable skyFogSetup, CallbackInfo info) {
        microcosm$early = false;
    }

    @Inject(method = "renderSky", at = @At("RETURN"))
    private void microcosm$cloudsWithTheSky(Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick, Camera camera,
            boolean isFoggy, Runnable skyFogSetup, CallbackInfo info) {
        Minecraft mc = Minecraft.getInstance();
        if (microcosm$early || !(mc.getCameraEntity() instanceof LivingEntity eye) || eye.getScale() > 0.5F) return;
        if (mc.options.getCloudsType() == CloudStatus.OFF || Minecraft.useShaderTransparency()) return;
        float far = mc.gameRenderer.getDepthFar();
        Matrix4f usual = new Matrix4f(projectionMatrix).m22((far + NEAR) / (NEAR - far)).m32(2.0F * far * NEAR / (NEAR - far));
        Vec3 at = camera.getPosition();
        FogRenderer.setupFog(camera, FogRenderer.FogMode.FOG_TERRAIN, Math.max(mc.gameRenderer.getRenderDistance(), 32.0F), isFoggy, partialTick);
        microcosm$drawing = true;
        try {
            renderClouds(new PoseStack(), frustumMatrix, usual, partialTick, at.x, at.y, at.z);
        } finally {
            microcosm$drawing = false;
        }
        microcosm$early = true;
        RenderSystem.depthMask(true);
        RenderSystem.clear(256, Minecraft.ON_OSX);
    }

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void microcosm$notTwice(PoseStack poseStack, Matrix4f frustumMatrix, Matrix4f projectionMatrix, float partialTick,
            double camX, double camY, double camZ, CallbackInfo info) {
        if (microcosm$early && !microcosm$drawing) {
            microcosm$early = false;
            info.cancel();
        }
    }

    /** The game's rain is sheets of streaks a block wide: to a small eye, walls of them. A small eye sees the drops themselves instead. */
    @Inject(method = "renderSnowAndRain", at = @At("HEAD"), cancellable = true)
    private void microcosm$noGiantRain(CallbackInfo info) {
        if (io.github.pirut.microcosm.client.Weather.small()) info.cancel();
    }
}
