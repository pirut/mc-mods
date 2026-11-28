package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.AxisWorlds;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sky look by camera band. Inside the Nether and End bands the level reports vanilla's Nether or End effects
 * (no sky / End skybox, thick fog, no clouds, their lightmaps and entity lighting). Only on the render thread:
 * chunk meshing on worker threads keeps the level's own effects, so block shading doesn't depend on where the
 * camera was when a section was meshed. Sky colour and stars blend through the transitions.
 */
@Mixin(ClientLevel.class)
abstract class AxisClientLevelMixin {
    @ModifyReturnValue(method = "effects", at = @At("RETURN"))
    private DimensionSpecialEffects axismundi$effectsByBand(DimensionSpecialEffects own) {
        if (!AxisWorlds.isAxisWorld((ClientLevel) (Object) this) || !RenderSystem.isOnRenderThread()) return own;
        return AxisClientLook.effects(own);
    }

    @ModifyReturnValue(method = "getSkyColor", at = @At("RETURN"))
    private Vec3 axismundi$skyColorByBand(Vec3 color, @Local(argsOnly = true) Vec3 cameraPos) {
        if (!AxisWorlds.isAxisWorld((ClientLevel) (Object) this)) return color;
        double[] c = AxisAtmosphere.skyColor(color.x, color.y, color.z, cameraPos.y);
        return new Vec3(c[0], c[1], c[2]);
    }

    @ModifyReturnValue(method = "getStarBrightness", at = @At("RETURN"))
    private float axismundi$starsByBand(float brightness) {
        if (!AxisWorlds.isAxisWorld((ClientLevel) (Object) this)) return brightness;
        return AxisAtmosphere.starBrightness(brightness, AxisClientLook.cameraY());
    }
}
