package io.github.pirut.microcosm.mixin.client;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Name tags of small players shrink with them, and sit just over their heads rather than half a block up: a full-size
 * tag over a player 1/128 as tall is a sign the size of a house to them and gives away a hidden small player.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    /** The scale of the entity whose tag is being drawn (the render thread only). */
    @Unique private static float microcosm$tagScale = 1.0F;

    @Inject(method = "renderNameTag", at = @At("HEAD"))
    private void microcosm$tagOf(Entity entity, Component name, com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers,
            int light, float partialTick, CallbackInfo ci) {
        microcosm$tagScale = entity instanceof LivingEntity living && living.getScale() < 0.999F ? living.getScale() : 1.0F;
    }

    @ModifyArg(method = "renderNameTag", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V"), index = 1)
    private double microcosm$tagHeight(double y) {
        return microcosm$tagScale == 1.0F ? y : y - 0.5 + 0.5 * microcosm$tagScale;
    }

    @ModifyArg(method = "renderNameTag", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V"), index = 0)
    private float microcosm$tagX(float x) { return x * microcosm$tagScale; }

    @ModifyArg(method = "renderNameTag", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V"), index = 1)
    private float microcosm$tagY(float y) { return y * microcosm$tagScale; }

    @ModifyArg(method = "renderNameTag", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V"), index = 2)
    private float microcosm$tagZ(float z) { return z * microcosm$tagScale; }

    /** A small thing, and a small player's hand with what it holds, is in the light of the very place it is in (see {@link io.github.pirut.microcosm.client.SmallLight}). */
    @Inject(method = "getPackedLightCoords", at = @At("RETURN"), cancellable = true)
    private void microcosm$smallLight(Entity entity, float partialTick, CallbackInfoReturnable<Integer> info) {
        int usual = info.getReturnValue(), lit = io.github.pirut.microcosm.client.SmallLight.entity(entity, partialTick, usual);
        if (lit != usual) info.setReturnValue(lit);
    }
}
