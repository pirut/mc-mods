package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Lightmap through the transitions. Below the Overworld the ambient light rises to the Nether's 0.1; above
 * it the colours move toward the End's forced-bright lightmap. Inside the Nether and End bands vanilla's own
 * effects take over (see {@link AxisClientLevelMixin}), which these blends meet at the band edges.
 */
@Mixin(LightTexture.class)
abstract class AxisLightmapMixin {
    @Shadow private float blockLightRedFlicker;
    @Unique private float axismundi$blockBrightness;

    @WrapOperation(method = "updateLightTexture", require = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LightTexture;getBrightness(Lnet/minecraft/world/level/dimension/DimensionType;I)F"))
    private float axismundi$ambientByBand(DimensionType type, int lightLevel, Operation<Float> original) {
        float brightness;
        if (AxisClientLook.active(Minecraft.getInstance().level)) {
            float ambient = Math.max(type.ambientLight(), AxisAtmosphere.ambientLight(AxisClientLook.cameraY()));
            brightness = AxisAtmosphere.brightness(ambient, lightLevel);
        } else {
            brightness = original.call(type, lightLevel);
        }
        // Sky row first, then the block column: the second call of each texel is the block light.
        axismundi$blockBrightness = brightness;
        return brightness;
    }

    /** The clamp that ends vanilla's normal (not forced-bright) branch for each texel. */
    @WrapOperation(method = "updateLightTexture", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/renderer/LightTexture;clampColor(Lorg/joml/Vector3f;)V"))
    private void axismundi$towardEndLightmap(Vector3f color, Operation<Void> original,
            @Local(argsOnly = true) float partialTick) {
        original.call(color);
        if (!AxisClientLook.active(Minecraft.getInstance().level)) return;
        float weight = AxisAtmosphere.endLightmapWeight(AxisClientLook.cameraY());
        if (weight <= 0.0F) return;
        float[] end = AxisAtmosphere.endLightmapColor(axismundi$blockBrightness * (blockLightRedFlicker + 1.5F));
        // Vanilla's End branch applies night vision before this point, as the normal branch already has.
        end = AxisAtmosphere.nightVision(end, axismundi$nightVisionScale(partialTick));
        color.lerp(new Vector3f(end[0], end[1], end[2]), weight);
    }

    /** Vanilla's night-vision factor for the lightmap (night vision, or conduit power under water). */
    @Unique
    private static float axismundi$nightVisionScale(float partialTick) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return 0.0F;
        if (player.hasEffect(MobEffects.NIGHT_VISION)) return GameRenderer.getNightVisionScale(player, partialTick);
        float water = player.getWaterVision();
        return water > 0.0F && player.hasEffect(MobEffects.CONDUIT_POWER) ? water : 0.0F;
    }
}
