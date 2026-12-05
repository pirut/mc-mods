package io.github.pirut.microcosm.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** A small eye sees what is close to it: the nearest thing the game draws is as much nearer as the eye is smaller. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    private static final float NEAR = 0.05F;

    @Shadow public abstract float getDepthFar();

    private static float eyeSize() {
        return Minecraft.getInstance().getCameraEntity() instanceof LivingEntity living ? Math.min(1.0F, living.getScale()) : 1.0F;
    }

    @ModifyConstant(method = "getProjectionMatrix", constant = @Constant(floatValue = NEAR))
    private float microcosm$near(float near) {
        return near * eyeSize();
    }

    /**
     * What is in view is still worked out with the usual near distance: with one hundreds of times smaller the game's
     * search for the sections round the camera all but never ends.
     */
    @ModifyArg(method = "renderLevel", index = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;prepareCullFrustum(Lnet/minecraft/world/phys/Vec3;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
    private Matrix4f microcosm$cullAsEver(Matrix4f projection) {
        if (eyeSize() > 0.999F) return projection;
        float far = getDepthFar();
        return new Matrix4f(projection).m22((far + NEAR) / (NEAR - far)).m32(2.0F * far * NEAR / (NEAR - far));
    }
}
