package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.client.AxisClientLook;
import io.github.pirut.chunks3.client.CubicClient;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Chunks3 sets the final terrain fog range on both loaders (after vanilla's and our setupFog hooks), pushing it
 * out to the far terrain. Through the lower transition and in the Nether layer that range closes in to vanilla's
 * Nether fog; through the top of the upper transition and in the End layer, to vanilla's End fog.
 */
@Mixin(value = CubicClient.class, remap = false)
abstract class AxisTerrainFogMixin {
    @ModifyReturnValue(method = "fog", at = @At("RETURN"))
    private static float[] axismundi$netherTerrainFog(float[] fog, @Local(argsOnly = true) Camera camera,
            @Local(argsOnly = true) float farPlaneDistance) {
        if (fog == null || !AxisClientLook.active(Minecraft.getInstance().level)) return fog;
        return AxisAtmosphere.terrainFog(fog[0], fog[1], farPlaneDistance, camera.getPosition().y);
    }
}
