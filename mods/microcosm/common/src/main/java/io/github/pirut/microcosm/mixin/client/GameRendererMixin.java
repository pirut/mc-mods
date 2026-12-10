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
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/**
 * A small eye sees what is close to it: the nearest thing drawn is as much nearer as the eye is smaller. The game's own
 * world is drawn from as far off as there is anything of it (see {@link io.github.pirut.microcosm.client.Depths}).
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    private static final float NEAR = 0.05F;

    @Shadow public abstract float getDepthFar();

    private static float eyeSize() {
        return Minecraft.getInstance().getCameraEntity() instanceof LivingEntity living ? Math.min(1.0F, living.getScale()) : 1.0F;
    }

    @ModifyConstant(method = "getProjectionMatrix", constant = @Constant(floatValue = NEAR))
    private float microcosm$near(float near) {
        return io.github.pirut.microcosm.client.Depths.near(near);
    }

    @Inject(method = "getProjectionMatrix", at = @At("RETURN"))
    private void microcosm$depthsOf(double fov, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Matrix4f> info) {
        io.github.pirut.microcosm.client.Depths.projected(info.getReturnValue());        io.github.pirut.microcosm.client.TinyLens.projected(info.getReturnValue());
    }

    /** A small eye's view of the world is wider (the hand's is not): see {@link io.github.pirut.microcosm.client.TinyLens}. */
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void microcosm$wideLens(net.minecraft.client.Camera camera, float partialTick, boolean useFovSetting,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Double> info) {
        if (!useFovSetting) return;
        double fov = info.getReturnValue(), wide = io.github.pirut.microcosm.client.TinyLens.fov(fov);
        if (wide != fov) info.setReturnValue(wide);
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

    /** Set while the hand is drawn: it is in a space of its own, where the bob is not made smaller. */
    @org.spongepowered.asm.mixin.Unique private static boolean microcosm$hand;

    @Inject(method = "renderItemInHand", at = @At("HEAD"))
    private void microcosm$handStart(CallbackInfo info) { microcosm$hand = true; }

    @Inject(method = "renderItemInHand", at = @At("RETURN"))
    private void microcosm$handEnd(CallbackInfo info) { microcosm$hand = false; }

    /**
     * The bob of a walking player's view, for a small player: the game's own, with its sway counted in the player's own
     * size, so it bobs as a full-size player's does, and its sideways and up-and-down shift made as small as they are.
     */
    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void microcosm$smallBob(PoseStack pose, float partialTick, CallbackInfo info) {
        if (!(Minecraft.getInstance().getCameraEntity() instanceof Player player)) return;
        float scale = player.getScale();
        if (scale >= 0.999F) return;
        info.cancel();
        float step = player.walkDist - player.walkDistO;
        float walked = -(player.walkDist + step * partialTick);
        // How hard the view bobs goes by how fast the player moves, which is kept in their own size already.
        float bob = Mth.lerp(partialTick, player.oBob, player.bob);
        float shift = microcosm$hand ? 1.0F : scale;
        pose.translate(Mth.sin(walked * (float) Math.PI) * bob * 0.5F * shift, -Math.abs(Mth.cos(walked * (float) Math.PI) * bob) * shift, 0.0F);
        pose.mulPose(Axis.ZP.rotationDegrees(Mth.sin(walked * (float) Math.PI) * bob * 3.0F));
        pose.mulPose(Axis.XP.rotationDegrees(Math.abs(Mth.cos(walked * (float) Math.PI - 0.2F) * bob) * 5.0F));
    }
}
