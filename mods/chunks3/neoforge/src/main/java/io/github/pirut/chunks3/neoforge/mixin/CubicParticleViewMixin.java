package io.github.pirut.chunks3.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.chunks3.VerticalView;
import io.github.pirut.chunks3.client.ViewHeights;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Client-side render culling for particles outside the active {@link VerticalView} on NeoForge. */
@Mixin(ParticleEngine.class)
abstract class CubicParticleViewMixin {
    @Unique @Nullable private VerticalView chunks3$view;

    @Inject(method = "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;Ljava/util/function/Predicate;)V",
            at = @At("HEAD"))
    private void chunks3$beginVerticalView(LightTexture light, Camera camera, float partialTick, @Nullable Frustum frustum,
                                           Predicate<ParticleRenderType> predicate, CallbackInfo ci) {
        chunks3$view = ViewHeights.near(camera.getPosition().y);
    }

    @Inject(method = "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;Ljava/util/function/Predicate;)V",
            at = @At("RETURN"))
    private void chunks3$endVerticalView(LightTexture light, Camera camera, float partialTick, @Nullable Frustum frustum,
                                         Predicate<ParticleRenderType> predicate, CallbackInfo ci) {
        chunks3$view = null;
    }

    @WrapOperation(method = "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;Ljava/util/function/Predicate;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/particle/Particle;render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V"))
    private void chunks3$renderIfVisible(Particle particle, VertexConsumer buffer, Camera camera, float partialTick,
                                         Operation<Void> original) {
        if (chunks3$view == null || ViewHeights.particleVisible(chunks3$view, particle, partialTick)) {
            original.call(particle, buffer, camera, partialTick);
        }
    }
}
