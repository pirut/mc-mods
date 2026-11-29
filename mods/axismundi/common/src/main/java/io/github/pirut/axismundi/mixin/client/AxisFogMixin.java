package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.util.CubicSampler;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.phys.Vec3;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fog through the transitions: its colour moves toward the Nether's below and the End's above,
 * and below the Overworld it closes in toward the Nether's thick fog. Only for open air (no water, lava,
 * powder snow, blindness or darkness). Sodium and Iris read the same fog values from RenderSystem.
 */
@Mixin(FogRenderer.class)
abstract class AxisFogMixin {

    /**
     * The open-air branch's biome fog sample. In a transition it is blended toward the same sample taken through
     * the far layer's look (Nether or End {@code getBrightnessDependentFogColor}) at the far layer's nearest height
     * (see {@link AxisAtmosphere#farFogY}), which is exactly what that layer samples at its seam. Sampled at the
     * camera's own height instead, the far colour came from the transition's own biomes, so the fog only reddened
     * in the last few blocks above the Nether. Sunrise, sky and rain mixing then run on both sides alike, so the
     * colour is continuous at Y -273 and Y 640.
     */
    @WrapOperation(method = "setupColor", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/util/CubicSampler;gaussianSampleVec3(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/util/CubicSampler$Vec3Fetcher;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 axismundi$fogTowardFarLayer(Vec3 quartPos, CubicSampler.Vec3Fetcher fetcher, Operation<Vec3> original,
            @Local(argsOnly = true) Camera camera, @Local(argsOnly = true, ordinal = 0) float partialTick,
            @Local(argsOnly = true) ClientLevel level) {
        Vec3 local = original.call(quartPos, fetcher);
        if (!AxisWorlds.isAxisWorld(level)) return local;
        double y = camera.getPosition().y;
        DimensionSpecialEffects far = AxisClientLook.effectsOf(AxisAtmosphere.farFogLook(y));
        if (far == null) return local;
        BiomeManager biomes = level.getBiomeManager();
        float brightness = Mth.clamp(Mth.cos(level.getTimeOfDay(partialTick) * (float) (Math.PI * 2)) * 2.0F + 0.5F, 0.0F, 1.0F);
        Vec3 farQuart = new Vec3(quartPos.x, quartPos.y + (AxisAtmosphere.farFogY(y) - y) * 0.25, quartPos.z);
        Vec3 farFog = original.call(farQuart, (CubicSampler.Vec3Fetcher) (x, qy, z) -> far.getBrightnessDependentFogColor(
                Vec3.fromRGB24(biomes.getNoiseBiomeAtQuart(x, qy, z).value().getFogColor()), brightness));
        double[] c = AxisAtmosphere.fogBlend(new double[]{local.x, local.y, local.z}, new double[]{farFog.x, farFog.y, farFog.z}, y);
        return new Vec3(c[0], c[1], c[2]);
    }

    /** The sunrise tint fades out toward the End, which has none, so dawn and dusk fog don't jump at Y 640. */
    @WrapOperation(method = "setupColor", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/DimensionSpecialEffects;getSunriseColor(FF)[F"))
    private static float[] axismundi$sunriseTowardEnd(DimensionSpecialEffects effects, float timeOfDay, float partialTick,
            Operation<float[]> original, @Local(argsOnly = true) Camera camera, @Local(argsOnly = true) ClientLevel level) {
        float[] tint = original.call(effects, timeOfDay, partialTick);
        if (!AxisWorlds.isAxisWorld(level)) return tint;
        return AxisAtmosphere.sunriseTint(tint, camera.getPosition().y);
    }

    @ModifyArg(method = "setupFog", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFogStart(F)V"))
    private static float axismundi$fogStartByBand(float start, @Local(argsOnly = true) Camera camera,
            @Local(argsOnly = true, ordinal = 0) float renderDistance) {
        return openAir(camera) ? AxisAtmosphere.fogStart(start, renderDistance, camera.getPosition().y) : start;
    }

    @ModifyArg(method = "setupFog", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFogEnd(F)V"))
    private static float axismundi$fogEndByBand(float end, @Local(argsOnly = true) Camera camera,
            @Local(argsOnly = true, ordinal = 0) float renderDistance) {
        return openAir(camera) ? AxisAtmosphere.fogEnd(end, renderDistance, camera.getPosition().y) : end;
    }

    /**
     * Switches terrain fog to spherical throughout the lower transition so the shape matches vanilla's Nether fog
     * before reaching Y -273 and never pops on oblique sightlines across the seam.
     */
    @ModifyArg(method = "setupFog", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderFogShape(Lcom/mojang/blaze3d/shaders/FogShape;)V"))
    private static FogShape axismundi$fogShapeByBand(FogShape shape, @Local(argsOnly = true) Camera camera) {
        return openAir(camera) && AxisAtmosphere.useSphericalFog(camera.getPosition().y) ? FogShape.SPHERE : shape;
    }

    /**
     * Re-asserts spherical fog after NeoForge's {@code ClientHooks.onFogRender} hook (when a listener such as Chunks3
     * cancels {@code ViewportEvent.RenderFog}, NeoForge writes {@code event.getFogShape()} back to {@code RenderSystem}).
     */
    @Inject(method = "setupFog", at = @At("TAIL"))
    private static void axismundi$keepSphericalFogAtTail(Camera camera, FogRenderer.FogMode fogMode,
            float renderDistance, boolean thickFog, float partialTick, CallbackInfo ci) {
        if (openAir(camera) && AxisAtmosphere.useSphericalFog(camera.getPosition().y)) {
            RenderSystem.setShaderFogShape(FogShape.SPHERE);
        }
    }

    private static boolean openAir(Camera camera) {
        Entity entity = camera.getEntity();
        if (entity == null || !AxisWorlds.isAxisWorld(entity.level())) return false;
        if (camera.getFluidInCamera() != FogType.NONE) return false;
        return !(entity instanceof LivingEntity living)
                || (!living.hasEffect(MobEffects.BLINDNESS) && !living.hasEffect(MobEffects.DARKNESS));
    }
}
