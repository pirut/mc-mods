package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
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
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fog through the transitions: its colour moves toward the Nether's red below and the End's dim purple above,
 * and below the Overworld it closes in toward the Nether's thick fog. Only for open air (no water, lava,
 * powder snow, blindness or darkness). Sodium and Iris read the same fog values from RenderSystem.
 */
@Mixin(FogRenderer.class)
abstract class AxisFogMixin {
    @Shadow private static float fogRed;
    @Shadow private static float fogGreen;
    @Shadow private static float fogBlue;

    /** After the biome fog has been mixed with the sky colour, before rain darkens it (open-air branch only). */
    @Inject(method = "setupColor", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private static void axismundi$fogColorByBand(Camera camera, float partialTick, ClientLevel level,
            int renderDistanceChunks, float darkenWorld, CallbackInfo ci) {
        if (!AxisWorlds.isAxisWorld(level)) return;
        float[] c = AxisAtmosphere.fogColor(fogRed, fogGreen, fogBlue, camera.getPosition().y);
        fogRed = c[0];
        fogGreen = c[1];
        fogBlue = c[2];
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

    private static boolean openAir(Camera camera) {
        Entity entity = camera.getEntity();
        if (entity == null || !AxisWorlds.isAxisWorld(entity.level())) return false;
        if (camera.getFluidInCamera() != FogType.NONE) return false;
        return !(entity instanceof LivingEntity living)
                || (!living.hasEffect(MobEffects.BLINDNESS) && !living.hasEffect(MobEffects.DARKNESS));
    }
}
