package io.github.pirut.chunks3.forge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.chunks3.VerticalView;
import io.github.pirut.chunks3.client.ViewHeights;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Client-side render culling for particles outside the active {@link VerticalView} on Forge 1.20.1. The render method
 * with a frustum is Forge's own (it has no SRG name to map); the particle call inside it is vanilla's.
 */
@Mixin(ParticleEngine.class)
abstract class CubicParticleViewMixin {
    @Unique @Nullable private VerticalView chunks3$view;

    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;)V",
            at = @At("HEAD"), remap = false)
    private void chunks3$beginVerticalView(PoseStack pose, MultiBufferSource.BufferSource buffers, LightTexture light, Camera camera, float partialTick,
                                           @Nullable Frustum frustum, CallbackInfo ci) {
        chunks3$view = ViewHeights.near(camera.getPosition().y);
    }

    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;)V",
            at = @At("RETURN"), remap = false)
    private void chunks3$endVerticalView(PoseStack pose, MultiBufferSource.BufferSource buffers, LightTexture light, Camera camera, float partialTick,
                                         @Nullable Frustum frustum, CallbackInfo ci) {
        chunks3$view = null;
    }

    @WrapOperation(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;)V",
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/client/particle/Particle;render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V"), remap = false)
    private void chunks3$renderIfVisible(Particle particle, VertexConsumer buffer, Camera camera, float partialTick, Operation<Void> original) {
        if (chunks3$view == null || ViewHeights.particleVisible(chunks3$view, particle, partialTick)) {
            original.call(particle, buffer, camera, partialTick);
        }
    }
}
